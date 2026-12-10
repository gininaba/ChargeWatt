package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.UserPreferences
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargingAlertEvaluatorTest {

    private val enabledPrefs = UserPreferences(
        speedAlertsEnabled = true,
        slowChargeThresholdWatts = 10,
        targetSpeedThresholdWatts = 30,
        speedDropAlertEnabled = true,
    )

    @Test
    fun slowChargeAlert_waitsForWarmupAndSustain_thenFiresOnce() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L

        // During 15s plug-in warm-up: suppressed
        assertNull(evaluator.evaluate(t0, true, false, 50, 4.5, 4.5, enabledPrefs))
        assertNull(evaluator.evaluate(t0 + 14_000L, true, false, 50, 4.5, 4.5, enabledPrefs))

        // After warm-up, sustain timer starts at t0 + 16s
        assertNull(evaluator.evaluate(t0 + 16_000L, true, false, 50, 4.5, 4.5, enabledPrefs))
        assertNull(evaluator.evaluate(t0 + 25_000L, true, false, 50, 4.5, 4.5, enabledPrefs))

        // Sustained for >= 10s -> fires SlowCharging
        val alert = evaluator.evaluate(t0 + 26_500L, true, false, 50, 4.5, 4.5, enabledPrefs)
        assertTrue(alert is ChargingSpeedAlert.SlowCharging)

        // Does not fire repeatedly in the same plug session
        assertNull(evaluator.evaluate(t0 + 40_000L, true, false, 50, 4.5, 4.5, enabledPrefs))
    }

    @Test
    fun slowChargeAlert_suppressedAbove85PercentCvTaper() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L

        assertNull(evaluator.evaluate(t0, true, false, 88, 3.8, 3.8, enabledPrefs))
        assertNull(evaluator.evaluate(t0 + 20_000L, true, false, 88, 3.8, 3.8, enabledPrefs))
        assertNull(evaluator.evaluate(t0 + 35_000L, true, false, 88, 3.8, 3.8, enabledPrefs))
    }

    @Test
    fun targetSpeedAlert_firesAfter3SecondsSustained() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L

        assertNull(evaluator.evaluate(t0, true, false, 40, 34.0, 34.0, enabledPrefs))
        assertNull(evaluator.evaluate(t0 + 2_000L, true, false, 40, 34.0, 34.0, enabledPrefs))

        val alert = evaluator.evaluate(t0 + 3_500L, true, false, 40, 34.0, 34.0, enabledPrefs)
        assertTrue(alert is ChargingSpeedAlert.TargetSpeedReached)
    }

    @Test
    fun powerDropAlert_firesWhenPowerHalvesBelow80Percent() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val prefsNoTarget = enabledPrefs.copy(targetSpeedThresholdWatts = null)

        // Ramp to 40W past warm-up
        assertNull(evaluator.evaluate(t0, true, false, 45, 40.0, 40.0, prefsNoTarget))
        assertNull(evaluator.evaluate(t0 + 16_000L, true, false, 45, 40.0, 40.0, prefsNoTarget))

        // Sudden drop to 14W (<= 50% of 40W peak, still above 10W slow threshold)
        assertNull(evaluator.evaluate(t0 + 18_000L, true, false, 45, 14.0, 40.0, prefsNoTarget))
        val alert = evaluator.evaluate(t0 + 29_000L, true, false, 45, 14.0, 40.0, prefsNoTarget)
        assertTrue(alert is ChargingSpeedAlert.PowerDropDetected)
    }

    @Test
    fun unplugResetsSessionAlertState() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L

        assertNull(evaluator.evaluate(t0, true, false, 40, 35.0, 35.0, enabledPrefs))
        assertTrue(
            evaluator.evaluate(t0 + 3_500L, true, false, 40, 35.0, 35.0, enabledPrefs)
                is ChargingSpeedAlert.TargetSpeedReached
        )

        // Unplug clears state
        assertNull(evaluator.evaluate(t0 + 5_000L, false, false, 40, 2.0, 35.0, enabledPrefs))

        // Re-plug allows milestone to trigger again on the new session
        assertNull(evaluator.evaluate(t0 + 10_000L, true, false, 40, 35.0, 35.0, enabledPrefs))
        assertTrue(
            evaluator.evaluate(t0 + 13_500L, true, false, 40, 35.0, 35.0, enabledPrefs)
                is ChargingSpeedAlert.TargetSpeedReached
        )
    }
}

