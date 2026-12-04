package dev.rowcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import dev.rowcoach.course.CourseRecorder
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import dev.rowcoach.workout.WState
import dev.rowcoach.workout.Workout
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.RowCoachApp
import dev.rowcoach.data.AppSettings
import dev.rowcoach.data.Metric
import dev.rowcoach.physics.DriftCalibrator
import dev.rowcoach.physics.formatElapsed
import dev.rowcoach.physics.formatSplit
import dev.rowcoach.physics.splitSecondsPer500
import dev.rowcoach.service.CalState
import dev.rowcoach.service.RowLive
import kotlinx.coroutines.launch

fun metricValue(m: Metric, s: RowLive): String = when (m) {
    Metric.WATER_SPLIT -> formatSplit(splitSecondsPer500(s.waterSpeed))
    Metric.GROUND_SPLIT -> formatSplit(splitSecondsPer500(s.groundSpeed))
    Metric.SPM -> s.spm?.let { "%.0f".format(it) } ?: "--"
    Metric.WATER_SPEED -> "%.2f".format(s.waterSpeed)
    Metric.GROUND_SPEED -> "%.2f".format(s.groundSpeed)
    Metric.ELAPSED -> formatElapsed(s.elapsedSec)
    Metric.WATER_DIST -> "%.0f".format(s.waterDistanceM)
    Metric.GROUND_DIST -> "%.0f".format(s.groundDistanceM)
    Metric.DPS -> s.spm?.takeIf { it > 5 }?.let { "%.1f".format(s.waterSpeed * 60 / it) } ?: "--"
    Metric.CURRENT -> s.current?.let { "%.2f".format(it.norm) } ?: "--"
    Metric.TO_TURN -> courseProgress(s)?.takeIf { it.onCourse }?.toTurnM?.let { "%.0f".format(it) } ?: "--"
    Metric.NEXT_MARK -> courseProgress(s)?.takeIf { it.onCourse }?.toNextMarkM?.let { "%.0f".format(it) } ?: "--"
    Metric.CHAINAGE -> courseProgress(s)?.takeIf { it.onCourse }?.let { "%.0f".format(it.chainageM) } ?: "--"
    Metric.OFF_LINE -> courseProgress(s)?.takeIf { it.onCourse }?.offLineM?.let { "%.0f".format(it) } ?: "--"
}

/** Where the boat is on the active course, or null with no course or no fix yet. */
fun courseProgress(s: RowLive): dev.rowcoach.course.CourseProgress? {
    val pos = s.coursePos ?: return null
    val len = s.courseLengthM ?: return null
    return dev.rowcoach.course.CourseProgress.of(s.courseLandmarks, len, pos)
}

/**
 * Tile label; course tiles name the actual mark ("TO SPIN m", "→ BRIDGE m") and say when the
 * boat is off the course, since their values then read "--".
 */
fun metricLabel(m: Metric, s: RowLive): String {
    val p = courseProgress(s)
    return when (m) {
        Metric.TO_TURN, Metric.NEXT_MARK, Metric.CHAINAGE, Metric.OFF_LINE -> when {
            p == null -> m.label
            !p.onCourse -> m.label.substringBefore(" m") + " · OFF COURSE"
            m == Metric.TO_TURN -> p.turn?.let { "TO ${it.name.uppercase()} m" } ?: m.label
            m == Metric.NEXT_MARK -> p.nextMark?.let { "→ ${it.name.uppercase()} m" } ?: m.label
            else -> m.label
        }
        else -> m.label
    }
}

/** Everything the water screen can ask for; lets the UI be rendered with fake data. */
interface RowActions {
    fun cycleTile(i: Int)
    fun startCalibration()
    fun cancelCalibration()
    fun acceptCalibration(r: DriftCalibrator.Result)
    fun clearCurrent()
    fun startRecording()
    fun stopRecording()
    fun armWorkout(w: Workout)
    fun goWorkout(countdownSec: Int)
    fun openPiece()
    fun endPiece()
    fun skipRest()
    fun endWorkout()
    fun dismissWorkout()
    fun saveWorkout(w: Workout)
    fun deleteWorkout(w: Workout)
    fun beginCourse(mode: CourseRecorder.Mode)
    fun markBoathouse()
    fun markSpin()
    fun addCourseMark()
    fun finishCourse()
    fun cancelCourse()
    /** MARK button while a raw capture runs (#2). */
    fun markStroke() {}
}

