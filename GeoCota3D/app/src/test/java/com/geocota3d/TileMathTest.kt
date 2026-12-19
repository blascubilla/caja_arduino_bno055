package com.geocota3d

import com.geocota3d.map.TileMath
import com.geocota3d.map.tileCenter
import com.geocota3d.map.tileIntersects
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

class TileGeoTest {
    @Test
    fun tileCenterRoundTripsAsuncion() {
        val (lat, lon) = TileMath.tileCenter(17, 44558, 75054)
        org.junit.Assert.assertEquals(-25.28, lat, 0.02)
        org.junit.Assert.assertEquals(-57.62, lon, 0.01)
        // La misma tesela con filas invertidas (TMS mal interpretado) cae en el Atlántico norte.
        val (latFlipped, _) = TileMath.tileCenter(17, 44558, TileMath.xyzToTmsRow(17, 75054))
        org.junit.Assert.assertEquals(25.28, latFlipped, 0.02)
    }

    @Test
    fun intersectsBounds() {
        val paraguay = doubleArrayOf(-62.7, -27.7, -54.2, -19.2)
        org.junit.Assert.assertTrue(TileMath.tileIntersects(17, 44558, 75054, paraguay))
        org.junit.Assert.assertFalse(TileMath.tileIntersects(17, 44558, 56017, paraguay))
    }
}
