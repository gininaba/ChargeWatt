package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import kotlin.math.abs
import kotlin.math.roundToInt

object PowerCalculator {

    private const val MICROAMP_DETECTION_THRESHOLD = 25_000L
    private const val MILLIS_PER_HOUR = 3_600_000.0
    private const val EMA_ALPHA = 0.35

    /**
     * Converts raw BatteryManager.BATTERY_PROPERTY_CURRENT_NOW into signed milliamps (mA),
     * where positive indicates charging net inflow and negative indicates battery discharge.
     */
    fun normalizeCurrentMa(
        rawCurrent: Long,
        isCharging: Boolean,
        isFull: Boolean,
        unitMode: CurrentUnitMode,
        invertPolarity: Boolean,
    ): Double {
        if (rawCurrent == 0L || rawCurrent == Long.MIN_VALUE || rawCurrent == Int.MIN_VALUE.toLong()) {
            return 0.0
        }

        val magnitudeMa = when (unitMode) {
            CurrentUnitMode.MICROAMPS -> abs(rawCurrent) / 1000.0
            CurrentUnitMode.MILLIAMPS -> abs(rawCurrent).toDouble()
            CurrentUnitMode.AUTO -> {
                if (abs(rawCurrent) >= MICROAMP_DETECTION_THRESHOLD) {
                    abs(rawCurrent) / 1000.0
                } else {
                    // Most modern phones report microamps even for small idle draw (e.g. 8000 uA = 8 mA)
                    // except kernels that report raw mA (< 15000). Check realistic charging/idle bounds:
                    // Values between 10,000 and 24,999 cannot be mA on phones (>10A single cell), so treat >= 10_000 as uA.
                    if (abs(rawCurrent) >= 10_000L) {
                        abs(rawCurrent) / 1000.0
                    } else {
                        abs(rawCurrent).toDouble()
                    }
                }
            }
        }

        val expectedPositive = isCharging || isFull
        val baseSigned = if (expectedPositive) magnitudeMa else -magnitudeMa
        return if (invertPolarity) -baseSigned else baseSigned
    }

    /**
     * Computes instantaneous power in Watts: P = |V * I| * cellMultiplier.
     */
    fun computeWatts(
        voltageVolts: Double,
        currentMa: Double,
        cellMultiplier: Int,
    ): Double {
        if (voltageVolts <= 0.0 || currentMa == 0.0) return 0.0
        val multiplier = cellMultiplier.coerceIn(1, 2)
        return abs(voltageVolts * (currentMa / 1000.0)) * multiplier
    }

    /**
     * Exponential moving average for smooth analog needle dampening without losing responsiveness.
     */
    fun smoothWatts(previousSmoothed: Double?, currentWatts: Double): Double {
        if (previousSmoothed == null || previousSmoothed <= 0.0) return currentWatts
        return (EMA_ALPHA * currentWatts) + ((1.0 - EMA_ALPHA) * previousSmoothed)
    }

    /**
     * Trapezoidal energy integration in Watt-hours (Wh).
     */
    fun integrateEnergyWh(
        previousWatts: Double,
        currentWatts: Double,
        deltaMs: Long,
    ): Double {
        if (deltaMs <= 0L) return 0.0
        // Cap delta to 60s to prevent bogus spikes after deep doze wakeups
        val safeDeltaMs = deltaMs.coerceAtMost(60_000L)
        val avgWatts = (previousWatts.coerceAtLeast(0.0) + currentWatts.coerceAtLeast(0.0)) / 2.0
        return avgWatts * (safeDeltaMs / MILLIS_PER_HOUR)
    }

    fun classifyChargingPhase(
        isCharging: Boolean,
        isFull: Boolean,
        plugSource: PlugSource,
        watts: Double,
    ): ChargingPhase = when {
        isFull -> ChargingPhase.FULL
        !isCharging -> ChargingPhase.DISCHARGING
        plugSource == PlugSource.WIRELESS -> ChargingPhase.WIRELESS
        watts >= 25.0 -> ChargingPhase.TURBO_FAST
        watts >= 10.0 -> ChargingPhase.FAST
        else -> ChargingPhase.STANDARD
    }

    fun classifyThermalZone(tempCelsius: Double): ThermalZone = when {
        tempCelsius < 15.0 -> ThermalZone.COLD
        tempCelsius < 38.0 -> ThermalZone.OPTIMAL
        tempCelsius <= 42.0 -> ThermalZone.WARM
        else -> ThermalZone.HOT
    }

    fun selectAutoScale(watts: Double, currentScale: GaugeScale): GaugeScale = when {
        watts > 60.0 -> GaugeScale.SCALE_120
        watts > 30.0 && currentScale == GaugeScale.SCALE_30 -> GaugeScale.SCALE_60
        else -> currentScale
    }

    fun estimateFullCapacityMah(chargeCounterUah: Long?, levelPercent: Int): Int? {
        if (chargeCounterUah == null || chargeCounterUah <= 0L || levelPercent < 5) return null
        val remainingMah = chargeCounterUah / 1000.0
        val estimated = (remainingMah / (levelPercent / 100.0)).roundToInt()
        return estimated.takeIf { it in 500..25_000 }
    }

    fun estimateTimeToFullMinutes(
        isCharging: Boolean,
        isFull: Boolean,
        osChargeTimeRemainingMs: Long?,
        levelPercent: Int,
        currentMa: Double,
        estimatedFullCapacityMah: Int?,
        designCapacityMah: Int?,
    ): Int? {
        if (!isCharging || isFull || levelPercent >= 100) return null
        if (osChargeTimeRemainingMs != null && osChargeTimeRemainingMs > 0L) {
            return (osChargeTimeRemainingMs / 60_000L).toInt().coerceAtLeast(1)
        }
        if (currentMa <= 50.0) return null
        val fullCap = estimatedFullCapacityMah ?: designCapacityMah ?: return null
        val remainingMah = fullCap * ((100 - levelPercent) / 100.0)
        // Account for ~15% CV taper near top of charge
        val hours = (remainingMah / currentMa) * 1.15
        return (hours * 60.0).roundToInt().coerceIn(1, 999)
    }

    fun formatTemperature(tempCelsius: Double, unit: TemperatureUnit): Double = when (unit) {
        TemperatureUnit.CELSIUS -> tempCelsius
        TemperatureUnit.FAHRENHEIT -> (tempCelsius * 9.0 / 5.0) + 32.0
    }
}

