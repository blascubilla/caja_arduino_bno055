package com.geocota3d

import com.geocota3d.compare.CmpPoint
import com.geocota3d.compare.TrackComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComparatorTest {
    private fun line(offsetH: Double, latJitter: Double) = (0 until 200).map { i ->
        val h = if (i in 120..140) -2.5 else 0.5 * kotlin.math.sin(i / 20.0)
        CmpPoint(-34.9 + latJitter, -56.16 + i * 0.0001, h + offsetH, i * 9.1)
    }

    @Test
    fun alignsReferencesAndFindsRecurrentLowSegment() {
        val a = line(0.0, 0.0)
        val b = line(1.7, 0.00003) // otro día, otro "0 m", ~3 m de desfase lateral
        val r = TrackComparator().compare(a, b)
        assertEquals(-1.7, r.offsetBtoA, 0.01)
        assertTrue(r.overlapFraction > 0.95)
        assertTrue(r.repeatabilityM < 0.1)
        val worst = r.segments.first()
        assertTrue(worst.indexA in 120..140)
        assertEquals(-2.5, worst.minHeightM, 1e-6)
    }
}
