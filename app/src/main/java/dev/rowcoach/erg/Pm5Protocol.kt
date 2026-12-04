package dev.rowcoach.erg

import java.util.UUID

/**
 * Concept2 PM5 Bluetooth Smart interface: the rowing-service notifications the app reads.
 * Layouts follow Concept2's "PM5 Bluetooth Smart Communications Interface Definition".
 * Multi-byte fields are little-endian; time is in 0.01 s unless noted.
 *
 * Every parser returns null for a packet too short to hold its fields, so a truncated or
 * unexpected notification is dropped rather than misread.
 */
object Pm5 {
    private fun uuid(short: Int) = UUID.fromString("ce06%04x-43e5-11e4-916c-0800200c9a66".format(short))

    /** Advertised by every PM5; also used to find it in a scan. */
    val DISCOVERY_SERVICE: UUID = uuid(0x0000)
    val ROWING_SERVICE: UUID = uuid(0x0030)
    val GENERAL_STATUS: UUID = uuid(0x0031)
    val ADDITIONAL_STATUS: UUID = uuid(0x0032)
    val ADDITIONAL_STATUS_2: UUID = uuid(0x0033)
    /** Write one byte: 0 = 1 s, 1 = 500 ms, 2 = 250 ms, 3 = 100 ms between status notifications. */
    val SAMPLE_RATE: UUID = uuid(0x0034)
    val STROKE_DATA: UUID = uuid(0x0035)
    val ADDITIONAL_STROKE_DATA: UUID = uuid(0x0036)
    val SPLIT_DATA: UUID = uuid(0x0037)
    val ADDITIONAL_SPLIT_DATA: UUID = uuid(0x0038)
    val WORKOUT_SUMMARY: UUID = uuid(0x0039)
    /** Handle force through the drive, a few packets per stroke (#35). */
    val FORCE_CURVE: UUID = uuid(0x003D)
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** Subscribed in this order; general status first so the session can start as soon as possible. */
    val NOTIFY = listOf(
        GENERAL_STATUS, ADDITIONAL_STATUS, ADDITIONAL_STATUS_2, STROKE_DATA,
        ADDITIONAL_STROKE_DATA, SPLIT_DATA, ADDITIONAL_SPLIT_DATA, WORKOUT_SUMMARY, FORCE_CURVE,
    )

    const val RATE_250_MS: Byte = 2

    /** Heart rate byte when no belt is paired with the PM5. */
    private const val NO_HR = 255

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xff
    private fun ByteArray.u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun ByteArray.u24(i: Int) = u16(i) or (u8(i + 2) shl 16)
    private fun hr(v: Int) = v.takeIf { it in 1 until NO_HR }

    /** 0x0031. */
    data class GeneralStatus(
        val elapsedSec: Double,
        val distanceM: Double,
        val workoutType: Int,
        val intervalType: Int,
        val workoutState: WorkoutState,
        val rowing: Boolean,
        val strokeState: Int,
        val totalWorkDistanceM: Int,
        /** Seconds for a time workout, metres for distance, calories or watt-minutes otherwise. */
        val workoutDuration: Double,
        val durationType: DurationType,
        val dragFactor: Int,
    )

    fun generalStatus(b: ByteArray): GeneralStatus? {
        if (b.size < 19) return null
        val durationType = DurationType.of(b.u8(17))
        val rawDuration = b.u24(14)
        return GeneralStatus(
            elapsedSec = b.u24(0) / 100.0,
            distanceM = b.u24(3) / 10.0,
            workoutType = b.u8(6),
            intervalType = b.u8(7),
            workoutState = WorkoutState.of(b.u8(8)),
            rowing = b.u8(9) == 1,
            strokeState = b.u8(10),
            totalWorkDistanceM = b.u24(11),
            workoutDuration = if (durationType == DurationType.TIME) rawDuration / 100.0 else rawDuration.toDouble(),
            durationType = durationType,
            dragFactor = b.u8(18),
        )
    }

    /** 0x0032. */
    data class AdditionalStatus(
        val elapsedSec: Double,
        val speedMps: Double,
        val spm: Int,
        val heartRate: Int?,
        /** Seconds per 500 m; null while stopped (the PM5 sends 0). */
        val paceSec: Double?,
        val avgPaceSec: Double?,
        val restDistanceM: Int,
        val restTimeSec: Double,
    )

