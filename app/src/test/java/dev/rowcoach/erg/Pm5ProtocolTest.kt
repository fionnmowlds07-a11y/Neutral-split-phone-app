package dev.rowcoach.erg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Builds little-endian PM5 packets field by field. */
class Packet(size: Int) {
    val bytes = ByteArray(size)
    fun u8(i: Int, v: Int) = apply { bytes[i] = v.toByte() }
    fun u16(i: Int, v: Int) = apply { u8(i, v and 0xff); u8(i + 1, v shr 8) }
    fun u24(i: Int, v: Int) = apply { u16(i, v and 0xffff); u8(i + 2, v shr 16) }
}

object Pm5Packets {
    fun general(
        elapsedSec: Double, distanceM: Double, state: Int = 1, rowing: Boolean = true,
        workoutType: Int = 0, intervalType: Int = 255, duration: Int = 0, durationType: Int = 0, drag: Int = 120,
    ) = Packet(19)
        .u24(0, Math.round(elapsedSec * 100).toInt()).u24(3, Math.round(distanceM * 10).toInt())
        .u8(6, workoutType).u8(7, intervalType).u8(8, state).u8(9, if (rowing) 1 else 0).u8(10, 1)
        .u24(11, distanceM.toInt()).u24(14, duration).u8(17, durationType).u8(18, drag).bytes

    fun additional(elapsedSec: Double, speed: Double, spm: Int, hr: Int = 255, pace: Double = 0.0, avgPace: Double = 0.0, restSec: Double = 0.0) =
        Packet(17)
            .u24(0, Math.round(elapsedSec * 100).toInt()).u16(3, Math.round(speed * 1000).toInt()).u8(5, spm).u8(6, hr)
            .u16(7, Math.round(pace * 100).toInt()).u16(9, Math.round(avgPace * 100).toInt())
            .u24(13, Math.round(restSec * 100).toInt()).bytes

    fun additional2(elapsedSec: Double, intervals: Int = 0, avgWatts: Int = 0, calories: Int = 0) =
        Packet(20).u24(0, Math.round(elapsedSec * 100).toInt()).u8(3, intervals).u16(4, avgWatts).u16(6, calories).bytes

    fun stroke(elapsedSec: Double, distanceM: Double, count: Int, driveTime: Double = 0.8, recovery: Double = 1.6) =
        Packet(20)
            .u24(0, Math.round(elapsedSec * 100).toInt()).u24(3, Math.round(distanceM * 10).toInt())
            .u8(6, 142).u8(7, Math.round(driveTime * 100).toInt()).u16(8, Math.round(recovery * 100).toInt())
            .u16(10, 1012).u16(12, 2405).u16(14, 1508).u16(16, 6120).u16(18, count).bytes

    fun strokePower(elapsedSec: Double, watts: Int, count: Int) =
        Packet(15).u24(0, Math.round(elapsedSec * 100).toInt()).u16(3, watts).u16(5, 1100).u16(7, count).bytes

    fun split(elapsedSec: Double, timeSec: Double, distM: Int, type: Int, number: Int, restSec: Int = 0) =
        Packet(18)
            .u24(0, Math.round(elapsedSec * 100).toInt()).u24(6, Math.round(timeSec * 10).toInt())
            .u24(9, distM).u16(12, restSec).u8(16, type).u8(17, number).bytes

    fun split2(number: Int, spm: Int, watts: Int, hr: Int = 255) =
        Packet(19).u8(3, spm).u8(4, hr).u16(14, watts).u8(16, 121).u8(17, number).bytes

    fun summary(elapsedSec: Double, distanceM: Double, spm: Int, avgHr: Int = 255, paceSec: Double = 0.0) =
        Packet(20)
            .u24(4, Math.round(elapsedSec * 100).toInt()).u24(7, Math.round(distanceM * 10).toInt())
            .u8(10, spm).u8(12, avgHr).u8(15, 118).u16(18, Math.round(paceSec * 10).toInt()).bytes
}

