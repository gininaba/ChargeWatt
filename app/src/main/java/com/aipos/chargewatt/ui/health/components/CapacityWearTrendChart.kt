package com.aipos.chargewatt.ui.health.components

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.model.CapacityEstimatePoint
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun CapacityWearTrendChart(
    points: List<CapacityEstimatePoint>,
    designCapacityMah: Int?,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return

    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val lineColor = colorScheme.primary
    val fillTop = colorScheme.primary.copy(alpha = 0.22f)
    val fillBottom = colorScheme.primary.copy(alpha = 0.0f)
    val designGuideColor = colorScheme.tertiary.copy(alpha = 0.75f)
    val gridColor = colorScheme.outlineVariant.copy(alpha = 0.35f)
    val guideDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    var selectedIndex by rememberSaveable(points.size) { mutableStateOf<Int?>(null) }
    val validIndex = selectedIndex?.takeIf { it in points.indices }
    val selectedPoint = validIndex?.let { points[it] }
    val latestPoints by rememberUpdatedState(points)

    val textMeasurer = rememberTextMeasurer()
    val axisStyle = mono.telemetrySmall.copy(color = colorScheme.onSurfaceVariant)
    val chartDesc = pluralStringResource(R.plurals.health_capacity_chart_desc, points.size, points.size)

    val minVal = remember(points, designCapacityMah) {
        val rawMin = min(
            points.minOf { it.estimatedFullMah },
            designCapacityMah ?: Int.MAX_VALUE,
        )
        ((rawMin - 300).coerceAtLeast(500) / 100) * 100
    }
    val maxVal = remember(points, designCapacityMah) {
        val rawMax = max(
            points.maxOf { it.estimatedFullMah },
            designCapacityMah ?: 0,
        )
        (((rawMax + 300) + 99) / 100) * 100
    }
    val span = (maxVal - minVal).coerceAtLeast(200).toFloat()

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selectedPoint != null) {
            val formattedDate = remember(selectedPoint.timestampEpochMs) {
                DateFormat.getDateInstance(DateFormat.MEDIUM)
                    .format(Date(selectedPoint.timestampEpochMs))
            }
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
                                R.string.health_capacity_scrub_primary,
                                selectedPoint.estimatedFullMah,
                                selectedPoint.socGainPct,
                            ),
                            style = mono.telemetryMedium,
                            color = colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.health_capacity_scrub_secondary,
                                formattedDate,
                                selectedPoint.deliveredMah.roundToInt(),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(lineColor),
                    )
                    Text(
                        text = stringResource(R.string.health_capacity_legend_est),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                if (designCapacityMah != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(2.dp)
                                .background(designGuideColor),
                        )
                        Text(
                            text = stringResource(R.string.health_capacity_legend_design, designCapacityMah),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Attach pointerInput AFTER padding so touch coordinates map 1:1 to plotted points
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp)
                .padding(start = 46.dp, end = 12.dp, top = 8.dp, bottom = 18.dp)
                .semantics { contentDescription = chartDesc }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val pts = latestPoints
                        if (pts.isEmpty()) return@detectTapGestures
                        if (pts.size == 1) {
                            selectedIndex = 0
                        } else {
                            val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            selectedIndex = (ratio * pts.lastIndex).roundToInt().coerceIn(pts.indices)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val pts = latestPoints
                        if (pts.isEmpty()) return@detectHorizontalDragGestures
                        if (pts.size == 1) {
                            selectedIndex = 0
                        } else {
                            val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            selectedIndex = (ratio * pts.lastIndex).roundToInt().coerceIn(pts.indices)
                        }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            fun yFor(mah: Int): Float = h - (((mah - minVal) / span).coerceIn(0f, 1f) * h)
            fun xFor(index: Int): Float = if (points.size == 1) {
                w / 2f
            } else {
                (index.toFloat() / points.lastIndex.toFloat()) * w
            }

            // Horizontal gridlines & left Y-axis mAh labels
            val ticks = listOf(maxVal, (maxVal + minVal) / 2, minVal)
            for (tick in ticks) {
                val y = yFor(tick)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx(),
                )
                val layout = textMeasurer.measure(tick.toString(), style = axisStyle)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = -layout.size.width - 6.dp.toPx(),
                        y = (y - layout.size.height / 2f).coerceIn(-6f, h - layout.size.height + 6f),
                    ),
                )
            }

            // Dashed Design Capacity reference line
            if (designCapacityMah != null && designCapacityMah in minVal..maxVal) {
                val designY = yFor(designCapacityMah)
                drawLine(
                    color = designGuideColor,
                    start = Offset(0f, designY),
                    end = Offset(w, designY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = guideDash,
                )
            }

            // Trend line & gradient area
            if (points.size >= 2) {
                val linePath = Path()
                val fillPath = Path()
                points.forEachIndexed { idx, pt ->
                    val px = xFor(idx)
                    val py = yFor(pt.estimatedFullMah)
                    if (idx == 0) {
                        linePath.moveTo(px, py)
                        fillPath.moveTo(px, h)
                        fillPath.lineTo(px, py)
                    } else {
                        linePath.lineTo(px, py)
                        fillPath.lineTo(px, py)
                    }
                }
                fillPath.lineTo(xFor(points.lastIndex), h)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(listOf(fillTop, fillBottom), 0f, h),
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // Data point circles
            points.forEachIndexed { idx, pt ->
                val center = Offset(xFor(idx), yFor(pt.estimatedFullMah))
                val isSelected = idx == validIndex
                if (isSelected) {
                    drawLine(
                        color = lineColor.copy(alpha = 0.45f),
                        start = Offset(center.x, 0f),
                        end = Offset(center.x, h),
                        strokeWidth = 1.25.dp.toPx(),
                    )
                    drawCircle(
                        color = lineColor.copy(alpha = 0.25f),
                        radius = 8.dp.toPx(),
                        center = center,
                    )
                }
                drawCircle(
                    color = lineColor,
                    radius = if (isSelected) 4.5.dp.toPx() else 3.2.dp.toPx(),
                    center = center,
                )
            }
        }
    }
}
