package com.geocota3d.io

import com.geocota3d.altitude.PostProcessing
import com.geocota3d.data.AltitudeSource
import com.geocota3d.data.SampleEntity
import java.time.Instant
import java.time.OffsetDateTime

data class ImportedTrack(
    val name: String,
    val startedAt: Long,
    val source: AltitudeSource,
    val basePressureHpa: Double?,
    val samples: List<SampleEntity>,
    val author: String? = null,
)

/** Punto leído de un archivo antes de normalizar. */
internal data class RawPoint(
    val lat: Double,
    val lon: Double,
    var ele: Double? = null,
    var time: Long? = null,
    var rel: Double? = null,
    var relRaw: Double? = null,
    var dist: Double? = null,
    var speed: Double? = null,
    var hpa: Double? = null,
    var gpsAlt: Double? = null,
    var vacc: Double? = null,
    var hacc: Double? = null,
    var dem: Double? = null,
)

internal object ImportNormalizer {

    fun parseTime(s: String): Long? = runCatching { Instant.parse(s).toEpochMilli() }
        .recoverCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        .getOrNull()

    /**
     * Convierte puntos crudos a muestras. Si el archivo trae la altura relativa de
     * GeoCota se usa tal cual; si sólo trae <ele>, la altura relativa es ele − ele₀
     * suavizada (las elevaciones de otras apps suelen venir del GNSS, ruidosas).
     */
    fun toSamples(points: List<RawPoint>): Pair<List<SampleEntity>, Boolean> {
        require(points.isNotEmpty()) { "El archivo no contiene puntos" }
        val base = points.first().time ?: System.currentTimeMillis()
        val times = points.mapIndexed { i, p -> p.time ?: (base + i * 1000L) }
        val hasRel = points.all { it.rel != null }
        val rel: List<Double> = when {
            hasRel -> points.map { it.rel!! }
            points.all { it.ele != null } -> {
                val e0 = points.first().ele!!
                val raw = points.map { it.ele!! - e0 }
                PostProcessing.smoothOffline(times.map { (it - times.first()) / 1000.0 }, raw, 2.0)
            }
            else -> List(points.size) { 0.0 }
        }
        val samples = points.mapIndexed { i, p ->
            SampleEntity(
                trackId = 0,
                seq = i,
                timestamp = times[i],
                lat = p.lat,
                lon = p.lon,
                speedMps = p.speed?.toFloat(),
                altitudeRawGps = p.gpsAlt ?: p.ele,
                verticalAccuracyM = p.vacc?.toFloat(),
                horizontalAccuracyM = p.hacc?.toFloat(),
                pressureHpa = p.hpa,
                altitudeRelM = rel[i],
                altitudeRelRawM = p.relRaw ?: (if (!hasRel && p.ele != null) p.ele!! - points.first().ele!! else rel[i]),
                distanceM = 0.0,
                demAltitudeM = p.dem,
            )
        }
        val withDist = if (points.all { it.dist != null }) {
            samples.mapIndexed { i, s -> s.copy(distanceM = points[i].dist!!) }
        } else PostProcessing.recomputeDistances(samples)
        return withDist to hasRel
    }
}
