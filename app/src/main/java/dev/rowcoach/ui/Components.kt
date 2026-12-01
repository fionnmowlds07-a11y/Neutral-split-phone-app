package dev.rowcoach.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Keep the display on while this composable is on screen. */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/**
 * A display tile: small label, and a value sized to fill the tile. Monospace digits so the
 * number doesn't jitter in width as it changes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BigTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = Color.White,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier
            .padding(3.dp)
            .background(Panel, RoundedCornerShape(10.dp))
            .let { if (onClick != null) it.combinedClickable(onClick = onClick) else it }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(label, color = Dim, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val chars = value.length.coerceAtLeast(3)
            val byHeight = with(density) { (maxHeight * 0.82f).toSp() }
            // Monospace glyphs are ~0.6 em wide.
            val byWidth = with(density) { (maxWidth / (chars * 0.62f)).toSp() }
            val size = if (byHeight.value < byWidth.value) byHeight else byWidth
            Text(
                value,
                color = valueColor,
                fontSize = size,
                lineHeight = size,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Big chunky button usable with wet hands. Optional long-press for destructive actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChunkyButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Accent,
    filled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(64.dp)
            .padding(3.dp)
            .let {
                if (filled) it.background(color, RoundedCornerShape(12.dp))
                else it.border(2.dp, color, RoundedCornerShape(12.dp))
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (filled) Color.Black else color,
            fontSize = 20.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
    }
}

/** Minimal line chart: one or two series over a shared x, with min/max labels. */
@Composable
fun LineChart(
    xs: List<Double>,
    series: List<Pair<List<Double?>, Color>>,
    modifier: Modifier = Modifier,
    invertY: Boolean = false,
    yLabel: (Double) -> String = { "%.1f".format(it) },
) {
    val all = series.flatMap { it.first }.filterNotNull()
    if (xs.size < 2 || all.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) { Text("Not enough data", color = Dim) }
        return
    }
    // Clip outliers so a stationary split of 9:59 doesn't flatten the chart.
    val sorted = all.sorted()
    val lo = sorted[(sorted.size * 0.02).toInt()]
    val hi = sorted[((sorted.size - 1) * 0.98).toInt()].let { if (it - lo < 1e-6) lo + 1 else it }
    val x0 = xs.first(); val x1 = xs.last().let { if (it == x0) x0 + 1 else it }
    Column(modifier) {
        Text(yLabel(if (invertY) lo else hi), color = Dim, fontSize = 12.sp)
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            fun px(x: Double) = ((x - x0) / (x1 - x0) * size.width).toFloat()
            fun py(y: Double): Float {
                val n = ((y.coerceIn(lo, hi) - lo) / (hi - lo)).toFloat()
                return if (invertY) n * size.height else (1 - n) * size.height
            }
            drawRect(Panel, Offset.Zero, Size(size.width, size.height))
            for ((ys, color) in series) {
                val path = Path()
                var started = false
                for (i in xs.indices) {
                    val y = ys.getOrNull(i)
                    if (y == null) { started = false; continue }
                    if (!started) path.moveTo(px(xs[i]), py(y)) else path.lineTo(px(xs[i]), py(y))
                    started = true
                }
                drawPath(path, color, style = Stroke(width = 3f))
            }
        }
        Text(yLabel(if (invertY) hi else lo), color = Dim, fontSize = 12.sp)
    }
}

@Composable
fun SectionTitle(text: String) =
    Text(text, color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(vertical = 8.dp))

val spaced = Arrangement.spacedBy(8.dp)
