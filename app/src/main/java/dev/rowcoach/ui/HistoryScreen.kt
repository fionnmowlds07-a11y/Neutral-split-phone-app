package dev.rowcoach.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.RowCoachApp
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionEntity
import dev.rowcoach.export.Exporters
import dev.rowcoach.physics.formatElapsed
import dev.rowcoach.physics.formatSplit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm").withZone(ZoneId.systemDefault())

private fun avgSplit(distance: Double?, duration: Double): Double? =
    distance?.takeIf { it > 10 }?.let { duration / it * 500 }

@Composable
fun HistoryScreen(onOpen: (Long) -> Unit) {
    val sessions by RowCoachApp.instance.db.dao().sessions().collectAsState(initial = emptyList())
    HistoryList(sessions, onOpen)
}

@Composable
fun HistoryList(sessions: List<SessionEntity>, onOpen: (Long) -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        SectionTitle("History")
        if (sessions.isEmpty()) Text("No sessions yet.", color = Dim)
        LazyColumn {
            items(sessions, key = { it.id }) { s ->
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .background(Panel, RoundedCornerShape(10.dp))
                        .clickable { onOpen(s.id) }
                        .padding(14.dp),
                ) {
                    Text(dateFmt.format(Instant.ofEpochMilli(s.startMs)), color = Accent, fontWeight = FontWeight.Bold)
                    val dist = s.waterDistanceM ?: s.distanceM
                    if (s.isErg) Text(ergHistoryLine(s), color = Color.White, fontSize = 18.sp) else Text(
                        "%.0f m · %s · %s /500%s".format(
                            dist, formatElapsed(s.durationSec), formatSplit(avgSplit(dist, s.durationSec)),
                            s.avgSpm?.let { " · %.1f spm".format(it) } ?: "",
                        ) + if (s.endMs == null) " · (unfinished)" else "",
                        color = Color.White, fontSize = 18.sp,
                    )
                }
            }
        }
    }
}

