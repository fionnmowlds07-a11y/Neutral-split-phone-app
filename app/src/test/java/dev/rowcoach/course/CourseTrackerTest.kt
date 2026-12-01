package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic course and boat for tracker tests: a gently bending 3 km river, lanes ±20 m. */
object TrackerFixtures {
    fun centre(y: Double) = 150 * kotlin.math.sin(y / 3000 * 2.0)
    val course: Course by lazy {
        val ys = (0..300).map { it * 10.0 }
        Course(
            "t", "t",
            upLane = Geo.line(*ys.map { (centre(it) + 20) to it }.toTypedArray()),
            downLane = Geo.line(*ys.reversed().map { (centre(it) - 20) to it }.toTypedArray()),
            landmarks = listOf(Landmark("Boathouse", 0.0, LandmarkKind.BOATHOUSE), Landmark("Spin", 3000.0, LandmarkKind.SPIN)),
        )
    }

    /**
     * One lap at [speed] m/s with fixes every [dt] s: up the east lane, a spin with a pause, and
     * down the west lane. GPS noise [noise] m and a slow steering weave of ±[weave] m.
     */
    fun lap(speed: Double = 4.0, dt: Double = 1.0, noise: Double = 3.0, weave: Double = 6.0, seed: Long = 1, pause: Int = 20): List<TrackFix> {
        val rnd = java.util.Random(seed)
        val out = mutableListOf<TrackFix>()
        var t = 0.0
        fun at(x: Double, y: Double) {
            val w = weave * kotlin.math.sin(t / 40)
            val p = Geo.ll(x + w + rnd.nextGaussian() * noise, y + rnd.nextGaussian() * noise)
            out += TrackFix(t, p.lat, p.lon, noise.coerceAtLeast(2.0)); t += dt
        }
        var y = 10.0
        while (y < 2980) { at(centre(y) + 20, y); y += speed * dt }
        repeat((pause / dt).toInt()) { at(centre(2990.0), 2990.0) }
        y = 2980.0
        while (y > 10) { at(centre(y) - 20, y); y -= speed * dt }
        return out
    }
}

class CourseTrackerTest {
    @Test
    fun chainageFollowsTheBoat() {
        val tr = CourseTracker(TrackerFixtures.course)
        val p = Geo.ll(TrackerFixtures.centre(1234.0) + 20, 1234.0)
        val pos = tr.update(TrackFix(0.0, p.lat, p.lon, 3.0))
        assertEquals(1234.0, pos.rawChainageM, 15.0) // bend: chainage is along the river, not straight north
        assertEquals(20.0, pos.crossFromCentreM, 2.0)
    }

    private fun run(fixes: List<TrackFix>): List<CoursePosition> {
        val tr = CourseTracker(TrackerFixtures.course)
        return fixes.map(tr::update)
    }

    @Test
    fun filteredSpeedAndDistanceIgnoreNoiseAndWeave() {
        for (dt in listOf(1.0, 4.0)) {
            val pos = run(TrackerFixtures.lap(speed = 4.0, dt = dt))
            // Mid up-leg: along-river speed ≈ +4 m/s; mid down-leg ≈ −4 m/s.
            val up = pos.filter { it.chainageM in 500.0..2500.0 && it.tSec < 600 }
            val down = pos.filter { it.chainageM in 500.0..2500.0 && it.tSec > 800 }
            assertEquals("dt=$dt", 4.0, up.map { it.alongRiverMps }.average(), 0.1)
            assertEquals("dt=$dt", -4.0, down.map { it.alongRiverMps }.average(), 0.1)
            // Out ~2,970 m and back ~2,970 m of river: course distance ≈ 5,940 m (raw GPS would over-read).
            assertEquals("dt=$dt", 5940.0, pos.last().courseDistanceM, 60.0)
        }
    }

    @Test
    fun recoversAfterGpsGap() {
        val fixes = TrackerFixtures.lap().filterNot { it.tSec in 200.0..260.0 } // 60 s outage mid up-leg
        val pos = run(fixes)
        val after = pos.first { it.tSec > 270 }
        assertEquals(after.rawChainageM, after.chainageM, 15.0)
    }

