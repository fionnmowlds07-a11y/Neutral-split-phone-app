package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrackCleanerTest {
    /** A boat rowing north at 4 m/s, 1 Hz fixes, 1 m noise. */
    private fun track(seconds: Int, seed: Long = 1): MutableList<TrackFix> {
        val rnd = java.util.Random(seed)
        return (0..seconds).map { t ->
            val p = Geo.ll(rnd.nextGaussian(), t * 4.0 + rnd.nextGaussian())
            TrackFix(t.toDouble(), p.lat, p.lon, 3.0)
        }.toMutableList()
    }

    @Test
    fun cleanTrackPassesThrough() {
        val r = TrackCleaner.clean(track(500))
        assertEquals(2000.0, r.line!!.length, 15.0)
        assertEquals(0, r.droppedAccuracy + r.droppedJumps)
    }

    @Test
    fun dropsInaccurateFixesAndJumps() {
        val t = track(300)
        // A multipath spike 80 m sideways, and a fix with poor accuracy.
        t[100] = Geo.ll(80.0, 400.0).let { TrackFix(100.0, it.lat, it.lon, 4.0) }
        t[200] = t[200].copy(accuracyM = 25.0)
        val r = TrackCleaner.clean(t)
        assertEquals(1, r.droppedAccuracy)
        assertEquals(1, r.droppedJumps)
        val line = r.line!!
        // No point of the cleaned line strays far from the true track at x = 0.
        val worst = line.points.maxOf { abs(line.toLocal(it).e - line.toLocal(line.points[0]).e) }
        assertTrue("worst $worst", worst < 4.0)
    }

    @Test
    fun sittingStillDoesNotKnotTheLine() {
        val moving = track(100)
        val last = moving.last()
        // 60 s sat at the spin with ~0.3 m jitter.
        val rnd = java.util.Random(9)
        val still = (1..60).map { k ->
            val p = Geo.ll(rnd.nextGaussian() * 0.3, 400.0 + rnd.nextGaussian() * 0.3)
            TrackFix(last.tSec + k, p.lat, p.lon, 3.0)
        }
        val r = TrackCleaner.clean(moving + still)
        assertTrue(r.droppedStill > 40)
        assertEquals(400.0, r.line!!.length, 10.0)
    }

    @Test
    fun tooShortGivesNoLine() {
        assertNull(TrackCleaner.clean(track(5)).line)
        assertNull(TrackCleaner.clean(emptyList()).line)
    }
}
