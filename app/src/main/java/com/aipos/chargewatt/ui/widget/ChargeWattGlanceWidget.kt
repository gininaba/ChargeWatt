package com.aipos.chargewatt.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.aipos.chargewatt.MainActivity
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.UserPreferences
import com.aipos.chargewatt.service.ChargingSessionService
import com.aipos.chargewatt.ui.theme.ChargeWattDarkColorScheme
import com.aipos.chargewatt.ui.theme.ChargeWattLightColorScheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ChargeWattWidgetEntryPoint {
    fun meterRepository(): MeterRepository
    fun preferencesRepository(): PreferencesRepository
}

private val StaticWidgetColorProviders = ColorProviders(
    light = ChargeWattLightColorScheme,
    dark = ChargeWattDarkColorScheme,
)

internal data class WidgetTelemetrySnapshot(
    val watts: Double,
    val levelPercent: Int,
    val tempCelsius: Double,
    val isCharging: Boolean,
    val isFull: Boolean,
    val isPluggedIn: Boolean,
    val isRecording: Boolean,
    val temperatureUnit: TemperatureUnit,
    val useDynamicColor: Boolean,
)

class ChargeWattGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialSnapshot = withContext(Dispatchers.IO) {
            readWidgetSnapshot(context)
        }
        latestSnapshot.value = initialSnapshot

        provideContent {
            val current by latestSnapshot.collectAsState()
            val snapshot = current ?: initialSnapshot
            if (snapshot.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                GlanceTheme {
                    ChargeWattWidgetContent(snapshot = snapshot)
                }
            } else {
                GlanceTheme(colors = StaticWidgetColorProviders) {
                    ChargeWattWidgetContent(snapshot = snapshot)
                }
            }
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable,
    ) {
        Log.e("ChargeWattWidget", "Glance composition error for widget $appWidgetId", throwable)
        val fallbackViews = RemoteViews(context.packageName, R.layout.widget_error_fallback)
        val openAppIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fallbackViews.setOnClickPendingIntent(R.id.widget_error_root, openAppIntent)
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallbackViews)
    }

    companion object {
        private const val LIVE_SNAPSHOT_MAX_AGE_MS = 10_000L
        private val latestSnapshot = MutableStateFlow<WidgetTelemetrySnapshot?>(null)

        private suspend fun readWidgetSnapshot(
            context: Context,
            forceHardwareRead: Boolean = false,
            overrideIsRecording: Boolean? = null,
        ): WidgetTelemetrySnapshot {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext,
                ChargeWattWidgetEntryPoint::class.java,
            )
            val prefs = runCatching { entryPoint.preferencesRepository().preferences.first() }
                .getOrDefault(UserPreferences())
            val meterRepository = entryPoint.meterRepository()
            val isRecordingNow = overrideIsRecording ?: meterRepository.isRecordingNow
            val live = meterRepository.liveTelemetry.value
            val nowMs = System.currentTimeMillis()
            val hasFreshLiveSample = live.timestampEpochMs > 0L &&
                (nowMs - live.timestampEpochMs) in 0L..LIVE_SNAPSHOT_MAX_AGE_MS
            val useLive = !forceHardwareRead && hasFreshLiveSample

            if (useLive) {
                return WidgetTelemetrySnapshot(
                    watts = live.smoothedWatts,
                    levelPercent = live.levelPercent,
                    tempCelsius = live.tempCelsius,
                    isCharging = live.isCharging,
                    isFull = live.isFull,
                    isPluggedIn = live.plugSource != PlugSource.UNPLUGGED,
                    isRecording = isRecordingNow,
                    temperatureUnit = prefs.temperatureUnit,
                    useDynamicColor = prefs.useDynamicColor,
                )
            }

            val batteryIntent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            )
            val batteryManager = context.getSystemService(BatteryManager::class.java)
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val percent = if (level >= 0) ((level * 100) / scale).coerceIn(0, 100) else 0
            val status = batteryIntent?.getIntExtra(
                BatteryManager.EXTRA_STATUS,
                BatteryManager.BATTERY_STATUS_UNKNOWN,
            ) ?: BatteryManager.BATTERY_STATUS_UNKNOWN
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
            val isFull = status == BatteryManager.BATTERY_STATUS_FULL
            val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val isPluggedIn = plugged != 0
            val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
            val voltageVolts = if (voltageMv > 100) voltageMv / 1000.0 else voltageMv.toDouble()
            val tempCelsius = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
            val rawCurrent = runCatching {
                batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0L
            }.getOrDefault(0L)

            val currentMa = PowerCalculator.normalizeCurrentMa(
                rawCurrent = rawCurrent,
                isCharging = isCharging,
                isFull = isFull,
                unitMode = prefs.currentUnitMode,
                invertPolarity = prefs.invertPolarity,
                autoMicroampLatch = PowerCalculator.isMicroampReading(rawCurrent, isFull),
                autoInvertedPolarityLatch = if (prefs.invertPolarity) false else (prefs.detectedInvertedPolarity ?: false),
            )
            val watts = PowerCalculator.computeWatts(
                voltageVolts = voltageVolts,
                currentMa = currentMa,
                cellMultiplier = prefs.cellMultiplier,
            )

            return WidgetTelemetrySnapshot(
                watts = watts,
                levelPercent = percent,
                tempCelsius = tempCelsius,
                isCharging = isCharging,
                isFull = isFull,
                isPluggedIn = isPluggedIn,
                isRecording = isRecordingNow,
                temperatureUnit = prefs.temperatureUnit,
                useDynamicColor = prefs.useDynamicColor,
            )
        }

        suspend fun requestUpdate(
            context: Context,
            forceHardwareRead: Boolean = false,
            overrideIsRecording: Boolean? = null,
        ) {
            try {
                val appContext = context.applicationContext
                val fresh = withContext(Dispatchers.IO) {
                    readWidgetSnapshot(
                        context = appContext,
                        forceHardwareRead = forceHardwareRead,
                        overrideIsRecording = overrideIsRecording,
                    )
                }
                latestSnapshot.value = fresh
                ChargeWattGlanceWidget().updateAll(appContext)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.w("ChargeWattWidget", "Glance requestUpdate failed", t)
            }
        }
    }
}

