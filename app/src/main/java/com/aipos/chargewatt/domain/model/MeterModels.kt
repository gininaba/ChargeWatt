package com.aipos.chargewatt.domain.model

import androidx.compose.runtime.Immutable

enum class GaugeScale(val maxWatts: Int) {
    SCALE_30(30),
    SCALE_60(60),
    SCALE_120(120);

    companion object {
        fun fromWatts(watts: Int): GaugeScale = entries.firstOrNull { it.maxWatts == watts } ?: SCALE_60
    }
}

enum class ChargingPhase {
    TURBO_FAST,
    FAST,
    STANDARD,
    WIRELESS,
    FULL,
    PLUGGED_IDLE,
    DISCHARGING,
}

enum class BatteryChemistry {
    AUTO,
    SI_C,
    LI_ION,
    LI_PO,
    LIFEPO4,
}

enum class ThermalZone {
    COLD,
    OPTIMAL,
    WARM,
    HOT,
}

enum class VoltageOrigin {
    USB_VBUS,
    BATTERY_PACK,
}

enum class PlugSource {
    AC,
    USB,
    WIRELESS,
    DOCK,
    UNPLUGGED,
}

enum class SessionType {
    CHARGING,
    DISCHARGE,
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT,
}

enum class CurrentUnitMode {
    AUTO,
    MICROAMPS,
    MILLIAMPS,
}

@Immutable
data class RawBatteryReading(
    val timestampEpochMs: Long,
    val levelPercent: Int,
    val isCharging: Boolean,
    val isFull: Boolean,
    val plugSource: PlugSource,
    val batteryVoltageVolts: Double,
    val usbVoltageVolts: Double?,
    val rawCurrentProperty: Long,
    val tempCelsius: Double,
    val healthCode: Int,
    val technology: String,
    val cycleCount: Int?,
    val chargeCounterUah: Long?,
    val osChargeTimeRemainingMs: Long?,
)

@Immutable
data class LiveTelemetrySnapshot(
    val timestampEpochMs: Long = 0L,
    val smoothedWatts: Double = 0.0,
    val rawWatts: Double = 0.0,
    val peakWatts: Double = 0.0,
    val voltageVolts: Double = 0.0,
    val batteryVoltageVolts: Double = 0.0,
    val voltageOrigin: VoltageOrigin = VoltageOrigin.BATTERY_PACK,
    val currentMa: Double = 0.0,
    val netAmps: Double = 0.0,
    val tempCelsius: Double = 0.0,
    val levelPercent: Int = 0,
    val isCharging: Boolean = false,
    val isFull: Boolean = false,
    val chargingPhase: ChargingPhase = ChargingPhase.DISCHARGING,
    val thermalZone: ThermalZone = ThermalZone.OPTIMAL,
    val plugSource: PlugSource = PlugSource.UNPLUGGED,
    val timeToFullMinutes: Int? = null,
    val sessionEnergyWh: Double = 0.0,
    val sessionElapsedSeconds: Long = 0L,
    val healthCode: Int = 0,
    val technology: String = "",
    val cycleCount: Int? = null,
    val chargeCounterMah: Int? = null,
    val estimatedFullCapacityMah: Int? = null,
    val cellMultiplier: Int = 1,
    val isRecording: Boolean = false,
    val activeSessionId: Long? = null,
    val activeSessionType: SessionType? = null,
    val recentCurrentHistoryMa: List<Double> = emptyList(),
    val minSessionCurrentMa: Double = 0.0,
    val maxSessionCurrentMa: Double = 0.0,
    val avgSessionCurrentMa: Double = 0.0,
)

@Immutable
sealed interface ChargingSpeedAlert {
    val timestampEpochMs: Long

    @Immutable
    data class SlowCharging(
        val currentWatts: Double,
        val thresholdWatts: Int,
        override val timestampEpochMs: Long,
    ) : ChargingSpeedAlert

    @Immutable
    data class TargetSpeedReached(
        val currentWatts: Double,
        val targetWatts: Int,
        override val timestampEpochMs: Long,
    ) : ChargingSpeedAlert

    @Immutable
    data class PowerDropDetected(
        val currentWatts: Double,
        val peakWatts: Double,
        override val timestampEpochMs: Long,
    ) : ChargingSpeedAlert

    @Immutable
    data class ChargeLimitReached(
        val currentLevelPct: Int,
        val targetLevelPct: Int,
        override val timestampEpochMs: Long,
    ) : ChargingSpeedAlert

    @Immutable
    data class HighTemperatureWarning(
        val tempCelsius: Double,
        val thresholdCelsius: Double,
        override val timestampEpochMs: Long,
    ) : ChargingSpeedAlert
}

