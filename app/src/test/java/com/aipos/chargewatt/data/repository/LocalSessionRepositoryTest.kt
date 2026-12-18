package com.aipos.chargewatt.data.repository

import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionRepositoryTest {

    @Test
    fun csvFormatter_writesHeaderElapsedSecondsChargerTagAndNotes() {
        val session = ChargingSessionEntity(
            id = 7L,
            startTimeEpochMs = 1_765_359_000_000L,
            endTimeEpochMs = 1_765_359_006_000L,
            startLevelPct = 54,
            endLevelPct = 55,
            peakWatts = 42.45,
            avgWatts = 42.14,
            maxTempCelsius = 33.6,
            accumulatedWh = 0.07,
            plugSourceName = "AC",
            sampleCount = 2,
            isActive = false,
            chargerTag = "Anker 65W GaN",
            notes = "Case off",
        )
        val samples = listOf(
            TelemetrySampleEntity(
                id = 1L,
                sessionId = 7L,
                timestampEpochMs = 1_765_359_000_000L,
                watts = 41.82,
                voltageVolts = 4.310,
                currentMa = 4851.0,
                tempCelsius = 33.4,
                levelPct = 54,
            ),
            TelemetrySampleEntity(
                id = 2L,
                sessionId = 7L,
                timestampEpochMs = 1_765_359_003_000L,
                watts = 42.45,
                voltageVolts = 4.320,
                currentMa = 4913.0,
                tempCelsius = 33.6,
                levelPct = 55,
            ),
        )

        val lines = SessionCsvFormatter.format(session, samples).trim().lines()
        assertEquals(3, lines.size)
        assertEquals(
            "timestamp_epoch_ms,elapsed_sec,watts,voltage_v,current_ma,temp_c,battery_pct,charger_tag,notes",
            lines[0],
        )
        assertEquals("1765359000000,0,41.82,4.310,4851.0,33.4,54,Anker 65W GaN,Case off", lines[1])
        assertEquals("1765359003000,3,42.45,4.320,4913.0,33.6,55,Anker 65W GaN,Case off", lines[2])
    }

    @Test
    fun csvFormatter_escapesCommasAndQuotesPerRfc4180() {
        val session = ChargingSessionEntity(
            id = 9L,
            startTimeEpochMs = 1_000_000L,
            startLevelPct = 20,
            endLevelPct = 25,
            peakWatts = 30.0,
            avgWatts = 28.0,
            maxTempCelsius = 32.0,
            accumulatedWh = 1.0,
            plugSourceName = "AC",
            chargerTag = "UGREEN \"Nexode\", Port C1",
            notes = "Room 24C, fan on",
        )
        val samples = listOf(
            TelemetrySampleEntity(
                sessionId = 9L,
                timestampEpochMs = 1_000_000L,
                watts = 30.0,
                voltageVolts = 4.2,
                currentMa = 3571.4,
                tempCelsius = 32.0,
                levelPct = 20,
            )
        )

        val lines = SessionCsvFormatter.format(session, samples).trim().lines()
        assertEquals(
            "1000000,0,30.00,4.200,3571.4,32.0,20,\"UGREEN \"\"Nexode\"\", Port C1\",\"Room 24C, fan on\"",
            lines[1],
        )
    }

    @Test
    fun allSessionsSummaryCsvAndFullJsonArchive_serializeAllSessionsAndSamples() {
        val s1 = ChargingSessionEntity(
            id = 1L,
            startTimeEpochMs = 1_700_000_000_000L,
            endTimeEpochMs = 1_700_000_600_000L,
            startLevelPct = 20,
            endLevelPct = 60,
            peakWatts = 45.2,
            avgWatts = 38.4,
            maxTempCelsius = 36.1,
            accumulatedWh = 8.5,
            plugSourceName = "AC",
            sampleCount = 1,
            isActive = false,
            chargerTag = "Anker 65W",
            notes = "Desk",
        )
        val s2 = ChargingSessionEntity(
            id = 2L,
            startTimeEpochMs = 1_700_010_000_000L,
            endTimeEpochMs = 1_700_010_300_000L,
            startLevelPct = 50,
            endLevelPct = 70,
            peakWatts = 18.0,
            avgWatts = 15.5,
            maxTempCelsius = 33.0,
            accumulatedWh = 3.2,
            plugSourceName = "USB",
            sampleCount = 0,
            isActive = false,
        )
        val sample = TelemetrySampleEntity(
            id = 10L,
            sessionId = 1L,
            timestampEpochMs = 1_700_000_000_000L,
            watts = 45.2,
            voltageVolts = 4.25,
            currentMa = 5317.0,
            tempCelsius = 35.0,
            levelPct = 20,
        )

        val summaryLines = SessionCsvFormatter.formatAllSessionsSummary(listOf(s1, s2)).trim().lines()
        assertEquals(3, summaryLines.size)
        assertEquals(SessionCsvFormatter.SUMMARY_HEADER, summaryLines[0])
        assertTrue(summaryLines[1].contains("CHARGING,"))
        assertTrue(summaryLines[1].contains("600,AC,Anker 65W,20,60,45.20,38.40,8.500,0.0,,36.1,1,Desk"))

        val jsonText = SessionCsvFormatter.formatFullJsonArchive(
            sessions = listOf(s1, s2),
            samplesBySession = mapOf(1L to listOf(sample)),
            exportedAtEpochMs = 1_700_020_000_000L,
        )
        val decoded = SessionCsvFormatter.parseFullJsonArchive(jsonText)
        assertEquals(2, decoded.schemaVersion)
        assertEquals(2, decoded.sessionCount)
        assertEquals(1, decoded.sessions.first().samples.size)
        assertEquals("Anker 65W", decoded.sessions.first().chargerTag)
    }

    @Test
    fun fullJsonArchive_v2PreservesDischargeTypeMahAndDeepSleep() {
        val discharge = ChargingSessionEntity(
            id = 5L,
            startTimeEpochMs = 1_700_050_000_000L,
            endTimeEpochMs = 1_700_053_600_000L,
            startLevelPct = 80,
            endLevelPct = 72,
            peakWatts = 4.5,
            avgWatts = 2.1,
            maxTempCelsius = 31.2,
            accumulatedWh = 1.6,
            plugSourceName = "UNPLUGGED",
            sampleCount = 0,
            isActive = false,
            sessionType = "DISCHARGE",
            accumulatedMah = 410.5,
            deepSleepRatio = 0.84,
        )
        val json = SessionCsvFormatter.formatFullJsonArchive(
            sessions = listOf(discharge),
            samplesBySession = emptyMap(),
            exportedAtEpochMs = 1_700_060_000_000L,
        )
        val decoded = SessionCsvFormatter.parseFullJsonArchive(json)
        assertEquals(2, decoded.schemaVersion)
        val restored = decoded.sessions.single()
        assertEquals("DISCHARGE", restored.sessionType)
        assertEquals(410.5, restored.accumulatedMah, 0.01)
        assertEquals(0.84, restored.deepSleepRatio!!, 0.001)
    }

    @Test
    fun parseFullJsonArchive_ignoresUnknownFieldsForForwardCompatibility() {
        val rawJson = """
            {
              "schemaVersion": 1,
              "exportedAtIso": "2026-12-14T12:00:00Z",
              "sessionCount": 1,
              "futureField": "ignored",
              "sessions": [
                {
                  "id": 99,
                  "startTimeEpochMs": 1700000000000,
                  "startTimeIso": "2023-11-14T22:13:20Z",
                  "endTimeEpochMs": 1700000600000,
                  "endTimeIso": "2023-11-14T22:23:20Z",
                  "startLevelPct": 20,
                  "endLevelPct": 60,
                  "peakWatts": 65.0,
                  "avgWatts": 48.0,
                  "maxTempCelsius": 37.5,
                  "accumulatedWh": 9.8,
                  "plugSource": "AC",
                  "sampleCount": 1,
                  "isActive": false,
                  "chargerTag": "Tecno 70W",
                  "samples": [
                    {
                      "timestampEpochMs": 1700000000000,
                      "watts": 65.0,
                      "voltageVolts": 4.2,
                      "currentMa": 7738.0,
                      "tempCelsius": 36.0,
                      "levelPct": 20
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = SessionCsvFormatter.parseFullJsonArchive(rawJson)
        assertEquals(1, parsed.sessions.size)
        assertEquals("Tecno 70W", parsed.sessions.first().chargerTag)
        assertEquals(1, parsed.sessions.first().samples.size)
    }
}
