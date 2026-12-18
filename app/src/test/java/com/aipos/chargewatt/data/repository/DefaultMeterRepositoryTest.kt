package com.aipos.chargewatt.data.repository

import app.cash.turbine.test
import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.LifetimeAggregateRow
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import com.aipos.chargewatt.data.meter.BatteryTelemetrySource
import com.aipos.chargewatt.data.meter.ClockProvider
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.RawBatteryReading
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.domain.model.UserPreferences
import com.aipos.chargewatt.service.SpeedAlertNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultMeterRepositoryTest {

    private fun makeReading(
        timestampEpochMs: Long,
        rawCurrent: Long,
        isCharging: Boolean = true,
        isFull: Boolean = false,
        plugSource: PlugSource = PlugSource.AC,
        voltageVolts: Double = 4.2,
        tempCelsius: Double = 33.0,
        levelPercent: Int = 50,
    ) = RawBatteryReading(
        timestampEpochMs = timestampEpochMs,
        levelPercent = levelPercent,
        isCharging = isCharging,
        isFull = isFull,
        plugSource = plugSource,
        batteryVoltageVolts = voltageVolts,
        usbVoltageVolts = null,
        rawCurrentProperty = rawCurrent,
        tempCelsius = tempCelsius,
        healthCode = 2,
        technology = "Li-ion",
        cycleCount = 40,
        chargeCounterUah = 2_500_000L,
        osChargeTimeRemainingMs = null,
    )

    @Test
    fun preferenceChangeAndResetPeak_doNotDuplicateHistorySamplesOrEnergy() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 1_000_000L, rawCurrent = 5_000_000L, voltageVolts = 4.0))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 1_010_000L, rawCurrent = 2_500_000L, voltageVolts = 4.0))
        advanceUntilIdle()

        val beforeToggle = repo.liveTelemetry.value
        assertEquals(2, beforeToggle.recentCurrentHistoryMa.size)
        assertEquals(20.0, beforeToggle.peakWatts, 0.05)

        // Toggle temperature unit & reset peak — neither is a new hardware reading
        prefs.setTemperatureUnit(TemperatureUnit.FAHRENHEIT)
        advanceUntilIdle()
        repo.resetPeak()
        advanceUntilIdle()

        val afterToggle = repo.liveTelemetry.value
        assertEquals(2, afterToggle.recentCurrentHistoryMa.size)
        assertEquals(beforeToggle.sessionEnergyWh, afterToggle.sessionEnergyWh, 1e-6)
        assertEquals(10.0, afterToggle.peakWatts, 0.05)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun stickyMicroampLatch_preventsTrickleChargeSpikeBelowTenThousandMicroamps() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        // First reading establishes kernel reports µA (4.0 A)
        source.emit(makeReading(timestampEpochMs = 2_000_000L, rawCurrent = 4_000_000L, voltageVolts = 4.2))
        advanceUntilIdle()
        assertEquals(4000.0, repo.liveTelemetry.value.currentMa, 0.1)

        // Trickle reading drops to 8,500 µA (8.5 mA) — must stay 8.5 mA, NOT spike to 8,500 mA
        source.emit(makeReading(timestampEpochMs = 2_001_000L, rawCurrent = 8_500L, voltageVolts = 4.35, levelPercent = 99))
        advanceUntilIdle()
        assertEquals(8.5, repo.liveTelemetry.value.currentMa, 0.05)
        assertTrue(repo.liveTelemetry.value.rawWatts < 0.1)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun weakPortNetDrainWhileCharging_doesNotInflateEnergyAddedWh() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 3_000_000L, rawCurrent = -400_000L, isCharging = true, plugSource = PlugSource.USB))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 3_030_000L, rawCurrent = -400_000L, isCharging = true, plugSource = PlugSource.USB))
        advanceUntilIdle()

        val snap = repo.liveTelemetry.value
        assertEquals(-400.0, snap.currentMa, 0.1)
        assertEquals(0.0, snap.sessionEnergyWh, 1e-6)
        assertEquals(ChargingPhase.PLUGGED_IDLE, snap.chargingPhase)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun recording_preservesChargerTagAcrossPeriodicUpdates_andAutoStopsOnUnplug() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 4_000_000L, rawCurrent = 5_000_000L, voltageVolts = 4.0, levelPercent = 40))
        advanceUntilIdle()

        val sessionId = repo.startRecording()
        // User tags active session mid-recording
        dao.updateSessionMetadata(sessionId, chargerTag = "Anker 65W GaN", notes = "Desk cable")

        // Advance >= 3s to trigger periodic persistence
        source.emit(makeReading(timestampEpochMs = 4_004_000L, rawCurrent = 6_000_000L, voltageVolts = 4.0, levelPercent = 42))
        advanceUntilIdle()

        val persisted = dao.getSessionById(sessionId)!!
        assertEquals("Anker 65W GaN", persisted.chargerTag)
        assertEquals("Desk cable", persisted.notes)
        assertEquals(2, dao.getSamplesForSession(sessionId).size)
        assertEquals(24.0, persisted.peakWatts, 0.05)

        // Unplug after >= 15s triggers auto-stop event and finalizes session without losing tag
        repo.recordingEvents.test {
            source.emit(
                makeReading(
                    timestampEpochMs = 4_020_000L,
                    rawCurrent = -300_000L,
                    isCharging = false,
                    plugSource = PlugSource.UNPLUGGED,
                    levelPercent = 42,
                )
            )
            advanceUntilIdle()
            assertEquals(RecordingEvent.AutoStoppedOnUnplug, awaitItem())
        }

        val finalized = dao.getSessionById(sessionId)!!
        assertFalse(finalized.isActive)
        assertEquals("Anker 65W GaN", finalized.chargerTag)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun recording_discardsShortAutoUnplugUnder15Seconds_andPreservesManualStop() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 5_000_000L, rawCurrent = 4_000_000L, levelPercent = 50))
        advanceUntilIdle()

        val shortId = repo.startRecording()
        repo.recordingEvents.test {
            source.emit(
                makeReading(
                    timestampEpochMs = 5_006_000L,
                    rawCurrent = -200_000L,
                    isCharging = false,
                    plugSource = PlugSource.UNPLUGGED,
                    levelPercent = 50,
                )
            )
            advanceUntilIdle()
            assertEquals(RecordingEvent.DiscardedShortSession, awaitItem())
        }
        assertNull(dao.getSessionById(shortId))
        assertFalse(repo.liveTelemetry.value.isRecording)

        // Manual stop within 5 seconds must still keep the session
        source.emit(makeReading(timestampEpochMs = 5_010_000L, rawCurrent = 4_000_000L, levelPercent = 50))
        advanceUntilIdle()
        val manualId = repo.startRecording()
        source.emit(makeReading(timestampEpochMs = 5_014_000L, rawCurrent = 4_000_000L, levelPercent = 51))
        advanceUntilIdle()
        assertTrue(repo.stopRecording())
        assertFalse(dao.getSessionById(manualId)!!.isActive)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun stopRecordingIfSession_clearsActiveStateAndPreventsPostDeletePersistence() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 6_000_000L, rawCurrent = 4_000_000L, levelPercent = 50))
        advanceUntilIdle()
        val activeId = repo.startRecording()
        advanceUntilIdle()
        assertTrue(repo.liveTelemetry.value.isRecording)

        repo.recordingEvents.test {
            assertFalse(repo.stopRecordingIfSession(999L))
            assertTrue(repo.stopRecordingIfSession(activeId))
            assertEquals(RecordingEvent.StoppedForDeletion, awaitItem())
        }
        dao.deleteSessionById(activeId)

        // Subsequent reading after 5s must NOT try to insert samples for the deleted session
        source.emit(makeReading(timestampEpochMs = 6_005_000L, rawCurrent = 4_500_000L, levelPercent = 51))
        advanceUntilIdle()
        assertFalse(repo.liveTelemetry.value.isRecording)
        assertTrue(dao.getSamplesForSession(activeId).isEmpty())

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun recording_autoStopsOnUnplugEvenAfterReachingFullOrTwoStepPmicDetach() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 7_000_000L, rawCurrent = 4_000_000L, levelPercent = 99))
        advanceUntilIdle()
        val sessionId = repo.startRecording()
        advanceUntilIdle()

        // Battery hits 100% FULL (isCharging becomes false while still plugged into AC)
        source.emit(
            makeReading(
                timestampEpochMs = 7_020_000L,
                rawCurrent = 10_000L,
                isCharging = false,
                isFull = true,
                plugSource = PlugSource.AC,
                levelPercent = 100,
            )
        )
        advanceUntilIdle()
        assertTrue(repo.liveTelemetry.value.isRecording)

        // Later user unplugs cable directly -> must STILL auto-stop recording!
        repo.recordingEvents.test {
            source.emit(
                makeReading(
                    timestampEpochMs = 7_040_000L,
                    rawCurrent = -300_000L,
                    isCharging = false,
                    isFull = false,
                    plugSource = PlugSource.UNPLUGGED,
                    levelPercent = 100,
                )
            )
            advanceUntilIdle()
            assertEquals(RecordingEvent.AutoStoppedOnUnplug, awaitItem())
        }
        assertFalse(repo.liveTelemetry.value.isRecording)
        assertFalse(dao.getSessionById(sessionId)!!.isActive)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun coldStartPluggedIn_detectsInvertedKernelPolarityOnSustainedHighAcCurrent() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        // 3 consecutive fast-charge AC samples with negative rawCurrent (-4.5A) on inverted kernel
        source.emit(makeReading(timestampEpochMs = 8_000_000L, rawCurrent = -4_500_000L, isCharging = true, plugSource = PlugSource.AC))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 8_001_000L, rawCurrent = -4_500_000L, isCharging = true, plugSource = PlugSource.AC))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 8_002_000L, rawCurrent = -4_500_000L, isCharging = true, plugSource = PlugSource.AC))
        advanceUntilIdle()

        val snap = repo.liveTelemetry.value
        assertEquals(4500.0, snap.currentMa, 0.1)
        assertTrue(snap.chargingPhase != ChargingPhase.DISCHARGING && snap.chargingPhase != ChargingPhase.PLUGGED_IDLE)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun highTempAlert_triggersAndPersistsWhenSpeedAlertsDisabled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        prefs.setSpeedAlertsEnabled(false)
        prefs.setHighTempAlertEnabled(true)
        prefs.setHighTempThresholdCelsius(38)
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 9_000_000L, rawCurrent = 3_000_000L, tempCelsius = 38.5))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 9_011_000L, rawCurrent = 3_000_000L, tempCelsius = 38.8))
        advanceUntilIdle()

        assertTrue(repo.activeSpeedAlert.value is ChargingSpeedAlert.HighTemperatureWarning)
        assertEquals(1, notifier.alerts.size)
        assertTrue(notifier.alerts.single() is ChargingSpeedAlert.HighTemperatureWarning)

        // Enabling then disabling Speed Alerts must NOT clear an active High Temperature banner
        prefs.setSpeedAlertsEnabled(true)
        advanceUntilIdle()
        prefs.setSpeedAlertsEnabled(false)
        advanceUntilIdle()
        assertTrue(repo.activeSpeedAlert.value is ChargingSpeedAlert.HighTemperatureWarning)

        // Disabling High Temperature Alert clears the High Temperature banner
        prefs.setHighTempAlertEnabled(false)
        advanceUntilIdle()
        assertNull(repo.activeSpeedAlert.value)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun disablingSpeedAlerts_clearsActiveSpeedBannerWhileKeepingHighTempEnabled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        prefs.setSpeedAlertsEnabled(true)
        prefs.setHighTempAlertEnabled(true)
        prefs.setTargetSpeedThresholdWatts(null)
        prefs.setSlowChargeThresholdWatts(10)
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        // Slow charging (~4.2W) past warm-up + 10s sustain triggers SlowCharging
        source.emit(makeReading(timestampEpochMs = 10_000_000L, rawCurrent = 1_000_000L, tempCelsius = 30.0))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 10_016_000L, rawCurrent = 1_000_000L, tempCelsius = 30.0))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 10_027_000L, rawCurrent = 1_000_000L, tempCelsius = 30.0))
        advanceUntilIdle()

        assertTrue(repo.activeSpeedAlert.value is ChargingSpeedAlert.SlowCharging)

        // Turning off Speed Alerts immediately clears the SlowCharging banner
        prefs.setSpeedAlertsEnabled(false)
        advanceUntilIdle()
        assertNull(repo.activeSpeedAlert.value)

        collectJob.cancel()
        appScope.cancel()
    }

    @Test
    fun dischargeRecording_integratesDischargeEnergyDeepSleepAndAutoStopsOnPlugIn() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        prefs.setAutoStopOnUnplug(true)
        prefs.setDiscardShortSessions(false)
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val fakeClock = MutableFakeClockProvider(elapsedMs = 100_000L, uptimeMs = 50_000L)
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope, fakeClock)

        val events = mutableListOf<RecordingEvent>()
        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        val eventJob = launch(dispatcher) { repo.recordingEvents.collect { events += it } }
        advanceUntilIdle()

        // Start unplugged (discharge mode)
        source.emit(
            makeReading(
                timestampEpochMs = 11_000_000L,
                rawCurrent = -1_000_000L, // 1000 mA discharge
                isCharging = false,
                plugSource = PlugSource.UNPLUGGED,
                voltageVolts = 4.0,
                levelPercent = 80,
            )
        )
        advanceUntilIdle()

        val sessionId = repo.startRecording()
        advanceUntilIdle()
        assertEquals(SessionType.DISCHARGE, repo.liveTelemetry.value.activeSessionType)

        // Advance 30s real time, 10s awake (66.7% deep sleep)
        fakeClock.elapsedMs = 130_000L
        fakeClock.uptimeMs = 60_000L
        source.emit(
            makeReading(
                timestampEpochMs = 11_030_000L,
                rawCurrent = -1_000_000L,
                isCharging = false,
                plugSource = PlugSource.UNPLUGGED,
                voltageVolts = 4.0,
                levelPercent = 79,
            )
        )
        advanceUntilIdle()

        // Plugging in a charger auto-stops the discharge session cleanly
        fakeClock.elapsedMs = 160_000L
        fakeClock.uptimeMs = 70_000L
        source.emit(
            makeReading(
                timestampEpochMs = 11_060_000L,
                rawCurrent = 3_000_000L,
                isCharging = true,
                plugSource = PlugSource.AC,
                voltageVolts = 4.2,
                levelPercent = 79,
            )
        )
        advanceUntilIdle()

        assertFalse(repo.liveTelemetry.value.isRecording)
        assertTrue(RecordingEvent.AutoStoppedOnPlugIn in events)
        val saved = dao.getSessionById(sessionId)!!
        assertEquals(SessionType.DISCHARGE.name, saved.sessionType)
        assertTrue(saved.accumulatedWh > 0.0)
        assertTrue(saved.accumulatedMah > 0.0)
        assertEquals(2.0 / 3.0, saved.deepSleepRatio!!, 0.02)

        collectJob.cancel()
        eventJob.cancel()
        appScope.cancel()
    }

    @Test
    fun unplugTransition_automaticallySavesDrainMarker() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val appScope = CoroutineScope(SupervisorJob() + dispatcher)
        val source = FakeTelemetrySource()
        val prefs = InMemoryPreferencesRepository()
        val dao = InMemoryChargingSessionDao()
        val notifier = RecordingSpeedAlertNotifier()
        val fakeClock = MutableFakeClockProvider(elapsedMs = 500_000L, uptimeMs = 200_000L)
        val repo = DefaultMeterRepository(source, prefs, dagger.Lazy { dao }, notifier, appScope, fakeClock)

        val collectJob = launch(dispatcher) { repo.liveTelemetry.collect {} }
        advanceUntilIdle()

        source.emit(makeReading(timestampEpochMs = 12_000_000L, rawCurrent = 3_000_000L, isCharging = true, plugSource = PlugSource.AC, levelPercent = 85))
        advanceUntilIdle()
        source.emit(makeReading(timestampEpochMs = 12_005_000L, rawCurrent = -400_000L, isCharging = false, plugSource = PlugSource.UNPLUGGED, levelPercent = 85))
        advanceUntilIdle()

        val marker = prefs.currentPrefs.drainMarker
        assertTrue(marker != null)
        assertEquals(85, marker!!.batteryLevelPct)
        assertEquals(500_000L, marker.elapsedRealtimeMs)
        assertEquals(200_000L, marker.uptimeMs)

        collectJob.cancel()
        appScope.cancel()
    }
}

