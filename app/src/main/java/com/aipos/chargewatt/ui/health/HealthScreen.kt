package com.aipos.chargewatt.ui.health

import android.os.BatteryManager
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.BatteryChemistry
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import com.aipos.chargewatt.ui.health.components.CapacityWearTrendChart
import com.aipos.chargewatt.ui.meter.thermalZoneLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HealthRoute(
    isWideScreen: Boolean,
    modifier: Modifier = Modifier,
    viewModel: HealthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HealthScreen(
        state = state,
        isWideScreen = isWideScreen,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(
    state: HealthUiState,
    isWideScreen: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val mono = ChargeWattThemeExtras.monoTypography
    val telemetry = state.telemetry

    val healthLabel = batteryHealthLabel(telemetry.healthCode)
    val healthTint = when (telemetry.healthCode) {
        BatteryManager.BATTERY_HEALTH_GOOD -> extendedColors.success
        BatteryManager.BATTERY_HEALTH_OVERHEAT,
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE,
        BatteryManager.BATTERY_HEALTH_DEAD,
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> colorScheme.error
        BatteryManager.BATTERY_HEALTH_COLD -> colorScheme.secondary
        else -> colorScheme.onSurfaceVariant
    }

    val displayTemp = PowerCalculator.formatTemperature(telemetry.tempCelsius, state.temperatureUnit)
    val tempUnitStr = stringResource(
        if (state.temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
        else R.string.meter_unit_fahrenheit
    )
    val formattedTemp = String.format(Locale.US, "%.1f %s", displayTemp, tempUnitStr)

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.health_title),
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Hero Condition Summary (borderless M3 tonal stage)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(healthTint),
                            )
                            Text(
                                text = stringResource(R.string.health_status_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = healthLabel,
                            style = MaterialTheme.typography.headlineLarge,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.format_two_part_bullet,
                                thermalZoneLabel(telemetry.thermalZone),
                                formattedTemp,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = when (telemetry.thermalZone) {
                                ThermalZone.OPTIMAL -> extendedColors.success
                                ThermalZone.WARM -> extendedColors.warning
                                ThermalZone.HOT -> colorScheme.error
                                ThermalZone.COLD -> colorScheme.secondary
                            },
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Icon(
                            painter = painterResource(R.drawable.ic_battery_saver_filled),
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.meter_percent_format, telemetry.levelPercent),
                            style = mono.telemetryLarge,
                            color = colorScheme.onSurface,
                        )
                    }
                }
            }

            // Hardware Telemetry Table (Single tonal surface, hairline dividers)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.health_section_hardware),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        val chemistryDisplay = when (state.batteryChemistry) {
                            BatteryChemistry.AUTO -> telemetry.technology.ifBlank { stringResource(R.string.health_unknown) }
                            BatteryChemistry.SI_C -> stringResource(R.string.health_chemistry_sic_value)
                            BatteryChemistry.LI_ION -> stringResource(R.string.health_chemistry_li_ion_value)
                            BatteryChemistry.LI_PO -> stringResource(R.string.health_chemistry_li_po_value)
                            BatteryChemistry.LIFEPO4 -> stringResource(R.string.health_chemistry_lifepo4_value)
                        }
                        DiagnosticRow(
                            label = stringResource(R.string.health_technology_label),
                            value = chemistryDisplay,
                            valueColor = if (state.batteryChemistry == BatteryChemistry.SI_C) {
                                colorScheme.primary
                            } else {
                                colorScheme.onSurface
                            },
                        )
                        if (state.batteryChemistry == BatteryChemistry.AUTO &&
                            telemetry.technology.equals("Li-ion", ignoreCase = true)
                        ) {
                            Text(
                                text = stringResource(R.string.health_chemistry_kernel_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            )
                        }
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        DiagnosticRow(
                            label = stringResource(R.string.health_cycle_count_label),
                            value = telemetry.cycleCount?.toString()
                                ?: stringResource(R.string.health_cycle_count_unavailable),
                            isMuted = telemetry.cycleCount == null,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        DiagnosticRow(
                            label = stringResource(R.string.health_charge_counter_label),
                            value = telemetry.chargeCounterMah?.let {
                                stringResource(R.string.health_mah_format, it)
                            } ?: stringResource(R.string.meter_not_available),
                            isMuted = telemetry.chargeCounterMah == null,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        val estFullValue = when {
                            telemetry.estimatedFullCapacityMah != null &&
                                state.designCapacityMah != null &&
                                state.designCapacityMah > 0 -> {
                                val pct = ((telemetry.estimatedFullCapacityMah.toDouble() / state.designCapacityMah) * 100.0)
                                    .roundToInt()
                                    .coerceIn(1, 120)
                                stringResource(
                                    R.string.health_capacity_ratio_format,
                                    telemetry.estimatedFullCapacityMah,
                                    pct,
                                )
                            }
                            telemetry.estimatedFullCapacityMah != null ->
                                stringResource(R.string.health_mah_format, telemetry.estimatedFullCapacityMah)
                            else -> stringResource(R.string.meter_not_available)
                        }
                        DiagnosticRow(
                            label = stringResource(R.string.health_estimated_full_label),
                            value = estFullValue,
                            valueColor = if (telemetry.estimatedFullCapacityMah != null) {
                                colorScheme.primary
                            } else {
                                colorScheme.onSurfaceVariant
                            },
                            isMuted = telemetry.estimatedFullCapacityMah == null,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        DiagnosticRow(
                            label = stringResource(R.string.health_design_capacity_label),
                            value = state.designCapacityMah?.let {
                                stringResource(R.string.health_mah_format, it)
                            } ?: stringResource(R.string.health_design_capacity_unset),
                            isMuted = state.designCapacityMah == null,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        DiagnosticRow(
                            label = stringResource(R.string.health_voltage_label),
                            value = String.format(
                                Locale.US,
                                "%.3f %s",
                                telemetry.batteryVoltageVolts,
                                stringResource(R.string.meter_unit_volts),
                            ),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        DiagnosticRow(
                            label = stringResource(R.string.health_temp_label),
                            value = formattedTemp,
                        )
                    }
                }
            }

            // Multi-Session Capacity & Wear Trend
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.health_section_capacity_trend),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val wear = state.capacityWear
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (wear.weightedCapacityMah != null && wear.points.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.health_capacity_weighted_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = stringResource(R.string.health_mah_format, wear.weightedCapacityMah),
                                        style = mono.telemetryLarge,
                                        color = colorScheme.primary,
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (wear.healthPercentOfDesign != null) {
                                        Text(
                                            text = String.format(
                                                Locale.US,
                                                "%.1f%%",
                                                wear.healthPercentOfDesign,
                                            ),
                                            style = mono.telemetryLarge,
                                            color = if (wear.healthPercentOfDesign >= 80.0) {
                                                extendedColors.success
                                            } else {
                                                extendedColors.warning
                                            },
                                        )
                                    }
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.health_capacity_sessions_basis,
                                            wear.qualifyingSessionCount,
                                            wear.qualifyingSessionCount,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            CapacityWearTrendChart(
                                points = wear.points,
                                designCapacityMah = state.designCapacityMah,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.health_capacity_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.health_capacity_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Longevity Guidance
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.health_section_guidance),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.health_guidance_thermal_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.health_guidance_thermal_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.health_guidance_window_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.health_guidance_window_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.batteryChemistry == BatteryChemistry.SI_C) {
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(R.string.health_guidance_sic_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.health_guidance_sic_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    isMuted: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (isMuted) {
                MaterialTheme.typography.bodySmall
            } else {
                ChargeWattThemeExtras.monoTypography.telemetryMedium
            },
            color = if (isMuted) MaterialTheme.colorScheme.onSurfaceVariant else valueColor,
        )
    }
}

@Composable
private fun batteryHealthLabel(healthCode: Int): String = stringResource(
    when (healthCode) {
        BatteryManager.BATTERY_HEALTH_GOOD -> R.string.health_good
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> R.string.health_overheat
        BatteryManager.BATTERY_HEALTH_DEAD -> R.string.health_dead
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> R.string.health_over_voltage
        BatteryManager.BATTERY_HEALTH_COLD -> R.string.health_cold
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> R.string.health_unspecified_failure
        else -> R.string.health_unknown
    }
)
