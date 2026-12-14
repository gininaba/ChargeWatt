package com.aipos.chargewatt.ui.history.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.ui.meter.components.rememberSignedMa
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun SessionDualCurveChart(
    samples: List<TelemetryPoint>,
    sessionStartEpochMs: Long,
    temperatureUnit: TemperatureUnit,
    modifier: Modifier = Modifier,
    thermalThresholdCelsius: Double = 40.0,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val wattColor = colorScheme.primary
    val tempColor = colorScheme.tertiary
    val thermalZoneFill = colorScheme.error.copy(alpha = 0.13f)
    val thermalGuideColor = colorScheme.error.copy(alpha = 0.50f)
    val thermalGuideDash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) }
    val gridColor = colorScheme.outlineVariant.copy(alpha = 0.35f)

    var selectedIndex by rememberSaveable(samples.size) { mutableStateOf<Int?>(null) }
    val validIndex = selectedIndex?.takeIf { it in samples.indices }
    val selectedPoint = validIndex?.let { samples[it] }

    val tempUnitStr = stringResource(
        if (temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
        else R.string.meter_unit_fahrenheit
    )
    val zeroLabel = stringResource(R.string.chart_axis_start_zero)
    val peakWatts = remember(samples) { samples.maxOfOrNull { it.watts } ?: 0.0 }
    val chartDesc = stringResource(R.string.chart_dual_desc, peakWatts)

    val textMeasurer = rememberTextMeasurer()
    val wattAxisStyle = mono.telemetryLabel.copy(color = wattColor)
    val tempAxisStyle = mono.telemetryLabel.copy(color = tempColor)
    val timeAxisStyle = mono.telemetryLabel.copy(color = colorScheme.onSurfaceVariant)

    val leftPadDp = 38.dp
    val rightPadDp = 42.dp
    val bottomPadDp = 20.dp
    val topPadDp = 6.dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selectedPoint != null) {
            val elapsedSec = ((selectedPoint.timestampEpochMs - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L
            val displayTemp = PowerCalculator.formatTemperature(selectedPoint.tempCelsius, temperatureUnit)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(
                                R.string.chart_dual_scrub_primary,
                                formatCompactElapsed(elapsedSec),
                                selectedPoint.watts,
                                displayTemp,
                                tempUnitStr,
                            ),
                            style = mono.telemetryMedium,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.chart_dual_scrub_secondary,
                                selectedPoint.voltageVolts,
                                rememberSignedMa(selectedPoint.currentMa),
                                selectedPoint.levelPct,
                            ),
                            style = mono.telemetryLabel,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { selectedIndex = null }) {
                        Text(text = stringResource(R.string.chart_scrub_clear))
                    }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.chart_scrub_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colorScheme.surfaceContainerLow)
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .semantics { contentDescription = chartDesc }
                .pointerInput(samples) {
                    if (samples.size < 2) return@pointerInput
                    val leftPx = leftPadDp.toPx()
                    val rightPx = rightPadDp.toPx()
                    val plotW = (size.width - leftPx - rightPx).coerceAtLeast(1f)
                    fun indexForX(x: Float): Int {
                        val ratio = ((x - leftPx) / plotW).coerceIn(0f, 1f)
                        return (ratio * (samples.size - 1)).roundToInt().coerceIn(0, samples.lastIndex)
                    }
                    detectTapGestures { offset ->
                        val idx = indexForX(offset.x)
                        selectedIndex = if (selectedIndex == idx) null else idx
                    }
                }
                .pointerInput(samples) {
                    if (samples.size < 2) return@pointerInput
                    val leftPx = leftPadDp.toPx()
                    val rightPx = rightPadDp.toPx()
                    val plotW = (size.width - leftPx - rightPx).coerceAtLeast(1f)
                    fun indexForX(x: Float): Int {
                        val ratio = ((x - leftPx) / plotW).coerceIn(0f, 1f)
                        return (ratio * (samples.size - 1)).roundToInt().coerceIn(0, samples.lastIndex)
                    }
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        selectedIndex = indexForX(change.position.x)
                    }
                },
        ) {
            if (samples.size < 2) return@Canvas

            val leftMargin = leftPadDp.toPx()
            val rightMargin = rightPadDp.toPx()
            val topMargin = topPadDp.toPx()
            val bottomMargin = bottomPadDp.toPx()
            val plotWidth = (size.width - leftMargin - rightMargin).coerceAtLeast(1f)
            val plotHeight = (size.height - topMargin - bottomMargin).coerceAtLeast(1f)
            val plotRight = leftMargin + plotWidth
            val plotBottom = topMargin + plotHeight

            // Clean rounded wattage ceiling
            val rawMaxW = max(samples.maxOf { it.watts }, 5.0) * 1.1
            val maxW = ceil(rawMaxW / 5.0) * 5.0
            val midW = maxW / 2.0

            val minTCelsius = samples.minOf { it.tempCelsius } - 2.0
            val maxTCelsius = max(samples.maxOf { it.tempCelsius } + 2.0, minTCelsius + 6.0)
            val displayMinT = PowerCalculator.formatTemperature(minTCelsius, temperatureUnit)
            val displayMaxT = PowerCalculator.formatTemperature(maxTCelsius, temperatureUnit)

            // Horizontal gridlines (0%, 50%, 100%)
            listOf(0f, 0.5f, 1f).forEach { frac ->
                val y = topMargin + plotHeight * frac
                drawLine(
                    color = gridColor,
                    start = Offset(leftMargin, y),
                    end = Offset(plotRight, y),
                    strokeWidth = 1f,
                )
            }

            // Left Y-axis: Power (W)
            val maxWLayout = textMeasurer.measure(String.format(Locale.US, "%.0fW", maxW), wattAxisStyle)
            val midWLayout = textMeasurer.measure(String.format(Locale.US, "%.0fW", midW), wattAxisStyle)
            val zeroWLayout = textMeasurer.measure("0W", wattAxisStyle)
            drawText(maxWLayout, topLeft = Offset(0f, topMargin - maxWLayout.size.height / 4f))
            drawText(midWLayout, topLeft = Offset(0f, topMargin + plotHeight * 0.5f - midWLayout.size.height / 2f))
            drawText(zeroWLayout, topLeft = Offset(0f, plotBottom - zeroWLayout.size.height))

            // Right Y-axis: Temperature (°C / °F)
            val maxTLayout = textMeasurer.measure(
                String.format(Locale.US, "%.0f%s", displayMaxT, tempUnitStr),
                tempAxisStyle,
            )
            val minTLayout = textMeasurer.measure(
                String.format(Locale.US, "%.0f%s", displayMinT, tempUnitStr),
                tempAxisStyle,
            )
            drawText(
                maxTLayout,
                topLeft = Offset((size.width - maxTLayout.size.width).coerceAtLeast(plotRight + 4f), topMargin - maxTLayout.size.height / 4f),
            )
            drawText(
                minTLayout,
                topLeft = Offset((size.width - minTLayout.size.width).coerceAtLeast(plotRight + 4f), plotBottom - minTLayout.size.height),
            )

            // Bottom X-axis: Elapsed time (0s, mid, total)
            val totalDurationSec = ((samples.last().timestampEpochMs - sessionStartEpochMs).coerceAtLeast(0L)) / 1000L
            val startTimeLayout = textMeasurer.measure(zeroLabel, timeAxisStyle)
            val midTimeLayout = textMeasurer.measure(formatCompactElapsed(totalDurationSec / 2L), timeAxisStyle)
            val endTimeLayout = textMeasurer.measure(formatCompactElapsed(totalDurationSec), timeAxisStyle)
            val xAxisY = (size.height - startTimeLayout.size.height).coerceAtLeast(plotBottom + 2f)
            drawText(startTimeLayout, topLeft = Offset(leftMargin, xAxisY))
            drawText(
                midTimeLayout,
                topLeft = Offset(leftMargin + plotWidth / 2f - midTimeLayout.size.width / 2f, xAxisY),
            )
            drawText(
                endTimeLayout,
                topLeft = Offset((plotRight - endTimeLayout.size.width).coerceAtLeast(leftMargin), xAxisY),
            )

            // Build curves & thermal-throttle zone shading
            val stepX = plotWidth / (samples.size - 1).coerceAtLeast(1)

            var zoneStartIdx: Int? = null
            for (idx in samples.indices) {
                val isHot = samples[idx].tempCelsius >= thermalThresholdCelsius
                if (isHot && zoneStartIdx == null) {
                    zoneStartIdx = idx
                } else if (!isHot && zoneStartIdx != null) {
                    val startX = leftMargin + zoneStartIdx * stepX
                    val endX = leftMargin + idx * stepX
                    drawRect(
                        color = thermalZoneFill,
                        topLeft = Offset(startX, topMargin),
                        size = Size((endX - startX).coerceAtLeast(2f), plotHeight),
                    )
                    zoneStartIdx = null
                }
            }
            if (zoneStartIdx != null) {
                val startX = leftMargin + zoneStartIdx * stepX
                val endX = leftMargin + samples.lastIndex * stepX
                drawRect(
                    color = thermalZoneFill,
                    topLeft = Offset(startX, topMargin),
                    size = Size((endX - startX).coerceAtLeast(2f), plotHeight),
                )
            }

            if (thermalThresholdCelsius in minTCelsius..maxTCelsius) {
                val threshY = topMargin + plotHeight * (
                    1f - ((thermalThresholdCelsius - minTCelsius) / (maxTCelsius - minTCelsius))
                        .toFloat()
                        .coerceIn(0f, 1f)
                )
                drawLine(
                    color = thermalGuideColor,
                    start = Offset(leftMargin, threshY),
                    end = Offset(plotRight, threshY),
                    strokeWidth = 1.5f,
                    pathEffect = thermalGuideDash,
                )
            }

            val wattPath = Path()
            val tempPath = Path()

            samples.forEachIndexed { idx, pt ->
                val x = leftMargin + idx * stepX
                val wy = topMargin + plotHeight * (1f - (pt.watts / maxW).toFloat().coerceIn(0f, 1f))
                val ty = topMargin + plotHeight * (1f - ((pt.tempCelsius - minTCelsius) / (maxTCelsius - minTCelsius)).toFloat().coerceIn(0f, 1f))
                if (idx == 0) {
                    wattPath.moveTo(x, wy)
                    tempPath.moveTo(x, ty)
                } else {
                    wattPath.lineTo(x, wy)
                    tempPath.lineTo(x, ty)
                }
            }

            drawPath(
                path = tempPath,
                color = tempColor,
                style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = wattPath,
                color = wattColor,
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // Vertical scrub cursor & dual point indicators
            if (validIndex != null) {
                val pt = samples[validIndex]
                val sx = leftMargin + validIndex * stepX
                val wy = topMargin + plotHeight * (1f - (pt.watts / maxW).toFloat().coerceIn(0f, 1f))
                val ty = topMargin + plotHeight * (1f - ((pt.tempCelsius - minTCelsius) / (maxTCelsius - minTCelsius)).toFloat().coerceIn(0f, 1f))

                drawLine(
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    start = Offset(sx, topMargin),
                    end = Offset(sx, plotBottom),
                    strokeWidth = 2f,
                )
                drawCircle(color = colorScheme.surfaceContainerLowest, radius = 7f, center = Offset(sx, ty))
                drawCircle(color = tempColor, radius = 5f, center = Offset(sx, ty))
                drawCircle(color = colorScheme.surfaceContainerLowest, radius = 7.5f, center = Offset(sx, wy))
                drawCircle(color = wattColor, radius = 5.5f, center = Offset(sx, wy))
            }
        }
    }
}

private fun formatCompactElapsed(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return when {
        h > 0L -> String.format(Locale.US, "%dh%02dm", h, m)
        m > 0L -> String.format(Locale.US, "%dm%02ds", m, s)
        else -> String.format(Locale.US, "%ds", s)
    }
}
