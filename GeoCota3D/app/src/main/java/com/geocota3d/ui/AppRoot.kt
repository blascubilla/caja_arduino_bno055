package com.geocota3d.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import com.geocota3d.ui.compare.CompareScreen
import com.geocota3d.ui.history.HistoryScreen
import com.geocota3d.ui.record.RecordScreen
import com.geocota3d.ui.viewer.ViewerScreen
import com.geocota3d.ui.zone.ZoneScreen
import com.geocota3d.ui.nautical.NauticalScreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.geocota3d.GeoCotaApp
import com.geocota3d.io.ImportOutcome
import com.geocota3d.io.TrackImporter

/** Navegación mínima por pila (sin dependencia de navigation-compose). */
sealed interface Screen {
    data object Record : Screen
    data object History : Screen
    data class Viewer(val trackId: Long, val nautical: Boolean = false) : Screen
    data object Nautical : Screen
    data class Compare(val a: Long, val b: Long) : Screen
    data class Zone(val ids: List<Long>) : Screen
}

private fun encode(s: Screen): String = when (s) {
    Screen.Record -> "R"
    Screen.History -> "H"
    is Screen.Viewer -> "V:${s.trackId}" + if (s.nautical) ":n" else ""
    Screen.Nautical -> "N"
    is Screen.Compare -> "C:${s.a}:${s.b}"
    is Screen.Zone -> "Z:" + s.ids.joinToString(",")
}

private fun decode(s: String): Screen {
    val p = s.split(':')
    return when (p[0]) {
        "H" -> Screen.History
        "V" -> Screen.Viewer(p[1].toLong(), p.getOrNull(2) == "n")
        "N" -> Screen.Nautical
        "C" -> Screen.Compare(p[1].toLong(), p[2].toLong())
        "Z" -> Screen.Zone(p[1].split(',').map { it.toLong() })
        else -> Screen.Record
    }
}

@Composable
fun AppRoot() {
    val stack = rememberSaveable(
        saver = listSaver(save = { it.map(::encode) }, restore = { mutableStateListOf(*it.map(::decode).toTypedArray()) })
    ) { mutableStateListOf<Screen>(Screen.Record) }

    fun push(s: Screen) { stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    BackHandler(enabled = stack.size > 1) { pop() }

    // Archivos recibidos por WhatsApp/Drive/etc.: importar y mostrar el resultado.
    val context = LocalContext.current
    val app = context.applicationContext as GeoCotaApp
    val pending by IncomingFiles.pending.collectAsStateWithLifecycle()
    var importing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<ImportOutcome>?>(null) }
    LaunchedEffect(pending) {
        if (pending.isEmpty() || importing) return@LaunchedEffect
        importing = true
        results = TrackImporter.importAll(context, app.repository, IncomingFiles.take())
        importing = false
    }

    when (val top = stack.last()) {
        Screen.Record -> RecordScreen(
            onOpenHistory = { push(Screen.History) },
            onOpenNautical = { push(Screen.Nautical) },
            onOpenTrack = { push(Screen.Viewer(it)) },
        )
        Screen.History -> HistoryScreen(
            onBack = ::pop,
            onOpen = { push(Screen.Viewer(it)) },
            onCompare = { a, b -> push(Screen.Compare(a, b)) },
            onZone = { ids -> push(Screen.Zone(ids)) },
        )
        is Screen.Viewer -> ViewerScreen(
            trackId = top.trackId,
            onBack = ::pop,
            onCompare = { a, b -> push(Screen.Compare(a, b)) },
            nautical = top.nautical,
        )
        Screen.Nautical -> NauticalScreen(onBack = ::pop, onOpenTrack = { push(Screen.Viewer(it, nautical = true)) })
        is Screen.Compare -> CompareScreen(top.a, top.b, onBack = ::pop)
        is Screen.Zone -> ZoneScreen(top.ids, onBack = ::pop, onOpenTrack = { push(Screen.Viewer(it)) })
    }

    if (importing) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Importando tracks…") },
            text = { LinearProgressIndicator() },
            confirmButton = {},
        )
    }
    results?.let { res ->
        val ok = res.filterIsInstance<ImportOutcome.Imported>()
        AlertDialog(
            onDismissRequest = { results = null },
            title = { Text("Tracks recibidos") },
            text = { Text(TrackImporter.summary(res)) },
            confirmButton = {
                TextButton(onClick = {
                    results = null
                    when {
                        ok.size == 1 -> push(Screen.Viewer(ok.first().trackId))
                        ok.isNotEmpty() -> push(Screen.History)
                    }
                }) { Text(if (ok.size == 1) "Abrir" else "Ver historial") }
            },
            dismissButton = { TextButton(onClick = { results = null }) { Text("Cerrar") } },
        )
    }
}