@Composable
fun RowScreen(
    settings: AppSettings,
    startCourseMode: CourseRecorder.Mode? = null,
    onCourseModeConsumed: () -> Unit = {},
) {
    KeepScreenOn()
    val app = RowCoachApp.instance
    val ctl = app.row
    val s by ctl.state.collectAsState()
    val scope = rememberCoroutineScope()
    val actions = remember(settings) {
        object : RowActions {
            override fun cycleTile(i: Int) {
                val all = Metric.entries
                val t = settings.tiles.toMutableList()
                t[i] = all[(all.indexOf(t[i]) + 1) % all.size]
                scope.launch { app.settings.setTiles(t) }
            }
            override fun startCalibration() { ctl.startCalibration() }
            override fun cancelCalibration() { ctl.cancelCalibration() }
            override fun acceptCalibration(r: DriftCalibrator.Result) { ctl.acceptCalibration(r) }
            override fun clearCurrent() { ctl.clearCurrent() }
            override fun startRecording() { ctl.startRecording() }
            override fun stopRecording() { ctl.stopRecording() }
            override fun armWorkout(w: Workout) { ctl.armWorkout(w) }
            override fun goWorkout(countdownSec: Int) { ctl.goWorkout(countdownSec) }
            override fun openPiece() { ctl.openPiece() }
            override fun endPiece() { ctl.endPiece() }
            override fun skipRest() { ctl.skipRest() }
            override fun endWorkout() { ctl.endWorkout() }
            override fun dismissWorkout() { ctl.dismissWorkout() }
            override fun saveWorkout(w: Workout) { scope.launch { app.settings.saveWorkout(w) } }
            override fun deleteWorkout(w: Workout) { scope.launch { app.settings.deleteWorkout(w) } }
            override fun beginCourse(mode: CourseRecorder.Mode) { ctl.beginCourseRecording(mode) }
            override fun markBoathouse() { ctl.markBoathouse() }
            override fun markSpin() { ctl.markSpin() }
            override fun addCourseMark() { ctl.addCourseMark("") }
            override fun finishCourse() {
                ctl.finishCourseRecording(settings.activeCourseId ?: DEFAULT_COURSE_ID, s.courseName ?: DEFAULT_COURSE_NAME)
            }
            override fun cancelCourse() { ctl.cancelCourseRecording() }
            override fun markStroke() { ctl.markStroke() }
        }
    }
    // Opened from Settings → Course → Record: start once GPS is running.
    LaunchedEffect(startCourseMode, s.active) {
        if (startCourseMode != null && s.active && s.recorder.phase == CourseRecorder.Phase.IDLE) {
            actions.beginCourse(startCourseMode)
            onCourseModeConsumed()
        }
    }
    val ctx = LocalContext.current
    LaunchedEffect(s.courseMessage) {
        s.courseMessage?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); ctl.clearCourseMessage() }
    }
    RowScreenContent(s, settings, actions)
}

