package dev.rowcoach.course

import org.junit.Assert.assertEquals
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
}
