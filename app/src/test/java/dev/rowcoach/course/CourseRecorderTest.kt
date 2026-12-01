package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CourseRecorderTest {
    private var t = 0.0
    private fun fix(e: Double, n: Double, acc: Double = 3.0) = Geo.ll(e, n).let { TrackFix(t++, it.lat, it.lon, acc) }

    /** Full guided lap: pontoon, up the east side 3 km with a mark at 1 km, spin, back down the west side. */
    private fun recordLap(r: CourseRecorder) {
        r.begin()
        repeat(12) { r.onFix(fix(0.0, 0.0)) }
        r.markBoathouse()
        for (k in 1..750) {
            r.onFix(fix(20.0, k * 4.0))
            if (k == 250) r.addMark("1 km")
        }
        r.markSpin()
        for (k in 0..750) r.onFix(fix(-20.0, 3000.0 - k * 4.0))
    }

    @Test
    fun fullLapBuildsCourseWithLandmarks() {
        val r = CourseRecorder()
        recordLap(r)
        assertEquals(CourseRecorder.Phase.DOWN, r.state.phase)
        assertEquals(3000.0, r.state.upLengthM, 20.0)
        val c = r.finish("castleconnell", "Castleconnell – O'Briensbridge")
        assertNotNull(c)
        c!!
        assertEquals(3000.0, c.lengthM, 30.0)
        val byName = c.landmarks.associateBy { it.name }
        assertEquals(0.0, byName["Boathouse"]!!.chainageM, 10.0) // pontoon sits beside the lanes
        assertEquals(1000.0, byName["1 km"]!!.chainageM, 10.0)
        assertEquals(c.lengthM, byName["Spin"]!!.chainageM, 15.0)
        assertEquals(CourseRecorder.Phase.IDLE, r.state.phase)
    }

    @Test
    fun reRecordDownLaneKeepsUpLaneAndMarks() {
        val r = CourseRecorder()
        recordLap(r)
        val first = r.finish("c", "C")!!
        r.begin(CourseRecorder.Mode.DOWN_ONLY)
        for (k in 0..750) r.onFix(fix(-25.0, 3000.0 - k * 4.0)) // a slightly different line
        val second = r.finish("c", "C", existing = first)!!
        assertEquals(first.upLane!!.length, second.upLane!!.length, 1e-6)
        assertEquals(first.landmarks.map { it.name }.toSet(), second.landmarks.map { it.name }.toSet())
    }

    @Test
    fun tooShortReturnsNullAndKeepsRecording() {
        val r = CourseRecorder()
        r.begin(CourseRecorder.Mode.UP_ONLY)
        repeat(5) { r.onFix(fix(0.0, it * 4.0)) }
        assertNull(r.finish("c", "C"))
        assertEquals(CourseRecorder.Phase.UP, r.state.phase)
    }

    @Test
    fun ignoresFixesWhenIdleAndOutOfOrderCommands() {
        val r = CourseRecorder()
        r.onFix(fix(0.0, 0.0))
        r.markSpin()
        assertEquals(CourseRecorder.Phase.IDLE, r.state.phase)
        r.begin()
        r.markSpin() // can't spin before leaving the boathouse
        assertEquals(CourseRecorder.Phase.AT_BOATHOUSE, r.state.phase)
    }
}
