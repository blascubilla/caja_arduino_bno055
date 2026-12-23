package com.geocota3d

import com.geocota3d.charts.ChartKind
import com.geocota3d.charts.MapsforgeHeader
import com.geocota3d.charts.Sounding
import com.geocota3d.charts.Soundings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class SoundingsTest {
    @Test
    fun idwInterpolatesBetweenSoundings() {
        // Dos sondeos a 200 m uno del otro: 2 m y 6 m. En el medio ≈ 4 m.
        val a = Sounding(-34.0, -58.0, 2.0)
        val b = Sounding(-34.0, -58.0 + 200 / (111_320.0 * Math.cos(Math.toRadians(34.0))), 6.0)
        val idx = Soundings.Index(listOf(a, b))
        val mid = Soundings.estimate(idx, -34.0, (a.lon + b.lon) / 2)
        assertEquals(4.0, mid.depthM, 0.05)
        assertEquals(2, mid.used)
        assertTrue(Soundings.estimate(idx, -33.9, -58.0).depthM.isNaN()) // a 11 km: sin dato
    }

    /**
     * Prueba opcional con cartas reales (no se versionan): definir la variable de entorno
     * GEOCOTA_CHARTS_DIR con la carpeta que contiene label_itrip_sond.map.
     */
    @Test
    fun readsRealSoundingsWhenAvailable() {
        val dir = System.getenv("GEOCOTA_CHARTS_DIR")?.let(::File)
        assumeTrue(dir != null && File(dir, "label_itrip_sond.map").exists())
        val f = File(dir, "label_itrip_sond.map")
        assertEquals(ChartKind.SOUNDINGS, MapsforgeHeader.read(f)!!.kind)
        assertEquals(ChartKind.CHART, MapsforgeHeader.read(File(dir, "rio_de_la_plata.map"))!!.kind)
        assertEquals(ChartKind.WORLD, MapsforgeHeader.read(File(dir, "world.map"))!!.kind)
        val s = Soundings.read(listOf(f), -34.60, -58.30, -34.54, -58.10)
        println("sondeos leídos: ${s.size}; ejemplo ${s.take(3)}")
        assertTrue(s.size > 50)
        // Un recorrido sintético por la zona: debe tener profundidades plausibles (1–20 m).
        val track = (0..50).map { -34.57 to (-58.27 + it * 0.003) }
        val d = Soundings.alongTrack(listOf(f), track)
        val ok = d.filter { !it.depthM.isNaN() }
        println("con dato: ${ok.size}/${d.size}; min ${ok.minOf { it.depthM }} max ${ok.maxOf { it.depthM }}")
        assertTrue(ok.size > 35)
        assertTrue(ok.all { it.depthM in 0.5..30.0 })
    }
}
