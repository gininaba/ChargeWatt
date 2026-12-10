package com.aipos.chargewatt.ui.meter

import app.cash.turbine.test
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.CurrentUnitMode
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
}

private class FakeMeterRepository : MeterRepository {
    private val _liveTelemetry = MutableStateFlow(
        LiveTelemetrySnapshot(
            smoothedWatts = 42.8,
            rawWatts = 42.8,
            peakWatts = 48.4,
            isCharging = true,
        )
    )
    override val liveTelemetry: StateFlow<LiveTelemetrySnapshot> = _liveTelemetry.asStateFlow()

    private val _activeSpeedAlert = MutableStateFlow<ChargingSpeedAlert?>(null)
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = _activeSpeedAlert.asStateFlow()

    private val _recordingEvents = MutableSharedFlow<RecordingEvent>()
    override val recordingEvents: SharedFlow<RecordingEvent> = _recordingEvents.asSharedFlow()

    var resetPeakCalls = 0
        private set

    override fun resetPeak() {
        resetPeakCalls++
        _liveTelemetry.update { it.copy(peakWatts = it.rawWatts) }
    }

    override fun dismissSpeedAlert() {
        _activeSpeedAlert.value = null
    }

    override suspend fun startRecording(): Long {
        setRecording(true)
        return 1L
    }

    override suspend fun stopRecording(): Boolean {
        setRecording(false)
        return true
    }

    fun setRecording(recording: Boolean) {
        _liveTelemetry.update { it.copy(isRecording = recording) }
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
    override suspend fun setDesignCapacityMah(capacityMah: Int?) = _prefs.update { it.copy(designCapacityMah = capacityMah) }
    override suspend fun setSpeedAlertsEnabled(enabled: Boolean) = _prefs.update { it.copy(speedAlertsEnabled = enabled) }
    override suspend fun setSlowChargeThresholdWatts(watts: Int) = _prefs.update { it.copy(slowChargeThresholdWatts = watts) }
    override suspend fun setTargetSpeedThresholdWatts(watts: Int?) = _prefs.update { it.copy(targetSpeedThresholdWatts = watts) }
    override suspend fun setSpeedDropAlertEnabled(enabled: Boolean) = _prefs.update { it.copy(speedDropAlertEnabled = enabled) }
}

