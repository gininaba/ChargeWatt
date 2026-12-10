package com.aipos.chargewatt.ui.history

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class HistoryUiState(
    val isLoading: Boolean = true,
    val sessions: List<ChargingSessionSummary> = emptyList(),
    val stats: LifetimeStats = LifetimeStats(),
    val pendingDeleteId: Long? = null,
)

sealed interface HistoryEvent {
    data class RequestDelete(val sessionId: Long) : HistoryEvent
    data object ConfirmDelete : HistoryEvent
    data object DismissDelete : HistoryEvent
}

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionRepository.observeSessions(),
                sessionRepository.observeLifetimeStats(),
            ) { sessions, stats -> sessions to stats }
                .collect { (sessions, stats) ->
                    _state.update { current ->
                        current.copy(
                            isLoading = false,
                            sessions = sessions,
                            stats = stats,
                        )
                    }
                }
        }
    }

    fun onEvent(event: HistoryEvent) {
        when (event) {
            is HistoryEvent.RequestDelete -> {
                _state.update { it.copy(pendingDeleteId = event.sessionId) }
            }
            HistoryEvent.DismissDelete -> {
                _state.update { it.copy(pendingDeleteId = null) }
            }
            HistoryEvent.ConfirmDelete -> {
                val targetId = _state.value.pendingDeleteId ?: return
                _state.update { it.copy(pendingDeleteId = null) }
                viewModelScope.launch {
                    sessionRepository.deleteSession(targetId)
                }
            }
        }
    }
}

