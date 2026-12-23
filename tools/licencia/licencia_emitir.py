"""Herramienta INTERNA para emitir license.upd. No distribuir ni empaquetar.

    pip install cryptography

    python licencia_emitir.py claves                    # una sola vez
    python licencia_emitir.py discos                    # ver seriales de este PC
    python licencia_emitir.py emitir                    # licencia para este PC
    python licencia_emitir.py emitir --usar-datos       # con el serial de datos_licencia.json
    python licencia_emitir.py emitir --serial 0000_...  # serial enviado por el cliente
    python licencia_emitir.py verificar                 # contra el disco real
    python licencia_emitir.py verificar --serial 0000_...   (o --usar-datos)

Titular, buque y disco de referencia se leen de datos_licencia.json, que no se
sube al repositorio (ver datos_licencia.ejemplo.json).

La contraseña de license_private.pem se pide por teclado, o se toma de la
variable de entorno LICENSE_KEY_PASSWORD.
"""

from __future__ import annotations

import argparse
import base64
import getpass
import json
import os
import platform
import secrets
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

import licencia_verificar as lv

CARPETA = Path(__file__).resolve().parent
DIAS_VIGENCIA = 365
ORDEN = ("License", "Owner", "Hardware", "System")


class ErrorEmision(Exception):
    pass


def _contrasena(confirmar: bool = False) -> bytes:
    valor = os.environ.get("LICENSE_KEY_PASSWORD")
    if valor is None:
        valor = getpass.getpass("Contraseña de la clave privada: ")
        if confirmar and valor != getpass.getpass("Repita la contraseña: "):
            raise ErrorEmision("Las contraseñas no coinciden.")
    if not valor:
        raise ErrorEmision("La contraseña no puede estar vacía.")
    return valor.encode("utf-8")


