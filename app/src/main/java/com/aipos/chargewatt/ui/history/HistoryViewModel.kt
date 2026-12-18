package com.aipos.chargewatt.ui.history

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.BackupImportResult
import com.aipos.chargewatt.domain.model.ChargerBenchmarkEntry
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TemperatureUnit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SessionTypeFilter {
    ALL,
    CHARGING,
    DISCHARGE,
}

@Immutable
data class HistoryUiState(
    val isLoading: Boolean = true,
    val sessions: List<ChargingSessionSummary> = emptyList(),
    val stats: LifetimeStats = LifetimeStats(),
    val availableTags: List<String> = emptyList(),
    val selectedTypeFilter: SessionTypeFilter = SessionTypeFilter.ALL,
    val selectedTagFilter: String? = null,
    val selectedSessionId: Long? = null,
    val selectedDetail: SessionDetailData? = null,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val highTempThresholdCelsius: Int = 40,
    val recentChargerTags: List<String> = emptyList(),
    val chargerLeaderboard: List<ChargerBenchmarkEntry> = emptyList(),
    val showLeaderboardSheet: Boolean = false,
    val showEditTagDialog: Boolean = false,
    val pendingDeleteId: Long? = null,
    val isCompareMode: Boolean = false,
    val compareSelectedIds: List<Long> = emptyList(),
) {
    val hasDischargeSessions: Boolean
        get() = sessions.any { it.sessionType == SessionType.DISCHARGE }

    val visibleSessions: List<ChargingSessionSummary>
        get() = filterSessions(sessions, selectedTypeFilter, selectedTagFilter)
}

sealed interface HistoryEvent {
    data class SelectTypeFilter(val filter: SessionTypeFilter) : HistoryEvent
    data class SelectTagFilter(val tag: String?) : HistoryEvent
    data class SelectSession(val sessionId: Long) : HistoryEvent
    data class RequestDelete(val sessionId: Long) : HistoryEvent
    data object ConfirmDelete : HistoryEvent
    data object DismissDelete : HistoryEvent
    data object OpenSelectedEditTagDialog : HistoryEvent
    data object DismissSelectedEditTagDialog : HistoryEvent
    data class SaveSelectedMetadata(val chargerTag: String?, val notes: String?) : HistoryEvent
    data object ExportSelectedCsv : HistoryEvent
    data object ExportAllSummaryCsv : HistoryEvent
    data object ExportFullJsonBackup : HistoryEvent
    data class ImportFullJsonBackup(val uri: Uri) : HistoryEvent
    data object OpenLeaderboard : HistoryEvent
    data object DismissLeaderboard : HistoryEvent
    data object ToggleCompareMode : HistoryEvent
    data class ToggleCompareSelection(val sessionId: Long) : HistoryEvent
}

