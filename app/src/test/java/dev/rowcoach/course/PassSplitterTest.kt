package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassSplitterTest {
    /** Synthetic session: [laps] out-and-backs of 3 km north, 5 s fixes, pauses at both ends. */
    private fun session(laps: Int, seed: Long = 1, pauseAtSpin: Int = 6, endFar: Boolean = false): List<TrackFix> {
        val rnd = java.util.Random(seed)
        val out = mutableListOf<TrackFix>()
        var t = 0.0
        fun at(e: Double, n: Double) { val p = Geo.ll(e + rnd.nextGaussian() * 2, n + rnd.nextGaussian() * 2); out += TrackFix(t, p.lat, p.lon, 4.0); t += 5 }
        repeat(4) { at(0.0, 0.0) }
        repeat(laps) { lap ->
            for (k in 1..150) at(20.0, k * 20.0)              // up at 4 m/s
            repeat(pauseAtSpin) { at(0.0, 3010.0) }            // spin, drifting
            if (endFar && lap == laps - 1) return out
            for (k in 149 downTo 0) at(-20.0, k * 20.0)       // down
            repeat(5) { at(0.0, -10.0) }                        // easy at the boathouse
        }
        return out
    }

    @Test fun oneLap() = check(1)
    @Test fun twoLaps() = check(2)
    @Test fun threeLaps() = check(3)

    private fun check(laps: Int) {
        val p = PassSplitter.split(session(laps))
        assertEquals(2 * laps, p.size)
        p.forEachIndexed { i, pass ->
            assertEquals(if (i % 2 == 0) PassDirection.UP else PassDirection.DOWN, pass.direction)
            assertTrue(pass.fixes.size in 140..170)
        }
    }

    @Test
    fun oneWaySessionEndsWithUpPass() {
        val p = PassSplitter.split(session(2, endFar = true))
        assertEquals(listOf(PassDirection.UP, PassDirection.DOWN, PassDirection.UP), p.map { it.direction })
    }

    @Test
    fun longPauseAtSpinStillSplitsOnce() {
        assertEquals(4, PassSplitter.split(session(2, pauseAtSpin = 60)).size)
    }

    @Test
    fun tinyTrackGivesNothing() {
        assertEquals(0, PassSplitter.split(session(1).take(2)).size)
    }
}
