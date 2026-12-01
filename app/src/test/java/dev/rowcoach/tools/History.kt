package dev.rowcoach.tools

import dev.rowcoach.course.Course
import dev.rowcoach.course.TrackFix
import dev.rowcoach.physics.haversine
import org.junit.Assume.assumeTrue
import java.io.File

/**
 * Shared loading for the local history tools: sessions extracted by private/tools/extract.py.
 * Everything here reads personal data, so the tools that use it are skipped unless
 * -ProwcoachPrivate is given.
 */
object History {
    /** OPW gauge 25343, beside Castleconnell Boat Club. */
    const val CLUB_LAT = 52.726644
    const val CLUB_LON = -8.505666

    data class Session(val id: String, val date: String, val fixes: List<TrackFix>, val cadence: List<Double?>, val watchDistM: Double?)

    fun privateDir(): File {
        val dir = System.getProperty("rowcoach.private").orEmpty()
        assumeTrue("no private data dir given", dir.isNotBlank() && File(dir, "tracks/index.csv").exists())
        return File(dir)
    }

    fun bundledCourse(): Course = Course.fromJson(
        listOf("src/main/assets/courses/castleconnell.json", "app/src/main/assets/courses/castleconnell.json")
            .map { File(it) }.first { it.exists() }.readText(),
    )

    /** Sessions that start within [radiusM] of the club, oldest first. */
    fun clubSessions(dir: File, radiusM: Double = 1500.0): List<Session> {
        val tracks = File(dir, "tracks")
        val lines = tracks.resolve("index.csv").readLines()
        val head = splitCsv(lines[0])
        return lines.drop(1).map { head.zip(splitCsv(it)).toMap() }
            .filter { haversine(it.getValue("lat0").toDouble(), it.getValue("lon0").toDouble(), CLUB_LAT, CLUB_LON) < radiusM }
            .map { row ->
                val rows = tracks.resolve("${row.getValue("id")}.csv").readLines().drop(1).map { it.split(",") }
                Session(
                    id = row.getValue("id"),
                    date = row.getValue("date"),
                    fixes = rows.map { TrackFix(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), 5.0) },
                    cadence = rows.map { it[4].toDoubleOrNull()?.takeIf { c -> c > 0 } },
                    watchDistM = rows.lastOrNull { it[5].isNotBlank() }?.get(5)?.toDouble(),
                )
            }
            .sortedBy { it.fixes.first().tSec }
    }

    fun splitCsv(line: String): List<String> {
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
