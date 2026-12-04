package dev.rowcoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.RowCoachApp
import dev.rowcoach.erg.DurationType
import dev.rowcoach.erg.ErgLive
import dev.rowcoach.erg.ErgPiece
import dev.rowcoach.erg.ErgUi
import dev.rowcoach.erg.FoundPm5
import dev.rowcoach.erg.Link
import dev.rowcoach.erg.Pm5
import dev.rowcoach.erg.WorkoutState
import dev.rowcoach.physics.formatElapsed
import dev.rowcoach.physics.formatSplit

/** What the erg screen can ask for; lets it be rendered with fake data. */
interface ErgActions {
    fun connect(pm5: FoundPm5)
    fun rescan()
    fun disconnect()
    fun endSession()
}

@Composable
fun ErgScreen() {
    KeepScreenOn()
    val erg = RowCoachApp.instance.erg
    val s by erg.state.collectAsState()
    val actions = remember {
        object : ErgActions {
            override fun connect(pm5: FoundPm5) { erg.connect(pm5) }
            override fun rescan() { erg.rescan() }
            override fun disconnect() { erg.disconnect() }
            override fun endSession() { erg.endSession() }
        }
    }
    ErgScreenContent(s, actions)
}

@Composable
fun ErgScreenContent(s: ErgUi, actions: ErgActions, initialPage: ErgPage = ErgPage.NUMBERS) {
    val linked = s.link == Link.CONNECTED || s.link == Link.RECONNECTING
    val live = s.live
    var page by rememberSaveable { mutableStateOf(initialPage) }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(4.dp)) {
        ErgStatusBar(s)
        if (linked) PageTabs(page) { page = it }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !linked -> ConnectPanel(s, actions)
                page == ErgPage.DRIVE -> DrivePanel(s.drive, Modifier.fillMaxSize())
                live.state == WorkoutState.ENDED && !live.recording && live.pieces.isNotEmpty() -> ErgDonePanel(live)
                live.state == WorkoutState.RESTING -> ErgRestPanel(live)
                else -> ErgTiles(live, Modifier.fillMaxSize())
            }
        }
        Row(Modifier.fillMaxWidth()) {
            when {
                s.link == Link.CONNECTING -> ChunkyButton("CANCEL", Modifier.weight(1f), filled = false, color = Dim) { actions.disconnect() }
                !linked -> ChunkyButton("SEARCH AGAIN", Modifier.weight(1f), filled = false) { actions.rescan() }
                live.recording -> {
                    ChunkyButton("HOLD TO\nDISCONNECT", Modifier.weight(1f), filled = false, color = Dim, onLongClick = { actions.disconnect() }) {}
                    ChunkyButton("HOLD TO END\nSESSION", Modifier.weight(1f), color = Warn, onLongClick = { actions.endSession() }) {}
                }
                else -> ChunkyButton("DISCONNECT", Modifier.weight(1f), filled = false, color = Dim) { actions.disconnect() }
            }
        }
    }
}

enum class ErgPage { NUMBERS, DRIVE }