@Composable
fun RowScreenContent(s: RowLive, settings: AppSettings, actions: RowActions, initialPicker: Boolean = false, pickerInBuilder: Boolean = false) {
    fun cycle(i: Int) = actions.cycleTile(i)
    val ctl = actions
    var picker by remember { mutableStateOf(initialPicker) }
    val ws = s.workout
    val water = settings.pieceUsesWater
    Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize().padding(4.dp)) {
            StatusBar(s) { ctl.startCalibration() }
            val progress = courseProgress(s)
            if (progress != null && s.recorder.phase == CourseRecorder.Phase.IDLE) {
                CourseStrip(s.courseLandmarks, s.courseLengthM!!, progress, s.coursePos?.lane)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    s.recorder.phase != CourseRecorder.Phase.IDLE -> CourseRecordPanel(s.recorder)
                    else -> WorkoutArea(s, settings, ws, water, ::cycle)
                }
            }
            val capture = s.capture
            if (capture != null && s.recorder.phase == CourseRecorder.Phase.IDLE) CaptureBar(capture) { actions.markStroke() }
            if (s.recorder.phase != CourseRecorder.Phase.IDLE) {
                CourseRecordButtons(s.recorder, actions)
            } else Row(Modifier.fillMaxWidth()) {
                when (ws) {
                    is WState.Ready -> {
                        ChunkyButton("CANCEL", Modifier.weight(0.8f), filled = false, color = Dim) { ctl.dismissWorkout() }
                        ChunkyButton("GO IN\n10 s", Modifier.weight(1f), filled = false, color = Good) { ctl.goWorkout(10) }
                        ChunkyButton("GO", Modifier.weight(1f), color = Good) { ctl.goWorkout(0) }
                    }
                    is WState.Countdown ->
                        ChunkyButton("CANCEL", Modifier.weight(1f), filled = false, color = Dim) { ctl.endWorkout() }
                    is WState.Work -> if (ws.total == 0) {
                        ChunkyButton("STOP PIECE", Modifier.weight(1f), color = Warn) { ctl.endPiece() }
                    } else {
                        ChunkyButton("HOLD TO END\nWORKOUT", Modifier.weight(1f), filled = false, color = Warn, onLongClick = { ctl.endWorkout() }) {}
                        ChunkyButton("HOLD TO END\nPIECE", Modifier.weight(1f), filled = false, color = Accent, onLongClick = { ctl.endPiece() }) {}
                    }
                    is WState.Rest -> {
                        ChunkyButton("HOLD TO END\nWORKOUT", Modifier.weight(1f), filled = false, color = Warn, onLongClick = { ctl.endWorkout() }) {}
                        ChunkyButton("GO NOW", Modifier.weight(1f), color = Good) { ctl.skipRest() }
                    }
                    is WState.Done -> {
                        ChunkyButton("CLOSE", Modifier.weight(1f), color = Accent) { ctl.dismissWorkout() }
                        ChunkyButton("HOLD TO\nSTOP", Modifier.weight(1f), color = Warn, onLongClick = { ctl.stopRecording() }) {}
                    }
                    is WState.Idle -> if (s.recording) {
                        ChunkyButton("WORKOUTS", Modifier.weight(1f), filled = false) { picker = true }
                        ChunkyButton("PIECE", Modifier.weight(1f), color = Accent) { ctl.openPiece() }
                        ChunkyButton("HOLD TO\nSTOP", Modifier.weight(1f), color = Warn, onLongClick = { ctl.stopRecording() }) {}
                    } else {
                        ChunkyButton("DRIFT\nCALIBRATE", Modifier.weight(1f), filled = false) { ctl.startCalibration() }
                        ChunkyButton("WORKOUTS", Modifier.weight(1f), filled = false) { picker = true }
                        ChunkyButton("START", Modifier.weight(1f), color = Good) { ctl.startRecording() }
                    }
                }
            }
        }
        if (picker) {
            WorkoutPicker(
                saved = settings.savedWorkouts,
                onPick = { ctl.armWorkout(it); picker = false },
                onSave = { ctl.saveWorkout(it) },
                onDelete = { ctl.deleteWorkout(it) },
                onClose = { picker = false },
                startInBuilder = pickerInBuilder,
            )
        }
        CalibrationOverlay(s, actions)
    }
}

/** Tiles plus whichever workout panel is active (ready, countdown, piece bar, rest, results). */
@Composable
private fun WorkoutArea(s: RowLive, settings: AppSettings, ws: WState, water: Boolean, cycle: (Int) -> Unit) {
    when (ws) {
        is WState.Ready -> ReadyPanel(ws.workout)
        is WState.Countdown -> CountdownPanel(ws)
        is WState.Rest -> RestPanel(ws, water)
        is WState.Done -> DonePanel(ws, water)
        else -> Column(Modifier.fillMaxSize()) {
            if (ws is WState.Work) PieceBar(ws)
            if (ws is WState.Idle) ws.last?.let { LastPieceStrip(it, water) }
            Tiles(s, settings, Modifier.weight(1f).fillMaxWidth(), cycle)
        }
    }
}

const val DEFAULT_COURSE_ID = "castleconnell"
const val DEFAULT_COURSE_NAME = "Castleconnell – O'Briensbridge"

