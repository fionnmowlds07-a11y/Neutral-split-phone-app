package dev.rowcoach.tools

import dev.rowcoach.capture.Capture
import dev.rowcoach.capture.CaptureFormat.Marker
import dev.rowcoach.capture.CaptureFormat.Type
import dev.rowcoach.capture.CaptureReader
import dev.rowcoach.capture.Replayer
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Local tool (#2): for every raw capture in `private/captures/` (exported from the phone with
 * RAW SENSORS), prints what was recorded — delivered rate and gaps per sensor, markers — and
 * replays it through [dev.rowcoach.sensors.StrokeDetector] on both the fused linear acceleration
 * (what the app uses) and the raw accelerometer. Writes `<capture>.spm.csv` next to each file.
 *
 * Run with: ./gradlew testDebugUnitTest --tests '*ReplayCapture*' -ProwcoachPrivate=$PWD/private -i
 */
class ReplayCapture {
    private val typeNames = mapOf(
        Type.ACCEL to "accel", Type.LINEAR_ACCEL to "linear", Type.GRAVITY to "gravity",
        Type.GAME_ROTATION to "rotation", Type.GYRO to "gyro", Type.GNSS to "gnss", Type.MARKER to "marker",
    )
    private val markerNames = mapOf(
        Marker.SESSION_START to "session start", Marker.SESSION_STOP to "session stop", Marker.MARK to "MARK",
        Marker.PIECE_START to "piece start", Marker.PIECE_END to "piece end",
        Marker.DRIFT_START to "drift start", Marker.DRIFT_END to "drift end",
    )

    @Test
    fun replay() {
        val dir = System.getProperty("rowcoach.private").orEmpty().let { File(it, "captures") }
        val files = dir.listFiles { f -> f.name.endsWith(".rcap.gz") || f.name.endsWith(".rcap") }?.sorted().orEmpty()
        assumeTrue("no captures in $dir", files.isNotEmpty())
        for (f in files) report(f, f.inputStream().use(CaptureReader::read))
    }

    private fun report(f: File, c: Capture) {
        val t0 = c.records.minOf { it.tNs }
        val t1 = c.records.maxOf { it.tNs }
        println("\n== ${f.name}: %.1f min, %d records%s".format(Locale.US, (t1 - t0) / 60e9, c.records.size, if (c.truncated) " (TRUNCATED: app killed?)" else ""))
        println("   ${c.header["device"]} · Android ${c.header["android"]} · app ${c.header["appVersion"]}")
        for ((type, recs) in c.records.groupBy { it.type }.toSortedMap()) {
            val ts = recs.map { it.tNs }
            val span = (ts.last() - ts.first()) / 1e9
            val gaps = ts.zipWithNext { a, b -> (b - a) / 1e6 }
            val maxGap = gaps.maxOrNull() ?: 0.0
            val late = gaps.count { it > 20 }
            println(
                "   %-8s %8d  %6.1f Hz  max gap %6.1f ms  gaps>20ms %d".format(
                    Locale.US, typeNames[type] ?: "type$type", recs.size, if (span > 0) (recs.size - 1) / span else 0.0, maxGap, late,
                ),
            )
        }
        for ((t, code, arg) in Replayer.markers(c)) {
            println("   %7.1f s  %s%s".format(Locale.US, t, markerNames[code] ?: "marker $code", if (arg != 0) " $arg" else ""))
        }
        // Stroke rate from the sensor the app uses now vs the raw accelerometer.
        val linear = Replayer.strokeRates(c, Type.LINEAR_ACCEL).associateBy { it.tSec.toInt() }
        val raw = Replayer.strokeRates(c, Type.ACCEL).associateBy { it.tSec.toInt() }
        val csv = File(f.parentFile, f.name.substringBefore(".rcap") + ".spm.csv")
        csv.printWriter().use { w ->
            w.println("t_s,spm_linear,spm_raw")
            for (s in (linear.keys + raw.keys).sorted()) {
                w.println("$s,${linear[s]?.spm?.let { "%.2f".format(Locale.US, it) } ?: ""},${raw[s]?.spm?.let { "%.2f".format(Locale.US, it) } ?: ""}")
            }
        }
        val both = linear.keys.intersect(raw.keys).mapNotNull { s -> linear[s]?.spm?.let { a -> raw[s]?.spm?.let { b -> a - b } } }
        if (both.isNotEmpty()) {
            println("   spm linear − raw: mean %+.2f, max |%.2f| over %d s".format(Locale.US, both.average(), both.maxOf { kotlin.math.abs(it) }, both.size))
        }
        println("   wrote ${csv.name}")
    }
}
