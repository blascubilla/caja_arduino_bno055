# GeoCota 3D

App Android que graba un recorrido en auto tomando el punto de partida como **0,0 m**, y lo
muestra en 3D coloreado por cota relativa para identificar **zonas bajas** (rojo/naranja,
donde se acumula agua al llover) y **zonas altas** (verde/azul, seguras).

- Kotlin + Jetpack Compose + Material 3 · minSdk 26 (Android 8.0) · targetSdk 35
- Room (SQLite) · Servicio en primer plano tipo `location`
- Visor 3D: **Three.js r170 en un WebView**, empaquetado en `assets/` (funciona sin internet)

---

## 1. Por qué WebView + Three.js (y no SceneView/Filament o MapLibre)

| Opción | Pros | Contras |
|---|---|---|
| **WebView + Three.js** ✅ | Cero dependencias nativas, compila con un `assembleDebug` limpio; geometría custom (muro/cinta con colores por vértice) trivial; `OrbitControls` resuelve rotar/zoom/paneo táctil; se puede probar en un navegador de escritorio. | Un salto de puente JS↔Kotlin (despreciable para unos miles de puntos). |
| SceneView / Filament | Nativo, rápido. | Materiales precompilados (`.filamat`), APIs que cambian entre versiones, más fricción de build; no trae cámara orbital "tipo mapa" ni etiquetas. |
| MapLibre Native | Mapa vectorial real. | Su 3D es extrusión de polígonos: no hay forma directa de dibujar un "muro" con color por cota ni exageración vertical libre; requiere estilo/servidor de teselas. |

El mapa base es opcional: el visor pega teselas raster de OpenStreetMap sobre el plano del suelo
(si no hay conexión queda una grilla). Los módulos ES de Three.js se sirven con
`WebViewAssetLoader` desde `https://appassets.androidplatform.net/assets/…` (con `file://`
el navegador bloquea los módulos).

## 2. Estructura

```
GeoCota3D/
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── keystore.properties.example        ← plantilla para firmar el release
├── gradlew, gradle/wrapper/           ← Gradle 8.11.1
└── app/
    ├── build.gradle.kts               ← AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01, Room 2.6.1
    ├── proguard-rules.pro             ← conserva el puente @JavascriptInterface
    ├── schemas/                       ← esquema Room exportado
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/viewer/         ← index.html, viewer.js, lib/three.module.min.js, OrbitControls.js
        │   └── java/com/geocota3d/
        │       ├── GeoCotaApp.kt              DI manual + recuperación de tracks interrumpidos
        │       ├── MainActivity.kt
        │       ├── altitude/
        │       │   ├── BarometricFormula.kt   ecuación hipsométrica diferencial
        │       │   ├── AltitudeKalmanFilter.kt Kalman [h, v] con rechazo de atípicos
        │       │   ├── AltitudeFusionEngine.kt calibración 0 m, barómetro→GNSS, deriva, re-fijar 0 m
        │       │   ├── BaselineAverager.kt
        │       │   └── PostProcessing.kt      estadísticas, cierre de bucle, suavizado offline
        │       ├── recording/
        │       │   ├── TrackRecordingService.kt  Foreground Service (GNSS 1 Hz + barómetro 10 Hz)
        │       │   ├── RecordingStore.kt         estado observable servicio↔UI
        │       │   └── NotificationHelper.kt     notificación persistente con Pausar/Finalizar
        │       ├── data/       Entities.kt, TrackDao.kt, AppDatabase.kt, TrackRepository.kt
        │       ├── io/         GpxExporter/Importer, GeoJsonExporter/Importer, ImportedTrack.kt
        │       ├── charts/     ChartStore, ChartRenderer (Mapsforge), Soundings, ChartFiles
        │       ├── map/        TileProvider.kt (MBTiles + caché offline + OSM), TileMath.kt
        │       ├── dem/        DemClient.kt (OpenTopoData SRTM 30 m, opcional, online)
        │       ├── compare/    TrackComparator.kt (alineación + tramos críticos recurrentes)
        │       ├── geo/        GeoMath.kt, ColorRamp.kt
        │       ├── settings/   AppSettings.kt
        │       └── ui/
        │           ├── AppRoot.kt             navegación por pila
        │           ├── record/RecordScreen.kt grabación, permisos, 3D en vivo, ajustes, limitaciones
        │           ├── viewer/                ViewerScreen, Viewer3D (WebView), ViewerControls, ViewerPayload
        │           ├── history/HistoryScreen.kt lista, importación, selección de 2 para comparar
        │           ├── compare/CompareScreen.kt
        │           └── components/            ProfileChart (perfil 2D), HeightLegend
        └── test/java/com/geocota3d/  AltitudeTest.kt, ComparatorTest.kt
```

