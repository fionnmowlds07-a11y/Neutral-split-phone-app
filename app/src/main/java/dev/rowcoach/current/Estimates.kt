package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.physics.DriftCalibrator

enum class CurrentMethod { NONE, GAUGE, DRIFT, PASSES }

/** One estimate of today's mean current speed U (m/s, + = downstream) with its 1-σ uncertainty. */
data class UEstimate(val u: Double, val sigma: Double, val method: CurrentMethod)

/**
 * Turns a drift measured on the course into an estimate of U.
 *
 * Only the along-river part of the drift is current; the cross-river part is mostly wind
 * pushing the boat, so it's reported separately rather than used.
 */
object DriftToU {
    data class Result(val estimate: UEstimate, val alongRiverMps: Double, val crossRiverMps: Double)

    fun estimate(drift: DriftCalibrator.Result, chainageM: Double, course: Course, shape: ShapeProfile): Result {
        val d = course.downstreamUnitAt(chainageM)
        val along = drift.current.e * d.e + drift.current.n * d.n
        val cross = (drift.current - d * along).norm
        val k = shape.at(chainageM)
        // Floor the uncertainty: even a clean fit can't see current to better than a few cm/s.
        val sigma = (drift.stdErr / k).coerceAtLeast(0.03)
        return Result(UEstimate(along / k, sigma, CurrentMethod.DRIFT), along, cross)
    }
}
