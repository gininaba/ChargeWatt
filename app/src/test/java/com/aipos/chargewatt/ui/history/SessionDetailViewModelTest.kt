package com.aipos.chargewatt.ui.history

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.BackupImportResult
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.CapacityWearSummary
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionDetailData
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionDetailViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleSession(id: Long = 10L) = ChargingSessionSummary(
        id = id,
        startTimeEpochMs = 1_700_000_000_000L,
        endTimeEpochMs = 1_700_001_000_000L,
        startLevelPct = 20,
        endLevelPct = 70,
        peakWatts = 45.0,
        avgWatts = 36.0,
        maxTempCelsius = 35.0,
        accumulatedWh = 11.2,
        plugSource = PlugSource.AC,
        isActive = false,
    )

    @Test
    fun openAndSaveMetadata_updatesRepositoryAndEmitsSavedSnackbar() = runTest {
        val repo = DetailFakeSessionRepository(sampleSession(10L))
        val prefs = DetailFakePreferencesRepository()
        val vm = SessionDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionId" to 10L)),
            sessionRepository = repo,
            preferencesRepository = prefs,
            meterRepository = DetailFakeMeterRepository(),
        )
        advanceUntilIdle()

        vm.onEvent(SessionDetailEvent.OpenEditTagDialog)
        assertTrue(vm.state.value.showEditTagDialog)

        vm.effects.test {
            vm.onEvent(SessionDetailEvent.SaveMetadata(chargerTag = "Anker 65W", notes = "No case"))
            advanceUntilIdle()
            assertFalse(vm.state.value.showEditTagDialog)
            assertEquals("Anker 65W", vm.state.value.detail?.session?.chargerTag)
            assertEquals("No case", vm.state.value.detail?.session?.notes)
            assertEquals(
                SessionDetailEffect.ShowMessage(R.string.snackbar_session_tag_saved),
                awaitItem(),
            )
        }
    }

    @Test
    fun confirmDelete_removesSessionAndEmitsNavigateBack() = runTest {
        val repo = DetailFakeSessionRepository(sampleSession(10L))
        val prefs = DetailFakePreferencesRepository()
        val meterRepo = DetailFakeMeterRepository()
        val vm = SessionDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionId" to 10L)),
            sessionRepository = repo,
            preferencesRepository = prefs,
            meterRepository = meterRepo,
        )
        advanceUntilIdle()

        vm.effects.test {
            vm.onEvent(SessionDetailEvent.RequestDelete)
            assertTrue(vm.state.value.showDeleteDialog)
            vm.onEvent(SessionDetailEvent.ConfirmDelete)
            advanceUntilIdle()
            assertEquals(SessionDetailEffect.NavigateBack, awaitItem())
            assertEquals(listOf(10L), meterRepo.stoppedSessionIds)
            assertTrue(repo.deletedIds.contains(10L))
        }
    }

    @Test
    fun exportCsvFailure_emitsFailureMessageEffect() = runTest {
        val repo = DetailFakeSessionRepository(sampleSession(10L))
        val prefs = DetailFakePreferencesRepository()
        val vm = SessionDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionId" to 10L)),
            sessionRepository = repo,
            preferencesRepository = prefs,
            meterRepository = DetailFakeMeterRepository(),
        )
        advanceUntilIdle()

        vm.effects.test {
            vm.onEvent(SessionDetailEvent.ExportCsv)
            advanceUntilIdle()
            assertEquals(
                SessionDetailEffect.ShowMessage(R.string.session_export_failed),
                awaitItem(),
            )
        }
    }
}

private class DetailFakeSessionRepository(
    initial: ChargingSessionSummary,
) : SessionRepository {
    private val sessions = MutableStateFlow(listOf(initial))
    val deletedIds = mutableListOf<Long>()

    override fun observeSessions(): Flow<List<ChargingSessionSummary>> = sessions

    override fun observeLifetimeStats(): Flow<LifetimeStats> = sessions.map { LifetimeStats() }

    override fun observeCapacityWearSummary(designCapacityMah: Int?): Flow<CapacityWearSummary> =
        sessions.map { CapacityWearSummary() }

    override fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?> = sessions.map { list ->
        list.firstOrNull { it.id == sessionId }?.let { SessionDetailData(it, emptyList()) }
    }

    override fun observeRecentChargerTags(): Flow<List<String>> = sessions.map { list ->
        list.mapNotNull { it.chargerTag }.distinct()
    }

    override suspend fun updateSessionMetadata(sessionId: Long, chargerTag: String?, notes: String?) {
        sessions.update { list ->
            list.map { if (it.id == sessionId) it.copy(chargerTag = chargerTag, notes = notes) else it }
        }
    }

    override suspend fun deleteSession(sessionId: Long) {
        deletedIds += sessionId
        sessions.update { list -> list.filterNot { it.id == sessionId } }
    }

    override suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri> =
        Result.failure(IllegalStateException("CSV export disabled in JVM test"))

    override suspend fun exportAllSessionsSummaryCsvUri(): Result<Uri> =
        Result.failure(IllegalStateException("CSV export disabled in JVM test"))

    override suspend fun exportFullJsonBackupUri(): Result<Uri> =
        Result.failure(IllegalStateException("JSON export disabled in JVM test"))

    override suspend fun importFullJsonBackup(uri: Uri): Result<BackupImportResult> =
        Result.success(BackupImportResult(importedCount = 0, skippedDuplicates = 0))
}

