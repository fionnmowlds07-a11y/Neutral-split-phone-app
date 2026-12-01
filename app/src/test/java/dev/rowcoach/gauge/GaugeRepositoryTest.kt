package dev.rowcoach.gauge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GaugeRepositoryTest {
    private class MemCache : GaugeCache {
        var s: GaugeState? = null
        override fun load() = s
        override fun save(s: GaugeState) { this.s = s }
    }

    private val now = Instant.parse("2026-12-01T11:00:00Z").toEpochMilli()
    private val levelCsv = "datetime,value\n2026-12-01 10:30,0.547\n2026-12-01 10:45,0.549\n"
    private val tempCsv = "datetime,value\n2026-12-01 10:00,9.100\n"

    @Test
    fun fetchesLevelAndTemperature() {
        val repo = GaugeRepository({ url -> if (url.endsWith("_0001.csv")) levelCsv else tempCsv }, MemCache(), clock = { now })
        val s = repo.refresh()!!
        assertEquals(0.549, s.levelM!!, 1e-9)
        assertEquals(9.1, s.tempC!!, 1e-9)
        assertFalse(s.isStale(now))
    }

    @Test
    fun offlineFallsBackToCacheAndMarksItStale() {
        val cache = MemCache()
        GaugeRepository({ url -> if (url.endsWith("_0001.csv")) levelCsv else tempCsv }, cache, clock = { now }).refresh()
        val offline = GaugeRepository({ throw java.io.IOException("no network") }, cache, clock = { now })
        val s = offline.refresh()!!
        assertEquals(0.549, s.levelM!!, 1e-9)
        assertTrue(s.isStale(now + 3 * 3600_000L))
    }

    @Test
    fun temperatureIsOptional() {
        val repo = GaugeRepository({ url -> if (url.endsWith("_0001.csv")) levelCsv else throw java.io.IOException() }, MemCache(), clock = { now })
        val s = repo.refresh()!!
        assertNull(s.tempC)
        assertEquals(0.549, s.levelM!!, 1e-9)
    }

    @Test
    fun nothingCachedAndOfflineIsNull() {
        assertNull(GaugeRepository({ throw java.io.IOException() }, MemCache(), clock = { now }).refresh())
    }
}
