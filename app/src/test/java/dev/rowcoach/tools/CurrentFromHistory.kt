package dev.rowcoach.tools

import dev.rowcoach.course.CourseTracker
import dev.rowcoach.current.PassPairEstimator
import dev.rowcoach.current.ShapeLearner
import org.junit.Test
import java.io.File

/**
 * Local tool (#14): estimate the current for each past session from its own up/down passes
 * (watch cadence = stroke rate, used to match effort), learn the current's shape k(s) over the
 * sessions, and report. Writes private/reports/current_history.txt and the learned shape to
 * private/courses/castleconnell_with_shape.json. Skipped without -ProwcoachPrivate.
 */
class CurrentFromHistory {
    @Test
    fun run() {
        val dir = History.privateDir()
        var course = History.bundledCourse()
        val lines = mutableListOf<String>()
        val perSession = mutableListOf<Triple<String, Double, Double>>()
        for (s in History.clubSessions(dir)) {
            val shape = ShapeLearner.currentShape(course)
            val tracker = CourseTracker(course)
            val est = PassPairEstimator(course, shape)
            s.fixes.forEachIndexed { i, f ->
                val p = tracker.update(f)
                est.update(f.tSec, p.chainageM, p.alongRiverMps, s.cadence[i], p.heading, p.onCourse)
            }
            // Use every pair of the session, not just the last hour.
            val all = est.pairs
            val u = if (all.size >= 2) all.map { it.u }.average() else Double.NaN
            val sd = if (all.size >= 2) kotlin.math.sqrt(all.sumOf { (it.u - u) * (it.u - u) } / (all.size - 1)) else Double.NaN
            val spm = s.cadence.filterNotNull().filter { it >= 14 }.let { if (it.isEmpty()) Double.NaN else it.sorted()[it.size / 2] }
            lines += "%s | pairs %3d | U = %5.2f m/s (pair sd %.2f) | median rate %.0f".format(
                s.date.substringBefore(",") + s.date.substringAfter(",").substringBefore(",").let { "," + it }, all.size, u, sd, spm,
            )
            if (!u.isNaN()) {
                perSession += Triple(s.date, u, sd)
                course = ShapeLearner.learn(course, u, all)
            }
        }
        val shape = ShapeLearner.currentShape(course)
        val text = buildString {
            appendLine("Sessions: ${lines.size}")
            lines.forEach(::appendLine)
            if (perSession.isNotEmpty()) {
                appendLine("U across sessions: %.2f – %.2f m/s".format(perSession.minOf { it.second }, perSession.maxOf { it.second }))
            }
            appendLine("Learned k(s) per 500 m (mean 1):")
            for (c in 0 until (course.lengthM / 500).toInt() + 1) {
                val ch = c * 500.0 + 250
                if (ch < course.lengthM) appendLine("  %5.0f m  k = %.2f".format(ch, shape.at(ch)))
            }
        }
        File(dir, "reports").apply { mkdirs() }.resolve("current_history.txt").writeText(text)
        File(dir, "courses").resolve("castleconnell_with_shape.json").writeText(course.toJson())
        println(text)
    }
}
