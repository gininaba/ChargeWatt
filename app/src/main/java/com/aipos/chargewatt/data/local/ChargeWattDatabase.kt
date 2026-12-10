package com.aipos.chargewatt.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChargingSessionEntity::class,
        TelemetrySampleEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class ChargeWattDatabase : RoomDatabase() {
    abstract fun chargingSessionDao(): ChargingSessionDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN chargerTag TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN notes TEXT DEFAULT NULL")
            }
        }
    }
}