def _escribir_nuevo(ruta: Path, datos: bytes, modo: int) -> None:
    """Crea el archivo; falla si ya existe."""
    with os.fdopen(os.open(ruta, os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_BINARY", 0), modo), "wb") as f:
        f.write(datos)


def generar_claves(ruta_privada: Path, ruta_publica: Path, contrasena: bytes) -> None:
    # Sobrescribir la privada invalidaría para siempre las licencias futuras del .exe ya entregado.
    for ruta in (ruta_privada, ruta_publica):
        if ruta.exists():
            raise ErrorEmision(f"{ruta} ya existe; no se sobrescribe.")
    privada = Ed25519PrivateKey.generate()
    _escribir_nuevo(
        ruta_privada,
        privada.private_bytes(
            serialization.Encoding.PEM,
            serialization.PrivateFormat.PKCS8,
            serialization.BestAvailableEncryption(contrasena),
        ),
        0o600,
    )
    _escribir_nuevo(
        ruta_publica,
        privada.public_key().public_bytes(
            serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo
        ),
        0o644,
    )


def cargar_privada(ruta: Path, contrasena: bytes) -> Ed25519PrivateKey:
    try:
        clave = serialization.load_pem_private_key(ruta.read_bytes(), contrasena)
    except (OSError, ValueError, TypeError) as exc:
        raise ErrorEmision(f"No se pudo abrir {ruta} (¿contraseña incorrecta?): {exc}") from exc
    if not isinstance(clave, Ed25519PrivateKey):
        raise ErrorEmision("La clave privada no es Ed25519.")
    return clave


def construir_secciones(
    *,
    titular: str,
    entidad: str,
    buque: str,
    modelo: str,
    serial: str,
    plist: str = "",
    sistema: dict[str, str] | None = None,
    permiso: str = lv.PERMISO,
    dias: int = DIAS_VIGENCIA,
    evaluacion: bool = False,
    emision: datetime | None = None,
) -> lv.Secciones:
    if not lv.serial_utilizable(serial):
        raise ErrorEmision(f"Serial de disco no utilizable: {serial!r}")
    if dias <= 0:
        raise ErrorEmision("La vigencia debe ser de al menos un día.")
    emision = (emision or datetime.now(timezone.utc)).astimezone(timezone.utc)
    codigo = secrets.token_hex(8).upper()
    secciones = {
        "License": {
            "Format": lv.FORMATO,
            # Identificador aleatorio de la licencia; la seguridad está en Signature.
            "RegKey": "BLSCAN-" + "-".join(codigo[i : i + 4] for i in range(0, 16, 4)),
            "EvalKey": "EVAL" if evaluacion else "FULL",
            "Date": emision.strftime(lv.FORMATO_FECHA),
            "ExpiresAt": (emision + timedelta(days=dias)).strftime(lv.FORMATO_FECHA),
            "Permit": permiso,
        },
        "Owner": {"Holder": titular, "Entity": entidad, "ShipName": buque},
        "Hardware": {
            "DiskModel": modelo,
            "SerialNo": lv.normalizar_serial(serial),
            "PList": plist,
            "HwHash": lv.calcular_hwhash(serial),
        },
        "System": sistema or {},
    }
    # Los campos opcionales vacíos se omiten; los obligatorios vacíos son un error.
    secciones = {s: {k: v.strip() for k, v in c.items() if v.strip()} for s, c in secciones.items()}
    secciones = {s: c for s, c in secciones.items() if c}
    for seccion, clave in lv.CAMPOS_OBLIGATORIOS:
        if clave not in secciones.get(seccion, {}):
            raise ErrorEmision(f"Falta el dato [{seccion}] {clave}.")
    for seccion, campos in secciones.items():
        for clave, valor in campos.items():
            if not lv.valor_valido(valor):
                raise ErrorEmision(f"Valor no permitido en [{seccion}] {clave}: {valor!r}")
    return secciones


def firmar(secciones: lv.Secciones, privada: Ed25519PrivateKey) -> str:
    """Texto completo de license.upd, ya firmado."""
    firma = base64.b64encode(privada.sign(lv.payload_canonico(secciones))).decode("ascii")
    lineas = ["; Licencia firmada con Ed25519. Cualquier cambio en los campos la invalida.", ""]
    for nombre in ORDEN:
        if nombre not in secciones:
            continue
        if nombre == "System":
            lineas.append("; Solo informativo: no se comprueba contra el equipo.")
        lineas.append(f"[{nombre}]")
        lineas += [f"{clave}={valor}" for clave, valor in secciones[nombre].items()]
        lineas.append("")
    lineas += ["[Signature]", f"Signature={firma}", ""]
    return "\n".join(lineas)


def leer_datos(ruta: Path) -> dict[str, str]:
    try:
        datos = json.loads(ruta.read_text(encoding="utf-8-sig"))
    except FileNotFoundError as exc:
        raise ErrorEmision(f"No existe {ruta}; cópielo de datos_licencia.ejemplo.json.") from exc
    except ValueError as exc:
        raise ErrorEmision(f"{ruta} no es JSON válido: {exc}") from exc
    if not isinstance(datos, dict):
        raise ErrorEmision(f"{ruta} debe contener un objeto JSON.")
    return {str(k): str(v) for k, v in datos.items()}


def _elegir_disco(indice: int | None) -> lv.Disco:
    discos = [d for d in lv.leer_discos() if not d.es_usb]
    if not discos:
        raise ErrorEmision("Solo se encontraron discos USB, que no sirven para licenciar.")
    if indice is None:
        if len(discos) > 1:
            lista = "\n".join(f"  {i}: {d.modelo}  {d.serial}" for i, d in enumerate(discos))
            raise ErrorEmision(f"Hay varios discos; elija uno con --disco N:\n{lista}")
        indice = 0
    if not 0 <= indice < len(discos):
        raise ErrorEmision(f"No existe el disco {indice}.")
    return discos[indice]


def cmd_claves(args: argparse.Namespace) -> None:
    generar_claves(args.privada, args.publica, _contrasena(confirmar=True))
    print(f"Privada: {args.privada}  (guárdela con copia de seguridad; nunca la distribuya)")
    print(f"Pública: {args.publica}  (se empaqueta en el .exe)")


def cmd_discos(args: argparse.Namespace) -> None:
    for d in lv.leer_discos():
        print(f"{d.modelo}{'  [USB, no licenciable]' if d.es_usb else ''}")
        print(f"  SerialNo={d.serial}  ->  {lv.normalizar_serial(d.serial)}  ({d.origen})")


def cmd_emitir(args: argparse.Namespace) -> None:
    datos = leer_datos(args.datos)
    sistema, plist = {}, ""
    if args.usar_datos:
        modelo, serial, plist = datos.get("disco_modelo", ""), datos.get("disco_serial", ""), datos.get("disco_plist", "")
    elif args.serial:
        modelo, serial = args.modelo or "No informado", args.serial
    else:
        disco = _elegir_disco(args.disco)
        modelo, serial = disco.modelo, disco.serial
        sistema = {"OS": f"{platform.system()} {platform.release()}", "Kernel": platform.version()}
    secciones = construir_secciones(
        titular=datos.get("titular", ""),
        entidad=datos.get("entidad", ""),
        buque=datos.get("buque", ""),
        permiso=datos.get("permiso", lv.PERMISO),
        modelo=modelo,
        serial=serial,
        plist=plist,
        sistema=sistema,
        dias=args.dias,
        evaluacion=args.evaluacion,
    )
    if args.licencia.exists() and not args.reemplazar:
        raise ErrorEmision(f"{args.licencia} ya existe; use --reemplazar.")
    privada = cargar_privada(args.privada, _contrasena())
    # Detecta aquí una pareja de claves equivocada, no en el equipo del cliente.
    if privada.public_key() != lv.cargar_publica(args.publica):
        raise ErrorEmision("license_public.pem no corresponde a la clave privada.")
    args.licencia.write_text(firmar(secciones, privada), encoding="utf-8", newline="\n")
    print(f"Emitida: {args.licencia}  (vence {secciones['License']['ExpiresAt']})")


def cmd_verificar(args: argparse.Namespace) -> None:
    serial = leer_datos(args.datos).get("disco_serial", "") if args.usar_datos else args.serial
    lic = lv.verificar_licencia(args.licencia, args.publica, serial_manual=serial)
    print(f"LICENCIA VÁLIDA: {lic.get('Owner', 'Holder')} / {lic.get('Owner', 'ShipName')}")
    print(f"{lic.get('License', 'Permit')}, vence {lic.vence:%d/%m/%Y} ({lic.dias_restantes} días)")
    for aviso in lic.avisos:
        print(f"Aviso: {aviso}")


def main(argv: list[str] | None = None) -> int:
    for flujo in (sys.stdout, sys.stderr):
        if hasattr(flujo, "reconfigure"):
            flujo.reconfigure(errors="replace")  # consolas de Windows sin UTF-8

    comun = argparse.ArgumentParser(add_help=False)
    comun.add_argument("--privada", type=Path, default=CARPETA / "license_private.pem")
    comun.add_argument("--publica", type=Path, default=CARPETA / lv.ARCHIVO_PUBLICA)
    comun.add_argument("--licencia", type=Path, default=CARPETA / lv.ARCHIVO_LICENCIA)
    comun.add_argument("--datos", type=Path, default=CARPETA / "datos_licencia.json")

    parser = argparse.ArgumentParser(description="Emisión interna de licencias")
    sub = parser.add_subparsers(dest="comando", required=True)
    sub.add_parser("claves", parents=[comun], help="genera el par Ed25519").set_defaults(f=cmd_claves)
    sub.add_parser("discos", parents=[comun], help="lista los discos").set_defaults(f=cmd_discos)

    p = sub.add_parser("emitir", parents=[comun], help="crea y firma license.upd")
    origen = p.add_mutually_exclusive_group()
    origen.add_argument("--serial", help="serial indicado a mano")
    origen.add_argument("--usar-datos", action="store_true", help="disco de datos_licencia.json")
    origen.add_argument("--disco", type=int, help="índice si este PC tiene varios discos")
    p.add_argument("--modelo", help="modelo que acompaña a --serial")
    p.add_argument("--dias", type=int, default=DIAS_VIGENCIA)
    p.add_argument("--evaluacion", action="store_true", help="marca EvalKey=EVAL")
    p.add_argument("--reemplazar", action="store_true")
    p.set_defaults(f=cmd_emitir)

    p = sub.add_parser("verificar", parents=[comun], help="verifica como lo hará el .exe")
    origen = p.add_mutually_exclusive_group()
    origen.add_argument("--serial", help="serial de prueba en lugar del disco real")
    origen.add_argument("--usar-datos", action="store_true", help="serial de datos_licencia.json")
    p.set_defaults(f=cmd_verificar)

    args = parser.parse_args(argv)
    try:
        args.f(args)
    except (ErrorEmision, lv.LicenciaInvalida, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
