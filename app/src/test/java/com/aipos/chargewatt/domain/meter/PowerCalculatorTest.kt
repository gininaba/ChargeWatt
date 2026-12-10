package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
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
}

