package dev.rowcoach.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionEntity
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import dev.rowcoach.RowCoachApp
import dev.rowcoach.data.ErgStrokeEntity
import dev.rowcoach.erg.Curve
import dev.rowcoach.erg.Drive
import dev.rowcoach.erg.DriveStats
import dev.rowcoach.erg.ErgPiece
import dev.rowcoach.erg.SessionDrive
import dev.rowcoach.erg.toDrive
import dev.rowcoach.export.Exporters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.rowcoach.physics.formatElapsed
import dev.rowcoach.physics.formatSplit
import java.time.Instant
import kotlin.math.pow

/** Concept2's pace → power formula: watts = 2.80 / (s per metre)³. */
fun ergWatts(paceSecPer500: Double?): Int? =
    paceSecPer500?.takeIf { it > 0 }?.let { Math.round(2.80 / (it / 500).pow(3)).toInt() }

/** History list line for an erg session. */
fun ergHistoryLine(s: SessionEntity): String {
    val split = if (s.distanceM > 10) s.durationSec / s.distanceM * 500 else null
    return listOfNotNull(
        "Erg",
        s.ergWorkout,
        "%.0f m".format(s.distanceM),
        formatElapsed(s.durationSec),
        "${formatSplit(split)} /500",
        s.avgSpm?.let { "%.1f spm".format(it) },
        s.avgWatts?.let { "%.0f W".format(it) },
    ).joinToString(" · ") + if (s.endMs == null) " · (unfinished)" else ""
}

fun PieceEntity.toErgPiece(): ErgPiece {
    val pace = if (groundM > 10) durationSec / groundM * 500 else null
    return ErgPiece(
        index = idx, isDistance = kind == "DISTANCE", target = target, startSec = startElapsedSec,
        durationSec = durationSec, distanceM = groundM, strokes = strokes,
        avgSpm = avgSpm?.let { Math.round(it).toInt() }, watts = ergWatts(pace), heartRate = null,
    )
}

