package dev.rowcoach.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.RowCoachApp
import dev.rowcoach.data.AppSettings
import dev.rowcoach.course.CourseRecorder
import dev.rowcoach.course.CourseGpx
import dev.rowcoach.course.Course
import dev.rowcoach.export.Exporters
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(s: AppSettings, onRecordCourse: (CourseRecorder.Mode) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val sliderColors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        SectionTitle("Settings")
        CourseSettingsBlock(s, onRecordCourse)

        Text("Drift calibration length: ${s.driftSeconds} s", color = Color.White, fontSize = 18.sp)
        Text("Longer = more accurate current, but you sit still longer. 30 s is a good default.", color = Dim, fontSize = 14.sp)
        Slider(
            value = s.driftSeconds.toFloat(), valueRange = 15f..60f, steps = 8, colors = sliderColors,
            onValueChange = { v ->
                val sec = ((v / 5).roundToInt() * 5)
                scope.launch { RowCoachApp.instance.settings.setDrift(sec) }
            },
        )

        Text("Speed smoothing: %.1f s".format(s.smoothingSec), color = Color.White, fontSize = 18.sp)
        Text("Higher = steadier split, slower to react. 2–4 s suits most rowing.", color = Dim, fontSize = 14.sp)
        Slider(
            value = s.smoothingSec.toFloat(), valueRange = 0.5f..8f, colors = sliderColors,
            onValueChange = { v ->
                val sec = (v * 2).roundToInt() / 2.0
                scope.launch { RowCoachApp.instance.settings.setSmoothing(sec) }
            },
        )

        Text("Piece distance measured", color = Color.White, fontSize = 18.sp)
        Text(
            "Over the ground matches a buoyed course (a 500 m piece ends at the 500 m marker). " +
                "Through the water gives equal work up- and down-stream.",
            color = Dim, fontSize = 14.sp,
        )
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            ChunkyButton("OVER GROUND", Modifier.weight(1f), filled = !s.pieceUsesWater) {
                scope.launch { RowCoachApp.instance.settings.setPieceUsesWater(false) }
            }
            ChunkyButton("THROUGH WATER", Modifier.weight(1f), filled = s.pieceUsesWater) {
                scope.launch { RowCoachApp.instance.settings.setPieceUsesWater(true) }
            }
        }

        Text("Beeps", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
        Text("3-2-1 and GO at the end of rests and countdowns, double beep at the end of each piece. Uses alarm volume.", color = Dim, fontSize = 14.sp)
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            ChunkyButton("ON", Modifier.weight(1f), filled = s.beeps) { scope.launch { RowCoachApp.instance.settings.setBeeps(true) } }
            ChunkyButton("OFF", Modifier.weight(1f), filled = !s.beeps) { scope.launch { RowCoachApp.instance.settings.setBeeps(false) } }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))

        Text("River gauge", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
        Text(
            "Fetches the OPW gauge at Castleconnell (level and water temperature) while you're on the water, " +
                "to log river conditions with each session and, once enough sessions are logged, predict the current. " +
                "Only public data is downloaded; nothing about you is sent.",
            color = Dim, fontSize = 14.sp,
        )
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            ChunkyButton("ON", Modifier.weight(1f), filled = s.fetchGauge) { scope.launch { RowCoachApp.instance.settings.setFetchGauge(true) } }
            ChunkyButton("OFF", Modifier.weight(1f), filled = !s.fetchGauge) { scope.launch { RowCoachApp.instance.settings.setFetchGauge(false) } }
        }
        Text(dev.rowcoach.gauge.Opw.ATTRIBUTION, color = Dim, fontSize = 12.sp)
        androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))

        Text("Developer: record raw sensors", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
        Text(
            "Saves the accelerometer, gyroscope and orientation at 200 Hz, plus every GPS fix, while a session records. " +
                "Used to tune catch analysis on a computer. Tens of MB per hour (the size shows while recording); export it from the session in History. " +
                "Adds a MARK button to the water screen: tap it when a stroke feels checked.",
            color = Dim, fontSize = 14.sp,
        )
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
            ChunkyButton("ON", Modifier.weight(1f), filled = s.recordRawSensors) { scope.launch { RowCoachApp.instance.settings.setRecordRawSensors(true) } }
            ChunkyButton("OFF", Modifier.weight(1f), filled = !s.recordRawSensors) { scope.launch { RowCoachApp.instance.settings.setRecordRawSensors(false) } }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))

        ChunkyButton("RESET DISPLAY LAYOUT", Modifier.fillMaxWidth(), filled = false) {
            scope.launch { RowCoachApp.instance.settings.setTiles(AppSettings.DEFAULT_TILES) }
        }

        SectionTitle("Tips")
        val tips = listOf(
            "Mount the phone firmly (rigger or footplate mount). Stroke rate comes from the boat's surge, so a loose phone gives noisy rates.",
            "Drift-calibrate at the start of each outing, and again if you move to a different stretch of river. Sit still with blades off the water.",
            "Tap any tile on the water screen to change what it shows.",
            "Workouts: pick a preset or build your own (e.g. 6 × 500 m / 2:00 rest). Rests count down and the next piece starts itself; set rest to 0 for an open rest.",
            "Just Row: once recording, tap PIECE to start a piece and STOP PIECE to end it. The last piece's result stays on screen.",
            "Tap the current readout at the top to re-calibrate mid-session.",
            "GPS split = speed over the ground. Water split = speed through the water, with the current removed — compare that one across up- and down-stream pieces.",
            "All data stays on this phone. Exports go to Downloads/RowCoach.",
        )
        for (t in tips) Text("• $t", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(vertical = 4.dp))
    }
}

