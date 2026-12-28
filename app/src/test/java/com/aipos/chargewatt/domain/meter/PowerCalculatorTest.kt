package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PowerCalculatorTest {

    @Test
    fun normalizeCurrentMa_autoDetectsMicroampsWhenCharging() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 4_690_000L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
        )
        assertEquals(4690.0, result, 0.01)
    }

    @Test
    fun normalizeCurrentMa_alignsNegativeSignWhenDischarging() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 350_000L,
            isCharging = false,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
        )
        assertEquals(-350.0, result, 0.01)
    }

    @Test
    fun normalizeCurrentMa_respectsInvertPolarityAndMilliampOverride() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 2_400L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.MILLIAMPS,
            invertPolarity = true,
        )
        assertEquals(-2400.0, result, 0.01)
    }

    @Test
    fun normalizeCurrentMa_stickyAutoMicroampLatchPreventsTrickleSpike() {
        val unlatched = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 8_500L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
            autoMicroampLatch = false,
        )
        val latched = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 8_500L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
            autoMicroampLatch = true,
        )
        assertEquals(8500.0, unlatched, 0.01)
        assertEquals(8.5, latched, 0.01)
    }

    @Test
    fun normalizeCurrentMa_fullBatteryLowCurrentTreatedAsMicroamps() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = 4_500L,
            isCharging = false,
            isFull = true,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
        )
        assertEquals(4.5, result, 0.01)
    }

    @Test
    fun normalizeCurrentMa_preservesNegativeNetDrainWhilePluggedIn() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = -350_000L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = false,
        )
        assertEquals(-350.0, result, 0.01)
    }

    @Test
    fun normalizeCurrentMa_invertPolarityFlipsNegativeChargingKernelToPositive() {
        val result = PowerCalculator.normalizeCurrentMa(
            rawCurrent = -2_400_000L,
            isCharging = true,
            isFull = false,
            unitMode = CurrentUnitMode.AUTO,
            invertPolarity = true,
        )
        assertEquals(2400.0, result, 0.01)
    }

    @Test
    fun computeWatts_scalesCorrectlyForSingleAndDualCell() {
        val singleCell = PowerCalculator.computeWatts(
            voltageVolts = 4.30,
            currentMa = 5_000.0,
            cellMultiplier = 1,
        )
        val dualCell = PowerCalculator.computeWatts(
            voltageVolts = 4.30,
            currentMa = 5_000.0,
            cellMultiplier = 2,
        )
        assertEquals(21.5, singleCell, 0.001)
        assertEquals(43.0, dualCell, 0.001)
    }

    @Test
    fun integrateEnergyWh_usesTrapezoidalRule() {
        // 36W steady for 30 seconds = 36 * (30 / 3600) = 0.30 Wh
        val steady = PowerCalculator.integrateEnergyWh(
            previousWatts = 36.0,
            currentWatts = 36.0,
            deltaMs = 30_000L,
        )
        assertEquals(0.30, steady, 0.0001)

        // Ramp from 20W to 40W over 60s -> avg 30W * (60/3600) = 0.50 Wh
        val ramp = PowerCalculator.integrateEnergyWh(
            previousWatts = 20.0,
            currentWatts = 40.0,
            deltaMs = 60_000L,
        )
        assertEquals(0.50, ramp, 0.0001)
    }

    @Test
    fun classifyChargingPhaseAndThermalZones() {
        assertEquals(
            ChargingPhase.TURBO_FAST,
            PowerCalculator.classifyChargingPhase(true, false, PlugSource.AC, 42.8),
        )
        assertEquals(
            ChargingPhase.WIRELESS,
            PowerCalculator.classifyChargingPhase(true, false, PlugSource.WIRELESS, 15.0),
        )
        assertEquals(
            ChargingPhase.DISCHARGING,
            PowerCalculator.classifyChargingPhase(false, false, PlugSource.UNPLUGGED, 3.2),
        )
        assertEquals(
            ChargingPhase.PLUGGED_IDLE,
            PowerCalculator.classifyChargingPhase(false, false, PlugSource.AC, 0.5),
        )
        assertEquals(
            ChargingPhase.PLUGGED_IDLE,
            PowerCalculator.classifyChargingPhase(true, false, PlugSource.USB, 1.5, currentMa = -350.0),
        )
        assertEquals(ThermalZone.COLD, PowerCalculator.classifyThermalZone(12.0))
        assertEquals(ThermalZone.OPTIMAL, PowerCalculator.classifyThermalZone(34.2))
        assertEquals(ThermalZone.WARM, PowerCalculator.classifyThermalZone(39.5))
        assertEquals(ThermalZone.HOT, PowerCalculator.classifyThermalZone(44.1))
    }

    @Test
    fun selectAutoScale_stepsUpWhenPowerExceedsDial() {
        assertEquals(GaugeScale.SCALE_60, PowerCalculator.selectAutoScale(42.8, GaugeScale.SCALE_30))
        assertEquals(GaugeScale.SCALE_120, PowerCalculator.selectAutoScale(68.5, GaugeScale.SCALE_60))
        assertEquals(GaugeScale.SCALE_30, PowerCalculator.selectAutoScale(18.0, GaugeScale.SCALE_30))
    }

    @Test
    fun estimateFullCapacityAndTimeToFull() {
        val estCap = PowerCalculator.estimateFullCapacityMah(
            chargeCounterUah = 3_900_000L,
            levelPercent = 78,
        )
        assertEquals(5000, estCap)

        val osTime = PowerCalculator.estimateTimeToFullMinutes(
            isCharging = true,
            isFull = false,
            osChargeTimeRemainingMs = 19 * 60_000L,
            levelPercent = 78,
            currentMa = 4_690.0,
            estimatedFullCapacityMah = 5000,
            designCapacityMah = 5000,
        )
        assertEquals(19, osTime)

        val unplugged = PowerCalculator.estimateTimeToFullMinutes(
            isCharging = false,
            isFull = false,
            osChargeTimeRemainingMs = 19 * 60_000L,
            levelPercent = 78,
            currentMa = 400.0,
            estimatedFullCapacityMah = 5000,
            designCapacityMah = 5000,
        )
        assertNull(unplugged)
    }

    @Test
    fun formatTemperature_convertsToFahrenheit() {
        assertEquals(34.2, PowerCalculator.formatTemperature(34.2, TemperatureUnit.CELSIUS), 0.001)
        assertEquals(93.56, PowerCalculator.formatTemperature(34.2, TemperatureUnit.FAHRENHEIT), 0.01)
    }

    @Test
    fun computeSessionAnalytics_calculatesChargeRateAndTimeAboveThreshold() {
        val t0 = 1_000_000L
        val samples = listOf(
            TelemetryPoint(t0, 45.0, 4.2, 5000.0, 36.0, 20),
            TelemetryPoint(t0 + 60_000L, 44.0, 4.2, 4900.0, 40.5, 24),
            TelemetryPoint(t0 + 180_000L, 28.0, 4.3, 3200.0, 41.2, 30),
            TelemetryPoint(t0 + 300_000L, 22.0, 4.3, 2500.0, 38.0, 35),
        )
        val analytics = PowerCalculator.computeSessionAnalytics(
            samples = samples,
            sessionStartEpochMs = t0,
            sessionEndEpochMs = t0 + 300_000L, // 5 min, +15% => +30% per 10 min
            startLevelPct = 20,
            endLevelPct = 35,
            thermalThresholdCelsius = 40.0,
        )
        assertEquals(30.0, analytics.chargeRatePctPer10Min!!, 0.01)
        // Two hot segments: [60s..180s] capped to 60s + [180s..300s] capped to 60s => 120s
        assertEquals(120L, analytics.warmThrottleSeconds)
    }

    @Test
    fun computeChargerLeaderboard_groupsTaggedSessionsAndRanksByAvgWatts() {
        val sessions = listOf(
            ChargingSessionSummary(1L, 1000L, 2000L, 20, 60, 65.0, 48.0, 39.0, 10.0, PlugSource.AC, false, "Tecno 70W"),
            ChargingSessionSummary(2L, 3000L, 4000L, 20, 70, 68.0, 52.0, 41.0, 12.0, PlugSource.AC, false, "Tecno 70W"),
            ChargingSessionSummary(3L, 5000L, 6000L, 30, 60, 20.0, 18.0, 34.0, 5.0, PlugSource.USB, false, "Car USB-C"),
            ChargingSessionSummary(4L, 7000L, 8000L, 10, 20, 10.0, 8.0, 32.0, 2.0, PlugSource.AC, false, null),
        )
        val leaderboard = PowerCalculator.computeChargerLeaderboard(sessions)
        assertEquals(2, leaderboard.size)
        assertEquals("Tecno 70W", leaderboard[0].chargerTag)
        assertEquals(2, leaderboard[0].sessionCount)
        assertEquals(68.0, leaderboard[0].peakWatts, 0.01)
        assertEquals(50.0, leaderboard[0].avgWatts, 0.01)
        assertEquals(40.0, leaderboard[0].avgMaxTempCelsius, 0.01)
        assertEquals("Car USB-C", leaderboard[1].chargerTag)
    }

    @Test
    fun computeChargerLeaderboard_excludesDischargeSessions() {
        val sessions = listOf(
            ChargingSessionSummary(1L, 1000L, 2000L, 20, 60, 65.0, 48.0, 39.0, 10.0, PlugSource.AC, false, "Tecno 70W", sessionType = SessionType.CHARGING),
            ChargingSessionSummary(2L, 3000L, 4000L, 80, 65, 8.0, 4.0, 36.0, 2.0, PlugSource.UNPLUGGED, false, "Gaming", sessionType = SessionType.DISCHARGE),
        )
        val leaderboard = PowerCalculator.computeChargerLeaderboard(sessions)
        assertEquals(1, leaderboard.size)
        assertEquals("Tecno 70W", leaderboard.single().chargerTag)
    }

    @Test
    fun computeDeepSleepSnapshot_calculatesMarkerDeltaAndHandlesRebootFallback() {
        val marker = DrainMarker(
            timestampEpochMs = 1_000_000L,
            elapsedRealtimeMs = 10_000_000L,
            uptimeMs = 4_000_000L,
            batteryLevelPct = 80,
            chargeCounterUah = 4_000_000L,
        )
        // 2 hours later: 15 min awake, 105 min deep sleep (87.5% deep sleep), dropped 6% & 300 mAh
        val snap = PowerCalculator.computeDeepSleepSnapshot(
            nowElapsedRealtimeMs = 10_000_000L + 7_200_000L,
            nowUptimeMs = 4_000_000L + 900_000L,
            currentLevelPct = 74,
            currentChargeCounterUah = 3_700_000L,
            marker = marker,
            useMarker = true,
        )
        assertEquals(7_200_000L, snap.totalElapsedMs)
        assertEquals(900_000L, snap.awakeMs)
        assertEquals(6_300_000L, snap.deepSleepMs)
        assertEquals(87.5, snap.deepSleepPercent, 0.01)
        assertEquals(-6, snap.batteryDeltaPct)
        assertEquals(3.0, snap.drainRatePctPerHour!!, 0.01)
        assertEquals(150.0, snap.drainRateMahPerHour!!, 0.1)
        assertEquals(false, snap.isSinceBootFallback)

        // Rebooted device (elapsedRealtime < marker.elapsedRealtimeMs) falls back to Since Boot
        val rebootSnap = PowerCalculator.computeDeepSleepSnapshot(
            nowElapsedRealtimeMs = 1_200_000L,
            nowUptimeMs = 600_000L,
            currentLevelPct = 70,
            currentChargeCounterUah = 3_500_000L,
            marker = marker,
            useMarker = true,
        )
        assertEquals(true, rebootSnap.isSinceBootFallback)
        assertEquals(50.0, rebootSnap.deepSleepPercent, 0.01)
    }

    @Test
    fun computeCapacityWearSummary_filters20PctMinimumWeightsBySpanAndBackfillsLegacySamples() {
        val shortTopUp = ChargingSessionSummary(
            id = 1L,
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L,
            startLevelPct = 70,
            endLevelPct = 85, // +15% (< 20%, excluded)
            peakWatts = 30.0,
            avgWatts = 25.0,
            maxTempCelsius = 35.0,
            accumulatedWh = 3.0,
            plugSource = PlugSource.AC,
            isActive = false,
            sessionType = SessionType.CHARGING,
            accumulatedMah = 750.0,
        )
        val sessionA = ChargingSessionSummary(
            id = 2L,
            startTimeEpochMs = 3_000L,
            endTimeEpochMs = 4_000L,
            startLevelPct = 20,
            endLevelPct = 40, // +20%, 960 mAh => 4800 mAh est (weight 20)
            peakWatts = 45.0,
            avgWatts = 40.0,
            maxTempCelsius = 36.0,
            accumulatedWh = 4.0,
            plugSource = PlugSource.AC,
            isActive = false,
            sessionType = SessionType.CHARGING,
            accumulatedMah = 960.0,
        )
        val sessionB = ChargingSessionSummary(
            id = 3L,
            startTimeEpochMs = 5_000L,
            endTimeEpochMs = 6_000L,
            startLevelPct = 20,
            endLevelPct = 80, // +60%, 3000 mAh => 5000 mAh est (weight 60)
            peakWatts = 60.0,
            avgWatts = 45.0,
            maxTempCelsius = 38.0,
            accumulatedWh = 12.0,
            plugSource = PlugSource.AC,
            isActive = false,
            sessionType = SessionType.CHARGING,
            accumulatedMah = 3000.0,
        )
        val discharge = ChargingSessionSummary(
            id = 4L,
            startTimeEpochMs = 7_000L,
            endTimeEpochMs = 8_000L,
            startLevelPct = 80,
            endLevelPct = 40,
            peakWatts = 6.0,
            avgWatts = 3.0,
            maxTempCelsius = 35.0,
            accumulatedWh = 8.0,
            plugSource = PlugSource.UNPLUGGED,
            isActive = false,
            sessionType = SessionType.DISCHARGE,
            accumulatedMah = 2000.0,
        )

        val wear = PowerCalculator.computeCapacityWearSummary(
            sessions = listOf(shortTopUp, sessionA, sessionB, discharge),
            samplesBySessionId = emptyMap(),
            designCapacityMah = 5000,
        )
        assertEquals(2, wear.qualifyingSessionCount)
        // Weighted average: (4800*20 + 5000*60) / 80 = 4950 mAh => 99.0% of 5000 mAh
        assertEquals(4950, wear.weightedCapacityMah)
        assertEquals(99.0, wear.healthPercentOfDesign!!, 0.05)
    }

    @Test
    fun estimateFullCapacityAndWearSummary_supportsMegaBatteryUpTo50000Mah() {
        // Unihertz Tank 3 Pro: 23,800 mAh pack at 80% SoC -> 19,040,000 µAh
        val tank3ProEst = PowerCalculator.estimateFullCapacityMah(
            chargeCounterUah = 19_040_000L,
            levelPercent = 80,
        )
        assertEquals(23_800, tank3ProEst)

        // 50,000 mAh pack with +10% charging overhead (55,000 mAh) stays within 62,500 mAh ceiling
        val megaSession = ChargingSessionSummary(
            id = 10L,
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L,
            startLevelPct = 20,
            endLevelPct = 60, // +40%, 22,000 mAh -> 55,000 mAh estimated
            peakWatts = 66.0,
            avgWatts = 55.0,
            maxTempCelsius = 37.0,
            accumulatedWh = 90.0,
            plugSource = PlugSource.AC,
            isActive = false,
            sessionType = SessionType.CHARGING,
            accumulatedMah = 22_000.0,
        )
        val wear = PowerCalculator.computeCapacityWearSummary(
            sessions = listOf(megaSession),
            samplesBySessionId = emptyMap(),
            designCapacityMah = 50_000,
        )
        assertEquals(1, wear.qualifyingSessionCount)
        assertEquals(55_000, wear.weightedCapacityMah)
        assertEquals(110.0, wear.healthPercentOfDesign!!, 0.05)

        // Out-of-range sanity bounds still rejected
        assertNull(PowerCalculator.estimateFullCapacityMah(chargeCounterUah = 200_000L, levelPercent = 50))
        assertNull(PowerCalculator.estimateFullCapacityMah(chargeCounterUah = 40_000_000L, levelPercent = 50))
    }
}

