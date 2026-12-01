package dev.rowcoach.physics

import kotlin.math.sqrt

/**
 * Estimates the water current while the boat is left to drift.
 *
 * During a drift the boat moves with the water, so its velocity over ground *is* the current
 * (plus whatever push the wind gives it). GNSS bearing is unreliable at drift speeds of a few
 * tenths of a m/s, so instead we fit a straight line to the east and north positions against
 * time; the slopes are the current vector. Doppler velocities are folded in as a second,
 * independent estimate and the two are combined weighted by their uncertainties.
 */
class DriftCalibrator(
    private val minSamples: Int = 10,
    private val maxStdErr: Double = 0.15,
) {
    data class Sample(
        val tSec: Double,
        val lat: Double,
        val lon: Double,
        val accuracyM: Double,
        /** Doppler velocity if the fix had a usable bearing, else null. */
        val doppler: Vec2?,
    )

    data class Result(
        val current: Vec2,
        /** One-sigma uncertainty of the current speed estimate, m/s. */
        val stdErr: Double,
        val samples: Int,
        val durationSec: Double,
        val ok: Boolean,
        val reason: String?,
    ) {
        val speed get() = current.norm
        val towardsDeg get() = current.bearingDeg
    }

    private val samples = mutableListOf<Sample>()

    fun reset() = samples.clear()
    fun add(s: Sample) { samples += s }
    val count get() = samples.size

    fun result(): Result {
        val n = samples.size
        if (n < 3) return Result(Vec2.ZERO, Double.NaN, n, 0.0, false, "Not enough GPS fixes")
        val frame = LocalFrame(samples[0].lat, samples[0].lon)
        val t = DoubleArray(n) { samples[it].tSec - samples[0].tSec }
        val p = samples.map { frame.toEnu(it.lat, it.lon) }
        val duration = t.last()

        val fitE = linearFit(t, DoubleArray(n) { p[it].e })
        val fitN = linearFit(t, DoubleArray(n) { p[it].n })
        val posVel = Vec2(fitE.slope, fitN.slope)
        // Combined slope standard error (per-axis errors added in quadrature, then per-axis RMS).
        val posErr = sqrt((fitE.slopeStdErr * fitE.slopeStdErr + fitN.slopeStdErr * fitN.slopeStdErr) / 2)

        // Doppler mean as an independent estimate.
        val dop = samples.mapNotNull { it.doppler }
        var current = posVel
        var err = posErr
        if (dop.size >= minSamples) {
            val mean = Vec2(dop.sumOf { it.e } / dop.size, dop.sumOf { it.n } / dop.size)
            val sd = sqrt(dop.sumOf { (it - mean).norm.let { d -> d * d } } / (dop.size - 1).coerceAtLeast(1))
            // Doppler samples at 1 Hz are strongly autocorrelated; be conservative.
            val dopErr = (sd / sqrt(dop.size.toDouble()) * 2.0).coerceAtLeast(0.03)
            if (posErr.isFinite() && posErr > 0) {
                val wP = 1 / (posErr * posErr)
                val wD = 1 / (dopErr * dopErr)
                current = (posVel * wP + mean * wD) * (1 / (wP + wD))
                err = sqrt(1 / (wP + wD))
            } else {
                current = mean; err = dopErr
            }
        }

        val reason = when {
            n < minSamples -> "Only $n GPS fixes — drift for longer"
            !err.isFinite() -> "Could not fit drift"
            err > maxStdErr -> "GPS too noisy (±%.2f m/s) — retry".format(err)
            else -> null
        }
        return Result(current, err, n, duration, reason == null, reason)
    }

    internal data class Fit(val slope: Double, val intercept: Double, val slopeStdErr: Double)

    internal companion object {
        fun linearFit(x: DoubleArray, y: DoubleArray): Fit {
            val n = x.size
            val mx = x.average()
            val my = y.average()
            var sxx = 0.0; var sxy = 0.0
            for (i in 0 until n) {
                sxx += (x[i] - mx) * (x[i] - mx)
                sxy += (x[i] - mx) * (y[i] - my)
            }
            if (sxx <= 0) return Fit(0.0, my, Double.POSITIVE_INFINITY)
            val slope = sxy / sxx
            val icpt = my - slope * mx
            var rss = 0.0
            for (i in 0 until n) { val r = y[i] - (icpt + slope * x[i]); rss += r * r }
            val sigma2 = if (n > 2) rss / (n - 2) else Double.POSITIVE_INFINITY
            return Fit(slope, icpt, sqrt(sigma2 / sxx))
        }
    }
}
