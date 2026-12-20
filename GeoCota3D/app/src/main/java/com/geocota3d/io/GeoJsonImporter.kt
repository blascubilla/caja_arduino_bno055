package com.geocota3d.io

import com.geocota3d.data.AltitudeSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

object GeoJsonImporter {

    fun read(input: InputStream, fallbackName: String): ImportedTrack {
        val root = JSONObject(input.readBytes().toString(Charsets.UTF_8))
        val (coords, props) = findLine(root) ?: error("No se encontró un LineString en el GeoJSON")
        val isGeoCota = props?.optString("app") == "GeoCota3D"

        val times = props?.optJSONArray("timestamps")
        val dists = props?.optJSONArray("distances_m")
        val press = props?.optJSONArray("pressures_hpa")
        val gps = props?.optJSONArray("gps_alt_m")
        val speeds = props?.optJSONArray("speeds_mps")
        val raw = props?.optJSONArray("rel_raw_m")
        val n = coords.length()
        fun ok(a: JSONArray?) = a != null && a.length() == n

        val points = (0 until n).map { i ->
            val c = coords.getJSONArray(i)
            val z = if (c.length() > 2 && !c.isNull(2)) c.getDouble(2) else null
            RawPoint(lat = c.getDouble(1), lon = c.getDouble(0)).apply {
                if (isGeoCota) rel = z else ele = z
                if (ok(times)) time = ImportNormalizer.parseTime(times!!.getString(i))
                if (ok(dists)) dist = dists!!.optDouble(i).takeUnless { it.isNaN() }
                if (ok(press)) hpa = press!!.optDouble(i).takeUnless { it.isNaN() }
                if (ok(gps)) gpsAlt = gps!!.optDouble(i).takeUnless { it.isNaN() }
                if (ok(speeds)) speed = speeds!!.optDouble(i).takeUnless { it.isNaN() }
                if (ok(raw)) relRaw = raw!!.optDouble(i).takeUnless { it.isNaN() }
            }
        }
        val (samples, hasRel) = ImportNormalizer.toSamples(points)
        val source = if (isGeoCota && hasRel) {
            runCatching { AltitudeSource.valueOf(props!!.getString("altitude_source")) }
                .getOrDefault(AltitudeSource.IMPORTED)
        } else AltitudeSource.IMPORTED
        return ImportedTrack(
            name = props?.optString("name")?.takeIf { it.isNotBlank() } ?: fallbackName,
            startedAt = samples.first().timestamp,
            source = source,
            basePressureHpa = props?.optDouble("base_pressure_hpa")?.takeUnless { it.isNaN() },
            samples = samples,
            author = props?.optString("author")?.takeIf { it.isNotBlank() && it != "null" },
        )
    }

    /** Devuelve las coordenadas del primer LineString (o MultiLineString concatenado). */
    private fun findLine(obj: JSONObject): Pair<JSONArray, JSONObject?>? {
        when (obj.optString("type")) {
            "FeatureCollection" -> {
                val fs = obj.optJSONArray("features") ?: return null
                for (i in 0 until fs.length()) findLine(fs.getJSONObject(i))?.let { return it }
            }
            "Feature" -> {
                val g = obj.optJSONObject("geometry") ?: return null
                return lineCoords(g)?.let { it to obj.optJSONObject("properties") }
            }
            "LineString", "MultiLineString" -> return lineCoords(obj)?.let { it to null }
        }
        return null
    }

    private fun lineCoords(g: JSONObject): JSONArray? = when (g.optString("type")) {
        "LineString" -> g.optJSONArray("coordinates")
        "MultiLineString" -> {
            val out = JSONArray()
            val parts = g.optJSONArray("coordinates")
            if (parts != null) for (i in 0 until parts.length()) {
                val part = parts.getJSONArray(i)
                for (j in 0 until part.length()) out.put(part.get(j))
            }
            out.takeIf { it.length() > 0 }
        }
        else -> null
    }
}
