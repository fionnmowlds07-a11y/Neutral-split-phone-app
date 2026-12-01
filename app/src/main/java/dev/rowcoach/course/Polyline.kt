package dev.rowcoach.course

import dev.rowcoach.physics.LocalFrame
import dev.rowcoach.physics.Vec2
import kotlin.math.hypot

data class LatLon(val lat: Double, val lon: Double)

/** Result of projecting a point onto a [Polyline]. */
data class Projection(
    /** Arc length from the start of the line to the foot of the perpendicular, metres. */
    val along: Double,
    /** Signed distance from the line, metres: positive = to the right of the line's direction. */
    val cross: Double,
    /** Index of the segment (points[i] → points[i+1]) the foot lies on. */
    val segment: Int,
)

/**
 * A path on the earth (lane, centreline, recorded track) with metric operations.
 *
 * Geometry is done in a local tangent plane anchored at the first point. Over a few km the
 * equirectangular approximation is accurate to well under a metre, far below GPS noise.
 */
class Polyline(val points: List<LatLon>) {
    init {
        require(points.size >= 2) { "A polyline needs at least two points" }
    }

    private val frame = LocalFrame(points[0].lat, points[0].lon)
    private val xy: List<Vec2> = points.map { frame.toEnu(it.lat, it.lon) }

    /** Cumulative arc length at each vertex; cumulative[0] = 0. */
    val cumulative: DoubleArray = DoubleArray(points.size).also { c ->
        for (i in 1 until points.size) c[i] = c[i - 1] + (xy[i] - xy[i - 1]).norm
    }

    val length: Double get() = cumulative.last()

    fun toLocal(p: LatLon): Vec2 = frame.toEnu(p.lat, p.lon)
    fun fromLocal(v: Vec2): LatLon = frame.toLatLon(v).let { (la, lo) -> LatLon(la, lo) }

    /** Point at arc length [s] (clamped to the ends). */
    fun pointAt(s: Double): LatLon = fromLocal(localAt(s))

    private fun localAt(s: Double): Vec2 {
        val d = s.coerceIn(0.0, length)
        var i = cumulative.binarySearch(d).let { if (it >= 0) it else -it - 2 }
        i = i.coerceIn(0, points.size - 2)
        val segLen = cumulative[i + 1] - cumulative[i]
        val f = if (segLen > 0) (d - cumulative[i]) / segLen else 0.0
        return xy[i] + (xy[i + 1] - xy[i]) * f
    }

    /** Equal arc-length spacing; always keeps both end points. */
    fun resample(spacing: Double): Polyline {
        require(spacing > 0)
        val n = maxOf(1, Math.round(length / spacing).toInt())
        return Polyline(List(n + 1) { k -> pointAt(length * k / n) })
    }

    fun reversed(): Polyline = Polyline(points.reversed())

    /**
     * Nearest point on the line to [p]. Linear in the number of segments, fine for ~1,000
     * vertices at 1 Hz. [hint] restricts the search to ±[window] segments around a previous
     * result, for tracking.
     */
    fun project(p: LatLon, hint: Int? = null, window: Int = 60): Projection {
        val q = toLocal(p)
        val range = if (hint == null) 0 until points.size - 1
        else (hint - window).coerceAtLeast(0) until (hint + window).coerceAtMost(points.size - 1)
        var best = Double.POSITIVE_INFINITY
        var bestSeg = 0
        var bestT = 0.0
        for (i in range) {
            val a = xy[i]
            val ab = xy[i + 1] - a
            val len2 = ab.e * ab.e + ab.n * ab.n
            val t = if (len2 > 0) (((q - a).e * ab.e + (q - a).n * ab.n) / len2).coerceIn(0.0, 1.0) else 0.0
            val foot = a + ab * t
            val d = (q - foot).norm
            if (d < best) { best = d; bestSeg = i; bestT = t }
        }
        val a = xy[bestSeg]
        val ab = xy[bestSeg + 1] - a
        val foot = a + ab * bestT
        // Cross product z of (direction × to-point): negative means the point is to the right.
        val z = ab.e * (q - foot).n - ab.n * (q - foot).e
        val sign = if (z > 0) -1.0 else 1.0
        val along = cumulative[bestSeg] + hypot(ab.e, ab.n) * bestT
        return Projection(along, sign * best, bestSeg)
    }

    /**
     * Compass bearing (degrees) of the line's direction at arc length [s], averaged over
     * ±[halfWindow] metres so GPS-recorded kinks don't make it jump.
     */
    fun bearingAt(s: Double, halfWindow: Double = 25.0): Double {
        val a = localAt(s - halfWindow)
        val b = localAt(s + halfWindow)
        return (b - a).bearingDeg
    }
}
