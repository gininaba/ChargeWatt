package com.aipos.chargewatt.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChargeWattDatabaseTest {

    private lateinit var context: Context
    private lateinit var db: ChargeWattDatabase
    private lateinit var dao: ChargingSessionDao

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, ChargeWattDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.chargingSessionDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun updateSessionTelemetry_preservesChargerTagAndNotes() = runBlocking {
        val id = dao.insertSession(
            ChargingSessionEntity(
                startTimeEpochMs = 1_000_000L,
                startLevelPct = 20,
                endLevelPct = 20,
                peakWatts = 25.0,
                avgWatts = 25.0,
                maxTempCelsius = 32.0,
                accumulatedWh = 0.0,
                plugSourceName = "AC",
                sampleCount = 1,
                isActive = true,
            )
        )

        dao.updateSessionMetadata(id, chargerTag = "Anker 65W GaN", notes = "Braided 100W cable")
        dao.updateSessionTelemetry(
            sessionId = id,
            endTimeEpochMs = 1_060_000L,
            endLevelPct = 25,
            peakWatts = 44.5,
            avgWatts = 38.2,
            maxTempCelsius = 35.4,
            accumulatedWh = 0.64,
            sampleCount = 20,
            isActive = false,
        )

        val updated = requireNotNull(dao.getSessionById(id))
        assertEquals("Anker 65W GaN", updated.chargerTag)
        assertEquals("Braided 100W cable", updated.notes)
        assertEquals(44.5, updated.peakWatts, 0.001)
        assertEquals(false, updated.isActive)
    }

    @Test
    fun deleteSession_cascadesToTelemetrySamples_andRecentTagsReflectsDistinctValues() = runBlocking {
        val id1 = dao.insertSession(
            ChargingSessionEntity(
                startTimeEpochMs = 1_000L,
                startLevelPct = 10,
                endLevelPct = 50,
                peakWatts = 30.0,
                avgWatts = 25.0,
                maxTempCelsius = 34.0,
                accumulatedWh = 5.0,
                plugSourceName = "AC",
                chargerTag = "Anker 65W",
            )
        )
        dao.insertSession(
            ChargingSessionEntity(
                startTimeEpochMs = 2_000L,
                startLevelPct = 50,
                endLevelPct = 80,
                peakWatts = 20.0,
                avgWatts = 18.0,
                maxTempCelsius = 33.0,
                accumulatedWh = 3.0,
                plugSourceName = "USB",
                chargerTag = "Car USB-C",
            )
        )
        dao.insertSample(
            TelemetrySampleEntity(
                sessionId = id1,
                timestampEpochMs = 1_000L,
                watts = 30.0,
                voltageVolts = 4.2,
                currentMa = 3500.0,
                tempCelsius = 34.0,
                levelPct = 10,
            )
        )

        assertEquals(listOf("Car USB-C", "Anker 65W"), dao.observeRecentChargerTags().first())
        assertEquals(1, dao.getSamplesForSession(id1).size)

        dao.deleteSessionById(id1)
        assertEquals(0, dao.getSamplesForSession(id1).size)
        assertEquals(listOf("Car USB-C"), dao.observeRecentChargerTags().first())
    }

    @Test
    fun migration1To2_preservesExistingSessionRowsAndAddsMetadataColumns() {
        val dbName = "migration_1_2_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `charging_sessions` (
                                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                    `startTimeEpochMs` INTEGER NOT NULL,
                                    `endTimeEpochMs` INTEGER,
                                    `startLevelPct` INTEGER NOT NULL,
                                    `endLevelPct` INTEGER NOT NULL,
                                    `peakWatts` REAL NOT NULL,
                                    `avgWatts` REAL NOT NULL,
                                    `maxTempCelsius` REAL NOT NULL,
                                    `accumulatedWh` REAL NOT NULL,
                                    `plugSourceName` TEXT NOT NULL,
                                    `sampleCount` INTEGER NOT NULL,
                                    `isActive` INTEGER NOT NULL
                                )
                                """.trimIndent()
                            )
                            db.execSQL(
                                """
                                INSERT INTO charging_sessions
                                (startTimeEpochMs, endTimeEpochMs, startLevelPct, endLevelPct, peakWatts, avgWatts, maxTempCelsius, accumulatedWh, plugSourceName, sampleCount, isActive)
                                VALUES (1700000000000, 1700001000000, 20, 80, 45.0, 35.0, 36.2, 12.5, 'AC', 300, 0)
                                """.trimIndent()
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    }
                )
                .build()
        )

        val sqliteDb = helper.writableDatabase
        ChargeWattDatabase.MIGRATION_1_2.migrate(sqliteDb)

        sqliteDb.query("SELECT peakWatts, chargerTag, notes FROM charging_sessions").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(45.0, cursor.getDouble(0), 0.001)
            assertTrue(cursor.isNull(1))
            assertTrue(cursor.isNull(2))
            assertNull(cursor.getString(1))
            assertNull(cursor.getString(2))
        }

        sqliteDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }
}
