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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
}

sealed interface RecordingEvent {
    data object AutoStoppedOnUnplug : RecordingEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class DefaultMeterRepository @Inject constructor(
    private val telemetrySource: BatteryTelemetrySource,
    private val preferencesRepository: PreferencesRepository,
    private val sessionDao: ChargingSessionDao,
    private val speedAlertNotifier: SpeedAlertNotifier,
    applicationScope: CoroutineScope,
) : MeterRepository {

    private companion object {
        const val MAX_HISTORY_SAMPLES = 120
        const val SAMPLE_PERSIST_INTERVAL_MS = 3_000L
    }

    private val recordingMutex = Mutex()
    private val alertEvaluator = ChargingAlertEvaluator()
    private val _activeSpeedAlert = MutableStateFlow<ChargingSpeedAlert?>(null)
    override val activeSpeedAlert: StateFlow<ChargingSpeedAlert?> = _activeSpeedAlert.asStateFlow()
    private val _recordingEvents = MutableSharedFlow<RecordingEvent>(extraBufferCapacity = 4)
    override val recordingEvents: SharedFlow<RecordingEvent> = _recordingEvents.asSharedFlow()

    // Mutable internal accumulator guarded by single-collector sequential processing & mutex for recording
    private var previousTimestampMs: Long = 0L
    private var previousWatts: Double = 0.0
    private var smoothedWatts: Double? = null
    private var sessionStartEpochMs: Long = 0L
    private var accumulatedWh: Double = 0.0
    private var peakWatts: Double = 0.0
    private var lastChargingState: Boolean? = null

    private val recentCurrents = ArrayDeque<Double>(MAX_HISTORY_SAMPLES)
    private var minCurrentMa: Double = 0.0
    private var maxCurrentMa: Double = 0.0
    private var currentSumMa: Double = 0.0
    private var currentSampleCount: Int = 0

    // Active DB recording state & immediate UI reset signal
    private val recordingState = MutableStateFlow<ActiveRecording?>(null)
    private val peakResetSignal = MutableStateFlow(0L)

    private data class ActiveRecording(
        val sessionId: Long,
        val startEpochMs: Long,
        val startLevelPct: Int,
        val plugSource: PlugSource,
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
    ) { reading, prefs, activeRec, _ ->
        processReading(reading, prefs, activeRec)
    }.stateIn(
        scope = applicationScope,
        started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
        initialValue = LiveTelemetrySnapshot(),
    )

    override fun resetPeak() {
        val current = liveTelemetry.value.rawWatts.coerceAtLeast(0.0)
        peakWatts = current
        recordingState.value?.let { active ->
            active.peakWatts = current
        }
        peakResetSignal.value = System.nanoTime()
    }

    override fun dismissSpeedAlert() {
        _activeSpeedAlert.value = null
    }

    override suspend fun startRecording(): Long = recordingMutex.withLock {
        recordingState.value?.let { return it.sessionId }

        val now = System.currentTimeMillis()
        sessionDao.closeStaleActiveSessions(now)

        val current = liveTelemetry.value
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

        // Reset session counters for crisp fresh recording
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

    override suspend fun stopRecording(): Boolean = recordingMutex.withLock {
        val active = recordingState.value ?: return false
        val current = liveTelemetry.value
        val now = System.currentTimeMillis()
        val avgWatts = if (active.wattsSamples > 0) active.wattsSum / active.wattsSamples else 0.0

        sessionDao.updateSession(
            ChargingSessionEntity(
                id = active.sessionId,
                startTimeEpochMs = active.startEpochMs,
                endTimeEpochMs = now,
                startLevelPct = active.startLevelPct,
                endLevelPct = current.levelPercent,
                peakWatts = active.peakWatts,
                avgWatts = avgWatts,
                maxTempCelsius = active.maxTempCelsius,
                accumulatedWh = active.accumulatedWh,
                plugSourceName = active.plugSource.name,
                sampleCount = active.persistedSampleCount,
                isActive = false,
            )
        )
        recordingState.value = null
        true
    }

    private suspend fun processReading(
        reading: RawBatteryReading,
        prefs: UserPreferences,
        activeRec: ActiveRecording?,
    ): LiveTelemetrySnapshot {
        val now = reading.timestampEpochMs

        // Detect plug/charge state transition to start a clean live session timer when not recording
        val wasCharging = lastChargingState
        if (wasCharging != null && wasCharging != reading.isCharging) {
            if (activeRec == null) {
                sessionStartEpochMs = now
                accumulatedWh = 0.0
                peakWatts = 0.0
                currentSampleCount = 0
                currentSumMa = 0.0
            } else if (!reading.isCharging && prefs.autoStopOnUnplug && reading.plugSource == PlugSource.UNPLUGGED) {
                stopRecording()
                _recordingEvents.tryEmit(RecordingEvent.AutoStoppedOnUnplug)
            }
        }
        lastChargingState = reading.isCharging

        if (sessionStartEpochMs == 0L) {
            sessionStartEpochMs = now
        }

        val currentMa = PowerCalculator.normalizeCurrentMa(
            rawCurrent = reading.rawCurrentProperty,
            isCharging = reading.isCharging,
            isFull = reading.isFull,
            unitMode = prefs.currentUnitMode,
            invertPolarity = prefs.invertPolarity,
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
        val smoothed = PowerCalculator.smoothWatts(smoothedWatts, rawWatts)
        smoothedWatts = smoothed

        if (rawWatts > peakWatts) {
            peakWatts = rawWatts
        }

        val deltaMs = if (previousTimestampMs > 0L) (now - previousTimestampMs).coerceAtLeast(0L) else 0L
        val deltaWh = PowerCalculator.integrateEnergyWh(previousWatts, rawWatts, deltaMs)
        if (reading.isCharging || activeRec != null) {
            accumulatedWh += deltaWh
        }
        previousTimestampMs = now
        previousWatts = rawWatts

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
            )
            if (triggeredAlert != null) {
                _activeSpeedAlert.value = triggeredAlert
                speedAlertNotifier.notify(triggeredAlert)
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
                sessionDao.updateSession(
                    ChargingSessionEntity(
                        id = currentActive.sessionId,
                        startTimeEpochMs = currentActive.startEpochMs,
                        endTimeEpochMs = null,
                        startLevelPct = currentActive.startLevelPct,
                        endLevelPct = reading.levelPercent,
                        peakWatts = currentActive.peakWatts,
                        avgWatts = avgW,
                        maxTempCelsius = currentActive.maxTempCelsius,
                        accumulatedWh = currentActive.accumulatedWh,
                        plugSourceName = currentActive.plugSource.name,
                        sampleCount = currentActive.persistedSampleCount,
                        isActive = true,
                    )
                )
            }
        }

        val estimatedFullCap = PowerCalculator.estimateFullCapacityMah(
            chargeCounterUah = reading.chargeCounterUah,
            levelPercent = reading.levelPercent,
        )
        val timeToFullMin = PowerCalculator.estimateTimeToFullMinutes(
            isCharging = reading.isCharging,
            isFull = reading.isFull,
            osChargeTimeRemainingMs = reading.osChargeTimeRemainingMs,
            levelPercent = reading.levelPercent,
            currentMa = abs(currentMa),
            estimatedFullCapacityMah = estimatedFullCap,
            designCapacityMah = prefs.designCapacityMah,
        )

        val elapsedSec = ((now - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L

        return LiveTelemetrySnapshot(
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
