package dev.rowcoach.tools

import dev.rowcoach.course.CourseBuilder
import dev.rowcoach.course.CourseGpx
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

    @Test
    fun build() {
        val dir = History.privateDir()
        val sessions = History.clubSessions(dir)
        val tracks = sessions.map { it.fixes }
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
}
