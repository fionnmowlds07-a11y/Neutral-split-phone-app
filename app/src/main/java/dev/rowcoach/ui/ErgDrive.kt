package dev.rowcoach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rowcoach.erg.Curve
import dev.rowcoach.erg.Drive
import dev.rowcoach.erg.DriveLive
import dev.rowcoach.erg.DriveStats
import kotlin.math.ceil

/** A curve to draw: points from catch to finish, stretched across the full width. */
data class CurveLine(val points: List<Double>, val color: Color, val width: Float = 4f, val dashed: Boolean = false)

/**
 * Force through the drive. Every curve is stretched to the same width (catch on the left,
 * finish on the right), so drives of different lengths compare by shape.
 */
@Composable
fun ForceCurveChart(lines: List<CurveLine>, modifier: Modifier = Modifier, unit: String = "lb") {
    val drawn = lines.filter { it.points.size >= 2 }
    val top = drawn.flatMap { it.points }.maxOrNull()?.takeIf { it > 0 }
    if (top == null) {
        Box(modifier.background(Panel, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Text("Force curve appears after the first stroke", color = Dim, fontSize = 15.sp)
        }
        return
    }
    val step = if (top > 250) 100.0 else 50.0
    val yMax = ceil(top * 1.08 / step) * step
    Row(modifier) {
        Column(Modifier.fillMaxHeight().padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("%.0f".format(yMax), color = Dim, fontSize = 12.sp)
            Text("$unit", color = Dim, fontSize = 12.sp)
            Text("0", color = Dim, fontSize = 12.sp)
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().background(Panel, RoundedCornerShape(10.dp))) {
            var g = step
            while (g < yMax) {
                val y = (size.height * (1 - g / yMax)).toFloat()
                drawLine(Color(0xFF2A2A2A), Offset(0f, y), Offset(size.width, y), 2f)
                g += step
            }
            for (line in drawn) {
                val pts = line.points
                val path = Path()
                pts.forEachIndexed { i, v ->
                    val x = i.toFloat() / (pts.size - 1) * size.width
                    val y = (size.height * (1 - v / yMax)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path, line.color,
                    style = Stroke(width = line.width, pathEffect = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null),
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 16.dp, height = 4.dp).background(color))
        Text(" $text   ", color = Dim, fontSize = 14.sp)
    }
}

/** One row of the comparison table: how to read a value off a drive and off the averages. */
private class Metric(
    val label: String,
    val digits: Int,
    val of: (Drive) -> Double?,
    val avg: (DriveStats) -> Double?,
    val scale: Double = 1.0,
)

private val metrics = listOf(
    Metric("Peak force lb", 0, { it.peakForceLbs }, { it.avgPeakLbs }),
    Metric("Avg force lb", 0, { it.avgForceLbs }, { it.avgForceLbs }),
    Metric("Peak at % drive", 0, { it.peakPosition }, { it.avgPeakPosition }, 100.0),
    Metric("Fullness %", 0, { it.fullness }, { s -> if (s.avgPeakLbs > 0) s.avgForceLbs / s.avgPeakLbs else null }, 100.0),
    Metric("Front half %", 0, { it.frontLoad }, { s -> s.avgCurve?.let(Curve::frontLoad) }, 100.0),
    Metric("Drive length m", 2, { it.driveLengthM }, { it.avgLengthM }),
    Metric("Drive time s", 2, { it.driveTimeSec }, { it.avgDriveSec }),
    Metric("Handle speed m/s", 2, { it.handleSpeed }, { s -> if (s.avgDriveSec > 0.1) s.avgLengthM / s.avgDriveSec else null }),
    Metric("Recovery s", 2, { it.recoveryTimeSec.takeIf { r -> r > 0 } }, { it.avgRecoverySec.takeIf { r -> r > 0 } }),
    Metric("Ratio 1:", 1, { it.ratio }, { s -> if (s.avgDriveSec > 0.1 && s.avgRecoverySec > 0) s.avgRecoverySec / s.avgDriveSec else null }),
    Metric("Work J", 0, { it.workJ }, { it.avgWorkJ }),
    Metric("Power W", 0, { it.watts?.toDouble() }, { it.avgWatts }),
    Metric("Metres / stroke", 1, { it.strokeDistanceM }, { it.avgStrokeDistanceM }),
)

private fun fmt(v: Double?, digits: Int) = v?.let { "%.${digits}f".format(it) } ?: "--"
private fun delta(a: Double?, b: Double?, digits: Int): String {
    if (a == null || b == null) return ""
    val d = a - b
    val shown = "%.${digits}f".format(kotlin.math.abs(d))
    return if (shown.trim('0', '.').isEmpty()) "=" else (if (d > 0) "+" else "−") + shown
}

@Composable
fun DriveTable(d: DriveLive, modifier: Modifier = Modifier) {
    @Composable
    fun Cells(vararg v: String, color: Color = Color.White, bold: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            val weights = listOf(2.1f, 1f, 1f, 1f, 1f)
            v.forEachIndexed { i, s ->
                Text(
                    s, fontSize = 15.sp, maxLines = 1,
                    color = if (i == 0 || i == 3) Dim else color,
                    fontFamily = if (i == 0) FontFamily.Default else FontFamily.Monospace,
                    fontWeight = if (bold || i == 1) FontWeight.Bold else FontWeight.Normal,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                    modifier = Modifier.weight(weights[i]),
                )
            }
        }
    }
    Column(modifier) {
        Cells("", "THIS", "LAST", "Δ", "AVG ${d.recent?.strokes ?: 0}", color = Dim, bold = true)
        for (m in metrics) {
            val now = d.current?.let(m.of)?.times(m.scale)
            val last = d.last?.let(m.of)?.times(m.scale)
            val avg = d.recent?.let(m.avg)?.times(m.scale)
            Cells(m.label, fmt(now, m.digits), fmt(last, m.digits), delta(now, last, m.digits), fmt(avg, m.digits))
        }
    }
}

/** "Last 10: length ±1.8 cm · peak ±3.9 % · shape 94 %" (spread, so smaller is steadier). */
fun consistencyLine(r: DriveStats?): String? {
    if (r == null || r.strokes < 3) return null
    val peakPct = if (r.avgPeakLbs > 0) r.sdPeakLbs / r.avgPeakLbs * 100 else null
    return listOfNotNull(
        "Last ${r.strokes}: length ±%.1f cm".format(r.sdLengthM * 100),
        peakPct?.let { "peak ±%.1f %%".format(it) },
        r.shapeConsistency?.let { "shape %.0f %%".format(it) },
    ).joinToString(" · ")
}

/** The live DRIVE page: this drive vs the last one vs the recent average, and the numbers behind them. */
@Composable
fun DrivePanel(d: DriveLive, modifier: Modifier = Modifier) {
    val lines = listOfNotNull(
        d.recent?.avgCurve?.let { CurveLine(it, Dim, 3f, dashed = true) },
        d.last?.curve?.let { CurveLine(it, Color.White.copy(alpha = 0.6f), 4f) },
        d.current?.curve?.let { CurveLine(it, Accent, 7f) },
    )
    val matchLast = d.current?.curve?.let { c -> d.last?.curve?.let { Curve.match(c, it) } }
    val matchAvg = d.current?.curve?.let { c -> d.recent?.avgCurve?.let { Curve.match(c, it) } }

    @Composable
    fun Header() {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(Accent, "this")
            LegendDot(Color.White.copy(alpha = 0.6f), "last")
            LegendDot(Dim, "avg")
            Spacer(Modifier.weight(1f))
        }
        val match = listOfNotNull(
            matchLast?.let { "vs last %.0f %%".format(it) },
            matchAvg?.let { "vs avg %.0f %%".format(it) },
        )
        if (match.isNotEmpty()) {
            Text("Shape match " + match.joinToString(" · "), color = Accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }

    BoxWithConstraints(modifier.padding(horizontal = 6.dp)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxSize()) {
                    Header()
                    ForceCurveChart(lines, Modifier.weight(1f).fillMaxWidth())
                    consistencyLine(d.recent)?.let { Text(it, color = Dim, fontSize = 14.sp) }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState())) { DriveTable(d) }
            }
        } else {
            val chartHeight = maxHeight * 0.36f
            Column(Modifier.fillMaxSize()) {
                Header()
                ForceCurveChart(lines, Modifier.fillMaxWidth().height(chartHeight))
                consistencyLine(d.recent)?.let { Text(it, color = Dim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(6.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { DriveTable(d) }
            }
        }
    }
}
