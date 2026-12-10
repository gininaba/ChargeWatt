package com.aipos.chargewatt.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.navigation.SessionComparisonRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ComparisonMetric {
    POWER,
    TEMPERATURE,
}

@Immutable
data class SessionComparisonUiState(
    val isLoading: Boolean = true,
    val sessionA: SessionDetailData? = null,
    val sessionB: SessionDetailData? = null,
    val metric: ComparisonMetric = ComparisonMetric.POWER,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
)

sealed interface SessionComparisonEvent {
    data class SelectMetric(val metric: ComparisonMetric) : SessionComparisonEvent
}

@HiltViewModel
class SessionComparisonViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    sessionRepository: SessionRepository,
    preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val sessionAId: Long = savedStateHandle.get<Long>("sessionAId")
        ?: savedStateHandle.toRoute<SessionComparisonRoute>().sessionAId

    private val sessionBId: Long = savedStateHandle.get<Long>("sessionBId")
        ?: savedStateHandle.toRoute<SessionComparisonRoute>().sessionBId

    private val _state = MutableStateFlow(SessionComparisonUiState())
    val state: StateFlow<SessionComparisonUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionRepository.observeSessionDetail(sessionAId),
                sessionRepository.observeSessionDetail(sessionBId),
                preferencesRepository.preferences,
            ) { detailA, detailB, prefs ->
                Triple(detailA, detailB, prefs.temperatureUnit)
            }.collect { (detailA, detailB, tempUnit) ->
                _state.update { current ->
                    current.copy(
                        isLoading = false,
                        sessionA = detailA,
                        sessionB = detailB,
                        temperatureUnit = tempUnit,
                    )
                }
            }
        }
    }

    fun onEvent(event: SessionComparisonEvent) {
        when (event) {
            is SessionComparisonEvent.SelectMetric -> {
                _state.update { it.copy(metric = event.metric) }
            }
        }
    }
}
