package com.aipos.chargewatt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class LifetimeAggregateRow(
    val sessionCount: Int,
    val highestPeakWatts: Double?,
    val totalEnergyWh: Double?,
)

@Dao
interface ChargingSessionDao {

    @Query("SELECT * FROM charging_sessions ORDER BY startTimeEpochMs DESC")
    fun observeAllSessions(): Flow<List<ChargingSessionEntity>>

    @Query("SELECT * FROM charging_sessions ORDER BY startTimeEpochMs DESC")
    suspend fun getAllSessions(): List<ChargingSessionEntity>

    @Query("SELECT * FROM telemetry_samples ORDER BY sessionId ASC, timestampEpochMs ASC")
    suspend fun getAllSamples(): List<TelemetrySampleEntity>

    @Query(
        """
        SELECT COUNT(*) AS sessionCount,
               MAX(peakWatts) AS highestPeakWatts,
               SUM(accumulatedWh) AS totalEnergyWh
        FROM charging_sessions
        WHERE sessionType = 'CHARGING'
        """
    )
    fun observeLifetimeStats(): Flow<LifetimeAggregateRow>

    @Query("SELECT * FROM charging_sessions WHERE id = :sessionId LIMIT 1")
    fun observeSessionById(sessionId: Long): Flow<ChargingSessionEntity?>

    @Query("SELECT * FROM charging_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: Long): ChargingSessionEntity?

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY timestampEpochMs ASC")
    fun observeSamplesForSession(sessionId: Long): Flow<List<TelemetrySampleEntity>>

    @Query("SELECT * FROM telemetry_samples WHERE sessionId = :sessionId ORDER BY timestampEpochMs ASC")
    suspend fun getSamplesForSession(sessionId: Long): List<TelemetrySampleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ChargingSessionEntity): Long

    @Update
    suspend fun updateSession(session: ChargingSessionEntity)

    @Query(
        """
        UPDATE charging_sessions
        SET endTimeEpochMs = :endTimeEpochMs,
            endLevelPct = :endLevelPct,
            peakWatts = :peakWatts,
            avgWatts = :avgWatts,
            maxTempCelsius = :maxTempCelsius,
            accumulatedWh = :accumulatedWh,
            accumulatedMah = :accumulatedMah,
            deepSleepRatio = :deepSleepRatio,
            sampleCount = :sampleCount,
            isActive = :isActive
        WHERE id = :sessionId
        """
    )
    suspend fun updateSessionTelemetry(
        sessionId: Long,
        endTimeEpochMs: Long?,
        endLevelPct: Int,
        peakWatts: Double,
        avgWatts: Double,
        maxTempCelsius: Double,
        accumulatedWh: Double,
        sampleCount: Int,
        isActive: Boolean,
        accumulatedMah: Double = 0.0,
        deepSleepRatio: Double? = null,
    )

    @Query("UPDATE charging_sessions SET chargerTag = :chargerTag, notes = :notes WHERE id = :sessionId")
    suspend fun updateSessionMetadata(sessionId: Long, chargerTag: String?, notes: String?)

    @Query(
        """
        SELECT DISTINCT chargerTag FROM charging_sessions
        WHERE chargerTag IS NOT NULL AND TRIM(chargerTag) != ''
        ORDER BY startTimeEpochMs DESC
        LIMIT 8
        """
    )
    fun observeRecentChargerTags(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSample(sample: TelemetrySampleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSamples(samples: List<TelemetrySampleEntity>)

    @Query("DELETE FROM charging_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: Long)

    @Query("UPDATE charging_sessions SET isActive = 0, endTimeEpochMs = :nowEpochMs WHERE isActive = 1")
    suspend fun closeStaleActiveSessions(nowEpochMs: Long)
}

