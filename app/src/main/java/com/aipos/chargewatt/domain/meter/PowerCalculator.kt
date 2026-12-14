package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.ChargerBenchmarkEntry
import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionAnalytics
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object PowerCalculator {

    private const val MICROAMP_DETECTION_THRESHOLD = 10_000L
    private const val FULL_MICROAMP_DETECTION_THRESHOLD = 500L
    private const val MILLIS_PER_HOUR = 3_600_000.0
    private const val EMA_ALPHA = 0.35

    /**
     * Detects whether a raw BatteryManager.BATTERY_PROPERTY_CURRENT_NOW sample is clearly expressed
     * in microamperes (µA) rather than milliamperes (mA).
     */
    fun isMicroampReading(rawCurrent: Long, isFull: Boolean): Boolean {
        if (rawCurrent == Long.MIN_VALUE) return true
        val magnitude = abs(rawCurrent)
        return magnitude >= MICROAMP_DETECTION_THRESHOLD ||
            (isFull && magnitude >= FULL_MICROAMP_DETECTION_THRESHOLD)
    }

    /**
     * Converts raw BatteryManager.BATTERY_PROPERTY_CURRENT_NOW into signed milliamps (mA),
     * where positive indicates net charging inflow and negative indicates battery discharge.
     *
     * Supports sticky AUTO µA latching to prevent trickle-charge spikes when current falls below
     * 10,000 µA, preserves real net-drain signs while plugged into weak ports, and aligns unplugged
     * discharge to negative mA while allowing automatic or manual polarity inversion.
     */
    fun normalizeCurrentMa(
        rawCurrent: Long,
        isCharging: Boolean,
        isFull: Boolean,
        unitMode: CurrentUnitMode,
        invertPolarity: Boolean,
        autoMicroampLatch: Boolean = false,
        autoInvertedPolarityLatch: Boolean = false,
    ): Double {
        if (rawCurrent == 0L || rawCurrent == Long.MIN_VALUE || rawCurrent == Int.MIN_VALUE.toLong()) {
            return 0.0
        }

        val treatAsMicroamps = when (unitMode) {
            CurrentUnitMode.MICROAMPS -> true
            CurrentUnitMode.MILLIAMPS -> false
            CurrentUnitMode.AUTO -> autoMicroampLatch || isMicroampReading(rawCurrent, isFull)
        }
        val magnitudeMa = if (treatAsMicroamps) {
            abs(rawCurrent) / 1000.0
        } else {
            abs(rawCurrent).toDouble()
        }

        if (!isCharging && !isFull) {
            // A disconnected/discharging battery physically cannot have net positive inflow
            return -magnitudeMa
        }

        val effectiveInvert = invertPolarity xor autoInvertedPolarityLatch
        val rawIsPositive = rawCurrent > 0L
        val signedPositive = if (effectiveInvert) !rawIsPositive else rawIsPositive
        return if (signedPositive) magnitudeMa else -magnitudeMa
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
        currentMa: Double = 0.0,
    ): ChargingPhase = when {
        isFull -> ChargingPhase.FULL
        plugSource == PlugSource.UNPLUGGED && !isCharging -> ChargingPhase.DISCHARGING
        !isCharging || currentMa < 0.0 -> ChargingPhase.PLUGGED_IDLE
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

    fun formatTemperatureWithUnit(tempCelsius: Double, unit: TemperatureUnit): String {
        val converted = formatTemperature(tempCelsius, unit)
        val suffix = if (unit == TemperatureUnit.CELSIUS) "°C" else "°F"
        return String.format(Locale.US, "%.1f %s", converted, suffix)
    }

    /**
     * Computes session speed (% gained per 10 min) and time spent at or above thermalThresholdCelsius.
     */
    fun computeSessionAnalytics(
        samples: List<TelemetryPoint>,
        sessionStartEpochMs: Long,
        sessionEndEpochMs: Long?,
        startLevelPct: Int,
        endLevelPct: Int,
        thermalThresholdCelsius: Double,
    ): SessionAnalytics {
        val endMs = sessionEndEpochMs ?: samples.lastOrNull()?.timestampEpochMs ?: sessionStartEpochMs
        val durationSec = ((endMs - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L
        val socDelta = (endLevelPct - startLevelPct).coerceAtLeast(0)
        val ratePer10Min = if (durationSec >= 60L && socDelta > 0) {
            socDelta.toDouble() / (durationSec / 600.0)
        } else {
            null
        }

        var warmMs = 0L
        if (samples.size >= 2) {
            for (i in 0 until samples.lastIndex) {
                val curr = samples[i]
                val next = samples[i + 1]
                val dt = (next.timestampEpochMs - curr.timestampEpochMs).coerceIn(0L, 60_000L)
                if (curr.tempCelsius >= thermalThresholdCelsius) {
                    warmMs += dt
                }
            }
        }
        return SessionAnalytics(
            chargeRatePctPer10Min = ratePer10Min,
            warmThrottleSeconds = warmMs / 1000L,
            warmThresholdCelsius = thermalThresholdCelsius,
        )
    }

    /**
     * Aggregates completed/recorded sessions by charger tag into a ranked benchmark leaderboard.
     */
    fun computeChargerLeaderboard(
        sessions: List<ChargingSessionSummary>,
    ): List<ChargerBenchmarkEntry> {
        return sessions
            .mapNotNull { session ->
                val cleanTag = session.chargerTag?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                cleanTag to session
            }
            .groupBy({ it.first }, { it.second })
            .map { (tag, group) ->
                ChargerBenchmarkEntry(
                    chargerTag = tag,
                    sessionCount = group.size,
                    peakWatts = group.maxOf { it.peakWatts },
                    avgWatts = group.map { it.avgWatts }.average(),
                    avgMaxTempCelsius = group.map { it.maxTempCelsius }.average(),
                )
            }
            .sortedWith(
                compareByDescending<ChargerBenchmarkEntry> { it.avgWatts }
                    .thenByDescending { it.peakWatts }
                    .thenBy { it.chargerTag }
            )
    }
}

