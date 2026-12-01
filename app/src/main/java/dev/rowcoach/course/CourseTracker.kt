package dev.rowcoach.course

/** Which way along the river the boat is going. UP = upstream (towards the spin end). */
enum class Heading { UP, DOWN, UNKNOWN }

/** Which recorded lane the boat is in. */
enum class Lane { UP, DOWN }

data class CoursePosition(
    val tSec: Double,
    /** Chainage of this fix projected onto the centreline (unfiltered), metres from the boathouse. */
    val rawChainageM: Double,
    /** Smoothed chainage (see [CourseTracker]); use this for display and distances. */
    val chainageM: Double,
    /** Signed distance from the centreline; + = right of the upstream direction. */
    val crossFromCentreM: Double,
    /** Speed along the river, m/s: + upstream, − downstream. */
    val alongRiverMps: Double = 0.0,
    val heading: Heading = Heading.UNKNOWN,
    val lane: Lane? = null,
    /** Distance from the lane the boat is in (how far off its line), metres. */
    val offLaneM: Double? = null,
    val onCourse: Boolean = true,
    /** Progress along the river while on course, summed over both directions, metres. */
    val courseDistanceM: Double = 0.0,
    val spins: Int = 0,
)

/**
 * Follows the boat along the course from GNSS fixes (#13): chainage, direction, lane,
 * off-course, a filtered along-river speed, distance along the river and spins.
 * Pure Kotlin; driven by [update] with fixes at any rate (phone 1 Hz, watch 3–5 s).
 */
class CourseTracker(val course: Course) {
    private var hint: Int? = null
    var position: CoursePosition? = null; private set
    private val kf = ChainageFilter()
    private var distance = 0.0
    private var heading = Heading.UNKNOWN
    private var candidate = Heading.UNKNOWN
    private var candidateSince = 0.0
    private var farSince: Double? = null
    private var onCourse = true
    private var spins = 0
    /** Current pass: its direction (+1 up, −1 down, 0 unknown), where it began and its furthest point. */
    private var passDir = 0
    private var passStart = Double.NaN
    private var passExtreme = Double.NaN

    fun reset() {
        hint = null
        position = null
        kf.reset()
        distance = 0.0
        heading = Heading.UNKNOWN; candidate = Heading.UNKNOWN
        farSince = null; onCourse = true
        spins = 0
        passDir = 0; passStart = Double.NaN; passExtreme = Double.NaN
    }

    fun update(f: TrackFix): CoursePosition {
        val loc = course.locate(LatLon(f.lat, f.lon), hint)
        hint = loc.centreSegment
        val prevS = if (kf.initialised) kf.s else null
        kf.update(f.tSec, loc.chainageM, f.accuracyM)
        updateHeading(f.tSec, kf.v)
        trackTurns(kf.s)
        val (lane, offLane) = chooseLane(loc.distToUpLaneM, loc.distToDownLaneM)
        updateOnCourse(f.tSec, offLane, loc.chainageM)
        if (onCourse) prevS?.let { distance += kotlin.math.abs(kf.s - it) }
        val p = CoursePosition(
            tSec = f.tSec,
            rawChainageM = loc.chainageM,
            chainageM = kf.s,
            crossFromCentreM = loc.crossFromCentreM,
            alongRiverMps = kf.v,
            heading = heading,
            lane = lane,
            offLaneM = offLane,
            onCourse = onCourse,
            courseDistanceM = distance,
            spins = spins,
        )
        position = p
        return p
    }

    /**
     * Heading from the filtered along-river speed with hysteresis: a new heading must hold
     * beyond ±[HEADING_SPEED] m/s for [HEADING_HOLD_S] s, so drifting, sitting at the spin or a
     * noisy fix doesn't flip it.
     */
    private fun updateHeading(t: Double, v: Double) {
        val now = when {
            v > HEADING_SPEED -> Heading.UP
            v < -HEADING_SPEED -> Heading.DOWN
            else -> Heading.UNKNOWN
        }
        if (now == Heading.UNKNOWN || now == heading) { candidate = Heading.UNKNOWN; return }
        if (now != candidate) { candidate = now; candidateSince = t }
        if (t - candidateSince >= HEADING_HOLD_S || heading == Heading.UNKNOWN) {
            heading = now; candidate = Heading.UNKNOWN
        }
    }

    /**
     * The nearer lane, unless both are within [LANE_AMBIGUOUS_M] of each other (narrow sections,
     * crossing over at the spin) — then the lane that matches the heading.
     */
    private fun chooseLane(dUp: Double?, dDown: Double?): Pair<Lane?, Double?> = when {
        dUp == null && dDown == null -> null to null
        dDown == null -> Lane.UP to dUp
        dUp == null -> Lane.DOWN to dDown
        kotlin.math.abs(dUp - dDown) < LANE_AMBIGUOUS_M && heading != Heading.UNKNOWN ->
            if (heading == Heading.UP) Lane.UP to dUp else Lane.DOWN to dDown
        dUp <= dDown -> Lane.UP to dUp
        else -> Lane.DOWN to dDown
    }