private class DetailFakeMeterRepository : MeterRepository {
    val stoppedSessionIds = mutableListOf<Long>()
    override val liveTelemetry: StateFlow<LiveTelemetrySnapshot> = MutableStateFlow(LiveTelemetrySnapshot()).asStateFlow()
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = MutableStateFlow<ChargingSpeedAlert?>(null).asStateFlow()
    override val recordingEvents: SharedFlow<RecordingEvent> = MutableSharedFlow<RecordingEvent>().asSharedFlow()
    override fun resetPeak() = Unit
    override fun dismissSpeedAlert() = Unit
    override suspend fun resetDrainMarker() = Unit
    override suspend fun startRecording(): Long = 1L
    override suspend fun stopRecording(): Boolean = true
    override suspend fun stopRecordingIfSession(sessionId: Long): Boolean {
        stoppedSessionIds += sessionId
        return false
    }
}

private class DetailFakePreferencesRepository : PreferencesRepository {
    private val _prefs = MutableStateFlow(UserPreferences())
    override val preferences: Flow<UserPreferences> = _prefs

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
    override suspend fun setAutoStartOnPlugIn(enabled: Boolean) = _prefs.update { it.copy(autoStartOnPlugIn = enabled) }
    override suspend fun setDiscardShortSessions(enabled: Boolean) = _prefs.update { it.copy(discardShortSessions = enabled) }
    override suspend fun setDesignCapacityMah(capacityMah: Int?) = _prefs.update { it.copy(designCapacityMah = capacityMah) }
    override suspend fun setSpeedAlertsEnabled(enabled: Boolean) = _prefs.update { it.copy(speedAlertsEnabled = enabled) }
    override suspend fun setSlowChargeThresholdWatts(watts: Int) = _prefs.update { it.copy(slowChargeThresholdWatts = watts) }
    override suspend fun setTargetSpeedThresholdWatts(watts: Int?) = _prefs.update { it.copy(targetSpeedThresholdWatts = watts) }
    override suspend fun setSpeedDropAlertEnabled(enabled: Boolean) = _prefs.update { it.copy(speedDropAlertEnabled = enabled) }
    override suspend fun setChargeLimitTargetPct(percent: Int?) = _prefs.update { it.copy(chargeLimitTargetPct = percent) }
    override suspend fun setHighTempAlertEnabled(enabled: Boolean) = _prefs.update { it.copy(highTempAlertEnabled = enabled) }
    override suspend fun setHighTempThresholdCelsius(celsius: Int) = _prefs.update { it.copy(highTempThresholdCelsius = celsius) }
    override suspend fun setHighPrioritySafetyAlerts(enabled: Boolean) = _prefs.update { it.copy(highPrioritySafetyAlerts = enabled) }
    override suspend fun setAutomationBroadcastEnabled(enabled: Boolean) = _prefs.update { it.copy(automationBroadcastEnabled = enabled) }
    override suspend fun setBatteryChemistry(chemistry: BatteryChemistry) = _prefs.update { it.copy(batteryChemistry = chemistry) }
    override suspend fun setDetectedInvertedPolarity(inverted: Boolean) = _prefs.update { it.copy(detectedInvertedPolarity = inverted) }
    override suspend fun setLastSeenWhatsNewId(releaseId: Int) = _prefs.update { it.copy(lastSeenWhatsNewId = releaseId) }
    override suspend fun setSkipSplashAnimation(enabled: Boolean) = _prefs.update { it.copy(skipSplashAnimation = enabled) }
    override suspend fun setDrainMarker(marker: DrainMarker) = _prefs.update { it.copy(drainMarker = marker) }
}