@Composable
private fun Tiles(s: RowLive, settings: AppSettings, modifier: Modifier, cycle: (Int) -> Unit) {
    BoxWithConstraints(modifier) {
        val landscape = maxWidth > maxHeight
        val t = settings.tiles
        if (landscape) {
            Row(Modifier.fillMaxSize()) {
                BigTile(metricLabel(t[0], s), metricValue(t[0], s), Modifier.weight(1.4f).fillMaxSize(), Accent) { cycle(0) }
                Column(Modifier.weight(1f).fillMaxSize()) {
                    for (i in 1..3) BigTile(metricLabel(t[i], s), metricValue(t[i], s), Modifier.weight(1f).fillMaxWidth()) { cycle(i) }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                BigTile(metricLabel(t[0], s), metricValue(t[0], s), Modifier.weight(1.5f).fillMaxWidth(), Accent) { cycle(0) }
                BigTile(metricLabel(t[1], s), metricValue(t[1], s), Modifier.weight(1.2f).fillMaxWidth()) { cycle(1) }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    BigTile(metricLabel(t[2], s), metricValue(t[2], s), Modifier.weight(1f).fillMaxSize()) { cycle(2) }
                    BigTile(metricLabel(t[3], s), metricValue(t[3], s), Modifier.weight(1f).fillMaxSize()) { cycle(3) }
                }
            }
        }
    }
}

/**
 * Status-bar current readout. On a course: today's along-river current with its uncertainty and
 * source; "no measurable current" when it's within the noise (the usual state on this reach
 * outside spills, per the watch history in #14).
 */
fun currentLabel(s: RowLive): String {
    val u = s.riverCurrent
    if (u != null) {
        val source = when (u.method) {
            dev.rowcoach.current.CurrentMethod.DRIFT -> "drift"
            dev.rowcoach.current.CurrentMethod.PASSES -> "passes"
            dev.rowcoach.current.CurrentMethod.GAUGE -> "gauge"
            dev.rowcoach.current.CurrentMethod.NONE -> ""
        }
        return if (kotlin.math.abs(u.u) < maxOf(0.05, 2 * u.sigma)) "No measurable current (±%.2f) · %s".format(u.sigma, source)
        else "River ↓ %.2f ± %.2f m/s · %s".format(u.u, u.sigma, source)
    }
    val c = s.current ?: return "No current set — drift to calibrate"
    return "Current %.2f m/s → %03.0f°".format(c.norm, c.bearingDeg)
}

/**
 * Gauge line: "Gauge 0.55 m · 9.1 °C · 20 min ago". Flags a level above every logged session —
 * the current model has never seen it (#16). Not a safety warning: club rules and OPW/ESB
 * notices always come first.
 */
fun gaugeLabel(s: RowLive, nowMs: Long = System.currentTimeMillis()): Pair<String, Boolean>? {
    val g = s.gauge ?: return null
    val level = g.levelM ?: return null
    val ageMin = ((nowMs - (g.levelTimeMs ?: g.fetchedMs)) / 60_000).coerceAtLeast(0)
    val age = if (ageMin < 90) "$ageMin min ago" else "%.0f h ago".format(ageMin / 60.0)
    val temp = g.tempC?.let { " · %.1f °C".format(it) } ?: ""
    val unusual = s.maxLoggedGaugeM?.let { level > it + 0.05 } ?: false
    val stale = if (g.isStale(nowMs)) " (stale)" else ""
    val note = if (unusual) " · higher than any logged session" else ""
    return "Gauge %.2f m$temp · $age$stale$note".format(level) to unusual
}

@Composable
private fun StatusBar(s: RowLive, onCurrentTap: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val acc = s.accuracyM
        val gpsColor = when {
            !s.hasFix || acc == null -> Warn
            acc <= 5f -> Good
            acc <= 12f -> Accent
            else -> Warn
        }
        Box(Modifier.size(12.dp).background(gpsColor, CircleShape))
        Text(
            if (!s.hasFix) " Waiting for GPS…" else " GPS ±%.0fm".format(acc ?: 0f),
            color = Dim, fontSize = 14.sp,
        )
        Spacer(Modifier.weight(1f))
        Text(
            currentLabel(s),
            color = if (s.current == null && s.riverCurrent == null) Warn else Dim, fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = onCurrentTap),
        )
        if (s.recording) {
            Box(Modifier.padding(start = 8.dp).size(12.dp).background(Warn, CircleShape))
        }
    }
    gaugeLabel(s)?.let { (text, unusual) ->
        Text(
            text, color = if (unusual) Warn else Dim, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp), textAlign = TextAlign.End,
        )
    }
}

/**
 * Raw capture status and the cox's MARK button (#2). The rate turns coral if the phone delivers
 * well under the 200 Hz asked for, since catch analysis needs it.
 */
