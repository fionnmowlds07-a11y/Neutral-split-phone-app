package dev.rowcoach.erg

import dev.rowcoach.physics.formatElapsed

/** One split or interval as the PM5 reported it. */
data class ErgPiece(
    val index: Int,
    val isDistance: Boolean,
    /** Metres for a distance piece, seconds for a timed one. */
    val target: Double,
    /** Seconds from the start of the session (phone clock). */
    val startSec: Double,
    val durationSec: Double,
    val distanceM: Double,
    val strokes: Double,
    val avgSpm: Int?,
    val watts: Int?,
    val heartRate: Int?,
) {
    val paceSec get() = if (distanceM > 10) durationSec / distanceM * 500 else null
}

/** Session totals, written to the sessions row when it ends. */
data class ErgTotals(
    /** Wall time from the first stroke to the end, rests included. */
    val durationSec: Double,
    /** Time spent working (the PM5's clock, summed over intervals). */
    val workSec: Double,
    val distanceM: Double,
    val strokes: Int,
    val avgSpm: Double?,
    val avgWatts: Double?,
    val calories: Int?,
    val dragFactor: Int?,
    val avgHeartRate: Int?,
    val workoutName: String?,
)

/** One 1 Hz row for the samples table. */
data class ErgSample(
    val elapsedSec: Double,
    val distanceM: Double,
    val speedMps: Double,
    val spm: Int?,
    val watts: Int?,
    val heartRate: Int?,
    val piece: Int?,
)

/** Everything the live erg screen shows. */
data class ErgLive(
    val recording: Boolean = false,
    val state: WorkoutState = WorkoutState.WAITING,
    val workoutType: Int = 0,
    val workoutName: String? = null,
    /** PM5 clock and distance for the current piece, as on the monitor. */
    val elapsedSec: Double = 0.0,
    val distanceM: Double = 0.0,
    /** Whole session so far (all intervals). */
    val sessionDistanceM: Double = 0.0,
    val sessionSec: Double = 0.0,
    val paceSec: Double? = null,
    val avgPaceSec: Double? = null,
    val speedMps: Double = 0.0,
    val spm: Int? = null,
    val heartRate: Int? = null,
    val watts: Int? = null,
    val avgWatts: Int? = null,
    val calories: Int? = null,
    val dragFactor: Int? = null,
    val intervalCount: Int = 0,
    val restSec: Double = 0.0,
    val driveLengthM: Double? = null,
    val driveTimeSec: Double? = null,
    val recoveryTimeSec: Double? = null,
    val peakForceLbs: Double? = null,
    val avgForceLbs: Double? = null,
    val strokeCount: Int = 0,
    /** Target of the workout on the PM5 (seconds or metres, see [durationType]); 0 for Just Row. */
    val workoutDuration: Double = 0.0,
    val durationType: DurationType = DurationType.TIME,
    val pieces: List<ErgPiece> = emptyList(),
) {
    /** Recovery time over drive time, the usual "ratio" (about 2 at steady state). */
    val ratio get() = driveTimeSec?.takeIf { it > 0.1 }?.let { d -> recoveryTimeSec?.let { it / d } }
}

/**
 * Turns PM5 notifications into a session. Pure logic: the caller passes the phone's clock
 * ([t], seconds) with each packet and drains [events].
 *
 * The PM5 resets its clock and distance at each interval, so totals are built by adding the
 * increase between packets and treating a drop as a new piece starting from zero.
 */
class ErgSession {
    sealed interface Event {
        data class Started(val t: Double) : Event
        data class Piece(val piece: ErgPiece) : Event
        data class Finished(val totals: ErgTotals) : Event
        /** The PM5's own end-of-workout record, usually just after [Finished]. */
        data class Summary(val summary: Pm5.WorkoutSummary) : Event
    }

    var live = ErgLive(); private set
    val events = mutableListOf<Event>()

    private var startT: Double? = null
    /** False after a session ends until the PM5 is reset, so the ended workout isn't recorded twice. */
    private var armed = true
    private var endedAtElapsed = 0.0
    private val distance = Accumulator()
    private val workTime = Accumulator()
    private val strokeCount = Accumulator()
    private var wattsSum = 0.0
    private var wattsN = 0
    private var hrSum = 0.0
    private var hrN = 0
    private var lastStrokePowerCount = -1
    private var pieceIndex = 0
    private var pendingSplit: Pm5.SplitData? = null
    private var pendingSplitT = 0.0
    private var workStartT = 0.0
    private var lastStrokeT = 0.0

