package dev.rowcoach.current

import kotlin.math.sqrt

/**
 * Learns how today's current U relates to the river level at the Castleconnell gauge (#16), from
 * past sessions where both were recorded, and predicts U from the level before anyone drifts.
 *
 * Deliberately conservative:
 * - needs [MIN_POINTS] sessions;
 * - fits a straight line by weighted least squares, or just a weighted mean when the levels seen
 *   are too close together to tell a slope (the usual case until a spill is logged);
 * - only predicts **within the range of levels it has seen** (± [MARGIN_M]). A flood level it has
 *   never seen gets no prediction, because extrapolating a fit from slack-water days to a spill
 *   would be wrong exactly when it matters.
 */
object LevelCurrentModel {
    const val MIN_POINTS = 5
    const val MARGIN_M = 0.1
    /** Below this spread of levels a slope can't be told from noise. */
    const val MIN_LEVEL_SPREAD_M = 0.15

    data class Point(val levelM: Double, val u: Double, val sigma: Double)

    data class Fit(val intercept: Double, val slope: Double, val residualSigma: Double, val minLevel: Double, val maxLevel: Double, val n: Int) {
        fun predict(levelM: Double): UEstimate? {
            if (levelM < minLevel - MARGIN_M || levelM > maxLevel + MARGIN_M) return null
            // Prediction uncertainty: the scatter of sessions about the fit, floored.
            return UEstimate(intercept + slope * levelM, residualSigma.coerceAtLeast(0.05), CurrentMethod.GAUGE)
        }
    }

    fun fit(points: List<Point>): Fit? {
        if (points.size < MIN_POINTS) return null
        val w = points.map { 1.0 / (it.sigma * it.sigma + 0.05 * 0.05) }
        val sw = w.sum()
        val mx = points.indices.sumOf { w[it] * points[it].levelM } / sw
        val my = points.indices.sumOf { w[it] * points[it].u } / sw
        val spread = points.maxOf { it.levelM } - points.minOf { it.levelM }
        val slope = if (spread < MIN_LEVEL_SPREAD_M) 0.0 else {
            val sxy = points.indices.sumOf { w[it] * (points[it].levelM - mx) * (points[it].u - my) }
            val sxx = points.indices.sumOf { w[it] * (points[it].levelM - mx) * (points[it].levelM - mx) }
            if (sxx > 0) sxy / sxx else 0.0
        }
        val intercept = my - slope * mx
        val resid = points.map { it.u - (intercept + slope * it.levelM) }
        val dof = (points.size - if (slope == 0.0) 1 else 2).coerceAtLeast(1)
        val sigma = sqrt(resid.sumOf { it * it } / dof)
        return Fit(intercept, slope, sigma, points.minOf { it.levelM }, points.maxOf { it.levelM }, points.size)
    }
}
