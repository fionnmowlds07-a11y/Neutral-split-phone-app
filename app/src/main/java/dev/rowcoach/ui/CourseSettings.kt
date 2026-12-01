package dev.rowcoach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.course.Course
import dev.rowcoach.course.CourseRecorder
import dev.rowcoach.course.Landmark
import dev.rowcoach.course.LandmarkKind
import dev.rowcoach.course.Polyline

/**
 * Plan view of the course: up lane in yellow, down lane in white, landmarks as dots. Drawn
 * north-up at true shape, scaled to fit, so the crew can check the recording looks like the river.
 */
@Composable
fun CourseOutline(course: Course, modifier: Modifier = Modifier) {
    Canvas(modifier.background(Panel, RoundedCornerShape(10.dp)).padding(12.dp)) {
        val ref = course.centreline
        val lanes = listOfNotNull(course.upLane?.let { it to Accent }, course.downLane?.let { it to Color.White })
        val all = lanes.flatMap { (l, _) -> l.points.map(ref::toLocal) } + ref.points.map(ref::toLocal)
        val minE = all.minOf { it.e }; val maxE = all.maxOf { it.e }
        val minN = all.minOf { it.n }; val maxN = all.maxOf { it.n }
        val scale = minOf(size.width / (maxE - minE).coerceAtLeast(1.0), size.height / (maxN - minN).coerceAtLeast(1.0)).toFloat()
        val ox = (size.width - (maxE - minE).toFloat() * scale) / 2
        val oy = (size.height - (maxN - minN).toFloat() * scale) / 2
        fun pt(v: dev.rowcoach.physics.Vec2) = Offset(ox + ((v.e - minE) * scale).toFloat(), size.height - oy - ((v.n - minN) * scale).toFloat())
        fun draw(l: Polyline, c: Color, w: Float) {
            val path = Path()
            l.points.forEachIndexed { i, p -> val o = pt(ref.toLocal(p)); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, c, style = Stroke(width = w))
        }
        draw(ref, Dim, 2f)
        lanes.forEach { (l, c) -> draw(l, c, 5f) }
        course.landmarks.forEach { lm ->
            val c = when (lm.kind) { LandmarkKind.BOATHOUSE -> Good; LandmarkKind.SPIN -> Warn; else -> Color.White }
            drawCircle(c, 9f, pt(ref.toLocal(ref.pointAt(lm.chainageM))))
        }
    }
}

/** Settings → Course. Stateless so it can be snapshot-tested. */
@Composable
fun CourseSection(
    course: Course?,
    allCourses: List<Course>,
    onRecord: (CourseRecorder.Mode) -> Unit,
    onImportGpx: () -> Unit,
    onExportGpx: (Course) -> Unit,
    onSelect: (Course?) -> Unit,
    onRenameLandmark: (Course, Landmark, String) -> Unit,
    onRemoveLandmark: (Course, Landmark) -> Unit,
) {
    var renaming by remember { mutableStateOf<Landmark?>(null) }
    SectionTitle("Course")
    if (course == null) {
        Text(
            "No course set. Record the Castleconnell – O'Briensbridge course by rowing it once " +
                "(boathouse → up lane → spin → down lane), or import a GPX of a normal outing, or a course file built from your watch history.",
            color = Dim, fontSize = 15.sp,
        )
    } else {
        Text(course.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "%.0f m · version %d · up lane %s · down lane %s".format(
                course.lengthM, course.version, if (course.upLane != null) "✓" else "—", if (course.downLane != null) "✓" else "—",
            ),
            color = Dim, fontSize = 14.sp,
        )
        CourseOutline(course, Modifier.fillMaxWidth().height(260.dp).padding(vertical = 8.dp))
        Text("Landmarks (tap to rename)", color = Dim, fontSize = 14.sp)
        course.landmarks.forEach { lm ->
            Row(Modifier.fillMaxWidth().clickable { renaming = lm }.padding(vertical = 6.dp)) {
                Text("%5.0f m".format(lm.chainageM), color = Accent, fontFamily = FontFamily.Monospace, fontSize = 16.sp)
                Text("  ${lm.name}", color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                if (lm.kind == LandmarkKind.MARK) {
                    Text("remove", color = Warn, fontSize = 14.sp, modifier = Modifier.clickable { onRemoveLandmark(course, lm) })
                }
            }
        }
    }
    if (allCourses.size > 1) {
        Text("Courses on this phone", color = Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth()) {
            allCourses.forEach { c -> ChunkyButton(c.name, Modifier.weight(1f), filled = c.id == course?.id) { onSelect(c) } }
        }
    }
    ChunkyButton(if (course == null) "RECORD COURSE ON THE WATER" else "RE-RECORD WHOLE COURSE", Modifier.fillMaxWidth()) { onRecord(CourseRecorder.Mode.FULL) }
    if (course != null) {
        Row(Modifier.fillMaxWidth()) {
            ChunkyButton("RE-RECORD\nUP LANE", Modifier.weight(1f), filled = false) { onRecord(CourseRecorder.Mode.UP_ONLY) }
            ChunkyButton("RE-RECORD\nDOWN LANE", Modifier.weight(1f), filled = false) { onRecord(CourseRecorder.Mode.DOWN_ONLY) }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        ChunkyButton("IMPORT\nGPX / JSON", Modifier.weight(1f), filled = false, color = Color.White, onClick = onImportGpx)
        if (course != null) ChunkyButton("EXPORT GPX", Modifier.weight(1f), filled = false, color = Color.White) { onExportGpx(course) }
    }
    if (course != null) {
        ChunkyButton("STOP USING COURSE", Modifier.fillMaxWidth(), filled = false, color = Dim) { onSelect(null) }
    }

    renaming?.let { lm ->
        var text by remember(lm) { mutableStateOf(lm.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename landmark") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = {
                TextButton({ if (course != null && text.isNotBlank()) onRenameLandmark(course, lm, text.trim()); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton({ renaming = null }) { Text("Cancel") } },
        )
    }
}
