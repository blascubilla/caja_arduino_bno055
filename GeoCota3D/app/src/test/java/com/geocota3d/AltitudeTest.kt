package com.geocota3d

import com.geocota3d.altitude.AltitudeFusionEngine
import com.geocota3d.altitude.AltitudeKalmanFilter
import com.geocota3d.altitude.BarometricFormula
import com.geocota3d.altitude.PostProcessing
import com.geocota3d.data.SampleEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class AltitudeTest {

    @Test
    fun barometricFormula_isAbout8mPerHpaAtSeaLevel() {
        val h = BarometricFormula.relativeAltitudeM(1012.25, 1013.25)
        assertEquals(8.33, h, 0.05)
        // Ida y vuelta
        val p = BarometricFormula.pressureAt(3.0, 1013.25)
        assertEquals(3.0, BarometricFormula.relativeAltitudeM(p, 1013.25), 1e-9)
        assertEquals(0.0, BarometricFormula.relativeAltitudeM(1000.0, 1000.0), 1e-12)
    }

    @Test
    fun kalman_rejectsShortSpikeButFollowsPersistentChange() {
        val f = AltitudeKalmanFilter()
        var t = 0.0
        repeat(30) { f.update(0.0, 0.04, t); t += 1 }
        // Pico de 4 m durante 1 s (ventanilla abierta).
        f.update(4.0, 0.04, t); t += 1
        assertTrue("el pico debe rechazarse", abs(f.h) < 0.3)
        repeat(5) { f.update(0.0, 0.04, t); t += 1 }
        // Subida real y sostenida de 2 m.
        repeat(20) { f.update(2.0, 0.04, t); t += 1 }
        assertEquals(2.0, f.h, 0.2)
    }

    @Test
    fun fusion_calibratesAndTracksBarometricSlope() {
        val p0 = 1013.0
        val eng = AltitudeFusionEngine(hasBarometer = true)
        val rnd = Random(1)
        var t = 0.0
        eng.startCalibration(t)
        while (t < 4.05) {
            eng.onPressure(p0 + rnd.nextGaussian() * 0.01, t)
            t += 0.1
        }
        assertTrue(eng.tryFinishCalibration(t))
        assertEquals(p0, eng.basePressureHpa!!, 0.01)
        // Subir 3 m en 60 s con ruido.
        var last = 0.0
        for (step in 0..600) {
            val h = 3.0 * (step / 600.0)
            eng.onPressure(BarometricFormula.pressureAt(h, p0) + rnd.nextGaussian() * 0.01, t)
            if (step % 10 == 0) last = eng.estimate(t)!!.relativeM
            t += 0.1
        }
        assertEquals(3.0, last, 0.35)
    }

    @Test
    fun fusion_rebaselineShiftsZero() {
        val p0 = 1010.0
        val eng = AltitudeFusionEngine(hasBarometer = true)
        var t = 0.0
        eng.startCalibration(t)
        while (t < 4.1) { eng.onPressure(p0, t); t += 0.1 }
        eng.tryFinishCalibration(t)
        val p2 = BarometricFormula.pressureAt(2.0, p0)
        repeat(300) { eng.onPressure(p2, t); if (it % 10 == 0) eng.estimate(t); t += 0.1 }
        eng.startRebaseline(t)
        var shift: Double? = null
        repeat(60) {
            eng.onPressure(p2, t)
            if (it % 10 == 0) { eng.estimate(t); shift = shift ?: eng.tryFinishRebaseline(t) }
            t += 0.1
        }
        assertNotNull(shift)
        assertEquals(2.0, shift!!, 0.2)
        assertEquals(0.0, eng.estimate(t)!!.relativeM, 0.2)
    }

    @Test
    fun fusion_gpsModeWaitsForFixes() {
        val eng = AltitudeFusionEngine(hasBarometer = false)
        eng.startCalibration(0.0)
        assertTrue(!eng.tryFinishCalibration(5.0))
        assertNull(eng.estimate(5.0))
        listOf(5.0, 6.0, 7.0).forEach { eng.onGpsAltitude(30.0, 4.0, it) }
        assertTrue(eng.tryFinishCalibration(7.0))
        eng.onGpsAltitude(35.0, 4.0, 8.0)
        val e = eng.estimate(8.0)!!
        assertTrue(e.relativeM > 0.0 && e.relativeM < 5.0)
    }

    @Test
    fun loopClosure_removesLinearDrift() {
        val samples = (0 until 100).map { i ->
            val drift = 1.5 * i / 99.0           // deriva lineal de 1,5 m
            val terrain = if (i in 40..60) -2.0 else 0.0
            SampleEntity(
                trackId = 1, seq = i, timestamp = i * 1000L, lat = 0.0, lon = 0.0,
                altitudeRelM = terrain + drift, altitudeRelRawM = terrain + drift, distanceM = i * 10.0,
            )
        }
        val (fixed, err) = PostProcessing.applyLoopClosure(samples)
        assertEquals(1.5, err, 0.1)
        assertEquals(0.0, fixed.last().altitudeRelM, 0.1)
        assertEquals(-2.0, fixed[50].altitudeRelM, 0.1)
    }
}
