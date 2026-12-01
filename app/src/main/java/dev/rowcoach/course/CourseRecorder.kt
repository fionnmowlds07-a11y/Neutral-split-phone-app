package dev.rowcoach.course

/**
 * Guided recording of the course by rowing it:
 *
 *   AT_BOATHOUSE ─markBoathouse─► UP ─markSpin─► DOWN ─finish─► Course
 *
 * (UP_ONLY / DOWN_ONLY modes re-record a single lane and keep the rest of an existing course.)
 * The cox can drop named marks at any time; they're placed on the course by chainage when the
 * course is built. Pure Kotlin, driven by [onFix], so it's unit-testable.
 */
class CourseRecorder {
    enum class Mode { FULL, UP_ONLY, DOWN_ONLY }
    enum class Phase { IDLE, AT_BOATHOUSE, UP, DOWN }

    data class State(
        val phase: Phase = Phase.IDLE,
        val mode: Mode = Mode.FULL,
        val upFixes: Int = 0,
        val downFixes: Int = 0,
        val upLengthM: Double = 0.0,
        val downLengthM: Double = 0.0,
        val marks: List<String> = emptyList(),
        val lastAccuracyM: Double? = null,
    )

    private data class PendingMark(val name: String, val at: LatLon, val kind: LandmarkKind)

    var state = State(); private set
    private val up = mutableListOf<TrackFix>()
    private val down = mutableListOf<TrackFix>()
    private val atBoathouse = mutableListOf<TrackFix>()
    private val marks = mutableListOf<PendingMark>()
    private var boathouse: LatLon? = null
    private var spin: LatLon? = null
    private var last: TrackFix? = null
    private var upLength = 0.0
    private var downLength = 0.0

    fun begin(mode: Mode = Mode.FULL) {
        up.clear(); down.clear(); atBoathouse.clear(); marks.clear()
        boathouse = null; spin = null; last = null
        upLength = 0.0; downLength = 0.0
        val phase = when (mode) {
            Mode.FULL -> Phase.AT_BOATHOUSE
            Mode.UP_ONLY -> Phase.UP
            Mode.DOWN_ONLY -> Phase.DOWN
        }
        state = State(phase = phase, mode = mode)
    }

    fun cancel() { begin(); state = State() }

    fun onFix(f: TrackFix) {
        last = f
        when (state.phase) {
            Phase.AT_BOATHOUSE -> { atBoathouse += f; while (atBoathouse.size > 15) atBoathouse.removeAt(0) }
            Phase.UP -> { upLength += step(up.lastOrNull(), f); up += f }
            Phase.DOWN -> { downLength += step(down.lastOrNull(), f); down += f }
            Phase.IDLE -> return
        }
        state = state.copy(
            upFixes = up.size, downFixes = down.size,
            upLengthM = upLength, downLengthM = downLength,
            lastAccuracyM = f.accuracyM,
        )
    }

    /** Average the last few fixes at the pontoon (single fixes wander by metres) and start the up lane. */
    fun markBoathouse() {
        if (state.phase != Phase.AT_BOATHOUSE) return
        val good = atBoathouse.filter { it.accuracyM <= TrackCleaner.MAX_ACCURACY_M }.ifEmpty { atBoathouse }
        if (good.isNotEmpty()) {
            boathouse = LatLon(good.map { it.lat }.average(), good.map { it.lon }.average())
            up += good.last()
        }
        state = state.copy(phase = Phase.UP)
    }

    fun markSpin() {
        if (state.phase != Phase.UP) return
        spin = last?.let { LatLon(it.lat, it.lon) }
        last?.let { down += it }
        state = state.copy(phase = Phase.DOWN)
    }

    fun addMark(name: String, kind: LandmarkKind = LandmarkKind.MARK) {
        val f = last ?: return
        marks += PendingMark(name.ifBlank { "Mark ${marks.size + 1}" }, LatLon(f.lat, f.lon), kind)
        state = state.copy(marks = marks.map { it.name })
    }

    /**
     * Builds the course. In single-lane modes the other lane and existing landmarks come from
     * [existing]. Returns null (and keeps recording) if the lane(s) are too short to use.
     */
    fun finish(id: String, name: String, existing: Course? = null): Course? {
        val upLine = if (state.mode == Mode.DOWN_ONLY) existing?.upLane else TrackCleaner.clean(up).line
        val downLine = if (state.mode == Mode.UP_ONLY) existing?.downLane else TrackCleaner.clean(down).line
        if (upLine == null && downLine == null) return null
        if (state.mode == Mode.UP_ONLY && upLine == null) return null
        if (state.mode == Mode.DOWN_ONLY && downLine == null) return null

        val draft = Course(id, name, version = existing?.version ?: 1, upLane = upLine, downLane = downLine, notes = existing?.notes ?: "")
        val landmarks = mutableListOf<Landmark>()
        // Keep previous marks (by chainage) unless this is a full re-record.
        if (state.mode != Mode.FULL) existing?.landmarks?.let { landmarks += it }
        if (landmarks.none { it.kind == LandmarkKind.BOATHOUSE }) {
            landmarks += Landmark("Boathouse", boathouse?.let { draft.locate(it).chainageM } ?: 0.0, LandmarkKind.BOATHOUSE)
        }
        if (landmarks.none { it.kind == LandmarkKind.SPIN }) {
            landmarks += Landmark("Spin", spin?.let { draft.locate(it).chainageM } ?: draft.lengthM, LandmarkKind.SPIN)
        }
        marks.forEach { landmarks += Landmark(it.name, draft.locate(it.at).chainageM, it.kind) }
        val course = draft.copy(landmarks = landmarks.sortedBy { it.chainageM })
        state = State()
        return course
    }

    /** Running length is added per fix (O(1)) rather than re-measuring the lane every fix. */
    private fun step(a: TrackFix?, b: TrackFix): Double =
        if (a == null) 0.0 else dev.rowcoach.physics.haversine(a.lat, a.lon, b.lat, b.lon)
}
