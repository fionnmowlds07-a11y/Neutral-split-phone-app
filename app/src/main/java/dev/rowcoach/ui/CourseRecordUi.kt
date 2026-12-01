package dev.rowcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.course.CourseRecorder

/** Instructions and live numbers while the crew rows the course to record it (#12). */
@Composable
fun CourseRecordPanel(r: CourseRecorder.State) {
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("RECORDING COURSE", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
        val (title, help) = when (r.phase) {
            CourseRecorder.Phase.AT_BOATHOUSE -> "At the boathouse" to
                "Sit at the boathouse pontoon until GPS is steady (±5 m or better), then tap MARK BOATHOUSE."
            CourseRecorder.Phase.UP -> "Up lane" to
                if (r.mode == CourseRecorder.Mode.UP_ONLY) "Row up in your normal lane at steady pressure. Tap FINISH at the spin."
                else "Row up to O'Briensbridge in your normal lane at steady pressure. Tap ADD MARK at landmarks, and SPIN at the turn."
            CourseRecorder.Phase.DOWN -> "Down lane" to
                "Row back down in your normal lane. Tap ADD MARK at landmarks and FINISH at the boathouse."
            CourseRecorder.Phase.IDLE -> "" to ""
        }
        Text(title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
        Text(help, color = Dim, fontSize = 17.sp)
        r.lastAccuracyM?.let {
            Text(
                "GPS ±%.0f m".format(it), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = if (it <= 5) Good else if (it <= 10) Accent else Warn,
            )
        }
        Row(Modifier.fillMaxWidth().height(120.dp)) {
            BigTile("UP LANE m", "%.0f".format(r.upLengthM), Modifier.weight(1f).fillMaxSize(),
                if (r.phase == CourseRecorder.Phase.UP) Accent else Color.White)
            BigTile("DOWN LANE m", "%.0f".format(r.downLengthM), Modifier.weight(1f).fillMaxSize(),
                if (r.phase == CourseRecorder.Phase.DOWN) Accent else Color.White)
        }
        if (r.marks.isNotEmpty()) {
            Text("Marks: " + r.marks.joinToString(" · "), color = Color.White, fontSize = 16.sp, fontFamily = FontFamily.Monospace)
        }
        Text("Marks can be renamed later in Settings → Course.", color = Dim, fontSize = 14.sp)
    }
}

/** Bottom-row buttons for each recording phase. */
@Composable
fun CourseRecordButtons(r: CourseRecorder.State, actions: RowActions) {
    Row(Modifier.fillMaxWidth()) {
        ChunkyButton("HOLD TO\nCANCEL", Modifier.weight(0.8f), filled = false, color = Dim, onLongClick = { actions.cancelCourse() }) {}
        when (r.phase) {
            CourseRecorder.Phase.AT_BOATHOUSE ->
                ChunkyButton("MARK\nBOATHOUSE", Modifier.weight(1.6f), color = Good) { actions.markBoathouse() }
            CourseRecorder.Phase.UP -> {
                ChunkyButton("ADD\nMARK", Modifier.weight(1f), filled = false) { actions.addCourseMark() }
                if (r.mode == CourseRecorder.Mode.UP_ONLY) {
                    ChunkyButton("FINISH", Modifier.weight(1f), color = Good) { actions.finishCourse() }
                } else {
                    ChunkyButton("SPIN", Modifier.weight(1f), color = Accent) { actions.markSpin() }
                }
            }
            CourseRecorder.Phase.DOWN -> {
                ChunkyButton("ADD\nMARK", Modifier.weight(1f), filled = false) { actions.addCourseMark() }
                ChunkyButton("FINISH", Modifier.weight(1f), color = Good) { actions.finishCourse() }
            }
            CourseRecorder.Phase.IDLE -> {}
        }
    }
}