fun captureLabel(c: dev.rowcoach.service.CaptureLive): String {
    val hz = c.accelHz?.let { "%.0f Hz".format(it) } ?: "starting…"
    val size = "%.1f MB".format(c.fileBytes / 1e6)
    return c.error?.let { "RAW · failed: $it" } ?: "RAW · $hz · $size"
}

@Composable
private fun CaptureBar(c: dev.rowcoach.service.CaptureLive, onMark: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        val low = c.error != null || (c.accelHz != null && c.accelHz < 190)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(captureLabel(c), color = if (low) Warn else Dim, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(if (c.marks == 0) "Tap MARK on a checked stroke" else "${c.marks} marked", color = Dim, fontSize = 14.sp)
        }
        ChunkyButton("MARK", Modifier.weight(1f), filled = false, color = Color.White, onClick = onMark)
    }
}

@Composable
private fun CalibrationOverlay(s: RowLive, ctl: RowActions) {
    val cal = s.cal
    if (cal is CalState.Idle) return
    Box(Modifier.fillMaxSize().background(Color(0xF2000000)).padding(20.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (cal) {
                is CalState.Running -> {
                    Text("DRIFT", color = Accent, fontSize = 32.sp, fontWeight = FontWeight.Black)
                    Text(
                        "Stop rowing. Sit still, blades off the water, and let the boat drift with the stream.",
                        color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center,
                    )
                    Text(
                        "%d".format((cal.totalSec - cal.elapsedSec).coerceAtLeast(0.0).toInt()),
                        color = Color.White, fontSize = 120.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    )
                    LinearProgressIndicator(
                        progress = { (cal.elapsedSec / cal.totalSec).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(10.dp), color = Accent,
                    )
                    Text("${cal.fixes} GPS fixes", color = Dim)
                    Text(
                        "Wind pushes the boat too — calibrate when it's calm, or the current will include the wind.",
                        color = Dim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    )
                    ChunkyButton("CANCEL", Modifier.fillMaxWidth(), filled = false) { ctl.cancelCalibration() }
                }
                is CalState.Done -> {
                    val r = cal.result
                    Text(if (r.ok) "CURRENT MEASURED" else "CHECK RESULT", color = if (r.ok) Good else Warn, fontSize = 28.sp, fontWeight = FontWeight.Black)
                    Text(
                        "%.2f m/s".format(r.speed),
                        color = Color.White, fontSize = 72.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    )
                    if (cal.alongRiverMps != null && cal.crossRiverMps != null) {
                        Text(
                            "Along the river: %.2f m/s %s  (±%.2f)".format(
                                kotlin.math.abs(cal.alongRiverMps), if (cal.alongRiverMps >= 0) "downstream" else "upstream", r.stdErr,
                            ),
                            color = Color.White, fontSize = 20.sp,
                        )
                        Text(
                            "Sideways (wind push): %.2f m/s — not used".format(cal.crossRiverMps),
                            color = Dim, fontSize = 16.sp,
                        )
                        Text(
                            "On the course only the along-river part is used; the app turns it with every bend.",
                            color = Dim, fontSize = 14.sp, textAlign = TextAlign.Center,
                        )
                    } else {
                        Text("flowing towards %03.0f°  (±%.2f m/s)".format(r.towardsDeg, r.stdErr), color = Color.White, fontSize = 20.sp)
                    }
                    Text("${r.samples} fixes over %.0f s".format(r.durationSec), color = Dim)
                    r.reason?.let { Text(it, color = Warn, fontSize = 18.sp, textAlign = TextAlign.Center) }
                    Row(Modifier.fillMaxWidth()) {
                        ChunkyButton("RETRY", Modifier.weight(1f), filled = false) { ctl.startCalibration() }
                        ChunkyButton(
                            if (r.ok) "USE" else "USE ANYWAY", Modifier.weight(1f),
                            color = if (r.ok) Good else Accent,
                        ) { ctl.acceptCalibration(r) }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        ChunkyButton("CANCEL", Modifier.weight(1f), filled = false, color = Dim) { ctl.cancelCalibration() }
                        if (s.current != null) {
                            ChunkyButton("CLEAR CURRENT", Modifier.weight(1f), filled = false, color = Warn) {
                                ctl.clearCurrent(); ctl.cancelCalibration()
                            }
                        }
                    }
                }
                CalState.Idle -> {}
            }
        }
    }
}
