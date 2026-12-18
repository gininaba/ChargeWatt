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

    @Test
    fun chargeLimitAlert_firesOnceWhenTargetPercentReached_andResetsWhenTargetChanges() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val prefs80 = enabledPrefs.copy(
            targetSpeedThresholdWatts = null,
            chargeLimitTargetPct = 80,
        )

        assertNull(evaluator.evaluate(t0, true, false, 79, 25.0, 25.0, prefs80))
        val alert80 = evaluator.evaluate(t0 + 1_000L, true, false, 80, 25.0, 25.0, prefs80)
        assertTrue(alert80 is ChargingSpeedAlert.ChargeLimitReached)

        // Does not repeat at 81%
        assertNull(evaluator.evaluate(t0 + 2_000L, true, false, 81, 25.0, 25.0, prefs80))

        // Raising target to 85% arms alert again for 85%
        val prefs85 = prefs80.copy(chargeLimitTargetPct = 85)
        assertNull(evaluator.evaluate(t0 + 3_000L, true, false, 84, 25.0, 25.0, prefs85))
        val alert85 = evaluator.evaluate(t0 + 4_000L, true, false, 85, 25.0, 25.0, prefs85)
        assertTrue(alert85 is ChargingSpeedAlert.ChargeLimitReached)
    }

    @Test
    fun highTempAlert_requires10SecondsSustainedAboveConfiguredThreshold_andRearmsOnChange() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val prefs40 = enabledPrefs.copy(
            targetSpeedThresholdWatts = null,
            highTempAlertEnabled = true,
            highTempThresholdCelsius = 40,
        )

        // Brief spike below 10s resets if temperature cools below 40°C
        assertNull(evaluator.evaluate(t0, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 41.0))
        assertNull(evaluator.evaluate(t0 + 5_000L, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 38.5))

        // Sustained >= 40.0°C for 10s triggers warning
        assertNull(evaluator.evaluate(t0 + 6_000L, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 40.2))
        assertNull(evaluator.evaluate(t0 + 15_000L, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 40.5))
        val alert = evaluator.evaluate(t0 + 16_500L, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 40.6)
        assertTrue(alert is ChargingSpeedAlert.HighTemperatureWarning)

        // Fires once per charging session at the same threshold
        assertNull(evaluator.evaluate(t0 + 30_000L, true, false, 50, 25.0, 25.0, prefs40, tempCelsius = 41.0))

        // Lowering threshold to 38°C mid-session re-arms the alert for the new target
        val prefs38 = prefs40.copy(highTempThresholdCelsius = 38)
        assertNull(evaluator.evaluate(t0 + 31_000L, true, false, 50, 25.0, 25.0, prefs38, tempCelsius = 38.4))
        val alert38 = evaluator.evaluate(t0 + 42_000L, true, false, 50, 25.0, 25.0, prefs38, tempCelsius = 38.6)
        assertTrue(alert38 is ChargingSpeedAlert.HighTemperatureWarning)
    }

    @Test
    fun highTempAlert_firesIndependentlyWhenSpeedAlertsDisabled() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val safetyOnlyPrefs = UserPreferences(
            speedAlertsEnabled = false,
            highTempAlertEnabled = true,
            highTempThresholdCelsius = 38,
        )

        assertNull(evaluator.evaluate(t0, true, false, 50, 25.0, 25.0, safetyOnlyPrefs, tempCelsius = 38.5))
        assertNull(evaluator.evaluate(t0 + 9_000L, true, false, 50, 25.0, 25.0, safetyOnlyPrefs, tempCelsius = 38.7))
        val alert = evaluator.evaluate(t0 + 10_500L, true, false, 50, 25.0, 25.0, safetyOnlyPrefs, tempCelsius = 39.0)
        assertTrue(alert is ChargingSpeedAlert.HighTemperatureWarning)
    }

    @Test
    fun chargeLimitAlert_firesIndependentlyWhenSpeedAlertsDisabled() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val limitOnlyPrefs = UserPreferences(
            speedAlertsEnabled = false,
            highTempAlertEnabled = false,
            chargeLimitTargetPct = 80,
        )

        assertNull(evaluator.evaluate(t0, true, false, 79, 25.0, 25.0, limitOnlyPrefs))
        val alert = evaluator.evaluate(t0 + 1_000L, true, false, 80, 25.0, 25.0, limitOnlyPrefs)
        assertTrue(alert is ChargingSpeedAlert.ChargeLimitReached)
    }

    @Test
    fun speedAlerts_doNotFireWhenOnlyHighTempAlertEnabled() {
        val evaluator = ChargingAlertEvaluator()
        val t0 = 1_000_000L
        val safetyOnlyPrefs = UserPreferences(
            speedAlertsEnabled = false,
            highTempAlertEnabled = true,
            highTempThresholdCelsius = 40,
            slowChargeThresholdWatts = 10,
            targetSpeedThresholdWatts = 30,
            speedDropAlertEnabled = true,
        )

        // Slow charging (4W < 10W) past warm-up + sustain must NOT fire while speedAlertsEnabled = false
        assertNull(evaluator.evaluate(t0, true, false, 50, 4.0, 4.0, safetyOnlyPrefs, tempCelsius = 32.0))
        assertNull(evaluator.evaluate(t0 + 16_000L, true, false, 50, 4.0, 4.0, safetyOnlyPrefs, tempCelsius = 32.0))
        assertNull(evaluator.evaluate(t0 + 30_000L, true, false, 50, 4.0, 4.0, safetyOnlyPrefs, tempCelsius = 32.0))

        // Target speed (35W >= 30W) must NOT fire either
        assertNull(evaluator.evaluate(t0 + 31_000L, true, false, 50, 35.0, 35.0, safetyOnlyPrefs, tempCelsius = 32.0))
        assertNull(evaluator.evaluate(t0 + 36_000L, true, false, 50, 35.0, 35.0, safetyOnlyPrefs, tempCelsius = 32.0))
    }
}

