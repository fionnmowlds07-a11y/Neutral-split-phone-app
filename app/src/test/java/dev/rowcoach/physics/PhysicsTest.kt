package dev.rowcoach.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class PhysicsTest {
    private val lat0 = 54.6
    private val lon0 = -5.93
    private val frame = LocalFrame(lat0, lon0)

    @Test
    fun enuRoundTrip() {
        val p = Vec2(1234.5, -876.2)
        val (lat, lon) = frame.toLatLon(p)
        val back = frame.toEnu(lat, lon)
        assertEquals(p.e, back.e, 1e-6)
        assertEquals(p.n, back.n, 1e-6)
        // Cross-check against haversine.
        assertEquals(p.norm, haversine(lat0, lon0, lat, lon), p.norm * 0.002)
    }

    @Test
    fun bearingConvention() {
        assertEquals(0.0, Vec2(0.0, 1.0).bearingDeg, 1e-9)
        assertEquals(90.0, Vec2(1.0, 0.0).bearingDeg, 1e-9)
        assertEquals(270.0, Vec2(-1.0, 0.0).bearingDeg, 1e-9)
        val v = Vec2.fromSpeedBearing(2.0, 135.0)
        assertEquals(135.0, v.bearingDeg, 1e-9)
        assertEquals(2.0, v.norm, 1e-9)
    }

    private fun driftSamples(current: Vec2, seconds: Int, noiseM: Double, seed: Long, doppler: Boolean): List<DriftCalibrator.Sample> {
        val rnd = Random(seed)
        return (0..seconds).map { t ->
            val p = current * t.toDouble() + Vec2(rnd.nextGaussian() * noiseM, rnd.nextGaussian() * noiseM)
            val (lat, lon) = frame.toLatLon(p)
            val d = if (doppler) current + Vec2(rnd.nextGaussian() * 0.1, rnd.nextGaussian() * 0.1) else null
            DriftCalibrator.Sample(t.toDouble(), lat, lon, noiseM, d)
        }
    }

    @Test
    fun driftRecoversCurrentFromPositionsOnly() {
        val truth = Vec2.fromSpeedBearing(0.4, 118.0)
        repeat(20) { seed ->
            val c = DriftCalibrator()
            driftSamples(truth, 30, 1.5, seed.toLong(), doppler = false).forEach(c::add)
            val r = c.result()
            assertTrue(r.reason ?: "", r.ok)
            assertEquals(0.0, (r.current - truth).norm, 0.12)
        }
    }

    @Test
    fun driftWithDopplerIsTighter() {
        val truth = Vec2.fromSpeedBearing(0.25, 300.0)
        val c = DriftCalibrator()
        driftSamples(truth, 30, 3.0, 7, doppler = true).forEach(c::add)
        val r = c.result()
        assertTrue(r.ok)
        assertEquals(0.0, (r.current - truth).norm, 0.06)
        assertTrue(r.stdErr < 0.06)
    }

    @Test
    fun driftRejectsTooFewSamples() {
        val c = DriftCalibrator()
        driftSamples(Vec2(0.1, 0.1), 4, 1.0, 1, doppler = false).forEach(c::add)
        assertFalse(c.result().ok)
    }

    @Test
    fun driftRejectsVeryNoisyGps() {
        val c = DriftCalibrator()
        driftSamples(Vec2(0.1, 0.1), 15, 25.0, 3, doppler = false).forEach(c::add)
        assertFalse(c.result().ok)
    }

    private fun waterSpeedAt(boatThroughWater: Vec2, current: Vec2): Double {
        val est = SpeedEstimator(smoothingSec = 0.0)
        est.current = current
        val ground = boatThroughWater + current
        val s = est.update(Fix(0.0, lat0, lon0, 3.0, ground.norm, ground.bearingDeg))
        return s.waterSpeed
    }

    @Test
    fun waterSpeedUpstreamDownstreamAndCrossing() {
        val current = Vec2.fromSpeedBearing(0.5, 90.0) // river flows east at 0.5 m/s
        // Rowing downstream at 4 m/s through water: ground 4.5, water 4.0
        assertEquals(4.0, waterSpeedAt(Vec2.fromSpeedBearing(4.0, 90.0), current), 1e-6)
        // Upstream: ground 3.5, water 4.0
        assertEquals(4.0, waterSpeedAt(Vec2.fromSpeedBearing(4.0, 270.0), current), 1e-6)
        // Crossing the stream heading north: ground speed is sqrt(16+0.25), water still 4.0
        assertEquals(4.0, waterSpeedAt(Vec2.fromSpeedBearing(4.0, 0.0), current), 1e-6)
        // Arbitrary heading
        assertEquals(4.0, waterSpeedAt(Vec2.fromSpeedBearing(4.0, 213.0), current), 1e-6)
    }

    @Test
    fun distancesIntegrate() {
        val est = SpeedEstimator(smoothingSec = 2.0)
        est.current = Vec2.fromSpeedBearing(0.5, 270.0)
        // Boat goes east at 4.5 m/s over ground against a 0.5 m/s current → 5 m/s through water.
        var p = Vec2.ZERO
        for (t in 0..100) {
            val (lat, lon) = frame.toLatLon(p)
            est.update(Fix(t.toDouble(), lat, lon, 3.0, 4.5, 90.0))
            p += Vec2(4.5, 0.0)
        }
        assertEquals(450.0, est.state.groundDistanceM, 1e-6)
        assertEquals(500.0, est.state.waterDistanceM, 1e-6)
        assertEquals(5.0, est.state.waterSpeed, 1e-3)
    }

    @Test
    fun splits() {
        assertEquals(125.0, splitSecondsPer500(4.0)!!, 1e-9)
        assertEquals("2:05.0", formatSplit(125.0))
        assertEquals("1:39.9", formatSplit(99.94))
        assertEquals("-:--.-", formatSplit(null))
        assertEquals(null, splitSecondsPer500(0.1))
        assertEquals("1:02:03", formatElapsed(3723.4))
    }
}
