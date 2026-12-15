# Clinómetro (Android)

Clinómetro y nivel para la tablet Blackview Active 10 Pro (Android 8.0+). Sin anuncios ni internet.
Usa el sensor de gravedad (acelerómetro + giróscopo) o, si no lo hay, el acelerómetro.

## Modos

- **Superficie:** tablet tumbada. Nivel de burbuja circular con anillos de 1°, 2°, 5° y 10°, dos tubos de nivel,
  inclinación total y por cada eje, y qué lado está más alto.
- **Canto:** tablet de pie sobre un borde. Transportador de 360° con la línea del horizonte real y la plomada;
  indica la desviación respecto a la horizontal o la vertical más cercana.
- **Escora:** tablet vertical en un mamparo con la pantalla mirando a popa. Barco visto desde popa que escora,
  ángulo a babor/estribor, media de los últimos 30 s, cabeceo y máximos por banda.

## Funciones

- Unidades: grados, % de pendiente y mm/m.
- **Poner a cero aquí** (medir respecto a una referencia) y **Quitar cero**.
- **Calibrar sensor** en dos posiciones (medir, girar 180° en el mismo sitio y volver a medir): elimina el error
  propio del sensor.
- Fijar lectura, filtro rápido/normal/estable, aviso con pitido y vibración al quedar nivelado,
  bloqueo del giro de pantalla (por defecto activado) y pantalla siempre encendida.

## Compilar

```bash
cd clinometro-android
./gradlew assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```
