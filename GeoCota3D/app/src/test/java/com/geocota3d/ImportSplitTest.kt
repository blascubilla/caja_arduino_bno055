package com.geocota3d

import com.geocota3d.io.ImportNormalizer
import com.geocota3d.io.RawPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant

class ImportSplitTest {
    private fun line(n: Int, lat0: Double, t0: Long, stepS: Long = 10) =
        (0 until n).map { RawPoint(lat0 + it * 0.0002, -57.6).apply { time = t0 + it * stepS * 1000 } }

    @Test
    fun splitsOnJumpTimeBackAndLongPause() {
        val a = line(100, -25.0, 1_000_000_000L)
        val b = line(100, -27.0, 1_000_100_000L)              // salto de 220 km
        val c = line(100, -27.0 + 99 * 0.0002, 999_000_000L)  // misma zona, hora anterior
        val d = line(100, b.last().lat, 999_000_000L + 99_0000 + 5 * 3600_000L) // pausa de 5 h
        val trips = ImportNormalizer.splitTrips(a + b + c + d)
        assertEquals(4, trips.size)
        assertTrue(trips.all { it.size == 100 })
    }

    @Test
    fun decimateKeepsEndsAndLimitsPoints() {
        val dense = line(20_000, -25.0, 0L, 1) // ~22 m entre puntos, 445 km
        val out = ImportNormalizer.decimate(dense, maxPoints = 8000)
        assertTrue("quedaron ${out.size}", out.size in 4000..8001)
        assertEquals(dense.first(), out.first())
        assertEquals(dense.last(), out.last())
    }

    /** Con el GPX real de OpenCPN (no versionado): GEOCOTA_GPX=/ruta/al/archivo.gpx */
    @Test
    fun realOpenCpnFile() {
        val f = System.getenv("GEOCOTA_GPX")?.let(::File)
        assumeTrue(f != null && f.exists())
        val re = Regex("""<trkpt lat="([-\d.]+)" lon="([-\d.]+)">\s*<time>([^<]+)</time>""")
        val pts = re.findAll(f!!.readText()).map {
            RawPoint(it.groupValues[1].toDouble(), it.groupValues[2].toDouble())
                .apply { time = Instant.parse(it.groupValues[3]).toEpochMilli() }
        }.toList()
        val trips = ImportNormalizer.splitTrips(pts).map { ImportNormalizer.decimate(it) }
        println("puntos ${pts.size} → viajes ${trips.size}; puntos por viaje máx ${trips.maxOf { it.size }}, total ${trips.sumOf { it.size }}")
        assertTrue(trips.size in 40..120)
        assertTrue(trips.all { it.size <= 8001 })
    }
}