    val recording get() = startT != null

    fun onGeneral(g: Pm5.GeneralStatus, t: Double) {
        val prevState = live.state
        if (!armed && (g.workoutState == WorkoutState.WAITING || g.elapsedSec + 1 < endedAtElapsed)) armed = true
        if (startT != null) {
            when (g.workoutState) {
                WorkoutState.ENDED -> {
                    // Count the last packet's progress before closing.
                    distance.add(g.distanceM); workTime.add(g.elapsedSec)
                    finish(t, g.elapsedSec)
                }
                // Reset on the PM5 in the middle of a workout.
                WorkoutState.WAITING -> if (g.elapsedSec == 0.0) finish(t, live.elapsedSec)
                else -> {}
            }
        } else if (armed && g.workoutState in ACTIVE && (g.elapsedSec > 0 || g.distanceM > 0)) {
            start(t)
        }
        if (startT != null) {
            distance.add(g.distanceM)
            if (g.workoutState == WorkoutState.WORKING) workTime.add(g.elapsedSec) else workTime.skip(g.elapsedSec)
            if (g.workoutState == WorkoutState.WORKING && prevState == WorkoutState.RESTING) workStartT = t
        }
        live = live.copy(
            state = g.workoutState,
            workoutType = g.workoutType,
            workoutName = workoutName(g),
            elapsedSec = g.elapsedSec,
            distanceM = g.distanceM,
            sessionDistanceM = distance.total,
            sessionSec = startT?.let { t - it } ?: live.sessionSec,
            dragFactor = g.dragFactor.takeIf { it > 0 },
            workoutDuration = g.workoutDuration,
            durationType = g.durationType,
            recording = startT != null,
        )
    }

    fun onAdditional(a: Pm5.AdditionalStatus, t: Double) {
        val stopped = a.speedMps <= 0.0 || t - lastStrokeT > STOPPED_SEC
        live = live.copy(
            speedMps = a.speedMps,
            spm = a.spm.takeIf { it > 0 },
            heartRate = a.heartRate,
            paceSec = a.paceSec,
            avgPaceSec = a.avgPaceSec,
            restSec = a.restTimeSec,
            watts = if (stopped) null else live.watts,
        )
        if (startT != null) a.heartRate?.let { hrSum += it; hrN++ }
    }

    fun onAdditional2(a: Pm5.AdditionalStatus2) {
        live = live.copy(
            intervalCount = a.intervalCount,
            avgWatts = a.avgWatts.takeIf { it > 0 },
            calories = a.calories.takeIf { it > 0 } ?: live.calories,
        )
    }

    fun onStroke(s: Pm5.StrokeData, t: Double) {
        lastStrokeT = t
        if (startT != null) strokeCount.add(s.strokeCount.toDouble())
        live = live.copy(
            driveLengthM = s.driveLengthM,
            driveTimeSec = s.driveTimeSec,
            recoveryTimeSec = s.recoveryTimeSec,
            peakForceLbs = s.peakForceLbs,
            avgForceLbs = s.avgForceLbs,
            strokeCount = s.strokeCount,
        )
    }

    fun onStrokePower(p: Pm5.AdditionalStrokeData, t: Double) {
        lastStrokeT = t
        // One average point per stroke; the PM5 can repeat a stroke's packet.
        if (startT != null && p.watts > 0 && p.strokeCount != lastStrokePowerCount) {
            wattsSum += p.watts; wattsN++
        }
        lastStrokePowerCount = p.strokeCount
        live = live.copy(watts = p.watts.takeIf { it > 0 })
    }

    fun onSplit(s: Pm5.SplitData, t: Double) {
        if (startT == null) return
        flushPending(null)
        pendingSplit = s
        pendingSplitT = t
    }

    fun onSplit2(s: Pm5.AdditionalSplitData) {
        if (pendingSplit?.number == s.number) flushPending(s)
    }

    fun onSummary(w: Pm5.WorkoutSummary, t: Double) {
        // A summary means the workout is over even if the ENDED state was missed.
        if (startT != null) finish(t, w.elapsedSec)
        events += Event.Summary(w)
    }

    /** The rower ended the session in the app; the PM5 may still be running. */
    fun end(t: Double) {
        if (startT != null) finish(t, live.elapsedSec)
    }