class Pm5ProtocolTest {
    @Test fun generalStatus() {
        val g = Pm5.generalStatus(
            Pm5Packets.general(431.27, 1612.3, state = 1, workoutType = 3, duration = 2000, durationType = 0x80, drag = 118),
        )!!
        assertEquals(431.27, g.elapsedSec, 1e-9)
        assertEquals(1612.3, g.distanceM, 1e-9)
        assertEquals(WorkoutState.WORKING, g.workoutState)
        assertTrue(g.rowing)
        assertEquals(DurationType.DISTANCE, g.durationType)
        assertEquals(2000.0, g.workoutDuration, 0.0)
        assertEquals(118, g.dragFactor)
    }

    @Test fun timeDurationIsInHundredths() {
        val g = Pm5.generalStatus(Pm5Packets.general(0.0, 0.0, state = 0, workoutType = 5, duration = 120_000, durationType = 0))!!
        assertEquals(DurationType.TIME, g.durationType)
        assertEquals(1200.0, g.workoutDuration, 0.0)
        assertEquals(WorkoutState.WAITING, g.workoutState)
    }

    @Test fun additionalStatusDropsMissingHeartRateAndZeroPace() {
        val a = Pm5.additionalStatus(Pm5Packets.additional(12.0, 4.457, 28, hr = 255, pace = 112.18))!!
        assertEquals(4.457, a.speedMps, 1e-9)
        assertEquals(28, a.spm)
        assertNull(a.heartRate)
        assertEquals(112.18, a.paceSec!!, 1e-9)
        assertNull(a.avgPaceSec)
        assertEquals(152, Pm5.additionalStatus(Pm5Packets.additional(1.0, 0.0, 0, hr = 152))!!.heartRate)
    }

    @Test fun olderFirmwareSixteenByteStatusStillParses() {
        assertTrue(Pm5.additionalStatus(Pm5Packets.additional(1.0, 3.0, 20).copyOf(16)) != null)
    }

    @Test fun shortPacketsAreDropped() {
        assertNull(Pm5.generalStatus(ByteArray(18)))
        assertNull(Pm5.strokeData(ByteArray(19)))
        assertNull(Pm5.splitData(ByteArray(10)))
        assertNull(Pm5.workoutSummary(ByteArray(0)))
    }

    @Test fun strokeData() {
        val s = Pm5.strokeData(Pm5Packets.stroke(60.0, 250.0, 26, driveTime = 0.78, recovery = 1.42))!!
        assertEquals(1.42, s.driveLengthM, 1e-9)
        assertEquals(0.78, s.driveTimeSec, 1e-9)
        assertEquals(1.42, s.recoveryTimeSec, 1e-9)
        assertEquals(240.5, s.peakForceLbs, 1e-9)
        assertEquals(26, s.strokeCount)
    }

    @Test fun splitAndInterval() {
        val s = Pm5.splitData(Pm5Packets.split(100.0, 104.3, 500, type = 1, number = 2, restSec = 90))!!
        assertEquals(104.3, s.splitTimeSec, 1e-9)
        assertEquals(500, s.splitDistanceM)
        assertEquals(90, s.restTimeSec)
        assertTrue(s.isDistance)
        assertFalse(Pm5.splitData(Pm5Packets.split(1.0, 60.0, 270, type = 0, number = 1))!!.isDistance)
        val s2 = Pm5.additionalSplitData(Pm5Packets.split2(2, 30, 310, hr = 171))!!
        assertEquals(30, s2.avgSpm)
        assertEquals(310, s2.watts)
        assertEquals(171, s2.workHeartRate)
    }

    @Test fun summary() {
        val w = Pm5.workoutSummary(Pm5Packets.summary(412.6, 2000.0, 31, avgHr = 176, paceSec = 103.1))!!
        assertEquals(412.6, w.elapsedSec, 1e-9)
        assertEquals(2000.0, w.distanceM, 1e-9)
        assertEquals(176, w.avgHeartRate)
        assertEquals(103.1, w.avgPaceSec!!, 1e-9)
    }

    @Test fun workoutStates() {
        assertEquals(WorkoutState.RESTING, WorkoutState.of(3))
        assertEquals(WorkoutState.RESTING, WorkoutState.of(8))
        assertEquals(WorkoutState.WORKING, WorkoutState.of(6))
        assertEquals(WorkoutState.ENDED, WorkoutState.of(11))
        assertEquals(WorkoutState.WAITING, WorkoutState.of(13))
    }

    @Test fun uuids() {
        assertEquals("ce060031-43e5-11e4-916c-0800200c9a66", Pm5.GENERAL_STATUS.toString())
    }
}
