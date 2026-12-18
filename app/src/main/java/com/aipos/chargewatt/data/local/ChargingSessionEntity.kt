package com.aipos.chargewatt.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "charging_sessions")
data class ChargingSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long? = null,
    val startLevelPct: Int,
    val endLevelPct: Int,
    val peakWatts: Double,
    val avgWatts: Double,
    val maxTempCelsius: Double,
    val accumulatedWh: Double,
    val plugSourceName: String,
    val sampleCount: Int = 0,
    val isActive: Boolean = true,
    val chargerTag: String? = null,
    val notes: String? = null,
    val sessionType: String = "CHARGING",
    val accumulatedMah: Double = 0.0,
    val deepSleepRatio: Double? = null,
)

