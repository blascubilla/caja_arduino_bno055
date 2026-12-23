package com.geocota3d.ui.record

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.recording.RecStatus
import com.geocota3d.recording.RecordingState
import com.geocota3d.recording.RecordingStore
import com.geocota3d.recording.TrackRecordingService
import com.geocota3d.settings.AppSettings
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.components.HeightLegend
import com.geocota3d.ui.components.OfflineMapsDialog
import com.geocota3d.ui.components.ProfileChart
import com.geocota3d.ui.components.ProfileSeries
import com.geocota3d.ui.theme.Palette
import com.geocota3d.ui.viewer.ViewMode
import com.geocota3d.ui.viewer.Viewer3D
import com.geocota3d.ui.viewer.ViewerController
import com.geocota3d.ui.viewer.ViewerPayload
import com.geocota3d.ui.viewer.ViewerTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(onOpenHistory: () -> Unit, onOpenTrack: (Long) -> Unit, onOpenNautical: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val rec by RecordingStore.state.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val hasBarometer = remember {
        (context.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_PRESSURE) != null
    }

    var permVersion by remember { mutableIntStateOf(0) }
    val fineGranted = remember(permVersion) { granted(context, Manifest.permission.ACCESS_FINE_LOCATION) }
    val bgGranted = remember(permVersion) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }
    var pendingStart by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showMaps by remember { mutableStateOf(false) }
    var showLimits by remember { mutableStateOf(false) }
    var showBgExplain by remember { mutableStateOf(false) }
    var permDenied by remember { mutableStateOf(false) }
    var live3d by rememberSaveable { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        permVersion++
        val ok = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        if (res.containsKey(Manifest.permission.ACCESS_FINE_LOCATION)) permDenied = !ok
        if (ok && pendingStart) TrackRecordingService.send(context, TrackRecordingService.ACTION_START)
        pendingStart = false
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permVersion++ }

    fun startTrack() {
        val needNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !granted(context, Manifest.permission.POST_NOTIFICATIONS)
        if (granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            TrackRecordingService.send(context, TrackRecordingService.ACTION_START)
            // La notificación es deseable pero no imprescindible: se pide sin bloquear.
            if (needNotif) permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        } else {
            pendingStart = true
            val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (needNotif) perms += Manifest.permission.POST_NOTIFICATIONS
            permLauncher.launch(perms.toTypedArray())
        }
    }

    // Al terminar de guardar, abrir el visor del track nuevo.
    val openTrack by rememberUpdatedState(onOpenTrack)
    LaunchedEffect(rec.lastFinishedTrackId) {
        rec.lastFinishedTrackId?.let { id ->
            RecordingStore.consumeFinished()
            openTrack(id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("GeoCota 3D") },
                actions = {
                    TextButton(onClick = onOpenNautical) { Text("⚓ Carta") }
                    IconButton(onClick = { showLimits = true }) { Icon(Icons.Default.Info, "Precisión y limitaciones") }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Ajustes") }
                    IconButton(onClick = onOpenHistory) { Icon(Icons.AutoMirrored.Filled.List, "Historial") }
                },
            )
        },
    ) { pad ->
        val active = rec.status != RecStatus.IDLE
        Column(
            Modifier.padding(pad).fillMaxSize().let { if (live3d && active) it else it.verticalScroll(rememberScrollState()) }
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StatusCard(rec, hasBarometer)

            if (rec.status == RecStatus.CALIBRATING) {
                LinearProgressIndicator(progress = { rec.calibrationProgress }, modifier = Modifier.fillMaxWidth())
                if (rec.waitingForGps) {
                    Text("Esperando señal GNSS con altitud…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (rec.rebasing) LinearProgressIndicator(Modifier.fillMaxWidth())

            rec.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            if (permDenied) {
                Text(
                    "Sin permiso de ubicación precisa no se puede grabar. Podés habilitarlo en Ajustes del sistema › Apps › GeoCota 3D › Permisos.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }

            Controls(rec.status, rec.rebasing, onStart = ::startTrack)

            if (fineGranted && !bgGranted && !active) {
                BackgroundCard(onClick = { showBgExplain = true })
            }

            if (active && rec.points.size >= 2) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Perfil en vivo", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FilterChip(selected = live3d, onClick = { live3d = !live3d }, label = { Text("Vista 3D en vivo") })
                }
                val d = remember(rec.pointsVersion) { rec.points.map { it.d } }
                val h = remember(rec.pointsVersion) { rec.points.map { it.h } }
                val min = rec.minRelM ?: 0.0
                val max = rec.maxRelM ?: 1.0
                if (live3d) {
                    LiveViewer(rec, settings.defaultExaggeration, settings.showMapTiles, Modifier.weight(1f).fillMaxWidth())
                }
                HeightLegend(min, max)
                ProfileChart(
                    series = listOf(ProfileSeries(d, h)),
                    scaleMin = min, scaleMax = max,
                    selectedIndex = null, waterLevel = null, onSelect = {},
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                )
            } else if (!active) {
                HowTo()
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showSettings) SettingsDialog(
        app.settings, settings,
        onDismiss = { showSettings = false },
        onOpenMaps = { showSettings = false; showMaps = true },
    )
    if (showMaps) OfflineMapsDialog(onDismiss = { showMaps = false })
    if (showLimits) LimitationsDialog(onDismiss = { showLimits = false })
    if (showBgExplain) AlertDialog(
        onDismissRequest = { showBgExplain = false },
        title = { Text("Ubicación \"todo el tiempo\" (opcional)") },
        text = {
            Text(
                "GeoCota graba con un servicio en primer plano y una notificación fija, así que normalmente " +
                    "sigue grabando con la pantalla apagada aunque sólo le des permiso \"mientras se usa la app\".\n\n" +
                    "Algunos fabricantes cortan igual la ubicación en segundo plano. Si notás huecos en el track, " +
                    "elegí \"Permitir todo el tiempo\" en la pantalla siguiente. La app no usa tu ubicación " +
                    "cuando no estás grabando y los datos no salen del teléfono (salvo que exportes o uses el DEM online)."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                showBgExplain = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            }) { Text("Continuar") }
        },
        dismissButton = { TextButton(onClick = { showBgExplain = false }) { Text("Ahora no") } },
    )
}

private fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun StatusCard(rec: RecordingState, hasBarometer: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp).fillMaxWidth()) {
            val (label, color) = when (rec.status) {
                RecStatus.IDLE -> "Listo para grabar" to MaterialTheme.colorScheme.onSurfaceVariant
                RecStatus.CALIBRATING -> "Calibrando punto 0 m…" to Palette.highlight
                RecStatus.RECORDING -> "● Grabando" to Color(0xFFFF5252)
                RecStatus.PAUSED -> "❚❚ En pausa" to Palette.warn
                RecStatus.SAVING -> "Guardando…" to MaterialTheme.colorScheme.primary
            }
            Text(label, color = color, style = MaterialTheme.typography.titleMedium)
            Text(
                "Fuente de altura: " + if (hasBarometer) "barómetro ✔" else "GNSS (este teléfono no tiene barómetro)",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                Fmt.height(rec.currentRelM),
                fontSize = 44.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text("altura relativa al punto 0", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Mini("Distancia", Fmt.distance(rec.distanceM))
                Mini("Tiempo", Fmt.duration(rec.elapsedMs))
                Mini("Mínimo", Fmt.height1(rec.minRelM), Palette.low)
                Mini("Máximo", Fmt.height1(rec.maxRelM), Palette.high)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Mini("Muestras", rec.sampleCount.toString())
                Mini("GNSS ±H/±V", "${rec.gpsHorizontalAccM?.let { "%.0f".format(it) } ?: "—"}/${rec.gpsVerticalAccM?.let { "%.0f".format(it) } ?: "—"} m")
                Mini("Presión", rec.pressureHpa?.let { String.format(Locale.US, "%.2f hPa", it) } ?: "—")
                if (rec.driftCorrectionM != 0.0) Mini("Deriva", Fmt.height(rec.driftCorrectionM))
            }
        }
    }
}

@Composable
private fun Mini(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun Controls(status: RecStatus, rebasing: Boolean, onStart: () -> Unit) {
    val ctx = LocalContext.current
    fun send(a: String) = TrackRecordingService.send(ctx, a)
    when (status) {
        RecStatus.IDLE -> Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Iniciar track", fontSize = 18.sp) }

        RecStatus.CALIBRATING, RecStatus.SAVING -> Unit

        RecStatus.RECORDING, RecStatus.PAUSED -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { send(TrackRecordingService.ACTION_REBASE) },
                enabled = status == RecStatus.RECORDING && !rebasing,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (rebasing) "Promediando 4 s… (auto quieto)" else "Marcar punto de referencia (0 m)") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        send(if (status == RecStatus.RECORDING) TrackRecordingService.ACTION_PAUSE else TrackRecordingService.ACTION_RESUME)
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(if (status == RecStatus.RECORDING) "Pausar" else "Reanudar") }
                Button(
                    onClick = { send(TrackRecordingService.ACTION_STOP) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB62324), contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) { Text("Finalizar y guardar") }
            }
        }
    }
}

