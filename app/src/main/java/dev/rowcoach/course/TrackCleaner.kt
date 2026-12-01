package dev.rowcoach.course

import dev.rowcoach.physics.LocalFrame
import dev.rowcoach.physics.Vec2

/** One GNSS fix as recorded for a lane. */
data class TrackFix(val tSec: Double, val lat: Double, val lon: Double, val accuracyM: Double)

/**
 * Turns a raw recorded GPS track into a clean lane line.
 *
 * Order matters: drop poor fixes first, then impossible jumps (judged against the last *kept*
 * fix so one bad point can't reject the next good one), then points where the boat sat still
 * (they pile up and make a knot), then a 3-point median per axis to kill single-fix spikes, and
 * finally resample to the course spacing.
 */
object TrackCleaner {
    const val MAX_ACCURACY_M = 10.0
    /** Faster than any rowing boat (an eight sprints at ~6.5 m/s). */
    const val MAX_SPEED_MPS = 8.0
    const val MIN_STEP_M = 1.0
    const val MIN_LENGTH_M = 50.0

    data class Result(val line: Polyline?, val kept: Int, val droppedAccuracy: Int, val droppedJumps: Int, val droppedStill: Int)

    fun clean(fixes: List<TrackFix>, spacing: Double = Centreline.SPACING_M): Result {
        if (fixes.isEmpty()) return Result(null, 0, 0, 0, 0)
        val frame = LocalFrame(fixes[0].lat, fixes[0].lon)
        val accurate = fixes.filter { it.accuracyM <= MAX_ACCURACY_M }
        val droppedAcc = fixes.size - accurate.size

        val kept = mutableListOf<Pair<TrackFix, Vec2>>()
        var droppedJumps = 0
        var droppedStill = 0
        for (f in accurate.sortedBy { it.tSec }) {
            val p = frame.toEnu(f.lat, f.lon)
            val last = kept.lastOrNull()
            if (last != null) {
                val d = (p - last.second).norm
                val dt = f.tSec - last.first.tSec
                // Allow for the fixes' own position error, or ordinary noise at 1 Hz reads as a "jump".
                val allowed = MAX_SPEED_MPS * dt + 2 * maxOf(f.accuracyM, last.first.accuracyM)
                if (dt <= 0 || d > allowed) { droppedJumps++; continue }
                if (d < MIN_STEP_M) { droppedStill++; continue }
            }
            kept += f to p
        }
        val pts = kept.map { it.second }
        val smoothed = pts.indices.map { i ->
            if (i == 0 || i == pts.lastIndex) pts[i]
            else Vec2(median3(pts[i - 1].e, pts[i].e, pts[i + 1].e), median3(pts[i - 1].n, pts[i].n, pts[i + 1].n))
        }
        val line = if (smoothed.size >= 2) {
            Polyline(smoothed.map { frame.toLatLon(it).let { (a, b) -> LatLon(a, b) } })
                .takeIf { it.length >= MIN_LENGTH_M }?.resample(spacing)
        } else null
        return Result(line, kept.size, droppedAcc, droppedJumps, droppedStill)
    }

    private fun median3(a: Double, b: Double, c: Double) = maxOf(minOf(a, b), minOf(maxOf(a, b), c))
}
