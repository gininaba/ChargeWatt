package com.aipos.chargewatt.ui.drain

import app.cash.turbine.test
import com.aipos.chargewatt.data.drain.AndroidAppUsageSource
import com.aipos.chargewatt.data.drain.AppUsageSource
import com.aipos.chargewatt.data.meter.ClockProvider
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.domain.model.AppDrainEntry
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.domain.model.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DrainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsTopApps_switchesWindow_andTrimsBeforeOpeningAppInfo() = runTest {
        val meterRepo = DrainFakeMeterRepository()
        val prefsRepo = DrainFakePreferencesRepository()
        val usageSource = FakeAppUsageSource(
            granted = true,
            appsByWindow = mapOf(
                24 to listOf(
                    AppDrainEntry("com.game.heavy", "Heavy Game", 3_600_000L, 60.0, 1_000L, isUnrestrictedBackground = true),
                ),
                6 to listOf(
                    AppDrainEntry("com.chat.app", "Chat App", 900_000L, 100.0, 2_000L, isUnrestrictedBackground = false),
                ),
            ),
        )
        val clock = object : ClockProvider {
            override fun elapsedRealtimeMs(): Long = 10_000_000L
            override fun uptimeMs(): Long = 2_000_000L
        }

        val vm = DrainViewModel(meterRepo, prefsRepo, usageSource, clock)
        advanceUntilIdle()

        assertTrue(vm.state.value.hasUsageAccess)
        assertEquals(1, vm.state.value.appEntries.size)
        assertEquals("com.game.heavy", vm.state.value.appEntries.first().packageName)
        assertEquals(80.0, vm.state.value.deepSleep.deepSleepPercent, 0.01)

        // Switch to 6h window
        vm.onEvent(DrainEvent.SelectAppWindowHours(6))
        advanceUntilIdle()
        assertEquals("com.chat.app", vm.state.value.appEntries.first().packageName)

        // Tap Stop on an app -> trims background cache + emits OpenAppInfo
        vm.effects.test {
            vm.onEvent(DrainEvent.StopAndInspectApp("com.chat.app", "Chat App"))
            advanceUntilIdle()
            val openEffect = awaitItem()
            assertTrue(openEffect is DrainEffect.OpenAppInfo)
            assertEquals("com.chat.app", (openEffect as DrainEffect.OpenAppInfo).packageName)
            assertTrue(awaitItem() is DrainEffect.ShowMessage)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("com.chat.app"), usageSource.trimmedPackages)
    }

    @Test
    fun mergeIntervalsDurationMs_mergesOverlappingMultiActivitySpansWithoutDoubleCounting() {
        val intervals = listOf(
            // Activity A: [0..10_000], Activity B overlaps at [9_500..25_000] => merged [0..25_000] = 25s
            0L to 10_000L,
            9_500L to 25_000L,
            // Separate later session [40_000..50_000] = 10s
            40_000L to 50_000L,
            // Invalid reversed span ignored
            60_000L to 55_000L,
        )
        assertEquals(35_000L, AndroidAppUsageSource.mergeIntervalsDurationMs(intervals))
    }
}

private class FakeAppUsageSource(
    var granted: Boolean,
    private val appsByWindow: Map<Int, List<AppDrainEntry>>,
) : AppUsageSource {
    val trimmedPackages = mutableListOf<String>()
    override fun hasUsageAccess(): Boolean = granted
    override suspend fun queryTopApps(windowHours: Int): List<AppDrainEntry> =
        appsByWindow[windowHours].orEmpty()
    override fun trimBackgroundProcesses(packageName: String) {
        trimmedPackages += packageName
    }
}

private class DrainFakeMeterRepository : MeterRepository {
    override val liveTelemetry: StateFlow<LiveTelemetrySnapshot> = MutableStateFlow(
        LiveTelemetrySnapshot(
            timestampEpochMs = 1_000_000L,
            smoothedWatts = 2.4,
            currentMa = -600.0,
            levelPercent = 72,
            isCharging = false,
            plugSource = PlugSource.UNPLUGGED,
        )
    ).asStateFlow()
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = MutableStateFlow<ChargingSpeedAlert?>(null).asStateFlow()
    override val recordingEvents: SharedFlow<RecordingEvent> = MutableSharedFlow<RecordingEvent>().asSharedFlow()
    override fun resetPeak() = Unit
    override fun dismissSpeedAlert() = Unit
    override suspend fun resetDrainMarker() = Unit
    override suspend fun startRecording(): Long = 1L
    override suspend fun stopRecording(): Boolean = true
    override suspend fun stopRecordingIfSession(sessionId: Long): Boolean = false
}

