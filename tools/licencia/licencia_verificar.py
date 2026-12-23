"""Verificación de license.upd. ESTE es el único módulo que va dentro del .exe.

Solo contiene lectura del disco, formato del manifiesto y verificación con la
clave PÚBLICA. No sabe firmar: la emisión está en licencia_emitir.py, que es
una herramienta interna y no debe empaquetarse.

Uso en la aplicación:

    from licencia_verificar import LicenciaInvalida, verificar_licencia

    try:
        licencia = verificar_licencia()
    except LicenciaInvalida as exc:
        mostrar_error(str(exc))
        sys.exit(1)

Empaquetado (license.upd queda FUERA, junto al .exe):

    pyinstaller --onefile --add-data "license_public.pem;." ^
        --exclude-module licencia_emitir app_embarque.py
"""

from __future__ import annotations

import base64
import binascii
import hashlib
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

PERMISO = "EMBARQUE.BL.SCAN.01"
FORMATO = "BLSCAN-LICENSE-1"
ARCHIVO_LICENCIA = "license.upd"
ARCHIVO_PUBLICA = "license_public.pem"
FORMATO_FECHA = "%Y-%m-%dT%H:%M:%SZ"
TOLERANCIA_RELOJ = timedelta(days=1)  # PC con la hora algo atrasada al instalar
TAMANO_MAXIMO = 64 * 1024

CAMPOS_OBLIGATORIOS = (
    ("License", "Format"),
    ("License", "RegKey"),
    ("License", "EvalKey"),
    ("License", "Date"),
    ("License", "ExpiresAt"),
    ("License", "Permit"),
    ("Owner", "Holder"),
    ("Owner", "ShipName"),
    ("Hardware", "DiskModel"),
    ("Hardware", "SerialNo"),
    ("Hardware", "HwHash"),
)

Secciones = dict[str, dict[str, str]]


class LicenciaInvalida(Exception):
    """La licencia no es válida; el mensaje se puede mostrar al usuario."""


# --------------------------------------------------------------------------
# Disco
# --------------------------------------------------------------------------


@dataclass(frozen=True)
class Disco:
    modelo: str
    serial: str
    es_usb: bool = False
    origen: str = ""


def normalizar_serial(serial: str) -> str:
    """'0011_22AA 44bb_66CC.' -> '001122AA44BB66CC'. Conserva los ceros a la izquierda."""
    return re.sub(r"[\s_.]", "", serial or "").upper()


def serial_utilizable(serial: str) -> bool:
    """Descarta seriales vacíos o de relleno, que se repiten entre equipos."""
    s = normalizar_serial(serial)
    return len(s) >= 6 and len(set(s)) > 1 and "FILLED" not in s


def calcular_hwhash(serial: str) -> str:
    # Solo el serial: el texto del modelo cambia según driver y versión de Windows.
    return hashlib.sha256(f"{FORMATO}|HW|{normalizar_serial(serial)}".encode()).hexdigest().upper()


# Win32_DiskDrive aporta modelo y serial; MSFT_PhysicalDisk, el tipo de bus real
# (Win32 informa "SCSI" en algunos USB) y sirve de reserva si WMI clásico falla.
_PS_DISCOS = r"""
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false
$w = @(); $m = @()
try { $w = @(Get-CimInstance -ClassName Win32_DiskDrive |
    Select-Object Index, Model, SerialNumber, InterfaceType) } catch {}
try { $m = @(Get-CimInstance -Namespace root/Microsoft/Windows/Storage -ClassName MSFT_PhysicalDisk |
    Select-Object DeviceId, FriendlyName, SerialNumber, BusType) } catch {}
ConvertTo-Json -Compress -Depth 4 -InputObject @{ win32 = $w; msft = $m }
"""
_BUS_USB = 7


