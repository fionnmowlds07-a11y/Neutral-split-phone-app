package dev.rowcoach.workout

import dev.rowcoach.physics.formatElapsed
import kotlin.math.roundToInt

enum class PieceKind { DISTANCE, TIME, OPEN }

/** One piece: [amount] is metres (DISTANCE) or seconds (TIME); ignored for OPEN. */
data class Interval(val kind: PieceKind, val amount: Double, val restSec: Int) {
    fun label(): String = when (kind) {
        PieceKind.DISTANCE -> "%.0f m".format(amount)
        PieceKind.TIME -> formatElapsed(amount)
        PieceKind.OPEN -> "Piece"
    }
}

/** [reps] identical pieces with [restSec] rest after each (0 = open rest, wait for GO). */
data class Block(val reps: Int, val kind: PieceKind, val amount: Double, val restSec: Int)

data class Workout(val name: String, val blocks: List<Block>) {
    val intervals: List<Interval>
        get() = blocks.flatMap { b -> List(b.reps) { Interval(b.kind, b.amount, b.restSec) } }

    /** e.g. "6 × 500 m / 2:00 r" or "2000 m" or "3 × 10:00 / 3:00 r + 1000 m". */
    fun summary(): String {
        val single = intervals.size == 1
        return blocks.joinToString(" + ") { b ->
            val piece = Interval(b.kind, b.amount, b.restSec).label()
            val reps = if (b.reps > 1) "${b.reps} × " else ""
            val rest = when {
                single -> ""
                b.restSec == 0 -> " / open r"
                else -> " / ${formatElapsed(b.restSec.toDouble())} r"
            }
            reps + piece + rest
        }
    }

    fun encode(): String =
        name.replace(Regex("[|\n;]"), " ") + "|" +
            blocks.joinToString(";") { "${it.kind.name[0]},${it.amount},${it.restSec},${it.reps}" }

    companion object {
        fun decode(s: String): Workout? = runCatching {
            val (name, body) = s.split("|", limit = 2)
            val blocks = body.split(";").filter { it.isNotBlank() }.map { part ->
                val (k, amount, rest, reps) = part.split(",")
                val kind = when (k) { "D" -> PieceKind.DISTANCE; "T" -> PieceKind.TIME; else -> PieceKind.OPEN }
                Block(reps.toInt(), kind, amount.toDouble(), rest.toInt())
            }
            if (blocks.isEmpty()) null else Workout(name, blocks)
        }.getOrNull()

        private fun d(reps: Int, m: Int, rest: Int) = Block(reps, PieceKind.DISTANCE, m.toDouble(), rest)
        private fun t(reps: Int, sec: Int, rest: Int) = Block(reps, PieceKind.TIME, sec.toDouble(), rest)

        val PRESETS = listOf(
            Workout("2k", listOf(d(1, 2000, 0))),
            Workout("1k", listOf(d(1, 1000, 0))),
            Workout("500 m", listOf(d(1, 500, 0))),
            Workout("8 × 250 m", listOf(d(8, 250, 90))),
            Workout("6 × 500 m", listOf(d(6, 500, 120))),
            Workout("4 × 1000 m", listOf(d(4, 1000, 180))),
            Workout("3 × 2000 m", listOf(d(3, 2000, 300))),
            Workout("20 min", listOf(t(1, 1200, 0))),
            Workout("3 × 10 min", listOf(t(3, 600, 180))),
            Workout("2 × 20 min", listOf(t(2, 1200, 240))),
            Workout("10 × 1 min on / 1 min off", listOf(t(10, 60, 60))),
        )
    }
}

/**
 * Parses a duration typed by the cox: "10" = 10 min, "1.5" = 90 s, "1:30" = 90 s,
 * "1:02:03" = 1 h 2 min 3 s. Returns whole seconds, or null if unreadable.
 */
fun parseDurationSec(text: String): Int? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val parts = t.split(":")
    return runCatching {
        when (parts.size) {
            1 -> (t.toDouble() * 60).roundToInt()
            2 -> parts[0].toInt() * 60 + parts[1].toDouble().roundToInt()
            3 -> parts[0].toInt() * 3600 + parts[1].toInt() * 60 + parts[2].toDouble().roundToInt()
            else -> null
        }
    }.getOrNull()?.takeIf { it >= 0 }
}