private class DrainFakePreferencesRepository : PreferencesRepository {
    private val _prefs = MutableStateFlow(UserPreferences())
    override val preferences: Flow<UserPreferences> = _prefs
    override suspend fun setThemeMode(mode: ThemeMode) = _prefs.update { it.copy(themeMode = mode) }
    override suspend fun setUseDynamicColor(enabled: Boolean) = _prefs.update { it.copy(useDynamicColor = enabled) }
    override suspend fun setTemperatureUnit(unit: TemperatureUnit) = _prefs.update { it.copy(temperatureUnit = unit) }
    override suspend fun setDefaultScale(scale: GaugeScale) = _prefs.update { it.copy(defaultScale = scale) }
    override suspend fun setAutoScale(enabled: Boolean) = _prefs.update { it.copy(autoScale = enabled) }
    override suspend fun setSamplingIntervalMs(intervalMs: Long) = _prefs.update { it.copy(samplingIntervalMs = intervalMs) }
    override suspend fun setDualCellMode(enabled: Boolean) = _prefs.update { it.copy(dualCellMode = enabled) }
    override suspend fun setCurrentUnitMode(mode: CurrentUnitMode) = _prefs.update { it.copy(currentUnitMode = mode) }
    override suspend fun setInvertPolarity(enabled: Boolean) = _prefs.update { it.copy(invertPolarity = enabled) }
    override suspend fun setAutoStopOnUnplug(enabled: Boolean) = _prefs.update { it.copy(autoStopOnUnplug = enabled) }
    override suspend fun setAutoStartOnPlugIn(enabled: Boolean) = _prefs.update { it.copy(autoStartOnPlugIn = enabled) }
    override suspend fun setDiscardShortSessions(enabled: Boolean) = _prefs.update { it.copy(discardShortSessions = enabled) }
    override suspend fun setDesignCapacityMah(capacityMah: Int?) = _prefs.update { it.copy(designCapacityMah = capacityMah) }
    override suspend fun setSpeedAlertsEnabled(enabled: Boolean) = _prefs.update { it.copy(speedAlertsEnabled = enabled) }
    override suspend fun setSlowChargeThresholdWatts(watts: Int) = _prefs.update { it.copy(slowChargeThresholdWatts = watts) }
    override suspend fun setTargetSpeedThresholdWatts(watts: Int?) = _prefs.update { it.copy(targetSpeedThresholdWatts = watts) }
    override suspend fun setSpeedDropAlertEnabled(enabled: Boolean) = _prefs.update { it.copy(speedDropAlertEnabled = enabled) }
    override suspend fun setChargeLimitTargetPct(percent: Int?) = _prefs.update { it.copy(chargeLimitTargetPct = percent) }
    override suspend fun setHighTempAlertEnabled(enabled: Boolean) = _prefs.update { it.copy(highTempAlertEnabled = enabled) }
    override suspend fun setHighTempThresholdCelsius(celsius: Int) = _prefs.update { it.copy(highTempThresholdCelsius = celsius) }
    override suspend fun setHighPrioritySafetyAlerts(enabled: Boolean) = _prefs.update { it.copy(highPrioritySafetyAlerts = enabled) }
    override suspend fun setAutomationBroadcastEnabled(enabled: Boolean) = _prefs.update { it.copy(automationBroadcastEnabled = enabled) }
    override suspend fun setBatteryChemistry(chemistry: BatteryChemistry) = _prefs.update { it.copy(batteryChemistry = chemistry) }
    override suspend fun setDetectedInvertedPolarity(inverted: Boolean) = _prefs.update { it.copy(detectedInvertedPolarity = inverted) }
    override suspend fun setLastSeenWhatsNewId(releaseId: Int) = _prefs.update { it.copy(lastSeenWhatsNewId = releaseId) }
    override suspend fun setSkipSplashAnimation(enabled: Boolean) = _prefs.update { it.copy(skipSplashAnimation = enabled) }
    override suspend fun setDrainMarker(marker: DrainMarker) = _prefs.update { it.copy(drainMarker = marker) }
}
