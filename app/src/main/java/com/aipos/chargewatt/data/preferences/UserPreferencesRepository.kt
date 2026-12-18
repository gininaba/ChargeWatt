package com.aipos.chargewatt.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setUseDynamicColor(enabled: Boolean)
    suspend fun setTemperatureUnit(unit: TemperatureUnit)
    suspend fun setDefaultScale(scale: GaugeScale)
    suspend fun setAutoScale(enabled: Boolean)
    suspend fun setSamplingIntervalMs(intervalMs: Long)
    suspend fun setDualCellMode(enabled: Boolean)
    suspend fun setCurrentUnitMode(mode: CurrentUnitMode)
    suspend fun setInvertPolarity(enabled: Boolean)
    suspend fun setAutoStopOnUnplug(enabled: Boolean)
    suspend fun setAutoStartOnPlugIn(enabled: Boolean)
    suspend fun setDiscardShortSessions(enabled: Boolean)
    suspend fun setDesignCapacityMah(capacityMah: Int?)
    suspend fun setSpeedAlertsEnabled(enabled: Boolean)
    suspend fun setSlowChargeThresholdWatts(watts: Int)
    suspend fun setTargetSpeedThresholdWatts(watts: Int?)
    suspend fun setSpeedDropAlertEnabled(enabled: Boolean)
    suspend fun setChargeLimitTargetPct(percent: Int?)
    suspend fun setHighTempAlertEnabled(enabled: Boolean)
    suspend fun setHighTempThresholdCelsius(celsius: Int)
    suspend fun setHighPrioritySafetyAlerts(enabled: Boolean)
    suspend fun setAutomationBroadcastEnabled(enabled: Boolean)
    suspend fun setBatteryChemistry(chemistry: BatteryChemistry)
    suspend fun setDetectedInvertedPolarity(inverted: Boolean)
    suspend fun setLastSeenWhatsNewId(releaseId: Int)
    suspend fun setSkipSplashAnimation(enabled: Boolean)
    suspend fun setDrainMarker(marker: DrainMarker)
}

