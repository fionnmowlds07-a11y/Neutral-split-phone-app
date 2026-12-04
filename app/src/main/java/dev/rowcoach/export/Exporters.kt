package dev.rowcoach.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Pure text builders (unit-testable) + a MediaStore writer. Nothing leaves the phone. */
object Exporters {
    private val fileStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm").withZone(ZoneId.systemDefault())
    private fun iso(ms: Long) = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(ms))
    private fun f(v: Double?, d: Int = 3) = v?.let { String.format(Locale.US, "%.${d}f", it) } ?: ""

    fun baseName(s: SessionEntity) =
        "rowcoach_${fileStamp.format(Instant.ofEpochMilli(s.startMs))}"

    fun samplesCsv(samples: List<SampleEntity>): String = buildString {
        appendLine("time_utc,elapsed_s,lat,lon,accuracy_m,gps_speed_mps,water_speed_mps,spm,gps_dist_m,water_dist_m,current_e_mps,current_n_mps,drifting,piece,chainage_m,cross_track_m,lane,on_course,watts,heart_rate")
        for (s in samples) {
            appendLine(
                listOf(
                    iso(s.tMs), f(s.elapsedSec, 2), f(s.lat, 7), f(s.lon, 7), f(s.accuracyM?.toDouble(), 1),
                    f(s.groundSpeed), f(s.waterSpeed), f(s.spm, 1), f(s.distanceM, 1), f(s.waterDistanceM, 1),
                    f(s.currentE), f(s.currentN), if (s.drifting) "1" else "0", s.piece?.let { (it + 1).toString() } ?: "",
                    f(s.chainageM, 1), f(s.crossTrackM, 1), s.lane ?: "", s.onCourse?.let { if (it) "1" else "0" } ?: "",
                    s.watts?.toString() ?: "", s.heartRate?.toString() ?: "",
                ).joinToString(","),
            )
        }
    }

    fun piecesCsv(pieces: List<PieceEntity>): String = buildString {
        appendLine("piece,workout,kind,target,start_elapsed_s,time_s,gps_dist_m,water_dist_m,water_split_s,gps_split_s,avg_spm,strokes")
        for (p in pieces) {
            appendLine(
                listOf(
                    (p.idx + 1).toString(), p.workoutName?.replace(",", " ") ?: "", p.kind, f(p.target, 0),
                    f(p.startElapsedSec, 1), f(p.durationSec, 1), f(p.groundM, 1), f(p.waterM, 1),
                    f(p.waterSplit, 1), f(p.groundSplit, 1), f(p.avgSpm, 1), f(p.strokes, 0),
                ).joinToString(","),
            )
        }
    }

    /** Erg (#35): one row per stroke, force curve last as space-separated lbf. */
    fun ergStrokesCsv(strokes: List<dev.rowcoach.data.ErgStrokeEntity>): String = buildString {
        appendLine("stroke,elapsed_s,spm,watts,drive_length_m,drive_time_s,recovery_s,stroke_distance_m,peak_force_lbf,avg_force_lbf,work_j,force_curve_lbf")
        for (s in strokes) {
            appendLine(
                listOf(
                    (s.idx + 1).toString(), f(s.elapsedSec, 2), s.spm?.toString() ?: "", s.watts?.toString() ?: "",
                    f(s.driveLengthM, 2), f(s.driveTimeSec, 2), f(s.recoveryTimeSec, 2), f(s.strokeDistanceM, 2),
                    f(s.peakForceLbs, 1), f(s.avgForceLbs, 1), f(s.workJ, 1), s.curve.replace(",", " "),
                ).joinToString(","),
            )
        }
    }

    fun gpx(session: SessionEntity, samples: List<SampleEntity>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<gpx version="1.1" creator="RowCoach" xmlns="http://www.topografix.com/GPX/1/1">""")
        appendLine("  <trk><name>Row ${iso(session.startMs)}</name><type>rowing</type><trkseg>")
        for (s in samples) {
            if (s.lat == null || s.lon == null) continue
            appendLine("""    <trkpt lat="${f(s.lat, 7)}" lon="${f(s.lon, 7)}"><time>${iso(s.tMs)}</time></trkpt>""")
        }
        appendLine("  </trkseg></trk>")
        appendLine("</gpx>")
    }

    /**
     * TCX with cadence (spm) and through-water speed. Strava, Garmin Connect and most analysis
     * tools import this. Distance is GPS distance (what Strava expects).
     */
    fun tcx(session: SessionEntity, samples: List<SampleEntity>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine(
            """<TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2" """ +
                """xmlns:ns3="http://www.garmin.com/xmlschemas/ActivityExtension/v2">""",
        )
        appendLine("""<Activities><Activity Sport="Other">""")
        appendLine("<Id>${iso(session.startMs)}</Id>")
        appendLine("""<Lap StartTime="${iso(session.startMs)}">""")
        appendLine("<TotalTimeSeconds>${f(session.durationSec, 1)}</TotalTimeSeconds>")
        appendLine("<DistanceMeters>${f(session.distanceM, 1)}</DistanceMeters>")
        appendLine("<Calories>${session.calories ?: 0}</Calories>")
        appendLine("<Intensity>Active</Intensity><TriggerMethod>Manual</TriggerMethod>")
        appendLine("<Track>")
        for (s in samples) {
            append("<Trackpoint><Time>${iso(s.tMs)}</Time>")
            if (s.lat != null && s.lon != null) {
                append("<Position><LatitudeDegrees>${f(s.lat, 7)}</LatitudeDegrees><LongitudeDegrees>${f(s.lon, 7)}</LongitudeDegrees></Position>")
            }
            append("<DistanceMeters>${f(s.distanceM, 1)}</DistanceMeters>")
            s.heartRate?.let { append("<HeartRateBpm><Value>$it</Value></HeartRateBpm>") }
            s.spm?.let { append("<Cadence>${it.toInt().coerceIn(0, 254)}</Cadence>") }
            val speed = s.waterSpeed ?: s.groundSpeed
            append("<Extensions><ns3:TPX>")
            speed?.let { append("<ns3:Speed>${f(it)}</ns3:Speed>") }
            s.watts?.let { append("<ns3:Watts>$it</ns3:Watts>") }
            appendLine("</ns3:TPX></Extensions></Trackpoint>")
        }
        appendLine("</Track></Lap></Activity></Activities></TrainingCenterDatabase>")
    }

    /** Saves into Downloads/RowCoach (no storage permission needed on Android 10+). */
    fun saveToDownloads(ctx: Context, fileName: String, mime: String, content: String): Uri? =
        saveToDownloads(ctx, fileName, mime) { it.write(content.toByteArray()) }

    /** Copies a file (e.g. a raw capture) into Downloads/RowCoach. */
    fun copyToDownloads(ctx: Context, fileName: String, mime: String, file: java.io.File): Uri? =
        saveToDownloads(ctx, fileName, mime) { out -> file.inputStream().use { it.copyTo(out) } }

    private fun saveToDownloads(ctx: Context, fileName: String, mime: String, write: (java.io.OutputStream) -> Unit): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/RowCoach")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use(write)
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }
}
