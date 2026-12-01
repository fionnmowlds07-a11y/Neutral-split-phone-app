package dev.rowcoach.current

import dev.rowcoach.physics.Vec2
import org.junit.Assert.assertEquals
import org.junit.Test

class UniformCurrentTest {
    @Test
    fun sameEverywhere() {
        val c = UniformCurrent(Vec2(0.1, -0.4))
        assertEquals(c.currentAt(null), c.currentAt(1234.0))
        assertEquals(Vec2.ZERO, UniformCurrent.NONE.currentAt(5.0))
    }
}
