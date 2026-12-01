package dev.rowcoach.current

import dev.rowcoach.physics.Vec2

/**
 * The water's velocity (east/north, m/s) at a point on the river. Water speed is then
 * ground velocity − current, as before; only where the current vector comes from changes.
 */
interface RiverCurrentModel {
    /** Current at course chainage [chainageM], or anywhere if the model doesn't use position. */
    fun currentAt(chainageM: Double?): Vec2
}

/** The original model: one drift-measured vector used everywhere (no course, or off course). */
class UniformCurrent(val vector: Vec2) : RiverCurrentModel {
    override fun currentAt(chainageM: Double?) = vector

    companion object {
        val NONE = UniformCurrent(Vec2.ZERO)
    }
}