@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val startupPrefs: StartupPrefs,
) : PreferencesRepository {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val TEMP_UNIT = stringPreferencesKey("temp_unit")
        val DEFAULT_SCALE = intPreferencesKey("default_scale")
        val AUTO_SCALE = booleanPreferencesKey("auto_scale")
        val SAMPLING_INTERVAL_MS = longPreferencesKey("sampling_interval_ms")
        val DUAL_CELL_MODE = booleanPreferencesKey("dual_cell_mode")
        val CURRENT_UNIT_MODE = stringPreferencesKey("current_unit_mode")
        val INVERT_POLARITY = booleanPreferencesKey("invert_polarity")
        val AUTO_STOP_ON_UNPLUG = booleanPreferencesKey("auto_stop_on_unplug")
        val AUTO_START_ON_PLUG_IN = booleanPreferencesKey("auto_start_on_plug_in")
        val DISCARD_SHORT_SESSIONS = booleanPreferencesKey("discard_short_sessions")
        val DESIGN_CAPACITY_MAH = intPreferencesKey("design_capacity_mah")
        val SPEED_ALERTS_ENABLED = booleanPreferencesKey("speed_alerts_enabled")
        val SLOW_CHARGE_THRESHOLD_WATTS = intPreferencesKey("slow_charge_threshold_watts")
        val TARGET_SPEED_THRESHOLD_WATTS = intPreferencesKey("target_speed_threshold_watts")
        val SPEED_DROP_ALERT_ENABLED = booleanPreferencesKey("speed_drop_alert_enabled")
        val CHARGE_LIMIT_TARGET_PCT = intPreferencesKey("charge_limit_target_pct")
        val HIGH_TEMP_ALERT_ENABLED = booleanPreferencesKey("high_temp_alert_enabled")
        val HIGH_TEMP_THRESHOLD_CELSIUS = intPreferencesKey("high_temp_threshold_celsius")
        val HIGH_PRIORITY_SAFETY_ALERTS = booleanPreferencesKey("high_priority_safety_alerts")
        val AUTOMATION_BROADCAST_ENABLED = booleanPreferencesKey("automation_broadcast_enabled")
        val BATTERY_CHEMISTRY = stringPreferencesKey("battery_chemistry")
        val DETECTED_INVERTED_POLARITY = booleanPreferencesKey("detected_inverted_polarity")
        val LAST_SEEN_WHATS_NEW_ID = intPreferencesKey("last_seen_whats_new_id")
        val SKIP_SPLASH_ANIMATION = booleanPreferencesKey("skip_splash_animation")
        val DRAIN_MARKER_WALL_MS = longPreferencesKey("drain_marker_wall_ms")
        val DRAIN_MARKER_ELAPSED_MS = longPreferencesKey("drain_marker_elapsed_ms")
        val DRAIN_MARKER_UPTIME_MS = longPreferencesKey("drain_marker_uptime_ms")
        val DRAIN_MARKER_LEVEL_PCT = intPreferencesKey("drain_marker_level_pct")
        val DRAIN_MARKER_CHARGE_UAH = longPreferencesKey("drain_marker_charge_uah")
    }

    override val preferences: Flow<UserPreferences> = dataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { prefs ->
            val themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM
            val useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true
            val speedAlertsEnabled = prefs[Keys.SPEED_ALERTS_ENABLED] ?: false
            val highTempAlertEnabled = prefs[Keys.HIGH_TEMP_ALERT_ENABLED] ?: speedAlertsEnabled
            val skipSplashAnimation = prefs[Keys.SKIP_SPLASH_ANIMATION] ?: false
            startupPrefs.syncFromDataStore(
                themeMode = themeMode,
                useDynamicColor = useDynamicColor,
                skipSplashAnimation = skipSplashAnimation,
            )
            UserPreferences(
                themeMode = themeMode,
                useDynamicColor = useDynamicColor,
                temperatureUnit = prefs[Keys.TEMP_UNIT]
                    ?.let { runCatching { TemperatureUnit.valueOf(it) }.getOrNull() }
                    ?: TemperatureUnit.CELSIUS,
                defaultScale = GaugeScale.fromWatts(prefs[Keys.DEFAULT_SCALE] ?: 60),
                autoScale = prefs[Keys.AUTO_SCALE] ?: true,
                samplingIntervalMs = prefs[Keys.SAMPLING_INTERVAL_MS] ?: 500L,
                dualCellMode = prefs[Keys.DUAL_CELL_MODE] ?: false,
                currentUnitMode = prefs[Keys.CURRENT_UNIT_MODE]
                    ?.let { runCatching { CurrentUnitMode.valueOf(it) }.getOrNull() }
                    ?: CurrentUnitMode.AUTO,
                invertPolarity = prefs[Keys.INVERT_POLARITY] ?: false,
                autoStopOnUnplug = prefs[Keys.AUTO_STOP_ON_UNPLUG] ?: true,
                autoStartOnPlugIn = prefs[Keys.AUTO_START_ON_PLUG_IN] ?: false,
                discardShortSessions = prefs[Keys.DISCARD_SHORT_SESSIONS] ?: true,
                designCapacityMah = prefs[Keys.DESIGN_CAPACITY_MAH],
                speedAlertsEnabled = speedAlertsEnabled,
                slowChargeThresholdWatts = prefs[Keys.SLOW_CHARGE_THRESHOLD_WATTS] ?: 10,
                targetSpeedThresholdWatts = prefs[Keys.TARGET_SPEED_THRESHOLD_WATTS]?.takeIf { it > 0 }
                    ?: if (prefs.contains(Keys.TARGET_SPEED_THRESHOLD_WATTS)) null else 30,
                speedDropAlertEnabled = prefs[Keys.SPEED_DROP_ALERT_ENABLED] ?: true,
                chargeLimitTargetPct = prefs[Keys.CHARGE_LIMIT_TARGET_PCT]?.takeIf { it in 50..99 },
                highTempAlertEnabled = highTempAlertEnabled,
                highTempThresholdCelsius = (prefs[Keys.HIGH_TEMP_THRESHOLD_CELSIUS] ?: 40).coerceIn(35, 45),
                highPrioritySafetyAlerts = prefs[Keys.HIGH_PRIORITY_SAFETY_ALERTS] ?: false,
                automationBroadcastEnabled = prefs[Keys.AUTOMATION_BROADCAST_ENABLED] ?: false,
                batteryChemistry = prefs[Keys.BATTERY_CHEMISTRY]
                    ?.let { runCatching { BatteryChemistry.valueOf(it) }.getOrNull() }
                    ?: BatteryChemistry.AUTO,
                detectedInvertedPolarity = prefs[Keys.DETECTED_INVERTED_POLARITY],
                lastSeenWhatsNewId = prefs[Keys.LAST_SEEN_WHATS_NEW_ID] ?: 0,
                skipSplashAnimation = skipSplashAnimation,
                drainMarker = run {
                    val wallMs = prefs[Keys.DRAIN_MARKER_WALL_MS]
                    val elapsedMs = prefs[Keys.DRAIN_MARKER_ELAPSED_MS]
                    val uptimeMs = prefs[Keys.DRAIN_MARKER_UPTIME_MS]
                    val level = prefs[Keys.DRAIN_MARKER_LEVEL_PCT]
                    if (wallMs != null && elapsedMs != null && uptimeMs != null && level != null) {
                        DrainMarker(
                            timestampEpochMs = wallMs,
                            elapsedRealtimeMs = elapsedMs,
                            uptimeMs = uptimeMs,
                            batteryLevelPct = level,
                            chargeCounterUah = prefs[Keys.DRAIN_MARKER_CHARGE_UAH]?.takeIf { it > 0L },
                        )
                    } else {
                        null
                    }
                },
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) {
        startupPrefs.setThemeMode(mode)
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        startupPrefs.setUseDynamicColor(enabled)
        dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setTemperatureUnit(unit: TemperatureUnit) {
        dataStore.edit { it[Keys.TEMP_UNIT] = unit.name }
    }

    override suspend fun setDefaultScale(scale: GaugeScale) {
        dataStore.edit { it[Keys.DEFAULT_SCALE] = scale.maxWatts }
    }

    override suspend fun setAutoScale(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SCALE] = enabled }
    }

    override suspend fun setSamplingIntervalMs(intervalMs: Long) {
        dataStore.edit { it[Keys.SAMPLING_INTERVAL_MS] = intervalMs }
    }

    override suspend fun setDualCellMode(enabled: Boolean) {
        dataStore.edit { it[Keys.DUAL_CELL_MODE] = enabled }
    }

    override suspend fun setCurrentUnitMode(mode: CurrentUnitMode) {
        dataStore.edit { it[Keys.CURRENT_UNIT_MODE] = mode.name }
    }

    override suspend fun setInvertPolarity(enabled: Boolean) {
        dataStore.edit { it[Keys.INVERT_POLARITY] = enabled }
    }

    override suspend fun setAutoStopOnUnplug(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_STOP_ON_UNPLUG] = enabled }
    }

    override suspend fun setAutoStartOnPlugIn(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_START_ON_PLUG_IN] = enabled }
    }

    override suspend fun setDiscardShortSessions(enabled: Boolean) {
        dataStore.edit { it[Keys.DISCARD_SHORT_SESSIONS] = enabled }
    }

    override suspend fun setDesignCapacityMah(capacityMah: Int?) {
        dataStore.edit { prefs ->
            if (capacityMah == null) {
                prefs.remove(Keys.DESIGN_CAPACITY_MAH)
            } else {
                prefs[Keys.DESIGN_CAPACITY_MAH] = capacityMah
            }
        }
    }

    override suspend fun setSpeedAlertsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            if (!prefs.contains(Keys.HIGH_TEMP_ALERT_ENABLED)) {
                prefs[Keys.HIGH_TEMP_ALERT_ENABLED] = prefs[Keys.SPEED_ALERTS_ENABLED] ?: false
            }
            prefs[Keys.SPEED_ALERTS_ENABLED] = enabled
        }
    }

    override suspend fun setSlowChargeThresholdWatts(watts: Int) {
        dataStore.edit { it[Keys.SLOW_CHARGE_THRESHOLD_WATTS] = watts }
    }

    override suspend fun setTargetSpeedThresholdWatts(watts: Int?) {
        dataStore.edit { prefs ->
            prefs[Keys.TARGET_SPEED_THRESHOLD_WATTS] = watts ?: 0
        }
    }

    override suspend fun setSpeedDropAlertEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SPEED_DROP_ALERT_ENABLED] = enabled }
    }

    override suspend fun setChargeLimitTargetPct(percent: Int?) {
        dataStore.edit { prefs ->
            prefs[Keys.CHARGE_LIMIT_TARGET_PCT] = percent ?: 0
        }
    }

    override suspend fun setHighTempAlertEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.HIGH_TEMP_ALERT_ENABLED] = enabled }
    }

    override suspend fun setHighTempThresholdCelsius(celsius: Int) {
        dataStore.edit { it[Keys.HIGH_TEMP_THRESHOLD_CELSIUS] = celsius.coerceIn(35, 45) }
    }

    override suspend fun setHighPrioritySafetyAlerts(enabled: Boolean) {
        dataStore.edit { it[Keys.HIGH_PRIORITY_SAFETY_ALERTS] = enabled }
    }

    override suspend fun setAutomationBroadcastEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTOMATION_BROADCAST_ENABLED] = enabled }
    }

    override suspend fun setBatteryChemistry(chemistry: BatteryChemistry) {
        dataStore.edit { it[Keys.BATTERY_CHEMISTRY] = chemistry.name }
    }

    override suspend fun setDetectedInvertedPolarity(inverted: Boolean) {
        dataStore.edit { it[Keys.DETECTED_INVERTED_POLARITY] = inverted }
    }

    override suspend fun setLastSeenWhatsNewId(releaseId: Int) {
        dataStore.edit { it[Keys.LAST_SEEN_WHATS_NEW_ID] = releaseId }
    }

    override suspend fun setSkipSplashAnimation(enabled: Boolean) {
        startupPrefs.setSkipSplashAnimation(enabled)
        dataStore.edit { it[Keys.SKIP_SPLASH_ANIMATION] = enabled }
    }

    override suspend fun setDrainMarker(marker: DrainMarker) {
        dataStore.edit { prefs ->
            prefs[Keys.DRAIN_MARKER_WALL_MS] = marker.timestampEpochMs
            prefs[Keys.DRAIN_MARKER_ELAPSED_MS] = marker.elapsedRealtimeMs
            prefs[Keys.DRAIN_MARKER_UPTIME_MS] = marker.uptimeMs
            prefs[Keys.DRAIN_MARKER_LEVEL_PCT] = marker.batteryLevelPct
            if (marker.chargeCounterUah != null && marker.chargeCounterUah > 0L) {
                prefs[Keys.DRAIN_MARKER_CHARGE_UAH] = marker.chargeCounterUah
            } else {
                prefs.remove(Keys.DRAIN_MARKER_CHARGE_UAH)
            }
        }
    }
}

