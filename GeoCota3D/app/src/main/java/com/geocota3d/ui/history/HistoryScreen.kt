package com.geocota3d.ui.history

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.data.TrackEntity
import com.geocota3d.io.GeoJsonImporter
import com.geocota3d.io.GpxImporter
import com.geocota3d.ui.Fmt
import com.geocota3d.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onCompare: (Long, Long) -> Unit) {
    val context = LocalContext.current
    val repo = (context.applicationContext as GeoCotaApp).repository
    val tracks by remember { repo.observeTracks() }.collectAsStateWithLifecycle(emptyList())
    val selection = remember { mutableStateListOf<Long>() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val name = displayName(context, uri) ?: "Importado"
                    val base = name.substringBeforeLast('.')
                    val imported = context.contentResolver.openInputStream(uri)?.use { raw ->
                        val input = BufferedInputStream(raw)
                        input.mark(64)
                        val head = ByteArray(64)
                        val n = input.read(head)
                        input.reset()
                        val text = String(head, 0, maxOf(n, 0), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
                        if (text.startsWith("{")) GeoJsonImporter.read(input, base) else GpxImporter.read(input, base)
                    } ?: error("No se pudo abrir el archivo")
                    repo.importTrack(
                        TrackEntity(
                            name = imported.name,
                            startedAt = imported.startedAt,
                            endedAt = imported.samples.last().timestamp,
                            altitudeSource = imported.source,
                            basePressureHpa = imported.basePressureHpa,
                            refLat = imported.samples.first().lat,
                            refLon = imported.samples.first().lon,
                        ),
                        imported.samples,
                    ) to imported.samples.size
                }
            }
            result.fold(
                { (id, n) ->
                    val r = snackbar.showSnackbar("Importados $n puntos", actionLabel = "Abrir")
                    if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) onOpen(id)
                },
                { snackbar.showSnackbar("No se pudo importar: ${it.message}") },
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (selection.isEmpty()) "Historial" else "${selection.size} seleccionado(s)") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.Add, "Importar GPX / GeoJSON")
                    }
                },
            )
        },
        floatingActionButton = {
            if (selection.size == 2) {
                ExtendedFloatingActionButton(onClick = {
                    val (a, b) = selection.toList()
                    selection.clear()
                    onCompare(a, b)
                }) { Text("Comparar 2 tracks") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (tracks.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Todavía no hay tracks.\nGrabá uno o importá un GPX/GeoJSON con +.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        Column(Modifier.padding(pad)) {
            Text(
                "Tocá para abrir · mantené presionado para elegir 2 y compararlos",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tracks, key = { it.id }) { t ->
                    val selected = t.id in selection
                    TrackRow(
                        t, selected,
                        onClick = {
                            if (selection.isNotEmpty()) toggle(selection, t.id) else onOpen(t.id)
                        },
                        onLongClick = { toggle(selection, t.id) },
                    )
                }
            }
        }
    }
}

private fun toggle(sel: MutableList<Long>, id: Long) {
    if (id in sel) sel.remove(id) else {
        if (sel.size >= 2) sel.removeAt(0)
        sel.add(id)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(t: TrackEntity, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
            else MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.padding(end = 12.dp)
                    .background(Brush.verticalGradient(listOf(Palette.high, Color(0xFFFEE08B), Palette.low)))
                    .padding(horizontal = 3.dp, vertical = 22.dp)
            )
            Column(Modifier.weight(1f)) {
                Text(t.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${Fmt.date(t.startedAt)} · ${Fmt.distance(t.distanceM)} · ${t.sampleCount} pts · ${Fmt.source(t.altitudeSource)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("mín ${Fmt.height1(t.minRelAltM)}", color = Palette.low, style = MaterialTheme.typography.bodySmall)
                    Text("máx ${Fmt.height1(t.maxRelAltM)}", color = Palette.high, style = MaterialTheme.typography.bodySmall)
                    Text(
                        String.format(Locale.US, "desnivel %.1f m", t.maxRelAltM - t.minRelAltM),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (!t.finished) Text("incompleto", color = Palette.warn, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