private class MutableFakeClockProvider(
    var elapsedMs: Long = 0L,
    var uptimeMs: Long = 0L,
) : ClockProvider {
    override fun elapsedRealtimeMs(): Long = elapsedMs
    override fun uptimeMs(): Long = uptimeMs
}

private class FakeTelemetrySource : BatteryTelemetrySource {
    private val readings = MutableSharedFlow<RawBatteryReading>(extraBufferCapacity = 16)
    override fun observeReadings(samplingIntervalMs: Long): Flow<RawBatteryReading> = readings
    suspend fun emit(reading: RawBatteryReading) = readings.emit(reading)
}

private class RecordingSpeedAlertNotifier : SpeedAlertNotifier {
    val alerts = mutableListOf<ChargingSpeedAlert>()
    override fun notify(
        alert: ChargingSpeedAlert,
        temperatureUnit: TemperatureUnit,
        highPrioritySafety: Boolean,
        automationBroadcastEnabled: Boolean,
        levelPercent: Int,
        watts: Double,
        tempCelsius: Double,
    ) {
        alerts += alert
    }
}

private class InMemoryPreferencesRepository : PreferencesRepository {
    private val _prefs = MutableStateFlow(UserPreferences())
    override val preferences: Flow<UserPreferences> = _prefs
    val currentPrefs: UserPreferences get() = _prefs.value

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

private class InMemoryChargingSessionDao : ChargingSessionDao {
    private var nextSessionId = 1L
    private var nextSampleId = 1L
    private val sessions = MutableStateFlow<List<ChargingSessionEntity>>(emptyList())
    private val samples = MutableStateFlow<List<TelemetrySampleEntity>>(emptyList())

