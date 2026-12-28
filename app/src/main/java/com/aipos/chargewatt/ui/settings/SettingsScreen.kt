package com.aipos.chargewatt.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.BuildConfig
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.CurrentUnitMode
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThemeMode
import com.aipos.chargewatt.ui.components.WhatsNewSheet
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsRoute(
    snackbarHostState: SnackbarHostState,
    isWideScreen: Boolean,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        isWideScreen = isWideScreen,
        onEvent = viewModel::onEvent,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    isWideScreen: Boolean,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val prefs = state.preferences
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var pendingAlertPermissionKey by rememberSaveable { mutableStateOf<String?>(null) }

    val alertNotificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        val pendingKey = pendingAlertPermissionKey
        pendingAlertPermissionKey = null
        if (isGranted) {
            when {
                pendingKey == PERMISSION_ACTION_SPEED ->
                    onEvent(SettingsEvent.SetSpeedAlertsEnabled(true))
                pendingKey == PERMISSION_ACTION_HIGH_TEMP ->
                    onEvent(SettingsEvent.SetHighTempAlertEnabled(true))
                pendingKey?.startsWith(PERMISSION_ACTION_CHARGE_LIMIT_PREFIX) == true -> {
                    pendingKey.removePrefix(PERMISSION_ACTION_CHARGE_LIMIT_PREFIX)
                        .toIntOrNull()
                        ?.let { pct -> onEvent(SettingsEvent.SetChargeLimitTargetPct(pct)) }
                }
            }
        } else {
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = resources.getString(R.string.settings_notifications_denied_message),
                    actionLabel = resources.getString(R.string.settings_open_app_settings),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                }
            }
        }
    }

    fun requestNotificationPermissionOrRun(actionKey: String, onAllowed: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingAlertPermissionKey = actionKey
            alertNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onAllowed()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .let { if (isWideScreen) it.navigationBarsPadding() else it }
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            // Brand Identity Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colorScheme.primaryContainer),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_brand_mark),
                        contentDescription = stringResource(R.string.app_name),
                        tint = colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_brand_subtitle, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

            // Section 1: Calibration & Hardware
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

            // Design Capacity clickable row (>= 56dp height)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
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

            // Battery Chemistry Profile Selector
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_battery_chemistry),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.settings_battery_chemistry_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BatteryChemistry.entries.forEach { chem ->
                        val labelRes = when (chem) {
                            BatteryChemistry.AUTO -> R.string.settings_chemistry_auto
                            BatteryChemistry.SI_C -> R.string.settings_chemistry_sic
                            BatteryChemistry.LI_ION -> R.string.settings_chemistry_li_ion
                            BatteryChemistry.LI_PO -> R.string.settings_chemistry_li_po
                            BatteryChemistry.LIFEPO4 -> R.string.settings_chemistry_lifepo4
                        }
                        FilterChip(
                            selected = prefs.batteryChemistry == chem,
                            onClick = { onEvent(SettingsEvent.SetBatteryChemistry(chem)) },
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            },
                        )
                    }
                }
            }

            HorizontalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                modifier = Modifier.padding(vertical = 8.dp),
            )

            // Section 2: Session Recording
            SettingsSectionHeader(title = stringResource(R.string.settings_section_recording))

            SettingsSwitchRow(
                title = stringResource(R.string.settings_auto_start_plug_in),
                description = stringResource(R.string.settings_auto_start_plug_in_desc),
                checked = prefs.autoStartOnPlugIn,
                onCheckedChange = { onEvent(SettingsEvent.SetAutoStartOnPlugIn(it)) },
            )

            SettingsSwitchRow(
                title = stringResource(R.string.settings_auto_stop_unplug),
                description = stringResource(R.string.settings_auto_stop_unplug_desc),
                checked = prefs.autoStopOnUnplug,
                onCheckedChange = { onEvent(SettingsEvent.SetAutoStopOnUnplug(it)) },
            )

            AnimatedVisibility(visible = prefs.autoStopOnUnplug) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_discard_short_sessions),
                    description = stringResource(R.string.settings_discard_short_sessions_desc),
                    checked = prefs.discardShortSessions,
                    onCheckedChange = { onEvent(SettingsEvent.SetDiscardShortSessions(it)) },
                )
            }

            HorizontalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                modifier = Modifier.padding(vertical = 8.dp),
            )

            // Section 3: Charging & Safety Alerts
            SettingsSectionHeader(title = stringResource(R.string.settings_section_alerts))

            SettingsSwitchRow(
                title = stringResource(R.string.settings_alerts_enable),
                description = stringResource(R.string.settings_alerts_enable_desc),
                checked = prefs.speedAlertsEnabled,
                onCheckedChange = { enable ->
                    if (enable) {
                        requestNotificationPermissionOrRun(PERMISSION_ACTION_SPEED) {
                            onEvent(SettingsEvent.SetSpeedAlertsEnabled(true))
                        }
                    } else {
                        onEvent(SettingsEvent.SetSpeedAlertsEnabled(false))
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

            SettingsSwitchRow(
                title = stringResource(R.string.settings_alerts_high_temp),
                description = stringResource(
                    R.string.settings_alerts_high_temp_desc,
                    PowerCalculator.formatTemperatureWithUnit(
                        prefs.highTempThresholdCelsius.toDouble(),
                        prefs.temperatureUnit,
                    ),
                ),
                checked = prefs.highTempAlertEnabled,
                onCheckedChange = { enable ->
                    if (enable) {
                        requestNotificationPermissionOrRun(PERMISSION_ACTION_HIGH_TEMP) {
                            onEvent(SettingsEvent.SetHighTempAlertEnabled(true))
                        }
                    } else {
                        onEvent(SettingsEvent.SetHighTempAlertEnabled(false))
                    }
                },
            )

            AnimatedVisibility(visible = prefs.highTempAlertEnabled) {
                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_alerts_high_temp_threshold),
                    options = listOf(36, 38, 40, 42),
                    selected = prefs.highTempThresholdCelsius,
                    labelFor = { tempC ->
                        val converted = PowerCalculator.formatTemperature(
                            tempC.toDouble(),
                            prefs.temperatureUnit,
                        )
                        val unitSuffix = if (prefs.temperatureUnit == TemperatureUnit.CELSIUS) "°C" else "°F"
                        "${converted.roundToInt()}$unitSuffix"
                    },
                    onSelect = { onEvent(SettingsEvent.SetHighTempThresholdCelsius(it)) },
                )
            }

            SettingsSegmentedRow(
                title = stringResource(R.string.settings_alerts_charge_limit),
                options = listOf(null, 80, 85, 90),
                selected = prefs.chargeLimitTargetPct,
                labelFor = { pct ->
                    if (pct == null) {
                        stringResource(R.string.settings_alerts_off)
                    } else {
                        stringResource(R.string.settings_alerts_charge_limit_pct, pct)
                    }
                },
                onSelect = { pct ->
                    if (pct != null) {
                        requestNotificationPermissionOrRun("$PERMISSION_ACTION_CHARGE_LIMIT_PREFIX$pct") {
                            onEvent(SettingsEvent.SetChargeLimitTargetPct(pct))
                        }
                    } else {
                        onEvent(SettingsEvent.SetChargeLimitTargetPct(null))
                    }
                },
            )

            AnimatedVisibility(visible = prefs.hasSafetyAlertEnabled) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_alerts_high_priority_safety),
                    description = stringResource(R.string.settings_alerts_high_priority_safety_desc),
                    checked = prefs.highPrioritySafetyAlerts,
                    onCheckedChange = { onEvent(SettingsEvent.SetHighPrioritySafetyAlerts(it)) },
                )
            }

            AnimatedVisibility(visible = prefs.hasAnyAlertEnabled) {
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_alerts_automation_broadcast),
                    description = stringResource(R.string.settings_alerts_automation_broadcast_desc),
                    checked = prefs.automationBroadcastEnabled,
                    onCheckedChange = { onEvent(SettingsEvent.SetAutomationBroadcastEnabled(it)) },
                )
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

            SettingsSwitchRow(
                title = stringResource(R.string.settings_skip_splash),
                description = stringResource(R.string.settings_skip_splash_desc),
                checked = prefs.skipSplashAnimation,
                onCheckedChange = { onEvent(SettingsEvent.SetSkipSplashAnimation(it)) },
            )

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

            HorizontalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                modifier = Modifier.padding(vertical = 8.dp),
            )

            // Section 5: About
            SettingsSectionHeader(title = stringResource(R.string.settings_section_about))

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_developer_title),
                description = stringResource(R.string.settings_about_developer_desc),
            )

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_version_title),
                trailingValue = stringResource(
                    R.string.settings_about_version_value,
                    BuildConfig.VERSION_NAME,
                    BuildConfig.VERSION_CODE,
                ),
            )

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_whats_new_title),
                description = stringResource(R.string.settings_about_whats_new_desc),
                onClick = { onEvent(SettingsEvent.OpenWhatsNew) },
            )

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_license_title),
                trailingValue = stringResource(R.string.settings_about_license_value),
            )

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_privacy_title),
                description = stringResource(R.string.settings_about_privacy_desc),
            )

            SettingsInfoRow(
                title = stringResource(R.string.settings_about_source_title),
                description = stringResource(R.string.settings_about_source_desc),
                onClick = {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        "https://github.com/gininaba/ChargeWatt".toUri(),
                    )
                    runCatching { context.startActivity(intent) }
                },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_about_support_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_about_support_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AssistChip(
                        onClick = {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                "https://github.com/sponsors/gininaba/".toUri(),
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.settings_about_github_sponsors),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                    )
                    AssistChip(
                        onClick = {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                "https://buymeacoffee.com/gininaba2".toUri(),
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.settings_about_buy_me_coffee),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (state.showCapacityDialog) {
        DesignCapacityDialog(
            initialCapacity = prefs.designCapacityMah,
            onDismiss = { onEvent(SettingsEvent.DismissCapacityDialog) },
            onSave = { onEvent(SettingsEvent.SaveDesignCapacity(it)) },
        )
    }

    if (state.showWhatsNewSheet) {
        WhatsNewSheet(
            onDismiss = { onEvent(SettingsEvent.DismissWhatsNew) },
        )
    }
}

private const val PERMISSION_ACTION_SPEED = "speed"
private const val PERMISSION_ACTION_HIGH_TEMP = "high_temp"
private const val PERMISSION_ACTION_CHARGE_LIMIT_PREFIX = "charge_limit:"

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
private fun SettingsInfoRow(
    title: String,
    description: String? = null,
    trailingValue: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = if (trailingValue != null || onClick != null) 12.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colorScheme.onSurface,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailingValue != null) {
            Text(
                text = trailingValue,
                style = ChargeWattThemeExtras.monoTypography.telemetryMedium,
                color = colorScheme.primary,
            )
        } else if (onClick != null) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    // Single M3 Role.Switch toggleable node — avoids competing clickable + Switch focus targets
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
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
            onCheckedChange = null,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth(),
        ) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = options.size,
                    ),
                    icon = {},
                    modifier = Modifier.heightIn(min = 48.dp),
                    label = {
                        Text(
                            text = labelFor(option),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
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
                        if (parsed != null &&
                            parsed in PowerCalculator.MIN_DESIGN_CAPACITY_MAH..PowerCalculator.MAX_DESIGN_CAPACITY_MAH
                        ) {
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
