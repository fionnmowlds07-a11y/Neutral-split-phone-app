package dev.rowcoach.erg

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Puts each stroke's force curve back together from its PM5 packets. A curve's packets carry
 * consecutive sequence numbers, and each says how many packets the curve has, so a curve
 * starting at sequence s occupies s … s + n − 1. When a packet is lost, the rest of that curve is
 * dropped and assembly restarts at the first packet past it, so two strokes are never spliced.
 */
class ForceCurveAssembler {
    private val points = mutableListOf<Int>()
    private var startSeq = 0
    private var expected = 0
    private var received = 0
    /** The current curve lost a packet; skip its remaining packets. */
    private var broken = false

    /** Returns the whole curve when [p] completes it. */
    fun add(p: Pm5.ForceCurvePacket): List<Int>? {
        val offset = (p.sequence - startSeq + 256) % 256
        val inCurrent = (received > 0 || broken) && offset < expected
        if (!inCurrent) {
            // First packet of a new curve.
            startSeq = p.sequence; expected = p.packets; received = 0; broken = false
            points.clear()
        } else if (broken || offset != received) {
            broken = true
            points.clear()
            return null
        }
        points += p.points
        received++
        if (received < expected) return null
        val curve = points.toList()
        points.clear(); received = 0
        return curve
    }
}

/** Shape of one drive's force curve. Force in the PM5's units (lbf); position as a fraction of the drive. */
object Curve {
    /** [c] resampled to [n] evenly spaced points from catch (0) to finish (1). */
    fun resample(c: List<Double>, n: Int = 40): List<Double> {
        if (c.isEmpty()) return emptyList()
        if (c.size == 1) return List(n) { c[0] }
        return List(n) { i ->
            val x = i.toDouble() / (n - 1) * (c.size - 1)
            val lo = x.toInt().coerceAtMost(c.size - 2)
            val f = x - lo
            c[lo] * (1 - f) + c[lo + 1] * f
        }
    }

    /**
     * Where the peak is, 0 = catch, 1 = finish. A parabola through the highest point and its
     * neighbours places it between samples, so it isn't stuck in steps of one sample (~4 %).
     */
    fun peakPosition(c: List<Double>): Double? {
        if (c.size < 2) return null
        val i = c.indices.maxBy { c[it] }
        var x = i.toDouble()
        if (i in 1 until c.size - 1) {
            val (a, b, d) = Triple(c[i - 1], c[i], c[i + 1])
            val den = a - 2 * b + d
            if (den < 0) x += (0.5 * (a - d) / den).coerceIn(-0.5, 0.5)
        }
        return x / (c.size - 1)
    }

    /** Average over peak: 1 for a flat-topped (rectangular) drive, 0.5 for a triangle. */
    fun fullness(c: List<Double>): Double? {
        val peak = c.maxOrNull()?.takeIf { it > 0 } ?: return null
        return c.average() / peak
    }

    /** Share of the drive's impulse in its first half: above 0.5 means front-loaded. */
    fun frontLoad(c: List<Double>): Double? {
        val r = resample(c, 41)
        val total = r.sum().takeIf { it > 0 } ?: return null
        return (r.take(20).sum() + r[20] / 2) / total
    }

    /**
     * How alike two drives are, 0–100 %: 100 − the area between the curves as a share of the
     * area under the larger one, after stretching both to the same drive length.
     */
    fun match(a: List<Double>, b: List<Double>): Double? {
        if (a.size < 2 || b.size < 2) return null
        val ra = resample(a); val rb = resample(b)
        val denom = ra.indices.sumOf { maxOf(ra[it], rb[it]) }.takeIf { it > 0 } ?: return null
        return 100 * (1 - ra.indices.sumOf { abs(ra[it] - rb[it]) } / denom)
    }

    /** Point-by-point mean of several curves, each stretched to [n] points. */
    fun average(curves: List<List<Double>>, n: Int = 40): List<Double>? {
        val rs = curves.filter { it.size >= 2 }.map { resample(it, n) }
        if (rs.isEmpty()) return null
        return List(n) { i -> rs.sumOf { it[i] } / rs.size }
    }
}

