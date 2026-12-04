package dev.rowcoach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.course.CourseProgress
import dev.rowcoach.course.Heading
import dev.rowcoach.course.Landmark
import dev.rowcoach.course.LandmarkKind
import dev.rowcoach.course.Lane

/**
 * The course as a straightened river (#17): boathouse on the left, the spin on the right, the up
 * lane above the down lane, landmarks as ticks, and the boat as a triangle pointing the way it's
 * going, in the lane it's in. Built to be read at arm's length: labels ≥ 14 sp, lines ≥ 2 dp.
 * Off the course the strip greys out and says distance is GPS again.
 */
@Composable
fun CourseStrip(
    landmarks: List<Landmark>,
    lengthM: Double,
    progress: CourseProgress,
    lane: Lane?,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val on = progress.onCourse
    val lineColor = if (on) Color(0xFF5A5A5A) else Color(0xFF333333)
    val tickColor = if (on) Color.White else Dim
    val labelStyle = TextStyle(color = if (on) Color.White else Dim, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Box(
        modifier.fillMaxWidth().height(66.dp).padding(horizontal = 3.dp, vertical = 2.dp)
            .background(Panel, RoundedCornerShape(10.dp)),
    ) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 4.dp)) {
            val w = size.width
            fun x(chainage: Double) = (chainage / lengthM).coerceIn(0.0, 1.0).toFloat() * w
            val upY = size.height * 0.52f
            val downY = size.height * 0.84f
            val stroke = 3.dp.toPx()
            drawLine(lineColor, Offset(0f, upY), Offset(w, upY), stroke, StrokeCap.Round)
            drawLine(lineColor, Offset(0f, downY), Offset(w, downY), stroke, StrokeCap.Round)

            // Landmarks: a tick across both lanes and a label above, skipping labels that would overlap.
            var lastLabelEnd = Float.NEGATIVE_INFINITY
            val labelled = landmarks.sortedBy { it.chainageM }
            for ((i, lm) in labelled.withIndex()) {
                val lx = x(lm.chainageM)
                drawLine(tickColor, Offset(lx, upY - 8.dp.toPx()), Offset(lx, downY + 4.dp.toPx()), 2.dp.toPx())
                val text = measurer.measure(shortName(lm), labelStyle)
                val tw = text.size.width.toFloat()
                // Ends are anchored inside the strip; others centred on the tick.
                val left = when {
                    i == 0 && lx < tw -> 0f
                    i == labelled.lastIndex && lx > w - tw -> w - tw
                    else -> (lx - tw / 2).coerceIn(0f, w - tw)
                }
                if (left > lastLabelEnd + 6.dp.toPx()) {
                    drawText(text, topLeft = Offset(left, 0f))
                    lastLabelEnd = left + tw
                }
            }

            // The boat, in the lane it's in (or the one its heading implies).
            val rowY = when (lane ?: if (progress.heading == Heading.DOWN) Lane.DOWN else Lane.UP) {
                Lane.UP -> upY
                Lane.DOWN -> downY
            }
            boat(x(progress.chainageM), rowY, progress.heading, if (on) Accent else Dim)
        }
        if (!on) {
            Text(
                "Off course — GPS distance",
                color = Warn, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center).background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

private fun shortName(lm: Landmark) = when (lm.kind) {
    LandmarkKind.BOATHOUSE -> if (lm.name.equals("Boathouse", true)) "BH" else lm.name
    else -> lm.name
}

/** Triangle pointing right (upstream) or left (downstream); a dot while the heading is unknown. */
private fun DrawScope.boat(cx: Float, cy: Float, heading: Heading, color: Color) {
    val r = 9.dp.toPx()
    if (heading == Heading.UNKNOWN) {
        drawCircle(color, r * 0.75f, Offset(cx, cy))
        return
    }
    val dir = if (heading == Heading.UP) 1f else -1f
    val p = Path().apply {
        moveTo(cx + dir * r * 1.3f, cy)
        lineTo(cx - dir * r * 0.9f, cy - r)
        lineTo(cx - dir * r * 0.9f, cy + r)
        close()
    }
    drawPath(p, color)
}
