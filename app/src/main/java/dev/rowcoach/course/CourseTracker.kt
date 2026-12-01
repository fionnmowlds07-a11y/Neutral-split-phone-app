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

    fun reset() {
        hint = null
        position = null
    }

    fun update(f: TrackFix): CoursePosition {
        val loc = course.locate(LatLon(f.lat, f.lon), hint)
        hint = loc.centreSegment
        val p = CoursePosition(
            tSec = f.tSec,
            rawChainageM = loc.chainageM,
            chainageM = loc.chainageM,
            crossFromCentreM = loc.crossFromCentreM,
        )
        position = p
        return p
    }
}
