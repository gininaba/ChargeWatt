package com.aipos.chargewatt.ui.meter

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.ChargingSpeedAlert
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.PlugSource
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import com.aipos.chargewatt.domain.model.VoltageOrigin
import com.aipos.chargewatt.service.ChargingSessionService
import com.aipos.chargewatt.service.FloatingMeterOverlayService
import com.aipos.chargewatt.ui.meter.components.AnalogWattageGauge
import com.aipos.chargewatt.ui.meter.components.CurrentDetailSheet
import com.aipos.chargewatt.ui.meter.components.ThermalDetailSheet
import com.aipos.chargewatt.ui.meter.components.rememberSignedMa
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MeterRoute(
    snackbarHostState: SnackbarHostState,
    isWideScreen: Boolean,
    modifier: Modifier = Modifier,
    viewModel: MeterViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isOverlayRunning by FloatingMeterOverlayService.isRunning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var pendingStartOverlay by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        ChargingSessionService.start(context)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (pendingStartOverlay) {
            pendingStartOverlay = false
            if (Settings.canDrawOverlays(context)) {
                FloatingMeterOverlayService.start(context)
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is MeterEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                MeterEffect.StartRecordingService -> {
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
                MeterEffect.StopRecordingService -> {
                    ChargingSessionService.stop(context)
                }
            }
        }
    }

    MeterScreen(
        state = state,
        isWideScreen = isWideScreen,
        isOverlayRunning = isOverlayRunning,
        onToggleOverlay = {
            if (isOverlayRunning) {
                FloatingMeterOverlayService.stop(context)
            } else if (Settings.canDrawOverlays(context)) {
                FloatingMeterOverlayService.start(context)
            } else {
                pendingStartOverlay = true
                scope.launch {
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.overlay_permission_prompt)
                    )
                }
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    "package:${context.packageName}".toUri(),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
            }
        },
        onEvent = viewModel::onEvent,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeterScreen(
    state: MeterUiState,
    isWideScreen: Boolean,
    isOverlayRunning: Boolean,
    onToggleOverlay: () -> Unit,
    onEvent: (MeterEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = state.telemetry
    val colorScheme = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_brand_mark),
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            actions = {
                IconButton(onClick = onToggleOverlay) {
                    Icon(
                        painter = painterResource(R.drawable.ic_pip_overlay),
                        contentDescription = stringResource(
                            if (isOverlayRunning) R.string.overlay_stop_desc else R.string.overlay_start_desc
                        ),
                        tint = if (isOverlayRunning) colorScheme.primary else colorScheme.onSurfaceVariant,
                    )
                }
                MeterStatusPill(
                    telemetry = telemetry,
                    modifier = Modifier.padding(end = 12.dp),
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        val contentModifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .let { if (isWideScreen) it.navigationBarsPadding() else it }

        if (isWideScreen) {
            Row(
                modifier = contentModifier
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.08f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    GalvanometerStage(
                        telemetry = telemetry,
                        selectedScale = state.selectedScale,
                        onSelectScale = { onEvent(MeterEvent.SelectScale(it)) },
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AnimatedVisibility(visible = state.activeSpeedAlert != null) {
                        state.activeSpeedAlert?.let { alert ->
                            SpeedAlertBanner(
                                alert = alert,
                                temperatureUnit = state.temperatureUnit,
                                onDismiss = { onEvent(MeterEvent.DismissSpeedAlert) },
                            )
                        }
                    }

                    UnifiedTelemetryLedger(
                        telemetry = telemetry,
                        temperatureUnit = state.temperatureUnit,
                        onOpenCurrent = { onEvent(MeterEvent.OpenCurrentSheet) },
                        onOpenThermal = { onEvent(MeterEvent.OpenThermalSheet) },
                    )

                    SessionActionRow(
                        isRecording = telemetry.isRecording,
                        onToggleRecording = { onEvent(MeterEvent.ToggleRecording) },
                        onResetPeak = { onEvent(MeterEvent.ResetPeak) },
                    )
                }
            }
        } else {
            Column(
                modifier = contentModifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AnimatedVisibility(visible = state.activeSpeedAlert != null) {
                    state.activeSpeedAlert?.let { alert ->
                        SpeedAlertBanner(
                            alert = alert,
                            temperatureUnit = state.temperatureUnit,
                            onDismiss = { onEvent(MeterEvent.DismissSpeedAlert) },
                        )
                    }
                }

                GalvanometerStage(
                    telemetry = telemetry,
                    selectedScale = state.selectedScale,
                    onSelectScale = { onEvent(MeterEvent.SelectScale(it)) },
                )

                UnifiedTelemetryLedger(
                    telemetry = telemetry,
                    temperatureUnit = state.temperatureUnit,
                    onOpenCurrent = { onEvent(MeterEvent.OpenCurrentSheet) },
                    onOpenThermal = { onEvent(MeterEvent.OpenThermalSheet) },
                )

                SessionActionRow(
                    isRecording = telemetry.isRecording,
                    onToggleRecording = { onEvent(MeterEvent.ToggleRecording) },
                    onResetPeak = { onEvent(MeterEvent.ResetPeak) },
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    when (state.activeSheet) {
        ActiveMeterSheet.CURRENT -> {
            CurrentDetailSheet(
                liveCurrentMa = telemetry.currentMa,
                minCurrentMa = telemetry.minSessionCurrentMa,
                avgCurrentMa = telemetry.avgSessionCurrentMa,
                maxCurrentMa = telemetry.maxSessionCurrentMa,
                historyMa = telemetry.recentCurrentHistoryMa,
                onDismiss = { onEvent(MeterEvent.DismissSheet) },
            )
        }
        ActiveMeterSheet.THERMAL -> {
            ThermalDetailSheet(
                tempCelsius = telemetry.tempCelsius,
                temperatureUnit = state.temperatureUnit,
                thermalZone = telemetry.thermalZone,
                onDismiss = { onEvent(MeterEvent.DismissSheet) },
            )
        }
        ActiveMeterSheet.NONE -> Unit
    }
}

@Composable
private fun MeterStatusPill(
    telemetry: LiveTelemetrySnapshot,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val plugLabel = plugSourceLabel(telemetry.plugSource)

    val (containerColor, contentColor, dotColor, label) = when {
        telemetry.isRecording -> Quadruple(
            colorScheme.tertiaryContainer,
            colorScheme.onTertiaryContainer,
            colorScheme.tertiary,
            stringResource(R.string.meter_status_chip_recording),
        )
        telemetry.isFull -> Quadruple(
            colorScheme.primaryContainer,
            colorScheme.onPrimaryContainer,
            colorScheme.primary,
            stringResource(R.string.meter_status_chip_full, plugLabel),
        )
        telemetry.isCharging -> Quadruple(
            colorScheme.secondaryContainer,
            colorScheme.onSecondaryContainer,
            extendedColors.success,
            stringResource(R.string.meter_status_chip_charging, plugLabel),
        )
        telemetry.plugSource != PlugSource.UNPLUGGED -> Quadruple(
            colorScheme.secondaryContainer,
            colorScheme.onSecondaryContainer,
            colorScheme.primary,
            stringResource(R.string.meter_status_chip_plugged_idle, plugLabel),
        )
        else -> Quadruple(
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurfaceVariant,
            colorScheme.onSurfaceVariant,
            stringResource(R.string.meter_status_chip_discharging),
        )
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun SpeedAlertBanner(
    alert: ChargingSpeedAlert,
    temperatureUnit: TemperatureUnit,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isMilestone = alert is ChargingSpeedAlert.TargetSpeedReached
    val (containerColor, contentColor) = when (alert) {
        is ChargingSpeedAlert.TargetSpeedReached ->
            colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        is ChargingSpeedAlert.ChargeLimitReached ->
            colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
        is ChargingSpeedAlert.HighTemperatureWarning ->
            colorScheme.errorContainer to colorScheme.onErrorContainer
        is ChargingSpeedAlert.SlowCharging,
        is ChargingSpeedAlert.PowerDropDetected ->
            colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer
    }

    val title = when (alert) {
        is ChargingSpeedAlert.SlowCharging -> stringResource(R.string.alert_slow_charge_title)
        is ChargingSpeedAlert.TargetSpeedReached -> stringResource(R.string.alert_target_speed_title)
        is ChargingSpeedAlert.PowerDropDetected -> stringResource(R.string.alert_power_drop_title)
        is ChargingSpeedAlert.ChargeLimitReached -> stringResource(R.string.alert_charge_limit_title)
        is ChargingSpeedAlert.HighTemperatureWarning -> stringResource(R.string.alert_high_temp_title)
    }
    val body = when (alert) {
        is ChargingSpeedAlert.SlowCharging -> stringResource(
            R.string.alert_slow_charge_body,
            alert.currentWatts,
            alert.thresholdWatts,
        )
        is ChargingSpeedAlert.TargetSpeedReached -> stringResource(
            R.string.alert_target_speed_body,
            alert.currentWatts,
            alert.targetWatts,
        )
        is ChargingSpeedAlert.PowerDropDetected -> stringResource(
            R.string.alert_power_drop_body,
            alert.currentWatts,
            alert.peakWatts,
        )
        is ChargingSpeedAlert.ChargeLimitReached -> stringResource(
            R.string.alert_charge_limit_body,
            alert.currentLevelPct,
            alert.targetLevelPct,
        )
        is ChargingSpeedAlert.HighTemperatureWarning -> stringResource(
            R.string.alert_high_temp_body,
            PowerCalculator.formatTemperatureWithUnit(alert.tempCelsius, temperatureUnit),
        )
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(
                    if (isMilestone) R.drawable.ic_bolt else R.drawable.ic_notifications
                ),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.88f),
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.alert_dismiss_desc),
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalvanometerStage(
    telemetry: LiveTelemetrySnapshot,
    selectedScale: GaugeScale,
    onSelectScale: (GaugeScale) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Material 3 SingleChoiceSegmentedButtonRow (native >= 48dp touch targets)
            val scaleSelectorDesc = stringResource(R.string.meter_scale_selector_desc)
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = scaleSelectorDesc },
            ) {
                GaugeScale.entries.forEachIndexed { index, scale ->
                    SegmentedButton(
                        selected = scale == selectedScale,
                        onClick = { onSelectScale(scale) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = GaugeScale.entries.size,
                        ),
                        icon = {},
                        label = {
                            Text(
                                text = stringResource(R.string.meter_scale_label, scale.maxWatts),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }

            // Analog Galvanometer Gauge & Hero Digital Readout
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnalogWattageGauge(
                    watts = telemetry.smoothedWatts,
                    peakWatts = telemetry.peakWatts,
                    scale = selectedScale,
                )

                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", telemetry.smoothedWatts),
                        style = MaterialTheme.typography.displayMedium,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.meter_unit_watts),
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                val phaseLabel = chargingPhaseLabel(telemetry.chargingPhase)
                val signedMa = rememberSignedMa(telemetry.currentMa)
                Text(
                    text = stringResource(R.string.meter_phase_with_current, phaseLabel, signedMa),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (telemetry.isCharging || telemetry.plugSource != PlugSource.UNPLUGGED) {
                        colorScheme.primary
                    } else {
                        colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(
                            if (telemetry.isCharging || telemetry.plugSource != PlugSource.UNPLUGGED) {
                                R.drawable.ic_battery_charging
                            } else {
                                R.drawable.ic_battery_std
                            }
                        ),
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.meter_percent_format, telemetry.levelPercent),
                        style = mono.telemetryMedium,
                        color = colorScheme.onSurface,
                    )
                }

                VerticalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxHeight(),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.meter_peak_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.meter_watts_format, telemetry.peakWatts),
                        style = mono.telemetryMedium,
                        color = colorScheme.tertiary,
                    )
                }

                VerticalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxHeight(),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.meter_to_full_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatToFull(telemetry.timeToFullMinutes),
                        style = mono.telemetryMedium,
                        color = colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun UnifiedTelemetryLedger(
    telemetry: LiveTelemetrySnapshot,
    temperatureUnit: TemperatureUnit,
    onOpenCurrent: () -> Unit,
    onOpenThermal: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val mono = ChargeWattThemeExtras.monoTypography

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Unified Passive Readout Strip: Voltage & Session Energy
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.telemetry_voltage),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.2f %s",
                            telemetry.voltageVolts,
                            stringResource(R.string.meter_unit_volts),
                        ),
                        style = mono.telemetryLarge,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                    )
                    val plugLabel = plugSourceLabel(telemetry.plugSource)
                    val voltageSubtitle = when {
                        telemetry.voltageOrigin == VoltageOrigin.USB_VBUS ->
                            stringResource(R.string.voltage_origin_vbus, plugLabel)
                        telemetry.cellMultiplier == 2 ->
                            stringResource(R.string.voltage_origin_vbat_dual, plugLabel)
                        else ->
                            stringResource(R.string.voltage_origin_vbat, plugLabel)
                    }
                    Text(
                        text = voltageSubtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                VerticalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxHeight(),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.telemetry_session_energy),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    val energyStr = if (telemetry.sessionEnergyWh < 10.0) {
                        String.format(Locale.US, "%.2f", telemetry.sessionEnergyWh)
                    } else {
                        String.format(Locale.US, "%.1f", telemetry.sessionEnergyWh)
                    }
                    Text(
                        text = buildAnnotatedString {
                            append(energyStr)
                            append(" ")
                            withStyle(
                                SpanStyle(
                                    fontSize = MaterialTheme.typography.labelMedium.fontSize,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            ) {
                                append(stringResource(R.string.meter_unit_wh))
                            }
                        },
                        style = mono.telemetryLarge,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = formatElapsed(telemetry.sessionElapsedSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Interactive Drill-Down Ledger (Current Curve & Thermal Diagnostics)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Interactive Current Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(onClick = onOpenCurrent)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_electric_bolt),
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.telemetry_current),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        val ampsFormatted = if (telemetry.netAmps >= 0.0) {
                            String.format(Locale.US, "+%.2f", telemetry.netAmps)
                        } else {
                            String.format(Locale.US, "%.2f", telemetry.netAmps)
                        }
                        Text(
                            text = stringResource(
                                R.string.format_two_part_bullet,
                                stringResource(R.string.telemetry_net_amps, ampsFormatted),
                                stringResource(R.string.meter_current_drilldown_hint),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (telemetry.isCharging) colorScheme.primary else colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val absMaText = String.format(Locale.US, "%,d %s", abs(telemetry.currentMa).roundToInt(), stringResource(R.string.meter_unit_ma))
                    Text(
                        text = absMaText,
                        style = mono.telemetryMedium,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }

                HorizontalDivider(
                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )

                // Interactive Battery Temperature Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(onClick = onOpenThermal)
                        .semantics(mergeDescendants = true) {}
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val thermalColor = when (telemetry.thermalZone) {
                        ThermalZone.COLD -> colorScheme.secondary
                        ThermalZone.OPTIMAL -> extendedColors.success
                        ThermalZone.WARM -> extendedColors.warning
                        ThermalZone.HOT -> colorScheme.error
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_thermostat),
                        contentDescription = null,
                        tint = thermalColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.telemetry_battery_temp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(
                                R.string.format_two_part_bullet,
                                thermalZoneLabel(telemetry.thermalZone),
                                stringResource(R.string.meter_thermal_drilldown_hint),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = thermalColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val displayTemp = PowerCalculator.formatTemperature(
                        telemetry.tempCelsius,
                        temperatureUnit,
                    )
                    val unitStr = stringResource(
                        if (temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
                        else R.string.meter_unit_fahrenheit
                    )
                    Text(
                        text = String.format(Locale.US, "%.1f %s", displayTemp, unitStr),
                        style = mono.telemetryMedium,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionActionRow(
    isRecording: Boolean,
    onToggleRecording: () -> Unit,
    onResetPeak: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = !ValueAnimator.areAnimatorsEnabled()
    // M3 Expressive shape morph: pill at rest -> 14dp squircle while actively recording
    val recordCornerRadius by animateDpAsState(
        targetValue = if (isRecording) 14.dp else 28.dp,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium)
        },
        label = "record_cta_shape_morph",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onToggleRecording,
            shape = RoundedCornerShape(recordCornerRadius),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRecording) colorScheme.tertiary else colorScheme.primary,
                contentColor = if (isRecording) colorScheme.onTertiary else colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            modifier = Modifier
                .weight(1.2f)
                .heightIn(min = 52.dp),
        ) {
            Icon(
                painter = painterResource(if (isRecording) R.drawable.ic_stop else R.drawable.ic_bolt),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(
                    if (isRecording) R.string.action_stop_recording else R.string.action_record_session
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        FilledTonalButton(
            onClick = onResetPeak,
            shape = CircleShape,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            modifier = Modifier
                .weight(0.9f)
                .heightIn(min = 52.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_restart_alt),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.action_reset_peak),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun chargingPhaseLabel(phase: ChargingPhase): String = stringResource(
    when (phase) {
        ChargingPhase.TURBO_FAST -> R.string.phase_turbo_fast
        ChargingPhase.FAST -> R.string.phase_fast
        ChargingPhase.STANDARD -> R.string.phase_standard
        ChargingPhase.WIRELESS -> R.string.phase_wireless
        ChargingPhase.FULL -> R.string.phase_full
        ChargingPhase.PLUGGED_IDLE -> R.string.phase_plugged_idle
        ChargingPhase.DISCHARGING -> R.string.phase_discharging
    }
)

@Composable
internal fun plugSourceLabel(source: PlugSource): String = stringResource(
    when (source) {
        PlugSource.AC -> R.string.plug_ac
        PlugSource.USB -> R.string.plug_usb
        PlugSource.WIRELESS -> R.string.plug_wireless
        PlugSource.DOCK -> R.string.plug_dock
        PlugSource.UNPLUGGED -> R.string.plug_unplugged
    }
)

@Composable
internal fun thermalZoneLabel(zone: ThermalZone): String = stringResource(
    when (zone) {
        ThermalZone.COLD -> R.string.thermal_cold
        ThermalZone.OPTIMAL -> R.string.thermal_optimal
        ThermalZone.WARM -> R.string.thermal_warm
        ThermalZone.HOT -> R.string.thermal_hot
    }
)

@Composable
internal fun formatToFull(minutes: Int?): String = when {
    minutes == null || minutes <= 0 -> stringResource(R.string.meter_not_available)
    minutes < 60 -> stringResource(R.string.meter_to_full_minutes, minutes)
    else -> stringResource(R.string.meter_to_full_hours_minutes, minutes / 60, minutes % 60)
}

@Composable
internal fun formatElapsed(elapsedSeconds: Long): String {
    val safe = elapsedSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return when {
        hours > 0L -> stringResource(R.string.telemetry_elapsed_hh_mm, hours, mins)
        mins > 0L -> stringResource(R.string.telemetry_elapsed_mm_ss, mins, secs)
        else -> stringResource(R.string.telemetry_elapsed_ss, secs)
    }
}
