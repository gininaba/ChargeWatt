package com.aipos.chargewatt.domain.meter

import com.aipos.chargewatt.domain.model.CapacityEstimatePoint
import com.aipos.chargewatt.domain.model.CapacityWearSummary
import com.aipos.chargewatt.domain.model.ChargerBenchmarkEntry
import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DeepSleepSnapshot
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionAnalytics
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object PowerCalculator {

    const val MIN_DESIGN_CAPACITY_MAH = 500
    const val MAX_DESIGN_CAPACITY_MAH = 50_000
    const val MAX_ESTIMATED_CAPACITY_MAH = 62_500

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

    /**
     * Trapezoidal charge integration in milliamp-hours (mAh).
     */
    fun integrateChargeMah(
        previousAbsMa: Double,
        currentAbsMa: Double,
        deltaMs: Long,
    ): Double {
        if (deltaMs <= 0L) return 0.0
        val safeDeltaMs = deltaMs.coerceAtMost(60_000L)
        val avgMa = (previousAbsMa.coerceAtLeast(0.0) + currentAbsMa.coerceAtLeast(0.0)) / 2.0
        return avgMa * (safeDeltaMs / MILLIS_PER_HOUR)
    }

    /**
     * Backfills delivered/consumed mAh by integrating a recorded session's telemetry samples.
     */
    fun integrateSamplesMah(
        samples: List<TelemetryPoint>,
        chargingOnly: Boolean = true,
    ): Double {
        if (samples.size < 2) return 0.0
        var totalMah = 0.0
        for (i in 0 until samples.lastIndex) {
            val prev = samples[i]
            val next = samples[i + 1]
            val dt = next.timestampEpochMs - prev.timestampEpochMs
            if (dt <= 0L) continue
            val prevMa = if (chargingOnly) prev.currentMa.coerceAtLeast(0.0) else abs(prev.currentMa)
            val nextMa = if (chargingOnly) next.currentMa.coerceAtLeast(0.0) else abs(next.currentMa)
            totalMah += integrateChargeMah(prevMa, nextMa, dt)
        }
        return totalMah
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
        return estimated.takeIf { it in MIN_DESIGN_CAPACITY_MAH..MAX_ESTIMATED_CAPACITY_MAH }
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
     * Computes session speed (% gained per 10 min for charging, % lost per hour for discharge)
     * and time spent at or above thermalThresholdCelsius.
     */
    fun computeSessionAnalytics(
        samples: List<TelemetryPoint>,
        sessionStartEpochMs: Long,
        sessionEndEpochMs: Long?,
        startLevelPct: Int,
        endLevelPct: Int,
        thermalThresholdCelsius: Double,
        sessionType: SessionType = SessionType.CHARGING,
    ): SessionAnalytics {
        val endMs = sessionEndEpochMs ?: samples.lastOrNull()?.timestampEpochMs ?: sessionStartEpochMs
        val durationSec = ((endMs - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L
        val socGain = (endLevelPct - startLevelPct).coerceAtLeast(0)
        val socDrop = (startLevelPct - endLevelPct).coerceAtLeast(0)
        val ratePer10Min = if (sessionType == SessionType.CHARGING && durationSec >= 60L && socGain > 0) {
            socGain.toDouble() / (durationSec / 600.0)
        } else {
            null
        }
        val drainPerHour = if (sessionType == SessionType.DISCHARGE && durationSec >= 60L && socDrop > 0) {
            socDrop.toDouble() / (durationSec / 3600.0)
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
            drainRatePctPerHour = drainPerHour,
            warmThrottleSeconds = warmMs / 1000L,
            warmThresholdCelsius = thermalThresholdCelsius,
        )
    }

    /**
     * Computes CPU Deep Sleep vs. Awake (wakelock) duration and discharge drain rates
     * using monotonic SystemClock readings either since boot or since a saved DrainMarker.
     */
    fun computeDeepSleepSnapshot(
        nowElapsedRealtimeMs: Long,
        nowUptimeMs: Long,
        currentLevelPct: Int,
        currentChargeCounterUah: Long?,
        marker: DrainMarker?,
        useMarker: Boolean,
    ): DeepSleepSnapshot {
        val validMarker = if (useMarker &&
            marker != null &&
            nowElapsedRealtimeMs >= marker.elapsedRealtimeMs &&
            nowUptimeMs >= marker.uptimeMs
        ) {
            marker
        } else {
            null
        }

        val totalMs = if (validMarker != null) {
            (nowElapsedRealtimeMs - validMarker.elapsedRealtimeMs).coerceAtLeast(0L)
        } else {
            nowElapsedRealtimeMs.coerceAtLeast(0L)
        }
        val awakeMs = if (validMarker != null) {
            (nowUptimeMs - validMarker.uptimeMs).coerceIn(0L, totalMs)
        } else {
            nowUptimeMs.coerceIn(0L, totalMs)
        }
        val deepSleepMs = (totalMs - awakeMs).coerceAtLeast(0L)
        val deepSleepPct = if (totalMs > 0L) (deepSleepMs * 100.0) / totalMs else 0.0
        val awakePct = if (totalMs > 0L) (100.0 - deepSleepPct).coerceIn(0.0, 100.0) else 0.0

        val batteryDeltaPct = validMarker?.let { currentLevelPct - it.batteryLevelPct }
        val hours = totalMs / MILLIS_PER_HOUR
        val drainPctPerHr = if (validMarker != null && totalMs >= 60_000L) {
            val dropped = validMarker.batteryLevelPct - currentLevelPct
            if (dropped > 0 && hours > 0.0) dropped / hours else null
        } else {
            null
        }
        val drainMahPerHr = if (validMarker != null &&
            totalMs >= 60_000L &&
            validMarker.chargeCounterUah != null &&
            currentChargeCounterUah != null
        ) {
            val droppedMah = (validMarker.chargeCounterUah - currentChargeCounterUah) / 1000.0
            if (droppedMah > 0.0 && hours > 0.0) droppedMah / hours else null
        } else {
            null
        }

        return DeepSleepSnapshot(
            totalElapsedMs = totalMs,
            deepSleepMs = deepSleepMs,
            awakeMs = awakeMs,
            deepSleepPercent = deepSleepPct,
            awakePercent = awakePct,
            batteryDeltaPct = batteryDeltaPct,
            drainRatePctPerHour = drainPctPerHr,
            drainRateMahPerHour = drainMahPerHr,
            isSinceBootFallback = useMarker && validMarker == null,
        )
    }

    /**
     * Computes multi-session battery capacity estimates and span-weighted rolling health
     * from completed CHARGING sessions with at least [minSocGainPct] charge gain.
     */
    fun computeCapacityWearSummary(
        sessions: List<ChargingSessionSummary>,
        samplesBySessionId: Map<Long, List<TelemetryPoint>>,
        designCapacityMah: Int?,
        minSocGainPct: Int = 20,
    ): CapacityWearSummary {
        val points = sessions
            .asSequence()
            .filter { !it.isActive && it.sessionType == SessionType.CHARGING }
            .sortedBy { it.startTimeEpochMs }
            .mapNotNull { session ->
                val socGain = session.endLevelPct - session.startLevelPct
                if (socGain < minSocGainPct) return@mapNotNull null

                val samples = samplesBySessionId[session.id].orEmpty()
                val deliveredMah = when {
                    session.accumulatedMah > 0.0 -> session.accumulatedMah
                    samples.size >= 2 -> integrateSamplesMah(samples, chargingOnly = true)
                    session.accumulatedWh > 0.0 -> {
                        val avgVoltage = samples.map { it.voltageVolts }.filter { it > 2.5 }.average()
                            .takeIf { !it.isNaN() && it > 2.5 } ?: 4.0
                        (session.accumulatedWh / avgVoltage) * 1000.0
                    }
                    else -> 0.0
                }
                if (deliveredMah <= 0.0) return@mapNotNull null

                val estimatedFullMah = ((deliveredMah / socGain.toDouble()) * 100.0).roundToInt()
                if (estimatedFullMah !in MIN_DESIGN_CAPACITY_MAH..MAX_ESTIMATED_CAPACITY_MAH) return@mapNotNull null

                CapacityEstimatePoint(
                    sessionId = session.id,
                    timestampEpochMs = session.endTimeEpochMs ?: session.startTimeEpochMs,
                    socGainPct = socGain,
                    deliveredMah = deliveredMah,
                    estimatedFullMah = estimatedFullMah,
                )
            }
            .toList()

        if (points.isEmpty()) {
            return CapacityWearSummary()
        }

        val totalWeight = points.sumOf { it.socGainPct }.toDouble()
        val weightedMah = if (totalWeight > 0.0) {
            (points.sumOf { it.estimatedFullMah.toDouble() * it.socGainPct } / totalWeight).roundToInt()
        } else {
            null
        }
        val healthPct = if (weightedMah != null && designCapacityMah != null && designCapacityMah > 0) {
            ((weightedMah.toDouble() / designCapacityMah.toDouble()) * 100.0).coerceIn(1.0, 125.0)
        } else {
            null
        }

        return CapacityWearSummary(
            weightedCapacityMah = weightedMah,
            healthPercentOfDesign = healthPct,
            qualifyingSessionCount = points.size,
            points = points,
        )
    }

    /**
     * Aggregates completed/recorded charging sessions by charger tag into a ranked benchmark leaderboard.
     */
    fun computeChargerLeaderboard(
        sessions: List<ChargingSessionSummary>,
    ): List<ChargerBenchmarkEntry> {
        return sessions
            .filter { it.sessionType == SessionType.CHARGING }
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

