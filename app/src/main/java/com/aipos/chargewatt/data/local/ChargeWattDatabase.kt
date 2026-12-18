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
    version = 3,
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

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN sessionType TEXT NOT NULL DEFAULT 'CHARGING'")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN accumulatedMah REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE charging_sessions ADD COLUMN deepSleepRatio REAL DEFAULT NULL")
            }
        }
    }
}