def _interpretar_powershell(texto: str) -> list[Disco]:
    datos = json.loads(texto)
    msft = {str(d.get("DeviceId")): d for d in datos.get("msft") or []}
    discos = []
    for d in datos.get("win32") or []:
        otro = msft.pop(str(d.get("Index")), {})
        serial = d.get("SerialNumber") or ""
        if not serial_utilizable(serial):
            serial = otro.get("SerialNumber") or ""
        usb = d.get("InterfaceType") == "USB" or otro.get("BusType") == _BUS_USB
        discos.append(Disco((d.get("Model") or "").strip(), serial.strip(), usb, "Win32_DiskDrive"))
    for d in msft.values():
        discos.append(
            Disco(
                (d.get("FriendlyName") or "").strip(),
                (d.get("SerialNumber") or "").strip(),
                d.get("BusType") == _BUS_USB,
                "MSFT_PhysicalDisk",
            )
        )
    return discos


def _discos_powershell() -> list[Disco]:
    # Ruta absoluta: evita ejecutar un powershell.exe ajeno puesto en el PATH.
    raiz = os.environ.get("SystemRoot", r"C:\Windows")
    ejecutable = os.path.join(raiz, "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
    proceso = subprocess.run(
        [ejecutable, "-NoProfile", "-NonInteractive", "-Command", _PS_DISCOS],
        capture_output=True,
        stdin=subprocess.DEVNULL,
        timeout=30,
        check=True,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    return _interpretar_powershell(proceso.stdout.decode("utf-8-sig"))


def _discos_ioctl(maximo: int = 16) -> list[Disco]:
    """Reserva sin PowerShell: IOCTL_STORAGE_QUERY_PROPERTY. No requiere administrador."""
    import ctypes
    from ctypes import wintypes

    k32 = ctypes.WinDLL("kernel32", use_last_error=True)
    k32.CreateFileW.argtypes = [
        wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID,
        wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE,
    ]
    k32.CreateFileW.restype = wintypes.HANDLE
    k32.DeviceIoControl.argtypes = [
        wintypes.HANDLE, wintypes.DWORD, wintypes.LPVOID, wintypes.DWORD,
        wintypes.LPVOID, wintypes.DWORD, ctypes.POINTER(wintypes.DWORD), wintypes.LPVOID,
    ]
    k32.DeviceIoControl.restype = wintypes.BOOL
    k32.CloseHandle.argtypes = [wintypes.HANDLE]

    discos = []
    for n in range(maximo):
        # Acceso 0 (solo metadatos), FILE_SHARE_READ|WRITE, OPEN_EXISTING
        h = k32.CreateFileW(rf"\\.\PhysicalDrive{n}", 0, 3, None, 3, 0, None)
        if h is None or h == wintypes.HANDLE(-1).value:
            continue
        try:
            consulta = ctypes.create_string_buffer(12)  # StorageDeviceProperty, StandardQuery
            salida = ctypes.create_string_buffer(4096)
            leidos = wintypes.DWORD()
            if k32.DeviceIoControl(
                h, 0x002D1400, consulta, 12, salida, len(salida), ctypes.byref(leidos), None
            ):
                disco = _interpretar_descriptor(salida.raw[: leidos.value])
                if disco:
                    discos.append(disco)
        finally:
            k32.CloseHandle(h)
    return discos


def _interpretar_descriptor(datos: bytes) -> Disco | None:
    """STORAGE_DEVICE_DESCRIPTOR: offsets de producto (16) y serial (24), bus (28)."""
    if len(datos) < 32:
        return None

    def texto(posicion: int) -> str:
        inicio = int.from_bytes(datos[posicion : posicion + 4], "little")
        if not 0 < inicio < len(datos):
            return ""
        return datos[inicio:].split(b"\0", 1)[0].decode("ascii", "replace").strip()

    bus = int.from_bytes(datos[28:32], "little")
    return Disco(texto(16), texto(24), bus == _BUS_USB, "IOCTL")


def leer_discos() -> list[Disco]:
    """Discos físicos con serial utilizable. Lanza LicenciaInvalida si no hay ninguno."""
    if sys.platform != "win32":
        raise LicenciaInvalida("La lectura del disco solo está disponible en Windows.")
    errores = []
    for metodo in (_discos_powershell, _discos_ioctl):
        try:
            discos = [d for d in metodo() if serial_utilizable(d.serial)]
        except (OSError, subprocess.SubprocessError, ValueError) as exc:
            errores.append(f"{metodo.__name__}: {exc}")
            continue
        if discos:
            return discos
        errores.append(f"{metodo.__name__}: sin seriales utilizables")
    raise LicenciaInvalida("No se pudo leer el serial del disco (" + "; ".join(errores) + ").")


# --------------------------------------------------------------------------
# Formato del manifiesto
# --------------------------------------------------------------------------

_RE_SECCION = re.compile(r"\[([A-Za-z][A-Za-z0-9]*)\]")
_RE_CAMPO = re.compile(r"([A-Za-z][A-Za-z0-9]*)=(.*)")


def valor_valido(valor: str) -> bool:
    return bool(valor) and valor.isprintable() and valor == valor.strip()


def parsear_manifiesto(texto: str) -> tuple[Secciones, str]:
    """Devuelve (secciones firmadas, firma base64). Estricto: cualquier ambigüedad es error."""
    secciones: Secciones = {}
    actual: dict[str, str] | None = None
    for numero, linea in enumerate(texto.split("\n"), 1):
        linea = linea.strip()
        if not linea or linea.startswith(";"):  # comentarios: no forman parte de la firma
            continue
        if m := _RE_SECCION.fullmatch(linea):
            if m[1] in secciones:
                raise LicenciaInvalida(f"Licencia mal formada: sección repetida (línea {numero}).")
            actual = secciones[m[1]] = {}
            continue
        m = _RE_CAMPO.fullmatch(linea)
        if not m or actual is None or m[1] in actual or not valor_valido(m[2].strip()):
            raise LicenciaInvalida(f"Licencia mal formada (línea {numero}).")
        actual[m[1]] = m[2].strip()

    bloque = secciones.pop("Signature", {})
    if set(bloque) != {"Signature"}:
        raise LicenciaInvalida("La licencia no contiene una firma.")
    return secciones, bloque["Signature"]


def payload_canonico(secciones: Secciones) -> bytes:
    """Bytes que se firman: todos los campos salvo Signature, ordenados, UTF-8 y LF.

    No depende de comentarios, líneas en blanco, orden ni finales de línea CRLF.
    """
    lineas = [FORMATO]
    for seccion in sorted(secciones):
        lineas.append(f"[{seccion}]")
        lineas += [f"{clave}={secciones[seccion][clave]}" for clave in sorted(secciones[seccion])]
    return ("\n".join(lineas) + "\n").encode("utf-8")


# --------------------------------------------------------------------------
# Verificación
# --------------------------------------------------------------------------


@dataclass(frozen=True)
class Licencia:
    secciones: Secciones
    emitida: datetime
    vence: datetime
    dias_restantes: int
    avisos: list[str] = field(default_factory=list)

    def get(self, seccion: str, clave: str) -> str:
        return self.secciones.get(seccion, {}).get(clave, "")


def _carpeta_recursos() -> Path:
    """Donde PyInstaller extrae los datos empaquetados, o la carpeta del script."""
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))


