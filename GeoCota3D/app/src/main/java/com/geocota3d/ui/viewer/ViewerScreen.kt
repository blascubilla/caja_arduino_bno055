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
fun ViewerScreen(
    trackId: Long,
    onBack: () -> Unit,
    onCompare: (Long, Long) -> Unit,
    nautical: Boolean = false,
) {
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

    // ---- Fuente de altura: relativa (sensor), elevación del GPX o profundidad de carta.
    val charts by app.charts.charts.collectAsStateWithLifecycle()
    val useCharts = nautical && charts.any { it.kind != com.geocota3d.charts.ChartKind.WORLD }
    val soundingFiles = remember(charts) { app.charts.soundingFiles }
    var depth by remember(samples, soundingFiles) { mutableStateOf<List<com.geocota3d.charts.DepthEstimate>?>(null) }
    var wantDepth by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(samples, soundingFiles, wantDepth) {
        // Sólo si el usuario pide la profundidad de carta (opcional).
        if (!wantDepth || samples.isEmpty() || soundingFiles.isEmpty()) return@LaunchedEffect
        busy = "Calculando profundidad de carta…"; busyProgress = null
        depth = runCatching {
            withContext(Dispatchers.Default) {
                com.geocota3d.charts.Soundings.alongTrack(soundingFiles, samples.map { it.lat to it.lon })
            }
        }.getOrNull()
        busy = null
    }
    val gpxHasEle = remember(samples) { samples.count { it.altitudeRawGps != null } >= 2 }
    val eleList = remember(samples) { samples.map { it.altitudeRawGps ?: it.demAltitudeM ?: Double.NaN } }
    val depthList = remember(depth) { depth?.map { it.depthM } }
    val available = buildList {
        add(HeightSource.RELATIVE)
        if (eleList.count { !it.isNaN() } >= 2) add(HeightSource.GPX_ELE)
        if (soundingFiles.isNotEmpty()) add(HeightSource.DEPTH)
    }
    var source by rememberSaveable { mutableStateOf(HeightSource.RELATIVE) }
    LaunchedEffect(available.size, nautical) {
        // En la carta náutica se muestra la elevación del track apenas exista.
        if (nautical && source == HeightSource.RELATIVE && HeightSource.GPX_ELE in available) source = HeightSource.GPX_ELE
        if (source !in available) source = HeightSource.RELATIVE
    }

    val dList = remember(samples) { samples.map { it.distanceM } }
    val hList = remember(samples, source, depthList) {
        when (source) {
            HeightSource.RELATIVE -> samples.map { it.altitudeRelM }
            HeightSource.GPX_ELE -> eleList
            HeightSource.DEPTH -> depthList ?: samples.map { Double.NaN }
        }
    }
    val hFilled = remember(hList) { Series.fillGaps(hList) ?: hList.map { 0.0 } }
    val (hMin, hMax) = remember(hList) { Series.minMax(hList) }
    val stats = remember(samples, hList) {
        PostProcessing.stats(samples).copy(minRelM = hMin, maxRelM = hMax)
    }
    val points = remember(samples, hFilled) {
        samples.mapIndexed { i, s -> com.geocota3d.recording.LivePoint(s.lat, s.lon, hFilled[i], s.distanceM) }
    }
    val zeroIdx = remember(samples, track?.refLat, track?.refLon) {
        ViewerPayload.zeroIndex(samples, track?.refLat, track?.refLon)
    }

    LaunchedEffect(controller.ready, points, useCharts) {
        if (!controller.ready || points.isEmpty()) return@LaunchedEffect
        controller.load(
            ViewerPayload.build(
                listOf(ViewerTrack(track?.name ?: "", points, zeroIndex = zeroIdx, zone = source != HeightSource.RELATIVE)),
                exaggeration, showMap, keepCamera = loadedOnce,
                tileUrl = if (useCharts) ViewerPayload.CHART_TILES else ViewerPayload.OSM_TILES,
                attribution = if (useCharts) ViewerPayload.CHART_ATTRIBUTION else ViewerPayload.OSM_ATTRIBUTION,
                markers = if (source == HeightSource.RELATIVE) emptyList() else extremeMarkers(samples, hList, source),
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
            SummaryRow(track, stats.distanceM, stats.minRelM, stats.maxRelM, source)
            if (available.size > 1 || nautical) {
                SourceChips(available, source, onSelect = {
                    source = it
                    if (it == HeightSource.DEPTH) wantDepth = true
                })
            }
            if (source == HeightSource.GPX_ELE && !gpxHasEle) {
                Text(
                    "Elevación: modelo DEM SRTM 30 m (el GPX no trae elevación). Sobre ríos anchos " +
                        "muestra el nivel aproximado del agua; es una tendencia, no una medición.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            if (HeightSource.GPX_ELE !in available && samples.size > 1 && busy == null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = { dialog = ViewerDialog.Dem },
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) { Text("Este GPX no trae elevación · obtenerla del DEM (online)") }
            }
            depthList?.let { dl ->
                if (source == HeightSource.DEPTH) {
                    val ok = dl.count { !it.isNaN() }
                    val shallow = dl.indices.filter { !dl[it].isNaN() }.minByOrNull { dl[it] }
                    Text(
                        String.format(
                            Locale.US, "Menor profundidad de carta en la ruta: %.1f m a %s · con sondeos cerca: %d %%",
                            shallow?.let { dl[it] } ?: Double.NaN,
                            shallow?.let { Fmt.distance(samples[it].distanceM) } ?: "—",
                            100 * ok / dl.size.coerceAtLeast(1),
                        ),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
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
            HeightLegend(
                stats.minRelM, stats.maxRelM, Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                lowLabel = source.lowLabel, highLabel = source.highLabel,
            )
            ProfileChart(
                series = listOf(ProfileSeries(dList, hList)),
                scaleMin = stats.minRelM,
                scaleMax = stats.maxRelM,
                selectedIndex = selected,
                waterLevel = if (waterOn) water else null,
                onSelect = ::select,
                modifier = Modifier.fillMaxWidth().height(140.dp).padding(horizontal = 8.dp),
            )
            SelectedInfo(samples, selected, depth)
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
                    "Este track no tiene barómetro ni elevación propia. Se puede consultar un modelo digital " +
                        "de elevación público (SRTM 30 m, OpenTopoData): se guarda como elevación del track " +
                        "y también como altura relativa al inicio.\n\n" +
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
private fun SummaryRow(track: TrackEntity?, distance: Double, min: Double, max: Double, source: HeightSource) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Distancia", Fmt.distance(distance))
            when (source) {
                HeightSource.DEPTH -> {
                    Stat("Menor prof.", String.format(Locale.US, "%.1f m", min), Palette.low)
                    Stat("Mayor prof.", String.format(Locale.US, "%.1f m", max), Palette.high)
                }
                HeightSource.GPX_ELE -> {
                    Stat("Elev. mín.", String.format(Locale.US, "%.1f m", min), Palette.low)
                    Stat("Elev. máx.", String.format(Locale.US, "%.1f m", max), Palette.high)
                }
                HeightSource.RELATIVE -> {
                    Stat("Mínimo", Fmt.height(min), Palette.low)
                    Stat("Máximo", Fmt.height(max), Palette.high)
                }
            }
            Stat(if (source == HeightSource.DEPTH) "Rango" else "Desnivel", String.format(Locale.US, "%.2f m", max - min))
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
private fun SelectedInfo(samples: List<SampleEntity>, selected: Int?, depth: List<com.geocota3d.charts.DepthEstimate>?) {
    val s = selected?.let { samples.getOrNull(it) }
    val context = LocalContext.current
    val text = if (s == null) "Tocá el perfil o el track 3D para ver un punto"
    else buildString {
        append("${Fmt.distance(s.distanceM)} · ${Fmt.height(s.altitudeRelM)} · ${Fmt.time(s.timestamp)}")
        s.speedMps?.let { append(String.format(Locale.US, " · %.0f km/h", it * 3.6)) }
        s.pressureHpa?.let { append(String.format(Locale.US, " · %.2f hPa", it)) }
        s.altitudeRawGps?.let { append(String.format(Locale.US, " · elev. GPX %.1f m", it)) }
        depth?.getOrNull(selected!!)?.let { d ->
            if (!d.depthM.isNaN()) {
                append(String.format(Locale.US, " · prof. carta %.1f m (sondeo a %.0f m)", d.depthM, d.nearestM))
            } else append(" · sin sondeos cerca")
        }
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


@Composable
private fun SourceChips(available: List<HeightSource>, source: HeightSource, onSelect: (HeightSource) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text("Altura:", style = MaterialTheme.typography.labelMedium)
        HeightSource.entries.forEach { h ->
            androidx.compose.material3.FilterChip(
                selected = source == h,
                enabled = h in available,
                onClick = { onSelect(h) },
                label = { Text(h.label, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

/** Pines de mínimo y máximo de la serie elegida (profundidad o elevación GPX). */
private fun extremeMarkers(samples: List<SampleEntity>, h: List<Double>, source: HeightSource): List<ViewerMarker> {
    val ok = h.indices.filter { !h[it].isNaN() }
    if (ok.isEmpty()) return emptyList()
    val lo = ok.minBy { h[it] }
    val hi = ok.maxBy { h[it] }
    val (loText, hiText) = when (source) {
        HeightSource.DEPTH -> "MENOR PROF." to "MAYOR PROF."
        else -> "MÍN" to "MÁX"
    }
    return listOf(
        ViewerMarker(samples[lo].lat, samples[lo].lon, h[lo], String.format(Locale.US, "%s %.1f m", loText, h[lo]), 0xD7191C),
        ViewerMarker(samples[hi].lat, samples[hi].lon, h[hi], String.format(Locale.US, "%s %.1f m", hiText, h[hi]), 0x2B83BA),
    )
}
