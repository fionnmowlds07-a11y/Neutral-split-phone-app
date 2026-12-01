package dev.rowcoach.sensors

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Stroke rate from the phone's linear-acceleration sensor.
 *
 * The boat surges (decelerates at the catch, accelerates through the drive) once per stroke, so
 * fore–aft acceleration is strongly periodic at the stroke rate. We don't know how the phone is
 * mounted, so the fore–aft axis is found as the principal component of the 3-D acceleration over
 * a rolling window. The projected signal is band-passed and its autocorrelation gives the period.
 *
 * Pure Kotlin (no Android types) so it can be unit-tested on the JVM.
 */
class StrokeDetector(
    private val fs: Double = 25.0,
    private val windowSec: Double = 8.0,
    private val minSpm: Double = 14.0,
    private val maxSpm: Double = 60.0,
    private val minCorrelation: Double = 0.35,
) {
    private val n = (fs * windowSec).toInt()
    private val bx = DoubleArray(n)
    private val by = DoubleArray(n)
    private val bz = DoubleArray(n)
    private var head = 0
    private var filled = 0

    // Decimation accumulator: raw sensor runs ~50–200 Hz, we average down to fs.
    private var accT0 = Double.NaN
    private var ax = 0.0; private var ay = 0.0; private var az = 0.0; private var ac = 0

    /** Latest stroke rate, or null if no clear rhythm. */
    var spm: Double? = null; private set
    var strokeCount: Double = 0.0; private set
    private var lastEvalT = Double.NaN

    fun reset() {
        head = 0; filled = 0; spm = null; strokeCount = 0.0
        accT0 = Double.NaN; ac = 0; lastEvalT = Double.NaN
    }

    fun resetCount() { strokeCount = 0.0 }

    /** Feed one raw sensor sample. Returns true when a new spm estimate was produced. */
    fun add(tSec: Double, x: Double, y: Double, z: Double): Boolean {
        if (accT0.isNaN()) accT0 = tSec
        ax += x; ay += y; az += z; ac++
        if (tSec - accT0 < 1.0 / fs) return false
        push(ax / ac, ay / ac, az / ac)
        accT0 += 1.0 / fs
        if (tSec - accT0 > 1.0) accT0 = tSec // sensor gap: resync
        ax = 0.0; ay = 0.0; az = 0.0; ac = 0

        if (lastEvalT.isNaN()) lastEvalT = tSec
        if (tSec - lastEvalT >= 1.0) {
            val dt = tSec - lastEvalT
            lastEvalT = tSec
            spm = if (filled >= n) estimate() else null
            spm?.let { strokeCount += it / 60.0 * dt }
            return true
        }
        return false
    }

    /** Push an already-resampled sample (for tests). */
    internal fun push(x: Double, y: Double, z: Double) {
        bx[head] = x; by[head] = y; bz[head] = z
        head = (head + 1) % n
        if (filled < n) filled++
    }

    internal fun estimate(): Double? {
        // Unroll ring buffer oldest→newest.
        val xs = DoubleArray(n) { bx[(head + it) % n] }
        val ys = DoubleArray(n) { by[(head + it) % n] }
        val zs = DoubleArray(n) { bz[(head + it) % n] }
        val sig = project(xs, ys, zs)
        val f = bandPass(sig)
        return periodFromAutocorr(f)
    }

    /** Project onto the principal axis of the (mean-removed) 3-D signal. */
    private fun project(xs: DoubleArray, ys: DoubleArray, zs: DoubleArray): DoubleArray {
        val mx = xs.average(); val my = ys.average(); val mz = zs.average()
        var cxx = 0.0; var cxy = 0.0; var cxz = 0.0; var cyy = 0.0; var cyz = 0.0; var czz = 0.0
        for (i in xs.indices) {
            val a = xs[i] - mx; val b = ys[i] - my; val c = zs[i] - mz
            cxx += a * a; cxy += a * b; cxz += a * c; cyy += b * b; cyz += b * c; czz += c * c
        }
        // Power iteration for the dominant eigenvector.
        var v = doubleArrayOf(1.0, 1.0, 1.0)
        repeat(30) {
            val w = doubleArrayOf(
                cxx * v[0] + cxy * v[1] + cxz * v[2],
                cxy * v[0] + cyy * v[1] + cyz * v[2],
                cxz * v[0] + cyz * v[1] + czz * v[2],
            )
            val norm = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
            if (norm == 0.0) return DoubleArray(xs.size)
            v = doubleArrayOf(w[0] / norm, w[1] / norm, w[2] / norm)
        }
        return DoubleArray(xs.size) { (xs[it] - mx) * v[0] + (ys[it] - my) * v[1] + (zs[it] - mz) * v[2] }
    }

    /** Light low-pass (≈0.2 s moving average) minus a slow trend (≈ one long stroke). */
    private fun bandPass(s: DoubleArray): DoubleArray {
        val lp = movingAverage(s, (fs * 0.2).toInt().coerceAtLeast(1))
        val trend = movingAverage(lp, (fs * 60.0 / minSpm).toInt())
        return DoubleArray(s.size) { lp[it] - trend[it] }
    }

    private fun movingAverage(s: DoubleArray, w: Int): DoubleArray {
        val out = DoubleArray(s.size)
        var acc = 0.0
        val half = w / 2
        // Centered window with edge shrinkage via prefix sums.
        val pre = DoubleArray(s.size + 1)
        for (i in s.indices) { acc += s[i]; pre[i + 1] = acc }
        for (i in s.indices) {
            val lo = (i - half).coerceAtLeast(0)
            val hi = (i + half + 1).coerceAtMost(s.size)
            out[i] = (pre[hi] - pre[lo]) / (hi - lo)
        }
        return out
    }

    private fun periodFromAutocorr(s: DoubleArray): Double? {
        val minLag = (fs * 60.0 / maxSpm).toInt()
        val maxLag = (fs * 60.0 / minSpm).toInt().coerceAtMost(s.size - 2)
        val energy = s.sumOf { it * it }
        if (energy < 1e-6) return null
        val r = DoubleArray(maxLag + 2)
        for (lag in 0..maxLag + 1) {
            var acc = 0.0
            for (i in 0 until s.size - lag) acc += s[i] * s[i + lag]
            // Unbiased normalisation so long lags are not penalised.
            r[lag] = acc / energy * s.size / (s.size - lag)
        }
        // Local maxima in the search range.
        val peaks = (minLag..maxLag).filter { it > 0 && r[it] > r[it - 1] && r[it] >= r[it + 1] }
        if (peaks.isEmpty()) return null
        val best = peaks.maxOf { r[it] }
        if (best < minCorrelation) return null
        // Smallest lag that is nearly as good as the best avoids locking onto 2× the period.
        val lag = peaks.first { r[it] >= 0.85 * best }
        // Parabolic interpolation for sub-sample precision.
        val y0 = r[lag - 1]; val y1 = r[lag]; val y2 = r[lag + 1]
        val denom = y0 - 2 * y1 + y2
        val off = if (abs(denom) > 1e-12) (0.5 * (y0 - y2) / denom).coerceIn(-0.5, 0.5) else 0.0
        val periodSec = (lag + off) / fs
        return 60.0 / periodSec
    }
}
