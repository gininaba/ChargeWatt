package com.aipos.chargewatt.data.meter

import com.aipos.chargewatt.domain.model.RawBatteryReading
import kotlinx.coroutines.flow.Flow

interface BatteryTelemetrySource {
    fun observeReadings(samplingIntervalMs: Long): Flow<RawBatteryReading>
}

