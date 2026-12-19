package com.geocota3d.geo

/**
 * Rampa de color por cota relativa (la misma que usa viewer.js):
 * 0 = más bajo (rojo, riesgo de agua) → 1 = más alto (azul, zona segura).
 */
object ColorRamp {
    private val stops = listOf(
        0.00 to 0xFFD7191C.toInt(), // rojo
        0.25 to 0xFFF46D43.toInt(), // naranja
        0.50 to 0xFFFEE08B.toInt(), // amarillo
        0.75 to 0xFF66BD63.toInt(), // verde
        1.00 to 0xFF2B83BA.toInt(), // azul
    )

    val argbStops: List<Pair<Float, Int>> = stops.map { it.first.toFloat() to it.second }

    fun argb(t: Double): Int {
        val v = t.coerceIn(0.0, 1.0)
        for (i in 0 until stops.size - 1) {
            val (t0, c0) = stops[i]
            val (t1, c1) = stops[i + 1]
            if (v <= t1) {
                val f = ((v - t0) / (t1 - t0)).coerceIn(0.0, 1.0)
                return lerpColor(c0, c1, f)
            }
        }
        return stops.last().second
    }

    fun argb(h: Double, min: Double, max: Double): Int {
        val range = (max - min).takeIf { it > 1e-6 } ?: return argb(0.5)
        return argb((h - min) / range)
    }

    private fun lerpColor(a: Int, b: Int, f: Double): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
