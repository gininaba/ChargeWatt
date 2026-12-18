package com.aipos.chargewatt.ui.meter

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.TemperatureUnit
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

enum class ActiveMeterSheet {
    NONE,
    CURRENT,
    THERMAL,
}

@Immutable
data class MeterUiState(
    val telemetry: LiveTelemetrySnapshot = LiveTelemetrySnapshot(),
    val selectedScale: GaugeScale = GaugeScale.SCALE_60,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val activeSheet: ActiveMeterSheet = ActiveMeterSheet.NONE,
    val activeSpeedAlert: ChargingSpeedAlert? = null,
    val hasManualScaleOverride: Boolean = false,
)

sealed interface MeterEvent {
    data class SelectScale(val scale: GaugeScale) : MeterEvent
    data object ResetPeak : MeterEvent
    data object ToggleRecording : MeterEvent
    data object OpenCurrentSheet : MeterEvent
    data object OpenThermalSheet : MeterEvent
    data object DismissSheet : MeterEvent
    data object DismissSpeedAlert : MeterEvent
}

sealed interface MeterEffect {
    data class ShowMessage(@param:StringRes val messageRes: Int) : MeterEffect
    data object StartRecordingService : MeterEffect
    data object StopRecordingService : MeterEffect
}

@HiltViewModel
class MeterViewModel @Inject constructor(
    private val meterRepository: MeterRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(MeterUiState())
    val state: StateFlow<MeterUiState> = _state.asStateFlow()

    private val _effects = Channel<MeterEffect>(Channel.BUFFERED)
    val effects: Flow<MeterEffect> = _effects.receiveAsFlow()

    private var lastDefaultScale: GaugeScale? = null
    private var lastAutoScale: Boolean? = null
    private var lastObservedCharging: Boolean? = null

    init {
        viewModelScope.launch {
            combine(
                meterRepository.liveTelemetry,
                preferencesRepository.preferences,
                meterRepository.activeSpeedAlert,
            ) { telemetry, prefs, speedAlert -> Triple(telemetry, prefs, speedAlert) }
                .collect { (telemetry, prefs, speedAlert) ->
                    val settingsScaleChanged =
                        (lastDefaultScale != null && lastDefaultScale != prefs.defaultScale) ||
                            (lastAutoScale != null && lastAutoScale != prefs.autoScale)
                    lastDefaultScale = prefs.defaultScale
                    lastAutoScale = prefs.autoScale

                    if (telemetry.timestampEpochMs > 0L) {
                        val wasCharging = lastObservedCharging
                        lastObservedCharging = telemetry.isCharging
                        if (wasCharging == false &&
                            telemetry.isCharging &&
                            prefs.autoStartOnPlugIn &&
                            !telemetry.isRecording
                        ) {
                            _effects.trySend(MeterEffect.StartRecordingService)
                            _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_started))
                        }
                    }

                    _state.update { current ->
                        val effectiveManualOverride = if (settingsScaleChanged) {
                            false
                        } else {
                            current.hasManualScaleOverride
                        }
                        val baseScale = if (effectiveManualOverride) {
                            current.selectedScale
                        } else {
                            prefs.defaultScale
                        }
                        val resolvedScale = if (prefs.autoScale && !effectiveManualOverride) {
                            PowerCalculator.selectAutoScale(telemetry.smoothedWatts, baseScale)
                        } else {
                            baseScale
                        }
                        current.copy(
                            telemetry = telemetry,
                            selectedScale = resolvedScale,
                            temperatureUnit = prefs.temperatureUnit,
                            activeSpeedAlert = speedAlert,
                            hasManualScaleOverride = effectiveManualOverride,
                        )
                    }
                }
        }

        viewModelScope.launch {
            meterRepository.recordingEvents.collect { event ->
                when (event) {
                    RecordingEvent.AutoStoppedOnUnplug -> {
                        _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_auto_stopped))
                    }
                    RecordingEvent.AutoStoppedOnPlugIn -> {
                        _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_auto_stopped_plug_in))
                    }
                    RecordingEvent.DiscardedShortSession -> {
                        _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_discarded_short))
                    }
                    RecordingEvent.StoppedForDeletion -> Unit
                }
            }
        }
    }

    fun onEvent(event: MeterEvent) {
        when (event) {
            is MeterEvent.SelectScale -> {
                _state.update { current ->
                    current.copy(
                        selectedScale = event.scale,
                        hasManualScaleOverride = true,
                    )
                }
            }
            MeterEvent.ResetPeak -> {
                meterRepository.resetPeak()
                _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_peak_reset))
            }
            MeterEvent.ToggleRecording -> {
                val isCurrentlyRecording = _state.value.telemetry.isRecording
                if (isCurrentlyRecording) {
                    _effects.trySend(MeterEffect.StopRecordingService)
                    _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_saved))
                } else {
                    _effects.trySend(MeterEffect.StartRecordingService)
                    _effects.trySend(MeterEffect.ShowMessage(R.string.snackbar_recording_started))
                }
            }
            MeterEvent.OpenCurrentSheet -> {
                _state.update { it.copy(activeSheet = ActiveMeterSheet.CURRENT) }
            }
            MeterEvent.OpenThermalSheet -> {
                _state.update { it.copy(activeSheet = ActiveMeterSheet.THERMAL) }
            }
            MeterEvent.DismissSheet -> {
                _state.update { it.copy(activeSheet = ActiveMeterSheet.NONE) }
            }
            MeterEvent.DismissSpeedAlert -> {
                meterRepository.dismissSpeedAlert()
            }
        }
    }
}