    fun additionalStatus(b: ByteArray): AdditionalStatus? {
        if (b.size < 16) return null
        return AdditionalStatus(
            elapsedSec = b.u24(0) / 100.0,
            speedMps = b.u16(3) / 1000.0,
            spm = b.u8(5),
            heartRate = hr(b.u8(6)),
            paceSec = b.u16(7).takeIf { it > 0 }?.let { it / 100.0 },
            avgPaceSec = b.u16(9).takeIf { it > 0 }?.let { it / 100.0 },
            restDistanceM = b.u16(11),
            restTimeSec = b.u24(13) / 100.0,
        )
    }

    /** 0x0033. */
    data class AdditionalStatus2(
        val elapsedSec: Double,
        val intervalCount: Int,
        val avgWatts: Int,
        val calories: Int,
        val splitAvgPaceSec: Double?,
        val splitAvgWatts: Int,
        val lastSplitTimeSec: Double,
        val lastSplitDistanceM: Int,
    )

    fun additionalStatus2(b: ByteArray): AdditionalStatus2? {
        if (b.size < 20) return null
        return AdditionalStatus2(
            elapsedSec = b.u24(0) / 100.0,
            intervalCount = b.u8(3),
            avgWatts = b.u16(4),
            calories = b.u16(6),
            splitAvgPaceSec = b.u16(8).takeIf { it > 0 }?.let { it / 100.0 },
            splitAvgWatts = b.u16(10),
            lastSplitTimeSec = b.u24(14) / 10.0,
            lastSplitDistanceM = b.u24(17),
        )
    }

    /** 0x0035: sent once per stroke, at the end of the drive. */
    data class StrokeData(
        val elapsedSec: Double,
        val distanceM: Double,
        val driveLengthM: Double,
        val driveTimeSec: Double,
        val recoveryTimeSec: Double,
        val strokeDistanceM: Double,
        /** Pounds-force, as the PM5 reports it. */
        val peakForceLbs: Double,
        val avgForceLbs: Double,
        val workPerStrokeJ: Double,
        val strokeCount: Int,
    )

    fun strokeData(b: ByteArray): StrokeData? {
        if (b.size < 20) return null
        return StrokeData(
            elapsedSec = b.u24(0) / 100.0,
            distanceM = b.u24(3) / 10.0,
            driveLengthM = b.u8(6) / 100.0,
            driveTimeSec = b.u8(7) / 100.0,
            recoveryTimeSec = b.u16(8) / 100.0,
            strokeDistanceM = b.u16(10) / 100.0,
            peakForceLbs = b.u16(12) / 10.0,
            avgForceLbs = b.u16(14) / 10.0,
            workPerStrokeJ = b.u16(16) / 10.0,
            strokeCount = b.u16(18),
        )
    }

    /** 0x0036. */
    data class AdditionalStrokeData(
        val elapsedSec: Double,
        val watts: Int,
        val caloriesPerHour: Int,
        val strokeCount: Int,
        val projectedWorkTimeSec: Int,
        val projectedWorkDistanceM: Int,
    )

    fun additionalStrokeData(b: ByteArray): AdditionalStrokeData? {
        if (b.size < 15) return null
        return AdditionalStrokeData(
            elapsedSec = b.u24(0) / 100.0,
            watts = b.u16(3),
            caloriesPerHour = b.u16(5),
            strokeCount = b.u16(7),
            projectedWorkTimeSec = b.u24(9),
            projectedWorkDistanceM = b.u24(12),
        )
    }

    /** 0x0037: sent when a split or interval ends. */
    data class SplitData(
        val elapsedSec: Double,
        val distanceM: Double,
        val splitTimeSec: Double,
        val splitDistanceM: Int,
        val restTimeSec: Int,
        val restDistanceM: Int,
        val type: Int,
        val number: Int,
    ) {
        /** Distance splits/intervals (incl. their undefined-rest variant); everything else is timed. */
        val isDistance get() = type == 1 || type == 4
    }

    fun splitData(b: ByteArray): SplitData? {
        if (b.size < 18) return null
        return SplitData(
            elapsedSec = b.u24(0) / 100.0,
            distanceM = b.u24(3) / 10.0,
            splitTimeSec = b.u24(6) / 10.0,
            splitDistanceM = b.u24(9),
            restTimeSec = b.u16(12),
            restDistanceM = b.u16(14),
            type = b.u8(16),
            number = b.u8(17),
        )
    }

