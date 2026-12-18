package com.aipos.chargewatt.ui.history

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.SessionRepository
import com.aipos.chargewatt.domain.model.BackupImportResult
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.CapacityWearSummary
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.domain.model.UserPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionComparisonViewModelTest {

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
    fun loadsBothSessionsAndSwitchesComparisonMetric() = runTest {
        val repo = ComparisonFakeSessionRepository(
            listOf(
                ChargingSessionSummary(
                    id = 11L,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_001_000_000L,
                    startLevelPct = 20,
                    endLevelPct = 75,
                    peakWatts = 64.5,
                    avgWatts = 48.2,
                    maxTempCelsius = 37.5,
                    accumulatedWh = 14.0,
                    plugSource = PlugSource.AC,
                    isActive = false,
                    chargerTag = "Anker 65W",
                ),
                ChargingSessionSummary(
                    id = 22L,
                    startTimeEpochMs = 1_700_010_000_000L,
                    endTimeEpochMs = 1_700_011_500_000L,
                    startLevelPct = 20,
                    endLevelPct = 70,
                    peakWatts = 28.0,
                    avgWatts = 24.0,
                    maxTempCelsius = 34.0,
                    accumulatedWh = 11.5,
                    plugSource = PlugSource.AC,
                    isActive = false,
                    chargerTag = "Apple 30W",
                ),
            )
        )
        val prefs = ComparisonFakePreferencesRepository()
        val vm = SessionComparisonViewModel(
            savedStateHandle = SavedStateHandle(mapOf("sessionAId" to 11L, "sessionBId" to 22L)),
            sessionRepository = repo,
            preferencesRepository = prefs,
        )
        advanceUntilIdle()

        assertFalse(vm.state.value.isLoading)
        assertEquals("Anker 65W", vm.state.value.sessionA?.session?.chargerTag)
        assertEquals("Apple 30W", vm.state.value.sessionB?.session?.chargerTag)
        assertEquals(ComparisonMetric.POWER, vm.state.value.metric)

        vm.onEvent(SessionComparisonEvent.SelectMetric(ComparisonMetric.TEMPERATURE))
        assertEquals(ComparisonMetric.TEMPERATURE, vm.state.value.metric)
    }
}

private class ComparisonFakeSessionRepository(
    initial: List<ChargingSessionSummary>,
) : SessionRepository {
    private val sessions = MutableStateFlow(initial)
    override fun observeSessions(): Flow<List<ChargingSessionSummary>> = sessions
    override fun observeLifetimeStats(): Flow<LifetimeStats> = sessions.map { LifetimeStats() }
    override fun observeCapacityWearSummary(designCapacityMah: Int?): Flow<CapacityWearSummary> =
        sessions.map { CapacityWearSummary() }
    override fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?> = sessions.map { list ->
        list.firstOrNull { it.id == sessionId }?.let { SessionDetailData(it, emptyList()) }
    }
    override fun observeRecentChargerTags(): Flow<List<String>> = sessions.map { emptyList() }
    override suspend fun updateSessionMetadata(sessionId: Long, chargerTag: String?, notes: String?) = Unit
    override suspend fun deleteSession(sessionId: Long) = Unit
    override suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri> =
        Result.failure(UnsupportedOperationException())
    override suspend fun exportAllSessionsSummaryCsvUri(): Result<Uri> =
        Result.failure(UnsupportedOperationException())
    override suspend fun exportFullJsonBackupUri(): Result<Uri> =
        Result.failure(UnsupportedOperationException())
    override suspend fun importFullJsonBackup(uri: Uri): Result<BackupImportResult> =
        Result.success(BackupImportResult(importedCount = 0, skippedDuplicates = 0))
}

private class ComparisonFakePreferencesRepository : PreferencesRepository {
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
