package dev.rowcoach.physics

import kotlin.math.exp

/** A single GNSS fix, decoupled from android.location.Location for testability. */
data class Fix(
    val tSec: Double,
    val lat: Double,
    val lon: Double,
    val accuracyM: Double,
    val speed: Double?,
    val bearingDeg: Double?,
)

data class SpeedState(
    val ground: Vec2 = Vec2.ZERO,
    val water: Vec2 = Vec2.ZERO,
    val groundDistanceM: Double = 0.0,
    val waterDistanceM: Double = 0.0,
) {
    val groundSpeed get() = ground.norm
    val waterSpeed get() = water.norm
}

/**
 * Turns raw fixes into smoothed ground velocity and through-water velocity.
 *
 * water velocity = ground velocity − current (vector subtraction), so the correction stays
 * right on every heading, not only straight up- or down-stream.
 */
class SpeedEstimator(var smoothingSec: Double = 3.0) {
    var current: Vec2 = Vec2.ZERO

    private var last: Fix? = null
    private var smoothed: Vec2? = null
    var state = SpeedState(); private set

    fun reset() {
        last = null; smoothed = null; state = SpeedState(); history.clear()
    }

    /** Clears distances but keeps smoothing state (used when recording starts). */
    fun resetDistance() {
        state = state.copy(groundDistanceM = 0.0, waterDistanceM = 0.0)
    }

    private val history = ArrayDeque<Fix>()

    /**
     * Direction of travel over the last few seconds, used when GNSS reports a speed but no
     * bearing (it drops bearing at low speed). Differencing 1 s apart would be far too noisy.
     */
    private fun recentDirection(): Vec2? {
        if (history.size < 2) return null
        val a = history.first(); val b = history.last()
        val d = LocalFrame(a.lat, a.lon).toEnu(b.lat, b.lon)
        return if (d.norm > 0.5) d * (1.0 / d.norm) else null
    }

    fun update(f: Fix): SpeedState {
        val prev = last
        last = f
        history.addLast(f)
        while (history.size > 6) history.removeFirst()
        val raw: Vec2 = when {
            f.speed != null && f.bearingDeg != null -> Vec2.fromSpeedBearing(f.speed, f.bearingDeg)
            f.speed != null -> recentDirection()?.let { it * f.speed } ?: Vec2.ZERO
            history.size >= 2 -> {
                val a = history.first()
                val dt = f.tSec - a.tSec
                if (dt > 0) LocalFrame(a.lat, a.lon).toEnu(f.lat, f.lon) * (1.0 / dt) else Vec2.ZERO
            }
            else -> Vec2.ZERO
        }
        val dt = if (prev != null) (f.tSec - prev.tSec).coerceIn(0.0, 10.0) else 0.0
        val s = smoothed?.let { old ->
            val a = if (smoothingSec <= 0) 1.0 else 1 - exp(-dt / smoothingSec)
            old + (raw - old) * a
        } ?: raw
        smoothed = s
        val water = s - current
        // Integrate distance with unsmoothed speeds so that smoothing does not bias distance.
        val rawWater = raw - current
        state = SpeedState(
            ground = s,
            water = water,
            groundDistanceM = state.groundDistanceM + raw.norm * dt,
            waterDistanceM = state.waterDistanceM + rawWater.norm * dt,
        )
        return state
    }
}
