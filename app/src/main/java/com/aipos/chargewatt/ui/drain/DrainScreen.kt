package com.aipos.chargewatt.ui.drain

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.model.AppDrainEntry
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.service.ChargingSessionService
import com.aipos.chargewatt.ui.meter.components.rememberSignedMa
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DrainRoute(
    snackbarHostState: SnackbarHostState,
    isWideScreen: Boolean,
    modifier: Modifier = Modifier,
    viewModel: DrainViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        ChargingSessionService.start(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onEvent(DrainEvent.RefreshUsageAccessAndApps)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DrainEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(
                        message = resources.getString(effect.messageRes),
                        duration = SnackbarDuration.Short,
                    )
                }
                DrainEffect.StartRecordingService -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        ChargingSessionService.start(context)
                    }
                }
                DrainEffect.StopRecordingService -> {
                    ChargingSessionService.stop(context)
                }
                is DrainEffect.OpenAppInfo -> {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", effect.packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }
            }
        }
    }

    DrainScreen(
        state = state,
        isWideScreen = isWideScreen,
        onEvent = viewModel::onEvent,
        onGrantUsageAccess = {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrainScreen(
    state: DrainUiState,
    isWideScreen: Boolean,
    onEvent: (DrainEvent) -> Unit,
    onGrantUsageAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val mono = ChargeWattThemeExtras.monoTypography
    val telemetry = state.telemetry
    val deepSleep = state.deepSleep

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.drain_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
            },
            actions = {
                IconButton(onClick = { onEvent(DrainEvent.RefreshUsageAccessAndApps) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restart_alt),
                        contentDescription = stringResource(R.string.drain_refresh_desc),
                        tint = colorScheme.onSurfaceVariant,
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .let { if (isWideScreen) it.navigationBarsPadding() else it },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Deep-Sleep & Discharge Monitor Card
            item(key = "deep_sleep_card") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.drain_deep_sleep_section),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = if (deepSleep.isSinceBootFallback) {
                                        stringResource(R.string.drain_marker_fallback_hint)
                                    } else {
                                        stringResource(
                                            R.string.drain_window_total_format,
                                            formatCompactDuration(deepSleep.totalElapsedMs),
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { onEvent(DrainEvent.ResetMarker) }) {
                                Text(text = stringResource(R.string.drain_reset_marker))
                            }
                        }

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            DrainWindowMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = state.windowMode == mode,
                                    onClick = { onEvent(DrainEvent.SelectWindowMode(mode)) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = DrainWindowMode.entries.size,
                                    ),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (mode == DrainWindowMode.SINCE_MARKER) {
                                                R.string.drain_mode_since_marker
                                            } else {
                                                R.string.drain_mode_since_boot
                                            }
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // Stacked Deep Sleep vs. Awake bar
                        val sleepWeight = (deepSleep.deepSleepPercent / 100.0).toFloat().coerceIn(0f, 1f)
                        val awakeWeight = (1f - sleepWeight).coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(colorScheme.surfaceContainerHighest),
                        ) {
                            if (sleepWeight > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .weight(sleepWeight)
                                        .fillMaxHeight()
                                        .background(extendedColors.success),
                                )
                            }
                            if (awakeWeight > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .weight(awakeWeight)
                                        .fillMaxHeight()
                                        .background(colorScheme.tertiary),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(extendedColors.success),
                                    )
                                    Text(
                                        text = stringResource(R.string.drain_deep_sleep_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.1f%% • %s",
                                        deepSleep.deepSleepPercent,
                                        formatCompactDuration(deepSleep.deepSleepMs),
                                    ),
                                    style = mono.telemetryMedium,
                                    color = colorScheme.onSurface,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.tertiary),
                                    )
                                    Text(
                                        text = stringResource(R.string.drain_awake_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.1f%% • %s",
                                        deepSleep.awakePercent,
                                        formatCompactDuration(deepSleep.awakeMs),
                                    ),
                                    style = mono.telemetryMedium,
                                    color = colorScheme.onSurface,
                                )
                            }
                        }

                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        // Live Load & Average Drain Rate Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.drain_live_load_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onSurfaceVariant,
                                )
                                if (telemetry.plugSource == PlugSource.UNPLUGGED && !telemetry.isCharging) {
                                    Text(
                                        text = String.format(Locale.US, "-%.1f W", telemetry.smoothedWatts),
                                        style = mono.telemetryMedium,
                                        color = colorScheme.primary,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = "${rememberSignedMa(telemetry.currentMa)} mA",
                                        style = mono.telemetryLabel,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.drain_plugged_in_badge),
                                        style = mono.telemetryMedium,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.drain_avg_rate_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onSurfaceVariant,
                                )
                                if (deepSleep.drainRatePctPerHour != null) {
                                    Text(
                                        text = String.format(Locale.US, "-%.1f%%/h", deepSleep.drainRatePctPerHour),
                                        style = mono.telemetryMedium,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    if (deepSleep.drainRateMahPerHour != null) {
                                        Text(
                                            text = String.format(Locale.US, "%.0f mAh/h", deepSleep.drainRateMahPerHour),
                                            style = mono.telemetryLabel,
                                            color = colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                } else {
                                    Text(
                                        text = stringResource(R.string.meter_not_available),
                                        style = mono.telemetryMedium,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        // Record Discharge Session Button
                        val isRecordingDischarge = telemetry.isRecording &&
                            telemetry.activeSessionType == SessionType.DISCHARGE
                        val isRecordingOther = telemetry.isRecording && !isRecordingDischarge
                        Button(
                            onClick = { onEvent(DrainEvent.ToggleDrainRecording) },
                            enabled = !isRecordingOther,
                            colors = if (isRecordingDischarge) {
                                ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.error,
                                    contentColor = colorScheme.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = when {
                                    isRecordingDischarge -> stringResource(R.string.drain_stop_recording)
                                    isRecordingOther -> stringResource(R.string.drain_charging_recording_active)
                                    telemetry.plugSource != PlugSource.UNPLUGGED ->
                                        stringResource(R.string.action_record_session)
                                    else -> stringResource(R.string.drain_record_session)
                                },
                            )
                        }
                    }
                }
            }

            // 2. App Activity & Drain Inspector Header
            item(key = "apps_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.drain_apps_section),
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface,
                    )
                    if (state.hasUsageAccess) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = state.appWindowHours == 6,
                                onClick = { onEvent(DrainEvent.SelectAppWindowHours(6)) },
                                label = { Text(text = stringResource(R.string.drain_window_6h)) },
                            )
                            FilterChip(
                                selected = state.appWindowHours == 24,
                                onClick = { onEvent(DrainEvent.SelectAppWindowHours(24)) },
                                label = { Text(text = stringResource(R.string.drain_window_24h)) },
                            )
                        }
                    }
                }
            }

            if (!state.hasUsageAccess) {
                item(key = "usage_access_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.drain_usage_access_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.drain_usage_access_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                            FilledTonalButton(onClick = onGrantUsageAccess) {
                                Text(text = stringResource(R.string.drain_grant_usage_access))
                            }
                        }
                    }
                }
            } else if (state.isLoadingApps && state.appEntries.isEmpty()) {
                item(key = "apps_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            } else if (state.appEntries.isEmpty()) {
                item(key = "apps_empty") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.drain_apps_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(
                    items = state.appEntries,
                    key = { it.packageName },
                ) { entry ->
                    AppDrainRow(
                        entry = entry,
                        onStopClick = {
                            onEvent(DrainEvent.StopAndInspectApp(entry.packageName, entry.appLabel))
                        },
                    )
                }
            }

            item(key = "drain_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun AppDrainRow(
    entry: AppDrainEntry,
    onStopClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val context = LocalContext.current

    val iconBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = entry.packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager
                    .getApplicationIcon(entry.packageName)
                    .toBitmap(width = 96, height = 96)
                    .asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap!!,
                    contentDescription = null,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colorScheme.primaryContainer),
                ) {
                    Text(
                        text = entry.appLabel.take(1).uppercase(Locale.US),
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onPrimaryContainer,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.appLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.isUnrestrictedBackground) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = colorScheme.errorContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.drain_app_unrestricted_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(
                        R.string.drain_app_usage_summary,
                        formatCompactDuration(entry.foregroundTimeMs),
                        entry.shareOfActivePct.roundToInt(),
                    ),
                    style = mono.telemetryLabel,
                    color = colorScheme.onSurfaceVariant,
                )

                val shareFraction = (entry.shareOfActivePct / 100.0).toFloat().coerceIn(0.02f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colorScheme.surfaceContainerHighest),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(shareFraction)
                            .fillMaxHeight()
                            .background(colorScheme.primary),
                    )
                }
            }

            if (entry.isForceStopped) {
                Surface(
                    shape = CircleShape,
                    color = colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onStopClick),
                ) {
                    Text(
                        text = stringResource(R.string.drain_app_stopped_badge),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onStopClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.drain_app_stop_action),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

private fun formatCompactDuration(durationMs: Long): String {
    val totalSec = (durationMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours >= 24L -> {
            val days = hours / 24L
            val remHours = hours % 24L
            "${days}d ${remHours}h"
        }
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}
