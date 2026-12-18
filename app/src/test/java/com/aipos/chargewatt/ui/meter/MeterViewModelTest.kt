package com.aipos.chargewatt.ui.meter

import app.cash.turbine.test
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MeterViewModelTest {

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
    fun selectScale_overridesAutoScaleAndUpdatesState() = runTest {
        val meterRepo = FakeMeterRepository()
        val prefsRepo = FakePreferencesRepository()
        val vm = MeterViewModel(meterRepo, prefsRepo)

        advanceUntilIdle()
        assertEquals(GaugeScale.SCALE_60, vm.state.value.selectedScale)

        vm.onEvent(MeterEvent.SelectScale(GaugeScale.SCALE_120))
        assertEquals(GaugeScale.SCALE_120, vm.state.value.selectedScale)
        assertTrue(vm.state.value.hasManualScaleOverride)

        // Changing Default Scale in Settings should clear manual override and apply new scale
        prefsRepo.setDefaultScale(GaugeScale.SCALE_30)
        prefsRepo.setAutoScale(false)
        advanceUntilIdle()
        assertFalse(vm.state.value.hasManualScaleOverride)
        assertEquals(GaugeScale.SCALE_30, vm.state.value.selectedScale)
    }

    @Test
    fun autoStopOnUnplug_emitsSnackbarMessageEffect() = runTest {
        val meterRepo = FakeMeterRepository()
        val prefsRepo = FakePreferencesRepository()
        val vm = MeterViewModel(meterRepo, prefsRepo)
        advanceUntilIdle()

        vm.effects.test {
            meterRepo.emitRecordingEvent(RecordingEvent.AutoStoppedOnUnplug)
            val effect = awaitItem()
            assertTrue(effect is MeterEffect.ShowMessage)
        }
    }

    @Test
    fun resetPeak_callsRepositoryAndEmitsMessageEffect() = runTest {
        val meterRepo = FakeMeterRepository()
        val prefsRepo = FakePreferencesRepository()
        val vm = MeterViewModel(meterRepo, prefsRepo)

        vm.effects.test {
            vm.onEvent(MeterEvent.ResetPeak)
            assertEquals(1, meterRepo.resetPeakCalls)
            assertTrue(awaitItem() is MeterEffect.ShowMessage)
        }
    }

    @Test
    fun toggleRecording_emitsStartThenStopServiceEffects() = runTest {
        val meterRepo = FakeMeterRepository()
        val prefsRepo = FakePreferencesRepository()
        val vm = MeterViewModel(meterRepo, prefsRepo)
        advanceUntilIdle()

        vm.effects.test {
            vm.onEvent(MeterEvent.ToggleRecording)
            assertEquals(MeterEffect.StartRecordingService, awaitItem())
            assertTrue(awaitItem() is MeterEffect.ShowMessage)

            meterRepo.setRecording(true)
            advanceUntilIdle()

            vm.onEvent(MeterEvent.ToggleRecording)
            assertEquals(MeterEffect.StopRecordingService, awaitItem())
            assertTrue(awaitItem() is MeterEffect.ShowMessage)
        }
    }

    @Test
    fun autoStartOnPlugIn_emitsStartRecordingWhenTransitioningToCharging() = runTest {
        val meterRepo = FakeMeterRepository(initialCharging = false)
        val prefsRepo = FakePreferencesRepository()
        prefsRepo.setAutoStartOnPlugIn(true)
        val vm = MeterViewModel(meterRepo, prefsRepo)
        advanceUntilIdle()

        vm.effects.test {
            meterRepo.setCharging(true)
            advanceUntilIdle()
            assertEquals(MeterEffect.StartRecordingService, awaitItem())
            assertEquals(MeterEffect.ShowMessage(R.string.snackbar_recording_started), awaitItem())
        }
    }

    @Test
    fun discardedShortSessionEvent_emitsDiscardedSnackbar() = runTest {
        val meterRepo = FakeMeterRepository()
        val prefsRepo = FakePreferencesRepository()
        val vm = MeterViewModel(meterRepo, prefsRepo)
        advanceUntilIdle()

        vm.effects.test {
            meterRepo.emitRecordingEvent(RecordingEvent.DiscardedShortSession)
            assertEquals(
                MeterEffect.ShowMessage(R.string.snackbar_recording_discarded_short),
                awaitItem(),
            )
        }
    }
}

private class FakeMeterRepository(
    initialCharging: Boolean = true,
) : MeterRepository {
    private val _liveTelemetry = MutableStateFlow(
        LiveTelemetrySnapshot(
            timestampEpochMs = 1_000_000L,
            smoothedWatts = 42.8,
            rawWatts = 42.8,
            peakWatts = 48.4,
            isCharging = initialCharging,
        )
    )
    override val liveTelemetry: StateFlow<LiveTelemetrySnapshot> = _liveTelemetry.asStateFlow()

    private val _activeSpeedAlert = MutableStateFlow<ChargingSpeedAlert?>(null)
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = _activeSpeedAlert.asStateFlow()

    private val _recordingEvents = MutableSharedFlow<RecordingEvent>(extraBufferCapacity = 4)
    override val recordingEvents: SharedFlow<RecordingEvent> = _recordingEvents.asSharedFlow()

    fun emitRecordingEvent(event: RecordingEvent) {
        _recordingEvents.tryEmit(event)
    }

    var resetPeakCalls = 0
        private set

    override fun resetPeak() {
        resetPeakCalls++
        _liveTelemetry.update { it.copy(peakWatts = it.rawWatts) }
    }

    override fun dismissSpeedAlert() {
        _activeSpeedAlert.value = null
    }

    override suspend fun resetDrainMarker() = Unit

    override suspend fun startRecording(): Long {
        setRecording(true)
        return 1L
    }

    override suspend fun stopRecording(): Boolean {
        setRecording(false)
        return true
    }

    override suspend fun stopRecordingIfSession(sessionId: Long): Boolean {
        setRecording(false)
        return true
    }

    fun setRecording(recording: Boolean) {
        _liveTelemetry.update { it.copy(isRecording = recording) }
    }

    fun setCharging(charging: Boolean) {
        _liveTelemetry.update { it.copy(isCharging = charging, timestampEpochMs = it.timestampEpochMs + 1_000L) }
    }
}

private class FakePreferencesRepository : PreferencesRepository {
    private val _prefs = MutableStateFlow(UserPreferences())
    override val preferences: Flow<UserPreferences> = _prefs.asStateFlow()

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