/** One stroke, as the PM5 measured it, plus what the app derives from it. */
data class Drive(
    /** The PM5's stroke counter (resets each interval). */
    val strokeCount: Int,
    /** Seconds since the session started (phone clock), or since connecting when not recording. */
    val t: Double,
    val driveLengthM: Double,
    val driveTimeSec: Double,
    val recoveryTimeSec: Double,
    val strokeDistanceM: Double,
    val peakForceLbs: Double,
    val avgForceLbs: Double,
    val workJ: Double,
    val watts: Int? = null,
    val spm: Int? = null,
    /** Handle force through the drive, catch to finish; empty if the curve didn't arrive. */
    val curve: List<Double> = emptyList(),
) {
    val ratio get() = if (driveTimeSec > 0.1 && recoveryTimeSec > 0) recoveryTimeSec / driveTimeSec else null
    /** Average handle speed through the drive, m/s. */
    val handleSpeed get() = if (driveTimeSec > 0.1) driveLengthM / driveTimeSec else null
    val peakPosition get() = Curve.peakPosition(curve)
    val fullness get() = Curve.fullness(curve) ?: if (peakForceLbs > 0) avgForceLbs / peakForceLbs else null
    val frontLoad get() = Curve.frontLoad(curve)
}

/** Averages and spread over recent strokes. */
data class DriveStats(
    val strokes: Int,
    val avgPeakLbs: Double,
    val avgForceLbs: Double,
    val avgLengthM: Double,
    val avgDriveSec: Double,
    val avgRecoverySec: Double,
    val avgWorkJ: Double,
    val avgStrokeDistanceM: Double,
    val avgWatts: Double?,
    val avgPeakPosition: Double?,
    /** Standard deviations: how repeatable the strokes are. */
    val sdLengthM: Double,
    val sdPeakLbs: Double,
    val sdDriveSec: Double,
    /** Mean match of each curve to the group's average curve, %. */
    val shapeConsistency: Double?,
    val avgCurve: List<Double>?,
) {
    companion object {
        fun of(drives: List<Drive>): DriveStats? {
            if (drives.isEmpty()) return null
            fun sd(v: List<Double>): Double {
                if (v.size < 2) return 0.0
                val m = v.average()
                return sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))
            }
            val curves = drives.map { it.curve }.filter { it.size >= 2 }
            val avgCurve = Curve.average(curves)
            return DriveStats(
                strokes = drives.size,
                avgPeakLbs = drives.map { it.peakForceLbs }.average(),
                avgForceLbs = drives.map { it.avgForceLbs }.average(),
                avgLengthM = drives.map { it.driveLengthM }.average(),
                avgDriveSec = drives.map { it.driveTimeSec }.average(),
                avgRecoverySec = drives.map { it.recoveryTimeSec }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
                avgWorkJ = drives.map { it.workJ }.average(),
                avgStrokeDistanceM = drives.map { it.strokeDistanceM }.average(),
                avgWatts = drives.mapNotNull { it.watts?.toDouble() }.takeIf { it.isNotEmpty() }?.average(),
                avgPeakPosition = drives.mapNotNull { it.peakPosition }.takeIf { it.isNotEmpty() }?.average(),
                sdLengthM = sd(drives.map { it.driveLengthM }),
                sdPeakLbs = sd(drives.map { it.peakForceLbs }),
                sdDriveSec = sd(drives.map { it.driveTimeSec }),
                shapeConsistency = avgCurve?.let { avg -> curves.mapNotNull { Curve.match(it, avg) }.takeIf { it.isNotEmpty() }?.average() },
                avgCurve = avgCurve,
            )
        }
    }
}

/** What the DRIVE page shows. */
data class DriveLive(
    /** The stroke just rowed; its curve may still be arriving. */
    val current: Drive? = null,
    /** The stroke before it. */
    val last: Drive? = null,
    /** The last [DriveTracker.WINDOW] finished strokes. */
    val recent: DriveStats? = null,
)

/**
 * Joins the PM5's per-stroke packets (stroke data, stroke power, force curve) into [Drive]s.
 * They're keyed by the PM5 stroke count: stroke data can come twice for one stroke (end of drive,
 * then again with the recovery time), and the curve can arrive before or after it.
 *
 * Finished strokes go to [finished] (the caller stores and drains them); a stroke finishes when the
 * next one starts or when [flush] is called.
 */
class DriveTracker {
    var live = DriveLive(); private set
    val finished = mutableListOf<Drive>()

    private var pending: Drive? = null
    /** A curve that arrived before its stroke data. */
    private var orphanCurve: List<Double>? = null
    private val window = ArrayDeque<Drive>()
    private val assembler = ForceCurveAssembler()

