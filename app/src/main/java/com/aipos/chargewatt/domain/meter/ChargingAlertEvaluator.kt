package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.UserPreferences
import kotlin.math.max

/**
 * Stateful per-session evaluator for charging speed alerts with warm-up grace period,
 * CV-taper suppression near full charge, and sustained hysteresis to prevent false alarms.
 */
class ChargingAlertEvaluator {

    companion object {
        const val PLUG_IN_WARMUP_MS = 15_000L
        const val SLOW_CHARGE_SUSTAIN_MS = 10_000L
        const val TARGET_SPEED_SUSTAIN_MS = 3_000L
        const val POWER_DROP_SUSTAIN_MS = 10_000L
        const val SLOW_CHARGE_MAX_SOC_PCT = 85
        const val POWER_DROP_MAX_SOC_PCT = 80
        const val POWER_DROP_RATIO = 0.50
        const val MIN_PEAK_FOR_DROP_WATTS = 15.0
        const val HIGH_TEMP_THRESHOLD_C = 40.0
        const val HIGH_TEMP_SUSTAIN_MS = 10_000L
    }

    private var sessionPlugInMs: Long = 0L
    private var slowChargeFired: Boolean = false
    private var targetSpeedFired: Boolean = false
    private var powerDropFired: Boolean = false
    private var chargeLimitFired: Boolean = false
    private var highTempFired: Boolean = false

    private var belowSlowSinceMs: Long? = null
    private var aboveTargetSinceMs: Long? = null
    private var droppedSinceMs: Long? = null
    private var highTempSinceMs: Long? = null

    private var lastSlowThreshold: Int = -1
    private var lastTargetThreshold: Int? = -1
    private var lastChargeLimitTarget: Int? = -1
    private var lastHighTempThreshold: Int = -1

    fun reset() {
        sessionPlugInMs = 0L
        slowChargeFired = false
        targetSpeedFired = false
        powerDropFired = false
        chargeLimitFired = false
        highTempFired = false
        belowSlowSinceMs = null
        aboveTargetSinceMs = null
        droppedSinceMs = null
        highTempSinceMs = null
    }

