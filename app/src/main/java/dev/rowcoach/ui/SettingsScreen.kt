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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(s: AppSettings) {
    val scope = rememberCoroutineScope()
    val sliderColors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        SectionTitle("Settings")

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
