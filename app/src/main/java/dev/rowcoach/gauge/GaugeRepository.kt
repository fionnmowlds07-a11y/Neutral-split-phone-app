package dev.rowcoach.gauge

import java.net.HttpURLConnection
import java.net.URL

/** Fetches a CSV over HTTP. An interface so tests and offline use never touch the network. */
fun interface GaugeClient {
    /** Returns the body, or throws on any failure. */
    fun get(url: String): String
}

/**
 * Plain HttpURLConnection client: anonymous GET to waterlevel.ie with a generic User-Agent.
 * Nothing about the user or their location is sent.
 */
class HttpGaugeClient(private val userAgent: String = "RowCoach") : GaugeClient {
    override fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", userAgent)
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/** Latest known river state. [fetchedMs] is when we fetched it; reading times are the gauge's. */
data class GaugeState(
    val station: String,
    val levelM: Double?,
    val levelTimeMs: Long?,
    val tempC: Double?,
    val tempTimeMs: Long?,
    val fetchedMs: Long,
) {
    /** Age of the level reading itself (the gauge reports every 15 min; we may be offline). */
    fun levelAgeMs(nowMs: Long) = levelTimeMs?.let { nowMs - it }
    fun isStale(nowMs: Long) = (levelAgeMs(nowMs) ?: Long.MAX_VALUE) > STALE_AFTER_MS

    companion object {
        /** Older than this, the level is shown as stale and not used as a current prior. */
        const val STALE_AFTER_MS = 2 * 60 * 60 * 1000L
    }
}

/** Where the last [GaugeState] is kept between app runs (DataStore on the phone, memory in tests). */
interface GaugeCache {
    fun load(): GaugeState?
    fun save(s: GaugeState)
}

/**
 * Fetches level and temperature, falling back to the cached state when offline. Temperature is
 * optional: a level without it is still useful.
 */
class GaugeRepository(
    private val client: GaugeClient,
    private val cache: GaugeCache,
    private val station: String = Opw.CASTLECONNELL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Fresh fetch if possible, else the cached state (possibly stale), else null. */
    fun refresh(): GaugeState? {
        val level = runCatching { GaugeCsvParser.parse(client.get(Opw.csvUrl(station, Opw.LEVEL))).lastOrNull() }.getOrNull()
        if (level == null) return cache.load()
        val temp = runCatching { GaugeCsvParser.parse(client.get(Opw.csvUrl(station, Opw.TEMPERATURE))).lastOrNull() }.getOrNull()
        val s = GaugeState(station, level.value, level.tMs, temp?.value, temp?.tMs, clock())
        cache.save(s)
        return s
    }

    fun cached(): GaugeState? = cache.load()
}