    /**
     * Off course when more than [OFF_COURSE_M] from both lanes for [OFF_COURSE_HOLD_S] s (e.g. at
     * the pontoon, or rowing past the end of the stretch), or well beyond either end.
     */
    private fun updateOnCourse(t: Double, offLane: Double?, rawChainage: Double) {
        val beyondEnds = rawChainage < -END_MARGIN_M || rawChainage > course.lengthM + END_MARGIN_M
        val far = (offLane ?: 0.0) > OFF_COURSE_M || beyondEnds
        if (!far) { farSince = null; onCourse = true; return }
        val since = farSince ?: t.also { farSince = it }
        if (t - since >= OFF_COURSE_HOLD_S) onCourse = false
    }

    /**
     * Counts turns (laps) from the filtered chainage, independent of the heading:
     * a turn is a reversal after a pass of at least [MIN_PASS_M], confirmed once the boat has
     * gone [MIN_PASS_M] the other way. That is deliberately slow (~2 min) — it's a lap count;
     * [Heading] is the fast signal (flips within ~5 s) for anything that must react at the turn.
     *
     * Tuned by replaying the crew's watch history (#13): turns happen wherever the crew spins
     * (some sessions turn at ~2.6 km, short of O'Briensbridge); the watch sometimes pauses
     * through the turn (the furthest point still marks it); and after a session the crew
     * paddles a few hundred metres back up to the pontoon, which must not count as a lap.
     */
    private fun trackTurns(chainage: Double) {
        if (passStart.isNaN()) { passStart = chainage; passExtreme = chainage; return }
        if (passDir == 0) {
            if (kotlin.math.abs(chainage - passStart) >= MIN_PASS_M) { passDir = if (chainage > passStart) 1 else -1; passExtreme = chainage }
            return
        }
        val ahead = (chainage - passExtreme) * passDir
        if (ahead > 0) { passExtreme = chainage; return }
        if (-ahead < MIN_PASS_M) return
        if (kotlin.math.abs(passExtreme - passStart) >= MIN_PASS_M) spins++
        passStart = passExtreme; passDir = -passDir; passExtreme = chainage
    }

    companion object {
        const val MIN_PASS_M = 500.0
        const val HEADING_SPEED = 0.5
        const val HEADING_HOLD_S = 5.0
        const val LANE_AMBIGUOUS_M = 10.0
        const val OFF_COURSE_M = 60.0
        const val OFF_COURSE_HOLD_S = 15.0
        const val END_MARGIN_M = 100.0
    }
}

/**
 * 1-D constant-velocity Kalman filter on chainage: state [s, v].
 *
 * Chainage already ignores sideways wobble (it's a projection onto the river), and the filter
 * then removes GPS jitter along the river, giving a clean along-river speed and a distance that
 * doesn't grow with noise. Handles any time step (1 s phone fixes, 3–5 s watch fixes, gaps).
 * A measurement more than [gateSigma] σ from the prediction is treated as an outlier; after
 * [maxOutliers] in a row (e.g. after a long GPS gap) the filter re-initialises at the measurement.
 */
class ChainageFilter(
    /** Acceleration noise spectral density, m²/s³. Small: boat speed averaged over strokes changes slowly. */
    private val q: Double = 0.05,
    private val gateSigma: Double = 5.0,
    private val maxOutliers: Int = 3,
) {
    var s = 0.0; private set
    var v = 0.0; private set
    private var p00 = 0.0; private var p01 = 0.0; private var p11 = 0.0
    private var t = 0.0
    var initialised = false; private set
    private var outliers = 0

    fun reset() { initialised = false; outliers = 0 }

    fun update(tSec: Double, z: Double, accuracyM: Double) {
        val r = (accuracyM.coerceAtLeast(1.0)).let { it * it }
        if (!initialised) {
            s = z; v = 0.0; p00 = r; p01 = 0.0; p11 = 4.0; t = tSec
            initialised = true
            return
        }
        val dt = (tSec - t).coerceAtLeast(0.0)
        t = tSec
        // Predict.
        s += v * dt
        val n00 = p00 + 2 * dt * p01 + dt * dt * p11 + q * dt * dt * dt / 3
        val n01 = p01 + dt * p11 + q * dt * dt / 2
        val n11 = p11 + q * dt
        p00 = n00; p01 = n01; p11 = n11
        // Gate.
        val innov = z - s
        val sVar = p00 + r
        if (innov * innov > gateSigma * gateSigma * sVar) {
            if (++outliers >= maxOutliers) { initialised = false; update(tSec, z, accuracyM) }
            return
        }
        outliers = 0
        // Update.
        val k0 = p00 / sVar
        val k1 = p01 / sVar
        s += k0 * innov
        v += k1 * innov
        val u00 = (1 - k0) * p00
        val u01 = (1 - k0) * p01
        val u11 = p11 - k1 * p01
        p00 = u00; p01 = u01; p11 = u11
    }
}
