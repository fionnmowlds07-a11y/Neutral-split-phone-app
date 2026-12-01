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

class RiverDirectionTest {
    @Test
    fun downstreamFollowsTheBend() {
        // Upstream runs north 1 km then east 1 km, so the water flows west then south.
        val up = Geo.line(0.0 to 0.0, 0.0 to 1000.0, 1000.0 to 1000.0)
        val c = Course("t", "t", upLane = up)
        assertEquals(180.0, c.downstreamBearingAt(400.0), 1.0)   // on the north leg the water flows south
        assertEquals(270.0, c.downstreamBearingAt(1600.0), 1.0)  // on the east leg it flows west
        val u = c.downstreamUnitAt(400.0)
        assertEquals(-1.0, u.n, 1e-3)
        assertEquals(1.0, u.norm, 1e-9)
    }
}