    fun onStroke(s: Pm5.StrokeData, t: Double, spm: Int?) {
        val p = pending
        if (p != null && p.strokeCount == s.strokeCount) {
            // Second packet for the same stroke: it carries the finished recovery.
            pending = p.copy(
                recoveryTimeSec = if (s.recoveryTimeSec > 0) s.recoveryTimeSec else p.recoveryTimeSec,
                driveLengthM = s.driveLengthM.takeIf { it > 0 } ?: p.driveLengthM,
                driveTimeSec = s.driveTimeSec.takeIf { it > 0 } ?: p.driveTimeSec,
                peakForceLbs = s.peakForceLbs.takeIf { it > 0 } ?: p.peakForceLbs,
                avgForceLbs = s.avgForceLbs.takeIf { it > 0 } ?: p.avgForceLbs,
                workJ = s.workPerStrokeJ.takeIf { it > 0 } ?: p.workJ,
                strokeDistanceM = s.strokeDistanceM.takeIf { it > 0 } ?: p.strokeDistanceM,
            )
        } else {
            finishPending()
            pending = Drive(
                strokeCount = s.strokeCount, t = t, driveLengthM = s.driveLengthM, driveTimeSec = s.driveTimeSec,
                recoveryTimeSec = s.recoveryTimeSec, strokeDistanceM = s.strokeDistanceM,
                peakForceLbs = s.peakForceLbs, avgForceLbs = s.avgForceLbs, workJ = s.workPerStrokeJ,
                spm = spm, curve = orphanCurve.orEmpty(),
            )
            orphanCurve = null
        }
        publish()
    }

    fun onPower(p: Pm5.AdditionalStrokeData) {
        val d = pending ?: return
        if (d.strokeCount == p.strokeCount && p.watts > 0) { pending = d.copy(watts = p.watts); publish() }
    }

    fun onCurvePacket(packet: Pm5.ForceCurvePacket) {
        val curve = assembler.add(packet)?.map { it.toDouble() } ?: return
        val d = pending
        if (d != null && d.curve.isEmpty()) pending = d.copy(curve = curve) else orphanCurve = curve
        publish()
    }

    /** Finish the stroke in progress (end of session). */
    fun flush() { finishPending(); publish() }

    /** Start afresh, e.g. for a new session: forget the last stroke and the averages. */
    fun reset() {
        pending = null; orphanCurve = null; window.clear(); finished.clear()
        live = DriveLive()
    }

    private fun finishPending() {
        val p = pending ?: return
        pending = null
        // A stroke with no drive data at all is the PM5 settling, not a stroke.
        if (p.driveTimeSec <= 0 && p.curve.isEmpty()) return
        finished += p
        window.addLast(p)
        while (window.size > WINDOW) window.removeFirst()
    }

    private fun publish() {
        val cur = pending
        // While a stroke is in progress it is "this drive"; otherwise the newest finished one is.
        val (now, before) = if (cur != null) cur to window.lastOrNull() else window.lastOrNull() to window.getOrNull(window.size - 2)
        live = DriveLive(current = now, last = before, recent = DriveStats.of(window.toList()))
    }

    companion object {
        const val WINDOW = 10
    }
}

/**
 * A whole session's strokes: everything, and the first and last quarter, to show what fades
 * (peak force, length, a peak that slides later) as the session goes on.
 */
data class SessionDrive(val all: DriveStats, val start: DriveStats?, val end: DriveStats?) {
    companion object {
        /** Fewer strokes than this and the quarters are too small to compare. */
        const val MIN_FOR_QUARTERS = 12

        fun of(drives: List<Drive>): SessionDrive? {
            val all = DriveStats.of(drives) ?: return null
            if (drives.size < MIN_FOR_QUARTERS) return SessionDrive(all, null, null)
            val q = drives.size / 4
            return SessionDrive(all, DriveStats.of(drives.take(q)), DriveStats.of(drives.takeLast(q)))
        }
    }
}

fun dev.rowcoach.data.ErgStrokeEntity.toDrive() = Drive(
    strokeCount = idx, t = elapsedSec, driveLengthM = driveLengthM, driveTimeSec = driveTimeSec,
    recoveryTimeSec = recoveryTimeSec, strokeDistanceM = strokeDistanceM, peakForceLbs = peakForceLbs,
    avgForceLbs = avgForceLbs, workJ = workJ, watts = watts, spm = spm,
    curve = curve.split(",").mapNotNull { it.trim().toDoubleOrNull() },
)