@Composable
fun ErgSessionDetail(
    s: SessionEntity,
    samples: List<SampleEntity>,
    pieces: List<PieceEntity>,
    canShare: Boolean,
    onExport: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    /** Per-stroke data (#35); loaded from the database when not given. */
    strokes: List<ErgStrokeEntity>? = null,
) {
    val ctx = LocalContext.current
    var loaded by remember(s.id) { mutableStateOf(strokes) }
    if (strokes == null) {
        LaunchedEffect(s.id) { loaded = RowCoachApp.instance.db.dao().ergStrokes(s.id) }
    }
    val drives = remember(loaded) { loaded.orEmpty().map { it.toDrive() } }
    val analysis = remember(drives) { SessionDrive.of(drives) }
    val scope = rememberCoroutineScope()
    fun exportStrokes() {
        val rows = loaded.orEmpty()
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                Exporters.saveToDownloads(ctx, Exporters.baseName(s) + "_strokes.csv", "text/csv", Exporters.ergStrokesCsv(rows))
            }
            Toast.makeText(ctx, if (uri != null) "Saved to Downloads/RowCoach" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState())) {
        SectionTitle(ergDateFmt.format(Instant.ofEpochMilli(s.startMs)))
        Text("On the erg" + (s.ergWorkout?.let { " · $it" } ?: ""), color = Color.White, fontSize = 18.sp)
        // Unfinished (app killed): fall back to the samples.
        val dist = if (s.distanceM > 0) s.distanceM else samples.lastOrNull()?.distanceM ?: 0.0
        val work = if (s.durationSec > 0) s.durationSec else samples.lastOrNull()?.elapsedSec ?: 0.0
        val wall = s.endMs?.let { (it - s.startMs) / 1000.0 }
        val split = if (dist > 10) work / dist * 500 else null
        val stats = buildList {
            add("Distance" to "%.0f m".format(dist))
            add("Work time" to formatElapsed(work))
            if (wall != null && wall - work > 30) add("Total incl. rests" to formatElapsed(wall))
            add("Avg split" to formatSplit(split))
            add("Avg power" to (s.avgWatts?.let { "%.0f W".format(it) } ?: ergWatts(split)?.let { "$it W" } ?: "--"))
            s.avgSpm?.let { add("Avg rate" to "%.1f spm".format(it)) }
            add("Strokes" to "${s.strokes}")
            s.avgHeartRate?.let { add("Avg heart rate" to "$it bpm") }
            s.calories?.let { add("Calories" to "$it") }
            s.dragFactor?.let { add("Drag factor" to "$it") }
        }
        for ((k, v) in stats) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(k, color = Dim, fontSize = 17.sp)
                Spacer(Modifier.weight(1f))
                Text(v, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (pieces.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Splits / intervals", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            ErgResultsTable(pieces.map { it.toErgPiece() })
        }

        if (analysis != null) DriveAnalysisSection(analysis, drives)

        Spacer(Modifier.height(12.dp))
        val xs = samples.map { it.elapsedSec }
        Text("Split /500", color = Dim)
        LineChart(
            xs, listOf(samples.map { sm -> sm.groundSpeed?.takeIf { it > 0.8 }?.let { 500 / it } } to Accent),
            Modifier.fillMaxWidth().height(200.dp), invertY = true, yLabel = { formatSplit(it) },
        )
        Spacer(Modifier.height(8.dp))
        Text("Power (W)", color = Dim)
        LineChart(xs, listOf(samples.map { it.watts?.toDouble() } to Color.White), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })
        Spacer(Modifier.height(8.dp))
        Text("Stroke rate", color = Dim)
        LineChart(xs, listOf(samples.map { it.spm } to Good), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })
        if (samples.any { it.heartRate != null }) {
            Spacer(Modifier.height(8.dp))
            Text("Heart rate", color = Dim)
            LineChart(xs, listOf(samples.map { it.heartRate?.toDouble() } to Warn), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })
        }

        Spacer(Modifier.height(12.dp))
        Text("Export (saved to Downloads/RowCoach)", color = Dim)
        Row(Modifier.fillMaxWidth()) {
            ChunkyButton("CSV", Modifier.weight(1f), filled = false) { onExport("csv") }
            ChunkyButton("TCX", Modifier.weight(1f), filled = false) { onExport("tcx") }
            if (drives.isNotEmpty()) ChunkyButton("STROKES", Modifier.weight(1f), filled = false) { exportStrokes() }
        }
        if (canShare) {
            ChunkyButton("SHARE LAST EXPORT", Modifier.fillMaxWidth(), filled = false, color = Color.White, onClick = onShare)
        }
        Spacer(Modifier.height(16.dp))
        ChunkyButton("DELETE SESSION", Modifier.fillMaxWidth(), filled = false, color = Warn, onClick = onDelete)
    }
}

private val ergDateFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm").withZone(java.time.ZoneId.systemDefault())

/** Session drive analysis (#35): start vs end of the session, and the drive stroke by stroke. */
@Composable
private fun DriveAnalysisSection(a: SessionDrive, drives: List<Drive>) {
    Spacer(Modifier.height(12.dp))
    DriveSummary(a)
    DriveCharts(drives)
}

