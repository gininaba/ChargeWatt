package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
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
}

