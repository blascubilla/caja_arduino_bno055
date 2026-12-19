package com.geocota3d.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.geocota3d.GeoCotaApp
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.geocota3d.map.OfflineMap
import com.geocota3d.map.TileEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Gestión de mapas offline: importar/borrar .mbtiles y ver/vaciar la caché de teselas. */
@Composable
fun OfflineMapsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tiles = (context.applicationContext as GeoCotaApp).tiles
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var maps by remember { mutableStateOf<List<OfflineMap>>(emptyList()) }
    var cacheBytes by remember { mutableLongStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    var events by remember { mutableStateOf<List<TileEvent>>(emptyList()) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(version) {
        withContext(Dispatchers.IO) {
            maps = tiles.listMaps()
            cacheBytes = tiles.cacheSizeBytes()
            events = tiles.recentEvents()
            preview = tiles.lastTileBytes?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            message = null
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "mapa.mbtiles"
                    tiles.importMbtiles(context, uri, name)
                }
            }
            busy = false
            message = r.fold({ "Importado: ${it.name}" }, { "Error: ${it.message}" })
            version++
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mapas offline") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "El mapa base del visor 3D se toma, en este orden, de: 1) mapas .mbtiles importados, " +
                        "2) teselas de OpenStreetMap que ya viste (quedan guardadas para usar sin conexión), " +
                        "3) OpenStreetMap online.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Mapas importados", style = MaterialTheme.typography.titleSmall)
                if (maps.isEmpty()) {
                    Text("Ninguno todavía.", style = MaterialTheme.typography.bodySmall)
                }
                maps.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name)
                            Text(
                                String.format(
                                    Locale.US, "%s · zoom %s–%s · %s · filas %s",
                                    m.format.uppercase(Locale.US), m.minZoom ?: "?", m.maxZoom ?: "?", mb(m.sizeBytes),
                                    m.scheme.uppercase(Locale.US),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            scope.launch { withContext(Dispatchers.IO) { tiles.deleteMap(m) }; version++ }
                        }) { Icon(Icons.Default.Delete, "Borrar ${m.name}") }
                    }
                    HorizontalDivider()
                }
                OutlinedButton(
                    onClick = { picker.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Importar archivo .mbtiles") }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
                Text(
                    "Formato admitido: MBTiles raster (PNG/JPG/WebP). Los mapas Garmin .img no se pueden " +
                        "mostrar en Android; usan los mismos datos de OpenStreetMap que este visor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Diagnóstico: últimas teselas pedidas por el visor", style = MaterialTheme.typography.titleSmall)
                if (events.isEmpty()) {
                    Text(
                        "Todavía ninguna. Abrí un track con \"Mapa\" activado y volvé acá.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        preview?.let {
                            Image(it, contentDescription = "Última tesela recibida", modifier = Modifier.size(96.dp))
                        }
                        val ok = events.count { it.bytes > 0 }
                        Text(
                            "$ok de ${events.size} servidas.\nArriba: la última tesela recibida (debería verse tu barrio).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    events.take(12).forEach { e ->
                        Text(
                            String.format(
                                Locale.US, "z%d %d/%d · %.4f, %.4f · %s%s",
                                e.z, e.x, e.y, e.lat, e.lon, e.source,
                                if (e.bytes > 0) " · ${e.bytes / 1024} KB" else (e.detail?.let { " · $it" } ?: ""),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (e.bytes > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(onClick = { version++ }) { Text("Actualizar") }
                }
                Text("Caché de teselas vistas", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${mb(cacheBytes)} (máx. ${mb(com.geocota3d.map.TileProvider.MAX_CACHE_BYTES)})", Modifier.weight(1f))
                    TextButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { tiles.clearCache() }; version++ }
                    }) { Text("Vaciar") }
                }
                Text(
                    "Para tener el mapa sin conexión en tu zona, abrí tus tracks una vez con internet " +
                        "y recorré el mapa con zoom: esas teselas quedan guardadas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}

private fun mb(b: Long) = String.format(Locale.US, "%.1f MB", b / 1048576.0)
