package dev.rowcoach

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.rowcoach.course.CourseRecorder
import dev.rowcoach.data.AppSettings
import dev.rowcoach.service.TrackingService
import dev.rowcoach.erg.ErgService
import dev.rowcoach.ui.ErgScreen
import dev.rowcoach.ui.HistoryScreen
import dev.rowcoach.ui.HomeScreen
import dev.rowcoach.ui.RowCoachTheme
import dev.rowcoach.ui.RowScreen
import dev.rowcoach.ui.SessionDetailScreen
import dev.rowcoach.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { RowCoachTheme { App() } }
    }
}

private const val HOME = "home"
private const val WATER = "water"
private const val ERG = "erg"
private const val HISTORY = "history"
private const val SETTINGS = "settings"
private const val DETAIL = "detail:"

private val locationPerms = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
    Manifest.permission.POST_NOTIFICATIONS,
)

private val ergPerms = arrayOf(
    Manifest.permission.BLUETOOTH_SCAN,
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.POST_NOTIFICATIONS,
)

@Composable
private fun App() {
    val ctx = LocalContext.current
    val app = RowCoachApp.instance
    val settings by app.settings.flow.collectAsState(initial = AppSettings())
    var screen by rememberSaveable { mutableStateOf(HOME) }
    var pendingAfterPerms by rememberSaveable { mutableStateOf<String?>(null) }
    // Set by Settings → Course → Record; the water screen starts recording once GPS is up.
    var courseMode by rememberSaveable { mutableStateOf<CourseRecorder.Mode?>(null) }

    // The PM5 link stays up off the erg screen only while a session is recording.
    val ergState by app.erg.state.collectAsState()
    LaunchedEffect(screen, ergState.live.recording) {
        if (screen != ERG && !ergState.live.recording) ErgService.stop(ctx)
    }

    fun granted(perms: Array<String>) = perms
        .filter { it != Manifest.permission.POST_NOTIFICATIONS && it != Manifest.permission.ACCESS_COARSE_LOCATION }
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val target = pendingAfterPerms
        pendingAfterPerms = null
        when (target) {
            WATER -> if (granted(locationPerms)) screen = WATER
                else Toast.makeText(ctx, "Precise location is needed for GPS speed", Toast.LENGTH_LONG).show()
            ERG -> if (granted(ergPerms)) screen = ERG
                else Toast.makeText(ctx, "Nearby devices permission is needed to connect to the PM5", Toast.LENGTH_LONG).show()
        }
    }

    fun go(target: String, perms: Array<String>) {
        if (granted(perms)) screen = target
        else { pendingAfterPerms = target; launcher.launch(perms) }
    }

    if (screen != HOME) {
        BackHandler {
            screen = if (screen.startsWith(DETAIL)) HISTORY else HOME
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            screen == HOME -> HomeScreen(
                onWater = { go(WATER, locationPerms) },
                onErg = { go(ERG, ergPerms) },
                onHistory = { screen = HISTORY },
                onSettings = { screen = SETTINGS },
            )
            screen == WATER -> {
                WaterLifecycle()
                RowScreen(settings, startCourseMode = courseMode, onCourseModeConsumed = { courseMode = null })
            }
            screen == ERG -> {
                ErgLifecycle()
                ErgScreen()
            }
            screen == HISTORY -> HistoryScreen(onOpen = { screen = DETAIL + it })
            screen == SETTINGS -> SettingsScreen(settings, onRecordCourse = { mode ->
                courseMode = mode
                go(WATER, locationPerms)
            })
            screen.startsWith(DETAIL) -> SessionDetailScreen(screen.removePrefix(DETAIL).toLong(), onDeleted = { screen = HISTORY })
        }
    }
}

/**
 * GNSS runs while the water screen is shown. Leaving the screen stops it unless a piece is
 * being recorded, in which case the foreground service keeps going in the background.
 */
@Composable
private fun WaterLifecycle() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { TrackingService.start(ctx) }
    DisposableEffect(Unit) {
        onDispose {
            val st = RowCoachApp.instance.row.state.value
            // Keep GPS running while a session or a course recording is in progress.
            if (!st.recording && st.recorder.phase == dev.rowcoach.course.CourseRecorder.Phase.IDLE) TrackingService.stop(ctx)
        }
    }
}

/** Starts the PM5 link when the erg screen opens; App() stops it once nothing needs it. */
@Composable
private fun ErgLifecycle() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ErgService.start(ctx) }
}