    /** 0x0038: follows the matching 0x0037. */
    data class AdditionalSplitData(
        val elapsedSec: Double,
        val avgSpm: Int,
        val workHeartRate: Int?,
        val restHeartRate: Int?,
        val avgPaceSec: Double?,
        val calories: Int,
        val avgCaloriesPerHour: Int,
        val speedMps: Double,
        val watts: Int,
        val dragFactor: Int,
        val number: Int,
    )

    fun additionalSplitData(b: ByteArray): AdditionalSplitData? {
        if (b.size < 18) return null
        return AdditionalSplitData(
            elapsedSec = b.u24(0) / 100.0,
            avgSpm = b.u8(3),
            workHeartRate = hr(b.u8(4)),
            restHeartRate = hr(b.u8(5)),
            avgPaceSec = b.u16(6).takeIf { it > 0 }?.let { it / 10.0 },
            calories = b.u16(8),
            avgCaloriesPerHour = b.u16(10),
            speedMps = b.u16(12) / 1000.0,
            watts = b.u16(14),
            dragFactor = b.u8(16),
            number = b.u8(17),
        )
    }

    /** 0x0039: once, when the workout ends and is logged on the PM5. */
    data class WorkoutSummary(
        val elapsedSec: Double,
        val distanceM: Double,
        val avgSpm: Int,
        val endHeartRate: Int?,
        val avgHeartRate: Int?,
        val minHeartRate: Int?,
        val maxHeartRate: Int?,
        val avgDragFactor: Int,
        val workoutType: Int,
        val avgPaceSec: Double?,
    )

    fun workoutSummary(b: ByteArray): WorkoutSummary? {
        if (b.size < 20) return null
        return WorkoutSummary(
            elapsedSec = b.u24(4) / 100.0,
            distanceM = b.u24(7) / 10.0,
            avgSpm = b.u8(10),
            endHeartRate = hr(b.u8(11)),
            avgHeartRate = hr(b.u8(12)),
            minHeartRate = hr(b.u8(13)),
            maxHeartRate = hr(b.u8(14)),
            avgDragFactor = b.u8(15),
            workoutType = b.u8(17),
            avgPaceSec = b.u16(18).takeIf { it > 0 }?.let { it / 10.0 },
        )
    }

    /**
     * 0x003D: one piece of a stroke's force curve. Byte 0: high nibble = packets in this curve,
     * low nibble = 16-bit points in this packet; byte 1: sequence number; then the points.
     */
    data class ForceCurvePacket(val packets: Int, val sequence: Int, val points: List<Int>)

    fun forceCurvePacket(b: ByteArray): ForceCurvePacket? {
        if (b.size < 2) return null
        val packets = b.u8(0) shr 4
        val words = b.u8(0) and 0x0f
        if (packets == 0 || b.size < 2 + 2 * words) return null
        return ForceCurvePacket(packets, b.u8(1), List(words) { b.u16(2 + 2 * it) })
    }

    /** Workout type byte, for labels. */
    fun isIntervals(workoutType: Int) = workoutType in 6..9 || workoutType == 12
    fun isJustRow(workoutType: Int) = workoutType <= 1
}

enum class DurationType {
    TIME, CALORIES, DISTANCE, WATT_MINUTES;

    companion object {
        fun of(v: Int) = when (v) {
            0x40 -> CALORIES
            0x80 -> DISTANCE
            0xC0 -> WATT_MINUTES
            else -> TIME
        }
    }
}

/** The PM5's workout state machine, collapsed to what the app needs. */
enum class WorkoutState {
    /** Workout set up, waiting for the first stroke. */
    WAITING,
    WORKING,
    /** Between pieces of an interval workout. */
    RESTING,
    /** Finished, terminated or logged: the workout is over. */
    ENDED,
    ;

    companion object {
        fun of(v: Int) = when (v) {
            0 -> WAITING
            1, 2, 4, 5, 6, 7 -> WORKING
            3, 8, 9 -> RESTING
            10, 11, 12 -> ENDED
            13 -> WAITING // re-armed for the next workout
            else -> WORKING
        }
    }
}