@Composable
fun SessionDetailScreen(id: Long, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val dao = RowCoachApp.instance.db.dao()
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<SessionEntity?>(null) }
    var samples by remember { mutableStateOf<List<SampleEntity>>(emptyList()) }
    var pieces by remember { mutableStateOf<List<PieceEntity>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    val captureFile = remember(id) { dev.rowcoach.service.CaptureFiles.forSession(ctx, id) }
    var captureBytes by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(id) {
        session = dao.session(id)
        samples = dao.samples(id)
        pieces = dao.pieces(id)
        captureBytes = withContext(Dispatchers.IO) { captureFile.takeIf { it.exists() }?.length() }
    }
    val s = session ?: return

    fun export(kind: String) {
        scope.launch {
            val name = Exporters.baseName(s)
            val uri = withContext(Dispatchers.IO) {
                when (kind) {
                    "csv" -> Exporters.saveToDownloads(ctx, "$name.csv", "text/csv", Exporters.samplesCsv(samples)).also {
                        if (pieces.isNotEmpty()) Exporters.saveToDownloads(ctx, "${name}_pieces.csv", "text/csv", Exporters.piecesCsv(pieces))
                    }
                    "raw" -> Exporters.copyToDownloads(ctx, "$name.rcap.gz", "application/gzip", captureFile)
                    "gpx" -> Exporters.saveToDownloads(ctx, "$name.gpx", "application/gpx+xml", Exporters.gpx(s, samples))
                    else -> Exporters.saveToDownloads(ctx, "$name.tcx", "application/vnd.garmin.tcx+xml", Exporters.tcx(s, samples))
                }
            }
            lastUri = uri
            Toast.makeText(ctx, if (uri != null) "Saved to Downloads/RowCoach" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = ctx.contentResolver.getType(uri) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share session"))
    }

    SessionDetailContent(
        s, samples, pieces,
        canShare = lastUri != null,
        rawCaptureBytes = captureBytes,
        onExport = ::export,
        onShare = { lastUri?.let(::share) },
        onDelete = { confirmDelete = true },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this session?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton({
                    scope.launch {
                        dao.delete(id)
                        withContext(Dispatchers.IO) { captureFile.delete() }
                        confirmDelete = false; onDeleted()
                    }
                }) { Text("Delete", color = Warn) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SessionDetailContent(
    s: SessionEntity,
    samples: List<SampleEntity>,
    pieces: List<PieceEntity>,
    canShare: Boolean,
    rawCaptureBytes: Long? = null,
    onExport: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    if (s.isErg) return ErgSessionDetail(s, samples, pieces, canShare, onExport, onShare, onDelete)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState())) {
        SectionTitle(dateFmt.format(Instant.ofEpochMilli(s.startMs)))
        // Unfinished sessions (app killed): derive totals from samples.
        val duration = if (s.durationSec > 0) s.durationSec else samples.lastOrNull()?.elapsedSec ?: 0.0
        val gDist = if (s.distanceM > 0) s.distanceM else samples.lastOrNull()?.distanceM ?: 0.0
        val wDist = s.waterDistanceM?.takeIf { it > 0 } ?: samples.lastOrNull()?.waterDistanceM
        val stats = buildList {
            add("Time" to formatElapsed(duration))
            wDist?.let { add("Water distance" to "%.0f m".format(it)) }
            add("GPS distance" to "%.0f m".format(gDist))
            add("Avg water split" to formatSplit(avgSplit(wDist, duration)))
            add("Avg GPS split" to formatSplit(avgSplit(gDist, duration)))
            val ru = s.riverU
            if (ru != null) {
                add("River current" to "%.2f ± %.2f m/s (%s)".format(ru, s.riverUSigma ?: 0.0, s.riverUMethod?.lowercase() ?: "?"))
            } else {
                s.currentSpeed?.let { c -> add("Current" to "%.2f m/s → %03.0f°".format(c, s.currentTowardsDeg ?: 0.0)) }
            }
            s.gaugeLevelM?.let { l ->
                add("River gauge" to "%.2f m".format(l) + (s.gaugeTempC?.let { " · %.1f °C".format(it) } ?: ""))
            }
            add("Strokes" to "${s.strokes}")
            s.avgSpm?.let { add("Avg rate" to "%.1f spm".format(it)) }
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
            val names = pieces.mapNotNull { it.workoutName }.distinct()
            Text(if (names.isEmpty()) "Pieces" else "Pieces · " + names.joinToString(", "), color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            ResultsTable(
                pieces.mapIndexed { i, p ->
                    // Completed distance pieces show their target; anything cut short shows what was covered.
                    val hitTarget = p.kind == "DISTANCE" &&
                        (kotlin.math.abs(p.groundM - p.target) < 2 || kotlin.math.abs(p.waterM - p.target) < 2)
                    PieceRow(i, if (hitTarget) p.target else p.groundM, p.durationSec, p.waterM, p.groundM, p.strokes)
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        val xs = samples.map { it.elapsedSec }
        Text("Split /500 — water (yellow) vs GPS (grey)", color = Dim)
        fun sp(v: Double?) = v?.takeIf { it > 0.8 }?.let { 500 / it }
        LineChart(
            xs,
            listOf(samples.map { sp(it.groundSpeed) } to Dim, samples.map { sp(it.waterSpeed) } to Accent),
            Modifier.fillMaxWidth().height(200.dp), invertY = true, yLabel = { formatSplit(it) },
        )
        Spacer(Modifier.height(8.dp))
        Text("Stroke rate", color = Dim)
        LineChart(xs, listOf(samples.map { it.spm } to Good), Modifier.fillMaxWidth().height(140.dp), yLabel = { "%.0f".format(it) })

        Spacer(Modifier.height(12.dp))
        Text("Export (saved to Downloads/RowCoach)", color = Dim)
        Row(Modifier.fillMaxWidth()) {
            ChunkyButton("CSV", Modifier.weight(1f), filled = false) { onExport("csv") }
            ChunkyButton("GPX", Modifier.weight(1f), filled = false) { onExport("gpx") }
            ChunkyButton("TCX", Modifier.weight(1f), filled = false) { onExport("tcx") }
        }
        if (rawCaptureBytes != null) {
            ChunkyButton(
                "RAW SENSORS (%.1f MB)".format(rawCaptureBytes / 1e6), Modifier.fillMaxWidth(), filled = false, color = Dim,
            ) { onExport("raw") }
        }
        if (canShare) {
            ChunkyButton("SHARE LAST EXPORT", Modifier.fillMaxWidth(), filled = false, color = Color.White, onClick = onShare)
        }
        Spacer(Modifier.height(16.dp))
        ChunkyButton("DELETE SESSION", Modifier.fillMaxWidth(), filled = false, color = Warn, onClick = onDelete)
    }
}