    /** One sample for the samples table, or null when not recording. */
    fun sample(t: Double): ErgSample? {
        val s = startT ?: return null
        val working = live.state == WorkoutState.WORKING
        val moving = t - lastStrokeT <= STOPPED_SEC
        return ErgSample(
            elapsedSec = t - s,
            distanceM = distance.total,
            speedMps = if (moving) live.speedMps else 0.0,
            spm = live.spm.takeIf { moving },
            watts = live.watts.takeIf { moving },
            heartRate = live.heartRate,
            piece = if (working && Pm5.isIntervals(live.workoutType)) live.intervalCount else null,
        )
    }

    private fun start(t: Double) {
        startT = t
        workStartT = t
        distance.reset(); workTime.reset(); strokeCount.reset()
        wattsSum = 0.0; wattsN = 0; hrSum = 0.0; hrN = 0
        lastStrokePowerCount = -1
        pieceIndex = 0
        pendingSplit = null
        live = live.copy(recording = true, pieces = emptyList(), sessionDistanceM = 0.0, sessionSec = 0.0)
        events += Event.Started(t)
    }

    private fun flushPending(extra: Pm5.AdditionalSplitData?) {
        val s = pendingSplit ?: return
        val start = startT ?: return
        pendingSplit = null
        val t = pendingSplitT
        val pieceStart = if (Pm5.isIntervals(live.workoutType)) workStartT - start else t - start - s.splitTimeSec
        val strokes = extra?.avgSpm?.takeIf { it > 0 }?.let { it * s.splitTimeSec / 60.0 } ?: 0.0
        val piece = ErgPiece(
            index = pieceIndex++,
            isDistance = s.isDistance,
            target = if (s.isDistance) s.splitDistanceM.toDouble() else s.splitTimeSec,
            startSec = pieceStart.coerceAtLeast(0.0),
            durationSec = s.splitTimeSec,
            distanceM = s.splitDistanceM.toDouble(),
            strokes = strokes,
            avgSpm = extra?.avgSpm?.takeIf { it > 0 },
            watts = extra?.watts?.takeIf { it > 0 },
            heartRate = extra?.workHeartRate,
        )
        live = live.copy(pieces = live.pieces + piece)
        events += Event.Piece(piece)
    }

    private fun finish(t: Double, pm5Elapsed: Double) {
        val start = startT ?: return
        flushPending(null)
        val work = workTime.total
        val strokes = strokeCount.total.toInt()
        events += Event.Finished(
            ErgTotals(
                durationSec = t - start,
                workSec = work,
                distanceM = distance.total,
                strokes = strokes,
                avgSpm = if (work > 1 && strokes > 0) strokes / work * 60 else null,
                avgWatts = if (wattsN > 0) wattsSum / wattsN else null,
                calories = live.calories,
                dragFactor = live.dragFactor,
                avgHeartRate = if (hrN > 0) Math.round(hrSum / hrN).toInt() else null,
                workoutName = live.workoutName,
            ),
        )
        startT = null
        armed = false
        endedAtElapsed = pm5Elapsed
        live = live.copy(recording = false)
    }

    /** Sums a counter that the PM5 resets to zero at each interval. */
    private class Accumulator {
        var total = 0.0; private set
        private var last: Double? = null
        fun add(v: Double) {
            val l = last
            total += when {
                l == null -> v
                v >= l -> v - l
                else -> v // reset: a new piece counting up from zero
            }
            last = v
        }
        /** Follow the counter without counting its change (e.g. the clock running during rest). */
        fun skip(v: Double) { last = v }
        fun reset() { total = 0.0; last = null }
    }

    companion object {
        private val ACTIVE = setOf(WorkoutState.WORKING, WorkoutState.RESTING)
        /** No stroke for this long and the erg is treated as stopped. */
        const val STOPPED_SEC = 6.0

        /** "Just row", "2000 m", "20:00", "500 m intervals", … from the PM5's workout setup. */
        fun workoutName(g: Pm5.GeneralStatus): String {
            val d = g.workoutDuration
            fun amount() = when (g.durationType) {
                DurationType.TIME -> formatElapsed(d)
                DurationType.DISTANCE -> "%.0f m".format(d)
                DurationType.CALORIES -> "%.0f cal".format(d)
                DurationType.WATT_MINUTES -> "%.0f W·min".format(d)
            }
            return when (g.workoutType) {
                0, 1 -> "Just row"
                2, 3, 4, 5, 10, 11 -> if (d > 0) amount() else "Single piece"
                6, 7, 12 -> if (d > 0) "${amount()} intervals" else "Intervals"
                else -> "Variable intervals"
            }
        }
    }
}