## 3. Cómo se calcula la altura relativa

1. **Calibración del 0 m (4 s):** al tocar *Iniciar track* se promedian ~40 lecturas de presión
   (y fixes GNSS si no hay barómetro). Ese promedio es `p0`. Hay que estar **quieto**.
2. **Barómetro (prioridad):** presión a 10 Hz → media exponencial (τ = 1 s) →
   `Δh = (R·T / g·M) · ln(p0 / p)` (≈ 8,3 m/hPa). Al ser diferencial respecto de `p0` se cancela
   el error absoluto del sensor y el clima del momento de inicio.
3. **Fallback GNSS:** si el teléfono no tiene `TYPE_PRESSURE`, `h = alt_gnss − alt_gnss₀`
   ponderado con la precisión vertical que informa Android (σ ≥ 3 m).
4. **Kalman 1D [altura, velocidad vertical]** a 1 Hz con *gating* 3,5σ: un pico breve
   (ventanilla, golpe de ventilación, salto GNSS) se descarta; si persiste 6 s se acepta como real.
5. **Deriva barométrica:**
   - *Cierre de bucle* (por defecto): si terminás a < 60 m del inicio, el error final se reparte
     linealmente en el tiempo (también disponible a mano desde el visor).
   - *Compensación contra GNSS* (opcional, para recorridos largos): τ = 10 min, máx. 0,002 m/s.
   - *Marcar punto de referencia (0 m)*: re-promedia 4 s en el lugar actual y re-referencia
     **todas** las muestras ya guardadas (UPDATE en Room).
6. **Sin barómetro:** el visor ofrece *Altura desde DEM online* (OpenTopoData SRTM 30 m).

Cada muestra guarda: `timestamp, lat, lon, speed_mps, altitude_raw_gps, vertical/horizontal_accuracy,
pressure_hpa, altitude_rel_m (filtrada), altitude_rel_raw_m, distance_m, dem_altitude_m`.
Con el auto detenido, el "baile" del GNSS no suma distancia (umbral por velocidad y precisión).

## 4. Generar el APK

### Requisitos
- **JDK 17 o superior** (Android Studio ya trae uno).
- **Android SDK Platform 35** + Build-Tools 35 (Android Studio los instala solo).

### Opción A: Android Studio
1. *File › Open…* → elegir la carpeta `GeoCota3D/` (no la raíz del repositorio).
2. Esperar el *Gradle Sync*.
3. *Build › Build App Bundle(s) / APK(s) › Build APK(s)* → `app/build/outputs/apk/debug/app-debug.apk`.

### Opción B: línea de comandos
```bash
cd GeoCota3D
# Si no usás Android Studio, indicá el SDK una vez:
echo "sdk.dir=$HOME/Android/Sdk" > local.properties      # Windows: sdk.dir=C\:\\Users\\VOS\\AppData\\Local\\Android\\Sdk

./gradlew testDebugUnitTest      # tests de altitud y comparación (JVM)
./gradlew assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
El build debug usa el id `com.geocota3d.debug`, así que convive con el release.

### Release firmado
```bash
# 1) Crear el keystore UNA vez y guardarlo con backup (si se pierde, no podés actualizar la app):
keytool -genkeypair -v -keystore geocota-release.jks -alias geocota \
        -keyalg RSA -keysize 2048 -validity 10000

# 2) Configurar la firma (este archivo está en .gitignore):
cp keystore.properties.example keystore.properties
#    editar storeFile / storePassword / keyAlias / keyPassword

# 3) Compilar
./gradlew assembleRelease        # APK firmado:  app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease          # AAB para Google Play: app/build/outputs/bundle/release/app-release.aab

