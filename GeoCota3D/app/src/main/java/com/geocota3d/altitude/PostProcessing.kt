package com.geocota3d.altitude

import com.geocota3d.data.SampleEntity
import com.geocota3d.geo.GeoMath

data class TrackStats(
    val distanceM: Double,
    val minRelM: Double,
    val maxRelM: Double,
    val minIndex: Int,
    val maxIndex: Int,
)

object PostProcessing {

    fun stats(samples: List<SampleEntity>): TrackStats {
        if (samples.isEmpty()) return TrackStats(0.0, 0.0, 0.0, -1, -1)
        var minI = 0
        var maxI = 0
        samples.forEachIndexed { i, s ->
            if (s.altitudeRelM < samples[minI].altitudeRelM) minI = i
            if (s.altitudeRelM > samples[maxI].altitudeRelM) maxI = i
        }
        return TrackStats(
            distanceM = samples.last().distanceM,
            minRelM = samples[minI].altitudeRelM,
            maxRelM = samples[maxI].altitudeRelM,
            minIndex = minI,
            maxIndex = maxI,
        )
    }

    /** Recalcula la distancia acumulada a partir de lat/lon. */
    fun recomputeDistances(samples: List<SampleEntity>): List<SampleEntity> {
        var acc = 0.0
        return samples.mapIndexed { i, s ->
            if (i > 0) {
                val p = samples[i - 1]
                acc += GeoMath.haversine(p.lat, p.lon, s.lat, s.lon)
            }
            s.copy(distanceM = acc)
        }
    }

    /**
     * Distancia entre el final y el inicio (m): si el recorrido vuelve al punto de partida,
     * la altura final debería ser 0 m y la diferencia es deriva barométrica acumulada.
     */
    fun loopGapM(samples: List<SampleEntity>): Double? {
        if (samples.size < 10) return null
        val a = samples.first()
        val b = samples.last()
        return GeoMath.haversine(a.lat, a.lon, b.lat, b.lon)
    }

    /**
     * Corrección por cierre de bucle: reparte linealmente en el tiempo el error final
     * (altura de llegada − altura de salida) asumiendo deriva lineal (clima).
     * Devuelve las muestras corregidas y el error repartido (m).
     */
    fun applyLoopClosure(samples: List<SampleEntity>): Pair<List<SampleEntity>, Double> {
        if (samples.size < 2) return samples to 0.0
        val t0 = samples.first().timestamp.toDouble()
        val t1 = samples.last().timestamp.toDouble()
        val span = (t1 - t0).takeIf { it > 0 } ?: return samples to 0.0
        // Usar promedios de las primeras/últimas muestras para no depender de un único punto.
        val k = minOf(5, samples.size / 4).coerceAtLeast(1)
        val start = samples.take(k).map { it.altitudeRelM }.average()
        val end = samples.takeLast(k).map { it.altitudeRelM }.average()
        val error = end - start
        val corrected = samples.map { s ->
            val f = (s.timestamp - t0) / span
            val c = error * f
            s.copy(altitudeRelM = s.altitudeRelM - c, altitudeRelRawM = s.altitudeRelRawM - c)
        }
        return corrected to error
    }

    /** Media móvil centrada (ventana impar) sobre una serie. */
    fun movingAverage(values: List<Double>, window: Int): List<Double> {
        if (values.isEmpty() || window <= 1) return values
        val half = window / 2
        return values.indices.map { i ->
            val a = (i - half).coerceAtLeast(0)
            val b = (i + half).coerceAtMost(values.lastIndex)
            var sum = 0.0
            for (j in a..b) sum += values[j]
            sum / (b - a + 1)
        }
    }

    /**
     * Suavizado fuera de línea de una serie de alturas (importaciones, DEM):
     * Kalman hacia adelante + media móvil corta.
     */
    fun smoothOffline(timesS: List<Double>, heights: List<Double>, measurementSigma: Double): List<Double> {
        val f = AltitudeKalmanFilter(accelNoise = 0.1, gateSigma = 4.0)
        val forward = heights.mapIndexed { i, h -> f.update(h, measurementSigma * measurementSigma, timesS[i]) }
        return movingAverage(forward, 5)
    }
}
