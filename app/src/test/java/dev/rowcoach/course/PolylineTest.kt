package dev.rowcoach.course

import dev.rowcoach.physics.LocalFrame
import dev.rowcoach.physics.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Shared helpers for course tests: build lines in metres around Castleconnell. */
object Geo {
    val origin = LatLon(52.7266, -8.5057)
    private val frame = LocalFrame(origin.lat, origin.lon)
    fun ll(e: Double, n: Double) = frame.toLatLon(Vec2(e, n)).let { (a, b) -> LatLon(a, b) }
    fun line(vararg en: Pair<Double, Double>) = Polyline(en.map { ll(it.first, it.second) })
}

class PolylineTest {
    @Test
    fun lengthAndPointAt() {
        val l = Geo.line(0.0 to 0.0, 0.0 to 300.0, 400.0 to 300.0) // north 300 m then east 400 m
        assertEquals(700.0, l.length, 0.05)
        val mid = l.toLocal(l.pointAt(500.0))
        assertEquals(200.0, mid.e, 0.05)
        assertEquals(300.0, mid.n, 0.05)
        // Clamped at the ends.
        assertEquals(0.0, l.toLocal(l.pointAt(-10.0)).norm, 0.01)
    }

    @Test
    fun resampleKeepsShapeAndSpacing() {
        val l = Geo.line(0.0 to 0.0, 0.0 to 300.0, 400.0 to 300.0)
        val r = l.resample(5.0)
        assertEquals(l.length, r.length, 0.5) // corner gets cut by < 1 m
        assertEquals(141, r.points.size)
        for (i in 1 until r.points.size) {
            assertEquals(5.0, r.cumulative[i] - r.cumulative[i - 1], 1.5)
        }
    }

    @Test
    fun projectionAlongCrossAndSign() {
        val l = Geo.line(0.0 to 0.0, 0.0 to 1000.0) // heading north
        val right = l.project(Geo.ll(20.0, 400.0)) // east of a northbound line = right
        assertEquals(400.0, right.along, 0.05)
        assertEquals(20.0, right.cross, 0.05)
        val left = l.project(Geo.ll(-15.0, 700.0))
        assertEquals(-15.0, left.cross, 0.05)
        // Beyond the end clamps to the last point.
        assertEquals(1000.0, l.project(Geo.ll(0.0, 1100.0)).along, 0.05)
    }

    @Test
    fun projectionWithHintMatchesFullSearch() {
        val pts = (0..200).map { i ->
            val a = i / 200.0 * PI
            500 * cos(a) to 500 * sin(a) // semicircle, r = 500 m
        }.toTypedArray()
        val l = Geo.line(*pts).resample(5.0)
        val p = Geo.ll(0.0, 480.0)
        val full = l.project(p)
        val hinted = l.project(p, hint = full.segment + 10)
        assertEquals(full.along, hinted.along, 1e-6)
        assertEquals(20.0, kotlin.math.abs(full.cross), 0.5)
    }

    @Test
    fun bearingFollowsBend() {
        val l = Geo.line(0.0 to 0.0, 0.0 to 500.0, 500.0 to 500.0).resample(5.0)
        assertEquals(0.0, l.bearingAt(200.0), 0.5)   // north
        assertEquals(90.0, l.bearingAt(800.0), 0.5)  // east
        val atCorner = l.bearingAt(500.0)
        assertTrue(atCorner in 30.0..60.0)          // smoothed through the corner
        assertEquals(270.0, l.reversed().bearingAt(200.0), 0.5) // west along the top leg
        assertEquals(180.0, l.reversed().bearingAt(800.0), 0.5) // then south
    }
}
