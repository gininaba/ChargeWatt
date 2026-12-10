package com.aipos.chargewatt.ui.history

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.navigation.SessionDetailRoute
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

@Immutable
data class SessionDetailUiState(
    val isLoading: Boolean = true,
    val detail: SessionDetailData? = null,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val showDeleteDialog: Boolean = false,
)

sealed interface SessionDetailEvent {
    data object ExportCsv : SessionDetailEvent
    data object RequestDelete : SessionDetailEvent
    data object ConfirmDelete : SessionDetailEvent
    data object DismissDelete : SessionDetailEvent
}

sealed interface SessionDetailEffect {
    data class ShareCsv(val uri: Uri) : SessionDetailEffect
    data class ShowMessage(@StringRes val messageRes: Int) : SessionDetailEffect
    data object NavigateBack : SessionDetailEffect
}

@HiltViewModel
class SessionDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessionRepository: SessionRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<SessionDetailRoute>()

    private val _state = MutableStateFlow(SessionDetailUiState())
    val state: StateFlow<SessionDetailUiState> = _state.asStateFlow()

    private val _effects = Channel<SessionDetailEffect>(Channel.BUFFERED)
    val effects: Flow<SessionDetailEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionRepository.observeSessionDetail(route.sessionId),
                preferencesRepository.preferences,
            ) { detail, prefs -> detail to prefs.temperatureUnit }
                .collect { (detail, tempUnit) ->
                    _state.update { current ->
                        current.copy(
                            isLoading = false,
                            detail = detail,
                            temperatureUnit = tempUnit,
                        )
                    }
                }
        }
    }

    fun onEvent(event: SessionDetailEvent) {
        when (event) {
            SessionDetailEvent.ExportCsv -> {
                viewModelScope.launch {
                    sessionRepository.exportSessionToCsvUri(route.sessionId)
                        .onSuccess { uri ->
                            _effects.trySend(SessionDetailEffect.ShareCsv(uri))
                        }
                        .onFailure {
                            _effects.trySend(
                                SessionDetailEffect.ShowMessage(R.string.session_export_failed)
                            )
                        }
                }
            }
            SessionDetailEvent.RequestDelete -> {
                _state.update { it.copy(showDeleteDialog = true) }
            }
            SessionDetailEvent.DismissDelete -> {
                _state.update { it.copy(showDeleteDialog = false) }
            }
            SessionDetailEvent.ConfirmDelete -> {
                _state.update { it.copy(showDeleteDialog = false) }
                viewModelScope.launch {
                    sessionRepository.deleteSession(route.sessionId)
                    _effects.trySend(SessionDetailEffect.NavigateBack)
                }
            }
        }
    }
}