def _carpeta_programa() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


def cargar_publica(ruta: Path) -> Ed25519PublicKey:
    try:
        clave = serialization.load_pem_public_key(ruta.read_bytes())
    except (OSError, ValueError) as exc:
        raise LicenciaInvalida(f"No se pudo cargar la clave pública: {exc}") from exc
    if not isinstance(clave, Ed25519PublicKey):
        raise LicenciaInvalida("La clave pública no es Ed25519.")
    return clave


def _fecha(texto: str) -> datetime:
    try:
        return datetime.strptime(texto, FORMATO_FECHA).replace(tzinfo=timezone.utc)
    except ValueError as exc:
        raise LicenciaInvalida(f"Fecha no válida en la licencia: {texto}") from exc


def verificar_licencia(
    ruta_licencia: Path | None = None,
    ruta_publica: Path | None = None,
    *,
    permiso: str = PERMISO,
    serial_manual: str | None = None,
    ahora: datetime | None = None,
) -> Licencia:
    """Comprueba firma, permiso, fechas y disco, en ese orden.

    `serial_manual` y `ahora` son solo para pruebas: dentro del .exe se rechazan.
    El sistema operativo ([System]) es informativo y nunca bloquea.
    """
    if getattr(sys, "frozen", False) and (serial_manual is not None or ahora is not None):
        raise LicenciaInvalida("Los valores de prueba no están permitidos en el ejecutable.")

    ruta_licencia = ruta_licencia or _carpeta_programa() / ARCHIVO_LICENCIA
    try:
        with open(ruta_licencia, "rb") as archivo:
            crudo = archivo.read(TAMANO_MAXIMO + 1)
        if len(crudo) > TAMANO_MAXIMO:
            raise LicenciaInvalida("El archivo de licencia es demasiado grande.")
        texto = crudo.decode("utf-8-sig")
    except OSError as exc:
        raise LicenciaInvalida(f"No se pudo leer la licencia: {exc}") from exc
    except UnicodeDecodeError as exc:
        raise LicenciaInvalida("La licencia no está en UTF-8.") from exc

    # 1. Firma. Hasta aquí ningún dato del archivo es de confianza.
    secciones, firma_b64 = parsear_manifiesto(texto)
    publica = cargar_publica(ruta_publica or _carpeta_recursos() / ARCHIVO_PUBLICA)
    try:
        publica.verify(base64.b64decode(firma_b64, validate=True), payload_canonico(secciones))
    except (InvalidSignature, binascii.Error, ValueError) as exc:
        raise LicenciaInvalida("Firma no válida: la licencia fue modificada o no es auténtica.") from exc

    # 2. Campos y permiso
    for seccion, clave in CAMPOS_OBLIGATORIOS:
        if clave not in secciones.get(seccion, {}):
            raise LicenciaInvalida(f"Falta el campo [{seccion}] {clave}.")
    if secciones["License"]["Format"] != FORMATO:
        raise LicenciaInvalida("Versión de licencia no compatible.")
    if secciones["License"]["Permit"] != permiso:
        raise LicenciaInvalida(f"La licencia no incluye el permiso {permiso}.")

    # 3. Vigencia (UTC)
    ahora = ahora or datetime.now(timezone.utc)
    emitida = _fecha(secciones["License"]["Date"])
    vence = _fecha(secciones["License"]["ExpiresAt"])
    if ahora >= vence:
        raise LicenciaInvalida(f"Licencia vencida el {vence:%d/%m/%Y}.")
    if ahora < emitida - TOLERANCIA_RELOJ:
        raise LicenciaInvalida("La fecha del equipo es anterior a la emisión. Revise el reloj.")

    # 4. Disco
    hardware = secciones["Hardware"]
    if not serial_utilizable(hardware["SerialNo"]) or hardware["HwHash"] != calcular_hwhash(
        hardware["SerialNo"]
    ):
        raise LicenciaInvalida("SerialNo y HwHash no son coherentes.")
    avisos = []
    if serial_manual is not None:
        coincide = calcular_hwhash(serial_manual) == hardware["HwHash"]
        avisos.append("Verificada con serial manual, sin leer el disco.")
    else:
        # Los USB no cuentan: bastaría mover el disco para compartir la licencia.
        hallados = [
            d for d in leer_discos() if not d.es_usb and calcular_hwhash(d.serial) == hardware["HwHash"]
        ]
        coincide = bool(hallados)
        if coincide and hallados[0].modelo != hardware["DiskModel"]:
            avisos.append(f"Modelo de disco informado ahora: {hallados[0].modelo}")
    if not coincide:
        raise LicenciaInvalida("La licencia corresponde a otro disco/equipo.")

    return Licencia(secciones, emitida, vence, (vence - ahora).days, avisos)