# 4) Verificar la firma
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```
Release usa R8 (minify + shrink): ~1,5 MB.

## 5. Permisos

| Permiso | Para qué | Cuándo se pide |
|---|---|---|
| `ACCESS_FINE_LOCATION` + `COARSE` | GNSS del track | Al tocar *Iniciar track* |
| `POST_NOTIFICATIONS` (13+) | Notificación persistente con Pausar/Finalizar | Junto con el anterior (no bloquea) |
| `FOREGROUND_SERVICE` + `_LOCATION` | Servicio de grabación | Declarados (no se piden en runtime) |
| `ACCESS_BACKGROUND_LOCATION` | **Opcional.** El servicio en primer plano ya graba con pantalla apagada; algunos fabricantes igual lo cortan. | Tarjeta "Ver más" con explicación previa; Android lleva a Ajustes |
| `INTERNET` | Teselas OSM del mapa base y DEM opcional | — |

## 6. Limitaciones reales y cómo las mitiga la UI

| Limitación | Magnitud | Mitigación |
|---|---|---|
| **Deriva barométrica por clima** | Un frente: ~1 hPa/h ≈ 8 m/h; en 15 min hasta ~2 m. | Cierre de bucle automático al volver al inicio; botón *Marcar 0 m* para re-referenciar; compensación GNSS opcional; el visor muestra la corrección aplicada. Recomendación en pantalla: recorridos cortos. |
| **Presión de cabina** (ventanilla, ventilación, velocidad) | 0,1–0,5 hPa ≈ 1–4 m | Kalman con rechazo de picos; tarjeta "Cómo medir bien" (ventanillas cerradas, ventilación fija). |
| **Puentes, pasos bajo nivel, túneles** | Desniveles reales de calzada | Se muestran como son (un bajo nivel SÍ junta agua). En túneles se pierde el GNSS: aviso "Sin señal GNSS hace N s". Pin y cursor para inspeccionar cada punto. |
| **GNSS vertical sin barómetro** | ±5–15 m en ciudad | Aviso permanente en el visor ("usar sólo como tendencia"), filtro más fuerte, DEM online opcional, comparación entre días. |
| **DEM SRTM 30 m** | Resolución 30 m, error de varios m, puede incluir edificios | Texto explicativo antes de consultar; sólo se ofrece si no hubo barómetro. |
| **Referencia relativa** | El 0 m es tu punto de partida, no el nivel del mar | Rotulado "altura relativa al punto 0" en toda la UI. Al comparar, B se alinea a A por la mediana de la diferencia y se muestra la **repetibilidad (±σ)** entre días. |
| **No es un modelo hidráulico** | No considera desagües ni pendiente transversal | Diálogo "¿Qué tan preciso es?" (ícono ⓘ). La simulación de *nivel de agua* indica qué % del recorrido queda bajo un nivel dado, como ayuda visual. |

## 7. Visor 3D

- Cámara orbital (1 dedo rota, 2 dedos zoom/paneo) y vistas **Orbital / Cenital / Perfil**
  (perfil = perpendicular al eje principal del recorrido, calculado por PCA).
- **Exageración vertical 1×–15×**.
- **Muro** desde el plano base (cota mínima) hasta cada punto + **cinta** superior, ambos con
  color por cota (rojo → naranja → amarillo → verde → azul).
- Pines de **MÍN / MÁX absoluto** y del **0 m**; en comparación, pines ⚠ de tramos críticos.
- **Perfil 2D sincronizado**: tocar/arrastrar en el perfil resalta el punto en 3D y viceversa.
- **Nivel de agua simulado**: plano azul a la altura elegida + % del recorrido cubierto.

## 8. Mapas offline

El visor pide las teselas a `https://appassets.androidplatform.net/tiles/{z}/{x}/{y}.png`, que
responde `map/TileProvider.kt` dentro de la app, en este orden:

1. **Mapas `.mbtiles` importados** (Ajustes › *Mapas offline…* › *Importar*). Raster PNG/JPG/WebP.
2. **Caché de teselas ya vistas** (`filesDir/tile-cache`, hasta 200 MB, se renuevan cada 7 días):
   abrí tus tracks una vez con internet y quedan disponibles sin conexión.
3. **tile.openstreetmap.org** si hay red (sin precarga masiva, respetando su política de uso).
4. Si falta una tesela en el zoom pedido, se **amplía la de un zoom menor** (hasta 5 niveles).

**Mapas Garmin `.img`** (p. ej. `gmapsupp.img` de i-nis.com.ar, que cubre Argentina, Paraguay,
Uruguay, Bolivia, Chile y sur de Brasil): es un formato vectorial propietario sin librería
confiable para Android. Esos mapas se generan con datos de OpenStreetMap, los mismos que usa
este visor. Para un `.mbtiles` de tu zona sin descargar masivamente del servidor de OSM: en QGIS,
cargar el extracto de Paraguay de Geofabrik (shapefile), dar estilo y usar
*Procesos › Generar teselas XYZ (MBTiles)* sobre el área de tus recorridos.

