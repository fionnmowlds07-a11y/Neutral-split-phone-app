package dev.rowcoach.current

import dev.rowcoach.course.Course
import dev.rowcoach.course.Heading
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Estimates today's current without stopping, from going up and coming down the same stretch.
 *
 * Over ground, a boat moving through the water at v goes v − c upstream and v + c downstream,
 * so for matched effort c = (v_down − v_up) / 2. Per [binM] of chainage we average the
 * along-river speed and stroke rate of each pass; when the latest up and down passes of a bin
 * are at similar rate (within [maxSpmDiff]) and not too far apart in time, they give one
 * estimate of U·k(s), i.e. of U after dividing by the shape.
 *
 * Stroke rate is the effort proxy. It's rough — pressure varies at the same rate — which is why
 * pair estimates are averaged over many bins and fused with drifts rather than trusted alone.
 */
class PassPairEstimator(
    private val course: Course,
    private val shape: ShapeProfile,
    private val binM: Double = 250.0,
    private val maxSpmDiff: Double = 2.0,
    private val maxPairAgeSec: Double = 45 * 60.0,
    private val windowSec: Double = 60 * 60.0,
) {
    data class BinPass(val heading: Heading, val tEnd: Double, val speed: Double, val spm: Double, val durationSec: Double)
    /** One matched up/down pair: [uk] is the measured local current U·k(s) at [chainageM]; [u] = uk / k(s). */
    data class Pair(val t: Double, val bin: Int, val chainageM: Double, val uk: Double, val u: Double)

    private val nBins = maxOf(1, Math.ceil(course.lengthM / binM).toInt())
    private val latest = Array(nBins) { mutableMapOf<Heading, BinPass>() }
    val pairs = mutableListOf<Pair>()

    // Accumulator for the bin/heading the boat is in now.
    private var accBin = -1
    private var accHeading = Heading.UNKNOWN
    private var accT0 = 0.0; private var accT1 = 0.0
    private var sumV = 0.0; private var sumSpm = 0.0; private var n = 0

    /**
     * Feed one tracker update. [alongRiverMps] is + upstream. Returns a new pair estimate when a
     * pass through a bin completes and matches the other direction, else null.
     */
    fun update(t: Double, chainageM: Double, alongRiverMps: Double, spm: Double?, heading: Heading, onCourse: Boolean): Pair? {
        val bin = (chainageM / binM).toInt()
        val inRange = onCourse && bin in 0 until nBins && heading != Heading.UNKNOWN
        if (!inRange || bin != accBin || heading != accHeading) {
            val done = flush()
            accBin = if (inRange) bin else -1; accHeading = heading
            accT0 = t; accT1 = t; sumV = 0.0; sumSpm = 0.0; n = 0
            if (inRange) add(t, alongRiverMps, spm)
            return done
        }
        add(t, alongRiverMps, spm)
        return null
    }

    private fun add(t: Double, v: Double, spm: Double?) {
        // Only steady rowing counts: paddling at 18 spm vs firm at 28 isn't comparable effort anyway.
        if (spm == null || spm < 14 || abs(v) < 1.0) return
        sumV += abs(v); sumSpm += spm; n++; accT1 = t
    }

    private fun flush(): Pair? {
        if (accBin < 0 || n < 3) return null
        val dur = accT1 - accT0
        val speed = sumV / n
        // Need most of the bin covered, or the average is of a fragment (e.g. just after the spin).
        if (dur * speed < 0.6 * binM) return null
        val pass = BinPass(accHeading, accT1, speed, sumSpm / n, dur)
        latest[accBin][accHeading] = pass
        val other = latest[accBin][if (accHeading == Heading.UP) Heading.DOWN else Heading.UP] ?: return null
        if (abs(other.spm - pass.spm) > maxSpmDiff || abs(other.tEnd - pass.tEnd) > maxPairAgeSec) return null
        val up = if (pass.heading == Heading.UP) pass else other
        val down = if (pass.heading == Heading.DOWN) pass else other
        val centre = (accBin + 0.5) * binM
        val uk = (down.speed - up.speed) / 2
        return Pair(pass.tEnd, accBin, centre, uk, uk / shape.at(centre)).also { pairs += it }
    }

    /** Combined estimate from pairs in the last [windowSec], or null with fewer than 2 pairs. */
    fun estimate(now: Double): UEstimate? {
        val recent = pairs.filter { now - it.t <= windowSec }
        if (recent.size < 2) return null
        val mean = recent.map { it.u }.average()
        val sd = sqrt(recent.sumOf { (it.u - mean) * (it.u - mean) } / (recent.size - 1))
        // Neighbouring bins of the same passes aren't independent; be conservative.
        val sigma = (sd / sqrt(recent.size / 3.0)).coerceAtLeast(0.05)
        return UEstimate(mean, sigma, CurrentMethod.PASSES)
    }
}
