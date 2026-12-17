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

- **Calados:** estimación de calados durante la carga. La tablet va de canto sobre la consola, en la línea
  de crujía, con la pantalla mirando a popa. Se leen los calados reales de proa y popa (referencia) y, a partir
  del cambio de cabeceo promediado, se calcula el asiento y los calados de proa y popa:

  ```
  popa = popa₀ + hundimiento + F_popa · tan(Δcabeceo)
  proa = proa₀ + hundimiento − (L − F_popa) · tan(Δcabeceo)
  ```

  L = eslora entre marcas de calado, F_popa = distancia del centro de flotación a las marcas de popa
  (por defecto L/2), hundimiento = toneladas embarcadas / (TPC · 100). Avisa a 10 cm del calado máximo de popa
  (4,30 m por defecto, entrada de agua por la rampa) y da alarma al superarlo. Al volver a leer calados
  reales, puede ajustar la eslora efectiva para corregir errores de medida y de alineación.

  El inclinómetro solo mide el **asiento**; el hundimiento paralelo por la carga hay que darlo con el TPC
  o actualizando los calados reales de vez en cuando. La eslora entre marcas viene en 90 m (Incansable).
  Si no se conoce el TPC, se calcula al volver a leer calados indicando las toneladas cargadas entre
  lecturas: TPC = toneladas / (hundimiento en el centro de flotación en cm).

  Valores por defecto del Incansable (características principales: Lt 92,07 m, Lpp 79,20 m, manga 18,00 m,
  puntal 7,90 m, francobordo 3,98 m):
  - TPC estimado ≈ 79,2 × 18 × 0,85 × 1,025 / 100 ≈ **12,4 t/cm** (coeficiente de flotación supuesto 0,85).
  - Calado medio máximo por francobordo ≈ 7,90 − 3,98 = **3,92 m** (aprox.; verificar con el certificado).

- **Plano de carga (PDF)**, dentro de Calados: lee planos de estiba con columnas «BAY 1 … BAY 21»
  (contenedor, tipo, peso y puertos de carga/descarga), suma los pesos por bay y proyecta los calados al terminar.
  - Los 40' se cuentan en la bay intermedia (p. ej. BAY 14); los pesos sueltos sin contenedor se pueden incluir o no.
  - Filtro por puerto de descarga y modo **carga** o **descarga**.
  - Se marca por bay cuántos contenedores van hechos. Lo hecho lo mide el clinómetro; solo lo que falta se calcula:

    ```
    hundimiento = Σw / (TPC · 100)
    Δasiento    = Σ w · (F_popa − x) / (MCTC · 100)     (x = distancia de la bay a las marcas de popa)
    ```
  - Posición de bays: BAY 21 (la de más a popa) a 14 m de las marcas de popa y 6,5 m entre bays por defecto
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