@Immutable
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val defaultScale: GaugeScale = GaugeScale.SCALE_60,
    val autoScale: Boolean = true,
    val samplingIntervalMs: Long = 500L,
    val dualCellMode: Boolean = false,
    val currentUnitMode: CurrentUnitMode = CurrentUnitMode.AUTO,
    val invertPolarity: Boolean = false,
    val autoStopOnUnplug: Boolean = true,
    val autoStartOnPlugIn: Boolean = false,
    val discardShortSessions: Boolean = true,
    val designCapacityMah: Int? = null,
    val speedAlertsEnabled: Boolean = false,
    val slowChargeThresholdWatts: Int = 10,
    val targetSpeedThresholdWatts: Int? = 30,
    val speedDropAlertEnabled: Boolean = true,
    val chargeLimitTargetPct: Int? = null,
    val highTempAlertEnabled: Boolean = false,
    val highTempThresholdCelsius: Int = 40,
    val highPrioritySafetyAlerts: Boolean = false,
    val automationBroadcastEnabled: Boolean = false,
    val batteryChemistry: BatteryChemistry = BatteryChemistry.AUTO,
    val detectedInvertedPolarity: Boolean? = null,
    val lastSeenWhatsNewId: Int = 0,
    val skipSplashAnimation: Boolean = false,
    val drainMarker: DrainMarker? = null,
) {
    val cellMultiplier: Int
        get() = if (dualCellMode) 2 else 1

    val hasSafetyAlertEnabled: Boolean
        get() = highTempAlertEnabled || chargeLimitTargetPct != null

    val hasAnyAlertEnabled: Boolean
        get() = speedAlertsEnabled || hasSafetyAlertEnabled
}

@Immutable
data class ChargingSessionSummary(
    val id: Long,
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long?,
    val startLevelPct: Int,
    val endLevelPct: Int,
    val peakWatts: Double,
    val avgWatts: Double,
    val maxTempCelsius: Double,
    val accumulatedWh: Double,
    val plugSource: PlugSource,
    val isActive: Boolean,
    val chargerTag: String? = null,
    val notes: String? = null,
    val sessionType: SessionType = SessionType.CHARGING,
    val accumulatedMah: Double = 0.0,
    val deepSleepRatio: Double? = null,
) {
    val durationSeconds: Long
        get() = durationSecondsAt(endTimeEpochMs ?: startTimeEpochMs)

    fun durationSecondsAt(nowEpochMs: Long): Long {
        val end = endTimeEpochMs ?: nowEpochMs
        return ((end - startTimeEpochMs).coerceAtLeast(0L)) / 1000L
    }
}

@Immutable
data class TelemetryPoint(
    val timestampEpochMs: Long,
    val watts: Double,
    val voltageVolts: Double,
    val currentMa: Double,
    val tempCelsius: Double,
    val levelPct: Int,
)

@Immutable
data class SessionDetailData(
    val session: ChargingSessionSummary,
    val samples: List<TelemetryPoint>,
)

@Immutable
data class LifetimeStats(
    val sessionCount: Int = 0,
    val highestPeakWatts: Double = 0.0,
    val totalEnergyWh: Double = 0.0,
)

@Immutable
data class ChargerBenchmarkEntry(
    val chargerTag: String,
    val sessionCount: Int,
    val peakWatts: Double,
    val avgWatts: Double,
    val avgMaxTempCelsius: Double,
)

@Immutable
data class BackupImportResult(
    val importedCount: Int,
    val skippedDuplicates: Int,
)

@Immutable
data class SessionAnalytics(
    val chargeRatePctPer10Min: Double?,
    val drainRatePctPerHour: Double? = null,
    val warmThrottleSeconds: Long,
    val warmThresholdCelsius: Double,
)

@Immutable
data class DrainMarker(
    val timestampEpochMs: Long,
    val elapsedRealtimeMs: Long,
    val uptimeMs: Long,
    val batteryLevelPct: Int,
    val chargeCounterUah: Long?,
)

@Immutable
data class DeepSleepSnapshot(
    val totalElapsedMs: Long = 0L,
    val deepSleepMs: Long = 0L,
    val awakeMs: Long = 0L,
    val deepSleepPercent: Double = 0.0,
    val awakePercent: Double = 0.0,
    val batteryDeltaPct: Int? = null,
    val drainRatePctPerHour: Double? = null,
    val drainRateMahPerHour: Double? = null,
    val isSinceBootFallback: Boolean = false,
)

@Immutable
data class CapacityEstimatePoint(
    val sessionId: Long,
    val timestampEpochMs: Long,
    val socGainPct: Int,
    val deliveredMah: Double,
    val estimatedFullMah: Int,
)

@Immutable
data class CapacityWearSummary(
    val weightedCapacityMah: Int? = null,
    val healthPercentOfDesign: Double? = null,
    val qualifyingSessionCount: Int = 0,
    val points: List<CapacityEstimatePoint> = emptyList(),
)

@Immutable
data class AppDrainEntry(
    val packageName: String,
    val appLabel: String,
    val foregroundTimeMs: Long,
    val shareOfActivePct: Double,
    val lastTimeUsedEpochMs: Long,
    val isUnrestrictedBackground: Boolean = false,
    val isForceStopped: Boolean = false,
)

