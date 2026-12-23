package com.geocota3d.ui.viewer

/** Qué valor se usa como "altura" del track en el 3D y en el perfil. */
enum class HeightSource(val label: String, val lowLabel: String, val highLabel: String) {
    RELATIVE("Relativa", "bajo (riesgo de agua)", "alto (seguro)"),
    /** Elevación del GPX; si el archivo no la trae, la del DEM (modelo de elevación) si se consultó. */
    GPX_ELE("Elevación", "más bajo", "más alto"),
    /** Profundidad de carta: el "muro" 3D es la columna de agua bajo el barco. */
    DEPTH("Prof. carta", "poco profundo (cuidado)", "profundo"),
}

object Series {
    /** Rellena huecos (NaN) por interpolación lineal; los extremos copian el valor más cercano. */
    fun fillGaps(v: List<Double>): List<Double>? {
        val known = v.indices.filter { !v[it].isNaN() }
        if (known.isEmpty()) return null
        val out = v.toMutableList()
        for (i in v.indices) {
            if (!out[i].isNaN()) continue
            val hi = known.firstOrNull { it > i }
            val lo = known.lastOrNull { it < i }
            out[i] = when {
                lo == null -> v[hi!!]
                hi == null -> v[lo]
                else -> v[lo] + (v[hi] - v[lo]) * (i - lo).toDouble() / (hi - lo)
            }
        }
        return out
    }

    fun minMax(v: List<Double>): Pair<Double, Double> {
        val ok = v.filter { !it.isNaN() }
        return (ok.minOrNull() ?: 0.0) to (ok.maxOrNull() ?: 1.0)
    }
}
