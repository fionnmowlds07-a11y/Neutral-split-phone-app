package dev.rowcoach.course

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The course shipped in assets must stay a sane Castleconnell – O'Briensbridge course. */
class BundledCourseTest {
    private val asset = listOf("src/main/assets/courses/castleconnell.json", "app/src/main/assets/courses/castleconnell.json")
        .map(::File).first { it.exists() }

    @Test
    fun bundledCourseParsesAndLooksRight() {
        val c = Course.fromJson(asset.readText())
        assertEquals("castleconnell", c.id)
        assertNotNull(c.upLane); assertNotNull(c.downLane)
        assertTrue("length ${c.lengthM}", c.lengthM in 3000.0..3300.0)
        assertTrue(c.landmarks.any { it.kind == LandmarkKind.BOATHOUSE })
        assertTrue(c.landmarks.any { it.kind == LandmarkKind.SPIN })
        // Starts by the club (OPW gauge 25343 is beside it).
        val start = c.centreline.points.first()
        assertTrue(dev.rowcoach.physics.haversine(start.lat, start.lon, 52.726644, -8.505666) < 500)
    }
}
