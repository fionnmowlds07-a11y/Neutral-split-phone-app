package dev.rowcoach.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.physics.formatElapsed
import dev.rowcoach.physics.formatSplit
import dev.rowcoach.workout.Block
import dev.rowcoach.workout.PieceKind
import dev.rowcoach.workout.PieceResult
import dev.rowcoach.workout.WState
import dev.rowcoach.workout.Workout
import dev.rowcoach.workout.parseDurationSec

private val Mono = FontFamily.Monospace

private fun spmText(v: Double?) = v?.let { "%.1f".format(it) } ?: "--"

/** Piece time with tenths, as on a SpeedCoach. */
fun formatPieceTime(sec: Double): String {
    if (sec >= 3600) return formatElapsed(sec)
    val tenths = (sec * 10).toLong()
    return "%d:%02d.%d".format(tenths / 600, (tenths % 600) / 10, tenths % 10)
}

private fun pieceTitle(index: Int, total: Int, label: String) =
    if (total == 0) "PIECE ${index + 1}" else "${index + 1}/$total · $label"

/** Big digits that fill the space they're given. */
@Composable
private fun FitText(text: String, modifier: Modifier, color: Color = Color.White, maxSp: Float = 400f) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val d = LocalDensity.current
        val byH = with(d) { (maxHeight * 0.85f).toSp() }.value
        val byW = with(d) { (maxWidth / (text.length.coerceAtLeast(3) * 0.62f)).toSp() }.value
        val size: TextUnit = minOf(byH, byW, maxSp).sp
        Text(text, color = color, fontSize = size, lineHeight = size, fontFamily = Mono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

// ---- Live piece bar (above the tiles while a piece is running) ----------------------------------

@Composable
fun PieceBar(w: WState.Work) {
    Column(
        Modifier.fillMaxWidth().padding(3.dp).background(Panel, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(pieceTitle(w.index, w.total, w.interval.label()), color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text(
                "avg water ${formatSplit(w.waterSplit)} · ${spmText(w.avgSpm)} spm",
                color = Dim, fontSize = 15.sp,
            )
        }
        Row(Modifier.fillMaxWidth().height(76.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PIECE TIME", color = Dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                FitText(formatPieceTime(w.elapsed), Modifier.fillMaxWidth().weight(1f))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val (label, value) = when (w.interval.kind) {
                    PieceKind.DISTANCE -> "TO GO" to "%.0f m".format(w.remaining ?: 0.0)
                    PieceKind.TIME -> "TO GO" to formatElapsed(kotlin.math.ceil(w.remaining ?: 0.0))
                    PieceKind.OPEN -> (if (w.useWater) "WATER m" else "PIECE m") to "%.0f".format(w.pieceDistance)
                }
                Text(label, color = Dim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                FitText(value, Modifier.fillMaxWidth().weight(1f), color = Accent)
            }
        }
        w.fraction?.let {
            LinearProgressIndicator(progress = { it.toFloat() }, Modifier.fillMaxWidth().height(6.dp), color = Accent, trackColor = Color(0xFF2A2A2A))
        }
    }
}

/** Just Row: result of the last open piece, so the cox can call it out. */
@Composable
fun LastPieceStrip(r: PieceResult, useWater: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(3.dp).background(Panel, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text("LAST PIECE ${r.index + 1}", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Black)
        Text(
            "${formatPieceTime(r.durationSec)} · %.0f m · %s · %s spm".format(
                if (useWater) r.waterM else r.groundM, formatSplit(r.waterSplit), spmText(r.avgSpm),
            ),
            color = Color.White, fontSize = 18.sp, fontFamily = Mono, maxLines = 1, softWrap = false,
        )
    }
}

// ---- Full-panel states ------------------------------------------------------------------------

@Composable
fun ReadyPanel(w: Workout) {
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("READY", color = Good, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(w.name, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 44.sp)
        Text(w.summary(), color = Accent, fontSize = 22.sp, fontFamily = Mono)
        Text(
            "Tap GO on the call, or GO IN 10 s for a counted start with beeps. Recording starts automatically.",
            color = Dim, fontSize = 16.sp,
        )
        val ivs = w.intervals
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            ivs.forEachIndexed { i, iv ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text("${i + 1}", color = Dim, fontSize = 17.sp, modifier = Modifier.width(36.dp))
                    Text(iv.label(), color = Color.White, fontSize = 17.sp, fontFamily = Mono)
                    Spacer(Modifier.weight(1f))
                    if (i < ivs.lastIndex) {
                        Text(
                            if (iv.restSec == 0) "open rest" else "rest ${formatElapsed(iv.restSec.toDouble())}",
                            color = Dim, fontSize = 15.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CountdownPanel(c: WState.Countdown) {
    Column(Modifier.fillMaxSize().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("GO IN", color = Accent, fontSize = 36.sp, fontWeight = FontWeight.Black)
        FitText("${kotlin.math.ceil(c.remaining).toInt()}", Modifier.fillMaxWidth().weight(1f))
        c.workout?.let { Text(it.summary(), color = Dim, fontSize = 20.sp) }
    }
}

@Composable
fun RestPanel(r: WState.Rest, useWater: Boolean) {
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("REST", color = Good, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.weight(1f))
            Text("next ${r.nextIndex + 1}/${r.workout.intervals.size} · ${r.next.label()}", color = Color.White, fontSize = 18.sp)
        }
        FitText(
            r.remaining?.let { formatElapsed(kotlin.math.ceil(it)) } ?: "OPEN",
            Modifier.fillMaxWidth().weight(1f),
            color = Good,
        )
        val last = r.last
        Text("PIECE ${last.index + 1} · ${last.interval.label()}", color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Row(Modifier.fillMaxWidth().height(110.dp)) {
            BigTile("TIME", formatPieceTime(last.durationSec), Modifier.weight(1.2f).fillMaxSize())
            BigTile("WATER /500", formatSplit(last.waterSplit), Modifier.weight(1f).fillMaxSize(), Accent)
            BigTile("SPM", spmText(last.avgSpm), Modifier.weight(0.7f).fillMaxSize())
        }
        Text(
            "%.0f m %s · GPS split %s".format(
                if (useWater) last.waterM else last.groundM, if (useWater) "through water" else "over ground", formatSplit(last.groundSplit),
            ),
            color = Dim, fontSize = 15.sp, modifier = Modifier.padding(4.dp),
        )
    }
}

/** Results table: one row per piece, plus an average row. */
@Composable
fun ResultsTable(rows: List<PieceRow>, modifier: Modifier = Modifier) {
    @Composable
    fun Cells(vararg v: String, color: Color = Color.White, bold: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            val weights = listOf(0.5f, 1.3f, 1.3f, 1.2f, 1.2f, 0.8f)
            v.forEachIndexed { i, s ->
                Text(
                    s, color = color, fontSize = 15.sp, fontFamily = if (i == 0) FontFamily.Default else Mono,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1,
                    modifier = Modifier.weight(weights[i]),
                )
            }
        }
    }
    Column(modifier) {
        Cells("#", "DIST", "TIME", "WATER", "GPS", "SPM", color = Dim, bold = true)
        rows.forEach { r ->
            Cells(
                "${r.index + 1}", "%.0f".format(r.distance), formatPieceTime(r.duration),
                formatSplit(r.waterSplit), formatSplit(r.groundSplit), spmText(r.spm),
            )
        }
        if (rows.size > 1) {
            val dur = rows.sumOf { it.duration }
            val wm = rows.sumOf { it.waterM }
            val gm = rows.sumOf { it.groundM }
            val st = rows.sumOf { it.strokes }
            Cells(
                "Σ", "%.0f".format(rows.sumOf { it.distance }), formatPieceTime(dur),
                formatSplit(if (wm > 10) dur / wm * 500 else null), formatSplit(if (gm > 10) dur / gm * 500 else null),
                spmText(if (dur > 1) st / dur * 60 else null),
                color = Accent, bold = true,
            )
        }
    }
}

/** Common row shape for live results and saved pieces. */
data class PieceRow(
    val index: Int, val distance: Double, val duration: Double, val waterM: Double, val groundM: Double, val strokes: Double,
) {
    val waterSplit get() = if (waterM > 10) duration / waterM * 500 else null
    val groundSplit get() = if (groundM > 10) duration / groundM * 500 else null
    val spm get() = if (duration > 1) strokes / duration * 60 else null
}

fun PieceResult.toRow(useWater: Boolean) = PieceRow(index, if (useWater) waterM else groundM, durationSec, waterM, groundM, strokes)

@Composable
fun DonePanel(d: WState.Done, useWater: Boolean) {
    Column(Modifier.fillMaxSize().padding(10.dp).verticalScroll(rememberScrollState())) {
        Text("WORKOUT DONE", color = Good, fontSize = 22.sp, fontWeight = FontWeight.Black)
        val sum = d.workout.summary()
        Text(if (sum.startsWith(d.workout.name)) sum else "${d.workout.name} · $sum", color = Color.White, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        ResultsTable(d.results.map { it.toRow(useWater) })
        Spacer(Modifier.height(8.dp))
        Text("Splits are per 500 m. WATER has the current removed; GPS is over the ground.", color = Dim, fontSize = 14.sp)
    }
}

// ---- Workout picker & builder -----------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkoutRow(w: Workout, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Panel, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(w.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(w.summary(), color = Accent, fontSize = 16.sp, fontFamily = Mono)
    }
}

@Composable
fun WorkoutPicker(
    saved: List<Workout>,
    onPick: (Workout) -> Unit,
    onSave: (Workout) -> Unit,
    onDelete: (Workout) -> Unit,
    onClose: () -> Unit,
    startInBuilder: Boolean = false,
) {
    var building by remember { mutableStateOf(startInBuilder) }
    Box(Modifier.fillMaxSize().background(Color.Black).padding(12.dp)) {
        if (building) {
            WorkoutBuilder(onUse = { w, save -> if (save) onSave(w); onPick(w) }, onBack = { building = false })
            return@Box
        }
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Workouts")
                Spacer(Modifier.weight(1f))
                ChunkyButton("CLOSE", Modifier.width(120.dp), filled = false, color = Dim, onClick = onClose)
            }
            ChunkyButton("+ NEW WORKOUT", Modifier.fillMaxWidth()) { building = true }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (saved.isNotEmpty()) {
                    Text("Saved (hold to delete)", color = Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                    saved.forEach { w -> WorkoutRow(w, { onPick(w) }, { onDelete(w) }) }
                }
                Text("Presets", color = Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                Workout.PRESETS.forEach { w -> WorkoutRow(w, { onPick(w) }) }
            }
        }
    }
}

private class BlockDraft(reps: String = "1", distance: Boolean = true, amount: String = "500", rest: String = "2:00") {
    var reps by mutableStateOf(reps)
    var distance by mutableStateOf(distance)
    var amount by mutableStateOf(amount)
    var rest by mutableStateOf(rest)

    fun toBlock(): Block? {
        val n = reps.trim().toIntOrNull()?.takeIf { it in 1..50 } ?: return null
        val a = if (distance) amount.trim().toDoubleOrNull()?.takeIf { it >= 10 } else parseDurationSec(amount)?.takeIf { it >= 5 }?.toDouble()
        val r = parseDurationSec(rest) ?: return null
        return Block(n, if (distance) PieceKind.DISTANCE else PieceKind.TIME, a ?: return null, r)
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, keyboard: KeyboardType = KeyboardType.Number) {
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, fontFamily = Mono, color = Color.White),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, unfocusedBorderColor = Dim, focusedLabelColor = Accent, unfocusedLabelColor = Dim),
    )
}

@Composable
fun WorkoutBuilder(onUse: (Workout, Boolean) -> Unit, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val drafts = remember { mutableStateListOf(BlockDraft(reps = "6")) }
    val blocks = drafts.map { it.toBlock() }
    val valid = blocks.isNotEmpty() && blocks.all { it != null }
    val preview = if (valid) Workout(name.ifBlank { "Workout" }, blocks.filterNotNull()) else null
    val finalName = name.ifBlank { preview?.summary() ?: "Workout" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionTitle("New workout")
        Field("Name (optional)", name, { name = it }, Modifier.fillMaxWidth(), KeyboardType.Text)
        drafts.forEachIndexed { i, d ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).background(Panel, RoundedCornerShape(10.dp)).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Block ${i + 1}", color = Accent, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (drafts.size > 1) Text("remove", color = Warn, modifier = Modifier.combinedClickableCompat { drafts.removeAt(i) })
                }
                Row {
                    ChunkyButton("DISTANCE", Modifier.weight(1f), filled = d.distance) { if (!d.distance) { d.distance = true; d.amount = "500" } }
                    ChunkyButton("TIME", Modifier.weight(1f), filled = !d.distance) { if (d.distance) { d.distance = false; d.amount = "10:00" } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Pieces", d.reps, { d.reps = it }, Modifier.weight(0.7f))
                    Field(if (d.distance) "Metres" else "Time m:ss", d.amount, { d.amount = it }, Modifier.weight(1f),
                        if (d.distance) KeyboardType.Number else KeyboardType.Text)
                    Field("Rest m:ss", d.rest, { d.rest = it }, Modifier.weight(1f), KeyboardType.Text)
                }
                if (d.toBlock() == null) Text("Check the numbers in this block.", color = Warn, fontSize = 14.sp)
            }
        }
        ChunkyButton("+ ADD BLOCK", Modifier.fillMaxWidth(), filled = false) { drafts.add(BlockDraft(reps = "1", amount = "1000", rest = "3:00")) }
        Text("Rest 0 = open rest: the next piece waits until you tap GO.", color = Dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
        preview?.let { Text(it.summary(), color = Accent, fontSize = 20.sp, fontFamily = Mono, modifier = Modifier.padding(vertical = 6.dp)) }
        Row {
            ChunkyButton("BACK", Modifier.weight(1f), filled = false, color = Dim, onClick = onBack)
            ChunkyButton("USE ONCE", Modifier.weight(1f), filled = false) { preview?.let { onUse(it.copy(name = finalName), false) } }
            ChunkyButton("SAVE & USE", Modifier.weight(1f), color = if (valid) Good else Dim) { preview?.let { onUse(it.copy(name = finalName), true) } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)
