package com.aipos.chargewatt.ui.history

import android.net.Uri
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun requestAndConfirmDelete_removesSessionFromState() = runTest {
        val repo = FakeSessionRepository(
            initial = listOf(
                ChargingSessionSummary(
                    id = 42L,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_001_200_000L,
                    startLevelPct = 20,
                    endLevelPct = 80,
                    peakWatts = 48.4,
                    avgWatts = 39.2,
                    maxTempCelsius = 35.1,
                    accumulatedWh = 13.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                )
            )
        )
        val meterRepo = HistoryFakeMeterRepository()
        val vm = HistoryViewModel(repo, HistoryFakePreferencesRepository(), meterRepo)
        advanceUntilIdle()

        assertEquals(1, vm.state.value.sessions.size)
        assertEquals(42L, vm.state.value.selectedSessionId)

        vm.onEvent(HistoryEvent.RequestDelete(42L))
        assertEquals(42L, vm.state.value.pendingDeleteId)

        vm.onEvent(HistoryEvent.ConfirmDelete)
        advanceUntilIdle()

        assertEquals(listOf(42L), meterRepo.stoppedSessionIds)
        assertNull(vm.state.value.pendingDeleteId)
        assertEquals(0, vm.state.value.sessions.size)
        assertNull(vm.state.value.selectedSessionId)
    }

    @Test
    fun selectTagFilter_filtersVisibleSessionsAndTogglesOff() = runTest {
        val repo = FakeSessionRepository(
            initial = listOf(
                ChargingSessionSummary(
                    id = 1L,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_001_000_000L,
                    startLevelPct = 20,
                    endLevelPct = 60,
                    peakWatts = 60.0,
                    avgWatts = 45.0,
                    maxTempCelsius = 36.0,
                    accumulatedWh = 10.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                    chargerTag = "Anker 65W",
                ),
                ChargingSessionSummary(
                    id = 2L,
                    startTimeEpochMs = 1_700_002_000_000L,
                    endTimeEpochMs = 1_700_003_000_000L,
                    startLevelPct = 30,
                    endLevelPct = 50,
                    peakWatts = 20.0,
                    avgWatts = 18.0,
                    maxTempCelsius = 33.0,
                    accumulatedWh = 4.0,
                    plugSource = PlugSource.USB,
                    isActive = false,
                    chargerTag = "Car USB-C",
                ),
            )
        )
        val vm = HistoryViewModel(repo, HistoryFakePreferencesRepository(), HistoryFakeMeterRepository())
        advanceUntilIdle()

        assertEquals(listOf("Anker 65W", "Car USB-C"), vm.state.value.availableTags)
        assertEquals(2, vm.state.value.chargerLeaderboard.size)
        assertEquals("Anker 65W", vm.state.value.chargerLeaderboard.first().chargerTag)
        assertEquals(2, vm.state.value.visibleSessions.size)
        assertEquals(1L, vm.state.value.selectedSessionId)

        vm.onEvent(HistoryEvent.SelectSession(2L))
        advanceUntilIdle()
        assertEquals(2L, vm.state.value.selectedDetail?.session?.id)

        vm.onEvent(HistoryEvent.SelectTagFilter("Anker 65W"))
        advanceUntilIdle()
        assertEquals(1, vm.state.value.visibleSessions.size)
        assertEquals(1L, vm.state.value.visibleSessions.first().id)
        assertEquals(1L, vm.state.value.selectedSessionId)

        // Tapping the same filter clears it back to All
        vm.onEvent(HistoryEvent.SelectTagFilter("Anker 65W"))
        assertNull(vm.state.value.selectedTagFilter)
        assertEquals(2, vm.state.value.visibleSessions.size)
    }

    @Test
    fun compareMode_selectsUpToTwoSessionsAndClearsOnExit() = runTest {
        val repo = FakeSessionRepository(
            initial = listOf(
                ChargingSessionSummary(
                    id = 1L,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_001_000_000L,
                    startLevelPct = 20,
                    endLevelPct = 60,
                    peakWatts = 60.0,
                    avgWatts = 45.0,
                    maxTempCelsius = 36.0,
                    accumulatedWh = 10.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                ),
                ChargingSessionSummary(
                    id = 2L,
                    startTimeEpochMs = 1_700_002_000_000L,
                    endTimeEpochMs = 1_700_003_000_000L,
                    startLevelPct = 30,
                    endLevelPct = 50,
                    peakWatts = 20.0,
                    avgWatts = 18.0,
                    maxTempCelsius = 33.0,
                    accumulatedWh = 4.0,
                    plugSource = PlugSource.USB,
                    isActive = false,
                ),
                ChargingSessionSummary(
                    id = 3L,
                    startTimeEpochMs = 1_700_004_000_000L,
                    endTimeEpochMs = 1_700_005_000_000L,
                    startLevelPct = 10,
                    endLevelPct = 40,
                    peakWatts = 35.0,
                    avgWatts = 30.0,
                    maxTempCelsius = 34.0,
                    accumulatedWh = 7.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                ),
            )
        )
        val vm = HistoryViewModel(repo, HistoryFakePreferencesRepository(), HistoryFakeMeterRepository())
        advanceUntilIdle()

        vm.onEvent(HistoryEvent.ToggleCompareMode)
        assertTrue(vm.state.value.isCompareMode)

        vm.onEvent(HistoryEvent.ToggleCompareSelection(1L))
        vm.onEvent(HistoryEvent.ToggleCompareSelection(2L))
        assertEquals(listOf(1L, 2L), vm.state.value.compareSelectedIds)

        // Selecting a 3rd replaces the oldest slot cleanly
        vm.onEvent(HistoryEvent.ToggleCompareSelection(3L))
        assertEquals(listOf(2L, 3L), vm.state.value.compareSelectedIds)

        vm.onEvent(HistoryEvent.ToggleCompareMode)
        assertFalse(vm.state.value.isCompareMode)
        assertTrue(vm.state.value.compareSelectedIds.isEmpty())
    }
}

private class FakeSessionRepository(
    initial: List<ChargingSessionSummary>,
) : SessionRepository {
    private val sessions = MutableStateFlow(initial)

    override fun observeSessions(): Flow<List<ChargingSessionSummary>> = sessions

    override fun observeLifetimeStats(): Flow<LifetimeStats> = sessions.map { list ->
        LifetimeStats(
            sessionCount = list.size,
            highestPeakWatts = list.maxOfOrNull { it.peakWatts } ?: 0.0,
            totalEnergyWh = list.sumOf { it.accumulatedWh },
        )
    }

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
        sessions.update { list -> list.filterNot { it.id == sessionId } }
    }

    override suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri> =
        Result.failure(UnsupportedOperationException("Not needed in unit test"))

    override suspend fun exportAllSessionsSummaryCsvUri(): Result<Uri> =
        Result.failure(UnsupportedOperationException("Not needed in unit test"))

    override suspend fun exportFullJsonBackupUri(): Result<Uri> =
        Result.failure(UnsupportedOperationException("Not needed in unit test"))

    override suspend fun importFullJsonBackup(uri: Uri): Result<BackupImportResult> =
        Result.success(BackupImportResult(importedCount = 0, skippedDuplicates = 0))
}

private class HistoryFakeMeterRepository : MeterRepository {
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

private class HistoryFakePreferencesRepository : PreferencesRepository {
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
