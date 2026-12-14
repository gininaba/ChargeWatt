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
import com.aipos.chargewatt.data.repository.MeterRepository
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
    val highTempThresholdCelsius: Int = 40,
    val recentChargerTags: List<String> = emptyList(),
    val showDeleteDialog: Boolean = false,
    val showEditTagDialog: Boolean = false,
)

sealed interface SessionDetailEvent {
    data object ExportCsv : SessionDetailEvent
    data object RequestDelete : SessionDetailEvent
    data object ConfirmDelete : SessionDetailEvent
    data object DismissDelete : SessionDetailEvent
    data object OpenEditTagDialog : SessionDetailEvent
    data object DismissEditTagDialog : SessionDetailEvent
    data class SaveMetadata(val chargerTag: String?, val notes: String?) : SessionDetailEvent
}

sealed interface SessionDetailEffect {
    data class ShareCsv(val uri: Uri) : SessionDetailEffect
    data class ShowMessage(@param:StringRes val messageRes: Int) : SessionDetailEffect
    data object NavigateBack : SessionDetailEffect
}

@HiltViewModel
class SessionDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sessionRepository: SessionRepository,
    private val preferencesRepository: PreferencesRepository,
    private val meterRepository: MeterRepository,
) : ViewModel() {

    private val sessionId: Long = savedStateHandle.get<Long>("sessionId")
        ?: savedStateHandle.toRoute<SessionDetailRoute>().sessionId

    private val _state = MutableStateFlow(SessionDetailUiState())
    val state: StateFlow<SessionDetailUiState> = _state.asStateFlow()

    private val _effects = Channel<SessionDetailEffect>(Channel.BUFFERED)
    val effects: Flow<SessionDetailEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionRepository.observeSessionDetail(sessionId),
                preferencesRepository.preferences,
                sessionRepository.observeRecentChargerTags(),
            ) { detail, prefs, recentTags ->
                DetailStreamTuple(
                    detail = detail,
                    temperatureUnit = prefs.temperatureUnit,
                    highTempThresholdCelsius = prefs.highTempThresholdCelsius,
                    recentTags = recentTags,
                )
            }.collect { (detail, tempUnit, highTempThresholdC, recentTags) ->
                _state.update { current ->
                    current.copy(
                        isLoading = false,
                        detail = detail,
                        temperatureUnit = tempUnit,
                        highTempThresholdCelsius = highTempThresholdC,
                        recentChargerTags = recentTags,
                    )
                }
            }
        }
    }

    fun onEvent(event: SessionDetailEvent) {
        when (event) {
            SessionDetailEvent.ExportCsv -> {
                viewModelScope.launch {
                    sessionRepository.exportSessionToCsvUri(sessionId)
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
                    meterRepository.stopRecordingIfSession(sessionId)
                    sessionRepository.deleteSession(sessionId)
                    _effects.trySend(SessionDetailEffect.NavigateBack)
                }
            }
            SessionDetailEvent.OpenEditTagDialog -> {
                _state.update { it.copy(showEditTagDialog = true) }
            }
            SessionDetailEvent.DismissEditTagDialog -> {
                _state.update { it.copy(showEditTagDialog = false) }
            }
            is SessionDetailEvent.SaveMetadata -> {
                _state.update { it.copy(showEditTagDialog = false) }
                viewModelScope.launch {
                    sessionRepository.updateSessionMetadata(
                        sessionId = sessionId,
                        chargerTag = event.chargerTag,
                        notes = event.notes,
                    )
                    _effects.trySend(
                        SessionDetailEffect.ShowMessage(R.string.snackbar_session_tag_saved)
                    )
                }
            }
        }
    }
}

private data class DetailStreamTuple(
    val detail: SessionDetailData?,
    val temperatureUnit: TemperatureUnit,
    val highTempThresholdCelsius: Int,
    val recentTags: List<String>,
)
