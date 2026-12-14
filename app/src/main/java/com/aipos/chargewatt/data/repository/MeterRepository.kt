package com.aipos.chargewatt.data.repository

import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import com.aipos.chargewatt.data.meter.BatteryTelemetrySource
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.domain.meter.ChargingAlertEvaluator
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.RawBatteryReading
import com.aipos.chargewatt.domain.model.UserPreferences
import com.aipos.chargewatt.domain.model.VoltageOrigin
import com.aipos.chargewatt.service.SpeedAlertNotifier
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
    val activeSpeedAlert: StateFlow<ChargingSpeedAlert?>
    val recordingEvents: SharedFlow<RecordingEvent>
    fun resetPeak()
    fun dismissSpeedAlert()
    suspend fun startRecording(): Long
    suspend fun stopRecording(): Boolean
    suspend fun stopRecordingIfSession(sessionId: Long): Boolean
}

sealed interface RecordingEvent {
    data object AutoStoppedOnUnplug : RecordingEvent
    data object StoppedForDeletion : RecordingEvent
    data object DiscardedShortSession : RecordingEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class DefaultMeterRepository @Inject constructor(
    private val telemetrySource: BatteryTelemetrySource,
    private val preferencesRepository: PreferencesRepository,
    private val sessionDao: ChargingSessionDao,
    private val speedAlertNotifier: SpeedAlertNotifier,
    private val applicationScope: CoroutineScope,
) : MeterRepository {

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
        val startEpochMs: Long,
        val startLevelPct: Int,
        val plugSource: PlugSource,
        var hasObservedPluggedIn: Boolean,
        var peakWatts: Double,
        var wattsSum: Double,
        var wattsSamples: Int,
        var maxTempCelsius: Double,
        var accumulatedWh: Double,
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
                startEpochMs = now,
                startLevelPct = current.levelPercent,
                plugSource = current.plugSource,
                hasObservedPluggedIn = current.plugSource != PlugSource.UNPLUGGED,
                peakWatts = current.rawWatts,
                wattsSum = current.rawWatts,
                wattsSamples = 1,
                maxTempCelsius = current.tempCelsius,
                accumulatedWh = 0.0,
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
        )
        recordingState.value = null
        return true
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
                        }
                    }
                } else {
                    chargingPolarityBaselineLevel = null
                    negativeChargingHighCurrentStreak = 0
                }
            }

            // Detect plug/charge state transitions & reliable auto-stop on unplug
            val isPluggedIn = reading.plugSource != PlugSource.UNPLUGGED
            val wasCharging = lastChargingState
            val wasPluggedIn = lastPluggedState
            val activeBefore = recordingState.value
            if (activeBefore != null && isPluggedIn) {
                activeBefore.hasObservedPluggedIn = true
            }

            val unpluggedWhileRecording = activeBefore != null &&
                prefs.autoStopOnUnplug &&
                !isPluggedIn &&
                (wasPluggedIn == true || activeBefore.hasObservedPluggedIn)

            if (unpluggedWhileRecording) {
                val active = activeBefore!!
                val elapsedMs = (now - active.startEpochMs).coerceAtLeast(0L)
                if (prefs.discardShortSessions && elapsedMs < SHORT_SESSION_DISCARD_MS) {
                    runCatching { sessionDao.deleteSessionById(active.sessionId) }
                    recordingState.value = null
                    _recordingEvents.tryEmit(RecordingEvent.DiscardedShortSession)
                } else {
                    stopRecordingLocked(now = now, endLevelPct = reading.levelPercent)
                    _recordingEvents.tryEmit(RecordingEvent.AutoStoppedOnUnplug)
                }
            } else if (recordingState.value == null &&
                ((wasCharging != null && wasCharging != reading.isCharging) ||
                    (wasPluggedIn != null && wasPluggedIn != isPluggedIn))
            ) {
                sessionStartEpochMs = now
                accumulatedWh = 0.0
                peakWatts = 0.0
                previousEnergyWatts = 0.0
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

            // Only integrate positive net charging inflow as Energy Added (Wh)
            val energyWatts = if (reading.isCharging && currentMa > 0.0) rawWatts else 0.0
            val deltaMs = if (previousTimestampMs > 0L) (now - previousTimestampMs).coerceAtLeast(0L) else 0L
            val deltaWh = PowerCalculator.integrateEnergyWh(previousEnergyWatts, energyWatts, deltaMs)
            if (deltaWh > 0.0) {
                accumulatedWh += deltaWh
            }
            previousTimestampMs = now
            previousEnergyWatts = energyWatts

            // Evaluate charging speed alerts (slow charge, target speed milestone, sudden power drop)
            if (!reading.isCharging || reading.isFull || !prefs.speedAlertsEnabled) {
                if (!reading.isCharging || reading.isFull) {
                    alertEvaluator.reset()
                    _activeSpeedAlert.value = null
                }
            } else {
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
                currentActive.accumulatedWh += deltaWh

                if (now - currentActive.lastPersistedSampleMs >= SAMPLE_PERSIST_INTERVAL_MS) {
                    currentActive.lastPersistedSampleMs = now
                    currentActive.persistedSampleCount += 1
                    val avgW = currentActive.wattsSum / currentActive.wattsSamples.coerceAtLeast(1)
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
                        )
                    }.onFailure {
                        recordingState.value = null
                        _recordingEvents.tryEmit(RecordingEvent.StoppedForDeletion)
                    }
                }
            }

            lastProcessedReading = reading
        } else if (!prefs.speedAlertsEnabled) {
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
            chargeCounterMah = reading.chargeCounterUah?.let { (it / 1000L).toInt() },
            estimatedFullCapacityMah = estimatedFullCap,
            cellMultiplier = prefs.cellMultiplier,
            isRecording = currentActive != null,
            activeSessionId = currentActive?.sessionId,
            recentCurrentHistoryMa = recentCurrents.toList(),
            minSessionCurrentMa = minCurrentMa,
            maxSessionCurrentMa = maxCurrentMa,
            avgSessionCurrentMa = if (currentSampleCount > 0) currentSumMa / currentSampleCount else 0.0,
        )
    }
}