@Composable
private fun ChargeWattWidgetContent(snapshot: WidgetTelemetrySnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isExpanded = size.width >= 220.dp

    val wattsText = String.format(Locale.US, "%.1f W", snapshot.watts)
    val tempText = PowerCalculator.formatTemperatureWithUnit(snapshot.tempCelsius, snapshot.temperatureUnit)
    val statusText = when {
        snapshot.isRecording -> context.getString(R.string.widget_recording)
        snapshot.isFull -> context.getString(R.string.widget_full)
        snapshot.isCharging -> context.getString(R.string.widget_charging)
        snapshot.isPluggedIn -> context.getString(R.string.widget_plugged_idle)
        else -> context.getString(R.string.widget_on_battery)
    }

    val accentColor = when {
        snapshot.isRecording -> GlanceTheme.colors.error
        snapshot.isCharging || snapshot.isPluggedIn -> GlanceTheme.colors.primary
        else -> GlanceTheme.colors.onSurfaceVariant
    }

    val buttonContainer = if (snapshot.isRecording) {
        GlanceTheme.colors.errorContainer
    } else {
        GlanceTheme.colors.primaryContainer
    }
    val buttonContent = if (snapshot.isRecording) {
        GlanceTheme.colors.onErrorContainer
    } else {
        GlanceTheme.colors.onPrimaryContainer
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .cornerRadius(24.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!isExpanded) {
            // Compact 2x1 / 3x1 layout
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = wattsText,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = "${snapshot.levelPercent}% • $statusText",
                        style = TextStyle(
                            color = accentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }

                Spacer(modifier = GlanceModifier.width(8.dp))

                Box(
                    modifier = GlanceModifier
                        .size(40.dp)
                        .background(buttonContainer)
                        .cornerRadius(20.dp)
                        .clickable(actionRunCallback<ToggleRecordingWidgetAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(
                            if (snapshot.isRecording) R.drawable.ic_stop else R.drawable.ic_bolt,
                        ),
                        contentDescription = context.getString(
                            if (snapshot.isRecording) R.string.widget_action_stop else R.string.widget_action_record,
                        ),
                        modifier = GlanceModifier.size(20.dp),
                        colorFilter = ColorFilter.tint(buttonContent),
                    )
                }
            }
        } else {
            // Expanded 4x1 / 4x2 layout
            Column(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_bolt),
                        contentDescription = null,
                        modifier = GlanceModifier.size(16.dp),
                        colorFilter = ColorFilter.tint(accentColor),
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = "$statusText • ${snapshot.levelPercent}% • $tempText",
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                    Box(
                        modifier = GlanceModifier
                            .size(28.dp)
                            .background(GlanceTheme.colors.secondaryContainer)
                            .cornerRadius(14.dp)
                            .clickable(actionRunCallback<RefreshWidgetAction>()),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_restart_alt),
                            contentDescription = context.getString(R.string.widget_action_refresh),
                            modifier = GlanceModifier.size(16.dp),
                            colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.height(6.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = wattsText,
                        modifier = GlanceModifier.defaultWeight(),
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )

                    Spacer(modifier = GlanceModifier.width(8.dp))

                    Row(
                        modifier = GlanceModifier
                            .background(buttonContainer)
                            .cornerRadius(18.dp)
                            .clickable(actionRunCallback<ToggleRecordingWidgetAction>())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (snapshot.isRecording) R.drawable.ic_stop else R.drawable.ic_bolt,
                            ),
                            contentDescription = null,
                            modifier = GlanceModifier.size(16.dp),
                            colorFilter = ColorFilter.tint(buttonContent),
                        )
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Text(
                            text = context.getString(
                                if (snapshot.isRecording) R.string.widget_action_stop else R.string.widget_action_record,
                            ),
                            style = TextStyle(
                                color = buttonContent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

class ToggleRecordingWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            ChargeWattWidgetEntryPoint::class.java,
        )
        val meterRepository = entryPoint.meterRepository()
        if (meterRepository.isRecordingNow) {
            ChargingSessionService.stop(context)
            meterRepository.stopRecording()
            ChargeWattGlanceWidget.requestUpdate(
                context = context,
                forceHardwareRead = true,
                overrideIsRecording = false,
            )
        } else {
            val started = runCatching {
                ChargingSessionService.start(context)
            }.isSuccess
            if (!started) {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_AUTO_START_RECORDING, true)
                }
                runCatching { context.startActivity(launchIntent) }
            }
            ChargeWattGlanceWidget.requestUpdate(
                context = context,
                overrideIsRecording = if (started) true else null,
            )
        }
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        ChargeWattGlanceWidget.requestUpdate(context, forceHardwareRead = true)
    }
}

class ChargeWattWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ChargeWattGlanceWidget()
}
