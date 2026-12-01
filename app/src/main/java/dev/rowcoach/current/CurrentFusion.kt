package dev.rowcoach.current

import kotlin.math.sqrt

/**
 * Combines everything we know about today's current speed U into one estimate with an
 * uncertainty: a prior (e.g. from the river gauge, #16), drifts, and the rolling pass-pair
 * estimate.
 *
 * Inverse-variance weighting, evaluated on demand rather than as a running filter: the pass-pair
 * estimate is itself a rolling average, so feeding it repeatedly into a filter would count the
 * same passes many times. Drifts lose confidence with age (σ² grows by [driftAgingVarPerHour] per
 * hour) because the current changes through a session — e.g. when Parteen releases change.
 */
class CurrentFusion(private val driftAgingVarPerHour: Double = 0.08 * 0.08) {
    private data class Timed(val e: UEstimate, val t: Double)

    private val drifts = mutableListOf<Timed>()
    var prior: UEstimate? = null

    fun addDrift(e: UEstimate, t: Double) { drifts += Timed(e, t) }
    fun clearDrifts() = drifts.clear()

    fun estimate(now: Double, passes: UEstimate?): UEstimate? {
        val parts = mutableListOf<UEstimate>()
        prior?.let { parts += it }
        drifts.forEach { d ->
            val ageH = ((now - d.t) / 3600).coerceAtLeast(0.0)
            parts += d.e.copy(sigma = sqrt(d.e.sigma * d.e.sigma + driftAgingVarPerHour * ageH))
        }
        passes?.let { parts += it }
        if (parts.isEmpty()) return null
        val w = parts.map { 1 / (it.sigma * it.sigma) }
        val u = parts.indices.sumOf { parts[it].u * w[it] } / w.sum()
        val sigma = sqrt(1 / w.sum())
        // Report the source carrying the most weight, so the UI can say what drives the number.
        val main = parts[w.indices.maxBy { w[it] }].method
        return UEstimate(u, sigma, main)
    }
}
