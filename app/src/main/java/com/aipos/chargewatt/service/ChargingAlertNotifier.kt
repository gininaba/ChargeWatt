package com.aipos.chargewatt.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aipos.chargewatt.MainActivity
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.TemperatureUnit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface SpeedAlertNotifier {
    fun notify(
        alert: ChargingSpeedAlert,
        temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
        highPrioritySafety: Boolean = false,
        automationBroadcastEnabled: Boolean = false,
        levelPercent: Int = 0,
        watts: Double = 0.0,
        tempCelsius: Double = 0.0,
    )
}

@Singleton
class AndroidSpeedAlertNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SpeedAlertNotifier {

    override fun notify(
        alert: ChargingSpeedAlert,
        temperatureUnit: TemperatureUnit,
        highPrioritySafety: Boolean,
        automationBroadcastEnabled: Boolean,
        levelPercent: Int,
        watts: Double,
        tempCelsius: Double,
    ) {
        if (automationBroadcastEnabled) {
            sendAutomationBroadcast(
                alert = alert,
                levelPercent = levelPercent,
                watts = watts,
                tempCelsius = tempCelsius,
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = context.getSystemService(NotificationManager::class.java)
        ensureChannels(manager)

        val isSafetyAlert = alert is ChargingSpeedAlert.ChargeLimitReached ||
            alert is ChargingSpeedAlert.HighTemperatureWarning
        val channelId = if (isSafetyAlert && highPrioritySafety) CHANNEL_ID_SAFETY else CHANNEL_ID
        val priority = if (isSafetyAlert && highPrioritySafety) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val (notificationId, title, body) = when (alert) {
            is ChargingSpeedAlert.SlowCharging -> Triple(
                NOTIF_ID_SLOW_CHARGE,
                context.getString(R.string.alert_slow_charge_title),
                context.getString(
                    R.string.alert_slow_charge_body,
                    alert.currentWatts,
                    alert.thresholdWatts,
                ),
            )
            is ChargingSpeedAlert.TargetSpeedReached -> Triple(
                NOTIF_ID_TARGET_SPEED,
                context.getString(R.string.alert_target_speed_title),
                context.getString(
                    R.string.alert_target_speed_body,
                    alert.currentWatts,
                    alert.targetWatts,
                ),
            )
            is ChargingSpeedAlert.PowerDropDetected -> Triple(
                NOTIF_ID_POWER_DROP,
                context.getString(R.string.alert_power_drop_title),
                context.getString(
                    R.string.alert_power_drop_body,
                    alert.currentWatts,
                    alert.peakWatts,
                ),
            )
            is ChargingSpeedAlert.ChargeLimitReached -> Triple(
                NOTIF_ID_CHARGE_LIMIT,
                context.getString(R.string.alert_charge_limit_title),
                context.getString(
                    R.string.alert_charge_limit_body,
                    alert.currentLevelPct,
                    alert.targetLevelPct,
                ),
            )
            is ChargingSpeedAlert.HighTemperatureWarning -> Triple(
                NOTIF_ID_HIGH_TEMP,
                context.getString(R.string.alert_high_temp_title),
                context.getString(
                    R.string.alert_high_temp_body,
                    PowerCalculator.formatTemperatureWithUnit(alert.tempCelsius, temperatureUnit),
                ),
            )
        }

        val openAppIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setPriority(priority)
            .build()

        manager.notify(notificationId, notification)
    }

    private fun sendAutomationBroadcast(
        alert: ChargingSpeedAlert,
        levelPercent: Int,
        watts: Double,
        tempCelsius: Double,
    ) {
        val alertType = when (alert) {
            is ChargingSpeedAlert.HighTemperatureWarning -> "HIGH_TEMP"
            is ChargingSpeedAlert.ChargeLimitReached -> "CHARGE_LIMIT"
            is ChargingSpeedAlert.SlowCharging -> "SLOW_CHARGE"
            is ChargingSpeedAlert.TargetSpeedReached -> "TARGET_SPEED"
            is ChargingSpeedAlert.PowerDropDetected -> "POWER_DROP"
        }
        val intent = Intent(ACTION_ALERT_TRIGGERED).apply {
            putExtra(EXTRA_ALERT_TYPE, alertType)
            putExtra(EXTRA_TEMP_CELSIUS, tempCelsius)
            putExtra(EXTRA_SOC_PCT, levelPercent)
            putExtra(EXTRA_WATTS, watts)
            putExtra(EXTRA_TIMESTAMP_MS, alert.timestampEpochMs)
        }
        runCatching { context.sendBroadcast(intent) }
    }

    private fun ensureChannels(manager: NotificationManager) {
        val speedChannel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alert_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.alert_channel_desc)
        }
        val safetyChannel = NotificationChannel(
            CHANNEL_ID_SAFETY,
            context.getString(R.string.alert_safety_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.alert_safety_channel_desc)
            enableVibration(true)
        }
        manager.createNotificationChannel(speedChannel)
        manager.createNotificationChannel(safetyChannel)
    }

    companion object {
        const val ACTION_ALERT_TRIGGERED = "com.aipos.chargewatt.ACTION_ALERT_TRIGGERED"
        const val EXTRA_ALERT_TYPE = "alert_type"
        const val EXTRA_TEMP_CELSIUS = "temp_c"
        const val EXTRA_SOC_PCT = "soc_pct"
        const val EXTRA_WATTS = "watts"
        const val EXTRA_TIMESTAMP_MS = "timestamp_ms"

        private const val CHANNEL_ID = "charging_speed_alerts"
        private const val CHANNEL_ID_SAFETY = "charging_safety_alerts"
        private const val NOTIF_ID_SLOW_CHARGE = 4301
        private const val NOTIF_ID_TARGET_SPEED = 4302
        private const val NOTIF_ID_POWER_DROP = 4303
        private const val NOTIF_ID_CHARGE_LIMIT = 4304
        private const val NOTIF_ID_HIGH_TEMP = 4305
    }
}

