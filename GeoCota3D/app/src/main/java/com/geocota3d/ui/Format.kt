package com.geocota3d.ui

import com.geocota3d.data.AltitudeSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Fmt {
    fun height(m: Double?): String = m?.let { String.format(Locale.US, "%+.2f m", it) } ?: "—"
    fun height1(m: Double?): String = m?.let { String.format(Locale.US, "%+.1f m", it) } ?: "—"
    fun distance(m: Double): String =
        if (m >= 1000) String.format(Locale.US, "%.2f km", m / 1000) else String.format(Locale.US, "%.0f m", m)
    fun duration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }
    fun date(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ms))
    fun time(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
    fun source(s: AltitudeSource?): String = when (s) {
        AltitudeSource.BAROMETER -> "Barómetro"
        AltitudeSource.GPS -> "GNSS (sin barómetro)"
        AltitudeSource.DEM -> "DEM online"
        AltitudeSource.IMPORTED -> "Importado"
        null -> "—"
    }
}
