package com.aipos.chargewatt.ui.history.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.history.ComparisonMetric
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.util.Locale
import kotlin.math.abs

private data class NormalizedCurvePoint(
    val elapsedSec: Double,
    val value: Double,
)

@Composable
fun SessionComparisonChart(
    sessionA: SessionDetailData,
    sessionB: SessionDetailData,
    metric: ComparisonMetric,
    temperatureUnit: TemperatureUnit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val curveAColor = colorScheme.primary
    val curveBColor = colorScheme.tertiary
    val gridColor = colorScheme.outlineVariant.copy(alpha = 0.35f)
    val guideColor = colorScheme.onSurfaceVariant.copy(alpha = 0.55f)

    val curveA = remember(sessionA, metric, temperatureUnit) {
        buildNormalizedCurve(sessionA.samples, sessionA.session.startTimeEpochMs, metric, temperatureUnit)
    }
    val curveB = remember(sessionB, metric, temperatureUnit) {
        buildNormalizedCurve(sessionB.samples, sessionB.session.startTimeEpochMs, metric, temperatureUnit)
    }

    val maxElapsedSec = remember(curveA, curveB) {
        maxOf(
            curveA.lastOrNull()?.elapsedSec ?: 1.0,
            curveB.lastOrNull()?.elapsedSec ?: 1.0,
            1.0,
        )
    }
    val valueBounds = remember(curveA, curveB, metric) {
        val allValues = (curveA + curveB).map { it.value }
        if (metric == ComparisonMetric.POWER) {
            val maxW = (allValues.maxOrNull() ?: 10.0).coerceAtLeast(5.0) * 1.1
            0.0 to maxW
        } else {
            val minT = (allValues.minOrNull() ?: 20.0) - 2.0
            val maxT = ((allValues.maxOrNull() ?: 40.0) + 2.0).coerceAtLeast(minT + 4.0)
            minT to maxT
        }
    }

    var scrubFraction by rememberSaveable(metric) { mutableStateOf<Float?>(null) }

    val unitSuffix = when (metric) {
        ComparisonMetric.POWER -> "W"
        ComparisonMetric.TEMPERATURE -> stringResource(
            if (temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
            else R.string.meter_unit_fahrenheit,
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val activeFraction = scrubFraction
        if (activeFraction != null) {
            val targetElapsed = activeFraction * maxElapsedSec
            val valA = sampleValueAt(curveA, targetElapsed)
            val valB = sampleValueAt(curveB, targetElapsed)
            val deltaText = if (valA != null && valB != null) {
                val delta = valA - valB
                val sign = if (delta >= 0.0) "+" else ""
                String.format(Locale.US, "%s%.1f %s", sign, delta, unitSuffix)
            } else {
                stringResource(R.string.meter_not_available)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.comparison_chart_elapsed,
                        formatElapsed(targetElapsed.toLong()),
                    ),
                    style = mono.telemetryLabel,
                    color = colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = valA?.let { String.format(Locale.US, "A %.1f %s", it, unitSuffix) }
                            ?: "A —",
                        style = mono.telemetryLabel,
                        color = curveAColor,
                    )
                    Text(
                        text = valB?.let { String.format(Locale.US, "B %.1f %s", it, unitSuffix) }
                            ?: "B —",
                        style = mono.telemetryLabel,
                        color = curveBColor,
                    )
                    Text(
                        text = stringResource(R.string.comparison_chart_delta, deltaText),
                        style = mono.telemetryLabel,
                        color = colorScheme.onSurface,
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.comparison_chart_scrub_hint),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colorScheme.surface),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .padding(horizontal = 10.dp, vertical = 14.dp)
                    .pointerInput(maxElapsedSec) {
                        detectTapGestures(
                            onDoubleTap = { scrubFraction = null },
                            onTap = { offset ->
                                if (size.width > 0) {
                                    scrubFraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                }
                            },
                        )
                    }
                    .pointerInput(maxElapsedSec) {
                        detectHorizontalDragGestures(
                            onDragEnd = {},
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                if (size.width > 0) {
                                    scrubFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                }
                            },
                        )
                    },
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val minV = valueBounds.first
                val spanV = (valueBounds.second - minV).coerceAtLeast(1.0)

                // Subtle 4-band horizontal grid
                for (i in 0..3) {
                    val y = h * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                fun xFor(elapsedSec: Double): Float =
                    ((elapsedSec / maxElapsedSec).coerceIn(0.0, 1.0) * w).toFloat()

                fun yFor(v: Double): Float =
                    (h - ((v - minV) / spanV).coerceIn(0.0, 1.0) * h).toFloat()

                // Draw Curve A with translucent area fill
                if (curveA.size >= 2) {
                    val linePath = Path()
                    val fillPath = Path()
                    curveA.forEachIndexed { idx, pt ->
                        val x = xFor(pt.elapsedSec)
                        val y = yFor(pt.value)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, h)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(xFor(curveA.last().elapsedSec), h)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                curveAColor.copy(alpha = 0.22f),
                                curveAColor.copy(alpha = 0.0f),
                            ),
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = curveAColor,
                        style = Stroke(
                            width = 2.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // Draw Curve B overlay
                if (curveB.size >= 2) {
                    val linePath = Path()
                    curveB.forEachIndexed { idx, pt ->
                        val x = xFor(pt.elapsedSec)
                        val y = yFor(pt.value)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                        }
                    }
                    drawPath(
                        path = linePath,
                        color = curveBColor,
                        style = Stroke(
                            width = 2.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // Draw scrub cursor and intersection dots
                val frac = scrubFraction
                if (frac != null) {
                    val cursorX = frac * w
                    drawLine(
                        color = guideColor,
                        start = Offset(cursorX, 0f),
                        end = Offset(cursorX, h),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    val targetSec = frac * maxElapsedSec
                    sampleValueAt(curveA, targetSec)?.let { vA ->
                        drawCircle(
                            color = curveAColor,
                            radius = 5.dp.toPx(),
                            center = Offset(cursorX, yFor(vA)),
                        )
                    }
                    sampleValueAt(curveB, targetSec)?.let { vB ->
                        drawCircle(
                            color = curveBColor,
                            radius = 5.dp.toPx(),
                            center = Offset(cursorX, yFor(vB)),
                        )
                    }
                }
            }
        }

        // Axis bounds footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatElapsed(0L),
                style = mono.telemetryLabel,
                color = colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatElapsed((maxElapsedSec / 2.0).toLong()),
                style = mono.telemetryLabel,
                color = colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatElapsed(maxElapsedSec.toLong()),
                style = mono.telemetryLabel,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun buildNormalizedCurve(
    samples: List<TelemetryPoint>,
    sessionStartMs: Long,
    metric: ComparisonMetric,
    temperatureUnit: TemperatureUnit,
): List<NormalizedCurvePoint> {
    if (samples.isEmpty()) return emptyList()
    return samples.map { pt ->
        val elapsedSec = ((pt.timestampEpochMs - sessionStartMs).coerceAtLeast(0L)) / 1000.0
        val value = when (metric) {
            ComparisonMetric.POWER -> pt.watts.coerceAtLeast(0.0)
            ComparisonMetric.TEMPERATURE -> PowerCalculator.formatTemperature(pt.tempCelsius, temperatureUnit)
        }
        NormalizedCurvePoint(elapsedSec = elapsedSec, value = value)
    }
}

private fun sampleValueAt(
    curve: List<NormalizedCurvePoint>,
    targetElapsedSec: Double,
): Double? {
    if (curve.isEmpty()) return null
    val last = curve.last()
    if (targetElapsedSec > last.elapsedSec + 2.0) return null
    val nearest = curve.minByOrNull { abs(it.elapsedSec - targetElapsedSec) }
    return nearest?.value
}
