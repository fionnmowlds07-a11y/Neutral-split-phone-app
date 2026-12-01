package dev.rowcoach.tools

import dev.rowcoach.course.CourseBuilder
import dev.rowcoach.course.CourseGpx
import dev.rowcoach.course.TrackFix
import dev.rowcoach.physics.haversine
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Local tool, not a test: builds the Castleconnell course from a watch history.
 *
 * Input: `<private>/tracks/index.csv` plus one CSV per session (from private/tools/extract.py).
 * Output: `<private>/courses/castleconnell.{json,gpx}` and `report.txt`.
 * Run: ./gradlew testDebugUnitTest --tests '*BuildCourseFromHistory*' -ProwcoachPrivate=$PWD/private
 * Skipped when no private directory is given, so CI and other clones never need the data.
 */
class BuildCourseFromHistory {
    private val clubLat = 52.726644   // OPW gauge 25343, beside Castleconnell Boat Club
    private val clubLon = -8.505666
    private val clubRadiusM = 1500.0

    @Test
    fun build() {
        val dir = System.getProperty("rowcoach.private").orEmpty()
        assumeTrue("no private data dir given", dir.isNotBlank() && File(dir, "tracks/index.csv").exists())
        val tracksDir = File(dir, "tracks")
        val index = tracksDir.resolve("index.csv").readLines().let { lines ->
            val head = lines[0].split(",")
            lines.drop(1).map { line -> head.zip(splitCsv(line)).toMap() }
        }
        val sessions = index.filter {
            haversine(it.getValue("lat0").toDouble(), it.getValue("lon0").toDouble(), clubLat, clubLon) < clubRadiusM
        }
        val tracks = sessions.map { s ->
            tracksDir.resolve("${s.getValue("id")}.csv").readLines().drop(1).map { l ->
                val c = l.split(",")
                TrackFix(c[0].toDouble(), c[1].toDouble(), c[2].toDouble(), 5.0)
            }
        }
        val r = CourseBuilder.fromTracks(tracks, "castleconnell", "Castleconnell – O'Briensbridge")
        val out = File(dir, "courses").apply { mkdirs() }
        out.resolve("castleconnell.json").writeText(r.course.toJson())
        out.resolve("castleconnell.gpx").writeText(CourseGpx.export(r.course))
        val rep = r.report
        val text = buildString {
            appendLine("Sessions at the club: ${sessions.size}")
            appendLine("Passes: ${rep.upPasses} up, ${rep.downPasses} down")
            appendLine("Course length (centreline): %.0f m".format(rep.lengthM))
            appendLine("Up lane length: %.0f m, down lane length: %.0f m".format(r.course.upLane!!.length, r.course.downLane!!.length))
            appendLine("Lane spread (median IQR of cross-track): up %.1f m, down %.1f m".format(rep.upLaneIqrM, rep.downLaneIqrM))
            appendLine("Median lane separation: %.1f m".format(rep.laneSeparationM))
            appendLine("Bins with both lanes: %.0f%%".format(rep.binsFilledFraction * 100))
            r.course.landmarks.forEach { appendLine("Landmark %-10s %6.0f m".format(it.name, it.chainageM)) }
        }
        out.resolve("report.txt").writeText(text)
        println(text)
    }

    private fun splitCsv(line: String): List<String> {
        val out = mutableListOf<String>(); val sb = StringBuilder(); var q = false
        for (ch in line) when {
            ch == '"' -> q = !q
            ch == ',' && !q -> { out += sb.toString(); sb.clear() }
            else -> sb.append(ch)
        }
        out += sb.toString()
        return out
    }
}
