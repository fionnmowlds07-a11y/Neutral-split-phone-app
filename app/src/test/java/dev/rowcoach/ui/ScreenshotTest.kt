package dev.rowcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import dev.rowcoach.data.AppSettings
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionEntity
import dev.rowcoach.physics.DriftCalibrator
import dev.rowcoach.physics.Vec2
import dev.rowcoach.service.CalState
import dev.rowcoach.service.RowLive
import dev.rowcoach.workout.Block
import dev.rowcoach.workout.Interval
import dev.rowcoach.workout.PieceKind
import dev.rowcoach.workout.PieceResult
import dev.rowcoach.workout.WState
import dev.rowcoach.workout.Workout
import org.junit.Rule
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Renders each screen with realistic fake data at Pixel 8 Pro resolution. */
class ScreenshotTest {
    private val pixel8Pro = DeviceConfig.PIXEL_6_PRO.copy(
        screenWidth = 1344, screenHeight = 2992, xdpi = 489, ydpi = 489,
        density = Density.XXHIGH, softButtons = false,
    )

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = pixel8Pro, theme = "android:Theme.Material.NoActionBar")

    private val noop = object : RowActions {
        override fun cycleTile(i: Int) {}
        override fun startCalibration() {}
        override fun cancelCalibration() {}
        override fun acceptCalibration(r: DriftCalibrator.Result) {}
        override fun clearCurrent() {}
        override fun startRecording() {}
        override fun stopRecording() {}
        override fun armWorkout(w: Workout) {}
        override fun goWorkout(countdownSec: Int) {}
        override fun openPiece() {}
        override fun endPiece() {}
        override fun skipRest() {}
        override fun endWorkout() {}
        override fun dismissWorkout() {}
        override fun saveWorkout(w: Workout) {}
        override fun deleteWorkout(w: Workout) {}
        override fun beginCourse(mode: dev.rowcoach.course.CourseRecorder.Mode) {}
        override fun markBoathouse() {}
        override fun markSpin() {}
        override fun addCourseMark() {}
        override fun finishCourse() {}
        override fun cancelCourse() {}
    }

    // Rowing upstream at ~2:00/500 through the water against a 0.42 m/s current.
    private val current = Vec2.fromSpeedBearing(0.42, 118.0)
    private val rowing = RowLive(
        active = true, hasFix = true, accuracyM = 3f,
        groundSpeed = 3.75, waterSpeed = 4.17, spm = 24.0,
        groundDistanceM = 2387.0, waterDistanceM = 2652.0, strokes = 152.0,
        elapsedSec = 634.0, recording = true, current = current, currentStdErr = 0.04,
    )

    private fun frame(content: @Composable () -> Unit) = paparazzi.snapshot {
        RowCoachTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { content() } }
    }

    @Test fun home() = frame { HomeScreen({}, {}, {}, {}) }

    @Test fun waterRowing() = frame { RowScreenContent(rowing, AppSettings(), noop) }

    @Test fun waterAltTiles() = frame {
        RowScreenContent(
            rowing,
            AppSettings(tiles = listOf(dev.rowcoach.data.Metric.WATER_SPLIT, dev.rowcoach.data.Metric.GROUND_SPLIT, dev.rowcoach.data.Metric.SPM, dev.rowcoach.data.Metric.DPS)),
            noop,
        )
    }

    @Test fun waterLandscape() {
        paparazzi.unsafeUpdateConfig(
            pixel8Pro.copy(screenWidth = 2992, screenHeight = 1344, orientation = ScreenOrientation.LANDSCAPE),
        )
        frame { RowScreenContent(rowing, AppSettings(), noop) }
    }

    @Test fun waterWaitingForStart() = frame {
        RowScreenContent(
            RowLive(active = true, hasFix = true, accuracyM = 4f, groundSpeed = 0.4, waterSpeed = 0.4),
            AppSettings(), noop,
        )
    }

    @Test fun driftRunning() = frame {
        RowScreenContent(rowing.copy(recording = false, spm = null, current = null, cal = CalState.Running(12.4, 30, 13)), AppSettings(), noop)
    }

    @Test fun driftResult() = frame {
        val r = DriftCalibrator.Result(current, 0.04, 31, 30.0, ok = true, reason = null)
        RowScreenContent(rowing.copy(recording = false, cal = CalState.Done(r)), AppSettings(), noop)
    }

    @Test fun driftResultOnCourse() = frame {
        val r = DriftCalibrator.Result(Vec2(0.12, -0.38), 0.04, 31, 30.0, ok = true, reason = null)
        RowScreenContent(rowing.copy(recording = false, cal = CalState.Done(r, alongRiverMps = 0.38, crossRiverMps = 0.12)), AppSettings(), noop)
    }

    @Test fun riverCurrentMeasured() = frame {
        val u = dev.rowcoach.current.UEstimate(0.42, 0.05, dev.rowcoach.current.CurrentMethod.PASSES)
        RowScreenContent(rowing.copy(riverCurrent = u), AppSettings(), noop)
    }

    @Test fun riverCurrentSlack() = frame {
        val u = dev.rowcoach.current.UEstimate(0.03, 0.06, dev.rowcoach.current.CurrentMethod.PASSES)
        RowScreenContent(rowing.copy(riverCurrent = u, gauge = gaugeNow(0.547, 9.1), maxLoggedGaugeM = 0.69), AppSettings(), noop)
    }

    /** A reading taken 20 min ago (labels show age relative to the real clock). */
    private fun gaugeNow(level: Double, temp: Double): dev.rowcoach.gauge.GaugeState {
        val t = System.currentTimeMillis() - 20 * 60_000L
        return dev.rowcoach.gauge.GaugeState("25343", level, t, temp, t, t)
    }

    @Test fun gaugeHighWater() = frame {
        val u = dev.rowcoach.current.UEstimate(0.62, 0.08, dev.rowcoach.current.CurrentMethod.DRIFT)
        RowScreenContent(rowing.copy(riverCurrent = u, gauge = gaugeNow(1.12, 7.4), maxLoggedGaugeM = 0.69), AppSettings(), noop)
    }

    private val start = 1764518400000L // 30 Nov 2025 16:00Z

    @Test fun history() = frame {
        HistoryList(
            listOf(
                SessionEntity(3, start, start + 2_700_000, 2580.0, 9640.0, 10_480.0, 1032, 24.0, 0.42, 118.0),
                SessionEntity(2, start - 2 * 86_400_000, start, 1820.0, 6210.0, 6890.0, 610, 20.1, 0.35, 121.0),
                SessionEntity(1, start - 4 * 86_400_000, start, 3010.0, 11020.0, 11_350.0, 1110, 22.1, 0.12, 300.0),
            ),
        ) {}
    }

    private val sixBy500 = Workout("6 × 500 m", listOf(Block(6, PieceKind.DISTANCE, 500.0, 120)))
    private val iv500 = Interval(PieceKind.DISTANCE, 500.0, 120)
    private val results = listOf(
        PieceResult(0, iv500, 0.0, 118.6, 500.0, 531.0, 61.7),
        PieceResult(1, iv500, 0.0, 109.9, 500.0, 469.0, 58.6),
        PieceResult(2, iv500, 0.0, 117.8, 500.0, 532.0, 62.4),
        PieceResult(3, iv500, 0.0, 108.7, 500.0, 468.0, 59.1),
        PieceResult(4, iv500, 0.0, 116.2, 500.0, 531.0, 63.9),
        PieceResult(5, iv500, 0.0, 106.4, 500.0, 469.0, 61.3),
    )
    private val pieces = results.mapIndexed { i, r ->
        PieceEntity(0, 3, i, "6 × 500 m", "DISTANCE", 500.0, i * 240.0, r.durationSec, r.groundM, r.waterM, r.strokes)
    }

    @Test fun workoutPicker() = frame {
        RowScreenContent(rowing.copy(recording = false), AppSettings(savedWorkouts = listOf(Workout("Tuesday pyramid", listOf(Block(1, PieceKind.DISTANCE, 250.0, 60), Block(1, PieceKind.DISTANCE, 500.0, 90), Block(1, PieceKind.DISTANCE, 750.0, 120))))), noop, initialPicker = true)
    }

    @Test fun workoutBuilder() = frame {
        RowScreenContent(rowing.copy(recording = false), AppSettings(), noop, initialPicker = true, pickerInBuilder = true)
    }

    @Test fun workoutReady() = frame {
        RowScreenContent(rowing.copy(recording = false, spm = null, workout = WState.Ready(sixBy500)), AppSettings(), noop)
    }

    @Test fun workoutCountdown() = frame {
        RowScreenContent(rowing.copy(workout = WState.Countdown(sixBy500, 6.4)), AppSettings(), noop)
    }

    @Test fun workoutPiece() = frame {
        val w = WState.Work(sixBy500, 2, 6, iv500, 47.3, 213.0, 226.0, 18.9, 287.0, 0.426, false)
        RowScreenContent(rowing.copy(spm = 31.0, workout = w), AppSettings(), noop)
    }

    @Test fun workoutPieceLandscape() {
        paparazzi.unsafeUpdateConfig(
            pixel8Pro.copy(screenWidth = 2992, screenHeight = 1344, orientation = ScreenOrientation.LANDSCAPE),
        )
        val w = WState.Work(sixBy500, 2, 6, iv500, 47.3, 213.0, 226.0, 18.9, 287.0, 0.426, false)
        frame { RowScreenContent(rowing.copy(spm = 31.0, workout = w), AppSettings(), noop) }
    }

    @Test fun workoutRest() = frame {
        RowScreenContent(rowing.copy(spm = 18.0, workout = WState.Rest(sixBy500, 3, iv500, 84.2, results[2])), AppSettings(), noop)
    }

    @Test fun workoutDone() = frame {
        RowScreenContent(rowing.copy(spm = 16.0, workout = WState.Done(sixBy500, results)), AppSettings(), noop)
    }

    @Test fun justRowPiece() = frame {
        val last = PieceResult(1, Interval(PieceKind.OPEN, 0.0, 0), 0.0, 154.2, 612.0, 648.0, 79.0)
        RowScreenContent(rowing.copy(workout = WState.Idle(last, 2)), AppSettings(), noop)
    }

    private val castleMarks = listOf(
        dev.rowcoach.course.Landmark("Boathouse", 0.0, dev.rowcoach.course.LandmarkKind.BOATHOUSE),
        dev.rowcoach.course.Landmark("Bridge", 1200.0, dev.rowcoach.course.LandmarkKind.MARK),
        dev.rowcoach.course.Landmark("Head finish", 2500.0, dev.rowcoach.course.LandmarkKind.FINISH),
        dev.rowcoach.course.Landmark("Spin", 3108.2, dev.rowcoach.course.LandmarkKind.SPIN),
    )
    private fun onCourse(
        s: Double, h: dev.rowcoach.course.Heading, lane: dev.rowcoach.course.Lane?, off: Double = 4.0, on: Boolean = true,
    ) = rowing.copy(
        courseName = "Castleconnell – O'Briensbridge", courseLengthM = 3108.2, courseLandmarks = castleMarks,
        coursePos = dev.rowcoach.course.CoursePosition(0.0, s, s, 0.0, heading = h, lane = lane, offLaneM = off, onCourse = on),
    )
    private val courseTiles = AppSettings(
        tiles = listOf(dev.rowcoach.data.Metric.WATER_SPLIT, dev.rowcoach.data.Metric.SPM, dev.rowcoach.data.Metric.TO_TURN, dev.rowcoach.data.Metric.NEXT_MARK),
    )

    @Test fun courseStripUpLane() = frame {
        RowScreenContent(onCourse(1640.0, dev.rowcoach.course.Heading.UP, dev.rowcoach.course.Lane.UP), courseTiles, noop)
    }

    @Test fun courseStripDownLane() = frame {
        RowScreenContent(onCourse(960.0, dev.rowcoach.course.Heading.DOWN, dev.rowcoach.course.Lane.DOWN), courseTiles, noop)
    }

    @Test fun courseStripNearSpin() = frame {
        RowScreenContent(
            onCourse(3050.0, dev.rowcoach.course.Heading.UP, dev.rowcoach.course.Lane.UP, off = 11.0),
            courseTiles.copy(tiles = listOf(dev.rowcoach.data.Metric.WATER_SPLIT, dev.rowcoach.data.Metric.TO_TURN, dev.rowcoach.data.Metric.CHAINAGE, dev.rowcoach.data.Metric.OFF_LINE)),
            noop,
        )
    }

    @Test fun courseStripOffCourse() = frame {
        RowScreenContent(onCourse(700.0, dev.rowcoach.course.Heading.UP, null, off = 80.0, on = false), courseTiles, noop)
    }

    @Test fun courseStripLandscape() {
        paparazzi.unsafeUpdateConfig(
            pixel8Pro.copy(screenWidth = 2992, screenHeight = 1344, orientation = ScreenOrientation.LANDSCAPE),
        )
        frame { RowScreenContent(onCourse(1640.0, dev.rowcoach.course.Heading.UP, dev.rowcoach.course.Lane.UP), courseTiles, noop) }
    }

    @Test fun rawCaptureMarking() = frame {
        val piece = WState.Work(null, 0, 0, Interval(PieceKind.OPEN, 0.0, 0), 71.3, 287.0, 301.0, 30.0, null, null, false)
        RowScreenContent(
            rowing.copy(workout = piece, capture = dev.rowcoach.service.CaptureLive(accelHz = 199.7, marks = 3, fileBytes = 6_800_000)),
            AppSettings(), noop,
        )
    }

    @Test fun courseRecordUp() = frame {
        val r = dev.rowcoach.course.CourseRecorder.State(
            phase = dev.rowcoach.course.CourseRecorder.Phase.UP, upFixes = 410, upLengthM = 1642.0,
            marks = listOf("Mark 1", "Mark 2"), lastAccuracyM = 3.0,
        )
        RowScreenContent(rowing.copy(recording = false, recorder = r), AppSettings(), noop)
    }

    @Test fun courseRecordBoathouse() = frame {
        val r = dev.rowcoach.course.CourseRecorder.State(phase = dev.rowcoach.course.CourseRecorder.Phase.AT_BOATHOUSE, lastAccuracyM = 4.0)
        RowScreenContent(rowing.copy(recording = false, spm = null, recorder = r), AppSettings(), noop)
    }

    private fun sampleCourse(): dev.rowcoach.course.Course {
        // A gently bending ~3.4 km river, lanes 18 m either side of the middle.
        fun centre(y: Double) = 220 * kotlin.math.sin(y / 3400 * 2.4) - 60 * kotlin.math.sin(y / 700)
        val ys = (0..340).map { it * 10.0 }
        val up = dev.rowcoach.course.Geo.line(*ys.map { (centre(it) + 18) to it }.toTypedArray())
        val down = dev.rowcoach.course.Geo.line(*ys.reversed().map { (centre(it) - 18) to it }.toTypedArray())
        val draft = dev.rowcoach.course.Course(DEFAULT_COURSE_ID, DEFAULT_COURSE_NAME, version = 2, upLane = up, downLane = down)
        return draft.copy(
            landmarks = listOf(
                dev.rowcoach.course.Landmark("Boathouse", 0.0, dev.rowcoach.course.LandmarkKind.BOATHOUSE),
                dev.rowcoach.course.Landmark("Head start", 400.0, dev.rowcoach.course.LandmarkKind.START),
                dev.rowcoach.course.Landmark("Mark 2", 1900.0, dev.rowcoach.course.LandmarkKind.MARK),
                dev.rowcoach.course.Landmark("Spin", draft.lengthM, dev.rowcoach.course.LandmarkKind.SPIN),
            ),
        )
    }

    @Test fun courseSettings() = frame {
        val c = sampleCourse()
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
            CourseSection(c, listOf(c), {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> })
        }
    }

    @Test fun courseSettingsCastleconnell() = frame {
        val f = listOf("src/main/assets/courses/castleconnell.json", "app/src/main/assets/courses/castleconnell.json")
            .map { java.io.File(it) }.first { it.exists() }
        val c = dev.rowcoach.course.Course.fromJson(f.readText())
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
            CourseSection(c, listOf(c), {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> })
        }
    }

    @Test fun courseSettingsEmpty() = frame {
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
            CourseSection(null, emptyList(), {}, {}, {}, {}, { _, _, _ -> }, { _, _ -> })
        }
    }

    @Test fun sessionDetail() = frame {
        // 2 × 1500 m pieces, upstream then downstream, with a paddle between.
        val samples = (0..900).map { t ->
            val piece = when { t < 360 -> 1; t in 420..780 -> 2; else -> 0 }
            val water = if (piece == 0) 2.4 else 4.15 + 0.08 * sin(t / 9.0 * PI)
            val ground = when (piece) { 1 -> water - 0.42; 2 -> water + 0.42; else -> water + 0.1 }
            val spm = if (piece == 0) 18.0 else 26.0 + sin(t / 30.0)
            SampleEntity(sessionId = 3, tMs = start + t * 1000L, elapsedSec = t.toDouble(), groundSpeed = ground, waterSpeed = water, spm = spm)
        }
        SessionDetailContent(
            SessionEntity(3, start, start + 900_000, 900.0, 3510.0, 3530.0, 360, 23.9, 0.42, 118.0),
            samples, pieces, canShare = true, rawCaptureBytes = 41_300_000, onExport = {}, onShare = {}, onDelete = {},
        )
    }
}
