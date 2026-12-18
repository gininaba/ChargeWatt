package com.aipos.chargewatt.data.repository

import com.aipos.chargewatt.data.local.ChargingSessionEntity
import com.aipos.chargewatt.data.local.TelemetrySampleEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.Locale

@Serializable
internal data class ArchivedSampleDto(
    val timestampEpochMs: Long,
    val watts: Double,
    val voltageVolts: Double,
    val currentMa: Double,
    val tempCelsius: Double,
    val levelPct: Int,
)

@Serializable
internal data class ArchivedSessionDto(
    val id: Long,
    val startTimeEpochMs: Long,
    val startTimeIso: String,
    val endTimeEpochMs: Long?,
    val endTimeIso: String?,
    val startLevelPct: Int,
    val endLevelPct: Int,
    val peakWatts: Double,
    val avgWatts: Double,
    val maxTempCelsius: Double,
    val accumulatedWh: Double,
    val plugSource: String,
    val sampleCount: Int,
    val isActive: Boolean,
    val chargerTag: String? = null,
    val notes: String? = null,
    val sessionType: String = "CHARGING",
    val accumulatedMah: Double = 0.0,
    val deepSleepRatio: Double? = null,
    val samples: List<ArchivedSampleDto>,
)

@Serializable
internal data class ChargeWattArchiveDto(
    val schemaVersion: Int = 2,
    val exportedAtIso: String,
    val sessionCount: Int,
    val sessions: List<ArchivedSessionDto>,
)

internal object SessionCsvFormatter {

    const val HEADER = "timestamp_epoch_ms,elapsed_sec,watts,voltage_v,current_ma,temp_c,battery_pct,charger_tag,notes"
    const val SUMMARY_HEADER =
        "session_id,session_type,start_time_iso,end_time_iso,duration_sec,plug_source,charger_tag,start_pct,end_pct,peak_watts,avg_watts,energy_wh,charge_mah,deep_sleep_pct,max_temp_c,sample_count,notes"

    private val archiveJson = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseFullJsonArchive(jsonText: String): ChargeWattArchiveDto {
        return archiveJson.decodeFromString(ChargeWattArchiveDto.serializer(), jsonText)
    }

    fun format(
        session: ChargingSessionEntity,
        samples: List<TelemetrySampleEntity>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        val startMs = session.startTimeEpochMs
        val escapedTag = escapeCsvField(session.chargerTag.orEmpty())
        val escapedNotes = escapeCsvField(session.notes.orEmpty())
        for (sample in samples) {
            val elapsedSec = ((sample.timestampEpochMs - startMs).coerceAtLeast(0L)) / 1000L
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%d,%d,%.2f,%.3f,%.1f,%.1f,%d,%s,%s",
                    sample.timestampEpochMs,
                    elapsedSec,
                    sample.watts,
                    sample.voltageVolts,
                    sample.currentMa,
                    sample.tempCelsius,
                    sample.levelPct,
                    escapedTag,
                    escapedNotes,
                )
            )
        }
        return sb.toString()
    }

    fun formatAllSessionsSummary(
        sessions: List<ChargingSessionEntity>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(SUMMARY_HEADER)
        for (session in sessions) {
            val startIso = Instant.ofEpochMilli(session.startTimeEpochMs).toString()
            val endIso = session.endTimeEpochMs?.let { Instant.ofEpochMilli(it).toString() }.orEmpty()
            val durationSec = session.endTimeEpochMs
                ?.let { ((it - session.startTimeEpochMs).coerceAtLeast(0L)) / 1000L }
                ?: 0L
            val deepSleepPctStr = session.deepSleepRatio?.let {
                String.format(Locale.US, "%.1f", (it * 100.0).coerceIn(0.0, 100.0))
            }.orEmpty()
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%d,%s,%s,%s,%d,%s,%s,%d,%d,%.2f,%.2f,%.3f,%.1f,%s,%.1f,%d,%s",
                    session.id,
                    escapeCsvField(session.sessionType),
                    startIso,
                    endIso,
                    durationSec,
                    escapeCsvField(session.plugSourceName),
                    escapeCsvField(session.chargerTag.orEmpty()),
                    session.startLevelPct,
                    session.endLevelPct,
                    session.peakWatts,
                    session.avgWatts,
                    session.accumulatedWh,
                    session.accumulatedMah,
                    deepSleepPctStr,
                    session.maxTempCelsius,
                    session.sampleCount,
                    escapeCsvField(session.notes.orEmpty()),
                )
            )
        }
        return sb.toString()
    }

    fun formatFullJsonArchive(
        sessions: List<ChargingSessionEntity>,
        samplesBySession: Map<Long, List<TelemetrySampleEntity>>,
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val archivedSessions = sessions.map { session ->
            val sessionSamples = samplesBySession[session.id].orEmpty().map { sample ->
                ArchivedSampleDto(
                    timestampEpochMs = sample.timestampEpochMs,
                    watts = sample.watts,
                    voltageVolts = sample.voltageVolts,
                    currentMa = sample.currentMa,
                    tempCelsius = sample.tempCelsius,
                    levelPct = sample.levelPct,
                )
            }
            ArchivedSessionDto(
                id = session.id,
                startTimeEpochMs = session.startTimeEpochMs,
                startTimeIso = Instant.ofEpochMilli(session.startTimeEpochMs).toString(),
                endTimeEpochMs = session.endTimeEpochMs,
                endTimeIso = session.endTimeEpochMs?.let { Instant.ofEpochMilli(it).toString() },
                startLevelPct = session.startLevelPct,
                endLevelPct = session.endLevelPct,
                peakWatts = session.peakWatts,
                avgWatts = session.avgWatts,
                maxTempCelsius = session.maxTempCelsius,
                accumulatedWh = session.accumulatedWh,
                plugSource = session.plugSourceName,
                sampleCount = session.sampleCount,
                isActive = session.isActive,
                chargerTag = session.chargerTag,
                notes = session.notes,
                sessionType = session.sessionType,
                accumulatedMah = session.accumulatedMah,
                deepSleepRatio = session.deepSleepRatio,
                samples = sessionSamples,
            )
        }
        val archive = ChargeWattArchiveDto(
            exportedAtIso = Instant.ofEpochMilli(exportedAtEpochMs).toString(),
            sessionCount = archivedSessions.size,
            sessions = archivedSessions,
        )
        return archiveJson.encodeToString(ChargeWattArchiveDto.serializer(), archive)
    }

    internal fun escapeCsvField(raw: String): String {
        if (raw.isEmpty()) return ""
        val needsQuotes = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) {
            "\"${raw.replace("\"", "\"\"")}\""
        } else {
            raw
        }
    }
}
