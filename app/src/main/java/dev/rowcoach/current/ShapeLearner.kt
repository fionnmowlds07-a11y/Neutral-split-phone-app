package dev.rowcoach.current

import dev.rowcoach.course.Course

/**
 * Learns k(s), the current's relative speed along the course, from each session's pass pairs.
 *
 * Each pair measured the local current U·k(s) in one bin; dividing by that session's U gives a
 * sample of k at that chainage. Bins are updated with a slow exponential average so one odd
 * session (wind, a mismatched pair) can't reshape the river, then renormalised to mean 1 and
 * interpolated between pair locations (no repeated smoothing, which would blur it every session).
 */
object ShapeLearner {
    /** Below this U the ratio uk / U is too noisy to learn from (slack water). */
    const val MIN_U = 0.12
    const val ALPHA = 0.3

    fun currentShape(course: Course): ShapeProfile =
        course.currentShape?.takeIf { it.isNotEmpty() && it.all { v -> v > 0 } }
            ?.let { ShapeProfile(course.currentShapeBinM, it.toDoubleArray()) }
            ?: ShapeProfile.uniform(course.lengthM)

    /** Returns [course] with its shape updated from [pairs] measured on a day with mean current [u]. */
    fun learn(course: Course, u: Double, pairs: List<PassPairEstimator.Pair>): Course {
        if (u < MIN_U || pairs.isEmpty()) return course
        val old = currentShape(course)
        val n = old.values.size
        // Per-chainage samples of k, averaged where several pairs share a place.
        val samples = pairs.groupBy { it.chainageM }
            .map { (ch, ps) -> ch to ps.map { (it.uk / u).coerceIn(0.2, 3.0) }.average() } // clamp: effort mismatches
            .sortedBy { it.first }
        // Pairs come every 250 m but the shape has 100 m bins: interpolate between samples (a
        // smooth target) instead of smoothing the stored profile, which would blur it a bit more
        // every session. Bins outside the sampled stretch keep their old value.
        val first = samples.first().first; val last = samples.last().first
        val updated = DoubleArray(n) { i ->
            val c = (i + 0.5) * old.binM
            if (c < first - old.binM || c > last + old.binM) return@DoubleArray old.values[i]
            val target = interpolate(samples, c)
            (1 - ALPHA) * old.values[i] + ALPHA * target
        }
        val shape = ShapeProfile(old.binM, updated) // normalises to mean 1
        return course.copy(currentShape = shape.values.toList(), currentShapeBinM = shape.binM)
    }

    private fun interpolate(pts: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= pts.first().first) return pts.first().second
        if (x >= pts.last().first) return pts.last().second
        val j = pts.indexOfFirst { it.first >= x }
        val (x0, y0) = pts[j - 1]; val (x1, y1) = pts[j]
        return y0 + (y1 - y0) * (x - x0) / (x1 - x0)
    }
}
