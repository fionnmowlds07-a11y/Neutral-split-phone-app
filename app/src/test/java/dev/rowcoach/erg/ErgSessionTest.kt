package dev.rowcoach.erg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErgSessionTest {
    private val e = ErgSession()

    private fun general(t: Double, elapsed: Double, dist: Double, state: Int = 1, type: Int = 3, duration: Int = 2000, durType: Int = 0x80) =
        e.onGeneral(Pm5.generalStatus(Pm5Packets.general(elapsed, dist, state = state, workoutType = type, duration = duration, durationType = durType))!!, t)

    private inline fun <reified T : ErgSession.Event> events() = e.events.filterIsInstance<T>()

    @Test fun waitsForTheFirstStroke() {
        general(0.0, 0.0, 0.0, state = 0)
        assertFalse(e.recording)
        assertTrue(e.events.isEmpty())
        general(1.0, 0.4, 1.2, state = 1)
        assertTrue(e.recording)
        assertEquals(1, events<ErgSession.Event.Started>().size)
        assertEquals("2000 m", e.live.workoutName)
    }

    @Test fun twoKFromStartToFinish() {
        general(0.0, 0.0, 0.0, state = 0)
        var t = 1.0
        var d = 0.0
        while (d < 2000) {
            d = minOf(2000.0, d + 4.6)
            general(t, t - 1, d)
            e.onStroke(Pm5.strokeData(Pm5Packets.stroke(t - 1, d, (t / 2).toInt()))!!, t)
            e.onStrokePower(Pm5.additionalStrokeData(Pm5Packets.strokePower(t - 1, 300, (t / 2).toInt()))!!, t)
            t += 1
        }
        general(t, t - 1, 2000.0, state = 10)
        val done = events<ErgSession.Event.Finished>().single().totals
        assertEquals(2000.0, done.distanceM, 1e-6)
        assertEquals(300.0, done.avgWatts!!, 1e-6)
        assertTrue(done.strokes > 200)
        assertFalse(e.recording)
        // The PM5 keeps showing the finished workout: no second session.
        general(t + 1, t - 1, 2000.0, state = 1)
        assertEquals(1, events<ErgSession.Event.Started>().size)
    }

    @Test fun intervalsAddUpAcrossResetsAndRestsDontCountAsWork() {
        // 2 × 500 m: the PM5 clock and distance start from zero each interval.
        general(0.0, 0.0, 0.0, state = 0, type = 7, duration = 500)
        general(1.0, 0.5, 2.0, state = 5, type = 7, duration = 500)
        general(100.0, 99.0, 500.0, state = 5, type = 7, duration = 500)
        general(101.0, 100.0, 500.0, state = 9, type = 7, duration = 500) // work → rest
        e.onSplit(Pm5.splitData(Pm5Packets.split(100.0, 99.0, 500, type = 1, number = 1, restSec = 60))!!, 101.0)
        e.onSplit2(Pm5.additionalSplitData(Pm5Packets.split2(1, 30, 320, hr = 170))!!)
        general(130.0, 129.0, 500.0, state = 3, type = 7, duration = 500) // clock runs through rest
        general(161.0, 0.5, 1.5, state = 5, type = 7, duration = 500) // second interval
        general(260.0, 98.0, 500.0, state = 5, type = 7, duration = 500)
        e.onSplit(Pm5.splitData(Pm5Packets.split(98.0, 98.0, 500, type = 1, number = 2))!!, 260.0)
        general(261.0, 98.0, 500.0, state = 10, type = 7, duration = 500)

        val pieces = events<ErgSession.Event.Piece>().map { it.piece }
        assertEquals(2, pieces.size)
        assertEquals(500.0, pieces[0].target, 0.0)
        assertEquals(99.0, pieces[0].durationSec, 1e-6)
        assertEquals(320, pieces[0].watts)
        assertEquals(49.5, pieces[0].strokes, 1e-6)
        assertEquals(0.0, pieces[0].startSec, 1e-6)
        assertEquals(160.0, pieces[1].startSec, 1e-6) // interval 2 began on the rest → work change
        assertNull(pieces[1].watts) // no 0x38 before the session closed

        val totals = events<ErgSession.Event.Finished>().single().totals
        assertEquals(1000.0, totals.distanceM, 1e-6)
        assertEquals(197.0, totals.workSec, 1.0)
        assertEquals(260.0, totals.durationSec, 1e-6)
        assertEquals("500 m intervals", totals.workoutName)
    }

    @Test fun connectingMidWorkoutKeepsWhatWasAlreadyRowed() {
        general(0.0, 300.0, 1200.0, state = 1, type = 0)
        assertTrue(e.recording)
        general(1.0, 301.0, 1204.0, state = 1, type = 0)
        assertEquals(1204.0, e.live.sessionDistanceM, 1e-6)
        assertEquals("Just row", e.live.workoutName)
    }

    @Test fun endingInTheAppWaitsForThePm5ToResetBeforeRecordingAgain() {
        general(0.0, 1.0, 3.0, state = 1, type = 0)
        e.end(5.0)
        assertEquals(1, events<ErgSession.Event.Finished>().size)
        general(6.0, 6.0, 20.0, state = 1, type = 0)
        assertFalse(e.recording)
        general(7.0, 0.0, 0.0, state = 0, type = 0) // reset on the monitor
        general(8.0, 0.3, 1.0, state = 1, type = 0)
        assertTrue(e.recording)
        assertEquals(2, events<ErgSession.Event.Started>().size)
    }

    @Test fun summaryClosesTheSessionAndIsPassedOn() {
        general(0.0, 1.0, 3.0, state = 1, type = 4, duration = 120_000, durType = 0)
        assertEquals("20:00", e.live.workoutName)
        e.onSummary(Pm5.workoutSummary(Pm5Packets.summary(1200.0, 5012.0, 22, avgHr = 150))!!, 1201.0)
        assertNotNull(events<ErgSession.Event.Finished>().singleOrNull())
        assertEquals(150, events<ErgSession.Event.Summary>().single().summary.avgHeartRate)
    }

    @Test fun samplesOnlyWhileRecordingAndZeroWhenStopped() {
        assertNull(e.sample(0.0))
        general(0.0, 0.5, 2.0, state = 1, type = 0)
        e.onStroke(Pm5.strokeData(Pm5Packets.stroke(0.5, 2.0, 1))!!, 0.0)
        e.onAdditional(Pm5.additionalStatus(Pm5Packets.additional(0.5, 4.2, 26, hr = 140, pace = 119.0))!!, 0.5)
        val moving = e.sample(1.0)!!
        assertEquals(4.2, moving.speedMps, 1e-9)
        assertEquals(26, moving.spm)
        assertEquals(140, moving.heartRate)
        val stopped = e.sample(10.0)!!
        assertEquals(0.0, stopped.speedMps, 0.0)
        assertNull(stopped.spm)
    }

    @Test fun ratio() {
        e.onStroke(Pm5.strokeData(Pm5Packets.stroke(1.0, 5.0, 1, driveTime = 0.8, recovery = 1.6))!!, 1.0)
        assertEquals(2.0, e.live.ratio!!, 1e-9)
    }
}
