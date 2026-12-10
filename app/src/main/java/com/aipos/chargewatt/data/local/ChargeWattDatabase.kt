package com.aipos.chargewatt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChargingSessionEntity::class,
        TelemetrySampleEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ChargeWattDatabase : RoomDatabase() {
    abstract fun chargingSessionDao(): ChargingSessionDao
}

