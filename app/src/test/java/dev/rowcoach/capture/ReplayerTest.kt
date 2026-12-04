package dev.rowcoach.capture

import dev.rowcoach.capture.CaptureFormat.Marker
import dev.rowcoach.capture.CaptureFormat.Type
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlin.math.exp

class ReplayerTest {
    /** Boat surge over one stroke (as in StrokeDetectorTest): check at the catch, drive, recovery. */
    private fun surge(phase: Double): Double {
        fun g(c: Double, w: Double) = exp(-((phase - c) * (phase - c)) / (2 * w * w))
        return -6.0 * g(0.02, 0.03) + 4.0 * g(0.18, 0.08) + 1.5 * g(0.38, 0.03) - 1.2 * g(0.7, 0.2)
    }

    /**
     * A synthetic outing written and read back through the real file format: linear acceleration
     * at 50 Hz and raw accelerometer at 200 Hz, interleaved, phone mounted at an angle.
     */
    private fun syntheticCapture(spm: Double, seconds: Double = 40.0): Capture {
        val rnd = Random(3)
        val period = 60.0 / spm
        val t0 = 70_000_000_000_000L // boot-clock nanoseconds, like a real phone
        val out = ByteArrayOutputStream()
        CaptureWriter(out, mapOf("device" to "test")).use { w ->
            w.add(CaptureRecord(Type.MARKER, t0, doubleArrayOf(Marker.SESSION_START.toDouble(), 0.0)))
            var i = 0
            while (i * 0.005 < seconds) {
                val t = i * 0.005
                val s = surge((t / period) % 1.0)
                val ns = t0 + (t * 1e9).toLong()
                val n = { rnd.nextGaussian() * 0.5 }
                w.add(CaptureRecord(Type.ACCEL, ns, doubleArrayOf(0.6 * s + n(), 0.8 * s + n(), 9.81 + n())))
                if (i % 4 == 0) w.add(CaptureRecord(Type.LINEAR_ACCEL, ns, doubleArrayOf(0.6 * s + n(), 0.8 * s + n(), n())))
                if (i == 3000) w.add(CaptureRecord(Type.MARKER, ns, doubleArrayOf(Marker.MARK.toDouble(), 1.0)))
                i++
            }
        }
        return CaptureReader.read(ByteArrayInputStream(out.toByteArray()))
    }

    @Test fun replayReproducesTheStrokeRate() {
        val rows = Replayer.strokeRates(syntheticCapture(26.0))
        val last = rows.last()
        assertEquals(26.0, last.spm!!, 0.5)
        assertTrue("about one estimate per second", rows.size in 28..40)
        // Strokes are counted once the detector's 8 s window has filled.
        assertEquals(26.0 * (40 - 8) / 60, last.strokes, 1.0)
    }

    @Test fun rawAccelerometerGivesTheSameRate() {
        assertEquals(26.0, Replayer.strokeRates(syntheticCapture(26.0), sensor = Type.ACCEL).last().spm!!, 0.5)
    }

    @Test fun replayIsInTimeOrderEvenIfTheFileIsNot() {
        val out = ByteArrayOutputStream()
        CaptureWriter(out, emptyMap()).use { w ->
            listOf(30L, 10L, 20L, 10L).forEachIndexed { i, t -> w.add(CaptureRecord(Type.GYRO, t, doubleArrayOf(i.toDouble(), 0.0, 0.0))) }
        }
        val seen = mutableListOf<Pair<Long, Int>>()
        Replayer.replay(CaptureReader.read(ByteArrayInputStream(out.toByteArray())), mapOf(Type.GYRO to { r -> seen += r.tNs to r.values[0].toInt() }))
        assertEquals(listOf(10L to 1, 10L to 3, 20L to 2, 30L to 0), seen)
    }

    @Test fun markersAreTimedFromTheStart() {
        val m = Replayer.markers(syntheticCapture(20.0, seconds = 20.0))
        assertEquals(listOf(Marker.SESSION_START, Marker.MARK), m.map { it.second })
        assertEquals(15.0, m[1].first, 1e-6)
    }
}