@Composable
private fun LiveViewer(rec: RecordingState, exaggeration: Float, showMap: Boolean, modifier: Modifier) {
    val controller = remember { ViewerController() }
    val latest by rememberUpdatedState(rec)
    LaunchedEffect(controller.ready) {
        if (!controller.ready) return@LaunchedEffect
        var first = true
        // Actualizar como máximo cada 2 s para no saturar el WebView.
        snapshotFlow { latest.pointsVersion }.conflate().collect {
            val pts = latest.points
            if (pts.isNotEmpty()) {
                controller.load(
                    ViewerPayload.build(listOf(ViewerTrack("En vivo", pts)), exaggeration, showMap, keepCamera = !first)
                )
                controller.highlight(0, pts.lastIndex)
                if (first) controller.setView(ViewMode.ORBIT)
                first = false
            }
            delay(2000)
        }
    }
    Box(modifier) { Viewer3D(controller, onPointSelected = { _, _ -> }, modifier = Modifier.fillMaxSize()) }
}

@Composable
private fun BackgroundCard(onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(12.dp)) {
            Text("Opcional: ubicación en segundo plano", style = MaterialTheme.typography.titleSmall)
            Text(
                "Sólo hace falta si tu teléfono corta la grabación con la pantalla apagada.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onClick) { Text("Ver más") }
        }
    }
}

