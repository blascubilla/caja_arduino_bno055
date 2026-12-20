package com.geocota3d.ui

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Archivos que llegaron desde otra app ("Abrir con" / "Compartir") y esperan ser importados. */
object IncomingFiles {
    private val _pending = MutableStateFlow<List<Uri>>(emptyList())
    val pending: StateFlow<List<Uri>> = _pending.asStateFlow()

    fun offer(uris: List<Uri>) { _pending.value = _pending.value + uris }
    fun take(): List<Uri> = _pending.value.also { _pending.value = emptyList() }
}
