package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.course.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapeLearnerTest {
    private val course = Course("t", "t", upLane = Geo.line(0.0 to 0.0, 0.0 to 3000.0))

    /** True shape: faster in the middle kilometre. */
    private fun trueK(s: Double) = if (s in 1000.0..2000.0) 1.5 else 0.75

    private fun pairs(u: Double) = (0 until 12).map { b ->
        val s = (b + 0.5) * 250
        PassPairEstimator.Pair(0.0, b, s, u * trueK(s), u)
    }

    @Test
    fun convergesTowardsTheTrueShapeOverSessions() {
        var c = course
        repeat(8) { c = ShapeLearner.learn(c, 0.4, pairs(0.4)) }
        val k = ShapeLearner.currentShape(c)
        assertEquals(1.0, k.values.average(), 1e-9)
        assertTrue("middle ${k.at(1500.0)} vs end ${k.at(300.0)}", k.at(1500.0) / k.at(300.0) > 1.6)
    }

    @Test
    fun slackWaterDoesNotLearn() {
        assertSame(course, ShapeLearner.learn(course, 0.05, pairs(0.05)))
    }

    @Test
    fun shapeSurvivesCourseJson() {
        val c = ShapeLearner.learn(course, 0.4, pairs(0.4))
        val back = Course.fromJson(c.toJson())
        assertEquals(c.currentShape!!.size, back.currentShape!!.size)
        assertEquals(c.currentShape!![12], back.currentShape!![12], 1e-3)
        // Courses saved before #14 have no shape: uniform.
        assertEquals(1.0, ShapeLearner.currentShape(course).at(1500.0), 1e-12)
    }
}
