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

    /**
     * Separa en viajes un archivo que junta varios recorridos (p. ej. OpenCPN exporta todo el
     * historial en un solo segmento): corta donde la hora retrocede, hay una pausa larga o un
     * salto de posición imposible entre dos puntos seguidos.
     */
    fun splitTrips(
        points: List<RawPoint>,
        maxGapMs: Long = 3 * 3600_000L,
        maxJumpM: Double = 2000.0,
        minPoints: Int = 30,
    ): List<List<RawPoint>> {
        if (points.isEmpty()) return emptyList()
        val trips = ArrayList<MutableList<RawPoint>>()
        var cur = mutableListOf(points.first())
        for (k in 1 until points.size) {
            val a = points[k - 1]
            val b = points[k]
            val ta = a.time
            val tb = b.time
            val timeBreak = ta != null && tb != null && (tb < ta || tb - ta > maxGapMs)
            val jump = com.geocota3d.geo.GeoMath.haversine(a.lat, a.lon, b.lat, b.lon) > maxJumpM
            if (timeBreak || jump) {
                trips.add(cur)
                cur = mutableListOf()
            }
            cur.add(b)
        }
        trips.add(cur)
        val kept = trips.filter { it.size >= minPoints }
        return kept.ifEmpty { listOf(trips.maxBy { it.size }) }
    }

    /**
     * Simplifica un recorrido muy denso para que el visor 3D siga fluido: deja como máximo
     * [maxPoints] puntos, separados al menos [minSpacingM] (conserva primero y último).
     */
    fun decimate(points: List<RawPoint>, maxPoints: Int = 8000, minSpacingM: Double = 15.0): List<RawPoint> {
        if (points.size <= 2) return points
        var total = 0.0
        for (k in 1 until points.size) {
            total += com.geocota3d.geo.GeoMath.haversine(points[k - 1].lat, points[k - 1].lon, points[k].lat, points[k].lon)
        }
        val spacing = maxOf(minSpacingM, total / maxPoints)
        val out = ArrayList<RawPoint>()
        out.add(points.first())
        var acc = 0.0
        for (k in 1 until points.size - 1) {
            acc += com.geocota3d.geo.GeoMath.haversine(points[k - 1].lat, points[k - 1].lon, points[k].lat, points[k].lon)
            if (acc >= spacing) { out.add(points[k]); acc = 0.0 }
        }
        out.add(points.last())
        return out
    }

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
