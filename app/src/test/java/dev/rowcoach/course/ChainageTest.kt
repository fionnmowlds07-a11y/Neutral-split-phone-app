package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainageTest {
    // River runs north for 3 km; up lane 20 m east, down lane 20 m west.
    private val course = Course(
        "t", "t",
        upLane = Geo.line(20.0 to 0.0, 20.0 to 3000.0),
        downLane = Geo.line(-20.0 to 3000.0, -20.0 to 0.0),
    )

    @Test
    fun bothLanesShareChainage() {
        val inUp = course.locate(Geo.ll(20.0, 1234.0))
        val inDown = course.locate(Geo.ll(-20.0, 1234.0))
        assertEquals(1234.0, inUp.chainageM, 1.0)
        assertEquals(inUp.chainageM, inDown.chainageM, 0.5)
        // + = right of upstream (north) = east.
        assertEquals(20.0, inUp.crossFromCentreM, 0.5)
        assertEquals(-20.0, inDown.crossFromCentreM, 0.5)
        assertEquals(0.0, inUp.distToUpLaneM!!, 0.5)
        assertEquals(40.0, inUp.distToDownLaneM!!, 0.5)
    }

    @Test
    fun boathouseIsZeroAndLengthMatches() {
        assertEquals(0.0, course.locate(Geo.ll(0.0, 0.0)).chainageM, 0.5)
        assertEquals(3000.0, course.lengthM, 2.0)
    }

    @Test
    fun hintGivesSameAnswer() {
        val p = Geo.ll(5.0, 2210.0)
        val full = course.locate(p)
        assertEquals(full.chainageM, course.locate(p, full.centreSegment - 5).chainageM, 1e-6)
        assertTrue(full.centreSegment > 0)
    }
}