/** Average curves and the start/end/all table. */
@Composable
internal fun DriveSummary(a: SessionDrive) {
    Text("Drive · ${a.all.strokes} strokes", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    val start = a.start
    val end = a.end
    val lines = listOfNotNull(
        a.all.avgCurve?.let { CurveLine(it, Dim, 3f, dashed = true) },
        start?.avgCurve?.let { CurveLine(it, Color.White.copy(alpha = 0.7f), 5f) },
        end?.avgCurve?.let { CurveLine(it, Accent, 6f) },
    )
    Text(
        if (start != null) "Average force curve: first quarter (white), last quarter (yellow), whole session (dashed)"
        else "Average force curve for the session",
        color = Dim, fontSize = 14.sp,
    )
    ForceCurveChart(lines, Modifier.fillMaxWidth().height(220.dp))
    Spacer(Modifier.height(6.dp))

    fun f(v: Double?, d: Int) = v?.let { "%.${d}f".format(it) } ?: "--"
    fun diff(x: Double?, y: Double?, d: Int) = if (x == null || y == null) "" else {
        val v = y - x
        val shown = "%.${d}f".format(kotlin.math.abs(v))
        if (shown.trim('0', '.').isEmpty()) "=" else (if (v > 0) "+" else "−") + shown
    }
    val rows: List<Triple<String, Int, (DriveStats) -> Double?>> = listOf(
        Triple("Peak force lb", 0, { it.avgPeakLbs }),
        Triple("Avg force lb", 0, { it.avgForceLbs }),
        Triple("Peak at % drive", 0, { s -> s.avgPeakPosition?.times(100) }),
        Triple("Front half %", 0, { s -> s.avgCurve?.let(Curve::frontLoad)?.times(100) }),
        Triple("Drive length m", 2, { it.avgLengthM }),
        Triple("Drive time s", 2, { it.avgDriveSec }),
        Triple("Handle speed m/s", 2, { s -> if (s.avgDriveSec > 0.1) s.avgLengthM / s.avgDriveSec else null }),
        Triple("Recovery s", 2, { s -> s.avgRecoverySec.takeIf { it > 0 } }),
        Triple("Work J", 0, { it.avgWorkJ }),
        Triple("Power W", 0, { it.avgWatts }),
        Triple("Metres / stroke", 1, { it.avgStrokeDistanceM }),
        Triple("Length spread cm", 1, { it.sdLengthM * 100 }),
        Triple("Peak spread %", 1, { s -> if (s.avgPeakLbs > 0) s.sdPeakLbs / s.avgPeakLbs * 100 else null }),
        Triple("Shape consistency %", 0, { it.shapeConsistency }),
    )
    @Composable
    fun Cells(vararg v: String, color: Color = Color.White, bold: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            val weights = if (v.size == 5) listOf(2.1f, 1f, 1f, 1f, 1f) else listOf(2.1f, 1f)
            v.forEachIndexed { i, text ->
                Text(
                    text, fontSize = 15.sp, maxLines = 1,
                    color = if (i == 0 || (v.size == 5 && i == 3)) Dim else color,
                    fontFamily = if (i == 0) FontFamily.Default else FontFamily.Monospace,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                    modifier = Modifier.weight(weights[i]),
                )
            }
        }
    }
    if (start != null && end != null) {
        Cells("", "START", "END", "Δ", "ALL", color = Dim, bold = true)
        for ((label, d, of) in rows) {
            Cells(label, f(of(start), d), f(of(end), d), diff(of(start), of(end), d), f(of(a.all), d))
        }
        Text("Start and end are the first and last quarter of the strokes.", color = Dim, fontSize = 13.sp)
    } else {
        for ((label, d, of) in rows) Cells(label, f(of(a.all), d))
    }

}

/** Peak force, drive length and peak position stroke by stroke. */
@Composable
internal fun DriveCharts(drives: List<Drive>) {
    if (drives.size >= 2) {
        val xs = drives.map { it.t }
        Spacer(Modifier.height(8.dp))
        Text("Peak force per stroke (lb)", color = Dim)
        LineChart(xs, listOf(drives.map { it.peakForceLbs } to Accent), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })
        Spacer(Modifier.height(8.dp))
        Text("Drive length per stroke (m)", color = Dim)
        LineChart(xs, listOf(drives.map { it.driveLengthM } to Color.White), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.2f".format(it) })
        Spacer(Modifier.height(8.dp))
        Text("Where the peak lands (% of drive)", color = Dim)
        LineChart(xs, listOf(drives.map { it.peakPosition?.times(100) } to Good), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })
    }
}
