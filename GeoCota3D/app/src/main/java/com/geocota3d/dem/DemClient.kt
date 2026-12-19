package com.geocota3d.dem

import com.geocota3d.data.SampleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Consulta opcional y online de un Modelo Digital de Elevación (DEM) público
 * (OpenTopoData, SRTM 30 m por defecto). Se usa como fallback cuando el teléfono
 * no tiene barómetro: el GNSS vertical urbano es peor que un DEM para tendencias.
 *
 * Límites del servicio público: 100 puntos por consulta, 1 consulta/s, 1000/día.
 * Por eso se submuestrea el track (≤ [maxQueryPoints]) y se interpola por distancia.
 *
 * Ojo: SRTM tiene resolución de 30 m y error vertical de varios metros, y en ciudad
 * puede incluir parte de la altura de edificios/árboles. Sirve para tendencias de
 * barrio, no para diferencias de cordón de vereda.
 */
class DemClient(
    private val baseUrl: String = "https://api.opentopodata.org/v1/srtm30m",
    private val maxQueryPoints: Int = 300,
) {
    suspend fun elevationsForTrack(samples: List<SampleEntity>, onProgress: (Float) -> Unit = {}): List<Double> =
        withContext(Dispatchers.IO) {
            require(samples.isNotEmpty())
            val idx = pickIndices(samples)
            val result = HashMap<Int, Double>()
            val batches = idx.chunked(BATCH)
            batches.forEachIndexed { b, batch ->
                if (b > 0) delay(1100)
                val locs = batch.joinToString("|") {
                    String.format(Locale.US, "%.6f,%.6f", samples[it].lat, samples[it].lon)
                }
                val json = get("$baseUrl?locations=$locs")
                val status = json.optString("status")
                if (status != "OK") error("DEM respondió: ${json.optString("error", status)}")
                val arr = json.getJSONArray("results")
                for (i in 0 until arr.length()) {
                    val e = arr.getJSONObject(i).optDouble("elevation")
                    if (!e.isNaN()) result[batch[i]] = e
                }
                onProgress((b + 1f) / batches.size)
            }
            if (result.isEmpty()) error("El DEM no devolvió elevaciones para esta zona")
            interpolate(samples, result)
        }

    private fun pickIndices(samples: List<SampleEntity>): List<Int> {
        if (samples.size <= maxQueryPoints) return samples.indices.toList()
        val total = samples.last().distanceM
        val out = LinkedHashSet<Int>()
        var j = 0
        for (k in 0 until maxQueryPoints) {
            val target = total * k / (maxQueryPoints - 1)
            while (j < samples.lastIndex && samples[j].distanceM < target) j++
            out.add(j)
        }
        out.add(samples.lastIndex)
        return out.toList()
    }

    /** Interpolación lineal por distancia acumulada entre los puntos consultados. */
    private fun interpolate(samples: List<SampleEntity>, known: Map<Int, Double>): List<Double> {
        val keys = known.keys.sorted()
        return samples.indices.map { i ->
            known[i] ?: run {
                val hi = keys.firstOrNull { it > i } ?: keys.last()
                val lo = keys.lastOrNull { it < i } ?: keys.first()
                if (hi == lo) return@run known.getValue(lo)
                val d0 = samples[lo].distanceM
                val d1 = samples[hi].distanceM
                val f = if (d1 > d0) (samples[i].distanceM - d0) / (d1 - d0) else 0.0
                known.getValue(lo) + f * (known.getValue(hi) - known.getValue(lo))
            }
        }
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "GeoCota3D-Android")
        try {
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) error("HTTP $code del servicio DEM")
            return JSONObject(body)
        } finally {
            c.disconnect()
        }
    }

    companion object { private const val BATCH = 100 }
}
