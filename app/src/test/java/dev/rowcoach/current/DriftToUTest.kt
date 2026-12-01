package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.course.Geo
import dev.rowcoach.physics.DriftCalibrator
import dev.rowcoach.physics.Vec2
import org.junit.Assert.assertEquals
import org.junit.Test

class DriftToUTest {
    // River runs north (upstream) 2 km: water flows south.
    private val course = Course("t", "t", upLane = Geo.line(0.0 to 0.0, 0.0 to 2000.0))

    private fun drift(v: Vec2, se: Double = 0.04) = DriftCalibrator.Result(v, se, 30, 30.0, true, null)

    @Test
    fun alongRiverPartIsCurrentCrossPartIsWind() {
        // 0.40 m/s south (current) plus 0.15 m/s east (wind push).
        val r = DriftToU.estimate(drift(Vec2(0.15, -0.40)), 1000.0, course, ShapeProfile.uniform(2000.0))
        assertEquals(0.40, r.estimate.u, 1e-9)
        assertEquals(0.40, r.alongRiverMps, 1e-9)
        assertEquals(0.15, r.crossRiverMps, 1e-9)
        assertEquals(CurrentMethod.DRIFT, r.estimate.method)
    }

    @Test
    fun driftInAFastSectionIsScaledToTheMean() {
        // Drift taken where the current runs 1.5× the average → U = 0.6 / 1.5 = 0.4.
        val shape = ShapeProfile(100.0, DoubleArray(20) { if (it == 10) 1.5 * 19 / 18.5 else 1.0 })
        val k = shape.at(1050.0)
        val r = DriftToU.estimate(drift(Vec2(0.0, -0.4 * k)), 1050.0, course, shape)
        assertEquals(0.4, r.estimate.u, 1e-9)
    }

    @Test
    fun uncertaintyHasAFloor() {
        val r = DriftToU.estimate(drift(Vec2(0.0, -0.3), se = 0.001), 500.0, course, ShapeProfile.uniform(2000.0))
        assertEquals(0.03, r.estimate.sigma, 1e-12)
    }
}
