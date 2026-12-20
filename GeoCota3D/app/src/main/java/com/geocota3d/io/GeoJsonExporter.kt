package com.geocota3d.io

import com.geocota3d.altitude.PostProcessing
import com.geocota3d.data.SampleEntity
import com.geocota3d.data.TrackEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream

/**
 * GeoJSON (RFC 7946): un LineString 3D [lon, lat, altura_relativa] con los datos
 * por muestra en arrays paralelos dentro de "properties", más dos Point con el
 * mínimo y el máximo absoluto.
 */
object GeoJsonExporter {

    fun build(track: TrackEntity, samples: List<SampleEntity>): JSONObject {
        val coords = JSONArray()
        val times = JSONArray()
        val dists = JSONArray()
        val press = JSONArray()
        val gps = JSONArray()
        val speeds = JSONArray()
        val raw = JSONArray()
        for (s in samples) {
            coords.put(JSONArray().put(r(s.lon, 7)).put(r(s.lat, 7)).put(r(s.altitudeRelM, 3)))
            times.put(GpxExporter.iso(s.timestamp))
            dists.put(r(s.distanceM, 2))
            press.put(s.pressureHpa?.let { r(it, 3) } ?: JSONObject.NULL)
            gps.put(s.altitudeRawGps?.let { r(it, 2) } ?: JSONObject.NULL)
            speeds.put(s.speedMps?.let { r(it.toDouble(), 2) } ?: JSONObject.NULL)
            raw.put(r(s.altitudeRelRawM, 3))
        }
        val st = PostProcessing.stats(samples)
        val line = JSONObject()
            .put("type", "Feature")
            .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords))
            .put(
                "properties", JSONObject()
                    .put("app", "GeoCota3D")
                    .put("name", track.name)
                    .put("author", track.author ?: JSONObject.NULL)
                    .put("altitude_source", track.altitudeSource.name)
                    .put("altitude_reference", "relativa al punto 0 (m)")
                    .put("started_at", GpxExporter.iso(track.startedAt))
                    .put("distance_m", r(st.distanceM, 1))
                    .put("min_rel_m", r(st.minRelM, 3))
                    .put("max_rel_m", r(st.maxRelM, 3))
                    .put("base_pressure_hpa", track.basePressureHpa ?: JSONObject.NULL)
                    .put("timestamps", times)
                    .put("distances_m", dists)
                    .put("pressures_hpa", press)
                    .put("gps_alt_m", gps)
                    .put("speeds_mps", speeds)
                    .put("rel_raw_m", raw)
            )
        val features = JSONArray().put(line)
        if (st.minIndex >= 0) {
            features.put(point(samples[st.minIndex], "Mínimo absoluto (zona más baja)", "min"))
            features.put(point(samples[st.maxIndex], "Máximo absoluto (zona más alta)", "max"))
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features)
    }

    fun write(track: TrackEntity, samples: List<SampleEntity>, out: OutputStream) {
        out.write(build(track, samples).toString(1).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun point(s: SampleEntity, label: String, kind: String) = JSONObject()
        .put("type", "Feature")
        .put(
            "geometry", JSONObject().put("type", "Point")
                .put("coordinates", JSONArray().put(r(s.lon, 7)).put(r(s.lat, 7)).put(r(s.altitudeRelM, 3)))
        )
        .put(
            "properties", JSONObject().put("label", label).put("kind", kind)
                .put("rel_m", r(s.altitudeRelM, 3)).put("distance_m", r(s.distanceM, 1))
        )

    private fun r(v: Double, d: Int): Double {
        val f = Math.pow(10.0, d.toDouble())
        return Math.round(v * f) / f
    }
}
