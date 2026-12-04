package dev.rowcoach.erg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Force-curve packets as the PM5 sends them: up to 9 points each, numbered in sequence. */
fun curvePackets(curve: List<Int>, firstSeq: Int): List<ByteArray> {
    val chunks = curve.chunked(9)
    return chunks.mapIndexed { i, pts ->
        val p = Packet(2 + 2 * pts.size).u8(0, (chunks.size shl 4) or pts.size).u8(1, (firstSeq + i) % 256)
        pts.forEachIndexed { j, v -> p.u16(2 + 2 * j, v) }
        p.bytes
    }
}

/** A smooth drive: a sine hump of [peak] lbf over [n] points, peaking at [peakAt] (0–1). */
fun hump(n: Int, peak: Double, peakAt: Double = 0.4): List<Int> = List(n) { i ->
    val x = i.toDouble() / (n - 1)
    val phase = if (x < peakAt) x / peakAt * 0.5 else 0.5 + (x - peakAt) / (1 - peakAt) * 0.5
    Math.round(peak * sin(phase * PI)).toInt()
}

class DriveTest {
    @Test fun parsesACurvePacket() {
        val p = Pm5.forceCurvePacket(curvePackets(listOf(10, 200, 300), 7).single())!!
        assertEquals(1, p.packets)
        assertEquals(7, p.sequence)
        assertEquals(listOf(10, 200, 300), p.points)
        assertNull(Pm5.forceCurvePacket(byteArrayOf(0x13, 0, 1))) // says 3 points, has half of one
    }

    @Test fun assemblesAMultiPacketCurve() {
        val curve = hump(24, 250.0)
        val a = ForceCurveAssembler()
        val packets = curvePackets(curve, 254).map { Pm5.forceCurvePacket(it)!! } // sequence wraps 254, 255, 0
        assertNull(a.add(packets[0]))
        assertNull(a.add(packets[1]))
        assertEquals(curve, a.add(packets[2]))
    }

    @Test fun aMissingPacketDropsThatCurveButNotTheNext() {
        val a = ForceCurveAssembler()
        val first = curvePackets(hump(24, 250.0), 0).map { Pm5.forceCurvePacket(it)!! }
        a.add(first[0]); a.add(first[2]) // packet 1 lost
        val next = hump(20, 230.0)
        val got = curvePackets(next, 3).map { Pm5.forceCurvePacket(it)!! }.firstNotNullOfOrNull { a.add(it) }
        assertEquals(next, got)
    }

    @Test fun peakPositionInterpolatesBetweenSamples() {
        // Two equal tops: the peak is halfway between them, not on either sample.
        assertEquals(0.5, Curve.peakPosition(listOf(0.0, 100.0, 200.0, 200.0, 100.0, 0.0))!!, 1e-9)
        val fine = hump(200, 250.0, peakAt = 0.43).map { it.toDouble() }
        val coarse = hump(20, 250.0, peakAt = 0.43).map { it.toDouble() }
        assertEquals(Curve.peakPosition(fine)!!, Curve.peakPosition(coarse)!!, 0.02)
    }

    @Test fun curveShape() {
        val tri = listOf(0.0, 50.0, 100.0, 50.0, 0.0)
        assertEquals(0.5, Curve.peakPosition(tri)!!, 1e-9)
        assertEquals(0.4, Curve.fullness(tri)!!, 1e-9)
        assertEquals(0.5, Curve.frontLoad(tri)!!, 1e-9)
        assertEquals(1.0, Curve.fullness(listOf(80.0, 80.0, 80.0))!!, 1e-9)
        val early = hump(30, 200.0, peakAt = 0.25).map { it.toDouble() }
        assertTrue(Curve.frontLoad(early)!! > 0.55)
    }

    @Test fun matchIsHundredForTheSameShapeWhateverTheSampleCount() {
        val a = hump(20, 250.0).map { it.toDouble() }
        val b = hump(30, 250.0).map { it.toDouble() }
        assertEquals(100.0, Curve.match(a, b)!!, 1.0)
        val weaker = hump(20, 200.0).map { it.toDouble() }
        assertEquals(80.0, Curve.match(a, weaker)!!, 1.0)
        assertNull(Curve.match(a, emptyList()))
    }

    private fun stroke(count: Int, peak: Double = 250.0, length: Double = 1.45, recovery: Double = 1.6) =
        Pm5.strokeData(Packet(20).u8(6, Math.round(length * 100).toInt()).u8(7, 75).u16(8, Math.round(recovery * 100).toInt())
            .u16(10, 980).u16(12, Math.round(peak * 10).toInt()).u16(14, Math.round(peak * 6).toInt()).u16(16, 5800).u16(18, count).bytes)!!

    private fun DriveTracker.curve(c: List<Int>, seq: Int) = curvePackets(c, seq).forEach { onCurvePacket(Pm5.forceCurvePacket(it)!!) }