    override fun observeAllSessions(): Flow<List<ChargingSessionEntity>> =
        sessions.map { list -> list.sortedByDescending { it.startTimeEpochMs } }

    override suspend fun getAllSessions(): List<ChargingSessionEntity> =
        sessions.value.sortedByDescending { it.startTimeEpochMs }

    override suspend fun getAllSamples(): List<TelemetrySampleEntity> =
        samples.value.sortedWith(compareBy({ it.sessionId }, { it.timestampEpochMs }))

    override fun observeLifetimeStats(): Flow<LifetimeAggregateRow> = sessions.map { list ->
        LifetimeAggregateRow(
            sessionCount = list.size,
            highestPeakWatts = list.maxOfOrNull { it.peakWatts },
            totalEnergyWh = list.sumOf { it.accumulatedWh },
        )
    }

    override fun observeSessionById(sessionId: Long): Flow<ChargingSessionEntity?> =
        sessions.map { list -> list.firstOrNull { it.id == sessionId } }

    override suspend fun getSessionById(sessionId: Long): ChargingSessionEntity? =
        sessions.value.firstOrNull { it.id == sessionId }

    override fun observeSamplesForSession(sessionId: Long): Flow<List<TelemetrySampleEntity>> =
        samples.map { list -> list.filter { it.sessionId == sessionId }.sortedBy { it.timestampEpochMs } }

