package com.geocota3d

import com.geocota3d.compare.CmpPoint
import com.geocota3d.compare.ZoneAligner
import com.geocota3d.compare.ZoneTrackInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoneAlignerTest {
    /** "Terreno" real de una calle este-oeste: un bajo marcado cerca de i = 150. */
    private fun terrain(i: Int) = if (i in 140..160) -3.0 else 0.4 * kotlin.math.sin(i / 15.0)

    /** Tramo [from, to) de la calle, medido por un teléfono cuyo 0 m quedó en [zeroShift]. */
    private fun piece(from: Int, to: Int, zeroShift: Double, dLat: Double = 0.0) = (from until to).map { i ->
        CmpPoint(-25.30 + dLat, -57.60 + i * 0.0001, terrain(i) - zeroShift, (i - from) * 10.0)
    }

    @Test
    fun chainsTracksThroughSharedStreets() {
        // A: 0..200 (referencia). B (esposa): 120..300, su 0 m está 2,5 m más abajo.
        // C: 250..400, sólo comparte con B; su 0 m está 1,2 m más arriba.
        // D: otra zona, no comparte nada.
        val a = ZoneTrackInput(1, piece(0, 200, 0.0))
        val b = ZoneTrackInput(2, piece(120, 300, -2.5, 0.00002))
        val c = ZoneTrackInput(3, piece(250, 400, 1.2))
        val d = ZoneTrackInput(4, piece(0, 50, 0.0, dLat = 0.05))
        val al = ZoneAligner().align(listOf(a, b, c, d))
        val ref = al.offsets[al.referenceId]!!
        // Todas las alturas alineadas deben coincidir con el terreno (salvo constante común).
        val base = 0.0 - ref
        assertEquals(base, al.offsets[1]!! - 0.0, 0.05)
        assertEquals(base - 2.5, al.offsets[2]!!, 0.05)
        assertEquals(base + 1.2, al.offsets[3]!!, 0.05)
        assertNull(al.offsets[4])

        val lows = ZoneAligner().lowPoints(listOf(a, b, c, d), al, count = 3)
        val worst = lows.first()
        assertTrue("el bajo debe estar en la calle compartida", worst.lon in -57.586..-57.584)
        assertTrue(worst.tracksNearby >= 2)
    }
}
