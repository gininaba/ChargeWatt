package com.aipos.chargewatt.ui.history

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.TelemetryPoint
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.meter.plugSourceLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

@Composable
fun SessionDetailRoute(
    snackbarHostState: SnackbarHostState,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SessionDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SessionDetailEffect.ShareCsv -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_STREAM, effect.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(
                            shareIntent,
                            resources.getString(R.string.session_export_chooser),
                        )
                    )
                }
                is SessionDetailEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                SessionDetailEffect.NavigateBack -> onNavigateBack()
            }
        }
    }

    SessionDetailScreen(
        state = state,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailScreen(
    state: SessionDetailUiState,
    onEvent: (SessionDetailEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val detail = state.detail

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.session_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            navigationIcon = {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.action_back),
                    )
                }
            },
            actions = {
                if (detail != null) {
                    IconButton(onClick = { onEvent(SessionDetailEvent.ExportCsv) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_share),
                            contentDescription = stringResource(R.string.action_share_csv),
                        )
                    }
                    IconButton(onClick = { onEvent(SessionDetailEvent.RequestDelete) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.action_delete),
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        if (detail != null) {
            val session = detail.session
            val formattedDate = remember(session.startTimeEpochMs) {
                DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT)
                    .format(Date(session.startTimeEpochMs))
            }
            val tempUnitStr = stringResource(
                if (state.temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
                else R.string.meter_unit_fahrenheit
            )
            val maxTempFormatted = PowerCalculator.formatTemperature(
                session.maxTempCelsius,
                state.temperatureUnit,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "$formattedDate • ${plugSourceLabel(session.plugSource)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )

                // Power & Thermal Time-Series Curve Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.session_detail_chart_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ChartLegendDot(
                                    color = colorScheme.primary,
                                    label = stringResource(R.string.session_detail_legend_watts),
                                )
                                ChartLegendDot(
                                    color = colorScheme.tertiary,
                                    label = stringResource(
                                        R.string.session_detail_legend_temp,
                                        tempUnitStr,
                                    ),
                                )
                            }
                        }

                        if (detail.samples.size < 2) {
                            Text(
                                text = stringResource(R.string.session_detail_samples_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        } else {
                            SessionDualCurveChart(
                                samples = detail.samples,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colorScheme.surfaceContainerLow)
                                    .padding(12.dp),
                            )
                        }
                    }
                }

                // Session Summary Metrics Table (Clean single surface, zero card-per-row clutter)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_peak_power),
                            value = stringResource(R.string.meter_watts_format, session.peakWatts),
                            valueColor = colorScheme.tertiary,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.3f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_avg_power),
                            value = stringResource(R.string.meter_watts_format, session.avgWatts),
                            valueColor = colorScheme.primary,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.3f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_energy),
                            value = String.format(
                                Locale.US,
                                "%.2f %s",
                                session.accumulatedWh,
                                stringResource(R.string.meter_unit_wh),
                            ),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.3f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_charge_range),
                            value = stringResource(
                                R.string.history_level_delta,
                                session.startLevelPct,
                                session.endLevelPct,
                            ),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.3f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_max_temp),
                            value = String.format(Locale.US, "%.1f %s", maxTempFormatted, tempUnitStr),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.3f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_duration),
                            value = formatElapsed(session.durationSeconds),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (state.showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { onEvent(SessionDetailEvent.DismissDelete) },
            title = { Text(text = stringResource(R.string.history_delete_dialog_title)) },
            text = { Text(text = stringResource(R.string.history_delete_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = { onEvent(SessionDetailEvent.ConfirmDelete) },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(text = stringResource(R.string.action_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(SessionDetailEvent.DismissDelete) }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ChartLegendDot(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SessionDualCurveChart(
    samples: List<TelemetryPoint>,
    modifier: Modifier = Modifier,
) {
    val wattColor = MaterialTheme.colorScheme.primary
    val tempColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Canvas(modifier = modifier) {
        // Horizontal reference guides
        for (i in 1..3) {
            val y = size.height * (i / 4f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
        }

        val maxW = max(samples.maxOf { it.watts }, 5.0) * 1.1
        val minT = samples.minOf { it.tempCelsius } - 2.0
        val maxT = max(samples.maxOf { it.tempCelsius } + 2.0, minT + 5.0)
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

        val wattPath = Path()
        val tempPath = Path()

        samples.forEachIndexed { idx, pt ->
            val x = idx * stepX
            val wy = size.height * (1f - (pt.watts / maxW).toFloat().coerceIn(0f, 1f))
            val ty = size.height * (1f - ((pt.tempCelsius - minT) / (maxT - minT)).toFloat().coerceIn(0f, 1f))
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
    }
}

@Composable
private fun DetailMetricRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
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
            style = ChargeWattThemeExtras.monoTypography.telemetryMedium,
            color = valueColor,
        )
    }
}

