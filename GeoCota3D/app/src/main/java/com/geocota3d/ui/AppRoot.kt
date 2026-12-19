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

/** Navegación mínima por pila (sin dependencia de navigation-compose). */
sealed interface Screen {
    data object Record : Screen
    data object History : Screen
    data class Viewer(val trackId: Long) : Screen
    data class Compare(val a: Long, val b: Long) : Screen
}

private fun encode(s: Screen): String = when (s) {
    Screen.Record -> "R"
    Screen.History -> "H"
    is Screen.Viewer -> "V:${s.trackId}"
    is Screen.Compare -> "C:${s.a}:${s.b}"
}

private fun decode(s: String): Screen {
    val p = s.split(':')
    return when (p[0]) {
        "H" -> Screen.History
        "V" -> Screen.Viewer(p[1].toLong())
        "C" -> Screen.Compare(p[1].toLong(), p[2].toLong())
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

    when (val top = stack.last()) {
        Screen.Record -> RecordScreen(
            onOpenHistory = { push(Screen.History) },
            onOpenTrack = { push(Screen.Viewer(it)) },
        )
        Screen.History -> HistoryScreen(
            onBack = ::pop,
            onOpen = { push(Screen.Viewer(it)) },
            onCompare = { a, b -> push(Screen.Compare(a, b)) },
        )
        is Screen.Viewer -> ViewerScreen(
            trackId = top.trackId,
            onBack = ::pop,
            onCompare = { a, b -> push(Screen.Compare(a, b)) },
        )
        is Screen.Compare -> CompareScreen(top.a, top.b, onBack = ::pop)
    }
}
