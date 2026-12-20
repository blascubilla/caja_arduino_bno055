package com.geocota3d.compare

import com.geocota3d.geo.GeoMath

data class ZoneTrackInput(val id: Long, val points: List<CmpPoint>)

data class ZoneAlignment(
    /** Track de referencia: su 0 m es el 0 m de la zona. */
    val referenceId: Long,
    /** Desplazamiento a sumar a cada track; null = no comparte calles con el resto. */
    val offsets: Map<Long, Double?>,
    /** Puntos compartidos con la parte ya alineada cuando se unió cada track. */
    val sharedPoints: Map<Long, Int>,
)

data class ZoneLowPoint(
    val lat: Double,
    val lon: Double,
    val h: Double,
    val trackId: Long,
    val index: Int,
    /** Cuántos recorridos distintos pasan a menos del radio de este punto. */
    val tracksNearby: Int,
)

/**
 * Une varios recorridos (de una o varias personas/teléfonos) en un único "mapa de zona".
 *
 * Cada track tiene su propio 0 m (donde se inició) y cada barómetro su propio error, así que
 * las alturas no son comparables directamente. Se encadenan por los tramos de calle que
 * comparten: se toma como referencia el track más largo y se van sumando, uno por uno, los
 * que más puntos comparten con lo ya alineado, desplazándolos por la mediana de la diferencia
 * (método de TrackComparator). Un track que no cruza ninguna calle del resto queda sin alinear.
 */
class ZoneAligner(
    private val radiusM: Double = 30.0,
    private val minSharedPoints: Int = 8,
) {
    fun align(tracks: List<ZoneTrackInput>): ZoneAlignment {
        require(tracks.isNotEmpty())
        val ref = tracks.maxBy { it.points.size }
        val offsets = LinkedHashMap<Long, Double?>().apply { tracks.forEach { put(it.id, null) } }
        val shared = HashMap<Long, Int>()
        offsets[ref.id] = 0.0
        shared[ref.id] = ref.points.size
        val merged = ref.points.toMutableList()
        val remaining = tracks.filter { it.id != ref.id }.toMutableList()
        val comparator = TrackComparator(matchRadiusM = radiusM)

        while (remaining.isNotEmpty()) {
            var bestTrack: ZoneTrackInput? = null
            var bestOffset = 0.0
            var bestShared = 0
            for (t in remaining) {
                if (t.points.isEmpty()) continue
                val r = comparator.compare(t.points, merged)
                val n = r.matchIndexB.count { it >= 0 }
                if (n >= minSharedPoints && n > bestShared) {
                    bestTrack = t
                    bestShared = n
                    // r.offsetBtoA lleva "merged" a la referencia de t; t necesita el opuesto.
                    bestOffset = -r.offsetBtoA
                }
            }
            val t = bestTrack ?: break
            offsets[t.id] = bestOffset
            shared[t.id] = bestShared
            t.points.forEach { merged.add(it.copy(h = it.h + bestOffset)) }
            remaining.remove(t)
        }
        return ZoneAlignment(ref.id, offsets, shared)
    }

    /** Puntos más bajos de la zona, separados al menos [separationM] entre sí. */
    fun lowPoints(
        tracks: List<ZoneTrackInput>,
        alignment: ZoneAlignment,
        count: Int = 8,
        separationM: Double = 80.0,
    ): List<ZoneLowPoint> {
        data class P(val t: ZoneTrackInput, val i: Int, val h: Double)
        val all = tracks.flatMap { t ->
            val off = alignment.offsets[t.id] ?: return@flatMap emptyList()
            t.points.mapIndexed { i, p -> P(t, i, p.h + off) }
        }.sortedBy { it.h }
        val picked = ArrayList<P>()
        for (p in all) {
            val q = p.t.points[p.i]
            if (picked.none { o -> o.t.points[o.i].let { GeoMath.haversine(it.lat, it.lon, q.lat, q.lon) } < separationM }) {
                picked.add(p)
                if (picked.size >= count) break
            }
        }
        return picked.map { p ->
            val q = p.t.points[p.i]
            val near = tracks.count { t ->
                alignment.offsets[t.id] != null &&
                    t.points.any { GeoMath.haversine(it.lat, it.lon, q.lat, q.lon) <= radiusM }
            }
            ZoneLowPoint(q.lat, q.lon, p.h, p.t.id, p.i, near)
        }
    }
}
