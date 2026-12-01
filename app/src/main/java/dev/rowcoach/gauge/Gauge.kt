package dev.rowcoach.gauge

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * OPW hydrometric data (waterlevel.ie, CC-BY 4.0). Station 25343 is Castleconnell, beside the
 * club: sensor 0001 is water level on the staff gauge (m), 0002 is water temperature (°C).
 */
object Opw {
    const val CASTLECONNELL = "25343"
    const val LEVEL = "0001"
    const val TEMPERATURE = "0002"
    const val ATTRIBUTION = "River data: Office of Public Works, waterlevel.ie (CC BY 4.0)"

    /** Last ~24 h at 15-min resolution. The site also offers "week" and "month". */
    fun csvUrl(station: String, sensor: String, period: String = "day") =
        "https://waterlevel.ie/data/$period/${station}_$sensor.csv"
}

/** One reading: time in epoch milliseconds (UTC) and value. */
data class Reading(val tMs: Long, val value: Double)

object GaugeCsvParser {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /**
     * Parses `datetime,value` rows. Times on waterlevel.ie are UTC. Rows with a missing value or
     * that don't parse are skipped rather than failing the whole file.
     */
    fun parse(csv: String): List<Reading> = csv.lineSequence().mapNotNull { line ->
        val parts = line.trim().split(",")
        if (parts.size != 2) return@mapNotNull null
        val v = parts[1].toDoubleOrNull() ?: return@mapNotNull null
        val t = runCatching { LocalDateTime.parse(parts[0], fmt).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
            ?: return@mapNotNull null
        Reading(t, v)
    }.sortedBy { it.tMs }.toList()
}
