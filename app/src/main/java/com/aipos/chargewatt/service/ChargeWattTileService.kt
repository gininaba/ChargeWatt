package com.aipos.chargewatt.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.service.quicksettings.PendingIntentActivityWrapper
import androidx.core.service.quicksettings.TileServiceCompat
import com.aipos.chargewatt.MainActivity
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Android Quick Settings Tile displaying live charging wattage while the Quick Settings shade
 * is expanded (powered by WhileSubscribed(5_000L) so background overhead stays zero) and
 * providing one-tap start/stop toggling for ChargingSessionService.
 */
@AndroidEntryPoint
class ChargeWattTileService : TileService() {

    @Inject
    lateinit var meterRepository: MeterRepository

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTile(meterRepository.liveTelemetry.value)
        collectJob?.cancel()
        collectJob = tileScope.launch {
            meterRepository.liveTelemetry.collect { snapshot ->
                updateTile(snapshot)
            }
        }
    }

    override fun onStopListening() {
        collectJob?.cancel()
        collectJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val isRecording = meterRepository.liveTelemetry.value.isRecording
        if (isRecording) {
            ChargingSessionService.stop(applicationContext)
        } else {
            val started = runCatching {
                ChargingSessionService.start(applicationContext)
            }.isSuccess
            if (!started) {
                openAppFromTile()
            }
        }
    }

    override fun onDestroy() {
        collectJob?.cancel()
        tileScope.cancel()
        super.onDestroy()
    }

    private fun updateTile(snapshot: LiveTelemetrySnapshot) {
        val tile = qsTile ?: return
        tile.state = if (snapshot.isRecording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.label = if (snapshot.isRecording) {
                getString(R.string.tile_label_recording)
            } else {
                getString(R.string.tile_name)
            }
            tile.subtitle = when {
                snapshot.isRecording -> getString(R.string.tile_subtitle_recording, snapshot.smoothedWatts)
                snapshot.isCharging || snapshot.isFull || snapshot.plugSource != PlugSource.UNPLUGGED -> getString(
                    R.string.tile_subtitle_charging,
                    snapshot.smoothedWatts,
                    snapshot.levelPercent,
                )
                else -> getString(
                    R.string.tile_subtitle_discharging,
                    snapshot.smoothedWatts,
                    snapshot.levelPercent,
                )
            }
        } else {
            tile.label = if (snapshot.isRecording) {
                getString(R.string.tile_label_recording_with_watts, snapshot.smoothedWatts)
            } else {
                getString(R.string.tile_label_with_watts, snapshot.smoothedWatts)
            }
        }

        tile.updateTile()
    }

    private fun openAppFromTile() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val wrapper = PendingIntentActivityWrapper(
            this,
            REQUEST_CODE_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT,
            false,
        )
        TileServiceCompat.startActivityAndCollapse(this, wrapper)
    }

    companion object {
        private const val REQUEST_CODE_OPEN_APP = 4401

        fun requestSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, ChargeWattTileService::class.java),
                )
            }
        }
    }
}
