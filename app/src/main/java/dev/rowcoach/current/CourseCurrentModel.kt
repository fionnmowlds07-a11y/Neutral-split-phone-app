package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.physics.Vec2

/**
 * Relative current speed along the course, k(s), in fixed chainage bins (mean 1).
 * k > 1 where the river runs faster (narrow, shallow), k < 1 where it's slower (wide, deep).
 * Starts uniform; learned from drifts and pass pairs over many sessions (#14).
 */
class ShapeProfile(val binM: Double, values: DoubleArray) {
    val values: DoubleArray = normalised(values)

    /** Linear interpolation between bin centres; clamped at the ends. */
    fun at(chainageM: Double): Double {
        if (values.size == 1) return values[0]
        val x = (chainageM / binM - 0.5).coerceIn(0.0, values.size - 1.0)
        val i = x.toInt().coerceAtMost(values.size - 2)
        val f = x - i
        return values[i] * (1 - f) + values[i + 1] * f
    }

    companion object {
        const val DEFAULT_BIN_M = 100.0

        fun uniform(lengthM: Double, binM: Double = DEFAULT_BIN_M) =
            ShapeProfile(binM, DoubleArray(maxOf(1, Math.ceil(lengthM / binM).toInt())) { 1.0 })

        private fun normalised(v: DoubleArray): DoubleArray {
            require(v.isNotEmpty() && v.all { it.isFinite() && it > 0 }) { "Shape values must be positive" }
            val mean = v.average()
            return DoubleArray(v.size) { v[it] / mean }
        }
    }
}

/**
 * Current that follows the river: c(s) = U · k(s) · d(s).
 *
 * - d(s): unit vector pointing downstream at chainage s, from the course geometry, so the
 *   current's direction is right in every bend (one drift vector is only right on its heading).
 * - k(s): [ShapeProfile], how much faster or slower than average the current is at s.
 * - U: today's mean current speed, m/s, estimated by drifts, pass pairs and the gauge.
 */
class CourseCurrentModel(
    val course: Course,
    val u: Double,
    val shape: ShapeProfile = ShapeProfile.uniform(course.lengthM),
) : RiverCurrentModel {
    override fun currentAt(chainageM: Double?): Vec2 {
        val s = (chainageM ?: return Vec2.ZERO).coerceIn(0.0, course.lengthM)
        return course.downstreamUnitAt(s) * (u * shape.at(s))
    }

    /** Speed of the current at [chainageM] along the river, m/s (+ = flowing downstream). */
    fun speedAt(chainageM: Double) = u * shape.at(chainageM.coerceIn(0.0, course.lengthM))
}