    @Test fun joinsStrokeDataPowerAndCurveByStrokeCount() {
        val d = DriveTracker()
        d.onStroke(stroke(1, recovery = 0.0), 1.0, 30)
        d.curve(hump(22, 250.0), 0)
        d.onPower(Pm5.additionalStrokeData(Pm5Packets.strokePower(1.0, 320, 1))!!)
        d.onStroke(stroke(1, recovery = 1.31), 1.5, 30) // same stroke, now with its recovery
        val cur = d.live.current!!
        assertEquals(1, cur.strokeCount)
        assertEquals(320, cur.watts)
        assertEquals(1.31, cur.recoveryTimeSec, 1e-9)
        assertEquals(22, cur.curve.size)
        assertEquals(1.31 / 0.75, cur.ratio!!, 1e-9)
        assertEquals(1.45 / 0.75, cur.handleSpeed!!, 1e-9)
        assertNull(d.live.last)
        assertTrue(d.finished.isEmpty())

        // Curve for stroke 2 arrives before its stroke data.
        d.curve(hump(20, 270.0), 3)
        d.onStroke(stroke(2, peak = 270.0), 3.0, 31)
        assertEquals(2, d.live.current!!.strokeCount)
        assertEquals(20, d.live.current!!.curve.size)
        assertEquals(1, d.live.last!!.strokeCount)
        assertEquals(listOf(1), d.finished.map { it.strokeCount })
    }

    @Test fun rollingStatsAndConsistency() {
        val d = DriveTracker()
        for (i in 1..14) {
            d.onStroke(stroke(i, peak = 240.0 + (i % 2) * 20, length = 1.40 + (i % 2) * 0.04), i * 2.0, 28)
            d.curve(hump(22, 240.0 + (i % 2) * 20), i * 3)
        }
        d.flush()
        val r = d.live.recent!!
        assertEquals(DriveTracker.WINDOW, r.strokes)
        assertEquals(250.0, r.avgPeakLbs, 1e-9)
        assertEquals(1.42, r.avgLengthM, 1e-9)
        assertTrue(r.sdPeakLbs > 9 && r.sdPeakLbs < 11)
        assertTrue(r.shapeConsistency!! > 95)
        assertNotNull(r.avgCurve)
        // After the session ends, "this drive" is the last stroke and "last" the one before.
        assertEquals(14, d.live.current!!.strokeCount)
        assertEquals(13, d.live.last!!.strokeCount)
        assertEquals(14, d.finished.size)
    }

    @Test fun resetForgetsEverything() {
        val d = DriveTracker()
        d.onStroke(stroke(1), 1.0, 30)
        d.reset()
        assertNull(d.live.current)
        d.flush()
        assertTrue(d.finished.isEmpty())
    }
}

class SessionDriveTest {
    private fun d(i: Int, peak: Double, length: Double) = Drive(
        strokeCount = i, t = i * 2.0, driveLengthM = length, driveTimeSec = 0.75, recoveryTimeSec = 1.3,
        strokeDistanceM = 9.5, peakForceLbs = peak, avgForceLbs = peak * 0.6, workJ = 600.0, watts = 280,
        curve = hump(20, peak).map { it.toDouble() },
    )

    @Test fun firstAndLastQuarterShowTheFade() {
        // 40 strokes; peak force and length fall steadily.
        val drives = (0 until 40).map { d(it, 260.0 - it, 1.48 - it * 0.002) }
        val s = SessionDrive.of(drives)!!
        assertEquals(40, s.all.strokes)
        assertEquals(10, s.start!!.strokes)
        assertEquals(255.5, s.start!!.avgPeakLbs, 1e-9)
        assertEquals(225.5, s.end!!.avgPeakLbs, 1e-9)
        assertTrue(s.end!!.avgLengthM < s.start!!.avgLengthM)
    }

    @Test fun shortSessionsHaveNoQuarters() {
        val s = SessionDrive.of((0 until 5).map { d(it, 250.0, 1.45) })!!
        assertNull(s.start)
        assertNull(SessionDrive.of(emptyList()))
    }

    @Test fun storedStrokeRoundTrips() {
        val e = dev.rowcoach.data.ErgStrokeEntity(
            sessionId = 1, idx = 3, elapsedSec = 8.0, driveLengthM = 1.4, driveTimeSec = 0.8, recoveryTimeSec = 1.6,
            strokeDistanceM = 9.0, peakForceLbs = 250.0, avgForceLbs = 150.0, workJ = 600.0, curve = "0,120,250,90,0",
        )
        val drive = e.toDrive()
        assertEquals(listOf(0.0, 120.0, 250.0, 90.0, 0.0), drive.curve)
        assertEquals(0.487, drive.peakPosition!!, 0.002) // pulled towards the higher neighbour
        assertTrue(e.copy(curve = "").toDrive().curve.isEmpty())
    }
}
