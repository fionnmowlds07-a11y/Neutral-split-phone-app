package dev.rowcoach.course

import dev.rowcoach.physics.LocalFrame

enum class PassDirection { UP, DOWN }

data class Pass(val direction: PassDirection, val fixes: List<TrackFix>)

/**
 * Splits an out-and-back session that may contain several laps into alternating up/down passes.
 *
 * The session is assumed to start at the boathouse, so "up" is away from the start. Turns are
 * found from distance-to-start: the furthest point of each excursion beyond [farFraction] of the
 * session's maximum distance is a spin; the nearest point of each return inside [homeFraction] is
 * a turn at the boathouse end. This copes with pauses and paddling around at either end, because
 * only the extreme point of each excursion counts.
 */
object PassSplitter {
    fun split(
        track: List<TrackFix>,
        farFraction: Double = 0.85,
        homeFraction: Double = 0.15,
        minPassFraction: Double = 0.5,
    ): List<Pass> {
        if (track.size < 3) return emptyList()
        val frame = LocalFrame(track[0].lat, track[0].lon)
        val d = track.map { frame.toEnu(it.lat, it.lon).norm }
        val maxD = d.max()
        if (maxD < 200) return emptyList()
        val far = farFraction * maxD
        val home = homeFraction * maxD

        // Turning indices: alternate far-extreme, home-extreme, starting from the boathouse.
        val turns = mutableListOf(0)
        var i = 0
        var lookingFar = true
        while (i < d.size) {
            if (lookingFar && d[i] > far) {
                var best = i
                while (i < d.size && d[i] > home) { if (d[i] > d[best]) best = i; if (d[i] < far && d[best] >= far && i > best && d[i] < far - 0.1 * maxD) break; i++ }
                turns += best
                lookingFar = false
            } else if (!lookingFar && d[i] < home) {
                var best = i
                while (i < d.size && d[i] < far) { if (d[i] < d[best]) best = i; if (d[i] > home + 0.1 * maxD) break; i++ }
                turns += best
                lookingFar = true
            } else i++
        }
        if (turns.last() != d.lastIndex) turns += d.lastIndex

        val passes = mutableListOf<Pass>()
        for (k in 0 until turns.size - 1) {
            val a = turns[k]; val b = turns[k + 1]
            if (b - a < 2) continue
            val dir = if (d[b] > d[a]) PassDirection.UP else PassDirection.DOWN
            // Drop fragments (e.g. a short paddle after the last spin) that don't cover the course.
            if (kotlin.math.abs(d[b] - d[a]) < minPassFraction * maxD) continue
            passes += Pass(dir, track.subList(a, b + 1))
        }
        return passes
    }
}
