package dev.rowcoach.capture

import dev.rowcoach.capture.CaptureFormat.Type
import dev.rowcoach.sensors.StrokeDetector

/**
 * Feeds a capture through the app's own pipeline classes in timestamp order (#2), so tests and
 * PC tools exercise production code on real outings.
 */
object Replayer {
    /** Calls [handlers] for each record whose type has one, in time order (ties keep file order). */
    fun replay(capture: Capture, handlers: Map<Int, (CaptureRecord) -> Unit>) {
        capture.records.asSequence()
            .filter { it.type in handlers }
            .sortedBy { it.tNs } // stable: same-time records stay in file order
            .forEach { handlers.getValue(it.type)(it) }
    }

    /** One stroke-rate estimate, as the app would have shown it live. */
    data class RateRow(val tSec: Double, val spm: Double?, val strokes: Double)

    /**
     * Stroke rate from [sensor] (default: the fused linear acceleration the app uses today).
     * Times are seconds since the first record.
     */
    fun strokeRates(capture: Capture, sensor: Int = Type.LINEAR_ACCEL, detector: StrokeDetector = StrokeDetector()): List<RateRow> {
        val t0 = capture.records.minOfOrNull { it.tNs } ?: return emptyList()
        val rows = mutableListOf<RateRow>()
        replay(capture, mapOf(sensor to { r ->
            val t = (r.tNs - t0) / 1e9
            if (detector.add(t, r.values[0], r.values[1], r.values[2])) rows += RateRow(t, detector.spm, detector.strokeCount)
        }))
        return rows
    }

    /** Marker records as (seconds since the first record, code, argument). */
    fun markers(capture: Capture): List<Triple<Double, Int, Int>> {
        val t0 = capture.records.minOfOrNull { it.tNs } ?: return emptyList()
        return capture.ofType(Type.MARKER).map { Triple((it.tNs - t0) / 1e9, it.values[0].toInt(), it.values[1].toInt()) }
    }
}
