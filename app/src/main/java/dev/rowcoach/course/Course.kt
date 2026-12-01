package dev.rowcoach.course

enum class LandmarkKind { BOATHOUSE, SPIN, MARK, START, FINISH }

/** A named place on the course, located by chainage (metres from the boathouse along the river). */
data class Landmark(val name: String, val chainageM: Double, val kind: LandmarkKind)

/**
 * Our stretch of river: the lanes actually rowed, plus named landmarks.
 *
 * - [upLane] runs from the boathouse **upstream** (towards O'Briensbridge on the home course).
 * - [downLane] runs **downstream** back to the boathouse, in its own direction of travel.
 *
 * Which bank each lane is on is not encoded anywhere; it's whatever the crew rowed when the
 * course was recorded. Either lane may be missing while a course is being built up.
 */
data class Course(
    val id: String,
    val name: String,
    val version: Int = 1,
    val upLane: Polyline? = null,
    val downLane: Polyline? = null,
    val landmarks: List<Landmark> = emptyList(),
    val notes: String = "",
    /**
     * Learned relative current speed along the course, k(s) (#14), in [currentShapeBinM] bins,
     * or null until learned. Stored with the course because it's a property of the river.
     */
    val currentShape: List<Double>? = null,
    val currentShapeBinM: Double = 100.0,
) {
    init {
        require(upLane != null || downLane != null) { "A course needs at least one lane" }
    }

    /** Upstream-oriented centreline; chainage is measured along it from the boathouse end. */
    val centreline: Polyline by lazy { Centreline.build(upLane, downLane) }

    /** Length of the course along the centreline, metres (boathouse → spin end). */
    val lengthM: Double get() = centreline.length

    /**
     * Where [p] is on the course. Chainage is shared by both lanes because both are projected
     * onto the same centreline, so "1,500 m" is the same place on the river whichever lane
     * you're in. [hint] is the centreline segment from the previous call, for fast tracking.
     */
    fun locate(p: LatLon, hint: Int? = null): CourseLocation {
        val c = centreline.project(p, hint)
        return CourseLocation(
            chainageM = c.along,
            crossFromCentreM = c.cross,
            centreSegment = c.segment,
            distToUpLaneM = upLane?.project(p)?.cross?.let(Math::abs),
            distToDownLaneM = downLane?.project(p)?.cross?.let(Math::abs),
        )
    }

    /**
     * Compass bearing the water flows **towards** at [chainageM]: the reverse of the upstream
     * centreline direction. This is the current's direction for the river-aligned current
     * model (#14), so it follows every bend instead of using one direction for the whole course.
     */
    fun downstreamBearingAt(chainageM: Double): Double = (centreline.bearingAt(chainageM) + 180.0) % 360.0

    /** Unit vector (east, north) pointing downstream at [chainageM]. */
    fun downstreamUnitAt(chainageM: Double): dev.rowcoach.physics.Vec2 =
        dev.rowcoach.physics.Vec2.fromSpeedBearing(1.0, downstreamBearingAt(chainageM))

    fun toJson(): String = Json.write(
        mapOf(
            "format" to "rowcoach-course",
            "formatVersion" to 1,
            "id" to id,
            "name" to name,
            "version" to version,
            "notes" to notes,
            "upLane" to upLane?.let(::encodeLine),
            "downLane" to downLane?.let(::encodeLine),
            "landmarks" to landmarks.map { mapOf("name" to it.name, "chainageM" to round1(it.chainageM), "kind" to it.kind.name) },
            "currentShape" to currentShape?.map { Math.round(it * 1000) / 1000.0 },
            "currentShapeBinM" to currentShapeBinM,
        ),
    )

    companion object {
        /** 6 decimal places ≈ 0.1 m, which is plenty for GPS-derived lines. */
        private fun encodeLine(p: Polyline) = p.points.map { listOf(round6(it.lat), round6(it.lon)) }
        private fun round6(d: Double) = Math.round(d * 1e6) / 1e6
        private fun round1(d: Double) = Math.round(d * 10) / 10.0

        @Suppress("UNCHECKED_CAST")
        private fun decodeLine(v: Any?): Polyline? = (v as? List<List<Double>>)?.let { pts ->
            Polyline(pts.map { LatLon(it[0], it[1]) })
        }

        @Suppress("UNCHECKED_CAST")
        fun fromJson(text: String): Course {
            val m = Json.parse(text) as Map<String, Any?>
            require(m["format"] == "rowcoach-course") { "Not a RowCoach course file" }
            return Course(
                id = m["id"] as String,
                name = m["name"] as String,
                version = (m["version"] as Double).toInt(),
                notes = m["notes"] as? String ?: "",
                upLane = decodeLine(m["upLane"]),
                downLane = decodeLine(m["downLane"]),
                currentShape = (m["currentShape"] as? List<Double>),
                currentShapeBinM = (m["currentShapeBinM"] as? Double) ?: 100.0,
                landmarks = (m["landmarks"] as? List<Map<String, Any?>>).orEmpty().map {
                    Landmark(it["name"] as String, it["chainageM"] as Double, LandmarkKind.valueOf(it["kind"] as String))
                },
            )
        }
    }
}

data class CourseLocation(
    /** Metres along the centreline from the boathouse end. */
    val chainageM: Double,
    /** Signed distance from the centreline; + = right of the upstream direction. */
    val crossFromCentreM: Double,
    val centreSegment: Int,
    val distToUpLaneM: Double?,
    val distToDownLaneM: Double?,
)
