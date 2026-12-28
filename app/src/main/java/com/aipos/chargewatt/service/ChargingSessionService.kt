package com.aipos.chargewatt.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.aipos.chargewatt.MainActivity
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.data.repository.RecordingEvent
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.ui.widget.ChargeWattGlanceWidget
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt

@AndroidEntryPoint
class ChargingSessionService : LifecycleService() {

    @Inject
    lateinit var meterRepository: MeterRepository

    private var telemetryJob: Job? = null
    private var eventJob: Job? = null
    private var lastNotificationUpdateMs: Long = 0L
    private var lastWidgetUpdateMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startRecordingInForeground()
            ACTION_STOP -> stopRecordingAndShutdown()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRecordingInForeground() {
        val initialNotification = buildNotification(meterRepository.liveTelemetry.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        if (telemetryJob == null) {
            lastNotificationUpdateMs = 0L
            lastWidgetUpdateMs = 0L
            telemetryJob = lifecycleScope.launch {
                withTimeoutOrNull(INITIAL_TELEMETRY_TIMEOUT_MS) {
                    meterRepository.liveTelemetry.first { it.timestampEpochMs > 0L }
                }
                meterRepository.startRecording()
                ChargeWattTileService.requestSync(this@ChargingSessionService)
                ChargeWattGlanceWidget.requestUpdate(this@ChargingSessionService)
                lastWidgetUpdateMs = System.currentTimeMillis()
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification(meterRepository.liveTelemetry.value))
                meterRepository.liveTelemetry.collect { snapshot ->
                    val now = System.currentTimeMillis()
                    if (now - lastNotificationUpdateMs >= NOTIFICATION_UPDATE_THROTTLE_MS) {
                        lastNotificationUpdateMs = now
                        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
                    }
                    if (now - lastWidgetUpdateMs >= WIDGET_UPDATE_THROTTLE_MS) {
                        lastWidgetUpdateMs = now
                        ChargeWattGlanceWidget.requestUpdate(this@ChargingSessionService)
                    }
                }
            }
        }

        if (eventJob == null) {
            eventJob = lifecycleScope.launch {
                meterRepository.recordingEvents.collect { event ->
                    when (event) {
                        RecordingEvent.AutoStoppedOnUnplug,
                        RecordingEvent.AutoStoppedOnPlugIn,
                        RecordingEvent.StoppedForDeletion,
                        RecordingEvent.DiscardedShortSession -> {
                            telemetryJob?.cancel()
                            telemetryJob = null
                            ChargeWattTileService.requestSync(this@ChargingSessionService)
                            ChargeWattGlanceWidget.requestUpdate(this@ChargingSessionService)
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                            eventJob = null
                            return@collect
                        }
                    }
                }
            }
        }
    }

    private fun stopRecordingAndShutdown() {
        telemetryJob?.cancel()
        telemetryJob = null
        eventJob?.cancel()
        eventJob = null
        lifecycleScope.launch {
            meterRepository.stopRecording()
            ChargeWattTileService.requestSync(this@ChargingSessionService)
            ChargeWattGlanceWidget.requestUpdate(
                context = this@ChargingSessionService,
                forceHardwareRead = true,
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        telemetryJob?.cancel()
        eventJob?.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(snapshot: LiveTelemetrySnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ChargingSessionService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val currentFormatted = formatSignedMa(snapshot.currentMa)
        val contentText = getString(
            R.string.notification_body_format,
            snapshot.smoothedWatts,
            currentFormatted,
            snapshot.levelPercent,
            snapshot.sessionEnergyWh,
        )

        val titleRes = if (snapshot.activeSessionType == SessionType.DISCHARGE) {
            R.string.notification_title_recording_discharge
        } else {
            R.string.notification_title_recording
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(getString(titleRes))
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                R.drawable.ic_stop,
                getString(R.string.notification_action_stop),
                stopIntent,
            )
            .build()
    }

    private fun formatSignedMa(currentMa: Double): String {
        val rounded = currentMa.roundToInt()
        return if (rounded >= 0) {
            String.format(Locale.US, "+%,d", rounded)
        } else {
            String.format(Locale.US, "%,d", rounded)
        }
    }

    companion object {
        private const val CHANNEL_ID = "charging_session_recording"
        private const val NOTIFICATION_ID = 4201
        private const val NOTIFICATION_UPDATE_THROTTLE_MS = 1_500L
        private const val WIDGET_UPDATE_THROTTLE_MS = 3_000L
        private const val INITIAL_TELEMETRY_TIMEOUT_MS = 2_000L
        const val ACTION_START = "com.aipos.chargewatt.action.START_RECORDING"
        const val ACTION_STOP = "com.aipos.chargewatt.action.STOP_RECORDING"

        fun start(context: Context) {
            val intent = Intent(context, ChargingSessionService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ChargingSessionService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.startService(intent)
            }.onFailure {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager?.cancel(NOTIFICATION_ID)
            }
        }
    }
}

