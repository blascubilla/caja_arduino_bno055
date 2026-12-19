package com.geocota3d.compare

import com.geocota3d.geo.GeoMath

/** Punto mínimo para comparar: lat, lon, altura relativa, distancia acumulada. */
data class CmpPoint(val lat: Double, val lon: Double, val h: Double, val d: Double)

data class CriticalSegment(
    val startDistanceM: Double,
    val endDistanceM: Double,
    val minHeightM: Double,
    val lat: Double,
    val lon: Double,
    val indexA: Int,
)

data class ComparisonResult(
    /** Desplazamiento sumado a B para llevarlo a la referencia de A (m). */
    val offsetBtoA: Double,
    /** Fracción de puntos de A que tienen un vecino de B a menos de [TrackComparator.matchRadiusM]. */
    val overlapFraction: Double,
    /** Para cada punto de A, índice del vecino en B o -1. */
    val matchIndexB: IntArray,
    /** Diferencia (A − B alineado) por punto de A, NaN si no hay vecino. */
    val diffAminusB: DoubleArray,
    val segments: List<CriticalSegment>,
    /** Desvío típico de la diferencia en el tramo común: repetibilidad de la medición. */
    val repeatabilityM: Double,
)

/**
 * Compara dos tracks de la misma zona.
 *
 * 1. Empareja cada punto de A con el más cercano de B (≤ 30 m).
 * 2. Alinea las referencias: los "0 m" de cada día pueden estar en lugares distintos,
 *    así que se suma a B la mediana de (hA − hB) en el tramo común.
 * 3. Tramo crítico recurrente = puntos emparejados que están en el cuartil más bajo
 *    del tramo común en AMBOS recorridos (bajo en los dos días = bajo de verdad,
 *    no un artefacto de una medición).
 */
class TrackComparator(
    val matchRadiusM: Double = 30.0,
    private val lowQuantile: Double = 0.25,
) {
    fun compare(a: List<CmpPoint>, b: List<CmpPoint>): ComparisonResult {
        val empty = ComparisonResult(0.0, 0.0, IntArray(a.size) { -1 }, DoubleArray(a.size) { Double.NaN }, emptyList(), 0.0)
        if (a.isEmpty() || b.isEmpty()) return empty

        val oLat = a.first().lat
        val oLon = a.first().lon
        val ax = a.map { GeoMath.toLocalXY(it.lat, it.lon, oLat, oLon) }
        val bx = b.map { GeoMath.toLocalXY(it.lat, it.lon, oLat, oLon) }

        // Rejilla espacial para que el emparejamiento sea ~O(n).
        val cell = matchRadiusM
        val grid = HashMap<Long, MutableList<Int>>()
        fun key(x: Double, y: Double): Long {
            val cx = Math.floor(x / cell).toLong()
            val cy = Math.floor(y / cell).toLong()
            return (cx shl 32) xor (cy and 0xffffffffL)
        }
        bx.forEachIndexed { j, (x, y) -> grid.getOrPut(key(x, y)) { mutableListOf() }.add(j) }

        val r2 = matchRadiusM * matchRadiusM
        val match = IntArray(a.size) { -1 }
        for (i in a.indices) {
            val (x, y) = ax[i]
            var best = -1
            var bestD = r2
            for (dx in -1..1) for (dy in -1..1) {
                val k = key(x + dx * cell, y + dy * cell)
                grid[k]?.forEach { j ->
                    val ex = bx[j].first - x
                    val ey = bx[j].second - y
                    val d2 = ex * ex + ey * ey
                    if (d2 <= bestD) { bestD = d2; best = j }
                }
            }
            match[i] = best
        }

        val pairs = a.indices.filter { match[it] >= 0 }
        if (pairs.isEmpty()) return empty.copy(matchIndexB = match)

        val offset = median(pairs.map { a[it].h - b[match[it]].h })
        val diff = DoubleArray(a.size) { i ->
            if (match[i] >= 0) a[i].h - (b[match[i]].h + offset) else Double.NaN
        }
        val diffs = pairs.map { diff[it] }
        val mean = diffs.average()
        val sd = kotlin.math.sqrt(diffs.sumOf { (it - mean) * (it - mean) } / diffs.size)

        val thrA = quantile(pairs.map { a[it].h }, lowQuantile)
        val thrB = quantile(pairs.map { b[match[it]].h + offset }, lowQuantile)
        val critical = pairs.filter { a[it].h <= thrA && b[match[it]].h + offset <= thrB }

        return ComparisonResult(
            offsetBtoA = offset,
            overlapFraction = pairs.size.toDouble() / a.size,
            matchIndexB = match,
            diffAminusB = diff,
            segments = group(critical, a),
            repeatabilityM = sd,
        )
    }

    /** Agrupa índices consecutivos (tolerando huecos de 3 puntos) en tramos. */
    private fun group(indices: List<Int>, a: List<CmpPoint>): List<CriticalSegment> {
        if (indices.isEmpty()) return emptyList()
        val out = ArrayList<CriticalSegment>()
        var start = indices.first()
        var prev = start
        fun flush(s: Int, e: Int) {
            val slice = (s..e)
            val minI = slice.minByOrNull { a[it].h } ?: s
            out.add(CriticalSegment(a[s].d, a[e].d, a[minI].h, a[minI].lat, a[minI].lon, minI))
        }
        for (k in 1 until indices.size) {
            val i = indices[k]
            if (i - prev > 3) { flush(start, prev); start = i }
            prev = i
        }
        flush(start, prev)
        return out.sortedBy { it.minHeightM }
    }

    companion object {
        fun median(v: List<Double>): Double = quantile(v, 0.5)

        fun quantile(v: List<Double>, q: Double): Double {
            if (v.isEmpty()) return 0.0
            val s = v.sorted()
            val pos = q * (s.size - 1)
            val lo = pos.toInt()
            val hi = minOf(lo + 1, s.lastIndex)
            return s[lo] + (s[hi] - s[lo]) * (pos - lo)
        }
    }
}
