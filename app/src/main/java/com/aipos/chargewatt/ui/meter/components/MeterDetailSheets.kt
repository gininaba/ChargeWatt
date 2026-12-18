package com.aipos.chargewatt.ui.meter.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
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
    var scrubbedIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    val validScrubIndex = scrubbedIndex?.takeIf { it in historyMa.indices }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_close_sheet),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (validScrubIndex != null) {
                        val sampleVal = historyMa[validScrubIndex]
                        Text(
                            text = stringResource(
                                R.string.chart_current_scrub_readout,
                                rememberSignedMa(sampleVal),
                                validScrubIndex + 1,
                                historyMa.size,
                            ),
                            style = ChargeWattThemeExtras.monoTypography.telemetryMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(onClick = { scrubbedIndex = null }) {
                            Text(text = stringResource(R.string.chart_scrub_clear))
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.chart_scrub_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                CurrentSparklineChart(
                    samples = historyMa,
                    selectedIndex = validScrubIndex,
                    onSelectIndex = { scrubbedIndex = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }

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
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val lineColor = colorScheme.primary
    val cursorColor = colorScheme.tertiary
    val zeroLineColor = colorScheme.outlineVariant.copy(alpha = 0.55f)
    val axisLabelStyle = ChargeWattThemeExtras.monoTypography.telemetryLabel.copy(
        color = colorScheme.onSurfaceVariant,
    )
    val textMeasurer = rememberTextMeasurer()
    val chartDesc = stringResource(R.string.chart_current_desc)
    val windowStartLabel = stringResource(R.string.chart_axis_window_60s)
    val windowEndLabel = stringResource(R.string.chart_axis_now)

    val leftPadPx = remember { 48.dp }
    val bottomPadPx = remember { 18.dp }
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelectIndex by rememberUpdatedState(onSelectIndex)

    Canvas(
        modifier = modifier
            .semantics { contentDescription = chartDesc }
            .pointerInput(samples.size) {
                if (samples.size < 2) return@pointerInput
                val leftPx = leftPadPx.toPx()
                val plotWidth = (size.width - leftPx).coerceAtLeast(1f)
                fun indexForX(x: Float): Int {
                    val ratio = ((x - leftPx) / plotWidth).coerceIn(0f, 1f)
                    return (ratio * (samples.size - 1)).roundToInt().coerceIn(0, samples.lastIndex)
                }
                detectTapGestures { offset ->
                    val idx = indexForX(offset.x)
                    currentOnSelectIndex(if (currentSelectedIndex == idx) null else idx)
                }
            }
            .pointerInput(samples.size) {
                if (samples.size < 2) return@pointerInput
                val leftPx = leftPadPx.toPx()
                val plotWidth = (size.width - leftPx).coerceAtLeast(1f)
                fun indexForX(x: Float): Int {
                    val ratio = ((x - leftPx) / plotWidth).coerceIn(0f, 1f)
                    return (ratio * (samples.size - 1)).roundToInt().coerceIn(0, samples.lastIndex)
                }
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    currentOnSelectIndex(indexForX(change.position.x))
                }
            },
    ) {
        val leftMargin = leftPadPx.toPx()
        val bottomMargin = bottomPadPx.toPx()
        val plotWidth = (size.width - leftMargin).coerceAtLeast(1f)
        val plotHeight = (size.height - bottomMargin).coerceAtLeast(1f)

        if (samples.size < 2) {
            drawLine(
                color = zeroLineColor,
                start = Offset(leftMargin, plotHeight / 2f),
                end = Offset(size.width, plotHeight / 2f),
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

        // Y-axis max and min labels
        val maxLabel = textMeasurer.measure(
            text = String.format(Locale.US, "%+.0f", maxVal),
            style = axisLabelStyle,
        )
        val minLabel = textMeasurer.measure(
            text = String.format(Locale.US, "%+.0f", minVal),
            style = axisLabelStyle,
        )
        drawText(
            textLayoutResult = maxLabel,
            topLeft = Offset(0f, 0f),
        )
        drawText(
            textLayoutResult = minLabel,
            topLeft = Offset(0f, (plotHeight - minLabel.size.height).coerceAtLeast(0f)),
        )

        // X-axis labels (-60s ... Now)
        val startLayout = textMeasurer.measure(text = windowStartLabel, style = axisLabelStyle)
        val endLayout = textMeasurer.measure(text = windowEndLabel, style = axisLabelStyle)
        val xLabelY = (size.height - startLayout.size.height).coerceAtLeast(plotHeight)
        drawText(textLayoutResult = startLayout, topLeft = Offset(leftMargin, xLabelY))
        drawText(
            textLayoutResult = endLayout,
            topLeft = Offset((size.width - endLayout.size.width).coerceAtLeast(leftMargin), xLabelY),
        )

        // Zero reference line if within visible range
        if (0.0 in paddedMin..paddedMax) {
            val zeroY = plotHeight * (1f - ((0.0 - paddedMin) / totalSpan).toFloat())
            drawLine(
                color = zeroLineColor,
                start = Offset(leftMargin, zeroY),
                end = Offset(size.width, zeroY),
                strokeWidth = 1.5f,
            )
        }

        val path = Path()
        val stepX = plotWidth / (samples.size - 1).coerceAtLeast(1)
        samples.forEachIndexed { idx, value ->
            val x = leftMargin + idx * stepX
            val y = plotHeight * (1f - ((value - paddedMin) / totalSpan).toFloat())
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

        // Scrub cursor & highlighted point
        if (selectedIndex != null && selectedIndex in samples.indices) {
            val sx = leftMargin + selectedIndex * stepX
            val sy = plotHeight * (1f - ((samples[selectedIndex] - paddedMin) / totalSpan).toFloat())
            drawLine(
                color = cursorColor.copy(alpha = 0.7f),
                start = Offset(sx, 0f),
                end = Offset(sx, plotHeight),
                strokeWidth = 2f,
            )
            drawCircle(
                color = colorScheme.surfaceContainerLowest,
                radius = 7f,
                center = Offset(sx, sy),
            )
            drawCircle(
                color = cursorColor,
                radius = 5f,
                center = Offset(sx, sy),
            )
        }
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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                    maxLines = 1,
                    softWrap = false,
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
