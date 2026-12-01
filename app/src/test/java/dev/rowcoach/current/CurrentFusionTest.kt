package dev.rowcoach.current

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrentFusionTest {
    @Test
    fun nothingKnownGivesNull() = assertNull(CurrentFusion().estimate(0.0, null))

    @Test
    fun driftDominatesAVaguePrior() {
        val f = CurrentFusion()
        f.prior = UEstimate(0.2, 0.3, CurrentMethod.GAUGE)
        f.addDrift(UEstimate(0.45, 0.04, CurrentMethod.DRIFT), 0.0)
        val e = f.estimate(0.0, null)!!
        assertEquals(0.45, e.u, 0.01)
        assertEquals(CurrentMethod.DRIFT, e.method)
        assertTrue(e.sigma < 0.04)
    }

    @Test
    fun oldDriftYieldsToFreshPasses() {
        val f = CurrentFusion()
        f.addDrift(UEstimate(0.30, 0.04, CurrentMethod.DRIFT), 0.0)
        val passes = UEstimate(0.50, 0.06, CurrentMethod.PASSES)
        val early = f.estimate(60.0, passes)!!
        val late = f.estimate(3 * 3600.0, passes)!!
        assertTrue(early.u < 0.40)                 // fresh drift still weighs more
        assertTrue(late.u > early.u)               // three hours on, passes take over
        assertEquals(CurrentMethod.PASSES, late.method)
    }

    @Test
    fun equalEstimatesAverageAndShrinkSigma() {
        val f = CurrentFusion()
        f.addDrift(UEstimate(0.3, 0.05, CurrentMethod.DRIFT), 0.0)
        val e = f.estimate(0.0, UEstimate(0.5, 0.05, CurrentMethod.PASSES))!!
        assertEquals(0.4, e.u, 1e-9)
        assertEquals(0.05 / kotlin.math.sqrt(2.0), e.sigma, 1e-9)
    }
}