    fun evaluate(
        timestampEpochMs: Long,
        isCharging: Boolean,
        isFull: Boolean,
        levelPercent: Int,
        smoothedWatts: Double,
        peakWatts: Double,
        prefs: UserPreferences,
        tempCelsius: Double = 25.0,
    ): ChargingSpeedAlert? {
        if (!isCharging || isFull || !prefs.hasAnyAlertEnabled) {
            reset()
            return null
        }

        // Reset firing flags if user adjusted alert thresholds mid-session
        if (lastSlowThreshold != prefs.slowChargeThresholdWatts) {
            lastSlowThreshold = prefs.slowChargeThresholdWatts
            slowChargeFired = false
            belowSlowSinceMs = null
        }
        if (lastTargetThreshold != prefs.targetSpeedThresholdWatts) {
            lastTargetThreshold = prefs.targetSpeedThresholdWatts
            targetSpeedFired = false
            aboveTargetSinceMs = null
        }
        if (lastChargeLimitTarget != prefs.chargeLimitTargetPct) {
            lastChargeLimitTarget = prefs.chargeLimitTargetPct
            chargeLimitFired = false
        }
        if (lastHighTempThreshold != prefs.highTempThresholdCelsius) {
            lastHighTempThreshold = prefs.highTempThresholdCelsius
            highTempFired = false
            highTempSinceMs = null
        }

        if (sessionPlugInMs == 0L) {
            sessionPlugInMs = timestampEpochMs
        }

        // 0a. High Battery Temperature Warning (safety first — evaluated before warm-up)
        val tempThresholdC = prefs.highTempThresholdCelsius.toDouble()
        if (prefs.highTempAlertEnabled && !highTempFired) {
            if (tempCelsius >= tempThresholdC) {
                val since = highTempSinceMs ?: timestampEpochMs.also { highTempSinceMs = it }
                if (timestampEpochMs - since >= HIGH_TEMP_SUSTAIN_MS) {
                    highTempFired = true
                    return ChargingSpeedAlert.HighTemperatureWarning(
                        tempCelsius = tempCelsius,
                        thresholdCelsius = tempThresholdC,
                        timestampEpochMs = timestampEpochMs,
                    )
                }
            } else {
                highTempSinceMs = null
            }
        } else if (!prefs.highTempAlertEnabled) {
            highTempFired = false
            highTempSinceMs = null
        }

        // 0b. Charge Limit Reminder (e.g. 80% / 85% / 90% battery longevity target)
        val chargeLimitPct = prefs.chargeLimitTargetPct
        if (chargeLimitPct != null && !chargeLimitFired && levelPercent >= chargeLimitPct) {
            chargeLimitFired = true
            return ChargingSpeedAlert.ChargeLimitReached(
                currentLevelPct = levelPercent,
                targetLevelPct = chargeLimitPct,
                timestampEpochMs = timestampEpochMs,
            )
        }

        if (!prefs.speedAlertsEnabled) {
            belowSlowSinceMs = null
            aboveTargetSinceMs = null
            droppedSinceMs = null
            return null
        }

        // 1. Target Fast-Charge Speed Reached (evaluated immediately with short 3s sustain)
        val targetWatts = prefs.targetSpeedThresholdWatts
        if (targetWatts != null && !targetSpeedFired) {
            if (smoothedWatts >= targetWatts.toDouble()) {
                val since = aboveTargetSinceMs ?: timestampEpochMs.also { aboveTargetSinceMs = it }
                if (timestampEpochMs - since >= TARGET_SPEED_SUSTAIN_MS) {
                    targetSpeedFired = true
                    return ChargingSpeedAlert.TargetSpeedReached(
                        currentWatts = smoothedWatts,
                        targetWatts = targetWatts,
                        timestampEpochMs = timestampEpochMs,
                    )
                }
            } else {
                aboveTargetSinceMs = null
            }
        }

        val elapsedSincePlugMs = timestampEpochMs - sessionPlugInMs
        if (elapsedSincePlugMs < PLUG_IN_WARMUP_MS) {
            return null
        }

        // 2. Slow Charging Warning (suppressed during CV taper >= 85% SoC)
        if (!slowChargeFired && levelPercent < SLOW_CHARGE_MAX_SOC_PCT && prefs.slowChargeThresholdWatts > 0) {
            if (smoothedWatts < prefs.slowChargeThresholdWatts.toDouble()) {
                val since = belowSlowSinceMs ?: timestampEpochMs.also { belowSlowSinceMs = it }
                if (timestampEpochMs - since >= SLOW_CHARGE_SUSTAIN_MS) {
                    slowChargeFired = true
                    return ChargingSpeedAlert.SlowCharging(
                        currentWatts = smoothedWatts,
                        thresholdWatts = prefs.slowChargeThresholdWatts,
                        timestampEpochMs = timestampEpochMs,
                    )
                }
            } else {
                belowSlowSinceMs = null
            }
        } else {
            belowSlowSinceMs = null
        }

        // 3. Mid-Charge Power Drop Alert (>= 50% drop from meaningful peak below 80% SoC)
        val minPeak = max(MIN_PEAK_FOR_DROP_WATTS, prefs.slowChargeThresholdWatts * 1.5)
        if (prefs.speedDropAlertEnabled &&
            !powerDropFired &&
            levelPercent < POWER_DROP_MAX_SOC_PCT &&
            peakWatts >= minPeak
        ) {
            if (smoothedWatts <= peakWatts * POWER_DROP_RATIO) {
                val since = droppedSinceMs ?: timestampEpochMs.also { droppedSinceMs = it }
                if (timestampEpochMs - since >= POWER_DROP_SUSTAIN_MS) {
                    powerDropFired = true
                    return ChargingSpeedAlert.PowerDropDetected(
                        currentWatts = smoothedWatts,
                        peakWatts = peakWatts,
                        timestampEpochMs = timestampEpochMs,
                    )
                }
            } else {
                droppedSinceMs = null
            }
        } else {
            droppedSinceMs = null
        }

        return null
    }
}

