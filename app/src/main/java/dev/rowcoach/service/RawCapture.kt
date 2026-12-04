package dev.rowcoach.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import dev.rowcoach.capture.CaptureFormat
import dev.rowcoach.capture.CaptureFormat.Gnss
import dev.rowcoach.capture.CaptureFormat.Type
import dev.rowcoach.capture.CaptureRecord
import dev.rowcoach.capture.CaptureWriter
import java.io.File
import java.io.FileOutputStream

/** Where a session's raw capture lives (app-private, never leaves the phone unless exported). */
object CaptureFiles {
    fun dir(ctx: Context) = File(ctx.filesDir, "captures")
    fun forSession(ctx: Context, sessionId: Long) = File(dir(ctx), "session-$sessionId.rcap.gz")
}

/** What the water screen shows about a running capture. */
data class CaptureLive(
    /** Accelerometer events per second actually delivered, once measured (after ~5 s). */
    val accelHz: Double? = null,
    val marks: Int = 0,
    val fileBytes: Long = 0,
    val error: String? = null,
)

/**
 * One session's raw capture (#2): registers the extra sensors at 200 Hz on the sensor thread
 * and hands every event, GNSS fix and marker to a [CaptureWriter]. Sensor thread only.
 */
class RawCapture(
    private val ctx: Context,
    private val sm: SensorManager,
    private val handler: Handler,
    sessionId: Long,
    startUtcMs: Long,
) {
    val file = CaptureFiles.forSession(ctx, sessionId)
    private val fos = file.also { it.parentFile?.mkdirs() }.let(::FileOutputStream)
    private val sensors: List<Pair<Sensor, Int>> = listOfNotNull(
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.to(Type.ACCEL),
        sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.to(Type.LINEAR_ACCEL),
        sm.getDefaultSensor(Sensor.TYPE_GRAVITY)?.to(Type.GRAVITY),
        sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.to(Type.GAME_ROTATION),
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.to(Type.GYRO),
    )
    private val writer = CaptureWriter(fos, header(sessionId, startUtcMs), sync = { fos.fd.sync() })
    private var marks = 0

    // Delivered accelerometer rate, measured over successive windows.
    private var rateCount = 0
    private var rateT0 = 0L
    var live = CaptureLive(); private set

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val type = sensors.firstOrNull { it.first == e.sensor }?.second ?: return
            // Rotation vectors carry a 5th "heading accuracy" value we don't need.
            val n = if (type == Type.GAME_ROTATION) 4 else 3
            writer.add(CaptureRecord(type, e.timestamp, DoubleArray(n) { e.values[it].toDouble() }))
            if (type == Type.ACCEL) rateCount++
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    fun start() {
        marker(CaptureFormat.Marker.SESSION_START)
        sensors.forEach { (s, _) -> sm.registerListener(listener, s, PERIOD_US, handler) }
        rateT0 = SystemClock.elapsedRealtimeNanos()
        rateCount = 0
    }

    /** Called about every 5 s: updates the measured rate and file size. Returns the new [live]. */
    fun tick(): CaptureLive {
        val now = SystemClock.elapsedRealtimeNanos()
        val dt = (now - rateT0) / 1e9
        val first = live.accelHz == null
        val hz = if (dt > 0) rateCount / dt else null
        rateT0 = now; rateCount = 0
        if (first && hz != null) Log.i(TAG, "Raw capture: accelerometer delivered %.1f Hz (asked %d Hz)".format(hz, 1_000_000 / PERIOD_US))
        live = live.copy(accelHz = hz, fileBytes = file.length(), error = writer.error?.message)
        return live
    }

    fun gnss(loc: Location) {
        fun f(has: Boolean, v: Float) = if (has) v.toDouble() else Double.NaN
        val v = DoubleArray(Gnss.COUNT)
        v[Gnss.UTC_MS] = loc.time.toDouble()
        v[Gnss.LAT] = loc.latitude
        v[Gnss.LON] = loc.longitude
        v[Gnss.ALT_M] = if (loc.hasAltitude()) loc.altitude else Double.NaN
        v[Gnss.ACCURACY_M] = f(loc.hasAccuracy(), loc.accuracy)
        v[Gnss.VERT_ACCURACY_M] = f(loc.hasVerticalAccuracy(), loc.verticalAccuracyMeters)
        v[Gnss.SPEED_MPS] = f(loc.hasSpeed(), loc.speed)
        v[Gnss.SPEED_ACCURACY_MPS] = f(loc.hasSpeedAccuracy(), loc.speedAccuracyMetersPerSecond)
        v[Gnss.BEARING_DEG] = f(loc.hasBearing(), loc.bearing)
        v[Gnss.BEARING_ACCURACY_DEG] = f(loc.hasBearingAccuracy(), loc.bearingAccuracyDegrees)
        writer.add(CaptureRecord(Type.GNSS, loc.elapsedRealtimeNanos, v, wide = true))
    }

    fun marker(code: Int, arg: Int = 0) = writer.add(
        CaptureRecord(Type.MARKER, SystemClock.elapsedRealtimeNanos(), doubleArrayOf(code.toDouble(), arg.toDouble())),
    )

    /** The cox's MARK button. */
    fun mark(): CaptureLive {
        marks++
        marker(CaptureFormat.Marker.MARK, marks)
        live = live.copy(marks = marks)
        return live
    }

    /** Unregisters the sensors now; the file is finished by [CaptureWriter.close] (blocks, so call off the sensor thread). */
    fun stop(): CaptureWriter {
        marker(CaptureFormat.Marker.SESSION_STOP)
        sm.unregisterListener(listener)
        return writer
    }

    private fun header(sessionId: Long, startUtcMs: Long): Map<String, Any?> = mapOf(
        "app" to "RowCoach",
        "appVersion" to runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull(),
        "device" to Build.MODEL,
        "manufacturer" to Build.MANUFACTURER,
        "android" to Build.VERSION.RELEASE,
        "sdk" to Build.VERSION.SDK_INT,
        "sessionId" to sessionId,
        "startUtcMs" to startUtcMs,
        "clock" to "elapsedRealtimeNanos",
        "requestedPeriodUs" to PERIOD_US,
        "sensors" to sensors.map { (s, type) ->
            mapOf(
                "recordType" to type, "name" to s.name, "vendor" to s.vendor, "androidType" to s.type,
                "resolution" to s.resolution.toDouble(), "maxRange" to s.maximumRange.toDouble(),
                "minDelayUs" to s.minDelay, "maxDelayUs" to s.maxDelay,
            )
        },
    )

    companion object {
        /** 200 Hz: the most an app gets without HIGH_SAMPLING_RATE_SENSORS (Android 12+). */
        const val PERIOD_US = 5_000
        private const val TAG = "RowCoach"
    }
}
