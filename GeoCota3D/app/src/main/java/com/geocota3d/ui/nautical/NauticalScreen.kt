package com.geocota3d.ui.nautical

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.charts.ChartInfo
import com.geocota3d.charts.ChartKind
import com.geocota3d.io.ImportOutcome
import com.geocota3d.io.TrackImporter
import com.geocota3d.ui.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Sección "Carta náutica": cartas Mapsforge (.map) instaladas + tracks GPX para ver sobre ellas
 * con su elevación o la profundidad de carta a lo largo del recorrido.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NauticalScreen(onBack: () -> Unit, onOpenTrack: (Long) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val charts by app.charts.charts.collectAsStateWithLifecycle()
    val tracks by remember { app.repository.observeTracks() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val chartPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "Importando cartas…"
            val res = withContext(Dispatchers.IO) {
                uris.map { u -> runCatching { app.charts.import(context, u) } }
            }
            busy = null
            val ok = res.mapNotNull { it.getOrNull() }.flatten()
            val bad = res.mapNotNull { it.exceptionOrNull()?.message }
            message = buildString {
                append("Cartas importadas: ${ok.size}")
                if (ok.isNotEmpty()) append(" (${ok.joinToString()})")
                bad.forEach { append("\n✘ $it") }
            }
        }
    }
    val gpxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "Importando GPX…"
            val res = TrackImporter.importAll(context, app.repository, uris)
            busy = null
            message = TrackImporter.summary(res)
            res.filterIsInstance<ImportOutcome.Imported>().singleOrNull()?.let { onOpenTrack(it.trackId) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Carta náutica") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Cómo funciona", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "1. Importá tus cartas Mapsforge (.map) o el .zip que las contiene.\n" +
                                "2. Importá un GPX (o elegí un track grabado).\n" +
                                "3. Se ve el recorrido sobre la carta. Arriba elegís la altura: la relativa " +
                                "del sensor, la elevación que trae el GPX o la profundidad de carta según los sondeos.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { chartPicker.launch(arrayOf("*/*")) }, enabled = busy == null) {
                                Text("Importar cartas")
                            }
                            OutlinedButton(onClick = { gpxPicker.launch(arrayOf("*/*")) }, enabled = busy == null) {
                                Text("Importar GPX")
                            }
                        }
                        busy?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
                    }
                }
            }
            item { Text("Cartas instaladas (${charts.size})", style = MaterialTheme.typography.titleSmall) }
            if (charts.isEmpty()) {
                item { Text("Ninguna todavía.", style = MaterialTheme.typography.bodySmall) }
            }
            items(charts, key = { it.file.path }) { c -> ChartRow(c) { app.charts.delete(c) } }
            if (charts.none { it.kind == ChartKind.SOUNDINGS } && charts.isNotEmpty()) {
                item {
                    Text(
                        "⚠ Falta un archivo de sondeos: sin él no se puede calcular la profundidad a lo largo del track.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item {
                Text(
                    "La profundidad es la de la carta (sondeos con su fecha y plano de referencia), interpolada " +
                        "entre los sondeos cercanos. No es la profundidad real del día: depende de la altura del río. " +
                        "Usala como referencia, nunca en lugar de la ecosonda ni de las cartas oficiales.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { Text("Tracks: tocá uno para verlo sobre la carta", style = MaterialTheme.typography.titleSmall) }
            items(tracks, key = { it.id }) { t ->
                Column(Modifier.fillMaxWidth().clickable { onOpenTrack(t.id) }.padding(vertical = 8.dp)) {
                    Text(t.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${Fmt.date(t.startedAt)} · ${Fmt.distance(t.distanceM)} · ${Fmt.source(t.altitudeSource)}" +
                            (t.author?.let { " · de $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ChartRow(c: ChartInfo, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.bodyMedium)
            Text(
                String.format(
                    Locale.US, "%s · lat %.1f…%.1f · lon %.1f…%.1f · %.1f MB",
                    c.kind.label, c.minLat, c.maxLat, c.minLon, c.maxLon, c.sizeBytes / 1048576.0,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Borrar ${c.name}") }
    }
    HorizontalDivider()
}
