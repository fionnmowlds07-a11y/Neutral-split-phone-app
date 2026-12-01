package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class CourseGpxTest {
    /** Out-and-back: north 3 km on the east side (x = +20), spin, back on the west side (x = −20). */
    private fun outingGpx(returnHome: Boolean = true): String = buildString {
        val t0 = Instant.parse("2026-12-01T09:00:00Z")
        appendLine("""<?xml version="1.0"?><gpx version="1.1" creator="Strava" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>""")
        var t = 0L
        fun pt(e: Double, n: Double) {
            val p = Geo.ll(e, n)
            appendLine("""<trkpt lat="${p.lat}" lon="${p.lon}"><ele>20</ele><time>${t0.plusSeconds(t++)}</time></trkpt>""")
        }
        for (k in 0..750) pt(20.0, k * 4.0)            // up at 4 m/s
        for (k in 0..20) pt(20.0 - 2.0 * k, 3000.0)    // spin across the river
        if (returnHome) for (k in 0..750) pt(-20.0, 3000.0 - k * 4.0)
        appendLine("</trkseg></trk></gpx>")
    }

    @Test
    fun readsStravaStyleTrack() {
        val f = CourseGpx.readFixes(outingGpx())
        assertEquals(751 + 21 + 751, f.size)
        assertEquals(1.0, f[1].tSec - f[0].tSec, 1e-9)
    }

    @Test
    fun outAndBackBecomesTwoLanes() {
        val c = CourseGpx.importCourse(outingGpx(), "castleconnell", "Castleconnell – O'Briensbridge")
        assertNotNull(c.upLane); assertNotNull(c.downLane)
        assertEquals(3000.0, c.lengthM, 30.0)
        // The centreline runs up the middle of the river.
        val mid = c.centreline.toLocal(c.centreline.pointAt(1500.0))
        val start = c.centreline.toLocal(Geo.ll(0.0, 0.0))
        assertEquals(0.0, mid.e - start.e, 2.0)
        assertEquals(listOf(LandmarkKind.BOATHOUSE, LandmarkKind.SPIN), c.landmarks.map { it.kind })
        assertEquals(c.lengthM, c.landmarks[1].chainageM, 1e-9)
        // Upstream = the way we rowed out = north, so the water flows south.
        assertEquals(180.0, c.downstreamBearingAt(1500.0), 2.0)
    }

    @Test
    fun oneWayTrackIsUpLaneOnly() {
        val c = CourseGpx.importCourse(outingGpx(returnHome = false), "x", "x")
        assertNotNull(c.upLane)
        assertNull(c.downLane)
    }

    @Test
    fun exportReimportsToTheSameCourse() {
        val c = CourseGpx.importCourse(outingGpx(), "castleconnell", "Castleconnell")
        val gpx = CourseGpx.export(c)
        // Re-import treats the two exported tracks as one track: up then down, which is an out-and-back.
        val again = CourseGpx.importCourse(gpx, "castleconnell", "Castleconnell")
        assertEquals(c.lengthM, again.lengthM, 15.0)
    }
}
