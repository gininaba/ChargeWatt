package com.aipos.chargewatt.ui.meter

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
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
import com.aipos.chargewatt.ui.meter.components.AnalogWattageGauge
import com.aipos.chargewatt.ui.meter.components.CurrentDetailSheet
import com.aipos.chargewatt.ui.meter.components.ThermalDetailSheet
import com.aipos.chargewatt.ui.meter.components.rememberSignedMa
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun MeterRoute(
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: MeterViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Start foreground recording regardless; Android allows FGS even if notification is silenced
        ChargingSessionService.start(context)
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
        onEvent = viewModel::onEvent,
        modifier = modifier,
    )
}

@Composable
fun MeterScreen(
    state: MeterUiState,
    onEvent: (MeterEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = state.telemetry

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AnimatedVisibility(visible = state.activeSpeedAlert != null) {
            state.activeSpeedAlert?.let { alert ->
                SpeedAlertBanner(
                    alert = alert,
                    onDismiss = { onEvent(MeterEvent.DismissSpeedAlert) },
                )
            }
        }

        HeroMeterCard(
            telemetry = telemetry,
            selectedScale = state.selectedScale,
            onSelectScale = { onEvent(MeterEvent.SelectScale(it)) },
        )

        TelemetryGrid(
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

        Spacer(modifier = Modifier.height(8.dp))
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
private fun SpeedAlertBanner(
    alert: ChargingSpeedAlert,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isMilestone = alert is ChargingSpeedAlert.TargetSpeedReached
    val containerColor = if (isMilestone) {
        colorScheme.primaryContainer
    } else {
        colorScheme.surfaceContainerLowest
    }
    val contentColor = if (isMilestone) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.onSurface
    }
    val accentColor = if (isMilestone) {
        colorScheme.onPrimaryContainer
    } else {
        colorScheme.tertiary
    }
    val borderColor = if (isMilestone) {
        colorScheme.primary.copy(alpha = 0.25f)
    } else {
        colorScheme.tertiary.copy(alpha = 0.45f)
    }

    val title = when (alert) {
        is ChargingSpeedAlert.SlowCharging -> stringResource(R.string.alert_slow_charge_title)
        is ChargingSpeedAlert.TargetSpeedReached -> stringResource(R.string.alert_target_speed_title)
        is ChargingSpeedAlert.PowerDropDetected -> stringResource(R.string.alert_power_drop_title)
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
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(
                    if (isMilestone) R.drawable.ic_bolt else R.drawable.ic_notifications
                ),
                contentDescription = null,
                tint = accentColor,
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
                    color = if (isMilestone) contentColor.copy(alpha = 0.85f) else colorScheme.onSurfaceVariant,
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

@Composable
private fun HeroMeterCard(
    telemetry: LiveTelemetrySnapshot,
    selectedScale: GaugeScale,
    onSelectScale: (GaugeScale) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val mono = ChargeWattThemeExtras.monoTypography

    val statusDotColor = when {
        telemetry.isCharging -> extendedColors.success
        telemetry.isFull -> colorScheme.primary
        else -> colorScheme.onSurfaceVariant
    }

    val headerLabel = when {
        telemetry.isFull -> stringResource(R.string.meter_battery_full)
        telemetry.isCharging -> stringResource(R.string.meter_charging_power)
        else -> stringResource(R.string.meter_discharging_load)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Card Header & 30W / 60W / 120W Scale Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusDotColor),
                    )
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                ScaleSelectorPills(
                    selectedScale = selectedScale,
                    onSelectScale = onSelectScale,
                )
            }

            // Analog Galvanometer Gauge & Center Readout
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AnalogWattageGauge(
                    watts = telemetry.smoothedWatts,
                    peakWatts = telemetry.peakWatts,
                    scale = selectedScale,
                )

                // Center Digital Readout tucked neatly under gauge hub
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", telemetry.smoothedWatts),
                        style = MaterialTheme.typography.displaySmall,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.meter_unit_watts),
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }

                val phaseLabel = chargingPhaseLabel(telemetry.chargingPhase)
                val signedMa = rememberSignedMa(telemetry.currentMa)
                Text(
                    text = stringResource(R.string.meter_phase_with_current, phaseLabel, signedMa),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (telemetry.isCharging) colorScheme.primary else colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            // Bottom 3-Column Summary Strip
            HorizontalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.3f),
                modifier = Modifier.padding(top = 4.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Battery %
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(
                            if (telemetry.isCharging) R.drawable.ic_battery_charging
                            else R.drawable.ic_battery_std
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
                    color = colorScheme.outlineVariant.copy(alpha = 0.3f),
                    modifier = Modifier.fillMaxHeight(),
                )

                // Peak Watts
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
                    color = colorScheme.outlineVariant.copy(alpha = 0.3f),
                    modifier = Modifier.fillMaxHeight(),
                )

                // To Full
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
private fun ScaleSelectorPills(
    selectedScale: GaugeScale,
    onSelectScale: (GaugeScale) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val selectorDesc = stringResource(R.string.meter_scale_selector_desc)

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(colorScheme.surfaceContainerHigh)
            .padding(3.dp)
            .selectableGroup()
            .semantics { contentDescription = selectorDesc },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GaugeScale.entries.forEach { scale ->
            val selected = scale == selectedScale
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) colorScheme.primary else Color.Transparent)
                    .selectable(
                        selected = selected,
                        onClick = { onSelectScale(scale) },
                        role = Role.Tab,
                    )
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.meter_scale_label, scale.maxWatts),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TelemetryGrid(
    telemetry: LiveTelemetrySnapshot,
    temperatureUnit: TemperatureUnit,
    onOpenCurrent: () -> Unit,
    onOpenThermal: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val mono = ChargeWattThemeExtras.monoTypography

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Row 1: Voltage & Current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Voltage Card (Elevated / Outlined SurfaceContainerLowest)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.telemetry_voltage),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_bolt),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                }
            }

            // Current Card (Interactive SurfaceContainerLow)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenCurrent)
                    .semantics(mergeDescendants = true) {},
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.telemetry_current),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_electric_bolt),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val absMaText = String.format(Locale.US, "%,d", abs(telemetry.currentMa).roundToInt())
                        Text(
                            text = buildAnnotatedString {
                                append(absMaText)
                                append(" ")
                                withStyle(
                                    SpanStyle(
                                        fontSize = MaterialTheme.typography.labelMedium.fontSize,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                ) {
                                    append(stringResource(R.string.meter_unit_ma))
                                }
                            },
                            style = mono.telemetryLarge,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                        )
                        val ampsFormatted = if (telemetry.netAmps >= 0.0) {
                            String.format(Locale.US, "+%.2f", telemetry.netAmps)
                        } else {
                            String.format(Locale.US, "%.2f", telemetry.netAmps)
                        }
                        Text(
                            text = stringResource(R.string.telemetry_net_amps, ampsFormatted),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (telemetry.isCharging) colorScheme.primary else colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Row 2: Battery Temp & Session Energy
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Battery Temp Card (Interactive SurfaceContainerLow)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenThermal)
                    .semantics(mergeDescendants = true) {},
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.telemetry_battery_temp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_thermostat),
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            style = mono.telemetryLarge,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                        )
                        val thermalColor = when (telemetry.thermalZone) {
                            ThermalZone.COLD -> colorScheme.secondary
                            ThermalZone.OPTIMAL -> extendedColors.success
                            ThermalZone.WARM -> extendedColors.warning
                            ThermalZone.HOT -> colorScheme.error
                        }
                        Text(
                            text = thermalZoneLabel(telemetry.thermalZone),
                            style = MaterialTheme.typography.labelMedium,
                            color = thermalColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Session Energy Card (Elevated SurfaceContainerLowest)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.telemetry_session_energy),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_schedule),
                            contentDescription = null,
                            tint = colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        )
                    }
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

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onToggleRecording,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRecording) colorScheme.tertiary else colorScheme.primary,
                contentColor = if (isRecording) colorScheme.onTertiary else colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        ) {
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
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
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

