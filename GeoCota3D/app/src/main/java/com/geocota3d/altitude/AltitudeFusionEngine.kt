package com.geocota3d.altitude

import com.geocota3d.data.AltitudeSource
import kotlin.math.exp
import kotlin.math.max

data class AltitudeEstimate(
    /** Altura relativa filtrada (m) respecto del punto 0. */
    val relativeM: Double,
    /** Medición sin filtrar (m) respecto del punto 0. */
    val rawRelativeM: Double,
    val source: AltitudeSource,
    val pressureHpa: Double?,
    /** Corrección de deriva acumulada (m), sólo modo barómetro con compensación. */
    val driftCorrectionM: Double,
    val rejectedAsOutlier: Boolean,
)

/**
 * Motor de fusión de altitud. No depende de Android (testeable en JVM): recibe
 * presión y altitud GNSS con su instante (segundos monótonos) y produce la
 * altura relativa respecto del punto 0.
 *
 * Prioridad de fuente:
 *  1. Barómetro (TYPE_PRESSURE): resolución ~0,1 m, ideal para desniveles urbanos.
 *     Opcionalmente se compensa la deriva lenta (clima) contra el GNSS con una
 *     constante de tiempo larga y una tasa máxima acotada.
 *  2. GNSS: sólo si no hay barómetro. Error vertical típico 3–10 m: se filtra fuerte.
 *
 * Ciclo: [startCalibration] → (muestras 3–5 s) → [tryFinishCalibration] → [estimate] periódico.
 * Re-fijar 0 m a mitad de recorrido: [startRebaseline] → [tryFinishRebaseline].
 */
