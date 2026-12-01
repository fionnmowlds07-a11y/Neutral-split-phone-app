package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.course.Geo
import dev.rowcoach.physics.Vec2
import org.junit.Assert.assertEquals
import org.junit.Test

class CourseCurrentModelTest {
    // Upstream runs north 1 km then east 1 km, so the water flows west then south.
    private val course = Course("t", "t", upLane = Geo.line(0.0 to 0.0, 0.0 to 1000.0, 1000.0 to 1000.0))

    @Test
    fun currentFollowsTheBend() {
        val m = CourseCurrentModel(course, u = 0.4)
        val onNorthLeg = m.currentAt(400.0)
        assertEquals(0.0, onNorthLeg.e, 1e-3); assertEquals(-0.4, onNorthLeg.n, 1e-3) // flowing south
        val onEastLeg = m.currentAt(1600.0)
        assertEquals(-0.4, onEastLeg.e, 1e-3); assertEquals(0.0, onEastLeg.n, 1e-3)   // flowing west
        assertEquals(Vec2.ZERO, m.currentAt(null))                                      // off course
    }

    /**
     * Why it matters: a boat rowing east along the second leg at 4 m/s through the water. A single
     * vector measured on the first leg (pointing south) gets water speed badly wrong there.
     */
    @Test
    fun waterSpeedIsRightInTheBendWhereOneVectorIsWrong() {
        val m = CourseCurrentModel(course, u = 0.5)
        val trueCurrent = m.currentAt(1600.0)                  // west, 0.5
        val ground = Vec2(4.0, 0.0) + trueCurrent              // rowing upstream (east): 3.5 m/s over ground
        val withModel = (ground - m.currentAt(1600.0)).norm
        val withSingleVector = (ground - m.currentAt(400.0)).norm
        assertEquals(4.0, withModel, 1e-9)
        // The single vector points across this leg, so it reads ~3.54 m/s: 0.46 m/s slow, ~15 s/500 m.
        assertEquals(3.54, withSingleVector, 0.01)
    }

    @Test
    fun shapeScalesSpeedAlongTheRiver() {
        // Faster in the middle third.
        val shape = ShapeProfile(100.0, DoubleArray(20) { if (it in 7..12) 1.5 else 0.8 })
        val m = CourseCurrentModel(course, u = 0.4, shape = shape)
        val mean = shape.values.average()
        assertEquals(1.0, mean, 1e-9)
        assertEquals(true, m.speedAt(1000.0) > m.speedAt(200.0))
        assertEquals(m.speedAt(1000.0), m.currentAt(1000.0).norm, 1e-9)
    }

    @Test
    fun uniformShapeIsOne() {
        val s = ShapeProfile.uniform(2000.0)
        assertEquals(20, s.values.size)
        assertEquals(1.0, s.at(1234.0), 1e-12)
    }
}
