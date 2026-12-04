package dev.rowcoach.course

/**
 * What the cox needs to know about where the boat is on the course (#17): how far to the next
 * turn, which mark comes next, and how far off the line. Pure Kotlin, from the tracker's
 * smoothed chainage and heading.
 */
data class CourseProgress(
    /** Smoothed chainage, metres from the boathouse. */
    val chainageM: Double,
    val heading: Heading,
    /** The turn ahead: the spin going up, the boathouse coming down. Null while heading is unknown. */
    val turn: Landmark?,
    /** Metres to [turn] along the river, never negative. */
    val toTurnM: Double?,
    /** The next landmark ahead in the direction of travel (may be the turn itself). */
    val nextMark: Landmark?,
    val toNextMarkM: Double?,
    /** Distance from the lane being rowed, metres. */
    val offLineM: Double?,
    val onCourse: Boolean,
) {
    companion object {
        /** A mark counts as passed once the boat is this far beyond it, so GPS jitter at the mark doesn't flip it. */
        const val PASSED_M = 5.0

        fun of(landmarks: List<Landmark>, lengthM: Double, pos: CoursePosition): CourseProgress {
            val s = pos.chainageM
            val boathouse = landmarks.firstOrNull { it.kind == LandmarkKind.BOATHOUSE } ?: Landmark("Boathouse", 0.0, LandmarkKind.BOATHOUSE)
            val spin = landmarks.firstOrNull { it.kind == LandmarkKind.SPIN } ?: Landmark("Spin", lengthM, LandmarkKind.SPIN)
            val (turn, next) = when (pos.heading) {
                Heading.UP -> spin to landmarks.filter { it.chainageM > s - PASSED_M && it.chainageM <= spin.chainageM }
                    .minByOrNull { it.chainageM }
                Heading.DOWN -> boathouse to landmarks.filter { it.chainageM < s + PASSED_M && it.chainageM >= boathouse.chainageM }
                    .maxByOrNull { it.chainageM }
                Heading.UNKNOWN -> null to null
            }
            fun dist(l: Landmark?) = l?.let { kotlin.math.abs(it.chainageM - s) }
            // Past the turn (e.g. GPS overshoot at the spin) shows 0 rather than a growing distance.
            val toTurn = turn?.let { t -> if (pos.heading == Heading.UP) (t.chainageM - s) else (s - t.chainageM) }?.coerceAtLeast(0.0)
            val nextMark = next ?: turn
            return CourseProgress(
                chainageM = s, heading = pos.heading,
                turn = turn, toTurnM = toTurn,
                nextMark = nextMark, toNextMarkM = if (nextMark == turn) toTurn else dist(nextMark),
                offLineM = pos.offLaneM, onCourse = pos.onCourse,
            )
        }
    }
}
