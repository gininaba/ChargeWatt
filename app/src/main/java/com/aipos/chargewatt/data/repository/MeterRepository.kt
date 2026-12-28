package com.aipos.chargewatt.data.repository

import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import com.aipos.chargewatt.data.meter.BatteryTelemetrySource
import com.aipos.chargewatt.data.meter.ClockProvider
import com.aipos.chargewatt.data.meter.NoOpClockProvider
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.domain.meter.ChargingAlertEvaluator
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.DrainMarker
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.RawBatteryReading
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.UserPreferences
import com.aipos.chargewatt.domain.model.VoltageOrigin
import com.aipos.chargewatt.service.SpeedAlertNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

interface MeterRepository {
    val liveTelemetry: StateFlow<LiveTelemetrySnapshot>
    val isRecordingNow: Boolean
        get() = liveTelemetry.value.isRecording
    val activeSpeedAlert: StateFlow<ChargingSpeedAlert?>
    val recordingEvents: SharedFlow<RecordingEvent>
    fun resetPeak()
    fun dismissSpeedAlert()
    suspend fun resetDrainMarker()
    suspend fun startRecording(): Long
    suspend fun stopRecording(): Boolean
    suspend fun stopRecordingIfSession(sessionId: Long): Boolean
}

sealed interface RecordingEvent {
    data object AutoStoppedOnUnplug : RecordingEvent
    data object AutoStoppedOnPlugIn : RecordingEvent
    data object StoppedForDeletion : RecordingEvent
    data object DiscardedShortSession : RecordingEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class DefaultMeterRepository @Inject constructor(
    private val telemetrySource: BatteryTelemetrySource,
    private val preferencesRepository: PreferencesRepository,
    private val sessionDaoProvider: dagger.Lazy<ChargingSessionDao>,
    private val speedAlertNotifier: SpeedAlertNotifier,
    private val applicationScope: CoroutineScope,
    private val clockProvider: ClockProvider = NoOpClockProvider,
) : MeterRepository {

    private val sessionDao: ChargingSessionDao
        get() = sessionDaoProvider.get()

    override val isRecordingNow: Boolean
        get() = recordingState.value != null

    private companion object {
        const val MAX_HISTORY_SAMPLES = 120
        const val SAMPLE_PERSIST_INTERVAL_MS = 3_000L
        const val SHORT_SESSION_DISCARD_MS = 15_000L
        const val INITIAL_READING_TIMEOUT_MS = 1_500L
        const val HIGH_CURRENT_POLARITY_INFER_MA = 2_000.0
        const val HIGH_CURRENT_POLARITY_STREAK_REQUIRED = 3
    }

    private val stateMutex = Mutex()
    private val alertEvaluator = ChargingAlertEvaluator()
    private val _activeSpeedAlert = MutableStateFlow<ChargingSpeedAlert?>(null)
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = _activeSpeedAlert.asStateFlow()
    private val _recordingEvents = MutableSharedFlow<RecordingEvent>(extraBufferCapacity = 4)
    override val recordingEvents: SharedFlow<RecordingEvent> = _recordingEvents.asSharedFlow()

    // Mutable internal state guarded exclusively by stateMutex
    private var previousTimestampMs: Long = 0L
    private var previousEnergyWatts: Double = 0.0
    private var previousDischargeWatts: Double = 0.0
    private var previousChargeMa: Double = 0.0
    private var previousDischargeMa: Double = 0.0
    private var smoothedWatts: Double? = null
    private var sessionStartEpochMs: Long = 0L
    private var accumulatedWh: Double = 0.0
    private var peakWatts: Double = 0.0
    private var lastChargingState: Boolean? = null
    private var lastPluggedState: Boolean? = null
    private var lastProcessedReading: RawBatteryReading? = null
    private var lastCalibrationKey: CalibrationKey? = null
    private var autoDetectedMicroamps: Boolean = false
    private var autoDetectedInvertedPolarity: Boolean = false
    private var chargingPolarityBaselineLevel: Int? = null
    private var negativeChargingHighCurrentStreak: Int = 0

    private val recentCurrents = ArrayDeque<Double>(MAX_HISTORY_SAMPLES)
    private var minCurrentMa: Double = 0.0
    private var maxCurrentMa: Double = 0.0
    private var currentSumMa: Double = 0.0
    private var currentSampleCount: Int = 0

    // Active DB recording state & immediate UI reset signal
    private val recordingState = MutableStateFlow<ActiveRecording?>(null)
    private val peakResetSignal = MutableStateFlow(0L)
    private val pendingPeakReset = AtomicBoolean(false)

    private data class CalibrationKey(
        val dualCellMode: Boolean,
        val currentUnitMode: com.aipos.chargewatt.domain.model.CurrentUnitMode,
        val invertPolarity: Boolean,
    )

    private data class ActiveRecording(
        val sessionId: Long,
        val sessionType: SessionType,
        val startEpochMs: Long,
        val startElapsedRealtimeMs: Long,
        val startUptimeMs: Long,
        val startLevelPct: Int,
        val plugSource: PlugSource,
        var hasObservedPluggedIn: Boolean,
        var peakWatts: Double,
        var wattsSum: Double,
        var wattsSamples: Int,
        var maxTempCelsius: Double,
        var accumulatedWh: Double,
        var accumulatedMah: Double,
        var lastPersistedSampleMs: Long,
        var persistedSampleCount: Int,
    )

    private val readingStream = preferencesRepository.preferences
        .map { it.samplingIntervalMs }
        .distinctUntilChanged()
        .flatMapLatest { intervalMs ->
            telemetrySource.observeReadings(intervalMs)
        }

    override val liveTelemetry: StateFlow<LiveTelemetrySnapshot> = combine(
        readingStream,
        preferencesRepository.preferences,
        recordingState,
        peakResetSignal,
    ) { reading, prefs, _, _ ->
        processReading(reading, prefs)
    }.stateIn(
        scope = applicationScope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
        initialValue = LiveTelemetrySnapshot(),
    )

    override fun resetPeak() {
        pendingPeakReset.set(true)
        peakResetSignal.value = System.nanoTime()
        applicationScope.launch {
            stateMutex.withLock {
                if (pendingPeakReset.compareAndSet(true, false)) {
                    val current = liveTelemetry.value.rawWatts.coerceAtLeast(0.0)
                    peakWatts = current
                    recordingState.value?.let { active ->
                        active.peakWatts = current
                    }
                }
            }
        }
    }

    override fun dismissSpeedAlert() {
        _activeSpeedAlert.value = null
    }

    override suspend fun resetDrainMarker() {
        val current = liveTelemetry.value
        val reading = stateMutex.withLock { lastProcessedReading }
        val now = if (current.timestampEpochMs > 0L) current.timestampEpochMs else System.currentTimeMillis()
        val level = reading?.levelPercent ?: current.levelPercent
        val chargeUah = reading?.chargeCounterUah ?: current.chargeCounterMah?.times(1000L)
        preferencesRepository.setDrainMarker(
            DrainMarker(
                timestampEpochMs = now,
                elapsedRealtimeMs = clockProvider.elapsedRealtimeMs(),
                uptimeMs = clockProvider.uptimeMs(),
                batteryLevelPct = level,
                chargeCounterUah = chargeUah,
            )
        )
    }

    override suspend fun startRecording(): Long {
        if (liveTelemetry.value.timestampEpochMs == 0L) {
            withTimeoutOrNull(INITIAL_READING_TIMEOUT_MS) {
                liveTelemetry.first { it.timestampEpochMs > 0L }
            }
        }
        return stateMutex.withLock {
            recordingState.value?.let { return@withLock it.sessionId }

            val current = liveTelemetry.value
            val now = if (current.timestampEpochMs > 0L) {
                current.timestampEpochMs
            } else {
                System.currentTimeMillis()
            }
            val sessionType = if (current.plugSource != PlugSource.UNPLUGGED) {
                SessionType.CHARGING
            } else {
                SessionType.DISCHARGE
            }
            val startElapsed = clockProvider.elapsedRealtimeMs()
            val startUptime = clockProvider.uptimeMs()
            sessionDao.closeStaleActiveSessions(now)
            val entity = ChargingSessionEntity(
                startTimeEpochMs = now,
                endTimeEpochMs = null,
                startLevelPct = current.levelPercent,
                endLevelPct = current.levelPercent,
                peakWatts = current.rawWatts,
                avgWatts = current.rawWatts,
                maxTempCelsius = current.tempCelsius,
                accumulatedWh = 0.0,
                plugSourceName = current.plugSource.name,
                sampleCount = 1,
                isActive = true,
                sessionType = sessionType.name,
                accumulatedMah = 0.0,
                deepSleepRatio = null,
            )
            val newId = sessionDao.insertSession(entity)
            sessionDao.insertSample(
                TelemetrySampleEntity(
                    sessionId = newId,
                    timestampEpochMs = now,
                    watts = current.rawWatts,
                    voltageVolts = current.voltageVolts,
                    currentMa = current.currentMa,
                    tempCelsius = current.tempCelsius,
                    levelPct = current.levelPercent,
                )
            )

            // Reset session counters for a crisp fresh recording
            sessionStartEpochMs = now
            accumulatedWh = 0.0
            peakWatts = current.rawWatts
            minCurrentMa = current.currentMa
            maxCurrentMa = current.currentMa
            currentSumMa = current.currentMa
            currentSampleCount = 1

            recordingState.value = ActiveRecording(
                sessionId = newId,
                sessionType = sessionType,
                startEpochMs = now,
                startElapsedRealtimeMs = startElapsed,
                startUptimeMs = startUptime,
                startLevelPct = current.levelPercent,
                plugSource = current.plugSource,
                hasObservedPluggedIn = sessionType == SessionType.CHARGING,
                peakWatts = current.rawWatts,
                wattsSum = current.rawWatts,
                wattsSamples = 1,
                maxTempCelsius = current.tempCelsius,
                accumulatedWh = 0.0,
                accumulatedMah = 0.0,
                lastPersistedSampleMs = now,
                persistedSampleCount = 1,
            )
            newId
        }
    }

    override suspend fun stopRecording(): Boolean = stateMutex.withLock {
        val current = liveTelemetry.value
        val now = if (current.timestampEpochMs > 0L) {
            current.timestampEpochMs
        } else {
            System.currentTimeMillis()
        }
        stopRecordingLocked(
            now = now,
            endLevelPct = current.levelPercent,
        )
    }

    override suspend fun stopRecordingIfSession(sessionId: Long): Boolean = stateMutex.withLock {
        val active = recordingState.value ?: return@withLock false
        if (active.sessionId != sessionId) return@withLock false
        recordingState.value = null
        _recordingEvents.tryEmit(RecordingEvent.StoppedForDeletion)
        true
    }

    private suspend fun stopRecordingLocked(
        now: Long,
        endLevelPct: Int,
    ): Boolean {
        val active = recordingState.value ?: return false
        val avgWatts = if (active.wattsSamples > 0) active.wattsSum / active.wattsSamples else 0.0
        val deepSleepRatio = computeActiveDeepSleepRatio(active)

        sessionDao.updateSessionTelemetry(
            sessionId = active.sessionId,
            endTimeEpochMs = now,
            endLevelPct = endLevelPct,
            peakWatts = active.peakWatts,
            avgWatts = avgWatts,
            maxTempCelsius = active.maxTempCelsius,
            accumulatedWh = active.accumulatedWh,
            sampleCount = active.persistedSampleCount,
            isActive = false,
            accumulatedMah = active.accumulatedMah,
            deepSleepRatio = deepSleepRatio,
        )
        recordingState.value = null
        return true
    }

    private fun computeActiveDeepSleepRatio(active: ActiveRecording): Double? {
        val nowElapsed = clockProvider.elapsedRealtimeMs()
        val nowUptime = clockProvider.uptimeMs()
        val totalElapsed = nowElapsed - active.startElapsedRealtimeMs
        if (totalElapsed < 1_000L || nowUptime < active.startUptimeMs) return null
        val awake = (nowUptime - active.startUptimeMs).coerceIn(0L, totalElapsed)
        return ((totalElapsed - awake).toDouble() / totalElapsed.toDouble()).coerceIn(0.0, 1.0)
    }

    private suspend fun processReading(
        reading: RawBatteryReading,
        prefs: UserPreferences,
    ): LiveTelemetrySnapshot = stateMutex.withLock {
        val now = reading.timestampEpochMs
        val isNewReading = reading !== lastProcessedReading
        val calibrationKey = CalibrationKey(
            dualCellMode = prefs.dualCellMode,
            currentUnitMode = prefs.currentUnitMode,
            invertPolarity = prefs.invertPolarity,
        )
        val calibrationChanged = lastCalibrationKey != null && lastCalibrationKey != calibrationKey
        lastCalibrationKey = calibrationKey

        if (isNewReading) {
            if (prefs.detectedInvertedPolarity != null) {
                autoDetectedInvertedPolarity = prefs.detectedInvertedPolarity
            }

            // Sticky AUTO µA detection & persisted kernel polarity detection
            if (PowerCalculator.isMicroampReading(reading.rawCurrentProperty, reading.isFull)) {
                autoDetectedMicroamps = true
            }
            val rawValid = reading.rawCurrentProperty != 0L &&
                reading.rawCurrentProperty != Long.MIN_VALUE &&
                reading.rawCurrentProperty != Int.MIN_VALUE.toLong()

            if (reading.plugSource == PlugSource.UNPLUGGED &&
                !reading.isCharging &&
                !reading.isFull &&
                !prefs.invertPolarity &&
                rawValid
            ) {
                val detected = reading.rawCurrentProperty > 0L
                autoDetectedInvertedPolarity = detected
                chargingPolarityBaselineLevel = null
                negativeChargingHighCurrentStreak = 0
                if (prefs.detectedInvertedPolarity != detected) {
                    applicationScope.launch {
                        runCatching { preferencesRepository.setDetectedInvertedPolarity(detected) }
                            .onFailure { if (it is CancellationException) throw it }
                    }
                }
            } else if (prefs.detectedInvertedPolarity == null &&
                !prefs.invertPolarity &&
                !autoDetectedInvertedPolarity &&
                reading.isCharging &&
                reading.plugSource != PlugSource.UNPLUGGED &&
                rawValid
            ) {
                // Cold-start fallback when the app launches while already plugged in on an
                // inverted-polarity kernel: detect if SoC rises under negative rawCurrent or
                // AC charging reports sustained >= 2A negative magnitude (preserves weak USB drain).
                if (reading.rawCurrentProperty < 0L) {
                    val baseline = chargingPolarityBaselineLevel ?: reading.levelPercent.also {
                        chargingPolarityBaselineLevel = it
                    }
                    val treatAsUa = when (prefs.currentUnitMode) {
                        com.aipos.chargewatt.domain.model.CurrentUnitMode.MICROAMPS -> true
                        com.aipos.chargewatt.domain.model.CurrentUnitMode.MILLIAMPS -> false
                        com.aipos.chargewatt.domain.model.CurrentUnitMode.AUTO ->
                            autoDetectedMicroamps || PowerCalculator.isMicroampReading(reading.rawCurrentProperty, reading.isFull)
                    }
                    val magMa = if (treatAsUa) abs(reading.rawCurrentProperty) / 1000.0 else abs(reading.rawCurrentProperty).toDouble()
                    if (reading.plugSource == PlugSource.AC && magMa >= HIGH_CURRENT_POLARITY_INFER_MA) {
                        negativeChargingHighCurrentStreak += 1
                    } else {
                        negativeChargingHighCurrentStreak = 0
                    }
                    if (reading.levelPercent > baseline ||
                        negativeChargingHighCurrentStreak >= HIGH_CURRENT_POLARITY_STREAK_REQUIRED
                    ) {
                        autoDetectedInvertedPolarity = true
                        applicationScope.launch {
                            runCatching { preferencesRepository.setDetectedInvertedPolarity(true) }
                                .onFailure { if (it is CancellationException) throw it }
                        }
                    }
                } else {
                    chargingPolarityBaselineLevel = null
                    negativeChargingHighCurrentStreak = 0
                }
            }

            // Detect plug/charge state transitions, auto-capture DrainMarker on unplug,
            // and auto-stop CHARGING on unplug or DISCHARGE on plug-in
            val isPluggedIn = reading.plugSource != PlugSource.UNPLUGGED
            val wasCharging = lastChargingState
            val wasPluggedIn = lastPluggedState
            if (wasPluggedIn == true && !isPluggedIn) {
                val unplugMarker = DrainMarker(
                    timestampEpochMs = now,
                    elapsedRealtimeMs = clockProvider.elapsedRealtimeMs(),
                    uptimeMs = clockProvider.uptimeMs(),
                    batteryLevelPct = reading.levelPercent,
                    chargeCounterUah = reading.chargeCounterUah,
                )
                applicationScope.launch {
                    runCatching { preferencesRepository.setDrainMarker(unplugMarker) }
                        .onFailure { if (it is CancellationException) throw it }
                }
            }

            val activeBefore = recordingState.value
            if (activeBefore != null && activeBefore.sessionType == SessionType.CHARGING && isPluggedIn) {
                activeBefore.hasObservedPluggedIn = true
            }

            val unpluggedWhileChargingRecording = activeBefore != null &&
                activeBefore.sessionType == SessionType.CHARGING &&
                prefs.autoStopOnUnplug &&
                !isPluggedIn &&
                (wasPluggedIn == true || activeBefore.hasObservedPluggedIn)

            val pluggedInWhileDischargeRecording = activeBefore != null &&
                activeBefore.sessionType == SessionType.DISCHARGE &&
                prefs.autoStopOnUnplug &&
                isPluggedIn &&
                (wasPluggedIn == false || !activeBefore.hasObservedPluggedIn)

            if (unpluggedWhileChargingRecording || pluggedInWhileDischargeRecording) {
                val active = activeBefore!!
                val elapsedMs = (now - active.startEpochMs).coerceAtLeast(0L)
                if (prefs.discardShortSessions && elapsedMs < SHORT_SESSION_DISCARD_MS) {
                    runCatching { sessionDao.deleteSessionById(active.sessionId) }
                        .onFailure { if (it is CancellationException) throw it }
                    recordingState.value = null
                    _recordingEvents.tryEmit(RecordingEvent.DiscardedShortSession)
                } else {
                    stopRecordingLocked(now = now, endLevelPct = reading.levelPercent)
                    _recordingEvents.tryEmit(
                        if (pluggedInWhileDischargeRecording) {
                            RecordingEvent.AutoStoppedOnPlugIn
                        } else {
                            RecordingEvent.AutoStoppedOnUnplug
                        }
                    )
                }
            } else if (recordingState.value == null &&
                ((wasCharging != null && wasCharging != reading.isCharging) ||
                    (wasPluggedIn != null && wasPluggedIn != isPluggedIn))
            ) {
                sessionStartEpochMs = now
                accumulatedWh = 0.0
                peakWatts = 0.0
                previousEnergyWatts = 0.0
                previousDischargeWatts = 0.0
                previousChargeMa = 0.0
                previousDischargeMa = 0.0
                smoothedWatts = null
                currentSampleCount = 0
                currentSumMa = 0.0
                minCurrentMa = 0.0
                maxCurrentMa = 0.0
            }
            lastChargingState = reading.isCharging
            lastPluggedState = isPluggedIn

            if (sessionStartEpochMs == 0L) {
                sessionStartEpochMs = now
            }
        }

        val currentMa = PowerCalculator.normalizeCurrentMa(
            rawCurrent = reading.rawCurrentProperty,
            isCharging = reading.isCharging,
            isFull = reading.isFull,
            unitMode = prefs.currentUnitMode,
            invertPolarity = prefs.invertPolarity,
            autoMicroampLatch = autoDetectedMicroamps,
            autoInvertedPolarityLatch = if (prefs.invertPolarity) false else autoDetectedInvertedPolarity,
        )

        val displayVoltage: Double
        val voltageOrigin: VoltageOrigin
        if (reading.usbVoltageVolts != null && reading.isCharging) {
            displayVoltage = reading.usbVoltageVolts
            voltageOrigin = VoltageOrigin.USB_VBUS
        } else {
            displayVoltage = reading.batteryVoltageVolts
            voltageOrigin = VoltageOrigin.BATTERY_PACK
        }

        // Physical battery power uses battery terminal voltage * battery current * cell count
        val rawWatts = PowerCalculator.computeWatts(
            voltageVolts = reading.batteryVoltageVolts,
            currentMa = currentMa,
            cellMultiplier = prefs.cellMultiplier,
        )

        if (pendingPeakReset.compareAndSet(true, false)) {
            peakWatts = rawWatts
            recordingState.value?.let { active ->
                active.peakWatts = rawWatts
            }
        }

        val smoothed = when {
            isNewReading -> PowerCalculator.smoothWatts(smoothedWatts, rawWatts).also {
                smoothedWatts = it
            }
            calibrationChanged -> rawWatts.also {
                smoothedWatts = it
                peakWatts = maxOf(peakWatts, rawWatts)
            }
            else -> smoothedWatts ?: rawWatts
        }

        if (isNewReading) {
            if (rawWatts > peakWatts) {
                peakWatts = rawWatts
            }

            // Integrate positive charging inflow (Wh & mAh) and discharge consumption (Wh & mAh)
            val energyWatts = if (reading.isCharging && currentMa > 0.0) rawWatts else 0.0
            val dischargeWatts = if (!reading.isCharging && currentMa < 0.0) rawWatts else 0.0
            val chargeMa = if (reading.isCharging && currentMa > 0.0) currentMa else 0.0
            val dischargeMa = if (!reading.isCharging && currentMa < 0.0) abs(currentMa) else 0.0
            val deltaMs = if (previousTimestampMs > 0L) (now - previousTimestampMs).coerceAtLeast(0L) else 0L
            val deltaWh = PowerCalculator.integrateEnergyWh(previousEnergyWatts, energyWatts, deltaMs)
            val deltaDischargeWh = PowerCalculator.integrateEnergyWh(previousDischargeWatts, dischargeWatts, deltaMs)
            val deltaChargeMah = PowerCalculator.integrateChargeMah(previousChargeMa, chargeMa, deltaMs)
            val deltaDischargeMah = PowerCalculator.integrateChargeMah(previousDischargeMa, dischargeMa, deltaMs)
            if (deltaWh > 0.0) {
                accumulatedWh += deltaWh
            }
            previousTimestampMs = now
            previousEnergyWatts = energyWatts
            previousDischargeWatts = dischargeWatts
            previousChargeMa = chargeMa
            previousDischargeMa = dischargeMa

            // Evaluate charging speed & battery safety alerts independently
            if (!reading.isCharging || reading.isFull || !prefs.hasAnyAlertEnabled) {
                alertEvaluator.reset()
                _activeSpeedAlert.value = null
            } else {
                if (!isAlertStillEnabled(_activeSpeedAlert.value, prefs)) {
                    _activeSpeedAlert.value = null
                }
                val triggeredAlert = alertEvaluator.evaluate(
                    timestampEpochMs = now,
                    isCharging = reading.isCharging,
                    isFull = reading.isFull,
                    levelPercent = reading.levelPercent,
                    smoothedWatts = smoothed,
                    peakWatts = peakWatts,
                    prefs = prefs,
                    tempCelsius = reading.tempCelsius,
                )
                if (triggeredAlert != null) {
                    _activeSpeedAlert.value = triggeredAlert
                    speedAlertNotifier.notify(
                        alert = triggeredAlert,
                        temperatureUnit = prefs.temperatureUnit,
                        highPrioritySafety = prefs.highPrioritySafetyAlerts,
                        automationBroadcastEnabled = prefs.automationBroadcastEnabled,
                        levelPercent = reading.levelPercent,
                        watts = smoothed,
                        tempCelsius = reading.tempCelsius,
                    )
                }
            }

            // Update 60s rolling current history & session min/max/avg
            if (recentCurrents.size >= MAX_HISTORY_SAMPLES) {
                recentCurrents.removeFirst()
            }
            recentCurrents.addLast(currentMa)
            if (currentSampleCount == 0) {
                minCurrentMa = currentMa
                maxCurrentMa = currentMa
            } else {
                if (currentMa < minCurrentMa) minCurrentMa = currentMa
                if (currentMa > maxCurrentMa) maxCurrentMa = currentMa
            }
            currentSumMa += currentMa
            currentSampleCount += 1

            // Persist periodic samples & aggregate updates while actively recording
            val currentActive = recordingState.value
            if (currentActive != null) {
                if (rawWatts > currentActive.peakWatts) currentActive.peakWatts = rawWatts
                if (reading.tempCelsius > currentActive.maxTempCelsius) {
                    currentActive.maxTempCelsius = reading.tempCelsius
                }
                currentActive.wattsSum += rawWatts
                currentActive.wattsSamples += 1
                if (currentActive.sessionType == SessionType.CHARGING) {
                    currentActive.accumulatedWh += deltaWh
                    currentActive.accumulatedMah += deltaChargeMah
                } else {
                    currentActive.accumulatedWh += deltaDischargeWh
                    currentActive.accumulatedMah += deltaDischargeMah
                }

                if (now - currentActive.lastPersistedSampleMs >= SAMPLE_PERSIST_INTERVAL_MS) {
                    currentActive.lastPersistedSampleMs = now
                    currentActive.persistedSampleCount += 1
                    val avgW = currentActive.wattsSum / currentActive.wattsSamples.coerceAtLeast(1)
                    val activeDeepSleep = computeActiveDeepSleepRatio(currentActive)
                    runCatching {
                        sessionDao.insertSample(
                            TelemetrySampleEntity(
                                sessionId = currentActive.sessionId,
                                timestampEpochMs = now,
                                watts = rawWatts,
                                voltageVolts = displayVoltage,
                                currentMa = currentMa,
                                tempCelsius = reading.tempCelsius,
                                levelPct = reading.levelPercent,
                            )
                        )
                        sessionDao.updateSessionTelemetry(
                            sessionId = currentActive.sessionId,
                            endTimeEpochMs = null,
                            endLevelPct = reading.levelPercent,
                            peakWatts = currentActive.peakWatts,
                            avgWatts = avgW,
                            maxTempCelsius = currentActive.maxTempCelsius,
                            accumulatedWh = currentActive.accumulatedWh,
                            sampleCount = currentActive.persistedSampleCount,
                            isActive = true,
                            accumulatedMah = currentActive.accumulatedMah,
                            deepSleepRatio = activeDeepSleep,
                        )
                    }.onFailure { cause ->
                        if (cause is CancellationException) throw cause
                        recordingState.value = null
                        _recordingEvents.tryEmit(RecordingEvent.StoppedForDeletion)
                    }
                }
            }

            lastProcessedReading = reading
        } else if (!isAlertStillEnabled(_activeSpeedAlert.value, prefs)) {
            _activeSpeedAlert.value = null
        }

        val currentActive = recordingState.value
        val estimatedFullCap = PowerCalculator.estimateFullCapacityMah(
            chargeCounterUah = reading.chargeCounterUah,
            levelPercent = reading.levelPercent,
        )
        val timeToFullMin = PowerCalculator.estimateTimeToFullMinutes(
            isCharging = reading.isCharging && currentMa > 0.0,
            isFull = reading.isFull,
            osChargeTimeRemainingMs = reading.osChargeTimeRemainingMs,
            levelPercent = reading.levelPercent,
            currentMa = abs(currentMa),
            estimatedFullCapacityMah = estimatedFullCap,
            designCapacityMah = prefs.designCapacityMah,
        )

        val elapsedSec = ((now - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L

        LiveTelemetrySnapshot(
            timestampEpochMs = now,
            smoothedWatts = smoothed,
            rawWatts = rawWatts,
            peakWatts = peakWatts,
            voltageVolts = displayVoltage,
            batteryVoltageVolts = reading.batteryVoltageVolts,
            voltageOrigin = voltageOrigin,
            currentMa = currentMa,
            netAmps = currentMa / 1000.0,
            tempCelsius = reading.tempCelsius,
            levelPercent = reading.levelPercent,
            isCharging = reading.isCharging,
            isFull = reading.isFull,
            chargingPhase = PowerCalculator.classifyChargingPhase(
                isCharging = reading.isCharging,
                isFull = reading.isFull,
                plugSource = reading.plugSource,
                watts = smoothed,
                currentMa = currentMa,
            ),
            thermalZone = PowerCalculator.classifyThermalZone(reading.tempCelsius),
            plugSource = reading.plugSource,
            timeToFullMinutes = timeToFullMin,
            sessionEnergyWh = currentActive?.accumulatedWh ?: accumulatedWh,
            sessionElapsedSeconds = elapsedSec,
            healthCode = reading.healthCode,
            technology = reading.technology,
            cycleCount = reading.cycleCount,
            chargeCounterMah = reading.chargeCounterUah?.let { (it / 1000L).toInt() }?.takeIf { it > 0 },
            estimatedFullCapacityMah = estimatedFullCap,
            cellMultiplier = prefs.cellMultiplier,
            isRecording = currentActive != null,
            activeSessionId = currentActive?.sessionId,
            activeSessionType = currentActive?.sessionType,
            recentCurrentHistoryMa = recentCurrents.toList(),
            minSessionCurrentMa = minCurrentMa,
            maxSessionCurrentMa = maxCurrentMa,
            avgSessionCurrentMa = if (currentSampleCount > 0) currentSumMa / currentSampleCount else 0.0,
        )
    }

    private fun isAlertStillEnabled(alert: ChargingSpeedAlert?, prefs: UserPreferences): Boolean =
        when (alert) {
            null -> true
            is ChargingSpeedAlert.SlowCharging,
            is ChargingSpeedAlert.TargetSpeedReached,
            is ChargingSpeedAlert.PowerDropDetected -> prefs.speedAlertsEnabled
            is ChargingSpeedAlert.HighTemperatureWarning -> prefs.highTempAlertEnabled
            is ChargingSpeedAlert.ChargeLimitReached -> prefs.chargeLimitTargetPct != null
        }
}