    override suspend fun getSamplesForSession(sessionId: Long): List<TelemetrySampleEntity> =
        samples.value.filter { it.sessionId == sessionId }.sortedBy { it.timestampEpochMs }

    override suspend fun insertSession(session: ChargingSessionEntity): Long {
        val id = if (session.id == 0L) nextSessionId++ else session.id
        val saved = session.copy(id = id)
        sessions.update { list -> list.filterNot { it.id == id } + saved }
        return id
    }

    override suspend fun updateSession(session: ChargingSessionEntity) {
        sessions.update { list -> list.map { if (it.id == session.id) session else it } }
    }

    override suspend fun updateSessionTelemetry(
        sessionId: Long,
        endTimeEpochMs: Long?,
        endLevelPct: Int,
        peakWatts: Double,
        avgWatts: Double,
        maxTempCelsius: Double,
        accumulatedWh: Double,
        sampleCount: Int,
        isActive: Boolean,
        accumulatedMah: Double,
        deepSleepRatio: Double?,
    ) {
        sessions.update { list ->
            list.map { item ->
                if (item.id == sessionId) {
                    item.copy(
                        endTimeEpochMs = endTimeEpochMs,
                        endLevelPct = endLevelPct,
                        peakWatts = peakWatts,
                        avgWatts = avgWatts,
                        maxTempCelsius = maxTempCelsius,
                        accumulatedWh = accumulatedWh,
                        accumulatedMah = accumulatedMah,
                        deepSleepRatio = deepSleepRatio,
                        sampleCount = sampleCount,
                        isActive = isActive,
                    )
                } else {
                    item
                }
            }
        }
    }

