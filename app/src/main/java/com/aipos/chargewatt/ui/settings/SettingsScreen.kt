package com.aipos.chargewatt.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.BuildConfig
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        onEvent = viewModel::onEvent,
        modifier = modifier,
    )
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val prefs = state.preferences
    val context = LocalContext.current

    val alertNotificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        onEvent(SettingsEvent.SetSpeedAlertsEnabled(true))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(vertical = 16.dp),
    ) {
        // Brand Identity Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colorScheme.primary),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_brand_mark),
                    contentDescription = stringResource(R.string.app_name),
                    tint = colorScheme.onPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_brand_subtitle, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

        // Section 1: Calibration & Hardware (Single clean surface, no nested cards)
        SettingsSectionHeader(title = stringResource(R.string.settings_section_calibration))

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_default_scale),
            options = GaugeScale.entries,
            selected = prefs.defaultScale,
            labelFor = { stringResource(R.string.meter_scale_label, it.maxWatts) },
            onSelect = { onEvent(SettingsEvent.SetDefaultScale(it)) },
        )

        SettingsSwitchRow(
            title = stringResource(R.string.settings_auto_scale),
            description = stringResource(R.string.settings_auto_scale_desc),
            checked = prefs.autoScale,
            onCheckedChange = { onEvent(SettingsEvent.SetAutoScale(it)) },
        )

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_sampling_rate),
            options = listOf(250L, 500L, 1000L),
            selected = prefs.samplingIntervalMs,
            labelFor = { interval ->
                when (interval) {
                    250L -> stringResource(R.string.settings_sampling_250)
                    1000L -> stringResource(R.string.settings_sampling_1000)
                    else -> stringResource(R.string.settings_sampling_500)
                }
            },
            onSelect = { onEvent(SettingsEvent.SetSamplingInterval(it)) },
        )

        SettingsSwitchRow(
            title = stringResource(R.string.settings_dual_cell),
            description = stringResource(R.string.settings_dual_cell_desc),
            checked = prefs.dualCellMode,
            onCheckedChange = { onEvent(SettingsEvent.SetDualCellMode(it)) },
        )

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_current_unit),
            options = CurrentUnitMode.entries,
            selected = prefs.currentUnitMode,
            labelFor = { mode ->
                when (mode) {
                    CurrentUnitMode.AUTO -> stringResource(R.string.settings_unit_auto)
                    CurrentUnitMode.MICROAMPS -> stringResource(R.string.settings_unit_ua)
                    CurrentUnitMode.MILLIAMPS -> stringResource(R.string.settings_unit_ma)
                }
            },
            onSelect = { onEvent(SettingsEvent.SetCurrentUnitMode(it)) },
        )

        SettingsSwitchRow(
            title = stringResource(R.string.settings_invert_polarity),
            description = stringResource(R.string.settings_invert_polarity_desc),
            checked = prefs.invertPolarity,
            onCheckedChange = { onEvent(SettingsEvent.SetInvertPolarity(it)) },
        )

        // Design Capacity clickable row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onEvent(SettingsEvent.OpenCapacityDialog) }
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_design_capacity),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_design_capacity_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = prefs.designCapacityMah?.let {
                        stringResource(R.string.health_mah_format, it)
                    } ?: stringResource(R.string.meter_not_available),
                    style = ChargeWattThemeExtras.monoTypography.telemetryMedium,
                    color = colorScheme.primary,
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        HorizontalDivider(
            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
            modifier = Modifier.padding(vertical = 8.dp),
        )

        // Section 2: Session Recording
        SettingsSectionHeader(title = stringResource(R.string.settings_section_recording))

        SettingsSwitchRow(
            title = stringResource(R.string.settings_auto_stop_unplug),
            description = stringResource(R.string.settings_auto_stop_unplug_desc),
            checked = prefs.autoStopOnUnplug,
            onCheckedChange = { onEvent(SettingsEvent.SetAutoStopOnUnplug(it)) },
        )

        HorizontalDivider(
            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
            modifier = Modifier.padding(vertical = 8.dp),
        )

        // Section 3: Charging Speed Alerts
        SettingsSectionHeader(title = stringResource(R.string.settings_section_alerts))

        SettingsSwitchRow(
            title = stringResource(R.string.settings_alerts_enable),
            description = stringResource(R.string.settings_alerts_enable_desc),
            checked = prefs.speedAlertsEnabled,
            onCheckedChange = { enable ->
                if (enable &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    alertNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onEvent(SettingsEvent.SetSpeedAlertsEnabled(enable))
                }
            },
        )

        AnimatedVisibility(visible = prefs.speedAlertsEnabled) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_alerts_slow_threshold),
                    options = listOf(5, 10, 15, 20),
                    selected = prefs.slowChargeThresholdWatts,
                    labelFor = { watts -> stringResource(R.string.meter_scale_label, watts) },
                    onSelect = { onEvent(SettingsEvent.SetSlowChargeThreshold(it)) },
                )

                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_alerts_target_speed),
                    options = listOf(null, 20, 30, 45, 60),
                    selected = prefs.targetSpeedThresholdWatts,
                    labelFor = { watts ->
                        if (watts == null) {
                            stringResource(R.string.settings_alerts_off)
                        } else {
                            stringResource(R.string.meter_scale_label, watts)
                        }
                    },
                    onSelect = { onEvent(SettingsEvent.SetTargetSpeedThreshold(it)) },
                )

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_alerts_power_drop),
                    description = stringResource(R.string.settings_alerts_power_drop_desc),
                    checked = prefs.speedDropAlertEnabled,
                    onCheckedChange = { onEvent(SettingsEvent.SetSpeedDropAlertEnabled(it)) },
                )
            }
        }

        HorizontalDivider(
            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
            modifier = Modifier.padding(vertical = 8.dp),
        )

        // Section 4: Appearance & Units
        SettingsSectionHeader(title = stringResource(R.string.settings_section_appearance))

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_theme_mode),
            options = ThemeMode.entries,
            selected = prefs.themeMode,
            labelFor = { mode ->
                when (mode) {
                    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
                    ThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
                    ThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
                }
            },
            onSelect = { onEvent(SettingsEvent.SetThemeMode(it)) },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_dynamic_color),
                description = stringResource(R.string.settings_dynamic_color_desc),
                checked = prefs.useDynamicColor,
                onCheckedChange = { onEvent(SettingsEvent.SetDynamicColor(it)) },
            )
        }

        SettingsSegmentedRow(
            title = stringResource(R.string.settings_temp_unit),
            options = TemperatureUnit.entries,
            selected = prefs.temperatureUnit,
            labelFor = { unit ->
                when (unit) {
                    TemperatureUnit.CELSIUS -> stringResource(R.string.settings_temp_celsius)
                    TemperatureUnit.FAHRENHEIT -> stringResource(R.string.settings_temp_fahrenheit)
                }
            },
            onSelect = { onEvent(SettingsEvent.SetTemperatureUnit(it)) },
        )

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (state.showCapacityDialog) {
        DesignCapacityDialog(
            initialCapacity = prefs.designCapacityMah,
            onDismiss = { onEvent(SettingsEvent.DismissCapacityDialog) },
            onSave = { onEvent(SettingsEvent.SaveDesignCapacity(it)) },
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun <T> SettingsSegmentedRow(
    title: String,
    options: List<T>,
    selected: T,
    labelFor: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(colorScheme.surfaceContainerHigh)
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (isSelected) colorScheme.primary else Color.Transparent)
                        .selectable(
                            selected = isSelected,
                            onClick = { onSelect(option) },
                            role = Role.RadioButton,
                        )
                        .heightIn(min = 40.dp)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = labelFor(option),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) colorScheme.onPrimary else colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesignCapacityDialog(
    initialCapacity: Int?,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    var inputText by rememberSaveable(initialCapacity) {
        mutableStateOf(initialCapacity?.toString().orEmpty())
    }
    var showError by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.settings_design_capacity)) },
        text = {
            OutlinedTextField(
                value = inputText,
                onValueChange = { raw ->
                    inputText = raw.filter { it.isDigit() }.take(5)
                    showError = false
                },
                label = { Text(text = stringResource(R.string.settings_design_capacity)) },
                placeholder = { Text(text = stringResource(R.string.settings_design_capacity_hint)) },
                isError = showError,
                supportingText = if (showError) {
                    { Text(text = stringResource(R.string.settings_design_capacity_error)) }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = inputText.trim()
                    if (trimmed.isEmpty()) {
                        onSave(null)
                    } else {
                        val parsed = trimmed.toIntOrNull()
                        if (parsed != null && parsed in 500..20_000) {
                            onSave(parsed)
                        } else {
                            showError = true
                        }
                    }
                },
            ) {
                Text(text = stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
}