sealed interface HistoryEffect {
    data class ShareFile(
        val uri: Uri,
        val mimeType: String,
        @param:StringRes val chooserTitleRes: Int,
    ) : HistoryEffect
    data class ShowMessage(@param:StringRes val messageRes: Int) : HistoryEffect
    data class ShowImportResult(val result: BackupImportResult) : HistoryEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val preferencesRepository: PreferencesRepository,
    private val meterRepository: MeterRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    private val _effects = Channel<HistoryEffect>(Channel.BUFFERED)
    val effects: Flow<HistoryEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                sessionRepository.observeSessions(),
                sessionRepository.observeLifetimeStats(),
                preferencesRepository.preferences,
                sessionRepository.observeRecentChargerTags(),
            ) { sessions, stats, prefs, recentTags ->
                HistoryStreamTuple(
                    sessions = sessions,
                    stats = stats,
                    temperatureUnit = prefs.temperatureUnit,
                    highTempThresholdCelsius = prefs.highTempThresholdCelsius,
                    recentTags = recentTags,
                )
            }.collect { (sessions, stats, tempUnit, tempThresholdC, recentTags) ->
                val distinctTags = sessions
                    .mapNotNull { it.chargerTag?.trim()?.takeIf { tag -> tag.isNotEmpty() } }
                    .distinct()
                val leaderboard = PowerCalculator.computeChargerLeaderboard(sessions)
                _state.update { current ->
                    val activeFilter = current.selectedTagFilter?.takeIf { it in distinctTags }
                    val activeType = if (sessions.any { it.sessionType == SessionType.DISCHARGE }) {
                        current.selectedTypeFilter
                    } else {
                        SessionTypeFilter.ALL
                    }
                    val visible = filterSessions(sessions, activeType, activeFilter)
                    val resolvedSelectedId = current.selectedSessionId
                        ?.takeIf { id -> visible.any { it.id == id } }
                        ?: visible.firstOrNull()?.id
                    val validCompareIds = current.compareSelectedIds.filter { id ->
                        sessions.any { it.id == id }
                    }
                    current.copy(
                        isLoading = false,
                        sessions = sessions,
                        stats = stats,
                        availableTags = distinctTags,
                        selectedTypeFilter = activeType,
                        selectedTagFilter = activeFilter,
                        selectedSessionId = resolvedSelectedId,
                        temperatureUnit = tempUnit,
                        highTempThresholdCelsius = tempThresholdC,
                        recentChargerTags = recentTags,
                        chargerLeaderboard = leaderboard,
                        showLeaderboardSheet = current.showLeaderboardSheet && leaderboard.isNotEmpty(),
                        isCompareMode = current.isCompareMode && sessions.size >= 2,
                        compareSelectedIds = validCompareIds,
                    )
                }
            }
        }

        viewModelScope.launch {
            _state
                .map { it.selectedSessionId }
                .distinctUntilChanged()
                .flatMapLatest { id ->
                    if (id == null) flowOf(null) else sessionRepository.observeSessionDetail(id)
                }
                .collect { detail ->
                    _state.update { it.copy(selectedDetail = detail) }
                }
        }
    }

    fun onEvent(event: HistoryEvent) {
        when (event) {
            is HistoryEvent.SelectTypeFilter -> {
                _state.update { current ->
                    val visible = filterSessions(
                        sessions = current.sessions,
                        typeFilter = event.filter,
                        tagFilter = current.selectedTagFilter,
                    )
                    val resolvedSelectedId = current.selectedSessionId
                        ?.takeIf { id -> visible.any { it.id == id } }
                        ?: visible.firstOrNull()?.id
                    current.copy(
                        selectedTypeFilter = event.filter,
                        selectedSessionId = resolvedSelectedId,
                    )
                }
            }
            is HistoryEvent.SelectTagFilter -> {
                _state.update { current ->
                    val nextFilter = if (current.selectedTagFilter == event.tag) null else event.tag
                    val visible = filterSessions(
                        sessions = current.sessions,
                        typeFilter = current.selectedTypeFilter,
                        tagFilter = nextFilter,
                    )
                    val resolvedSelectedId = current.selectedSessionId
                        ?.takeIf { id -> visible.any { it.id == id } }
                        ?: visible.firstOrNull()?.id
                    current.copy(
                        selectedTagFilter = nextFilter,
                        selectedSessionId = resolvedSelectedId,
                    )
                }
            }
            is HistoryEvent.SelectSession -> {
                _state.update { it.copy(selectedSessionId = event.sessionId) }
            }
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
                    val stoppedActive = meterRepository.stopRecordingIfSession(targetId)
                    sessionRepository.deleteSession(targetId)
                    if (stoppedActive) {
                        _effects.trySend(
                            HistoryEffect.ShowMessage(R.string.snackbar_recording_stopped_deleted)
                        )
                    }
                }
            }
            HistoryEvent.OpenSelectedEditTagDialog -> {
                _state.update { it.copy(showEditTagDialog = true) }
            }
            HistoryEvent.DismissSelectedEditTagDialog -> {
                _state.update { it.copy(showEditTagDialog = false) }
            }
            is HistoryEvent.SaveSelectedMetadata -> {
                val targetId = _state.value.selectedSessionId ?: return
                _state.update { it.copy(showEditTagDialog = false) }
                viewModelScope.launch {
                    sessionRepository.updateSessionMetadata(
                        sessionId = targetId,
                        chargerTag = event.chargerTag,
                        notes = event.notes,
                    )
                    _effects.trySend(HistoryEffect.ShowMessage(R.string.snackbar_session_tag_saved))
                }
            }
            HistoryEvent.ExportSelectedCsv -> {
                val targetId = _state.value.selectedSessionId ?: return
                viewModelScope.launch {
                    sessionRepository.exportSessionToCsvUri(targetId)
                        .onSuccess { uri ->
                            _effects.trySend(
                                HistoryEffect.ShareFile(
                                    uri = uri,
                                    mimeType = "text/csv",
                                    chooserTitleRes = R.string.session_export_chooser,
                                )
                            )
                        }
                        .onFailure {
                            _effects.trySend(HistoryEffect.ShowMessage(R.string.session_export_failed))
                        }
                }
            }
            HistoryEvent.ExportAllSummaryCsv -> {
                if (_state.value.sessions.isEmpty()) {
                    _effects.trySend(HistoryEffect.ShowMessage(R.string.history_export_empty))
                    return
                }
                viewModelScope.launch {
                    sessionRepository.exportAllSessionsSummaryCsvUri()
                        .onSuccess { uri ->
                            _effects.trySend(
                                HistoryEffect.ShareFile(
                                    uri = uri,
                                    mimeType = "text/csv",
                                    chooserTitleRes = R.string.share_summary_csv_title,
                                )
                            )
                        }
                        .onFailure {
                            _effects.trySend(HistoryEffect.ShowMessage(R.string.session_export_failed))
                        }
                }
            }
            HistoryEvent.ExportFullJsonBackup -> {
                if (_state.value.sessions.isEmpty()) {
                    _effects.trySend(HistoryEffect.ShowMessage(R.string.history_export_empty))
                    return
                }
                viewModelScope.launch {
                    sessionRepository.exportFullJsonBackupUri()
                        .onSuccess { uri ->
                            _effects.trySend(
                                HistoryEffect.ShareFile(
                                    uri = uri,
                                    mimeType = "application/json",
                                    chooserTitleRes = R.string.share_full_json_title,
                                )
                            )
                        }
                        .onFailure {
                            _effects.trySend(HistoryEffect.ShowMessage(R.string.session_export_failed))
                        }
                }
            }
            is HistoryEvent.ImportFullJsonBackup -> {
                viewModelScope.launch {
                    sessionRepository.importFullJsonBackup(event.uri)
                        .onSuccess { result ->
                            _effects.trySend(HistoryEffect.ShowImportResult(result))
                        }
                        .onFailure {
                            _effects.trySend(HistoryEffect.ShowMessage(R.string.history_import_failed))
                        }
                }
            }
            HistoryEvent.OpenLeaderboard -> {
                if (_state.value.chargerLeaderboard.isNotEmpty()) {
                    _state.update { it.copy(showLeaderboardSheet = true) }
                }
            }
            HistoryEvent.DismissLeaderboard -> {
                _state.update { it.copy(showLeaderboardSheet = false) }
            }
            HistoryEvent.ToggleCompareMode -> {
                _state.update { current ->
                    val nextMode = !current.isCompareMode && current.sessions.size >= 2
                    current.copy(
                        isCompareMode = nextMode,
                        compareSelectedIds = emptyList(),
                    )
                }
            }
            is HistoryEvent.ToggleCompareSelection -> {
                _state.update { current ->
                    val nextIds = when {
                        event.sessionId in current.compareSelectedIds ->
                            current.compareSelectedIds - event.sessionId
                        current.compareSelectedIds.size < 2 ->
                            current.compareSelectedIds + event.sessionId
                        else ->
                            listOf(current.compareSelectedIds.last(), event.sessionId)
                    }
                    current.copy(compareSelectedIds = nextIds)
                }
            }
        }
    }
}

private data class HistoryStreamTuple(
    val sessions: List<ChargingSessionSummary>,
    val stats: LifetimeStats,
    val temperatureUnit: TemperatureUnit,
    val highTempThresholdCelsius: Int,
    val recentTags: List<String>,
)

private fun filterSessions(
    sessions: List<ChargingSessionSummary>,
    typeFilter: SessionTypeFilter,
    tagFilter: String?,
): List<ChargingSessionSummary> = sessions.filter { session ->
    val matchesType = when (typeFilter) {
        SessionTypeFilter.ALL -> true
        SessionTypeFilter.CHARGING -> session.sessionType == SessionType.CHARGING
        SessionTypeFilter.DISCHARGE -> session.sessionType == SessionType.DISCHARGE
    }
    val matchesTag = tagFilter == null || session.chargerTag == tagFilter
    matchesType && matchesTag
}
