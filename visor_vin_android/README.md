# Visor VIN para Android

App que toma una foto del número de chasis (VIN) con la cámara, lo lee con OCR
en el propio teléfono (sin internet) y genera su código QR y su código de barras
(Code 39 o Code 128). Las imágenes se guardan en `Imágenes/VisorVIN`.

- `VisorVIN.apk`: APK listo para instalar (Android 7.0 o superior).
- La interfaz es la página de `../visor_vin/`, empaquetada dentro del APK.

## Instalar
Copia `VisorVIN.apk` al teléfono, ábrelo y permite "instalar apps de origen
desconocido" cuando Android lo pida. La primera vez que pulses "Usar cámara"
pedirá permiso de cámara.

## Compilar de nuevo
Requiere JDK y el Android SDK con `platforms;android-34` y `build-tools;35.0.0`:

    ANDROID_HOME=/ruta/al/sdk ./build.sh

La primera compilación crea una clave de firma en `~/.android/visorvin.keystore`.
Guárdala: las actualizaciones deben firmarse con la misma clave.
