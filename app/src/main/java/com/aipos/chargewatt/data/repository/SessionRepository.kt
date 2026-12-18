package com.aipos.chargewatt.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.aipos.chargewatt.data.local.ChargingSessionDao
import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.BackupImportResult
import com.aipos.chargewatt.domain.model.CapacityWearSummary
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TelemetryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

interface SessionRepository {
    fun observeSessions(): Flow<List<ChargingSessionSummary>>
    fun observeLifetimeStats(): Flow<LifetimeStats>
    fun observeCapacityWearSummary(designCapacityMah: Int?): Flow<CapacityWearSummary>
    fun observeSessionDetail(sessionId: Long): Flow<SessionDetailData?>
    fun observeRecentChargerTags(): Flow<List<String>>
    suspend fun updateSessionMetadata(sessionId: Long, chargerTag: String?, notes: String?)
    suspend fun deleteSession(sessionId: Long)
    suspend fun exportSessionToCsvUri(sessionId: Long): Result<Uri>
    suspend fun exportAllSessionsSummaryCsvUri(): Result<Uri>
    suspend fun exportFullJsonBackupUri(): Result<Uri>
    suspend fun importFullJsonBackup(uri: Uri): Result<BackupImportResult>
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

    override fun observeCapacityWearSummary(designCapacityMah: Int?): Flow<CapacityWearSummary> =
        dao.observeAllSessions()
            .map { entities ->
                entities
                    .asSequence()
                    .filter { !it.isActive && it.sessionType == SessionType.CHARGING.name }
                    .filter { (it.endLevelPct - it.startLevelPct) >= 20 }
                    .map { it.toSummary() }
                    .toList()
            }
            .distinctUntilChanged()
            .map { qualifying ->
                val samplesBySession = withContext(Dispatchers.IO) {
                    qualifying
                        .filter { it.accumulatedMah <= 0.0 }
                        .associate { session ->
                            session.id to dao.getSamplesForSession(session.id).map { it.toPoint() }
                        }
                }
                PowerCalculator.computeCapacityWearSummary(
                    sessions = qualifying,
                    samplesBySessionId = samplesBySession,
                    designCapacityMah = designCapacityMah,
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

    override fun observeRecentChargerTags(): Flow<List<String>> =
        dao.observeRecentChargerTags()

    override suspend fun updateSessionMetadata(
        sessionId: Long,
        chargerTag: String?,
        notes: String?,
    ) {
        val cleanTag = chargerTag?.trim()?.takeIf { it.isNotEmpty() }
        val cleanNotes = notes?.trim()?.takeIf { it.isNotEmpty() }
        dao.updateSessionMetadata(
            sessionId = sessionId,
            chargerTag = cleanTag,
            notes = cleanNotes,
        )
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

                file.writeText(SessionCsvFormatter.format(session, samples))
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    override suspend fun exportAllSessionsSummaryCsvUri(): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sessions = dao.getAllSessions()
                check(sessions.isNotEmpty()) { "No sessions available to export" }
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "chargewatt_all_sessions_summary.csv")
                file.writeText(SessionCsvFormatter.formatAllSessionsSummary(sessions))
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    override suspend fun exportFullJsonBackupUri(): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sessions = dao.getAllSessions()
                check(sessions.isNotEmpty()) { "No sessions available to export" }
                val samplesBySession = dao.getAllSamples().groupBy { it.sessionId }
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "chargewatt_backup.json")
                file.writeText(
                    SessionCsvFormatter.formatFullJsonArchive(
                        sessions = sessions,
                        samplesBySession = samplesBySession,
                    )
                )
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }.onFailure { if (it is CancellationException) throw it }
        }

    override suspend fun importFullJsonBackup(uri: Uri): Result<BackupImportResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Unable to read selected backup file")
                importFullJsonArchiveText(jsonText)
            }.onFailure { if (it is CancellationException) throw it }
        }

    internal suspend fun importFullJsonArchiveText(jsonText: String): BackupImportResult {
        val archive = SessionCsvFormatter.parseFullJsonArchive(jsonText)
        require(archive.schemaVersion >= 1) { "Unsupported backup schema version ${archive.schemaVersion}" }
        val existingKeys = dao.getAllSessions()
            .map { Triple(it.startTimeEpochMs, it.startLevelPct, it.endLevelPct) }
            .toMutableSet()

        var imported = 0
        var skipped = 0

        for (dto in archive.sessions) {
            val key = Triple(dto.startTimeEpochMs, dto.startLevelPct, dto.endLevelPct)
            if (key in existingKeys) {
                skipped += 1
                continue
            }
            val cleanPlug = runCatching { PlugSource.valueOf(dto.plugSource).name }
                .getOrDefault(PlugSource.AC.name)
            val cleanType = runCatching { SessionType.valueOf(dto.sessionType).name }
                .getOrDefault(
                    if (cleanPlug == PlugSource.UNPLUGGED.name && dto.endLevelPct < dto.startLevelPct) {
                        SessionType.DISCHARGE.name
                    } else {
                        SessionType.CHARGING.name
                    }
                )
            val resolvedEndMs = dto.endTimeEpochMs
                ?: dto.samples.lastOrNull()?.timestampEpochMs
                ?: dto.startTimeEpochMs
            val cleanMah = dto.accumulatedMah.takeIf { it.isFinite() && it > 0.0 }
                ?: if (dto.samples.size >= 2) {
                    PowerCalculator.integrateSamplesMah(
                        samples = dto.samples.map { s ->
                            TelemetryPoint(
                                timestampEpochMs = s.timestampEpochMs,
                                watts = s.watts,
                                voltageVolts = s.voltageVolts,
                                currentMa = s.currentMa,
                                tempCelsius = s.tempCelsius,
                                levelPct = s.levelPct,
                            )
                        },
                        chargingOnly = cleanType == SessionType.CHARGING.name,
                    )
                } else {
                    0.0
                }
            val cleanDeepSleep = dto.deepSleepRatio?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
            val insertedId = dao.insertSession(
                ChargingSessionEntity(
                    id = 0L,
                    startTimeEpochMs = dto.startTimeEpochMs,
                    endTimeEpochMs = resolvedEndMs,
                    startLevelPct = dto.startLevelPct.coerceIn(0, 100),
                    endLevelPct = dto.endLevelPct.coerceIn(0, 100),
                    peakWatts = dto.peakWatts.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                    avgWatts = dto.avgWatts.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                    maxTempCelsius = dto.maxTempCelsius.takeIf { it.isFinite() } ?: 25.0,
                    accumulatedWh = dto.accumulatedWh.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                    plugSourceName = cleanPlug,
                    sampleCount = dto.samples.size.coerceAtLeast(dto.sampleCount),
                    isActive = false,
                    chargerTag = dto.chargerTag?.trim()?.takeIf { it.isNotEmpty() },
                    notes = dto.notes?.trim()?.takeIf { it.isNotEmpty() },
                    sessionType = cleanType,
                    accumulatedMah = cleanMah,
                    deepSleepRatio = cleanDeepSleep,
                )
            )
            if (dto.samples.isNotEmpty()) {
                dao.insertSamples(
                    dto.samples.map { s ->
                        TelemetrySampleEntity(
                            id = 0L,
                            sessionId = insertedId,
                            timestampEpochMs = s.timestampEpochMs,
                            watts = s.watts.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                            voltageVolts = s.voltageVolts.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                            currentMa = s.currentMa.takeIf { it.isFinite() } ?: 0.0,
                            tempCelsius = s.tempCelsius.takeIf { it.isFinite() } ?: 25.0,
                            levelPct = s.levelPct.coerceIn(0, 100),
                        )
                    }
                )
            }
            existingKeys += key
            imported += 1
        }
        return BackupImportResult(importedCount = imported, skippedDuplicates = skipped)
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
    chargerTag = chargerTag,
    notes = notes,
    sessionType = runCatching { SessionType.valueOf(sessionType) }.getOrDefault(SessionType.CHARGING),
    accumulatedMah = accumulatedMah,
    deepSleepRatio = deepSleepRatio,
)

internal fun TelemetrySampleEntity.toPoint(): TelemetryPoint = TelemetryPoint(
    timestampEpochMs = timestampEpochMs,
    watts = watts,
    voltageVolts = voltageVolts,
    currentMa = currentMa,
    tempCelsius = tempCelsius,
    levelPct = levelPct,
)