    @Test
    fun headingIsUpThenDownAndStableAtTheSpin() {
        val pos = run(TrackerFixtures.lap(pause = 60))
        val turnT = pos.first { it.rawChainageM > 2950 }.tSec
        val beforeSpin = pos.filter { it.tSec in 30.0..turnT - 10 }
        val afterSpin = pos.filter { it.tSec > turnT + 90 && it.chainageM > 50 }
        assertTrue(beforeSpin.all { it.heading == Heading.UP })
        assertTrue(afterSpin.all { it.heading == Heading.DOWN })
        // Exactly one change of heading over the lap.
        val changes = pos.map { it.heading }.filter { it != Heading.UNKNOWN }.zipWithNext().count { (a, b) -> a != b }
        assertEquals(1, changes)
    }

    @Test
    fun laneMatchesWhereTheBoatIs() {
        val pos = run(TrackerFixtures.lap())
        val turnT = pos.first { it.rawChainageM > 2950 }.tSec
        val upLeg = pos.filter { it.tSec in 20.0..turnT - 20 }
        val downLeg = pos.filter { it.tSec > turnT + 60 && it.chainageM > 50 }
        val upOk = upLeg.count { it.lane == Lane.UP } / upLeg.size.toDouble()
        val downOk = downLeg.count { it.lane == Lane.DOWN } / downLeg.size.toDouble()
        assertTrue("up $upOk", upOk > 0.99)
        assertTrue("down $downOk", downOk > 0.99)
        assertTrue(upLeg.all { it.onCourse })
    }

    @Test
    fun offCourseAfterLeavingTheRiverAndBackOn() {
        val tr = CourseTracker(TrackerFixtures.course)
        fun at(t: Double, x: Double, y: Double) = Geo.ll(x, y).let { tr.update(TrackFix(t, it.lat, it.lon, 3.0)) }
        at(0.0, TrackerFixtures.centre(500.0) + 20, 500.0)
        // 120 m off to the side (e.g. tied up at a different pontoon) for 30 s.
        val off = (1..30).map { at(it.toDouble(), TrackerFixtures.centre(500.0) + 140, 500.0) }
        assertTrue(off.first().onCourse)       // not immediately
        assertTrue(!off.last().onCourse)       // after 15 s
        val dist = off.last().courseDistanceM
        val back = at(31.0, TrackerFixtures.centre(500.0) + 20, 500.0)
        assertTrue(back.onCourse)
        assertEquals(dist, off[20].courseDistanceM, 1e-9) // no distance accrued while off course
    }

    @Test
    fun countsSpinsOverTwoLaps() {
        val lap1 = TrackerFixtures.lap(seed = 1)
        val t0 = lap1.last().tSec + 30
        // Easy at the boathouse end then a second lap (time-shifted).
        val lap2 = TrackerFixtures.lap(seed = 2).map { it.copy(tSec = it.tSec + t0) }
        val pos = run(lap1 + lap2)
        // Spin at O'Briensbridge, turn at the boathouse, spin again: three turns.
        assertEquals(3, pos.last().spins)
        val turnT = pos.first { it.rawChainageM > 2950 }.tSec
        // Spin registered within 10 s of the boat actually turning (after the 20 s pause).
        val spunAt = pos.first { it.spins == 1 }.tSec
        assertTrue("spun at $spunAt, turn $turnT", spunAt - (turnT + 20) < 15)
    }

    @Test
    fun headingFlipMidRiverIsNotASpin() {
        val tr = CourseTracker(TrackerFixtures.course)
        var t = 0.0
        fun go(from: Double, to: Double) {
            val step = if (to > from) 4.0 else -4.0
            var y = from
            while ((step > 0 && y < to) || (step < 0 && y > to)) {
                val p = Geo.ll(TrackerFixtures.centre(y) + 20, y); tr.update(TrackFix(t, p.lat, p.lon, 3.0)); t += 1; y += step
            }
        }
        go(800.0, 1500.0); go(1500.0, 1200.0)
        assertEquals(0, tr.position!!.spins)
        assertEquals(Heading.DOWN, tr.position!!.heading)
    }
}
