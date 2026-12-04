package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CourseProgressTest {
    private val marks = listOf(
        Landmark("Boathouse", 0.0, LandmarkKind.BOATHOUSE),
        Landmark("Bridge", 1200.0, LandmarkKind.MARK),
        Landmark("Head finish", 2500.0, LandmarkKind.FINISH),
        Landmark("Spin", 3108.2, LandmarkKind.SPIN),
    )

    private fun at(s: Double, h: Heading, off: Double? = 3.0, on: Boolean = true) =
        CourseProgress.of(marks, 3108.2, CoursePosition(0.0, s, s, 0.0, heading = h, offLaneM = off, onCourse = on))

    @Test fun goingUpTheTurnIsTheSpin() {
        val p = at(1000.0, Heading.UP)
        assertEquals("Spin", p.turn!!.name)
        assertEquals(2108.2, p.toTurnM!!, 1e-9)
        assertEquals("Bridge", p.nextMark!!.name)
        assertEquals(200.0, p.toNextMarkM!!, 1e-9)
        assertEquals(3.0, p.offLineM!!, 0.0)
    }

    @Test fun comingDownTheTurnIsTheBoathouse() {
        val p = at(1000.0, Heading.DOWN)
        assertEquals("Boathouse", p.turn!!.name)
        assertEquals(1000.0, p.toTurnM!!, 1e-9)
        assertEquals("Boathouse", p.nextMark!!.name)
        assertEquals(1000.0, p.toNextMarkM!!, 1e-9)
    }

    @Test fun aMarkJustPassedStaysNextWithinGpsJitter() {
        assertEquals("Bridge", at(1203.0, Heading.UP).nextMark!!.name)
        assertEquals("Head finish", at(1210.0, Heading.UP).nextMark!!.name)
    }

    @Test fun overshootingTheSpinShowsZeroNotAGrowingDistance() {
        val p = at(3120.0, Heading.UP)
        assertEquals(0.0, p.toTurnM!!, 0.0)
        assertEquals("Spin", p.nextMark!!.name)
        assertEquals(0.0, p.toNextMarkM!!, 0.0)
    }

    @Test fun unknownHeadingHasNoTurn() {
        val p = at(500.0, Heading.UNKNOWN)
        assertNull(p.turn); assertNull(p.toTurnM); assertNull(p.nextMark)
        assertEquals(500.0, p.chainageM, 0.0)
    }

    @Test fun courseWithoutLandmarksUsesItsEnds() {
        val p = CourseProgress.of(emptyList(), 2000.0, CoursePosition(0.0, 400.0, 400.0, 0.0, heading = Heading.UP))
        assertEquals(1600.0, p.toTurnM!!, 1e-9)
        assertEquals("Spin", p.turn!!.name)
    }

    @Test fun offCourseIsReported() = assertFalse(at(800.0, Heading.UP, off = 60.0, on = false).onCourse)
}
