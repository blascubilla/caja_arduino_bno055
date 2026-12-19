package com.geocota3d

import com.geocota3d.map.TileMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TileMathTest {
    @Test
    fun tmsRowFlipsY() {
        assertEquals(0, TileMath.xyzToTmsRow(0, 0))
        assertEquals(1023, TileMath.xyzToTmsRow(10, 0))
        assertEquals(0, TileMath.xyzToTmsRow(10, 1023))
    }

    @Test
    fun ancestorGivesParentAndSubSquare() {
        // Tesela de Asunción aprox. en z16 → su ancestro en z14.
        val a = TileMath.ancestor(16, 22_323, 37_603, 2)
        assertEquals(14, a.z)
        assertEquals(22_323 / 4, a.x)
        assertEquals(37_603 / 4, a.y)
        assertEquals(0.25, a.size, 1e-12)
        assertEquals((22_323 % 4) * 0.25, a.left, 1e-12)
        assertEquals((37_603 % 4) * 0.25, a.top, 1e-12)
    }

    @Test
    fun parsesTilePaths() {
        assertEquals(Triple(15, 100, 200), TileMath.parsePath("15/100/200.png"))
        assertEquals(Triple(2, 3, 1), TileMath.parsePath("/2/3/1.jpg"))
        assertNull(TileMath.parsePath("2/4/1.png"))      // x fuera de rango en z2
        assertNull(TileMath.parsePath("../etc/passwd"))
    }
}
