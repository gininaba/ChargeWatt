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
    )
}

@Singleton
class AndroidSpeedAlertNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SpeedAlertNotifier {

    override fun notify(
        alert: ChargingSpeedAlert,
        temperatureUnit: TemperatureUnit,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val manager = context.getSystemService(NotificationManager::class.java)
        ensureChannel(manager)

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

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        manager.notify(notificationId, notification)
    }

    private fun ensureChannel(manager: NotificationManager) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alert_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.alert_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "charging_speed_alerts"
        const val NOTIF_ID_SLOW_CHARGE = 4301
        const val NOTIF_ID_TARGET_SPEED = 4302
        const val NOTIF_ID_POWER_DROP = 4303
        const val NOTIF_ID_CHARGE_LIMIT = 4304
        const val NOTIF_ID_HIGH_TEMP = 4305
    }
}

