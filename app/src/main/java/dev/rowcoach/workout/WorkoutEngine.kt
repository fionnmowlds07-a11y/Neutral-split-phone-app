package dev.rowcoach.workout

/** Cumulative totals at time [t] (monotonic seconds). */
data class Progress(val t: Double, val groundM: Double, val waterM: Double, val strokes: Double) {
    fun lerp(o: Progress, f: Double) = Progress(
        t + (o.t - t) * f, groundM + (o.groundM - groundM) * f,
        waterM + (o.waterM - waterM) * f, strokes + (o.strokes - strokes) * f,
    )
}

data class PieceResult(
    /** 0-based position within the workout (or the n-th open piece in Just Row). */
    val index: Int,
    val interval: Interval,
    val startT: Double,
    val durationSec: Double,
    val groundM: Double,
    val waterM: Double,
    val strokes: Double,
) {
    val waterSplit get() = if (waterM > 10) durationSec / waterM * 500 else null
    val groundSplit get() = if (groundM > 10) durationSec / groundM * 500 else null
    val avgSpm get() = if (durationSec > 1) strokes / durationSec * 60 else null
}

sealed interface WState {
    /** Just Row. [last] is the most recent open piece, shown to the cox. */
    data class Idle(val last: PieceResult? = null, val pieces: Int = 0) : WState

    data class Ready(val workout: Workout) : WState

    data class Countdown(val workout: Workout?, val remaining: Double) : WState

    data class Work(
        val workout: Workout?,
        val index: Int,
        /** Number of pieces in the workout; 0 for an open Just Row piece. */
        val total: Int,
        val interval: Interval,
        val elapsed: Double,
        val groundM: Double,
        val waterM: Double,
        val strokes: Double,
        /** Distance (m) or time (s) left, null for open pieces. */
        val remaining: Double?,
        val fraction: Double?,
        val useWater: Boolean,
    ) : WState {
        val pieceDistance get() = if (useWater) waterM else groundM
        val waterSplit get() = if (waterM > 10) elapsed / waterM * 500 else null
        val groundSplit get() = if (groundM > 10) elapsed / groundM * 500 else null
        val avgSpm get() = if (elapsed > 5) strokes / elapsed * 60 else null
    }

    data class Rest(val workout: Workout, val nextIndex: Int, val next: Interval, val remaining: Double?, val last: PieceResult) : WState

    data class Done(val workout: Workout, val results: List<PieceResult>) : WState
}

enum class Cue { TICK, GO, PIECE_END, WORKOUT_END }

/**
 * Runs SpeedCoach-style workouts: distance or time pieces with timed or open rests, plus open
 * pieces in Just Row. Driven by [update] calls (each GPS fix plus a ~4 Hz timer). Piece ends are
 * interpolated between updates, so a 500 m piece ends at the moment 500 m is crossed, not at the
 * next GPS fix.
 *
 * Pure Kotlin and single-threaded; the caller drains [cues] (for beeps) and [finished] (for
 * saving) after each call.
 */
class WorkoutEngine {
    /** Measure distance pieces through the water instead of over the ground. */
    var useWaterDistance = false

    var state: WState = WState.Idle(); private set
    val results = mutableListOf<PieceResult>()
    val cues = mutableListOf<Cue>()
    val finished = mutableListOf<PieceResult>()

    private var workout: Workout? = null
    private var intervals: List<Interval> = emptyList()
    private var index = 0
    private var openCount = 0
    private var start: Progress? = null
    private var prev: Progress? = null
    private var restEndT = Double.NaN
    private var countdownEndT = Double.NaN
    private var lastTick = Int.MAX_VALUE

    private fun basis(p: Progress) = if (useWaterDistance) p.waterM else p.groundM

    val isRunning get() = state is WState.Work || state is WState.Rest || state is WState.Countdown

    fun arm(w: Workout) {
        if (isRunning) return
        workout = w
        intervals = w.intervals
        index = 0
        results.clear()
        state = WState.Ready(w)
    }

    /** Leave Ready/Done and go back to Just Row. */
    fun dismiss() {
        if (isRunning) return
        workout = null
        intervals = emptyList()
        results.clear()
        openCount = 0
        state = WState.Idle()
    }

    fun go(p: Progress, countdownSec: Int = 0) {
        val s = state
        if (s !is WState.Ready) return
        if (countdownSec > 0) {
            countdownEndT = p.t + countdownSec
            lastTick = Int.MAX_VALUE
            state = WState.Countdown(s.workout, countdownSec.toDouble())
        } else {
            startPiece(p)
        }
        prev = p
    }

    /** Just Row: start an open piece now. */
    fun openPiece(p: Progress) {
        if (state !is WState.Idle) return
        workout = null
        intervals = listOf(Interval(PieceKind.OPEN, 0.0, 0))
        index = 0
        openCount++
        startPiece(p)
        prev = p
    }

    /** Cox ends the current piece now (open pieces, or cutting a planned piece short). */
    fun endPiece(p: Progress) {
        if (state is WState.Work) finishPiece(p)
        prev = p
    }

