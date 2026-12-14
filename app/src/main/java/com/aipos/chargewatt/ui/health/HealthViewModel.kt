package com.aipos.chargewatt.ui.health

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.TemperatureUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class HealthUiState(
    val telemetry: LiveTelemetrySnapshot = LiveTelemetrySnapshot(),
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val designCapacityMah: Int? = null,
    val batteryChemistry: BatteryChemistry = BatteryChemistry.AUTO,
)

@HiltViewModel
class HealthViewModel @Inject constructor(
    private val meterRepository: MeterRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HealthUiState())
    val state: StateFlow<HealthUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                meterRepository.liveTelemetry,
                preferencesRepository.preferences,
            ) { telemetry, prefs -> telemetry to prefs }
                .collect { (telemetry, prefs) ->
                    _state.update { current ->
                        current.copy(
                            telemetry = telemetry,
                            temperatureUnit = prefs.temperatureUnit,
                            designCapacityMah = prefs.designCapacityMah,
                            batteryChemistry = prefs.batteryChemistry,
                        )
                    }
                }
        }
    }
}

