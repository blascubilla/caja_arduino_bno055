package com.geocota3d.map

/** Utilidades puras de teselas XYZ (testeables en JVM). */
object TileMath {
    /** MBTiles usa el esquema TMS: la fila 0 está al sur. XYZ (OSM) la tiene al norte. */
    fun xyzToTmsRow(z: Int, y: Int): Int = (1 shl z) - 1 - y

    /**
     * Para "sobre-ampliar" (overzoom): ancestro de la tesela (z,x,y) que está [levels] niveles
     * más arriba, y el recuadro (en fracción 0..1) que ocupa la tesela pedida dentro de él.
     */
    data class Ancestor(val z: Int, val x: Int, val y: Int, val left: Double, val top: Double, val size: Double)

    fun ancestor(z: Int, x: Int, y: Int, levels: Int): Ancestor {
        val k = levels.coerceIn(0, z)
        val div = 1 shl k
        val ax = x shr k
        val ay = y shr k
        val size = 1.0 / div
        return Ancestor(z - k, ax, ay, (x - ax * div) * size, (y - ay * div) * size, size)
    }

    /** Parsea "z/x/y.png" (o .jpg/.webp). Devuelve null si no es una ruta de tesela válida. */
    fun parsePath(path: String): Triple<Int, Int, Int>? {
        val parts = path.trim('/').substringBeforeLast('.').split('/')
        if (parts.size != 3) return null
        val z = parts[0].toIntOrNull() ?: return null
        val x = parts[1].toIntOrNull() ?: return null
        val y = parts[2].toIntOrNull() ?: return null
        if (z !in 0..22) return null
        val n = 1 shl z
        if (x !in 0 until n || y !in 0 until n) return null
        return Triple(z, x, y)
    }

    fun mimeOf(bytes: ByteArray): String = when {
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        bytes.size > 12 && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
        else -> "image/png"
    }
}
