package dev.rowcoach.current

import dev.rowcoach.current.LevelCurrentModel.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LevelCurrentModelTest {
    @Test
    fun tooFewSessionsGivesNoModel() = assertNull(LevelCurrentModel.fit(List(4) { Point(0.5, 0.0, 0.1) }))

    @Test
    fun slackDaysAtSimilarLevelsGiveAFlatPrediction() {
        // Like the Sep–Oct history: levels 0.48–0.6 m, U ≈ 0 with noise.
        val pts = listOf(Point(0.50, -0.04, 0.1), Point(0.55, 0.04, 0.12), Point(0.52, 0.01, 0.15), Point(0.58, -0.10, 0.15), Point(0.53, 0.13, 0.12))
        val f = LevelCurrentModel.fit(pts)!!
        assertEquals(0.0, f.slope, 0.0)
        val p = f.predict(0.55)!!
        assertEquals(0.0, p.u, 0.05)
        assertEquals(CurrentMethod.GAUGE, p.method)
        // A flood level never seen: no prediction rather than a wrong one.
        assertNull(f.predict(1.4))
    }

    @Test
    fun recoversARisingCurrentWithLevel() {
        // U = 0.8·(level − 0.5), levels 0.5–1.3 m, a little noise.
        val rnd = java.util.Random(3)
        val pts = (0 until 12).map { val l = 0.5 + it * 0.07; Point(l, 0.8 * (l - 0.5) + rnd.nextGaussian() * 0.03, 0.05) }
        val f = LevelCurrentModel.fit(pts)!!
        assertEquals(0.8, f.slope, 0.1)
        assertEquals(0.4, f.predict(1.0)!!.u, 0.05)
        assertNotNull(f.predict(1.35))   // within the 0.1 m margin
        assertNull(f.predict(1.6))
    }
}
