package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class CourseBuilderTest {
    /** A bending river: centre x(y); up lane +18 m, down lane −15 m (rows don't have to be symmetric). */
    private fun centre(y: Double) = 180 * sin(y / 3300 * 2.2)
    private val upOff = 18.0
    private val downOff = -15.0

    /** One session of [laps] laps, 5 s fixes, ±6 m steering wobble and 3 m GPS noise. */
    private fun session(seed: Long, laps: Int): List<TrackFix> {
        val rnd = java.util.Random(seed)
        val out = mutableListOf<TrackFix>()
        var t = 0.0
        var wobble = 0.0
        fun at(x: Double, y: Double) {
            wobble = 0.9 * wobble + rnd.nextGaussian() * 1.5
            val p = Geo.ll(x + wobble + rnd.nextGaussian() * 3, y + rnd.nextGaussian() * 3)
            out += TrackFix(t, p.lat, p.lon, 4.0); t += 5
        }
        repeat(3) { at(0.0, 0.0) }
        repeat(laps) {
            for (k in 1..165) { val y = k * 20.0; at(centre(y) + upOff, y) }
            repeat(4) { at(centre(3300.0), 3310.0) }
            for (k in 164 downTo 0) { val y = k * 20.0; at(centre(y) + downOff, y) }
        }
        return out
    }

    @Test
    fun recoversLanesFromManyNoisySessions() {
        val tracks = (1..7).map { session(it.toLong(), laps = 1 + it % 3) }
        val r = CourseBuilder.fromTracks(tracks, "castleconnell", "Castleconnell – O'Briensbridge")
        val c = r.course
        assertEquals(14, r.report.upPasses) // laps 2+3+1+2+3+1+2
        assertEquals(14, r.report.downPasses)
        assertEquals(3300.0, c.lengthM, 60.0)
        // Lane lines sit on the true lanes: RMS error at 30 checkpoints along the middle of the course.
        fun rms(lane: Polyline, off: Double): Double {
            val errs = (1..30).map { k ->
                val y = 300 + k * 90.0
                abs(lane.project(Geo.ll(centre(y) + off, y)).cross)
            }
            return kotlin.math.sqrt(errs.sumOf { it * it } / errs.size)
        }
        val up = rms(c.upLane!!, upOff); val down = rms(c.downLane!!, downOff)
        assertTrue("up rms $up", up < 2.0)
        assertTrue("down rms $down", down < 2.0)
        assertEquals(33.0, r.report.laneSeparationM, 3.0)
        assertTrue(r.report.upLaneIqrM in 3.0..15.0)
        assertTrue(r.report.binsFilledFraction > 0.9)
        assertEquals(0.0, c.landmarks.first { it.kind == LandmarkKind.BOATHOUSE }.chainageM, 30.0)
        assertEquals(c.lengthM, c.landmarks.first { it.kind == LandmarkKind.SPIN }.chainageM, 60.0)
    }

    @Test
    fun oneWaySessionsOnlyGiveAClearError() {
        // Each session is a single up pass (rowed away and never came back on the watch).
        val oneWay = (1..3).map { seed -> session(seed.toLong(), 1).let { s -> s.take(s.size / 2) } }
        val e = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            CourseBuilder.fromTracks(oneWay, "c", "C")
        }
        assertTrue(e.message!!.isNotBlank())
    }

    @Test
    fun medianOfEvenAndOdd() {
        assertEquals(2.0, CourseBuilder.median(listOf(3.0, 1.0, 2.0)), 1e-12)
        assertEquals(2.5, CourseBuilder.median(listOf(4.0, 1.0, 2.0, 3.0)), 1e-12)
    }
}
