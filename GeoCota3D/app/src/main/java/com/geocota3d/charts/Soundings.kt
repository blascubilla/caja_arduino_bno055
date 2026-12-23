package com.geocota3d.charts

import com.geocota3d.geo.GeoMath
import org.mapsforge.core.model.Tile
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.reader.MapFile
import java.io.File
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max

/** Sondeo de carta: profundidad (m) en un punto. */
data class Sounding(val lat: Double, val lon: Double, val depthM: Double)

/** Profundidad estimada en un punto del track. NaN = sin sondeos cerca. */
data class DepthEstimate(val depthM: Double, val nearestM: Double, val used: Int)

/**
 * Lee sondeos (POIs "seaval=…" cuyo nombre es la profundidad, p. ej. "3.6") de cartas
 * Mapsforge y estima la profundidad a lo largo de un recorrido por interpolación ponderada
 * por la inversa de la distancia (IDW) con los sondeos más cercanos.
 *
 * Es la profundidad *de la carta* (con su fecha y su plano de referencia): no reemplaza
 * la ecosonda ni considera la altura del río del día.
 */
object Soundings {
    private const val QUERY_ZOOM: Byte = 17 // máximo de los archivos: trae todos los niveles de POI

    /** Lee los sondeos dentro del recuadro (grados) de todos los archivos de sondeos dados. */
    fun read(files: List<File>, south: Double, west: Double, north: Double, east: Double): List<Sounding> {
        val out = ArrayList<Sounding>()
        // Trozos de ~0,05° para no pedir rangos de teselas enormes de una vez.
        val step = 0.05
        var lat = south
        while (lat < north) {
            var lon = west
            val n = minOf(lat + step, north)
            while (lon < east) {
                val e = minOf(lon + step, east)
                files.forEach { f -> readBox(f, lat, lon, n, e, out) }
                lon = e
            }
            lat = n
        }
        return out.distinctBy { Triple(Math.round(it.lat * 1e6), Math.round(it.lon * 1e6), it.depthM) }
    }

    private fun readBox(f: File, s: Double, w: Double, n: Double, e: Double, out: MutableList<Sounding>) {
        val mf = MapFile(f)
        try {
            val bb = mf.boundingBox()
            if (n < bb.minLatitude || s > bb.maxLatitude || e < bb.minLongitude || w > bb.maxLongitude) return
            val ul = Tile(
                MercatorProjection.longitudeToTileX(w, QUERY_ZOOM),
                MercatorProjection.latitudeToTileY(n, QUERY_ZOOM), QUERY_ZOOM, 256,
            )
            val lr = Tile(
                MercatorProjection.longitudeToTileX(e, QUERY_ZOOM),
                MercatorProjection.latitudeToTileY(s, QUERY_ZOOM), QUERY_ZOOM, 256,
            )
            val res = mf.readPoiData(ul, lr) ?: return
            for (p in res.pois) {
                if (p.tags.none { it.key == "seaval" }) continue
                val depth = p.tags.firstOrNull { it.key == "name" }?.value
                    ?.replace(',', '.')?.trim()?.toDoubleOrNull() ?: continue
                val la = p.position.latitude
                val lo = p.position.longitude
                if (la in s..n && lo in w..e) out.add(Sounding(la, lo, depth))
            }
        } finally {
            mf.close()
        }
    }

    /** Índice espacial simple (rejilla de ~[cellM] m) para buscar sondeos cercanos rápido. */
    class Index(points: List<Sounding>, private val cellM: Double = 150.0) {
        private val refLat = points.firstOrNull()?.lat ?: 0.0
        private val mPerDegLat = 111_320.0
        private val mPerDegLon = 111_320.0 * cos(Math.toRadians(refLat))
        private val grid = HashMap<Long, MutableList<Sounding>>()
        val size = points.size

        init { points.forEach { grid.getOrPut(key(it.lat, it.lon)) { mutableListOf() }.add(it) } }

        private fun cx(lon: Double) = floor(lon * mPerDegLon / cellM).toLong()
        private fun cy(lat: Double) = floor(lat * mPerDegLat / cellM).toLong()
        private fun key(lat: Double, lon: Double) = (cx(lon) shl 32) xor (cy(lat) and 0xffffffffL)

        fun near(lat: Double, lon: Double, radiusM: Double): List<Pair<Sounding, Double>> {
            val r = (radiusM / cellM).toLong() + 1
            val x0 = cx(lon); val y0 = cy(lat)
            val res = ArrayList<Pair<Sounding, Double>>()
            for (dx in -r..r) for (dy in -r..r) {
                grid[((x0 + dx) shl 32) xor ((y0 + dy) and 0xffffffffL)]?.forEach { s ->
                    val d = GeoMath.haversine(lat, lon, s.lat, s.lon)
                    if (d <= radiusM) res.add(s to d)
                }
            }
            return res.sortedBy { it.second }
        }
    }

    /** IDW (potencia 2) con hasta [k] sondeos a menos de [radiusM]. */
    fun estimate(index: Index, lat: Double, lon: Double, radiusM: Double = 600.0, k: Int = 6): DepthEstimate {
        val near = index.near(lat, lon, radiusM).take(k)
        if (near.isEmpty()) return DepthEstimate(Double.NaN, Double.NaN, 0)
        if (near.first().second < 1.0) return DepthEstimate(near.first().first.depthM, near.first().second, 1)
        var wSum = 0.0
        var vSum = 0.0
        for ((s, d) in near) {
            val w = 1.0 / max(d * d, 1.0)
            wSum += w
            vSum += w * s.depthM
        }
        return DepthEstimate(vSum / wSum, near.first().second, near.size)
    }

    /** Profundidad de carta para cada punto (lat, lon) del recorrido. */
    fun alongTrack(files: List<File>, pts: List<Pair<Double, Double>>, radiusM: Double = 600.0): List<DepthEstimate> {
        if (pts.isEmpty() || files.isEmpty()) return pts.map { DepthEstimate(Double.NaN, Double.NaN, 0) }
        val pad = 0.008
        val s = pts.minOf { it.first } - pad
        val n = pts.maxOf { it.first } + pad
        val w = pts.minOf { it.second } - pad
        val e = pts.maxOf { it.second } + pad
        val index = Index(read(files, s, w, n, e))
        return pts.map { (la, lo) -> estimate(index, la, lo, radiusM) }
    }
}
