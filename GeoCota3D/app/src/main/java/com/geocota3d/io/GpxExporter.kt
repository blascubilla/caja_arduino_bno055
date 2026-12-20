package com.geocota3d.io

import com.geocota3d.data.SampleEntity
import com.geocota3d.data.TrackEntity
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.util.Locale

/**
 * GPX 1.1. El elemento estándar <ele> lleva la altitud GNSS cruda (si existe) para que
 * otras apps muestren algo razonable; los datos propios de GeoCota (altura relativa,
 * presión, distancia, velocidad) van en <extensions> con el espacio de nombres gc:
 * y permiten una re-importación sin pérdidas.
 */
object GpxExporter {
    const val NS = "https://geocota3d.app/gpx/1"

    fun write(track: TrackEntity, samples: List<SampleEntity>, out: OutputStream) {
        val w = OutputStreamWriter(out, Charsets.UTF_8).buffered()
        w.write("""<?xml version="1.0" encoding="UTF-8"?>""")
        w.newLine()
        w.write(
            """<gpx version="1.1" creator="GeoCota 3D" xmlns="http://www.topografix.com/GPX/1/1" """ +
                """xmlns:gc="$NS" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" """ +
                """xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">"""
        )
        w.newLine()
        w.write("  <metadata><name>${esc(track.name)}</name>")
        track.author?.let { w.write("<author><name>${esc(it)}</name></author>") }
        w.write("<time>${iso(track.startedAt)}</time>")
        w.write("<extensions><gc:source>${track.altitudeSource.name}</gc:source>")
        track.basePressureHpa?.let { w.write("<gc:baseHpa>${fmt(it, 3)}</gc:baseHpa>") }
        track.loopClosureM?.let { w.write("<gc:loopClosure>${fmt(it, 3)}</gc:loopClosure>") }
        w.write("</extensions></metadata>")
        w.newLine()
        w.write("  <trk><name>${esc(track.name)}</name><trkseg>")
        w.newLine()
        for (s in samples) {
            w.write("""    <trkpt lat="${fmt(s.lat, 7)}" lon="${fmt(s.lon, 7)}">""")
            (s.altitudeRawGps ?: s.demAltitudeM)?.let { w.write("<ele>${fmt(it, 2)}</ele>") }
            w.write("<time>${iso(s.timestamp)}</time>")
            w.write("<extensions>")
            w.write("<gc:rel>${fmt(s.altitudeRelM, 3)}</gc:rel>")
            w.write("<gc:relRaw>${fmt(s.altitudeRelRawM, 3)}</gc:relRaw>")
            w.write("<gc:dist>${fmt(s.distanceM, 2)}</gc:dist>")
            s.speedMps?.let { w.write("<gc:speed>${fmt(it.toDouble(), 2)}</gc:speed>") }
            s.pressureHpa?.let { w.write("<gc:hpa>${fmt(it, 3)}</gc:hpa>") }
            s.altitudeRawGps?.let { w.write("<gc:gpsAlt>${fmt(it, 2)}</gc:gpsAlt>") }
            s.verticalAccuracyM?.let { w.write("<gc:vacc>${fmt(it.toDouble(), 1)}</gc:vacc>") }
            s.horizontalAccuracyM?.let { w.write("<gc:hacc>${fmt(it.toDouble(), 1)}</gc:hacc>") }
            s.demAltitudeM?.let { w.write("<gc:dem>${fmt(it, 2)}</gc:dem>") }
            w.write("</extensions></trkpt>")
            w.newLine()
        }
        w.write("  </trkseg></trk>")
        w.newLine()
        w.write("</gpx>")
        w.newLine()
        w.flush()
    }

    internal fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()
    internal fun fmt(v: Double, decimals: Int) = String.format(Locale.US, "%.${decimals}f", v)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")
}
