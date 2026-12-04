package dev.rowcoach.capture

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Raw sensor capture file (#2): everything the phone sensed during a session, so algorithms can
 * be tuned on the PC by replaying real outings. Described for other tools in docs/capture-format.md.
 *
 * File (gzip-compressed, little-endian):
 * ```
 * "RCAP" | version:u16 | headerLen:u32 | header (UTF-8 JSON) | record*
 * record = type:u8 | t_ns:i64 | n:u8 | n values
 * ```
 * The top bit of `n` marks the values as f64 rather than f32: GNSS needs f64 for lat/lon (f32 is
 * only ≈0.4 m at 52° N). Carrying the count means a reader can skip record types it doesn't
 * know. `t_ns` is the elapsed-realtime clock that sensor events and GNSS fixes share.
 *
 * Pure Kotlin (no Android types) so tests and PC tools can use it.
 */
object CaptureFormat {
    val MAGIC = byteArrayOf('R'.code.toByte(), 'C'.code.toByte(), 'A'.code.toByte(), 'P'.code.toByte())
    const val VERSION = 1
    const val WIDE = 0x80
    const val MAX_VALUES = 0x7f

    /** Record types. Sensors match Android's Sensor.TYPE_* names; values are its event values. */
    object Type {
        /** Raw accelerometer, m/s², gravity included: x, y, z. */
        const val ACCEL = 1
        /** Android's fused linear acceleration (gravity removed): x, y, z. 50 Hz max on the Pixel 8 Pro. */
        const val LINEAR_ACCEL = 2
        /** Gravity vector, m/s²: x, y, z. */
        const val GRAVITY = 3
        /** Game rotation vector (no magnetometer): x, y, z, w quaternion components. */
        const val GAME_ROTATION = 4
        /** Gyroscope, rad/s: x, y, z. */
        const val GYRO = 5
        /** GNSS fix, f64: see [Gnss]. */
        const val GNSS = 10
        /** Event marker: code (see [Marker]), argument. */
        const val MARKER = 20
    }

    /** Value order of a GNSS record. Missing values are NaN. */
    object Gnss {
        const val UTC_MS = 0
        const val LAT = 1
        const val LON = 2
        const val ALT_M = 3
        const val ACCURACY_M = 4
        const val VERT_ACCURACY_M = 5
        const val SPEED_MPS = 6
        const val SPEED_ACCURACY_MPS = 7
        const val BEARING_DEG = 8
        const val BEARING_ACCURACY_DEG = 9
        const val COUNT = 10
    }

    /** Marker codes (first value of a MARKER record); the second value is a piece index or 0. */
    object Marker {
        const val SESSION_START = 1
        const val SESSION_STOP = 2
        /** The cox tapped MARK ("that stroke felt checked"). Argument: running mark number. */
        const val MARK = 3
        const val PIECE_START = 4
        const val PIECE_END = 5
        const val DRIFT_START = 6
        const val DRIFT_END = 7
    }

    fun recordSize(n: Int, wide: Boolean) = 1 + 8 + 1 + n * if (wide) 8 else 4

    /** Appends one record to [buf] (little-endian, with room for [recordSize] bytes). */
    fun encode(r: CaptureRecord, buf: ByteBuffer) {
        require(buf.order() == ByteOrder.LITTLE_ENDIAN)
        val n = r.values.size
        require(n <= MAX_VALUES) { "Too many values: $n" }
        buf.put(r.type.toByte())
        buf.putLong(r.tNs)
        buf.put((n or if (r.wide) WIDE else 0).toByte())
        if (r.wide) r.values.forEach(buf::putDouble) else r.values.forEach { buf.putFloat(it.toFloat()) }
    }
}

/** One capture record. [values] are stored as f32 unless [wide]. */
class CaptureRecord(val type: Int, val tNs: Long, val values: DoubleArray, val wide: Boolean = false) {
    override fun equals(other: Any?) = other is CaptureRecord && other.type == type && other.tNs == tNs &&
        other.wide == wide && other.values.contentEquals(values)
    override fun hashCode() = (type * 31 + tNs.hashCode()) * 31 + values.contentHashCode()
    override fun toString() = "CaptureRecord(type=$type, tNs=$tNs, values=${values.contentToString()}, wide=$wide)"
}
