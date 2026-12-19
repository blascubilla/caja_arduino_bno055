package com.geocota3d.altitude

import kotlin.math.sqrt

/** Acumulador de media y desvío (Welford) para la calibración del punto 0. */
class BaselineAverager {
    private var n = 0
    private var mean = 0.0
    private var m2 = 0.0

    fun add(x: Double) {
        n++
        val d = x - mean
        mean += d / n
        m2 += d * (x - mean)
    }

    val count: Int get() = n
    val average: Double get() = mean
    val stdDev: Double get() = if (n > 1) sqrt(m2 / (n - 1)) else 0.0

    fun clear() { n = 0; mean = 0.0; m2 = 0.0 }
}
