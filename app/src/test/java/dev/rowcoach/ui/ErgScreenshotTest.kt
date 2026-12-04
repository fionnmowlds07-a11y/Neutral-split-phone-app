package dev.rowcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import dev.rowcoach.data.PieceEntity
import dev.rowcoach.data.SampleEntity
import dev.rowcoach.data.SessionEntity
import dev.rowcoach.erg.Drive
import dev.rowcoach.erg.DriveLive
import dev.rowcoach.erg.DriveStats
import dev.rowcoach.erg.DurationType
import dev.rowcoach.erg.hump
import dev.rowcoach.erg.toDrive
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import dev.rowcoach.erg.ErgLive
import dev.rowcoach.erg.ErgPiece
import dev.rowcoach.erg.ErgUi
import dev.rowcoach.erg.FoundPm5
import dev.rowcoach.erg.Link
import dev.rowcoach.erg.WorkoutState
import org.junit.Rule
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The erg screens (#28) with fake PM5 data, at Pixel 8 Pro resolution. */
class ErgScreenshotTest {
    private val pixel8Pro = DeviceConfig.PIXEL_6_PRO.copy(
        screenWidth = 1344, screenHeight = 2992, xdpi = 489, ydpi = 489,
        density = Density.XXHIGH, softButtons = false,
    )

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = pixel8Pro, theme = "android:Theme.Material.NoActionBar")

    private val noop = object : ErgActions {
        override fun connect(pm5: FoundPm5) {}
        override fun rescan() {}
        override fun disconnect() {}
        override fun endSession() {}
    }

    private fun frame(content: @Composable () -> Unit) = paparazzi.snapshot {
        RowCoachTheme { Box(Modifier.fillMaxSize().background(Color.Black)) { content() } }
    }

    private val start = 1_764_590_400_000L

    // Mid-2k: 1240 m in, 1:48 pace at 31 spm.
    private val twoK = ErgLive(
        recording = true, state = WorkoutState.WORKING, workoutType = 3, workoutName = "2000 m",
        elapsedSec = 270.4, distanceM = 1240.0, sessionDistanceM = 1240.0, sessionSec = 271.0,
        paceSec = 108.2, avgPaceSec = 109.0, speedMps = 4.62, spm = 31, heartRate = 178, watts = 276, avgWatts = 270,
        calories = 71, dragFactor = 118, driveLengthM = 1.46, driveTimeSec = 0.72, recoveryTimeSec = 1.21,
        peakForceLbs = 243.0, strokeCount = 139, workoutDuration = 2000.0, durationType = DurationType.DISTANCE,
    )
    private val connected = ErgUi(link = Link.CONNECTED, deviceName = "PM5 430123456", live = twoK)

    private val intervals = listOf(
        ErgPiece(0, true, 500.0, 0.0, 98.4, 500.0, 49.2, 30, 368, 171),
        ErgPiece(1, true, 500.0, 158.0, 97.9, 500.0, 50.6, 31, 374, 176),
        ErgPiece(2, true, 500.0, 316.0, 99.1, 500.0, 49.6, 30, 361, 178),
    )

    @Test fun ergRowing() = frame { ErgScreenContent(connected, noop) }

    @Test fun ergLandscape() {
        paparazzi.unsafeUpdateConfig(
            pixel8Pro.copy(screenWidth = 2992, screenHeight = 1344, orientation = ScreenOrientation.LANDSCAPE),
        )
        frame { ErgScreenContent(connected, noop) }
    }

    @Test fun ergRest() = frame {
        ErgScreenContent(
            connected.copy(
                live = twoK.copy(
                    state = WorkoutState.RESTING, workoutType = 7, workoutName = "500 m intervals", intervalCount = 3,
                    restSec = 42.0, pieces = intervals, spm = null, watts = null, paceSec = null,
                ),
            ),
            noop,
        )
    }

    @Test fun ergDone() = frame {
        ErgScreenContent(
            connected.copy(
                live = twoK.copy(
                    recording = false, state = WorkoutState.ENDED, workoutType = 7, workoutName = "500 m intervals",
                    pieces = intervals, spm = null, watts = null, paceSec = null,
                ),
            ),
            noop,
        )
    }

    @Test fun ergConnect() = frame {
        ErgScreenContent(
            ErgUi(
                link = Link.SCANNING,
                found = listOf(FoundPm5("00:11", "PM5 430123456", -55), FoundPm5("00:12", "PM5 430998877", -84)),
            ),
            noop,
        )
    }

    @Test fun ergHistory() = frame {
        HistoryList(
            listOf(
                SessionEntity(
                    4, start, start + 600_000, 412.6, 2000.0, null, 205, 29.8,
                    kind = SessionEntity.KIND_ERG, ergWorkout = "2000 m", avgWatts = 312.0,
                ),
                SessionEntity(3, start - 86_400_000, start, 2580.0, 9640.0, 10_480.0, 1032, 24.0, 0.42, 118.0),
            ),
        ) {}
    }

    @Test fun ergSessionDetail() = frame {
        val samples = (0..412).map { t ->
            val speed = 4.85 + 0.12 * sin(t / 20.0 * PI)
            SampleEntity(
                sessionId = 4, tMs = start + t * 1000L, elapsedSec = t.toDouble(), groundSpeed = speed,
                spm = 30.0 + sin(t / 40.0), distanceM = t * 4.85, watts = (2.8 * speed * speed * speed).toInt(),
                heartRate = (150 + t / 12).coerceAtMost(184),
            )
        }
        val pieces = (0..3).map { i ->
            PieceEntity(sessionId = 4, idx = i, workoutName = "2000 m", kind = "DISTANCE", target = 500.0,
                startElapsedSec = i * 103.0, durationSec = listOf(101.9, 104.2, 104.6, 101.9)[i],
                groundM = 500.0, waterM = 500.0, strokes = 51.0)
        }
        ErgSessionDetail(twoKSession, samples, pieces, canShare = false, onExport = {}, onShare = {}, onDelete = {}, strokes = twoKStrokes)
    }

    @Test fun ergHistoryDriveSummary() = frame {
        androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) {
            DriveSummary(dev.rowcoach.erg.SessionDrive.of(twoKStrokes.map { it.toDrive() })!!)
        }
    }

    @Test fun ergHistoryDriveCharts() = frame {
        androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) { DriveCharts(twoKStrokes.map { it.toDrive() }) }
    }

    private val twoKSession = SessionEntity(
        4, start, start + 413_000, 412.6, 2000.0, null, 205, 29.8,
        kind = SessionEntity.KIND_ERG, ergWorkout = "2000 m", avgWatts = 312.0, calories = 118,
        avgHeartRate = 172, dragFactor = 118,
    )

    // A 2k that fades: peak force drops and slides later, the drive shortens in the third 500.
    private val twoKStrokes = (0 until 205).map { i ->
        val f = i / 204.0
        val peak = 262 - 24 * f + 6 * sin(i * 1.7)
        val peakAt = 0.36 + 0.12 * f
        dev.rowcoach.data.ErgStrokeEntity(
            sessionId = 4, idx = i, elapsedSec = i * 2.01, driveLengthM = 1.48 - 0.05 * f + 0.01 * sin(i * 2.3),
            driveTimeSec = 0.70 + 0.05 * f, recoveryTimeSec = 1.30, strokeDistanceM = 9.76, peakForceLbs = peak,
            avgForceLbs = peak * 0.6, workJ = 640 - 40 * f, watts = (330 - 30 * f).toInt(), spm = 30,
            curve = hump(24, peak, peakAt).joinToString(","),
        )
    }

    private fun drive(n: Int, peak: Double, peakAt: Double, length: Double, driveSec: Double, watts: Int) = Drive(
        strokeCount = n, t = n * 2.0, driveLengthM = length, driveTimeSec = driveSec, recoveryTimeSec = 1.24,
        strokeDistanceM = 9.6, peakForceLbs = peak, avgForceLbs = peak * 0.58, workJ = 610.0 + (peak - 240) * 2,
        watts = watts, spm = 31, curve = hump(24, peak, peakAt).map { it.toDouble() },
    )

    // Peak force drifting late and lower on this stroke than the last: the kind of thing to spot.
    private val driveLive = run {
        val window = (1..10).map { drive(it, 236.0 + (it % 3) * 6, 0.38, 1.44 + (it % 2) * 0.02, 0.72, 270) }
        DriveLive(
            current = drive(12, 228.0, 0.52, 1.41, 0.76, 258),
            last = drive(11, 246.0, 0.37, 1.46, 0.71, 281),
            recent = DriveStats.of(window),
        )
    }

    @Test fun ergDrive() = frame { ErgScreenContent(connected.copy(drive = driveLive), noop, initialPage = ErgPage.DRIVE) }

    @Test fun ergDriveLandscape() {
        paparazzi.unsafeUpdateConfig(
            pixel8Pro.copy(screenWidth = 2992, screenHeight = 1344, orientation = ScreenOrientation.LANDSCAPE),
        )
        frame { ErgScreenContent(connected.copy(drive = driveLive), noop, initialPage = ErgPage.DRIVE) }
    }

    @Test fun ergDriveBeforeFirstStroke() = frame { ErgScreenContent(connected, noop, initialPage = ErgPage.DRIVE) }
}
