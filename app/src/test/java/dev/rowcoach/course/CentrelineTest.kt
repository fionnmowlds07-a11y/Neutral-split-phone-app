package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class CentrelineTest {
    @Test
    fun parallelLanesGiveTheMidline() {
        // River runs north; up lane 20 m east, down lane (rowed south) 20 m west.
        val up = Geo.line(20.0 to 0.0, 20.0 to 3000.0)
        val down = Geo.line(-20.0 to 3000.0, -20.0 to 0.0)
        val c = Centreline.build(up, down)
        assertEquals(3000.0, c.length, 2.0)
        for (s in listOf(100.0, 1500.0, 2900.0)) {
            val p = c.toLocal(c.pointAt(s))
            assertEquals(0.0, p.e, 0.5)
        }
        assertEquals(0.0, c.bearingAt(1500.0), 0.5) // oriented upstream
    }

    /** An S-shaped river: centre x = A sin(2πy/L); lanes offset ±w perpendicular to it. */
    @Test
    fun sBendSurvives() {
        val a = 250.0; val len = 3000.0; val w = 25.0
        fun centre(y: Double) = a * sin(2 * PI * y / len)
        fun slope(y: Double) = a * 2 * PI / len * cos(2 * PI * y / len)
        fun offset(y: Double, side: Double): Pair<Double, Double> {
            val dx = slope(y); val norm = kotlin.math.sqrt(1 + dx * dx)
            // Unit normal to (dx, 1) is (1, -dx)/norm.
            return (centre(y) + side * w / norm) to (y - side * w * dx / norm)
        }
        val ys = (0..600).map { it * len / 600 }
        val up = Geo.line(*ys.map { offset(it, +1.0) }.toTypedArray())
        val down = Geo.line(*ys.reversed().map { offset(it, -1.0) }.toTypedArray())
        val c = Centreline.build(up, down)
        var worst = 0.0
        for (k in 1 until 60) {
            val y = k * len / 60
            val pr = c.project(Geo.ll(centre(y), y))
            worst = maxOf(worst, abs(pr.cross))
        }
        assertTrue("worst deviation $worst m", worst < 3.0)
    }

    @Test
    fun singleLaneIsUsedOrientedUpstream() {
        val downOnly = Geo.line(0.0 to 2000.0, 0.0 to 0.0) // rowed south = downstream
        val c = Centreline.build(null, downOnly)
        assertEquals(0.0, c.bearingAt(1000.0), 0.5)       // centreline still points upstream
        assertEquals(2000.0, c.length, 1.0)
        val course = Course("t", "t", downLane = downOnly)
        assertEquals(c.length, course.centreline.length, 1e-9)
    }

    @Test
    fun noisyGpsLanesAreSmoothed() {
        val rnd = java.util.Random(4)
        val up = Geo.line(*(0..300).map { (15.0 + rnd.nextGaussian() * 3) to it * 10.0 }.toTypedArray())
        val down = Geo.line(*(300 downTo 0).map { (-15.0 + rnd.nextGaussian() * 3) to it * 10.0 }.toTypedArray())
        val c = Centreline.build(up, down)
        val devs = (1 until 59).map { abs(c.toLocal(c.pointAt(it * 50.0)).e) }
        // 3 m independent noise per point → about 0.9 m after midline + smoothing, so the RMS is the
        // meaningful check and the max is a loose outlier guard.
        val rms = kotlin.math.sqrt(devs.sumOf { it * it } / devs.size)
        assertTrue("rms $rms", rms < 1.5)
        assertTrue("max ${devs.max()}", devs.max() < 4.0)
    }
}
