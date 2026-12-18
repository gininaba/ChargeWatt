package com.aipos.chargewatt.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.domain.model.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val showCapacityDialog: Boolean = false,
    val showWhatsNewSheet: Boolean = false,
)

sealed interface SettingsEvent {
    data class SetThemeMode(val mode: ThemeMode) : SettingsEvent
    data class SetDynamicColor(val enabled: Boolean) : SettingsEvent
    data class SetSkipSplashAnimation(val enabled: Boolean) : SettingsEvent
    data class SetTemperatureUnit(val unit: TemperatureUnit) : SettingsEvent
    data class SetDefaultScale(val scale: GaugeScale) : SettingsEvent
    data class SetAutoScale(val enabled: Boolean) : SettingsEvent
    data class SetSamplingInterval(val intervalMs: Long) : SettingsEvent
    data class SetDualCellMode(val enabled: Boolean) : SettingsEvent
    data class SetCurrentUnitMode(val mode: CurrentUnitMode) : SettingsEvent
    data class SetInvertPolarity(val enabled: Boolean) : SettingsEvent
    data class SetAutoStopOnUnplug(val enabled: Boolean) : SettingsEvent
    data class SetAutoStartOnPlugIn(val enabled: Boolean) : SettingsEvent
    data class SetDiscardShortSessions(val enabled: Boolean) : SettingsEvent
    data class SetSpeedAlertsEnabled(val enabled: Boolean) : SettingsEvent
    data class SetSlowChargeThreshold(val watts: Int) : SettingsEvent
    data class SetTargetSpeedThreshold(val watts: Int?) : SettingsEvent
    data class SetSpeedDropAlertEnabled(val enabled: Boolean) : SettingsEvent
    data class SetChargeLimitTargetPct(val percent: Int?) : SettingsEvent
    data class SetHighTempAlertEnabled(val enabled: Boolean) : SettingsEvent
    data class SetHighTempThresholdCelsius(val celsius: Int) : SettingsEvent
    data class SetHighPrioritySafetyAlerts(val enabled: Boolean) : SettingsEvent
    data class SetAutomationBroadcastEnabled(val enabled: Boolean) : SettingsEvent
    data class SetBatteryChemistry(val chemistry: BatteryChemistry) : SettingsEvent
    data object OpenCapacityDialog : SettingsEvent
    data object DismissCapacityDialog : SettingsEvent
    data class SaveDesignCapacity(val capacityMah: Int?) : SettingsEvent
    data object OpenWhatsNew : SettingsEvent
    data object DismissWhatsNew : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                _state.update { it.copy(preferences = prefs) }
            }
        }
    }

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SetThemeMode -> launchUpdate {
                preferencesRepository.setThemeMode(event.mode)
            }
            is SettingsEvent.SetDynamicColor -> launchUpdate {
                preferencesRepository.setUseDynamicColor(event.enabled)
            }
            is SettingsEvent.SetSkipSplashAnimation -> launchUpdate {
                preferencesRepository.setSkipSplashAnimation(event.enabled)
            }
            is SettingsEvent.SetTemperatureUnit -> launchUpdate {
                preferencesRepository.setTemperatureUnit(event.unit)
            }
            is SettingsEvent.SetDefaultScale -> launchUpdate {
                preferencesRepository.setDefaultScale(event.scale)
            }
            is SettingsEvent.SetAutoScale -> launchUpdate {
                preferencesRepository.setAutoScale(event.enabled)
            }
            is SettingsEvent.SetSamplingInterval -> launchUpdate {
                preferencesRepository.setSamplingIntervalMs(event.intervalMs)
            }
            is SettingsEvent.SetDualCellMode -> launchUpdate {
                preferencesRepository.setDualCellMode(event.enabled)
            }
            is SettingsEvent.SetCurrentUnitMode -> launchUpdate {
                preferencesRepository.setCurrentUnitMode(event.mode)
            }
            is SettingsEvent.SetInvertPolarity -> launchUpdate {
                preferencesRepository.setInvertPolarity(event.enabled)
            }
            is SettingsEvent.SetAutoStopOnUnplug -> launchUpdate {
                preferencesRepository.setAutoStopOnUnplug(event.enabled)
            }
            is SettingsEvent.SetAutoStartOnPlugIn -> launchUpdate {
                preferencesRepository.setAutoStartOnPlugIn(event.enabled)
            }
            is SettingsEvent.SetDiscardShortSessions -> launchUpdate {
                preferencesRepository.setDiscardShortSessions(event.enabled)
            }
            is SettingsEvent.SetSpeedAlertsEnabled -> launchUpdate {
                preferencesRepository.setSpeedAlertsEnabled(event.enabled)
            }
            is SettingsEvent.SetSlowChargeThreshold -> launchUpdate {
                preferencesRepository.setSlowChargeThresholdWatts(event.watts)
            }
            is SettingsEvent.SetTargetSpeedThreshold -> launchUpdate {
                preferencesRepository.setTargetSpeedThresholdWatts(event.watts)
            }
            is SettingsEvent.SetSpeedDropAlertEnabled -> launchUpdate {
                preferencesRepository.setSpeedDropAlertEnabled(event.enabled)
            }
            is SettingsEvent.SetChargeLimitTargetPct -> launchUpdate {
                preferencesRepository.setChargeLimitTargetPct(event.percent)
            }
            is SettingsEvent.SetHighTempAlertEnabled -> launchUpdate {
                preferencesRepository.setHighTempAlertEnabled(event.enabled)
            }
            is SettingsEvent.SetHighTempThresholdCelsius -> launchUpdate {
                preferencesRepository.setHighTempThresholdCelsius(event.celsius)
            }
            is SettingsEvent.SetHighPrioritySafetyAlerts -> launchUpdate {
                preferencesRepository.setHighPrioritySafetyAlerts(event.enabled)
            }
            is SettingsEvent.SetAutomationBroadcastEnabled -> launchUpdate {
                preferencesRepository.setAutomationBroadcastEnabled(event.enabled)
            }
            is SettingsEvent.SetBatteryChemistry -> launchUpdate {
                preferencesRepository.setBatteryChemistry(event.chemistry)
            }
            SettingsEvent.OpenCapacityDialog -> {
                _state.update { it.copy(showCapacityDialog = true) }
            }
            SettingsEvent.DismissCapacityDialog -> {
                _state.update { it.copy(showCapacityDialog = false) }
            }
            is SettingsEvent.SaveDesignCapacity -> {
                _state.update { it.copy(showCapacityDialog = false) }
                launchUpdate {
                    preferencesRepository.setDesignCapacityMah(event.capacityMah)
                }
            }
            SettingsEvent.OpenWhatsNew -> {
                _state.update { it.copy(showWhatsNewSheet = true) }
            }
            SettingsEvent.DismissWhatsNew -> {
                _state.update { it.copy(showWhatsNewSheet = false) }
            }
        }
    }

    private fun launchUpdate(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

