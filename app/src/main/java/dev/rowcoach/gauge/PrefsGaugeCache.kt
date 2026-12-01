package dev.rowcoach.gauge

import android.content.Context
import android.content.SharedPreferences

/**
 * Keeps the last gauge reading between runs. SharedPreferences rather than DataStore: it's
 * read synchronously on the sensor thread and is a handful of numbers.
 */
class PrefsGaugeCache(ctx: Context) : GaugeCache {
    private val p: SharedPreferences = ctx.getSharedPreferences("gauge", Context.MODE_PRIVATE)

    override fun load(): GaugeState? {
        if (!p.contains("fetched")) return null
        fun d(k: String) = if (p.contains(k)) java.lang.Double.longBitsToDouble(p.getLong(k, 0)) else null
        fun l(k: String) = if (p.contains(k)) p.getLong(k, 0) else null
        return GaugeState(p.getString("station", Opw.CASTLECONNELL)!!, d("level"), l("levelT"), d("temp"), l("tempT"), p.getLong("fetched", 0))
    }

    override fun save(s: GaugeState) {
        p.edit().apply {
            clear()
            putString("station", s.station)
            s.levelM?.let { putLong("level", java.lang.Double.doubleToRawLongBits(it)) }
            s.levelTimeMs?.let { putLong("levelT", it) }
            s.tempC?.let { putLong("temp", java.lang.Double.doubleToRawLongBits(it)) }
            s.tempTimeMs?.let { putLong("tempT", it) }
            putLong("fetched", s.fetchedMs)
        }.apply()
    }
}
