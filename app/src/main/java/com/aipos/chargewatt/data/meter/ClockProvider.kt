package com.aipos.chargewatt.data.meter

import android.os.SystemClock

interface ClockProvider {
    fun elapsedRealtimeMs(): Long
    fun uptimeMs(): Long
}

object AndroidClockProvider : ClockProvider {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
    override fun uptimeMs(): Long = SystemClock.uptimeMillis()
}

object NoOpClockProvider : ClockProvider {
    override fun elapsedRealtimeMs(): Long = 0L
    override fun uptimeMs(): Long = 0L
}
