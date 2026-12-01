package dev.rowcoach.course

/**
 * Derives the river centreline from the recorded lanes.
 *
 * The centreline is oriented **upstream** (boathouse → spin) and is what chainage, river
 * direction and the current profile are measured along. It's built by pairing each point of the
 * up lane with its nearest point on the (reversed) down lane and taking midpoints. Nearest-point
 * pairing, rather than pairing by fraction of length, keeps bends aligned even when one lane is
 * longer (the outside of a bend).
 */
object Centreline {
    const val SPACING_M = 5.0
    const val SMOOTH_HALF_WINDOW_M = 25.0

    fun build(upLane: Polyline?, downLane: Polyline?): Polyline {
        val up = upLane?.resample(SPACING_M)
        val downUpstream = downLane?.reversed()?.resample(SPACING_M)
        val raw = when {
            up != null && downUpstream != null -> midline(up, downUpstream)
            up != null -> up
            else -> downUpstream!!
        }
        return smooth(raw).resample(SPACING_M)
    }

    private fun midline(a: Polyline, b: Polyline): Polyline {
        var hint: Int? = null
        val mids = a.points.map { p ->
            val proj = b.project(p, hint)
            hint = proj.segment
            val pa = a.toLocal(p)
            val pb = a.toLocal(b.pointAt(proj.along))
            a.fromLocal((pa + pb) * 0.5)
        }
        return Polyline(mids)
    }

    /** Moving average over ±25 m: removes GPS jitter but keeps river bends (radius ≫ 25 m). */
    private fun smooth(p: Polyline): Polyline {
        val pts = p.points.map { p.toLocal(it) }
        val k = (SMOOTH_HALF_WINDOW_M / SPACING_M).toInt().coerceAtLeast(1)
        val out = pts.indices.map { i ->
            if (i == 0 || i == pts.lastIndex) pts[i]
            else {
                val lo = (i - k).coerceAtLeast(0)
                val hi = (i + k).coerceAtMost(pts.lastIndex)
                // Shrink the window symmetrically near the ends so the line isn't pulled inwards.
                val h = minOf(i - lo, hi - i)
                var e = 0.0; var n = 0.0
                for (j in i - h..i + h) { e += pts[j].e; n += pts[j].n }
                dev.rowcoach.physics.Vec2(e / (2 * h + 1), n / (2 * h + 1))
            }
        }
        return Polyline(out.map { p.fromLocal(it) })
    }
}
