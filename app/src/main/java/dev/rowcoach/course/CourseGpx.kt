package dev.rowcoach.course

import java.io.ByteArrayInputStream
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * GPX in and out for courses.
 *
 * Import takes a normal out-and-back outing (e.g. exported from Strava): the boat launches at
 * the boathouse, rows up, spins and comes back. The spin is the fix furthest from the start, so
 * everything before it is the up lane and everything after is the down lane. A one-way track is
 * taken as the up lane (it should start at the boathouse).
 */
object CourseGpx {
    /** GPX has no per-fix accuracy; assume typical phone/watch accuracy so the cleaner keeps them. */
    private const val ASSUMED_ACCURACY_M = 5.0
    /** A track counts as out-and-back if it ends this close to where it started. */
    private const val RETURN_RADIUS_M = 300.0

    fun readFixes(gpx: String): List<TrackFix> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
            .newDocumentBuilder().parse(ByteArrayInputStream(gpx.toByteArray()))
        val nodes = doc.getElementsByTagName("trkpt")
        val out = ArrayList<TrackFix>(nodes.length)
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as Element
            val lat = e.getAttribute("lat").toDoubleOrNull() ?: continue
            val lon = e.getAttribute("lon").toDoubleOrNull() ?: continue
            val timeText = e.getElementsByTagName("time").item(0)?.textContent?.trim()
            // Without timestamps, use the index as seconds so ordering and jump checks still work.
            val t = timeText?.let { runCatching { Instant.parse(it).toEpochMilli() / 1000.0 }.getOrNull() } ?: i.toDouble()
            out += TrackFix(t, lat, lon, ASSUMED_ACCURACY_M)
        }
        return out
    }

    data class Split(val up: List<TrackFix>, val down: List<TrackFix>?)

    /** Splits an out-and-back track at the spin (the fix furthest from the start). */
    fun splitAtSpin(fixes: List<TrackFix>): Split {
        require(fixes.size >= 2) { "Track is empty" }
        val start = LatLon(fixes[0].lat, fixes[0].lon)
        val line = Polyline(listOf(start, start)) // only used for its local frame
        val dist = fixes.map { line.toLocal(LatLon(it.lat, it.lon)).norm }
        val spin = dist.indices.maxBy { dist[it] }
        val returned = dist.last() < RETURN_RADIUS_M && dist[spin] > 2 * RETURN_RADIUS_M
        return if (returned) Split(fixes.subList(0, spin + 1), fixes.subList(spin, fixes.size)) else Split(fixes, null)
    }

    /** Builds a course from an outing GPX, with boathouse and spin landmarks. */
    fun importCourse(gpx: String, id: String, name: String): Course {
        val split = splitAtSpin(readFixes(gpx))
        val up = TrackCleaner.clean(split.up).line
        val down = split.down?.let { TrackCleaner.clean(it).line }
        require(up != null || down != null) { "Track too short or too noisy to make a course" }
        val draft = Course(id, name, upLane = up, downLane = down)
        return draft.copy(
            landmarks = listOf(
                Landmark("Boathouse", 0.0, LandmarkKind.BOATHOUSE),
                Landmark("Spin", draft.lengthM, LandmarkKind.SPIN),
            ),
        )
    }

    fun export(course: Course): String = buildString {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun f(d: Double) = String.format(java.util.Locale.US, "%.7f", d)
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="RowCoach" xmlns="http://www.topografix.com/GPX/1/1">""")
        appendLine("  <metadata><name>${esc(course.name)}</name><desc>course version ${course.version}</desc></metadata>")
        for (lm in course.landmarks) {
            val p = course.centreline.pointAt(lm.chainageM)
            appendLine("""  <wpt lat="${f(p.lat)}" lon="${f(p.lon)}"><name>${esc(lm.name)}</name><type>${lm.kind}</type><cmt>chainage ${"%.0f".format(lm.chainageM)} m</cmt></wpt>""")
        }
        for ((label, lane) in listOf("Up lane" to course.upLane, "Down lane" to course.downLane)) {
            lane ?: continue
            appendLine("  <trk><name>$label</name><trkseg>")
            lane.points.forEach { appendLine("""    <trkpt lat="${f(it.lat)}" lon="${f(it.lon)}"/>""") }
            appendLine("  </trkseg></trk>")
        }
        appendLine("</gpx>")
    }
}
