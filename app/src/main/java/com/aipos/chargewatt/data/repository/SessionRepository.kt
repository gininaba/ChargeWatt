package com.aipos.chargewatt.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.TelemetryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

interface SessionRepository {
    fun observeSessions(): Flow<List<ChargingSessionSummary>>
    fun observeLifetimeStats(): Flow<LifetimeStats>
    fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?>
    suspend fun deleteSession(sessionId: Long)
    suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri>
}

@Singleton
class LocalSessionRepository @Inject constructor(
    private val dao: ChargingSessionDao,
    @param:ApplicationContext private val context: Context,
) : SessionRepository {

    override fun observeSessions(): Flow<List<ChargingSessionSummary>> =
        dao.observeAllSessions().map { list -> list.map { it.toSummary() } }

    override fun observeLifetimeStats(): Flow<LifetimeStats> =
        dao.observeLifetimeStats().map { row ->
            LifetimeStats(
                sessionCount = row.sessionCount,
                highestPeakWatts = row.highestPeakWatts ?: 0.0,
                totalEnergyWh = row.totalEnergyWh ?: 0.0,
            )
        }

    override fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?> =
        combine(
            dao.observeSessionById(sessionId),
            dao.observeSamplesForSession(sessionId),
        ) { session, samples ->
            session?.let { entity ->
                SessionDetailData(
                    session = entity.toSummary(),
                    samples = samples.map { it.toPoint() },
                )
            }
        }

    override suspend fun deleteSession(sessionId: Long) {
        dao.deleteSessionById(sessionId)
    }

    override suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val session = requireNotNull(dao.getSessionById(sessionId)) {
                    "Session $sessionId not found"
                }
                val samples = dao.getSamplesForSession(sessionId)
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "chargewatt_session_${session.id}.csv")

                val sb = StringBuilder()
                sb.appendLine("timestamp_epoch_ms,elapsed_sec,watts,voltage_v,current_ma,temp_c,battery_pct")
                val startMs = session.startTimeEpochMs
                for (sample in samples) {
                    val elapsedSec = ((sample.timestampEpochMs - startMs).coerceAtLeast(0L)) / 1000L
                    sb.appendLine(
                        String.format(
                            Locale.US,
                            "%d,%d,%.2f,%.3f,%.1f,%.1f,%d",
                            sample.timestampEpochMs,
                            elapsedSec,
                            sample.watts,
                            sample.voltageVolts,
                            sample.currentMa,
                            sample.tempCelsius,
                            sample.levelPct,
                        )
                    )
                }
                file.writeText(sb.toString())
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }
        }
}

internal fun ChargingSessionEntity.toSummary(): ChargingSessionSummary = ChargingSessionSummary(
    id = id,
    startTimeEpochMs = startTimeEpochMs,
    endTimeEpochMs = endTimeEpochMs,
    startLevelPct = startLevelPct,
    endLevelPct = endLevelPct,
    peakWatts = peakWatts,
    avgWatts = avgWatts,
    maxTempCelsius = maxTempCelsius,
    accumulatedWh = accumulatedWh,
    plugSource = runCatching { PlugSource.valueOf(plugSourceName) }.getOrDefault(PlugSource.UNPLUGGED),
    isActive = isActive,
)

internal fun TelemetrySampleEntity.toPoint(): TelemetryPoint = TelemetryPoint(
    timestampEpochMs = timestampEpochMs,
    watts = watts,
    voltageVolts = voltageVolts,
    currentMa = currentMa,
    tempCelsius = tempCelsius,
    levelPct = levelPct,
)

