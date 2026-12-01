package dev.rowcoach.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutEngineTest {
    /**
     * Simulates a boat moving at [speed] m/s over ground (water = ground + 0.4 m/s) at 24 spm,
     * with GPS-style updates every [dt] seconds.
     */
    private class Boat(var speed: Double = 4.0, val dt: Double = 1.0) {
        var t = 1000.0
        var g = 0.0
        var w = 0.0
        var s = 0.0
        fun p() = Progress(t, g, w, s)
        fun step(e: WorkoutEngine) {
            t += dt; g += speed * dt; w += (speed + 0.4) * dt; s += 24.0 / 60 * dt
            e.update(p())
        }
        fun run(e: WorkoutEngine, seconds: Double) { repeat((seconds / dt).toInt()) { step(e) } }
    }

    @Test
    fun singleDistancePieceEndsAtExactCrossing() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0, dt = 1.0)
        e.arm(Workout("500", listOf(Block(1, PieceKind.DISTANCE, 500.0, 0))))
        e.go(b.p())
        b.run(e, 130.0)
        val done = e.state as WState.Done
        val r = done.results.single()
        assertEquals(125.0, r.durationSec, 1e-6) // 500 m at 4 m/s, interpolated between fixes
        assertEquals(500.0, r.groundM, 1e-6)
        assertEquals(550.0, r.waterM, 1e-6)
        assertEquals(125.0, r.groundSplit!!, 1e-6)
        assertEquals(24.0, r.avgSpm!!, 1e-6)
        assertTrue(Cue.GO in e.cues && Cue.WORKOUT_END in e.cues)
    }

    @Test
    fun crossingBetweenSlowFixesIsInterpolated() {
        val e = WorkoutEngine()
        val b = Boat(speed = 3.7, dt = 1.0) // 500 / 3.7 = 135.135… s, not on a fix
        e.arm(Workout("500", listOf(Block(1, PieceKind.DISTANCE, 500.0, 0))))
        e.go(b.p())
        b.run(e, 140.0)
        assertEquals(500 / 3.7, (e.state as WState.Done).results.single().durationSec, 1e-6)
    }

    @Test
    fun waterDistanceBasis() {
        val e = WorkoutEngine().apply { useWaterDistance = true }
        val b = Boat(speed = 4.0)
        e.arm(Workout("500", listOf(Block(1, PieceKind.DISTANCE, 500.0, 0))))
        e.go(b.p())
        b.run(e, 130.0)
        // Through the water the boat does 4.4 m/s.
        assertEquals(500 / 4.4, (e.state as WState.Done).results.single().durationSec, 1e-6)
    }

    @Test
    fun timedPiece() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0, dt = 0.25)
        e.arm(Workout("1 min", listOf(Block(1, PieceKind.TIME, 60.0, 0))))
        e.go(b.p())
        b.run(e, 61.0)
        val r = (e.state as WState.Done).results.single()
        assertEquals(60.0, r.durationSec, 1e-6)
        assertEquals(240.0, r.groundM, 1e-6)
    }

    @Test
    fun intervalsWithRestAutoStartNextPiece() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0, dt = 0.25)
        e.arm(Workout("3x500", listOf(Block(3, PieceKind.DISTANCE, 500.0, 60))))
        e.go(b.p())
        b.run(e, 126.0)
        val rest = e.state as WState.Rest
        assertEquals(1, rest.nextIndex)
        assertTrue(rest.remaining!! in 58.0..60.0)
        e.cues.clear()
        b.run(e, 60.0) // rest ends at 185 s → piece 2 under way
        assertTrue(e.state is WState.Work)
        assertEquals(3, e.cues.count { it == Cue.TICK }) // 3-2-1 before GO
        assertTrue(Cue.GO in e.cues)
        b.run(e, 400.0)
        val done = e.state as WState.Done
        assertEquals(3, done.results.size)
        // Piece 2 starts exactly 60 s after piece 1 finished.
        assertEquals(done.results[0].startT + 125.0 + 60.0, done.results[1].startT, 1e-6)
        done.results.forEach { assertEquals(125.0, it.durationSec, 1e-6) }
    }

    @Test
    fun countdownThenGo() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0, dt = 0.25)
        e.arm(Workout("500", listOf(Block(1, PieceKind.DISTANCE, 500.0, 0))))
        e.go(b.p(), countdownSec = 10)
        b.run(e, 5.0)
        assertTrue(e.state is WState.Countdown)
        b.run(e, 6.0)
        val w = e.state as WState.Work
        assertEquals(1.0, w.elapsed, 1e-6)
        assertEquals(3, e.cues.count { it == Cue.TICK })
    }

    @Test
    fun openRestWaitsForGo() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0)
        e.arm(Workout("2x250", listOf(Block(2, PieceKind.DISTANCE, 250.0, 0))))
        e.go(b.p())
        b.run(e, 300.0)
        val rest = e.state as WState.Rest
        assertNull(rest.remaining)
        e.skipRest(b.p())
        b.run(e, 70.0)
        assertEquals(2, (e.state as WState.Done).results.size)
    }

    @Test
    fun justRowOpenPieces() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0)
        e.openPiece(b.p())
        b.run(e, 90.0)
        val w = e.state as WState.Work
        assertNull(w.remaining)
        e.endPiece(b.p())
        val idle = e.state as WState.Idle
        assertEquals(90.0, idle.last!!.durationSec, 1e-6)
        assertEquals(360.0, idle.last!!.groundM, 1e-6)
        e.openPiece(b.p())
        b.run(e, 30.0)
        e.endPiece(b.p())
        assertEquals(1, (e.state as WState.Idle).last!!.index)
        assertEquals(2, e.finished.size)
    }

    @Test
    fun endWorkoutKeepsPartialPiece() {
        val e = WorkoutEngine()
        val b = Boat(speed = 4.0)
        e.arm(Workout("4x1k", listOf(Block(4, PieceKind.DISTANCE, 1000.0, 120))))
        e.go(b.p())
        b.run(e, 260.0) // piece 1 done at 250 s, resting
        e.skipRest(b.p())
        b.run(e, 50.0)
        e.endWorkout(b.p())
        val done = e.state as WState.Done
        assertEquals(2, done.results.size)
        assertEquals(200.0, done.results[1].groundM, 1e-6)
        assertEquals(1, e.cues.count { it == Cue.WORKOUT_END })
    }

    @Test
    fun encodeDecodeAndSummary() {
        val w = Workout("Mixed", listOf(Block(3, PieceKind.TIME, 600.0, 180), Block(1, PieceKind.DISTANCE, 1000.0, 0)))
        assertEquals(w, Workout.decode(w.encode()))
        assertEquals("3 × 10:00 / 3:00 r + 1000 m / open r", w.summary())
        assertEquals("6 × 500 m / 2:00 r", Workout.PRESETS.first { it.name == "6 × 500 m" }.summary())
        assertEquals("2000 m", Workout.PRESETS.first().summary())
        assertNull(Workout.decode("garbage"))
        Workout.PRESETS.forEach { assertEquals(it, Workout.decode(it.encode())) }
    }

    @Test
    fun durationParsing() {
        assertEquals(600, parseDurationSec("10"))
        assertEquals(90, parseDurationSec("1.5"))
        assertEquals(90, parseDurationSec("1:30"))
        assertEquals(3723, parseDurationSec("1:02:03"))
        assertEquals(0, parseDurationSec("0"))
        assertNull(parseDurationSec("abc"))
        assertNull(parseDurationSec(""))
    }
}
