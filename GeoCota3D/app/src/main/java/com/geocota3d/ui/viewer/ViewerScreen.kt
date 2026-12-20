package com.geocota3d.ui.viewer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.altitude.PostProcessing
import com.geocota3d.data.AltitudeSource
import com.geocota3d.data.SampleEntity
import com.geocota3d.data.TrackEntity
import com.geocota3d.dem.DemClient
import com.geocota3d.io.GeoJsonExporter
import com.geocota3d.io.GpxExporter
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.components.HeightLegend
import com.geocota3d.ui.components.OfflineMapsDialog
import com.geocota3d.ui.components.ProfileChart
import com.geocota3d.ui.components.ProfileSeries
import com.geocota3d.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(trackId: Long, onBack: () -> Unit, onCompare: (Long, Long) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val repo = app.repository
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val track by remember(trackId) { repo.observeTrack(trackId) }.collectAsStateWithLifecycle(null)
    val samples by remember(trackId) { repo.observeSamples(trackId) }.collectAsStateWithLifecycle(emptyList())
    val allTracks by remember { repo.observeTracks() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val controller = remember { ViewerController() }

    var exaggeration by rememberSaveable { mutableFloatStateOf(settings.defaultExaggeration) }
    var viewMode by rememberSaveable { mutableStateOf(ViewMode.ORBIT) }
    var showMap by rememberSaveable { mutableStateOf(settings.showMapTiles) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var waterOn by rememberSaveable { mutableStateOf(false) }
    var water by rememberSaveable { mutableDoubleStateOf(0.0) }
    var loadedOnce by remember { mutableStateOf(false) }

    var menuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<ViewerDialog?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var busyProgress by remember { mutableStateOf<Float?>(null) }

    val stats = remember(samples) { PostProcessing.stats(samples) }
    val points = remember(samples) { ViewerPayload.fromSamples(samples) }
    val zeroIdx = remember(samples, track?.refLat, track?.refLon) {
        ViewerPayload.zeroIndex(samples, track?.refLat, track?.refLon)
    }
    val dList = remember(samples) { samples.map { it.distanceM } }
    val hList = remember(samples) { samples.map { it.altitudeRelM } }

    LaunchedEffect(controller.ready, points) {
        if (!controller.ready || points.isEmpty()) return@LaunchedEffect
        controller.load(
            ViewerPayload.build(
                listOf(ViewerTrack(track?.name ?: "", points, zeroIndex = zeroIdx)),
                exaggeration, showMap, keepCamera = loadedOnce,
            )
        )
        if (!loadedOnce && viewMode != ViewMode.ORBIT) controller.setView(viewMode)
        loadedOnce = true
        selected?.let { controller.highlight(0, it) }
        controller.setWaterLevel(if (waterOn) water else null)
    }

    fun select(i: Int) {
        selected = i
        controller.highlight(0, i)
    }

    suspend fun export(uri: Uri, gpx: Boolean) {
        val t = track ?: return
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val s = repo.getSamples(t.id)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    if (gpx) GpxExporter.write(t, s, out) else GeoJsonExporter.write(t, s, out)
                } ?: error("No se pudo abrir el archivo")
            }
        }
        snackbar.showSnackbar(result.fold({ "Exportado ✔" }, { "Error al exportar: ${it.message}" }))
    }

    val gpxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) scope.launch { export(uri, gpx = true) }
    }
    val geoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri ->
        if (uri != null) scope.launch { export(uri, gpx = false) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(track?.name ?: "Track", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Más") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        val base = fileBase(track)
                        DropdownMenuItem(text = { Text("Compartir (WhatsApp, Drive…)") }, onClick = {
                            menuOpen = false
                            scope.launch { com.geocota3d.io.TrackSharer.share(context, repo, listOf(trackId)) }
                        })
                        DropdownMenuItem(text = { Text("Exportar GPX") }, onClick = {
                            menuOpen = false; gpxLauncher.launch("$base.gpx")
                        })
                        DropdownMenuItem(text = { Text("Exportar GeoJSON") }, onClick = {
                            menuOpen = false; geoLauncher.launch("$base.geojson")
                        })
                        DropdownMenuItem(text = { Text("Comparar con otro track…") }, onClick = {
                            menuOpen = false; dialog = ViewerDialog.Compare
                        })
                        DropdownMenuItem(text = { Text("Corregir deriva (cierre de bucle)…") }, onClick = {
                            menuOpen = false; dialog = ViewerDialog.LoopClosure
                        })
                        DropdownMenuItem(
                            text = { Text("Altura desde DEM online…") },
                            enabled = track?.altitudeSource != AltitudeSource.BAROMETER,
                            onClick = { menuOpen = false; dialog = ViewerDialog.Dem },
                        )
                        DropdownMenuItem(text = { Text("Mapas offline y diagnóstico…") }, onClick = {
                            menuOpen = false; dialog = ViewerDialog.Maps
                        })
                        DropdownMenuItem(text = { Text("Renombrar…") }, onClick = {
                            menuOpen = false; dialog = ViewerDialog.Rename
                        })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Eliminar", color = MaterialTheme.colorScheme.error) }, onClick = {
                            menuOpen = false; dialog = ViewerDialog.Delete
                        })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            SummaryRow(track, stats.distanceM, stats.minRelM, stats.maxRelM)
            busy?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp))
                val p = busyProgress
                if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Viewer3D(controller, onPointSelected = { _, i -> selected = i }, modifier = Modifier.fillMaxSize())
                controller.lastError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                }
            }
            ViewerControls(
                viewMode = viewMode,
                onViewMode = { viewMode = it; controller.setView(it) },
                exaggeration = exaggeration,
                onExaggeration = { if (it != exaggeration) { exaggeration = it; controller.setExaggeration(it) } },
                showMap = showMap,
                onShowMap = { showMap = it; controller.setMapVisible(it) },
                waterOn = waterOn,
                onWaterOn = {
                    waterOn = it
                    if (it && water !in stats.minRelM..stats.maxRelM) water = stats.minRelM + (stats.maxRelM - stats.minRelM) * 0.25
                    controller.setWaterLevel(if (it) water else null)
                },
                water = water,
                onWater = { water = it; controller.setWaterLevel(it) },
                waterRange = stats.minRelM..stats.maxRelM,
                waterInfo = if (samples.size > 1) {
                    val below = distanceBelow(dList, hList, water)
                    String.format(
                        Locale.US, "%.0f %% del recorrido (%s) queda bajo %s",
                        100 * below / stats.distanceM.coerceAtLeast(1.0), Fmt.distance(below), Fmt.height1(water),
                    )
                } else null,
            )
            HeightLegend(stats.minRelM, stats.maxRelM, Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
            ProfileChart(
                series = listOf(ProfileSeries(dList, hList)),
                scaleMin = stats.minRelM,
                scaleMax = stats.maxRelM,
                selectedIndex = selected,
                waterLevel = if (waterOn) water else null,
                onSelect = ::select,
                modifier = Modifier.fillMaxWidth().height(140.dp).padding(horizontal = 8.dp),
            )
            SelectedInfo(samples, selected)
        }
    }

    when (dialog) {
        ViewerDialog.Rename -> RenameDialog(track?.name.orEmpty(), onDismiss = { dialog = null }) { name ->
            dialog = null
            scope.launch { repo.rename(trackId, name) }
        }
        ViewerDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("¿Eliminar track?") },
            text = { Text("Se borran el recorrido y todas sus muestras. No se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    scope.launch { repo.delete(trackId); onBack() }
                }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
        )
        ViewerDialog.LoopClosure -> {
            val gap = PostProcessing.loopGapM(samples)
            val end = samples.lastOrNull()?.altitudeRelM
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Cierre de bucle") },
                text = {
                    Text(
                        "Si terminaste en el mismo lugar donde empezaste, la altura final debería ser 0 m. " +
                            "La diferencia (${Fmt.height(end)}) es deriva del barómetro por cambio de clima y se " +
                            "reparte linealmente en el tiempo.\n\n" +
                            "Distancia entre inicio y fin: ${gap?.let { Fmt.distance(it) } ?: "—"}." +
                            if ((gap ?: 0.0) > 60) "\n\n⚠ El final está lejos del inicio: aplicalo sólo si el inicio y el fin están a la misma altura real." else ""
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = null
                        scope.launch {
                            val err = repo.applyLoopClosure(trackId)
                            snackbar.showSnackbar(String.format(Locale.US, "Corregido: %+.2f m repartidos", err))
                        }
                    }) { Text("Aplicar") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
            )
        }
        ViewerDialog.Dem -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Altura desde DEM (online)") },
            text = {
                Text(
                    "Este track no tiene barómetro. Se puede consultar un modelo digital de elevación " +
                        "público (SRTM 30 m, OpenTopoData) y usarlo como altura relativa.\n\n" +
                        "• Envía coordenadas del recorrido a api.opentopodata.org.\n" +
                        "• Resolución 30 m y error de varios metros: útil para tendencias de barrio, no para " +
                        "diferencias de 1 m.\n• Límite público: 1000 consultas/día."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    scope.launch {
                        busy = "Consultando DEM…"; busyProgress = 0f
                        val r = runCatching {
                            val s = repo.getSamples(trackId)
                            val dem = DemClient().elevationsForTrack(s) { p -> busyProgress = p }
                            repo.applyDem(trackId, dem, replaceRelative = true)
                        }
                        busy = null; busyProgress = null
                        snackbar.showSnackbar(r.fold({ "Altura DEM aplicada" }, { "DEM: ${it.message}" }))
                    }
                }) { Text("Consultar") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancelar") } },
        )
        ViewerDialog.Compare -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Comparar con…") },
            text = {
                val others = allTracks.filter { it.id != trackId }
                if (others.isEmpty()) Text("No hay otros tracks guardados.")
                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(others, key = { it.id }) { t ->
                        Column(
                            Modifier.fillMaxWidth().clickable { dialog = null; onCompare(trackId, t.id) }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(t.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${Fmt.date(t.startedAt)} · ${Fmt.distance(t.distanceM)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Cerrar") } },
        )
        ViewerDialog.Maps -> OfflineMapsDialog(onDismiss = { dialog = null })
        null -> Unit
    }
}

private enum class ViewerDialog { Rename, Delete, LoopClosure, Dem, Compare, Maps }

private fun fileBase(t: TrackEntity?): String =
    (t?.name ?: "track").replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifEmpty { "track" }

@Composable
private fun SummaryRow(track: TrackEntity?, distance: Double, min: Double, max: Double) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Distancia", Fmt.distance(distance))
            Stat("Mínimo", Fmt.height(min), Palette.low)
            Stat("Máximo", Fmt.height(max), Palette.high)
            Stat("Desnivel", String.format(Locale.US, "%.2f m", max - min))
        }
        track?.let {
            val note = when (it.altitudeSource) {
                AltitudeSource.BAROMETER -> "Fuente: barómetro" +
                    (it.loopClosureM?.let { c -> String.format(Locale.US, " · deriva corregida %+.2f m", c) } ?: "")
                AltitudeSource.GPS -> "Fuente: GNSS · ⚠ precisión vertical ±5–15 m: usar sólo como tendencia"
                AltitudeSource.DEM -> "Fuente: DEM SRTM 30 m · tendencia de barrio"
                AltitudeSource.IMPORTED -> "Fuente: archivo importado"
            }
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

@Composable
private fun SelectedInfo(samples: List<SampleEntity>, selected: Int?) {
    val s = selected?.let { samples.getOrNull(it) }
    val context = LocalContext.current
    val text = if (s == null) "Tocá el perfil o el track 3D para ver un punto"
    else buildString {
        append("${Fmt.distance(s.distanceM)} · ${Fmt.height(s.altitudeRelM)} · ${Fmt.time(s.timestamp)}")
        s.speedMps?.let { append(String.format(Locale.US, " · %.0f km/h", it * 3.6)) }
        s.pressureHpa?.let { append(String.format(Locale.US, " · %.2f hPa", it)) }
        append(String.format(Locale.US, "\n%.6f, %.6f", s.lat, s.lon))
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (s == null) MaterialTheme.colorScheme.onSurfaceVariant else Palette.highlight,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp),
        )
        if (s != null) TextButton(onClick = {
            // Abre el punto en Google Maps (o cualquier app de mapas instalada).
            val geo = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f", s.lat, s.lon, s.lat, s.lon)
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(geo)))
            }
        }) { Text("Ver en Maps") }
    }
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renombrar") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