/** Loads courses from the repository and wires CourseSection's actions. */
@Composable
private fun CourseSettingsBlock(s: AppSettings, onRecordCourse: (CourseRecorder.Mode) -> Unit) {
    val app = RowCoachApp.instance
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val all = remember(refresh, s.activeCourseId) { app.courses.list() }
    val course = all.firstOrNull { it.id == s.activeCourseId }

    fun saveAndActivate(c: Course) {
        val saved = app.courses.save(c)
        scope.launch { app.settings.setActiveCourse(saved.id) }
        refresh++
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            // A course file built elsewhere (e.g. from watch history) keeps its landmarks; a GPX of an
            // outing is turned into a course here.
            if (text.trimStart().startsWith("{")) Course.fromJson(text)
            else CourseGpx.importCourse(text, s.activeCourseId ?: DEFAULT_COURSE_ID, course?.name ?: DEFAULT_COURSE_NAME)
        }.onSuccess {
            saveAndActivate(it)
            Toast.makeText(ctx, "Imported course: %.0f m".format(it.lengthM), Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(ctx, "Couldn't import: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    CourseSection(
        course = course,
        allCourses = all,
        onRecord = onRecordCourse,
        onImportGpx = { importer.launch(arrayOf("application/gpx+xml", "application/json", "application/octet-stream", "text/xml", "*/*")) },
        onExportGpx = { c ->
            val uri = Exporters.saveToDownloads(ctx, "course_${c.id}_v${c.version}.gpx", "application/gpx+xml", CourseGpx.export(c))
            Toast.makeText(ctx, if (uri != null) "Saved to Downloads/RowCoach" else "Export failed", Toast.LENGTH_SHORT).show()
        },
        onSelect = { c -> scope.launch { app.settings.setActiveCourse(c?.id) } },
        onRenameLandmark = { c, lm, name ->
            saveAndActivate(c.copy(landmarks = c.landmarks.map { if (it == lm) it.copy(name = name) else it }))
        },
        onRemoveLandmark = { c, lm -> saveAndActivate(c.copy(landmarks = c.landmarks - lm)) },
    )
}
