package com.aipos.chargewatt.ui.meter.components

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.model.GaugeScale
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val GAUGE_START_DEG_CANVAS = 150f
private const val GAUGE_TOTAL_SWEEP_DEG = 240f
private const val GAUGE_START_FROM_TOP = -120f
private const val MAJOR_STEPS = 4
private const val MINOR_PER_MAJOR = 5
private val NeedleSweepEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun AnalogWattageGauge(
    watts: Double,
    peakWatts: Double,
    scale: GaugeScale,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }

    val maxScaleFloat = scale.maxWatts.toFloat().coerceAtLeast(1f)
    val targetRatio = (watts.toFloat() / maxScaleFloat).coerceIn(0f, 1f)
    val targetPeakRatio = (peakWatts.toFloat() / maxScaleFloat).coerceIn(0f, 1f)

    val animSpec = if (reducedMotion) {
        snap()
    } else {
        tween<Float>(durationMillis = 400, easing = NeedleSweepEasing)
    }

    val animatedRatio by animateFloatAsState(
        targetValue = targetRatio,
        animationSpec = animSpec,
        label = "gauge_power_ratio",
    )
    val animatedPeakRatio by animateFloatAsState(
        targetValue = targetPeakRatio,
        animationSpec = animSpec,
        label = "gauge_peak_ratio",
    )

    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = ChargeWattThemeExtras.extendedColors
    val monoLabelStyle = ChargeWattThemeExtras.monoTypography.telemetryLabel.copy(
        color = colorScheme.onSurfaceVariant,
    )
    val textMeasurer = rememberTextMeasurer()

    val majorLabelLayouts = remember(scale, monoLabelStyle) {
        (0..MAJOR_STEPS).map { step ->
            val value = ((step.toFloat() / MAJOR_STEPS) * scale.maxWatts).roundToInt()
            textMeasurer.measure(
                text = value.toString(),
                style = monoLabelStyle,
            )
        }
    }

    val gaugeDesc = stringResource(
        R.string.meter_gauge_desc,
        watts,
        scale.maxWatts,
        peakWatts,
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 300.dp)
            .aspectRatio(280f / 205f)
            .semantics { contentDescription = gaugeDesc },
    ) {
        val unitScale = min(size.width / 280f, size.height / 205f)
        val cx = size.width / 2f
        val cy = 126f * unitScale
        val center = Offset(cx, cy)
        val radius = 104f * unitScale
        val arcStrokePx = 14f * unitScale

        val arcTopLeft = Offset(cx - radius, cy - radius)
        val arcSize = Size(radius * 2f, radius * 2f)
        val trackStroke = Stroke(width = arcStrokePx, cap = StrokeCap.Round)

        // 1. Background track arc (-120deg to +120deg)
        drawArc(
            color = colorScheme.surfaceContainerHighest,
            startAngle = GAUGE_START_DEG_CANVAS,
            sweepAngle = GAUGE_TOTAL_SWEEP_DEG,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = trackStroke,
        )

        // 2. High-Power / Turbo Zone arc (top 20% of scale)
        drawArc(
            color = extendedColors.turboZone,
            startAngle = GAUGE_START_DEG_CANVAS + (GAUGE_TOTAL_SWEEP_DEG * 0.80f),
            sweepAngle = GAUGE_TOTAL_SWEEP_DEG * 0.20f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = trackStroke,
        )

        // 3. Active Power arc
        val activeSweep = GAUGE_TOTAL_SWEEP_DEG * animatedRatio
        if (activeSweep > 0.5f) {
            drawArc(
                color = colorScheme.primary,
                startAngle = GAUGE_START_DEG_CANVAS,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = trackStroke,
            )
        }

        // 4. Radial tick marks and major numeric labels
        val totalMinor = MAJOR_STEPS * MINOR_PER_MAJOR
        for (i in 0..totalMinor) {
            val ratio = i.toFloat() / totalMinor
            val angleDeg = GAUGE_START_FROM_TOP + ratio * GAUGE_TOTAL_SWEEP_DEG
            val isMajor = i % MINOR_PER_MAJOR == 0
            val outerR = radius - (12f * unitScale)
            val innerR = if (isMajor) radius - (24f * unitScale) else radius - (18f * unitScale)

            val rad = ((angleDeg - 90f) * PI / 180.0).toFloat()
            val cosA = cos(rad)
            val sinA = sin(rad)

            drawLine(
                color = if (isMajor) colorScheme.onSurfaceVariant else colorScheme.outlineVariant,
                start = Offset(cx + outerR * cosA, cy + outerR * sinA),
                end = Offset(cx + innerR * cosA, cy + innerR * sinA),
                strokeWidth = (if (isMajor) 2.0f else 1.2f) * unitScale,
                cap = StrokeCap.Round,
            )

            if (isMajor) {
                val stepIndex = i / MINOR_PER_MAJOR
                val layout = majorLabelLayouts[stepIndex]
                val labelR = radius - (37f * unitScale)
                val lx = cx + labelR * cosA - (layout.size.width / 2f)
                val ly = cy + labelR * sinA - (layout.size.height / 2f)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(lx, ly),
                )
            }
        }

        // 5. Peak Hold triangle marker
        if (animatedPeakRatio > 0.005f) {
            val peakAngle = GAUGE_START_FROM_TOP + animatedPeakRatio * GAUGE_TOTAL_SWEEP_DEG
            rotate(degrees = peakAngle, pivot = center) {
                val peakPath = Path().apply {
                    moveTo(cx, cy - 112f * unitScale)
                    lineTo(cx - 4.2f * unitScale, cy - 102f * unitScale)
                    lineTo(cx + 4.2f * unitScale, cy - 102f * unitScale)
                    close()
                }
                drawPath(
                    path = peakPath,
                    color = colorScheme.tertiary,
                )
            }
        }

        // 6. Tapered Analog Galvanometer Needle & Hub
        val needleAngle = GAUGE_START_FROM_TOP + animatedRatio * GAUGE_TOTAL_SWEEP_DEG
        rotate(degrees = needleAngle, pivot = center) {
            val needlePath = Path().apply {
                moveTo(cx - 2.5f * unitScale, cy)
                lineTo(cx + 2.5f * unitScale, cy)
                lineTo(cx + 0.8f * unitScale, cy - 92f * unitScale)
                lineTo(cx - 0.8f * unitScale, cy - 92f * unitScale)
                close()
            }
            drawPath(
                path = needlePath,
                color = colorScheme.onSurface,
            )
        }

        drawCircle(
            color = colorScheme.surfaceContainerLowest,
            radius = 10f * unitScale,
            center = center,
        )
        drawCircle(
            color = colorScheme.primary,
            radius = 10f * unitScale,
            center = center,
            style = Stroke(width = 3f * unitScale),
        )
        drawCircle(
            color = colorScheme.primary,
            radius = 3.5f * unitScale,
            center = center,
        )
    }
}