    /** Start the next piece now instead of waiting out the rest. */
    fun skipRest(p: Progress) {
        if (state is WState.Rest) startPiece(p)
        prev = p
    }

    /** Stop the workout; a piece in progress is kept as a partial result. */
    fun endWorkout(p: Progress) {
        val w = workout
        when (state) {
            is WState.Work -> {
                finishPiece(p)
                if (w != null && state !is WState.Done) finishWorkout(w)
            }
            is WState.Rest, is WState.Countdown -> if (w != null) finishWorkout(w) else state = WState.Idle()
            is WState.Ready -> dismiss()
            else -> {}
        }
        prev = p
    }

    fun update(p: Progress) {
        val pv = prev ?: p
        when (val s = state) {
            is WState.Countdown -> {
                val rem = countdownEndT - p.t
                if (rem <= 0) {
                    startPiece(interpolateTime(pv, p, countdownEndT))
                    update(p) // advance the new piece to now
                    return
                }
                tick(rem)
                state = s.copy(remaining = rem)
            }
            is WState.Work -> {
                val st = start ?: return
                val iv = intervals[index]
                when (iv.kind) {
                    PieceKind.DISTANCE -> {
                        val target = basis(st) + iv.amount
                        if (basis(p) >= target) {
                            val span = basis(p) - basis(pv)
                            val f = if (span > 1e-9) ((target - basis(pv)) / span).coerceIn(0.0, 1.0) else 1.0
                            finishPiece(pv.lerp(p, f))
                            prev = p
                            return
                        }
                    }
                    PieceKind.TIME -> {
                        val endT = st.t + iv.amount
                        if (p.t >= endT) {
                            finishPiece(interpolateTime(pv, p, endT))
                            prev = p
                            return
                        }
                    }
                    PieceKind.OPEN -> {}
                }
                state = workState(p)
            }
            is WState.Rest -> {
                if (!restEndT.isNaN()) {
                    val rem = restEndT - p.t
                    if (rem <= 0) {
                        startPiece(interpolateTime(pv, p, restEndT))
                        prev = p
                        update(p)
                        return
                    }
                    tick(rem)
                    state = s.copy(remaining = rem)
                }
            }
            else -> {}
        }
        prev = p
    }

    private fun interpolateTime(a: Progress, b: Progress, t: Double): Progress {
        val span = b.t - a.t
        val f = if (span > 1e-9) ((t - a.t) / span).coerceIn(0.0, 1.0) else 1.0
        return a.lerp(b, f)
    }

    private fun tick(remaining: Double) {
        val whole = kotlin.math.ceil(remaining).toInt()
        if (whole in 1..3 && whole < lastTick) cues += Cue.TICK
        lastTick = whole
    }

    private fun startPiece(p: Progress) {
        start = p
        restEndT = Double.NaN
        lastTick = Int.MAX_VALUE
        cues += Cue.GO
        state = workState(p)
    }

    private fun workState(p: Progress): WState.Work {
        val st = start!!
        val iv = intervals[index]
        val g = p.groundM - st.groundM
        val w = p.waterM - st.waterM
        val el = p.t - st.t
        val d = if (useWaterDistance) w else g
        val (rem, frac) = when (iv.kind) {
            PieceKind.DISTANCE -> (iv.amount - d).coerceAtLeast(0.0) to (d / iv.amount).coerceIn(0.0, 1.0)
            PieceKind.TIME -> (iv.amount - el).coerceAtLeast(0.0) to (el / iv.amount).coerceIn(0.0, 1.0)
            PieceKind.OPEN -> null to null
        }
        val open = workout == null
        return WState.Work(
            workout, if (open) openCount - 1 else index, if (open) 0 else intervals.size, iv,
            el, g, w, p.strokes - st.strokes, rem, frac, useWaterDistance,
        )
    }

    private fun finishPiece(fp: Progress) {
        val st = start ?: return
        val iv = intervals[index]
        val res = PieceResult(
            if (workout == null) openCount - 1 else index, iv, st.t, fp.t - st.t,
            fp.groundM - st.groundM, fp.waterM - st.waterM, fp.strokes - st.strokes,
        )
        results += res
        finished += res
        start = null
        val w = workout
        if (w == null) {
            cues += Cue.PIECE_END
            state = WState.Idle(res, openCount)
            return
        }
        index++
        if (index >= intervals.size) {
            finishWorkout(w)
            return
        }
        cues += Cue.PIECE_END
        lastTick = Int.MAX_VALUE
        restEndT = if (iv.restSec > 0) fp.t + iv.restSec else Double.NaN
        state = WState.Rest(w, index, intervals[index], if (iv.restSec > 0) iv.restSec.toDouble() else null, res)
    }

    private fun finishWorkout(w: Workout) {
        start = null
        restEndT = Double.NaN
        cues.remove(Cue.PIECE_END)
        cues += Cue.WORKOUT_END
        state = WState.Done(w, results.toList())
    }
}
