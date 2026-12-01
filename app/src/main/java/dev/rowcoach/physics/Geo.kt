package dev.rowcoach.physics

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** 2D vector in a local East/North frame (metres or metres per second). */
data class Vec2(val e: Double, val n: Double) {
    operator fun plus(o: Vec2) = Vec2(e + o.e, n + o.n)
    operator fun minus(o: Vec2) = Vec2(e - o.e, n - o.n)
    operator fun times(k: Double) = Vec2(e * k, n * k)
    val norm: Double get() = hypot(e, n)

    /** Compass bearing (degrees, 0 = north, 90 = east) the vector points *towards*. */
    val bearingDeg: Double
        get() {
            val b = Math.toDegrees(atan2(e, n))
            return if (b < 0) b + 360.0 else b
        }

    companion object {
        val ZERO = Vec2(0.0, 0.0)

        /** Build a velocity from a speed and a compass bearing (direction of travel). */
        fun fromSpeedBearing(speed: Double, bearingDeg: Double): Vec2 {
            val r = Math.toRadians(bearingDeg)
            return Vec2(speed * sin(r), speed * cos(r))
        }
    }
}

/**
 * Local tangent-plane projection around an origin. Equirectangular approximation is accurate to
 * well under a centimetre per kilometre at the scales a rowing outing covers.
 */
class LocalFrame(private val lat0: Double, private val lon0: Double) {
    private val mPerDegLat = 111_132.954 - 559.822 * cos(2 * lat0.rad) + 1.175 * cos(4 * lat0.rad)
    private val mPerDegLon = (PI / 180.0) * EARTH_R * cos(lat0.rad)

    fun toEnu(lat: Double, lon: Double) = Vec2((lon - lon0) * mPerDegLon, (lat - lat0) * mPerDegLat)

    fun toLatLon(p: Vec2) = Pair(lat0 + p.n / mPerDegLat, lon0 + p.e / mPerDegLon)

    private companion object {
        const val EARTH_R = 6_378_137.0
        val Double.rad get() = Math.toRadians(this)
    }
}

/** Great-circle distance in metres. */
fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_008.8
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).let { it * it }
    return 2 * r * atan2(Math.sqrt(a), Math.sqrt(1 - a))
}

/** Seconds per 500 m for a speed in m/s, or null when effectively stopped. */
fun splitSecondsPer500(speed: Double): Double? = if (speed < 0.3) null else 500.0 / speed

/** Formats seconds as m:ss.t (split) or h:mm:ss (elapsed). */
fun formatSplit(sec: Double?): String {
    if (sec == null || sec.isNaN() || sec > 599) return "-:--.-"
    val tenths = Math.round(sec * 10).toInt()
    val m = tenths / 600
    val s = (tenths % 600) / 10
    val t = tenths % 10
    return "%d:%02d.%d".format(m, s, t)
}

fun formatElapsed(sec: Double): String {
    val total = sec.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
