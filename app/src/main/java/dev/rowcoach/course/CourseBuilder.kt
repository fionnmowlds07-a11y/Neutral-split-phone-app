package dev.rowcoach.course

import dev.rowcoach.physics.Vec2

/**
 * Builds a course from many past sessions (e.g. a watch history), so each lane is the median
 * line of every pass rather than one recording.
 *
 * 1. Split sessions into passes ([PassSplitter]).
 * 2. Provisional centreline from the best single lap.
 * 3. Project every fix onto it and take the median cross-track per 20 m chainage bin, separately
 *    for up and down passes. The median shrugs off steering wobbles and bad fixes.
 * 4. Lanes = provisional centreline offset by those medians; the final centreline is rebuilt from
 *    the lanes as usual.
 */
object CourseBuilder {
    const val BIN_M = 20.0
    const val MIN_SAMPLES_PER_BIN = 3

    data class Report(
        val sessions: Int,
        val upPasses: Int,
        val downPasses: Int,
        val lengthM: Double,
        /** Median over bins of the cross-track IQR: how consistently the crew holds each lane. */
        val upLaneIqrM: Double,
        val downLaneIqrM: Double,
        /** Median distance between the two lanes. */
        val laneSeparationM: Double,
        val binsFilledFraction: Double,
    )

    data class Result(val course: Course, val report: Report)

    fun fromTracks(tracks: List<List<TrackFix>>, id: String, name: String): Result {
        val perTrack = tracks.map { PassSplitter.split(it) }
        val passes = perTrack.flatten()
        val ups = passes.filter { it.direction == PassDirection.UP }
        val downs = passes.filter { it.direction == PassDirection.DOWN }
        require(ups.isNotEmpty() && downs.isNotEmpty()) { "Need at least one up and one down pass" }

        // Provisional centreline from the densest up+down pair in one session.
        val bestLap = perTrack.flatMap { ps -> ps.zipWithNext().filter { (a, b) -> a.direction == PassDirection.UP && b.direction == PassDirection.DOWN } }
            .maxByOrNull { (a, b) -> a.fixes.size + b.fixes.size }
            ?: throw IllegalArgumentException("No session has an up pass followed by a down pass to start from")
        val provisional = Centreline.build(
            TrackCleaner.clean(bestLap.first.fixes).line, TrackCleaner.clean(bestLap.second.fixes).line,
        )

        val nBins = (provisional.length / BIN_M).toInt() + 1
        fun profile(ps: List<Pass>): Pair<DoubleArray, Double> {
            val bins = Array(nBins) { mutableListOf<Double>() }
            for (p in ps) {
                var hint: Int? = null
                for (f in p.fixes) {
                    if (f.accuracyM > TrackCleaner.MAX_ACCURACY_M) continue
                    val pr = provisional.project(LatLon(f.lat, f.lon), hint)
                    hint = pr.segment
                    // Ignore fixes off the ends (paddling around the pontoon or past the spin).
                    if (pr.along <= 0.0 || pr.along >= provisional.length) continue
                    bins[(pr.along / BIN_M).toInt().coerceIn(0, nBins - 1)] += pr.cross
                }
            }
            val med = DoubleArray(nBins) { k -> bins[k].takeIf { it.size >= MIN_SAMPLES_PER_BIN }?.let(::median) ?: Double.NaN }
            val iqrs = bins.filter { it.size >= MIN_SAMPLES_PER_BIN }.map { iqr(it) }
            return smooth(fillGaps(med)) to (iqrs.takeIf { it.isNotEmpty() }?.let(::median) ?: Double.NaN)
        }
        val (upCross, upIqr) = profile(ups)
        val (downCross, downIqr) = profile(downs)

        fun laneFrom(cross: DoubleArray, reverse: Boolean): Polyline {
            val pts = (0 until nBins).mapNotNull { k ->
                if (cross[k].isNaN()) return@mapNotNull null
                val s = ((k + 0.5) * BIN_M).coerceAtMost(provisional.length)
                val base = provisional.toLocal(provisional.pointAt(s))
                val right = Vec2.fromSpeedBearing(1.0, provisional.bearingAt(s) + 90.0)
                provisional.fromLocal(base + right * cross[k])
            }
            return Polyline(if (reverse) pts.reversed() else pts).resample(Centreline.SPACING_M)
        }
        val draft = Course(id, name, upLane = laneFrom(upCross, false), downLane = laneFrom(downCross, true))

        // Landmarks from where sessions actually start and spin.
        val startCh = tracks.filter { it.isNotEmpty() }.map { draft.locate(LatLon(it[0].lat, it[0].lon)).chainageM }
        val spinCh = ups.map { p -> p.fixes.last().let { draft.locate(LatLon(it.lat, it.lon)).chainageM } }
        val course = draft.copy(
            landmarks = listOf(
                Landmark("Boathouse", median(startCh), LandmarkKind.BOATHOUSE),
                Landmark("Spin", median(spinCh).coerceAtMost(draft.lengthM), LandmarkKind.SPIN),
            ),
            notes = "Built from ${tracks.size} sessions (${ups.size} up / ${downs.size} down passes)",
        )
        val sep = (0 until nBins).mapNotNull { k -> (upCross[k] - downCross[k]).takeIf { !it.isNaN() }?.let(Math::abs) }
        return Result(
            course,
            Report(
                sessions = tracks.size, upPasses = ups.size, downPasses = downs.size, lengthM = course.lengthM,
                upLaneIqrM = upIqr, downLaneIqrM = downIqr,
                laneSeparationM = if (sep.isEmpty()) Double.NaN else median(sep),
                binsFilledFraction = (0 until nBins).count { !upCross[it].isNaN() && !downCross[it].isNaN() } / nBins.toDouble(),
            ),
        )
    }

    internal fun median(v: List<Double>): Double {
        val s = v.sorted(); val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
    }

    private fun iqr(v: List<Double>): Double {
        val s = v.sorted()
        fun q(p: Double) = s[((s.size - 1) * p).toInt()]
        return q(0.75) - q(0.25)
    }

    /** Linear interpolation across interior gaps; ends stay NaN (no data beyond the passes). */
    private fun fillGaps(a: DoubleArray): DoubleArray {
        val out = a.copyOf()
        val known = a.indices.filter { !a[it].isNaN() }
        for ((i, j) in known.zipWithNext()) for (k in i + 1 until j) out[k] = a[i] + (a[j] - a[i]) * (k - i) / (j - i)
        return out
    }

    /** ±3 bins (±60 m) moving average over the non-NaN run. */
    private fun smooth(a: DoubleArray, h: Int = 3): DoubleArray = DoubleArray(a.size) { i ->
        if (a[i].isNaN()) Double.NaN
        else (i - h..i + h).filter { it in a.indices && !a[it].isNaN() }.map { a[it] }.average()
    }
}
