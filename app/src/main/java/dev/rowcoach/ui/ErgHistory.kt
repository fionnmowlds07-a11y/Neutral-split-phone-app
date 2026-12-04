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
import dev.rowcoach.erg.ErgPiece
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
) {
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
        }
        if (canShare) {
            ChunkyButton("SHARE LAST EXPORT", Modifier.fillMaxWidth(), filled = false, color = Color.White, onClick = onShare)
        }
        Spacer(Modifier.height(16.dp))
        ChunkyButton("DELETE SESSION", Modifier.fillMaxWidth(), filled = false, color = Warn, onClick = onDelete)
    }
}

private val ergDateFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm").withZone(java.time.ZoneId.systemDefault())
