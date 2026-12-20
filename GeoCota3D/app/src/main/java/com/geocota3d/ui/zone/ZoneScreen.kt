package com.geocota3d.ui.zone

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.compare.CmpPoint
import com.geocota3d.compare.ZoneAligner
import com.geocota3d.compare.ZoneAlignment
import com.geocota3d.compare.ZoneLowPoint
import com.geocota3d.compare.ZoneTrackInput
import com.geocota3d.data.SampleEntity
import com.geocota3d.data.TrackEntity
import com.geocota3d.io.TrackSharer
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.components.HeightLegend
import com.geocota3d.ui.theme.Palette
import com.geocota3d.ui.viewer.ViewMode
import com.geocota3d.ui.viewer.Viewer3D
import com.geocota3d.ui.viewer.ViewerControls
import com.geocota3d.ui.viewer.ViewerController
import com.geocota3d.ui.viewer.ViewerMarker
import com.geocota3d.ui.viewer.ViewerPayload
import com.geocota3d.ui.viewer.ViewerTrack
import com.geocota3d.ui.viewer.distanceBelow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private class ZoneData(
    /** Tracks alineados, con la referencia primero (en el mismo orden que en el visor). */
    val aligned: List<Triple<TrackEntity, List<SampleEntity>, Double>>,
    val unaligned: List<TrackEntity>,
    val alignment: ZoneAlignment,
    val lows: List<ZoneLowPoint>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoneScreen(trackIds: List<Long>, onBack: () -> Unit, onOpenTrack: (Long) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val repo = app.repository
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var data by remember { mutableStateOf<Result<ZoneData>?>(null) }
    LaunchedEffect(trackIds) {
        data = runCatching {
            withContext(Dispatchers.Default) {
                val loaded = trackIds.mapNotNull { id -> repo.getTrack(id)?.let { it to repo.getSamples(id) } }
                    .filter { it.second.isNotEmpty() }
                require(loaded.isNotEmpty()) { "Los tracks elegidos no tienen puntos" }
                val inputs = loaded.map { (t, s) ->
                    ZoneTrackInput(t.id, s.map { CmpPoint(it.lat, it.lon, it.altitudeRelM, it.distanceM) })
                }
                val aligner = ZoneAligner()
                val al = aligner.align(inputs)
                val aligned = loaded.filter { al.offsets[it.first.id] != null }
                    .sortedByDescending { it.first.id == al.referenceId }
                    .map { (t, s) -> Triple(t, s, al.offsets[t.id]!!) }
                val unaligned = loaded.filter { al.offsets[it.first.id] == null }.map { it.first }
                ZoneData(aligned, unaligned, al, aligner.lowPoints(inputs, al, count = 8))
            }
        }
    }

    val controller = remember { ViewerController() }
    var exaggeration by rememberSaveable { mutableFloatStateOf(settings.defaultExaggeration) }
    var viewMode by rememberSaveable { mutableStateOf(ViewMode.TOP) }
    var showMap by rememberSaveable { mutableStateOf(settings.showMapTiles) }
    var waterOn by remember { mutableStateOf(false) }
    var water by remember { mutableDoubleStateOf(0.0) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mapa de zona (${trackIds.size} tracks)") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                actions = {
                    IconButton(onClick = { scope.launch { TrackSharer.share(context, repo, trackIds) } }) {
                        Icon(Icons.Default.Share, "Compartir todos")
                    }
                },
            )
        },
    ) { pad ->
        val r = data
        if (r == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val d = r.getOrElse {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Error: ${it.message}", color = MaterialTheme.colorScheme.error)
            }
            return@Scaffold
        }
        val heights = d.aligned.flatMap { (_, s, off) -> s.map { it.altitudeRelM + off } }
        val min = heights.minOrNull() ?: 0.0
        val max = heights.maxOrNull() ?: 1.0
        val totalDistance = d.aligned.sumOf { it.second.last().distanceM }

        LaunchedEffect(controller.ready, d) {
            if (!controller.ready) return@LaunchedEffect
            val tracks = d.aligned.map { (t, s, off) ->
                ViewerTrack(t.name, ViewerPayload.fromSamples(s, off), zone = true)
            }
            val markers = d.lows.mapIndexed { i, p ->
                ViewerMarker(p.lat, p.lon, p.h, "Bajo ${i + 1} ${Fmt.height1(p.h)}", 0xD7191C)
            }.toMutableList()
            d.aligned.flatMap { (_, s, off) -> s.map { it to off } }.maxByOrNull { (smp, off) -> smp.altitudeRelM + off }
                ?.let { (smp, off) -> markers += ViewerMarker(smp.lat, smp.lon, smp.altitudeRelM + off, "MÁX ${Fmt.height1(smp.altitudeRelM + off)}", 0x2B83BA) }
            controller.load(ViewerPayload.build(tracks, exaggeration, showMap, keepCamera = false, markers = markers))
            if (viewMode != ViewMode.ORBIT) controller.setView(viewMode)
        }

        Column(Modifier.padding(pad).fillMaxSize()) {
            Text(
                "0 m de la zona = inicio de \"${d.aligned.first().first.name}\". " +
                    "Los demás recorridos se ajustan por las calles que comparten.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Viewer3D(controller, onPointSelected = { t, i -> selected = t to i }, modifier = Modifier.fillMaxSize())
            }
            ViewerControls(
                viewMode = viewMode, onViewMode = { viewMode = it; controller.setView(it) },
                exaggeration = exaggeration,
                onExaggeration = { if (it != exaggeration) { exaggeration = it; controller.setExaggeration(it) } },
                showMap = showMap, onShowMap = { showMap = it; controller.setMapVisible(it) },
                waterOn = waterOn,
                onWaterOn = {
                    waterOn = it
                    if (it && water !in min..max) water = min + (max - min) * 0.25
                    controller.setWaterLevel(if (it) water else null)
                },
                water = water, onWater = { water = it; controller.setWaterLevel(it) },
                waterRange = min..max,
                waterInfo = if (totalDistance > 0) {
                    val below = d.aligned.sumOf { (_, s, off) ->
                        distanceBelow(s.map { it.distanceM }, s.map { it.altitudeRelM + off }, water)
                    }
                    String.format(Locale.US, "%.0f %% de lo recorrido en la zona (%s) queda bajo %s",
                        100 * below / totalDistance, Fmt.distance(below), Fmt.height1(water))
                } else null,
            )
            HeightLegend(min, max, Modifier.padding(horizontal = 12.dp))
            selected?.let { (ti, i) ->
                val (t, s, off) = d.aligned.getOrNull(ti) ?: return@let
                val smp = s.getOrNull(i) ?: return@let
                PointRow(
                    "${t.name}${t.author?.let { " · $it" } ?: ""} · ${Fmt.height(smp.altitudeRelM + off)}",
                    smp.lat, smp.lon,
                )
            }
            LazyColumn(Modifier.heightIn(max = 220.dp)) {
                item { Section("Puntos más bajos de la zona") }
                itemsIndexed(d.lows) { k, p ->
                    val ti = d.aligned.indexOfFirst { it.first.id == p.trackId }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { selected = ti to p.index; controller.highlight(ti, p.index) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${k + 1}.", color = Palette.low, modifier = Modifier.width(24.dp))
                        Text(
                            "${Fmt.height(p.h)} · visto en ${p.tracksNearby} recorrido(s)" +
                                if (p.tracksNearby >= 2) " ✔ confirmado" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider()
                }
                item { Section("Recorridos") }
                itemsIndexed(d.aligned) { k, (t, s, off) ->
                    TrackLine(
                        "${t.name}${t.author?.let { " · de $it" } ?: ""}",
                        if (k == 0) "referencia (0 m) · ${Fmt.distance(s.last().distanceM)}"
                        else String.format(Locale.US, "ajuste %+.2f m · %d pts en común · %s",
                            off, d.alignment.sharedPoints[t.id] ?: 0, Fmt.distance(s.last().distanceM)),
                    ) { onOpenTrack(t.id) }
                }
                if (d.unaligned.isNotEmpty()) {
                    item {
                        Text(
                            "⚠ Sin calles en común con el resto (no se pueden comparar sus alturas): " +
                                "grabá un tramo que los una, por ejemplo pasando por el mismo punto de partida.",
                            color = Palette.warn,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    itemsIndexed(d.unaligned) { _, t ->
                        TrackLine("${t.name}${t.author?.let { " · de $it" } ?: ""}", "no incluido") { onOpenTrack(t.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun TrackLine(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

@Composable
private fun PointRow(text: String, lat: Double, lon: Double) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text(
            text + String.format(Locale.US, "\n%.6f, %.6f", lat, lon),
            style = MaterialTheme.typography.bodySmall,
            color = Palette.highlight,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = {
            val geo = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f", lat, lon, lat, lon)
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geo))) }
        }) { Text("Ver en Maps") }
    }
}