## 9. Mapear entre varias personas

Sin servidor ni cuentas: los tracks viajan como GPX completo (con altura relativa, presión y autor).

1. Cada persona pone su nombre en **Ajustes › Tu nombre**.
2. Para enviar: en el visor, **⋮ › Compartir**; o en el Historial mantené presionado para elegir
   varios y tocá **Compartir**. Sale el menú de Android (WhatsApp, Telegram, Gmail, Drive…).
3. Para recibir: tocá el archivo en WhatsApp/Drive › **Abrir con GeoCota 3D**, o desde otra app
   **Compartir › GeoCota 3D**. Se importa solo y no se duplica si ya estaba.
   También: Historial › **+** permite elegir varios archivos a la vez (p. ej. de una carpeta de Drive).
4. En el Historial elegí 2 o más tracks › **Mapa de zona**.

**Mapa de zona** (`compare/ZoneAligner.kt`): cada recorrido tiene su propio 0 m y cada teléfono su
propio barómetro, así que no se pueden sumar las alturas así nomás. Se toma como referencia el
track más largo y se le van encadenando los demás por las **calles que comparten** (radio 30 m),
corrigiendo la diferencia de alturas. Muestra todo con una escala de color común, los 8 puntos más
bajos de la zona y cuántos recorridos pasaron por cada uno ("✔ confirmado" si son 2 o más).
Un track que no cruza ninguna calle del resto queda afuera: conviene que todos pasen al menos
por un punto común (por ejemplo, salir de la misma casa).

**Carpeta compartida de Google Drive** como "nube" casera: cada uno comparte sus tracks a la misma
carpeta de Drive; el que arma el mapa importa desde Historial › + eligiendo todos los archivos.

## 10. Carta náutica (mapas Mapsforge `.map`)

Botón **⚓ Carta** en la pantalla principal.

- **Cartas:** se importan archivos Mapsforge `.map` sueltos o un `.zip` que los contenga
  (p. ej. el paquete iTrip: `parana_*.map`, `rio_*.map`, `world.map`, sondeos y balizamiento).
  Se dibujan sin internet con Mapsforge 0.25 y el estilo `assets/charts/nautical.xml`:
  zonas de profundidad `seapol=water1…7` (claro = menos profundo), costa, ejes de canal,
  líneas roja/verde, balizas, peligros y sondeos. `world.map` sólo se usa con zoom ≤ 7.
- **GPX:** **Importar GPX** acepta archivos de otras apps (OpenCPN, Garmin…). Si el archivo junta
  varios recorridos (OpenCPN suele exportar todo el historial en un segmento), se separa en
  viajes donde la hora retrocede, hay una pausa de más de 3 h o un salto de más de 2 km, y cada
  viaje se simplifica a 8000 puntos como máximo.
- **Altura del track:** selector *Relativa / Elevación / Prof. carta*. En la carta se usa la
  **elevación**: la `<ele>` del GPX o, si el archivo no la trae, el DEM SRTM 30 m online
  (botón "obtenerla del DEM"). Sobre ríos anchos el DEM da el nivel aproximado del agua.
  La profundidad de carta (sondeos interpolados) es opcional y sólo se calcula si se elige.

Las cartas y los GPX del usuario no se versionan en el repositorio.

## 11. Formatos

- **GPX 1.1**: `<metadata><author>` = quien grabó; `<ele>` = altitud GNSS cruda; datos propios en `<extensions>` con el espacio de nombres
  `gc:` (`rel`, `relRaw`, `dist`, `speed`, `hpa`, `gpsAlt`, `vacc`, `hacc`, `dem`). Se re-importa sin pérdida.
  Un GPX de otra app se importa usando `ele − ele₀` suavizado.
- **GeoJSON** (RFC 7946): `LineString` 3D `[lon, lat, altura_rel]` con arrays por muestra en
  `properties` + dos `Point` (mínimo y máximo).

## 12. Créditos
- [three.js](https://threejs.org) r170 — MIT (`assets/viewer/lib/THREE_LICENSE.txt`).
- Teselas © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). La política de uso de
  tile.openstreetmap.org no admite uso intensivo: para una distribución masiva, cambiá
  `ViewerPayload.OSM_TILES` por un proveedor propio o con clave.
- Cartas: [Mapsforge](https://github.com/mapsforge/mapsforge) 0.25 (LGPL-3.0) para leer y dibujar `.map`.
- DEM: [OpenTopoData](https://www.opentopodata.org) (SRTM 30 m).