@Composable
private fun HowTo() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cómo medir bien", style = MaterialTheme.typography.titleSmall)
            Text("1. Detené el auto en tu casa (el punto 0) y tocá \"Iniciar track\". Quedate quieto 4 s.")
            Text("2. Cerrá ventanillas y dejá la ventilación fija: los cambios de presión de cabina se leen como altura.")
            Text("3. Manejá a velocidad pareja. Evitá túneles y estacionamientos subterráneos.")
            Text("4. Si podés, terminá en el mismo punto de partida: la app corrige la deriva por clima (cierre de bucle).")
            Text("5. Repetí el recorrido otro día y usá \"Comparar\" para confirmar los tramos bajos.")
        }
    }
}

@Composable
private fun SettingsDialog(
    store: AppSettings,
    s: com.geocota3d.settings.Settings,
    onDismiss: () -> Unit,
    onOpenMaps: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                var name by remember { mutableStateOf(s.userName) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { v -> name = v; store.update { it.copy(userName = v.take(40)) } },
                    label = { Text("Tu nombre") },
                    supportingText = { Text("Se guarda en tus tracks y se ve cuando los compartís") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow(
                    "Cierre de bucle automático",
                    "Si terminás a < 60 m del inicio, reparte el error final (deriva por clima).",
                    s.autoLoopClosure,
                ) { v -> store.update { it.copy(autoLoopClosure = v) } }
                SwitchRow(
                    "Compensar deriva con GNSS",
                    "Para recorridos largos (> 30 min). En trayectos cortos el ruido vertical del GNSS urbano puede empeorar el resultado.",
                    s.driftCompensation,
                ) { v -> store.update { it.copy(driftCompensation = v) } }
                SwitchRow(
                    "Mapa base OpenStreetMap",
                    "Mapas .mbtiles importados, teselas guardadas o tile.openstreetmap.org si hay internet.",
                    s.showMapTiles,
                ) { v -> store.update { it.copy(showMapTiles = v) } }
                OutlinedButton(onClick = onOpenMaps, modifier = Modifier.fillMaxWidth()) {
                    Text("Mapas offline…")
                }
                Column {
                    Text(String.format(Locale.US, "Temperatura del aire: %.0f °C", s.airTempC))
                    Text(
                        "Ajusta la escala de la fórmula barométrica (≈ 0,35 % por °C). Se aplica al próximo track.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Slider(
                        value = s.airTempC.toFloat(), valueRange = -10f..45f,
                        onValueChange = { v -> store.update { it.copy(airTempC = Math.round(v).toDouble()) } },
                    )
                }
                Column {
                    Text(String.format(Locale.US, "Exageración vertical por defecto: %.0f×", s.defaultExaggeration))
                    Slider(
                        value = s.defaultExaggeration, valueRange = 1f..15f, steps = 13,
                        onValueChange = { v -> store.update { it.copy(defaultExaggeration = Math.round(v).toFloat()) } },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun LimitationsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("¿Qué tan preciso es?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Barómetro (recomendado)", fontWeight = FontWeight.Bold)
                Text(
                    "Resuelve ~0,1–0,3 m en cambios rápidos. Pero el clima cambia la presión: un frente puede " +
                        "mover 1 hPa/h ≈ 8 m/h. En 15 min eso es hasta ~2 m de error acumulado. Mitigación: " +
                        "trayectos cortos, volver al punto de partida (cierre de bucle) o re-marcar el 0 m al pasar " +
                        "por un punto conocido."
                )
                Text("Cabina del auto", fontWeight = FontWeight.Bold)
                Text(
                    "Abrir una ventanilla, cambiar la ventilación o la velocidad del viento genera saltos de " +
                        "0,1–0,5 hPa (1–4 m). El filtro descarta picos cortos, pero un cambio sostenido se toma " +
                        "como real. Mantené todo igual durante la medición."
                )
                Text("Puentes, pasos bajo nivel y túneles", fontWeight = FontWeight.Bold)
                Text(
                    "Son desniveles reales de la calzada y se verán como lomas o pozos. Un paso bajo nivel SÍ " +
                        "acumula agua: es un punto crítico legítimo. En túneles el GNSS se pierde y la presión " +
                        "puede variar por el efecto pistón del aire."
                )
                Text("GNSS (sin barómetro)", fontWeight = FontWeight.Bold)
                Text(
                    "La precisión vertical típica es ±5–15 m en ciudad (rebotes en edificios). No alcanza para " +
                        "desniveles de 1–3 m: usalo como tendencia y repetí el recorrido varias veces. El DEM online " +
                        "(30 m) sirve para tendencias de barrio."
                )
                Text("Cómo leer el resultado", fontWeight = FontWeight.Bold)
                Text(
                    "La altura es relativa a tu punto 0, no sobre el nivel del mar. Un tramo bajo que aparece en " +
                        "varios días distintos (Comparar) es mucho más confiable que uno visto una sola vez. " +
                        "La app no modela desagües ni pendientes transversales: confirmá en el lugar."
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Entendido") } },
    )
}
