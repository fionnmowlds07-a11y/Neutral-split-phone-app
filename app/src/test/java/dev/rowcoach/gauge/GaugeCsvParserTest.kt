package dev.rowcoach.gauge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GaugeCsvParserTest {
    private fun res(name: String) = javaClass.getResource("/gauge/$name")!!.readText()

    @Test
    fun parsesLiveCastleconnellCsv() {
        val r = GaugeCsvParser.parse(res("25343_0001_day.csv"))
        assertTrue(r.size >= 20)
        assertTrue(r.all { it.value in 0.0..5.0 })               // metres on the staff gauge
        assertEquals(15 * 60_000L, r[1].tMs - r[0].tMs)           // 15-minute readings
    }

    @Test
    fun timesAreUtcAndGapsAreSkipped() {
        val r = GaugeCsvParser.parse(res("with_gaps.csv"))
        assertEquals(3, r.size)
        assertEquals(Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), r[0].tMs)
        assertEquals(0.550, r.last().value, 1e-9)
    }

    @Test
    fun urlForStationAndSensor() {
        assertEquals("https://waterlevel.ie/data/day/25343_0001.csv", Opw.csvUrl(Opw.CASTLECONNELL, Opw.LEVEL))
    }
}
