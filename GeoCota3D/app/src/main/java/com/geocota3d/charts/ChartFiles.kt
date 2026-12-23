package com.geocota3d.charts

import java.io.File
import java.io.RandomAccessFile

/** Qué tipo de contenido trae un archivo .map (según sus etiquetas). */
enum class ChartKind(val label: String) {
    WORLD("Mundo (fondo para zoom bajo)"),
    CHART("Carta náutica"),
    SOUNDINGS("Sondeos (profundidades)"),
    SEAMARKS("Balizamiento (boyas, faros)"),
    MAP("Mapa"),
}

data class ChartInfo(
    val file: File,
    val kind: ChartKind,
    val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double,
    val sizeBytes: Long,
) {
    val name: String get() = file.nameWithoutExtension
    fun contains(lat: Double, lon: Double) = lat in minLat..maxLat && lon in minLon..maxLon
    fun intersects(s: Double, w: Double, n: Double, e: Double) = !(n < minLat || s > maxLat || e < minLon || w > maxLon)
}

/**
 * Lectura mínima del encabezado Mapsforge (sin la librería) para clasificar y validar
 * archivos al importarlos. Especificación: mapsforge "Specification-Binary-Map-File".
 */
object MapsforgeHeader {
    private const val MAGIC = "mapsforge binary OSM"

    fun isMapsforge(f: File): Boolean = runCatching {
        RandomAccessFile(f, "r").use { r ->
            val b = ByteArray(MAGIC.length)
            r.readFully(b)
            String(b, Charsets.US_ASCII) == MAGIC
        }
    }.getOrDefault(false)

    fun read(f: File): ChartInfo? = runCatching {
        val b = RandomAccessFile(f, "r").use { r ->
            val n = minOf(r.length(), 512 * 1024L).toInt()
            ByteArray(n).also { r.readFully(it) }
        }
        if (String(b, 0, MAGIC.length, Charsets.US_ASCII) != MAGIC) return null
        var i = 20 + 4 + 4 + 8 + 8
        fun int32(): Int { val v = ((b[i].toInt() and 0xff) shl 24) or ((b[i + 1].toInt() and 0xff) shl 16) or
            ((b[i + 2].toInt() and 0xff) shl 8) or (b[i + 3].toInt() and 0xff); i += 4; return v }
        fun u16(): Int { val v = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff); i += 2; return v }
        fun vbu(): Int { var r = 0; var s = 0; while (true) { val c = b[i++].toInt() and 0xff; r = r or ((c and 0x7f) shl s); s += 7; if (c and 0x80 == 0) return r } }
        fun str(): String { val n = vbu(); val s = String(b, i, n, Charsets.UTF_8); i += n; return s }
        val minLat = int32() / 1e6; val minLon = int32() / 1e6; val maxLat = int32() / 1e6; val maxLon = int32() / 1e6
        i += 2
        str()
        val flags = b[i++].toInt() and 0xff
        if (flags and 0x40 != 0) i += 8
        if (flags and 0x20 != 0) i += 1
        if (flags and 0x10 != 0) str()
        if (flags and 0x08 != 0) str()
        if (flags and 0x04 != 0) str()
        val poiTags = List(u16()) { str() }
        val wayTags = List(u16()) { str() }
        val kind = when {
            poiTags.any { it.startsWith("seaval=") } -> ChartKind.SOUNDINGS
            wayTags.any { it.startsWith("seapol=") || it.startsWith("sealine=") } -> ChartKind.CHART
            poiTags.isNotEmpty() && poiTags.all { it.startsWith("seamark") } && wayTags.isEmpty() -> ChartKind.SEAMARKS
            wayTags.any { it == "natural=sea" } && maxLat - minLat > 90 -> ChartKind.WORLD
            else -> ChartKind.MAP
        }
        ChartInfo(f, kind, minLat, minLon, maxLat, maxLon, f.length())
    }.getOrNull()
}