@Composable
private fun PageTabs(page: ErgPage, onPick: (ErgPage) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        for (p in ErgPage.entries) {
            val on = p == page
            Box(
                Modifier.weight(1f).height(40.dp).padding(horizontal = 3.dp)
                    .background(if (on) Accent else Panel, RoundedCornerShape(8.dp))
                    .clickable { onPick(p) },
                contentAlignment = Alignment.Center,
            ) {
                Text(p.name, color = if (on) Color.Black else Dim, fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

private fun linkText(s: ErgUi) = when (s.link) {
    Link.OFF -> " Not connected"
    Link.BLUETOOTH_OFF -> " Bluetooth is off"
    Link.SCANNING -> " Looking for a PM5…"
    Link.CONNECTING -> " Connecting to ${s.deviceName ?: "PM5"}…"
    Link.CONNECTED -> " ${s.deviceName ?: "PM5"}"
    Link.RECONNECTING -> " Reconnecting to ${s.deviceName ?: "PM5"}…"
}

/** "2000 m · waiting for the first stroke", "500 m intervals · #3", "Just row". */
fun ergWorkoutLine(l: ErgLive): String {
    val name = l.workoutName ?: return ""
    val detail = when (l.state) {
        WorkoutState.WAITING -> "waiting for the first stroke"
        WorkoutState.ENDED -> "finished"
        WorkoutState.RESTING -> "rest"
        WorkoutState.WORKING -> if (Pm5.isIntervals(l.workoutType)) "#${l.intervalCount + 1}" else ""
    }
    return if (detail.isEmpty()) name else "$name · $detail"
}

@Composable
private fun ErgStatusBar(s: ErgUi) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = when (s.link) {
            Link.CONNECTED -> Good
            Link.CONNECTING, Link.SCANNING, Link.RECONNECTING -> Accent
            else -> Warn
        }
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Text(linkText(s), color = Dim, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        s.live.heartRate?.let { Text("♥ $it  ", color = Warn, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        s.live.dragFactor?.let { Text("DF $it", color = Dim, fontSize = 14.sp) }
        if (s.live.recording) Box(Modifier.padding(start = 8.dp).size(12.dp).background(Warn, CircleShape))
    }
    val line = ergWorkoutLine(s.live)
    if (line.isNotEmpty() && (s.link == Link.CONNECTED || s.link == Link.RECONNECTING)) {
        Text(line, color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
private fun ConnectPanel(s: ErgUi, actions: ErgActions) {
    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Connect to your PM5")
        Text(
            if (s.link == Link.BLUETOOTH_OFF) "Turn Bluetooth on, then come back here."
            else "Wake the monitor and press Connect on the PM5's main menu so it shows up below. " +
                "Set your workout on the PM5 as usual; the app follows it and records the session.",
            color = Color.White, fontSize = 18.sp,
        )
        if (s.found.isEmpty() && s.link == Link.SCANNING) Text("Searching…", color = Dim, fontSize = 16.sp)
        s.found.forEach { pm5 ->
            val signal = when {
                pm5.rssi > -60 -> "strong"
                pm5.rssi > -80 -> "ok"
                else -> "weak"
            }
            ChunkyButton("${pm5.name}  ·  $signal", Modifier.fillMaxWidth(), color = Good) { actions.connect(pm5) }
        }
        if (s.link == Link.CONNECTING) Text("Connecting…", color = Accent, fontSize = 16.sp)
    }
}

/** Remaining amount when the PM5 counts down (time or distance pieces), elapsed otherwise. */
private fun countsDown(l: ErgLive, type: DurationType) =
    !Pm5.isJustRow(l.workoutType) && l.durationType == type && l.workoutDuration > 0

@Composable
fun ErgTiles(l: ErgLive, modifier: Modifier) {
    val pace = formatSplit(l.paceSec)
    val spm = l.spm?.toString() ?: "--"
    val watts = l.watts?.toString() ?: "--"
    val (timeLabel, time) = if (countsDown(l, DurationType.TIME)) {
        "TIME LEFT" to formatElapsed((l.workoutDuration - l.elapsedSec).coerceAtLeast(0.0) + 0.99)
    } else "TIME" to formatElapsed(l.elapsedSec)
    val (distLabel, dist) = if (countsDown(l, DurationType.DISTANCE)) {
        "METRES LEFT" to "%.0f".format((l.workoutDuration - l.distanceM).coerceAtLeast(0.0))
    } else "METRES" to "%.0f".format(l.distanceM)
    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                BigTile("PACE /500", pace, Modifier.weight(1.4f).fillMaxSize(), Accent)
                Column(Modifier.weight(1f).fillMaxSize()) {
                    BigTile("SPM", spm, Modifier.weight(1f).fillMaxWidth())
                    BigTile("WATTS", watts, Modifier.weight(1f).fillMaxWidth())
                    BigTile(distLabel, dist, Modifier.weight(1f).fillMaxWidth())
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                BigTile("PACE /500", pace, Modifier.weight(1.5f).fillMaxWidth(), Accent)
                Row(Modifier.weight(1.1f).fillMaxWidth()) {
                    BigTile("SPM", spm, Modifier.weight(1f).fillMaxSize())
                    BigTile("WATTS", watts, Modifier.weight(1f).fillMaxSize())
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    BigTile(timeLabel, time, Modifier.weight(1f).fillMaxSize())
                    BigTile(distLabel, dist, Modifier.weight(1f).fillMaxSize())
                }
                StrokeLine(l)
            }
        }
    }
}

/** Small per-stroke line under the tiles: average pace, ratio, drive length, peak force (one line). */
@Composable
private fun StrokeLine(l: ErgLive) {
    val parts = buildList {
        l.avgPaceSec?.let { add("avg ${formatSplit(it)}") }
        l.ratio?.let { add("ratio 1:%.1f".format(it)) }
        l.driveLengthM?.takeIf { it > 0 }?.let { add("drive %.2f m".format(it)) }
        l.peakForceLbs?.takeIf { it > 0 }?.let { add("peak %.0f lb".format(it)) }
    }
    if (parts.isEmpty()) return
    Text(
        parts.joinToString("  ·  "), color = Dim, fontSize = 15.sp, textAlign = TextAlign.Center, maxLines = 1,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun ErgRestPanel(l: ErgLive) {
    Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("REST", color = Good, fontSize = 32.sp, fontWeight = FontWeight.Black)
        Text(
            formatElapsed(l.restSec), color = Color.White, fontSize = 110.sp,
            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        )
        l.pieces.lastOrNull()?.let { p ->
            Text(
                "Last: %s · %s /500".format(pieceAmount(p), formatSplit(p.paceSec)) +
                    (p.watts?.let { " · $it W" } ?: "") + (p.avgSpm?.let { " · $it spm" } ?: ""),
                color = Accent, fontSize = 18.sp, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (l.pieces.isNotEmpty()) ErgResultsTable(l.pieces)
    }
}

@Composable
private fun ErgDonePanel(l: ErgLive) {
    Column(Modifier.fillMaxSize().padding(10.dp).verticalScroll(rememberScrollState())) {
        Text("WORKOUT DONE", color = Good, fontSize = 22.sp, fontWeight = FontWeight.Black)
        l.workoutName?.let { Text("$it · saved to History", color = Color.White, fontSize = 18.sp) }
        Spacer(Modifier.height(8.dp))
        ErgResultsTable(l.pieces)
        Spacer(Modifier.height(8.dp))
        Text("Set up the next workout on the PM5 and start rowing to record another.", color = Dim, fontSize = 14.sp)
    }
}

private fun pieceAmount(p: ErgPiece) = if (p.isDistance) "%.0f m".format(p.distanceM) else formatPieceTime(p.durationSec)

/** Split/interval table: # · distance · time · pace · watts · rate. */
@Composable
fun ErgResultsTable(pieces: List<ErgPiece>, modifier: Modifier = Modifier) {
    @Composable
    fun Cells(vararg v: String, color: Color = Color.White, bold: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            val weights = listOf(0.5f, 1.2f, 1.3f, 1.3f, 0.9f, 0.8f)
            v.forEachIndexed { i, s ->
                Text(
                    s, color = color, fontSize = 15.sp, fontFamily = if (i == 0) FontFamily.Default else FontFamily.Monospace,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1,
                    modifier = Modifier.weight(weights[i]),
                )
            }
        }
    }
    Column(modifier) {
        Cells("#", "DIST", "TIME", "/500", "W", "SPM", color = Dim, bold = true)
        pieces.forEach { p ->
            Cells(
                "${p.index + 1}", "%.0f".format(p.distanceM), formatPieceTime(p.durationSec), formatSplit(p.paceSec),
                p.watts?.toString() ?: "--", p.avgSpm?.toString() ?: "--",
            )
        }
        if (pieces.size > 1) {
            val dur = pieces.sumOf { it.durationSec }
            val dist = pieces.sumOf { it.distanceM }
            val strokes = pieces.sumOf { it.strokes }
            val w = pieces.mapNotNull { it.watts }.takeIf { it.isNotEmpty() }?.average()
            Cells(
                "Σ", "%.0f".format(dist), formatPieceTime(dur), formatSplit(if (dist > 10) dur / dist * 500 else null),
                w?.let { "%.0f".format(it) } ?: "--", if (dur > 1 && strokes > 0) "%.0f".format(strokes / dur * 60) else "--",
                color = Accent, bold = true,
            )
        }
    }
}
