package com.aipos.chargewatt.ui.meter.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrentDetailSheet(
    liveCurrentMa: Double,
    minCurrentMa: Double,
    avgCurrentMa: Double,
    maxCurrentMa: Double,
    historyMa: List<Double>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.sheet_current_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.sheet_current_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CurrentSparklineChart(
                samples = historyMa,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CurrentStatColumn(
                    label = stringResource(R.string.sheet_current_live),
                    valueMa = liveCurrentMa,
                    accent = MaterialTheme.colorScheme.primary,
                )
                CurrentStatColumn(
                    label = stringResource(R.string.sheet_current_min),
                    valueMa = minCurrentMa,
                    accent = MaterialTheme.colorScheme.onSurface,
                )
                CurrentStatColumn(
                    label = stringResource(R.string.sheet_current_avg),
                    valueMa = avgCurrentMa,
                    accent = MaterialTheme.colorScheme.onSurface,
                )
                CurrentStatColumn(
                    label = stringResource(R.string.sheet_current_max),
                    valueMa = maxCurrentMa,
                    accent = MaterialTheme.colorScheme.tertiary,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            Text(
                text = stringResource(R.string.sheet_current_calibration_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CurrentStatColumn(
    label: String,
    valueMa: Double,
    accent: Color,
) {
    val formatted = rememberSignedMa(valueMa)
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatted,
            style = ChargeWattThemeExtras.monoTypography.telemetryMedium,
            color = accent,
        )
    }
}

@Composable
private fun CurrentSparklineChart(
    samples: List<Double>,
    modifier: Modifier = Modifier,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val zeroLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

    Canvas(modifier = modifier) {
        if (samples.size < 2) {
            drawLine(
                color = zeroLineColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2f,
            )
            return@Canvas
        }

        val minVal = samples.min()
        val maxVal = samples.max()
        val span = max(abs(maxVal - minVal), 100.0)
        val paddedMin = minVal - span * 0.12
        val paddedMax = maxVal + span * 0.12
        val totalSpan = (paddedMax - paddedMin).coerceAtLeast(1.0)

        // Draw zero reference line if within visible range
        if (0.0 in paddedMin..paddedMax) {
            val zeroY = size.height * (1f - ((0.0 - paddedMin) / totalSpan).toFloat())
            drawLine(
                color = zeroLineColor,
                start = Offset(0f, zeroY),
                end = Offset(size.width, zeroY),
                strokeWidth = 1.5f,
            )
        }

        val path = Path()
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
        samples.forEachIndexed { idx, value ->
            val x = idx * stepX
            val y = size.height * (1f - ((value - paddedMin) / totalSpan).toFloat())
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(
                width = 3.5f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThermalDetailSheet(
    tempCelsius: Double,
    temperatureUnit: TemperatureUnit,
    thermalZone: ThermalZone,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val displayTemp = PowerCalculator.formatTemperature(tempCelsius, temperatureUnit)
    val unitSuffix = stringResource(
        if (temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
        else R.string.meter_unit_fahrenheit
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.sheet_thermal_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.sheet_thermal_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = String.format(Locale.US, "%.1f %s", displayTemp, unitSuffix),
                    style = ChargeWattThemeExtras.monoTypography.telemetryLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            ThermalBandRow(
                indicatorColor = MaterialTheme.colorScheme.secondary,
                description = stringResource(R.string.sheet_thermal_range_cold),
                isCurrent = thermalZone == ThermalZone.COLD,
            )
            ThermalBandRow(
                indicatorColor = extendedColors.success,
                description = stringResource(R.string.sheet_thermal_range_optimal),
                isCurrent = thermalZone == ThermalZone.OPTIMAL,
            )
            ThermalBandRow(
                indicatorColor = extendedColors.warning,
                description = stringResource(R.string.sheet_thermal_range_warm),
                isCurrent = thermalZone == ThermalZone.WARM,
            )
            ThermalBandRow(
                indicatorColor = MaterialTheme.colorScheme.error,
                description = stringResource(R.string.sheet_thermal_range_hot),
                isCurrent = thermalZone == ThermalZone.HOT,
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ThermalBandRow(
    indicatorColor: Color,
    description: String,
    isCurrent: Boolean,
) {
    val containerColor = if (isCurrent) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(indicatorColor),
        )
        Text(
            text = description,
            style = if (isCurrent) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun rememberSignedMa(valueMa: Double): String {
    val rounded = valueMa.roundToInt()
    return if (rounded >= 0) {
        String.format(Locale.US, "+%,d", rounded)
    } else {
        String.format(Locale.US, "%,d", rounded)
    }
}