    override suspend fun updateSessionMetadata(sessionId: Long, chargerTag: String?, notes: String?) {
        sessions.update { list ->
            list.map { item ->
                if (item.id == sessionId) {
                    item.copy(chargerTag = chargerTag, notes = notes)
                } else {
                    item
                }
            }
        }
    }

    override fun observeRecentChargerTags(): Flow<List<String>> = sessions.map { list ->
        list.sortedByDescending { it.startTimeEpochMs }
            .mapNotNull { it.chargerTag?.trim()?.takeIf { tag -> tag.isNotEmpty() } }
            .distinct()
            .take(8)
    }

    override suspend fun insertSample(sample: TelemetrySampleEntity) {
        val saved = sample.copy(id = if (sample.id == 0L) nextSampleId++ else sample.id)
        samples.update { it + saved }
    }

    override suspend fun insertSamples(samples: List<TelemetrySampleEntity>) {
        samples.forEach { insertSample(it) }
    }

    override suspend fun deleteSessionById(sessionId: Long) {
        sessions.update { list -> list.filterNot { it.id == sessionId } }
        samples.update { list -> list.filterNot { it.sessionId == sessionId } }
    }

    override suspend fun closeStaleActiveSessions(nowEpochMs: Long) {
        sessions.update { list ->
            list.map { item ->
                if (item.isActive) item.copy(isActive = false, endTimeEpochMs = nowEpochMs) else item
            }
        }
    }
}
