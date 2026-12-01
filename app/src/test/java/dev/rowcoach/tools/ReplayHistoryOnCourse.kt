package dev.rowcoach.tools

import dev.rowcoach.course.Course
import dev.rowcoach.course.CourseTracker
import dev.rowcoach.course.Heading
import dev.rowcoach.course.Lane
import dev.rowcoach.course.TrackFix
import dev.rowcoach.physics.haversine
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Local tool: replays every Castleconnell watch session through [CourseTracker] on the bundled
 * course and reports how well it does against the session's own passes (#13). Prints aggregates
 * only. Run with -ProwcoachPrivate=$PWD/private; skipped otherwise.
 */
class ReplayHistoryOnCourse {
    /** Offline ground truth: reversals of chainage with at least [prom] metres travelled each way. */
    private fun reversals(c: List<Double>, prom: Double): Int {
        var n = 0; var dir = 0; var ext = c.first(); var start = c.first()
        for (x in c) {
            when (dir) {
                0 -> if (kotlin.math.abs(x - start) >= prom) { dir = if (x > start) 1 else -1; ext = x }
                1 -> if (x > ext) ext = x else if (ext - x >= prom) { n++; dir = -1; ext = x }
                -1 -> if (x < ext) ext = x else if (x - ext >= prom) { n++; dir = 1; ext = x }
            }
        }
        return n
    }

    @Test
    fun replay() {
        val dir = System.getProperty("rowcoach.private").orEmpty()
        assumeTrue(dir.isNotBlank() && File(dir, "tracks/index.csv").exists())
        val course = Course.fromJson(
            listOf("src/main/assets/courses/castleconnell.json", "app/src/main/assets/courses/castleconnell.json")
                .map { File(it) }.first { it.exists() }.readText(),
        )
        val tracks = File(dir, "tracks")
        val index = tracks.resolve("index.csv").readLines().drop(1).map { it.split(",") }
        val rows = mutableListOf<String>()
        var headingOk = 0; var headingN = 0; var laneOk = 0; var laneN = 0
        for (r in index) {
            // Columns: id, date (quoted, contains commas)… lat0/lon0 are the 4th/3rd from the end.
            val lat0 = r[r.size - 3].toDouble(); val lon0 = r[r.size - 2].toDouble()
            if (haversine(lat0, lon0, 52.726644, -8.505666) > 1500) continue
            val lines = tracks.resolve("${r[0]}.csv").readLines().drop(1).map { it.split(",") }
            val fixes = lines.map { TrackFix(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), 5.0) }
            val watchDist = lines.lastOrNull { it[5].isNotBlank() }?.get(5)?.toDouble() ?: Double.NaN
            val gpsPath = fixes.zipWithNext().sumOf { (a, b) -> haversine(a.lat, a.lon, b.lat, b.lon) }
            val tracker = CourseTracker(course)
            val pos = fixes.map(tracker::update)
            // Ground truth direction from the motion itself: raw chainage change over ±30 s,
            // counted only where the boat is clearly moving (> 1 m/s along the river).
            for (k in pos.indices) {
                val a = pos.subList(0, k + 1).lastOrNull { it.tSec <= pos[k].tSec - 30 } ?: continue
                val b = pos.subList(k, pos.size).firstOrNull { it.tSec >= pos[k].tSec + 30 } ?: continue
                val v = (b.rawChainageM - a.rawChainageM) / (b.tSec - a.tSec)
                val v1 = (pos[k].rawChainageM - a.rawChainageM) / (pos[k].tSec - a.tSec)
                val v2 = (b.rawChainageM - pos[k].rawChainageM) / (b.tSec - pos[k].tSec)
                // Clearly moving the same way for 30 s either side, i.e. not near a turn.
                if (kotlin.math.abs(v) < 1.0 || v1 * v2 <= 0 || !pos[k].onCourse) continue
                val want = if (v > 0) Heading.UP else Heading.DOWN
                headingN++; if (pos[k].heading == want) headingOk++
                laneN++; if (pos[k].lane == (if (v > 0) Lane.UP else Lane.DOWN)) laneOk++
            }
            val truthTurns = reversals(pos.map { it.rawChainageM }, 500.0)
            val offFrac = pos.count { !it.onCourse } / pos.size.toDouble()
            rows += "turns %d (offline truth %d) | course %.0f m | watch %.0f m | GPS path %.0f m | off-course %.0f%%".format(
                pos.last().spins, truthTurns,
                pos.last().courseDistanceM, watchDist, gpsPath, offFrac * 100,
            )
        }
        val text = buildString {
            appendLine("Sessions replayed: ${rows.size}")
            rows.forEachIndexed { i, s -> appendLine("S${i + 1}: $s") }
            appendLine("Heading correct: %.2f%% of %d moving fixes (truth: same direction for 30 s either side)".format(100.0 * headingOk / headingN, headingN))
            appendLine("Lane correct:    %.2f%% of %d fixes".format(100.0 * laneOk / laneN, laneN))
        }
        File(dir, "reports").apply { mkdirs() }.resolve("tracker_replay.txt").writeText(text)
        println(text)
    }
}
