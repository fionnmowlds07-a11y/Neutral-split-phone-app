package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.course.Geo
import dev.rowcoach.course.Heading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassPairEstimatorTest {
    private val course = Course("t", "t", upLane = Geo.line(0.0 to 0.0, 0.0 to 3000.0))

    /**
     * Rows one lap: up at [upSpm] and down at [downSpm], through-water speed from rate
     * (a bit faster at higher rate), current U·k(s), 1 Hz updates with speed noise.
     */
    private fun lap(est: PassPairEstimator, u: Double, shape: ShapeProfile, upSpm: Double = 24.0, downSpm: Double = 24.0, t0: Double = 0.0, seed: Long = 1): Double {
        val rnd = java.util.Random(seed)
        var t = t0
        fun water(spm: Double) = 3.2 + (spm - 18) * 0.08
        var s = 10.0
        while (s < 2990) {
            val c = u * shape.at(s)
            val v = water(upSpm) - c + rnd.nextGaussian() * 0.15
            est.update(t, s, v, upSpm + rnd.nextGaussian() * 0.5, Heading.UP, true); s += v; t += 1
        }
        repeat(30) { est.update(t, 2995.0, 0.0, null, Heading.UNKNOWN, true); t += 1 }
        while (s > 10) {
            val c = u * shape.at(s)
            val v = water(downSpm) + c + rnd.nextGaussian() * 0.15
            est.update(t, s, -v, downSpm + rnd.nextGaussian() * 0.5, Heading.DOWN, true); s -= v; t += 1
        }
        est.update(t, 0.0, 0.0, null, Heading.UNKNOWN, false)
        return t
    }

    @Test
    fun matchedLapRecoversU() {
        val shape = ShapeProfile.uniform(3000.0)
        val est = PassPairEstimator(course, shape)
        val t = lap(est, u = 0.35, shape = shape)
        val e = est.estimate(t)!!
        assertEquals(0.35, e.u, 0.05)
        assertTrue(est.pairs.size >= 10)
        assertEquals(CurrentMethod.PASSES, e.method)
    }

    @Test
    fun recoversUWithANonUniformCurrent() {
        val shape = ShapeProfile(100.0, DoubleArray(30) { if (it in 10..19) 1.6 else 0.7 })
        val est = PassPairEstimator(course, shape)
        val t = lap(est, u = 0.3, shape = shape)
        assertEquals(0.3, est.estimate(t)!!.u, 0.05)
    }

    @Test
    fun mismatchedRateGivesNoPairs() {
        val shape = ShapeProfile.uniform(3000.0)
        val est = PassPairEstimator(course, shape)
        val t = lap(est, u = 0.35, shape = shape, upSpm = 20.0, downSpm = 28.0)
        assertTrue(est.pairs.isEmpty())
        assertNull(est.estimate(t))
    }

    @Test
    fun oldPairsAgeOut() {
        val shape = ShapeProfile.uniform(3000.0)
        val est = PassPairEstimator(course, shape)
        val t = lap(est, u = 0.35, shape = shape)
        assertNull(est.estimate(t + 2 * 3600))
    }
}
