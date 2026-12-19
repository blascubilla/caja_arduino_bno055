package com.geocota3d.altitude

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Filtro de Kalman 1D de velocidad constante: estado [altura h, velocidad vertical v].
 *
 * - [accelNoise]: desviación de la aceleración vertical no modelada (m/s²). En auto,
 *   la pendiente cambia suavemente: 0,1–0,2 m/s² da curvas limpias sin "achatar" lomas.
 * - Rechazo de atípicos (gating): una medición cuya innovación supera [gateSigma]·σ se
 *   descarta (golpe de presión al abrir una ventana, cambio de ventilación, salto del
 *   GPS bajo un puente). Si se rechazan [maxConsecutiveRejects] seguidas, se asume
 *   que el cambio es real y se re-sincroniza el filtro.
 */
class AltitudeKalmanFilter(
    private val accelNoise: Double = 0.15,
    private val gateSigma: Double = 3.5,
    private val maxConsecutiveRejects: Int = 6,
) {
    var h = 0.0; private set
    var v = 0.0; private set
    private var p00 = 100.0
    private var p01 = 0.0
    private var p11 = 1.0
    private var initialized = false
    private var lastTimeS = 0.0
    private var rejects = 0

    var lastRejected = false; private set

    fun reset(initialH: Double, timeS: Double, initialVar: Double = 0.25) {
        h = initialH
        v = 0.0
        p00 = initialVar; p01 = 0.0; p11 = 0.25
        lastTimeS = timeS
        initialized = true
        rejects = 0
    }

    val isInitialized: Boolean get() = initialized

    /** Desplaza el estado (al re-fijar el 0 m) sin perder la convergencia del filtro. */
    fun shift(delta: Double) { h += delta }

    /**
     * Incorpora una medición [z] (m) con varianza [r] (m²) en el instante [timeS].
     * Devuelve la altura filtrada.
     */
    fun update(z: Double, r: Double, timeS: Double): Double {
        if (!initialized) {
            reset(z, timeS, r)
            return h
        }
        val dt = (timeS - lastTimeS).coerceIn(0.0, 10.0)
        lastTimeS = timeS
        predict(dt)

        val s = p00 + r
        val innovation = z - h
        lastRejected = false
        if (abs(innovation) > gateSigma * sqrt(s)) {
            rejects++
            if (rejects < maxConsecutiveRejects) {
                lastRejected = true
                return h
            }
            // Cambio persistente: es real. Re-sincronizar con incertidumbre amplia.
            reset(z, timeS, r)
            return h
        }
        rejects = 0
        val k0 = p00 / s
        val k1 = p01 / s
        h += k0 * innovation
        v += k1 * innovation
        val n00 = (1 - k0) * p00
        val n01 = (1 - k0) * p01
        val n11 = p11 - k1 * p01
        p00 = n00; p01 = n01; p11 = n11
        return h
    }

    private fun predict(dt: Double) {
        if (dt <= 0.0) return
        h += v * dt
        val q = accelNoise * accelNoise
        val dt2 = dt * dt
        val dt3 = dt2 * dt
        val dt4 = dt3 * dt
        // P = F P F' + Q  (Q de aceleración blanca discreta)
        val n00 = p00 + 2 * dt * p01 + dt2 * p11 + q * dt4 / 4
        val n01 = p01 + dt * p11 + q * dt3 / 2
        val n11 = p11 + q * dt2
        p00 = n00; p01 = n01; p11 = n11
    }
}
