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

- **Calados:** estimación de calados durante la carga en **cuatro marcas**, con su posición medida desde el
  espejo de popa (por defecto, Incansable): **rampa** a 4 m (opcional: solo tiene marcas desde 4,00 m),
  **popa** a 10 m, **medio** a 46,04 m (mitad de la eslora total de 92,07 m) y **proa/bulbo** a 90,57 m
  (las marcas del bulbo están a 1,5 m de la proa). Distancia entre marcas de proa y popa: 80,57 m.
  La tablet va de canto sobre la consola, en la línea de crujía, con la pantalla mirando a popa. Se leen los
  calados reales (referencia) y, con el cambio de cabeceo promediado, cada marca se mueve girando sobre el
  centro de flotación F (por defecto a mitad entre las marcas de proa y popa):

  ```
  calado(x) = calado₀(x) + hundimiento + (x_F − x) · tan(Δcabeceo)
  ```

  - La diferencia del medio con la recta proa–popa da el **quebranto o arrufo**, que se mantiene.
  - Si la rampa no se lee, se calcula prolongando el casco desde popa y medio (y, si alguna vez se leyó,
    con la diferencia que tenía entonces).
  - Avisa a 10 cm del calado máximo de popa (4,30 m) y, si se configura, del de rampa; muestra el calado
    medio frente al francobordo (≈ 3,92 m).
  - Al volver a leer calados reales puede ajustar la eslora eficaz entre marcas y calcular el TPC
    (toneladas / cambio del calado en F).
  - Hundimiento = toneladas / (TPC · 100); TPC estimado ≈ 79,2 × 18 × 0,85 × 1,025 / 100 ≈ 12,4 t/cm.

- **Plano de carga (PDF)**, dentro de Calados: lee planos de estiba con columnas «BAY 1 … BAY 21»
  (contenedor, tipo, peso y puertos de carga/descarga), suma los pesos por bay y proyecta los calados al terminar.
  - Los 40' se cuentan en la bay intermedia (p. ej. BAY 14); los pesos sueltos sin contenedor se pueden incluir o no.
  - Filtro por puerto de descarga y modo **carga** o **descarga**.
  - Se marca por bay cuántos contenedores van hechos. Lo hecho lo mide el clinómetro; solo lo que falta se calcula:

    ```
    hundimiento = Σw / (TPC · 100)
    Δasiento    = Σ w · (F_popa − x) / (MCTC · 100)     (x = distancia de la bay a las marcas de popa)
    ```
  - Posición de bays: BAY 21 (la de más a popa) a 24 m del espejo de popa y 6,5 m entre bays por defecto
    (ajustable). MCTC estimado ≈ 7,8 · TPC² / manga ≈ 67 t·m/cm, calibrable con el asiento medido.
  - El análisis del PDF (`Plano.java`) no depende de Android y se puede probar con PDFBox de escritorio.

## Funciones

- Unidades: grados, % de pendiente y mm/m.
- **Poner a cero aquí** (medir respecto a una referencia) y **Quitar cero**.
- **Calibrar sensor** en dos posiciones (medir, girar 180° en el mismo sitio y volver a medir): elimina el error
  propio del sensor.
- Fijar lectura, filtro rápido/normal/estable, aviso con pitido y vibración al quedar nivelado,
  pantalla horizontal por defecto (también vertical o automática) y pantalla siempre encendida.

## Compilar

```bash
cd clinometro-android
./gradlew assembleRelease   # → app/build/outputs/apk/release/app-release.apk
```
