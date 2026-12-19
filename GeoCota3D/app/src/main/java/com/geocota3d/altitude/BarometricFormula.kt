package com.geocota3d.altitude

import kotlin.math.ln

/**
 * Fórmula barométrica diferencial (ecuación hipsométrica).
 *
 *   Δh = (R·T / (g·M)) · ln(p0 / p)
 *
 * Al trabajar con la presión de referencia p0 medida en el punto 0 (y no con la
 * presión estándar a nivel del mar 1013,25 hPa) se cancelan el error de
 * calibración absoluto del sensor y el estado del tiempo en el momento de iniciar.
 * Sólo queda la deriva *temporal* del clima durante el recorrido.
 *
 * Con T = 15 °C la escala es ≈ 8,43 m por cada 1 % de cambio de presión
 * (≈ 8,3 m/hPa a nivel del mar). Un error de 10 °C en T escala el desnivel
 * en ≈ 3,5 %: 0,1 m sobre un desnivel de 3 m, despreciable en uso urbano.
 */
object BarometricFormula {
    private const val R = 8.314462618      // J/(mol·K)
    private const val G = 9.80665          // m/s²
    private const val M = 0.0289644        // kg/mol (aire seco)
    const val DEFAULT_TEMP_C = 15.0

    fun relativeAltitudeM(pressureHpa: Double, referenceHpa: Double, tempC: Double = DEFAULT_TEMP_C): Double {
        require(pressureHpa > 0 && referenceHpa > 0) { "Presión inválida" }
        val tK = tempC + 273.15
        return (R * tK / (G * M)) * ln(referenceHpa / pressureHpa)
    }

    /** Inversa: presión esperada a una altura relativa dada. */
    fun pressureAt(relativeAltitudeM: Double, referenceHpa: Double, tempC: Double = DEFAULT_TEMP_C): Double {
        val tK = tempC + 273.15
        return referenceHpa * kotlin.math.exp(-relativeAltitudeM * G * M / (R * tK))
    }
}
