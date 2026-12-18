package com.aipos.chargewatt.ui.drain

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.drain.AppUsageSource
import com.aipos.chargewatt.data.meter.ClockProvider
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.AppDrainEntry
import com.aipos.chargewatt.domain.model.DeepSleepSnapshot
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DrainWindowMode {
    SINCE_MARKER,
    SINCE_BOOT,
}

@Immutable
data class DrainUiState(
    val telemetry: LiveTelemetrySnapshot = LiveTelemetrySnapshot(),
    val windowMode: DrainWindowMode = DrainWindowMode.SINCE_MARKER,
    val drainMarker: DrainMarker? = null,
    val deepSleep: DeepSleepSnapshot = DeepSleepSnapshot(),
    val hasUsageAccess: Boolean = false,
    val appWindowHours: Int = 24,
    val isLoadingApps: Boolean = false,
    val appEntries: List<AppDrainEntry> = emptyList(),
)

sealed interface DrainEvent {
    data class SelectWindowMode(val mode: DrainWindowMode) : DrainEvent
    data object ResetMarker : DrainEvent
    data object ToggleDrainRecording : DrainEvent
    data class SelectAppWindowHours(val hours: Int) : DrainEvent
    data object RefreshUsageAccessAndApps : DrainEvent
    data class StopAndInspectApp(val packageName: String, val appLabel: String) : DrainEvent
}

sealed interface DrainEffect {
    data class ShowMessage(@param:StringRes val messageRes: Int) : DrainEffect
    data object StartRecordingService : DrainEffect
    data object StopRecordingService : DrainEffect
    data class OpenAppInfo(val packageName: String, val appLabel: String) : DrainEffect
}

@HiltViewModel
class DrainViewModel @Inject constructor(
    private val meterRepository: MeterRepository,
    private val preferencesRepository: PreferencesRepository,
    private val appUsageSource: AppUsageSource,
    private val clockProvider: ClockProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(DrainUiState())
    val state: StateFlow<DrainUiState> = _state.asStateFlow()

    private val _effects = Channel<DrainEffect>(Channel.BUFFERED)
    val effects: Flow<DrainEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                meterRepository.liveTelemetry,
                preferencesRepository.preferences,
            ) { telemetry, prefs -> telemetry to prefs }
                .collect { (telemetry, prefs) ->
                    _state.update { current ->
                        val deepSleep = PowerCalculator.computeDeepSleepSnapshot(
                            nowElapsedRealtimeMs = clockProvider.elapsedRealtimeMs(),
                            nowUptimeMs = clockProvider.uptimeMs(),
                            currentLevelPct = telemetry.levelPercent,
                            currentChargeCounterUah = telemetry.chargeCounterMah?.times(1000L),
                            marker = prefs.drainMarker,
                            useMarker = current.windowMode == DrainWindowMode.SINCE_MARKER,
                        )
                        current.copy(
                            telemetry = telemetry,
                            drainMarker = prefs.drainMarker,
                            deepSleep = deepSleep,
                        )
                    }
                }
        }
        refreshApps()
    }

    fun onEvent(event: DrainEvent) {
        when (event) {
            is DrainEvent.SelectWindowMode -> {
                _state.update { current ->
                    val deepSleep = PowerCalculator.computeDeepSleepSnapshot(
                        nowElapsedRealtimeMs = clockProvider.elapsedRealtimeMs(),
                        nowUptimeMs = clockProvider.uptimeMs(),
                        currentLevelPct = current.telemetry.levelPercent,
                        currentChargeCounterUah = current.telemetry.chargeCounterMah?.times(1000L),
                        marker = current.drainMarker,
                        useMarker = event.mode == DrainWindowMode.SINCE_MARKER,
                    )
                    current.copy(
                        windowMode = event.mode,
                        deepSleep = deepSleep,
                    )
                }
            }
            DrainEvent.ResetMarker -> {
                viewModelScope.launch {
                    meterRepository.resetDrainMarker()
                    _state.update { it.copy(windowMode = DrainWindowMode.SINCE_MARKER) }
                    _effects.trySend(DrainEffect.ShowMessage(R.string.drain_marker_reset_snackbar))
                }
            }
            DrainEvent.ToggleDrainRecording -> {
                if (_state.value.telemetry.isRecording) {
                    _effects.trySend(DrainEffect.StopRecordingService)
                    _effects.trySend(DrainEffect.ShowMessage(R.string.snackbar_recording_saved))
                } else {
                    _effects.trySend(DrainEffect.StartRecordingService)
                    _effects.trySend(DrainEffect.ShowMessage(R.string.drain_recording_started))
                }
            }
            is DrainEvent.SelectAppWindowHours -> {
                if (_state.value.appWindowHours != event.hours) {
                    _state.update { it.copy(appWindowHours = event.hours) }
                    refreshApps()
                }
            }
            DrainEvent.RefreshUsageAccessAndApps -> {
                refreshApps()
            }
            is DrainEvent.StopAndInspectApp -> {
                appUsageSource.trimBackgroundProcesses(event.packageName)
                _effects.trySend(DrainEffect.OpenAppInfo(event.packageName, event.appLabel))
                _effects.trySend(DrainEffect.ShowMessage(R.string.drain_app_stop_hint))
            }
        }
    }

    private fun refreshApps() {
        viewModelScope.launch {
            val granted = appUsageSource.hasUsageAccess()
            if (!granted) {
                _state.update {
                    it.copy(
                        hasUsageAccess = false,
                        isLoadingApps = false,
                        appEntries = emptyList(),
                    )
                }
                return@launch
            }
            _state.update { it.copy(hasUsageAccess = true, isLoadingApps = true) }
            val windowHours = _state.value.appWindowHours
            val entries = appUsageSource.queryTopApps(windowHours)
            _state.update {
                it.copy(
                    hasUsageAccess = true,
                    isLoadingApps = false,
                    appEntries = entries,
                )
            }
        }
    }
}
