package dev.rowcoach.sensors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

class StrokeDetectorTest {

    /**
     * Rough boat surge acceleration over one stroke (phase 0..1): sharp negative check at the
     * catch, positive drive, gentle negative run during the recovery, plus a finish bump.
     */
    private fun surge(phase: Double): Double {
        fun g(c: Double, w: Double) = exp(-((phase - c) * (phase - c)) / (2 * w * w))
        return -6.0 * g(0.02, 0.03) + 4.0 * g(0.18, 0.08) + 1.5 * g(0.38, 0.03) - 1.2 * g(0.7, 0.2)
    }

    private fun run(spm: Double, seconds: Double = 30.0, noise: Double = 0.8, fsRaw: Double = 100.0, seed: Long = 1): StrokeDetector {
        val det = StrokeDetector()
        val rnd = Random(seed)
        // Random mounting orientation: surge axis is some unit vector, heave on another.
        val a = doubleArrayOf(0.3, 0.8, -0.5).let { v -> val n = sqrt(v.sumOf { it * it }); v.map { it / n } }
        val b = doubleArrayOf(0.9, -0.2, 0.2).let { v -> val n = sqrt(v.sumOf { it * it }); v.map { it / n } }
        val period = 60.0 / spm
        var t = 0.0
        while (t < seconds) {
            val ph = (t / period) % 1.0
            val s = surge(ph)
            val heave = 0.6 * sin(2 * PI * t * 2.3) // unrelated wave chop
            det.add(
                t,
                a[0] * s + b[0] * heave + rnd.nextGaussian() * noise,
                a[1] * s + b[1] * heave + rnd.nextGaussian() * noise,
                a[2] * s + b[2] * heave + rnd.nextGaussian() * noise,
            )
            t += 1.0 / fsRaw
        }
        return det
    }

    @Test fun rate18() = assertEquals(18.0, run(18.0).spm!!, 1.0)
    @Test fun rate24() = assertEquals(24.0, run(24.0).spm!!, 1.0)
    @Test fun rate32() = assertEquals(32.0, run(32.0).spm!!, 1.0)
    @Test fun rate40() = assertEquals(40.0, run(40.0).spm!!, 1.0)

    @Test
    fun countsStrokes() {
        val det = run(24.0, seconds = 68.0)
        // First ~8 s fill the window; remaining ~60 s at 24 spm ≈ 24 strokes.
        assertEquals(24.0, det.strokeCount, 2.0)
    }

    @Test
    fun noRhythmGivesNull() {
        val det = StrokeDetector()
        val rnd = Random(5)
        var t = 0.0
        while (t < 30) {
            det.add(t, rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian())
            t += 0.01
        }
        assertNull(det.spm)
    }
}
