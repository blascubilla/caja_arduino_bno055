package com.geocota3d.ui.compare

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.compare.CmpPoint
import com.geocota3d.compare.ComparisonResult
import com.geocota3d.compare.TrackComparator
import com.geocota3d.data.SampleEntity
import com.geocota3d.data.TrackEntity
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.components.HeightLegend
import com.geocota3d.ui.components.ProfileChart
import com.geocota3d.ui.components.ProfileSeries
import com.geocota3d.ui.theme.Palette
import com.geocota3d.ui.viewer.ViewMode
import com.geocota3d.ui.viewer.Viewer3D
import com.geocota3d.ui.viewer.ViewerControls
import com.geocota3d.ui.viewer.ViewerController
import com.geocota3d.ui.viewer.ViewerPayload
import com.geocota3d.ui.viewer.ViewerTrack
import com.geocota3d.ui.viewer.distanceBelow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private class CompareData(
    val a: TrackEntity,
    val b: TrackEntity,
    val sa: List<SampleEntity>,
    val sb: List<SampleEntity>,
    val result: ComparisonResult,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(trackA: Long, trackB: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val repo = app.repository
    val settings by app.settings.state.collectAsStateWithLifecycle()

    var data by remember { mutableStateOf<Result<CompareData>?>(null) }
    LaunchedEffect(trackA, trackB) {
        data = runCatching {
            withContext(Dispatchers.Default) {
                val a = repo.getTrack(trackA) ?: error("Track A no encontrado")
                val b = repo.getTrack(trackB) ?: error("Track B no encontrado")
                val sa = repo.getSamples(trackA)
                val sb = repo.getSamples(trackB)
                val res = TrackComparator().compare(
                    sa.map { CmpPoint(it.lat, it.lon, it.altitudeRelM, it.distanceM) },
                    sb.map { CmpPoint(it.lat, it.lon, it.altitudeRelM, it.distanceM) },
                )
                CompareData(a, b, sa, sb, res)
            }
        }
    }

    val controller = remember { ViewerController() }
    var exaggeration by rememberSaveable { mutableFloatStateOf(settings.defaultExaggeration) }
    var viewMode by rememberSaveable { mutableStateOf(ViewMode.ORBIT) }
    var showMap by rememberSaveable { mutableStateOf(settings.showMapTiles) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var waterOn by remember { mutableStateOf(false) }
    var water by remember { mutableDoubleStateOf(0.0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Comparar tracks") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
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
        val res = d.result
        val dA = remember(d) { d.sa.map { it.distanceM } }
        val hA = remember(d) { d.sa.map { it.altitudeRelM } }
        // B alineado proyectado sobre el eje de distancia de A (NaN donde no se superponen).
        val hB = remember(d) {
            d.sa.indices.map { i -> res.matchIndexB[i].let { j -> if (j >= 0) d.sb[j].altitudeRelM + res.offsetBtoA else Double.NaN } }
        }
        val all = hA + hB.filter { !it.isNaN() }
        val min = all.minOrNull() ?: 0.0
        val max = all.maxOrNull() ?: 1.0

        LaunchedEffect(controller.ready, d) {
            if (!controller.ready) return@LaunchedEffect
            controller.load(
                ViewerPayload.build(
                    listOf(
                        ViewerTrack(d.a.name, ViewerPayload.fromSamples(d.sa),
                            zeroIndex = ViewerPayload.zeroIndex(d.sa, d.a.refLat, d.a.refLon)),
                        ViewerTrack(d.b.name, ViewerPayload.fromSamples(d.sb, res.offsetBtoA), secondary = true),
                    ),
                    exaggeration, showMap, keepCamera = false,
                    critical = res.segments.take(8),
                )
            )
        }

        Column(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(18.dp).height(3.dp).padding(0.dp)) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(Color.White) }
                    }
                    Text(" A: ${d.a.name} (${Fmt.date(d.a.startedAt)})", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(18.dp).height(3.dp)) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawRect(Color(0xFF8FB8FF)) }
                    }
                    Text(" B: ${d.b.name} (${Fmt.date(d.b.startedAt)}) — muro translúcido", style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    String.format(
                        Locale.US,
                        "Superposición %.0f %% · B ajustado %+.2f m a la referencia de A · repetibilidad ±%.2f m",
                        res.overlapFraction * 100, res.offsetBtoA, res.repeatabilityM,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (res.overlapFraction < 0.2) {
                    Text(
                        "⚠ Los recorridos casi no pasan por los mismos lugares (radio ${TrackComparator().matchRadiusM.toInt()} m).",
                        color = Palette.warn, style = MaterialTheme.typography.bodySmall,
                    )
                } else if (res.repeatabilityM > 1.0) {
                    Text(
                        "⚠ Las dos mediciones difieren bastante entre sí: revisá deriva o usá cierre de bucle en cada una.",
                        color = Palette.warn, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Viewer3D(controller, onPointSelected = { t, i -> if (t == 0) selected = i }, modifier = Modifier.fillMaxSize())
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
                waterInfo = if (dA.size > 1) "Tramo de A bajo ese nivel: ${Fmt.distance(distanceBelow(dA, hA, water))}" else null,
            )
            HeightLegend(min, max, Modifier.padding(horizontal = 12.dp))
            ProfileChart(
                series = listOf(ProfileSeries(dA, hA), ProfileSeries(dA, hB, primary = false, color = Color(0xFF8FB8FF))),
                scaleMin = min, scaleMax = max,
                selectedIndex = selected,
                waterLevel = if (waterOn) water else null,
                onSelect = { i -> selected = i; controller.highlight(0, i) },
                modifier = Modifier.fillMaxWidth().height(130.dp).padding(horizontal = 8.dp),
            )
            Text(
                "Tramos críticos recurrentes (bajos en ambos días)",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            if (res.segments.isEmpty()) {
                Text(
                    "No hay tramos que estén en el 25 % más bajo en los dos recorridos.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            LazyColumn(Modifier.heightIn(max = 140.dp)) {
                itemsIndexed(res.segments) { k, s ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { selected = s.indexA; controller.highlight(0, s.indexA) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("${k + 1}.", color = Palette.warn, modifier = Modifier.width(24.dp))
                        Text(
                            "${Fmt.distance(s.startDistanceM)} – ${Fmt.distance(s.endDistanceM)}  ·  mínimo ${Fmt.height(s.minHeightM)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
