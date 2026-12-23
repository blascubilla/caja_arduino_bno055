package com.geocota3d.ui.viewer

import com.geocota3d.compare.CriticalSegment
import com.geocota3d.data.SampleEntity
import com.geocota3d.geo.GeoMath
import com.geocota3d.recording.LivePoint
import org.json.JSONArray
import org.json.JSONObject

/** Track tal como lo consume viewer.js. */
class ViewerTrack(
    val name: String,
    val points: List<LivePoint>,
    val secondary: Boolean = false,
    val zeroIndex: Int = 0,
    /** Modo "mapa de zona": a color, sin pines propios de MÍN/MÁX/0 m. */
    val zone: Boolean = false,
)

/** Marcador libre en el visor (puntos bajos de la zona, etc.). */
class ViewerMarker(val lat: Double, val lon: Double, val h: Double, val label: String, val color: Int)

object ViewerPayload {
    /**
     * Las teselas pasan por [com.geocota3d.map.TileProvider] (mapas .mbtiles importados,
     * caché offline y, si hay red, OpenStreetMap). Ver Viewer3D.
     */
    const val OSM_TILES = "https://appassets.androidplatform.net/tiles/{z}/{x}/{y}.png"
    const val OSM_ATTRIBUTION = "© OpenStreetMap contributors"
    const val CHART_TILES = "https://appassets.androidplatform.net/charts/{z}/{x}/{y}.png"
    const val CHART_ATTRIBUTION = "Carta náutica (archivos .map) · datos © OpenStreetMap contributors"

    fun fromSamples(samples: List<SampleEntity>, offset: Double = 0.0): List<LivePoint> =
        samples.map { LivePoint(it.lat, it.lon, it.altitudeRelM + offset, it.distanceM) }

    /** Índice de la muestra más cercana al punto de referencia (donde la altura es 0 m). */
    fun zeroIndex(samples: List<SampleEntity>, refLat: Double?, refLon: Double?): Int {
        if (samples.isEmpty() || refLat == null || refLon == null) return 0
        return samples.indices.minBy { GeoMath.haversine(samples[it].lat, samples[it].lon, refLat, refLon) }
    }

    fun build(
        tracks: List<ViewerTrack>,
        exaggeration: Float,
        showMap: Boolean,
        keepCamera: Boolean,
        critical: List<CriticalSegment> = emptyList(),
        markers: List<ViewerMarker> = emptyList(),
        tileUrl: String = OSM_TILES,
        attribution: String = OSM_ATTRIBUTION,
    ): String {
        val all = tracks.flatMap { it.points }
        val origin = tracks.firstOrNull { it.points.isNotEmpty() }?.points?.first()
        val min = all.minOfOrNull { it.h } ?: 0.0
        val max = all.maxOfOrNull { it.h } ?: 1.0

        val jt = JSONArray()
        tracks.forEach { t ->
            val pts = JSONArray()
            var mi = -1
            var ma = -1
            t.points.forEachIndexed { i, p ->
                pts.put(JSONArray().put(p.lat).put(p.lon).put(r3(p.h)).put(r3(p.d)))
                if (mi < 0 || p.h < t.points[mi].h) mi = i
                if (ma < 0 || p.h > t.points[ma].h) ma = i
            }
            jt.put(
                JSONObject()
                    .put("name", t.name)
                    .put("role", if (t.zone) "zone" else if (t.secondary) "secondary" else "primary")
                    .put("points", pts)
                    .put("minIndex", mi)
                    .put("maxIndex", ma)
                    .put("zeroIndex", t.zeroIndex)
            )
        }
        val jc = JSONArray()
        critical.forEach { c ->
            jc.put(
                JSONObject().put("lat", c.lat).put("lon", c.lon).put("h", r3(c.minHeightM))
                    .put("label", "Crítico " + String.format(java.util.Locale.US, "%+.1f m", c.minHeightM))
            )
        }
        markers.forEach { m ->
            jc.put(
                JSONObject().put("lat", m.lat).put("lon", m.lon).put("h", r3(m.h))
                    .put("label", m.label).put("color", m.color and 0xFFFFFF)
            )
        }
        return JSONObject()
            .put("origin", JSONObject().put("lat", origin?.lat ?: 0.0).put("lon", origin?.lon ?: 0.0))
            .put("exaggeration", exaggeration.toDouble())
            .put("showMap", showMap)
            .put("keepCamera", keepCamera)
            .put("tileUrl", tileUrl)
            .put("attribution", attribution)
            .put("scale", JSONObject().put("min", r3(min)).put("max", r3(max)))
            .put("tracks", jt)
            .put("critical", jc)
            .toString()
    }

    private fun r3(v: Double) = Math.round(v * 1000.0) / 1000.0
}
