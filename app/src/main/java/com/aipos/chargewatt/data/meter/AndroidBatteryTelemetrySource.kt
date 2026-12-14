package com.aipos.chargewatt.data.meter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.RawBatteryReading
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidBatteryTelemetrySource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val batteryManager: BatteryManager,
) : BatteryTelemetrySource {

    private var cachedVbusPath: String? = null
    private var vbusProbed: Boolean = false

    override fun observeReadings(samplingIntervalMs: Long): Flow<RawBatteryReading> = callbackFlow {
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val latestIntent = AtomicReference<Intent?>(
            context.registerReceiver(null, batteryFilter)
        )

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        latestIntent.set(intent)
                        trySend(buildReading(intent))
                    }
                    Intent.ACTION_POWER_CONNECTED -> {
                        val fresh = context.registerReceiver(null, batteryFilter) ?: latestIntent.get()
                        if (fresh != null) {
                            latestIntent.set(fresh)
                            trySend(buildReading(fresh))
                        }
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        val fresh = context.registerReceiver(null, batteryFilter) ?: latestIntent.get()
                        if (fresh != null) {
                            latestIntent.set(fresh)
                            trySend(buildReading(fresh, forceUnplugged = true))
                        }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        latestIntent.get()?.let { trySend(buildReading(it)) }

        val safeInterval = samplingIntervalMs.coerceIn(250L, 5_000L)
        val tickerJob = launch {
            while (currentCoroutineContext().isActive) {
                delay(safeInterval)
                // Always query the live sticky broadcast so screen-off / background broadcast
                // throttling can never leave latestIntent stuck on a stale charging state.
                val snapshotIntent = context.registerReceiver(null, batteryFilter) ?: latestIntent.get()
                if (snapshotIntent != null) {
                    latestIntent.set(snapshotIntent)
                    trySend(buildReading(snapshotIntent))
                }
            }
        }

        awaitClose {
            tickerJob.cancel()
            runCatching { context.unregisterReceiver(receiver) }
        }
    }.flowOn(Dispatchers.IO)

    private fun buildReading(
        intent: Intent,
        forceUnplugged: Boolean = false,
    ): RawBatteryReading {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = if (level >= 0) ((level * 100) / scale).coerceIn(0, 100) else 0

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val isCharging = !forceUnplugged && status == BatteryManager.BATTERY_STATUS_CHARGING
        val isFull = !forceUnplugged && status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = if (forceUnplugged) 0 else intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val plugSource = when {
            plugged and BatteryManager.BATTERY_PLUGGED_AC != 0 -> PlugSource.AC
            plugged and BatteryManager.BATTERY_PLUGGED_USB != 0 -> PlugSource.USB
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> PlugSource.WIRELESS
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                plugged and BatteryManager.BATTERY_PLUGGED_DOCK != 0 -> PlugSource.DOCK
            else -> PlugSource.UNPLUGGED
        }

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val batteryVoltageVolts = if (voltageMv > 100) voltageMv / 1000.0 else voltageMv.toDouble()

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val tempCelsius = tempTenths / 10.0

        val healthCode = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val technology = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty()

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1).takeIf { it >= 0 }
        } else {
            null
        }

        val rawCurrent = runCatching {
            batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrDefault(0L)

        val chargeCounterUah = runCatching {
            batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
                .takeIf { it > 0L && it != Long.MIN_VALUE }
        }.getOrNull()

        val osChargeTimeMs = if (isCharging) {
            runCatching {
                batteryManager.computeChargeTimeRemaining().takeIf { it > 0L }
            }.getOrNull()
        } else {
            null
        }

        val usbVbusVolts = if (plugSource == PlugSource.AC || plugSource == PlugSource.USB) {
            readOptionalUsbVbusVolts()
        } else {
            null
        }

        return RawBatteryReading(
            timestampEpochMs = System.currentTimeMillis(),
            levelPercent = percent,
            isCharging = isCharging,
            isFull = isFull,
            plugSource = plugSource,
            batteryVoltageVolts = batteryVoltageVolts,
            usbVoltageVolts = usbVbusVolts,
            rawCurrentProperty = rawCurrent,
            tempCelsius = tempCelsius,
            healthCode = healthCode,
            technology = technology,
            cycleCount = cycleCount,
            chargeCounterUah = chargeCounterUah,
            osChargeTimeRemainingMs = osChargeTimeMs,
        )
    }

    /**
     * Reads public USB bus voltage only if kernel SELinux policy explicitly allows world read.
     * Never attempts root or undocumented hooks; returns null cleanly on standard restricted kernels.
     */
    private fun readOptionalUsbVbusVolts(): Double? {
        if (!vbusProbed) {
            vbusProbed = true
            val candidates = listOf(
                "/sys/class/power_supply/usb/voltage_now",
                "/sys/class/power_supply/usb_pd/voltage_now",
            )
            cachedVbusPath = candidates.firstOrNull { path ->
                runCatching {
                    val file = File(path)
                    file.exists() && file.canRead() && file.readText().trim().toLongOrNull() != null
                }.getOrDefault(false)
            }
        }
        val path = cachedVbusPath ?: return null
        return runCatching {
            val raw = File(path).readText().trim().toLongOrNull() ?: return null
            val volts = when {
                raw > 100_000L -> raw / 1_000_000.0
                raw > 1_000L -> raw / 1_000.0
                else -> raw.toDouble()
            }
            volts.takeIf { it in 4.0..28.0 }
        }.getOrNull()
    }
}