class AltitudeFusionEngine(
    val hasBarometer: Boolean,
    private val tempC: Double = BarometricFormula.DEFAULT_TEMP_C,
    private val driftCompensation: Boolean = false,
    private val calibrationDurationS: Double = 4.0,
) {
    enum class Phase { IDLE, CALIBRATING, READY }

    val source: AltitudeSource = if (hasBarometer) AltitudeSource.BAROMETER else AltitudeSource.GPS

    var phase: Phase = Phase.IDLE; private set

    // --- Presión -----------------------------------------------------------
    private var pressureEma: Double? = null
    private var lastPressureTimeS = 0.0
    var lastRawPressureHpa: Double? = null; private set

    // --- GNSS --------------------------------------------------------------
    private var lastGpsAlt: Double? = null
    private var lastGpsVAcc = 99.0
    private var lastGpsTimeS = -1.0
    private var lastGpsUsedTimeS = -1.0

    // --- Referencias -------------------------------------------------------
    var basePressureHpa: Double? = null; private set
    private var gps0: Double? = null
    private var zeroOffset = 0.0

    // --- Calibración -------------------------------------------------------
    private var calibrationStartS = 0.0
    private val pressureBaseline = BaselineAverager()
    private val gpsBaseline = BaselineAverager()

    // --- Re-fijado del 0 m -------------------------------------------------
    private var rebaseStartS: Double? = null
    private val rebaseAverager = BaselineAverager()
    val isRebasing: Boolean get() = rebaseStartS != null

    // --- Deriva barométrica -----------------------------------------------
    private var driftM = 0.0
    private val gpsVsBaroOffset = BaselineAverager()
    private var lastDriftUpdateS = -1.0

    private val filter = AltitudeKalmanFilter(
        accelNoise = if (hasBarometer) 0.15 else 0.08,
        gateSigma = if (hasBarometer) 3.5 else 4.0,
    )

    fun onPressure(hPa: Double, timeS: Double) {
        if (hPa <= 0.0) return
        lastRawPressureHpa = hPa
        val prev = pressureEma
        pressureEma = if (prev == null) hPa else {
            val dt = (timeS - lastPressureTimeS).coerceAtLeast(0.0)
            val alpha = 1 - exp(-dt / PRESSURE_EMA_TAU_S)
            prev + alpha * (hPa - prev)
        }
        lastPressureTimeS = timeS
        if (phase == Phase.CALIBRATING) pressureBaseline.add(hPa)
    }

    fun onGpsAltitude(altitudeM: Double, verticalAccuracyM: Double?, timeS: Double) {
        lastGpsAlt = altitudeM
        lastGpsVAcc = verticalAccuracyM ?: DEFAULT_GPS_VACC
        lastGpsTimeS = timeS
        if (phase == Phase.CALIBRATING && lastGpsVAcc <= GOOD_GPS_VACC) gpsBaseline.add(altitudeM)
    }

    fun startCalibration(timeS: Double) {
        phase = Phase.CALIBRATING
        calibrationStartS = timeS
        pressureBaseline.clear()
        gpsBaseline.clear()
        gpsVsBaroOffset.clear()
        driftM = 0.0
        zeroOffset = 0.0
        lastDriftUpdateS = -1.0
        // La presión filtrada se re-arranca para no arrastrar muestras viejas.
        pressureEma = null
    }

    /** 0..1; en modo GNSS puede quedar esperando fixes con altitud. */
    fun calibrationProgress(timeS: Double): Float =
        ((timeS - calibrationStartS) / calibrationDurationS).coerceIn(0.0, 1.0).toFloat()

    val calibrationWaitingForGps: Boolean
        get() = !hasBarometer && gpsBaseline.count < MIN_GPS_CALIBRATION_FIXES

    fun tryFinishCalibration(timeS: Double): Boolean {
        if (phase != Phase.CALIBRATING) return phase == Phase.READY
        if (timeS - calibrationStartS < calibrationDurationS) return false
        if (hasBarometer) {
            if (pressureBaseline.count < MIN_PRESSURE_CALIBRATION_SAMPLES) return false
            basePressureHpa = pressureBaseline.average
        } else {
            if (gpsBaseline.count < MIN_GPS_CALIBRATION_FIXES) {
                // Aceptar fixes de peor calidad si tras 20 s no hay buenos.
                if (timeS - calibrationStartS > 20.0 && lastGpsAlt != null) {
                    gpsBaseline.add(lastGpsAlt!!)
                }
                if (gpsBaseline.count < MIN_GPS_CALIBRATION_FIXES) return false
            }
            gps0 = gpsBaseline.average
        }
        filter.reset(0.0, timeS, initialVar = if (hasBarometer) 0.04 else 4.0)
        phase = Phase.READY
        return true
    }

    /** Llamar periódicamente (~1 Hz). Devuelve null si aún no hay estimación. */
    fun estimate(timeS: Double): AltitudeEstimate? {
        if (phase != Phase.READY) return null
        val result = if (hasBarometer) estimateBaro(timeS) else estimateGps(timeS)
        if (result != null && rebaseStartS != null) rebaseAverager.add(result.relativeM)
        return result
    }

    private fun estimateBaro(timeS: Double): AltitudeEstimate? {
        val p = pressureEma ?: return null
        val p0 = basePressureHpa ?: return null
        val baroRel = BarometricFormula.relativeAltitudeM(p, p0, tempC)
        if (driftCompensation) updateDrift(baroRel, timeS)
        val z = baroRel + driftM - zeroOffset
        val h = filter.update(z, BARO_MEAS_VAR, timeS)
        return AltitudeEstimate(h, z, source, p, driftM, filter.lastRejected)
    }

    private fun estimateGps(timeS: Double): AltitudeEstimate? {
        val alt = lastGpsAlt ?: return null
        val base = gps0 ?: return null
        if (lastGpsTimeS <= lastGpsUsedTimeS) {
            // Sin fix nuevo: devolver la predicción actual sin incorporar medición repetida.
            return AltitudeEstimate(filter.h, filter.h, source, null, 0.0, false)
        }
        lastGpsUsedTimeS = lastGpsTimeS
        val z = alt - base - zeroOffset
        val sigma = max(lastGpsVAcc, MIN_GPS_SIGMA)
        val h = filter.update(z, sigma * sigma, timeS)
        return AltitudeEstimate(h, z, source, null, 0.0, filter.lastRejected)
    }

    /**
     * Compensación de deriva barométrica (cambio de presión por clima, ~0,5–1 hPa/h
     * con frentes, es decir 4–8 m/h). Se tira suavemente de la altura barométrica
     * hacia la del GNSS con τ = 10 min y tasa máxima 0,002 m/s (7 m/h).
     * Desactivada por defecto: en recorridos cortos el ruido del GNSS urbano puede
     * introducir más error del que corrige; el cierre de bucle es preferible.
     */
    private fun updateDrift(baroRel: Double, timeS: Double) {
        val gpsAlt = lastGpsAlt ?: return
        if (lastGpsVAcc > GOOD_GPS_VACC || timeS - lastGpsTimeS > 3.0) return
        if (gpsVsBaroOffset.count < DRIFT_WARMUP_FIXES) {
            gpsVsBaroOffset.add(gpsAlt - baroRel)
            lastDriftUpdateS = timeS
            return
        }
        val dt = if (lastDriftUpdateS < 0) 1.0 else (timeS - lastDriftUpdateS).coerceIn(0.0, 5.0)
        lastDriftUpdateS = timeS
        val gpsRel = gpsAlt - gpsVsBaroOffset.average
        val residual = gpsRel - (baroRel + driftM)
        val step = (residual * dt / DRIFT_TAU_S).coerceIn(-DRIFT_MAX_RATE * dt, DRIFT_MAX_RATE * dt)
        driftM += step
    }

    fun startRebaseline(timeS: Double) {
        rebaseStartS = timeS
        rebaseAverager.clear()
    }

    /**
     * Si terminó la ventana de promedio, fija el nuevo 0 m y devuelve el desplazamiento
     * aplicado (a restar de las muestras ya guardadas). Si no, null.
     */
    fun tryFinishRebaseline(timeS: Double): Double? {
        val start = rebaseStartS ?: return null
        if (timeS - start < calibrationDurationS || rebaseAverager.count < 2) return null
        val shift = rebaseAverager.average
        zeroOffset += shift
        filter.shift(-shift)
        rebaseStartS = null
        return shift
    }

    companion object {
        const val PRESSURE_EMA_TAU_S = 1.0
        const val BARO_MEAS_VAR = 0.04          // (0,2 m)²
        const val DEFAULT_GPS_VACC = 15.0
        const val GOOD_GPS_VACC = 10.0
        const val MIN_GPS_SIGMA = 3.0
        const val MIN_PRESSURE_CALIBRATION_SAMPLES = 5
        const val MIN_GPS_CALIBRATION_FIXES = 3
        const val DRIFT_WARMUP_FIXES = 10
        const val DRIFT_TAU_S = 600.0
        const val DRIFT_MAX_RATE = 0.002        // m/s
    }
}
