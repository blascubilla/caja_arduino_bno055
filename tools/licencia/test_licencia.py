import json
import sys
from datetime import datetime, timedelta, timezone

import pytest

import licencia_emitir as le
import licencia_verificar as lv

SERIAL = "0000_0000_0000_0000_0011_2233_4455_6677."
EMISION = datetime(2026, 1, 1, tzinfo=timezone.utc)
CLAVE = b"prueba"


@pytest.fixture
def entorno(tmp_path):
    privada, publica = tmp_path / "priv.pem", tmp_path / "pub.pem"
    le.generar_claves(privada, publica, CLAVE)
    secciones = le.construir_secciones(
        titular="Capitán Ñandú", entidad="Naviera — X", buque="BM Prueba", modelo="NVMe X",
        serial=SERIAL, plist="-1", sistema={"Kernel": "10.0.1"}, emision=EMISION,
    )
    ruta = tmp_path / "license.upd"
    ruta.write_text(le.firmar(secciones, le.cargar_privada(privada, CLAVE)), "utf-8")
    return ruta, publica


def verificar(entorno, serial=SERIAL, dias=10, **kw):
    return lv.verificar_licencia(*entorno, serial_manual=serial, ahora=EMISION + timedelta(days=dias), **kw)


def test_normalizar():
    assert lv.normalizar_serial(" 0011_22aa 44BB_66CC. ") == "001122AA44BB66CC"
    assert not lv.serial_utilizable("0000_0000_0000.")
    assert not lv.serial_utilizable("")


def test_valida(entorno):
    lic = verificar(entorno, serial=lv.normalizar_serial(SERIAL).lower())
    assert lic.vence - lic.emitida == timedelta(days=365)
    assert lic.get("Hardware", "PList") == "-1"


def test_tolera_crlf_bom_y_comentarios(entorno):
    texto = "\ufeff; nota\n" + entorno[0].read_text("utf-8")
    entorno[0].write_bytes(texto.replace("\n", "\r\n").encode("utf-8"))
    verificar(entorno)


@pytest.mark.parametrize("viejo,nuevo", [
    ("ExpiresAt=2027", "ExpiresAt=2099"),
    ("BM Prueba", "BM Otro"),
    ("Kernel=10.0.1", "Kernel=10.0.2"),
    ("EvalKey=FULL\n", ""),
    ("[Owner]", "[Owner]\nExtra=1"),
    ("EvalKey=FULL", "EvalKey=FULL\nEvalKey=FULL"),
    ("Signature=", "Signature=A"),
    ("[Signature]\nSignature=", "[Nada]\nNada="),
])
def test_modificada(entorno, viejo, nuevo):
    texto = entorno[0].read_text("utf-8")
    assert viejo in texto
    entorno[0].write_text(texto.replace(viejo, nuevo), "utf-8")
    with pytest.raises(lv.LicenciaInvalida):
        verificar(entorno)


def test_otra_clave(entorno, tmp_path):
    le.generar_claves(tmp_path / "b.pem", tmp_path / "bpub.pem", CLAVE)
    with pytest.raises(lv.LicenciaInvalida, match="Firma"):
        verificar((entorno[0], tmp_path / "bpub.pem"))


def test_vigencia_permiso_y_disco(entorno):
    verificar(entorno, dias=364.99)
    with pytest.raises(lv.LicenciaInvalida, match="vencida"):
        verificar(entorno, dias=365)
    with pytest.raises(lv.LicenciaInvalida, match="reloj"):
        verificar(entorno, dias=-2)
    with pytest.raises(lv.LicenciaInvalida, match="permiso"):
        verificar(entorno, permiso="OTRO")
    for otro in ("ABCDEF123456", ""):
        with pytest.raises(lv.LicenciaInvalida, match="otro disco"):
            verificar(entorno, serial=otro)


def test_disco_real_y_usb(entorno, monkeypatch):
    ahora = EMISION + timedelta(days=1)
    otro = lv.Disco("Otro", "ABC123456")
    monkeypatch.setattr(lv, "leer_discos", lambda: [otro, lv.Disco("NVMe X nuevo", SERIAL)])
    assert "NVMe X nuevo" in lv.verificar_licencia(*entorno, ahora=ahora).avisos[0]
    monkeypatch.setattr(lv, "leer_discos", lambda: [otro, lv.Disco("NVMe X", SERIAL, es_usb=True)])
    with pytest.raises(lv.LicenciaInvalida, match="otro disco"):
        lv.verificar_licencia(*entorno, ahora=ahora)


def test_exe_rechaza_override(entorno, monkeypatch):
    monkeypatch.setattr(sys, "frozen", True, raising=False)
    with pytest.raises(lv.LicenciaInvalida, match="prueba"):
        verificar(entorno)


def test_powershell_json():
    discos = lv._interpretar_powershell(json.dumps({
        "win32": [
            {"Index": 0, "Model": "NVMe X", "SerialNumber": SERIAL, "InterfaceType": "SCSI"},
            {"Index": 1, "Model": "UASP", "SerialNumber": "U1234567", "InterfaceType": "SCSI"},
            {"Index": 2, "Model": "Sin serial", "SerialNumber": None, "InterfaceType": "IDE"},
        ],
        "msft": [
            {"DeviceId": "1", "FriendlyName": "UASP", "SerialNumber": "U1234567", "BusType": 7},
            {"DeviceId": "2", "FriendlyName": "Y", "SerialNumber": "RESERVA99", "BusType": 11},
            {"DeviceId": "3", "FriendlyName": "Solo MSFT", "SerialNumber": "M7654321", "BusType": 17},
        ],
    }))
    assert [(d.serial, d.es_usb) for d in discos] == [
        (SERIAL, False), ("U1234567", True), ("RESERVA99", False), ("M7654321", False)]


def test_fallback(monkeypatch):
    def falla():
        raise FileNotFoundError("powershell")
    monkeypatch.setattr(sys, "platform", "win32")
    monkeypatch.setattr(lv, "_discos_powershell", falla)
    monkeypatch.setattr(lv, "_discos_ioctl", lambda: [lv.Disco("X", SERIAL)])
    assert lv.leer_discos()[0].serial == SERIAL
    monkeypatch.setattr(lv, "_discos_ioctl", lambda: [lv.Disco("X", "00000000")])
    with pytest.raises(lv.LicenciaInvalida, match="serial"):
        lv.leer_discos()


def test_descriptor_ioctl():
    cabecera = bytearray(36)
    cabecera[16:20], cabecera[24:28], cabecera[28] = b"\x24\0\0\0", b"\x2b\0\0\0", 17
    datos = bytes(cabecera) + b"NVMe X\0" + SERIAL.encode() + b"\0"
    assert lv._interpretar_descriptor(datos) == lv.Disco("NVMe X", SERIAL, False, "IOCTL")


def test_emision_rechaza_datos_malos(entorno, tmp_path):
    base = dict(titular="A", entidad="B", buque="C", modelo="D", serial=SERIAL)
    for cambio in ({"titular": "A\nPermit=X"}, {"buque": ""}, {"serial": "0000_0000"}, {"dias": 0}):
        with pytest.raises(le.ErrorEmision):
            le.construir_secciones(**(base | cambio))
    with pytest.raises(le.ErrorEmision, match="ya existe"):
        le.generar_claves(tmp_path / "priv.pem", tmp_path / "x.pem", CLAVE)


def test_el_modulo_del_exe_no_firma():
    fuente = open(lv.__file__, encoding="utf-8").read()
    assert "Ed25519PrivateKey" not in fuente and "load_pem_private_key" not in fuente
