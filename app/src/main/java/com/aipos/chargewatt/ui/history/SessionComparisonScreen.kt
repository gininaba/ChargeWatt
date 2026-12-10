package com.aipos.chargewatt.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.history.components.SessionComparisonChart
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.meter.plugSourceLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SessionComparisonRoute(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SessionComparisonViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SessionComparisonScreen(
        state = state,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionComparisonScreen(
    state: SessionComparisonUiState,
    onEvent: (SessionComparisonEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val sessionA = state.sessionA
    val sessionB = state.sessionB

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.comparison_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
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
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        if (!state.isLoading && (sessionA == null || sessionB == null)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.comparison_missing_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.comparison_missing_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (sessionA != null && sessionB != null) {
            val tempUnitStr = stringResource(
                if (state.temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
                else R.string.meter_unit_fahrenheit,
            )
            val maxTempA = PowerCalculator.formatTemperature(
                sessionA.session.maxTempCelsius,
                state.temperatureUnit,
            )
            val maxTempB = PowerCalculator.formatTemperature(
                sessionB.session.maxTempCelsius,
                state.temperatureUnit,
            )
            val nowMs by produceState(
                initialValue = System.currentTimeMillis(),
                key1 = sessionA.session.isActive,
                key2 = sessionB.session.isActive,
            ) {
                value = System.currentTimeMillis()
                if (sessionA.session.isActive || sessionB.session.isActive) {
                    while (true) {
                        delay(1_000L)
                        value = System.currentTimeMillis()
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Header comparison pair cards
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ComparisonSessionHeaderCard(
                        badge = stringResource(R.string.comparison_badge_a),
                        badgeContainer = colorScheme.primary,
                        badgeContent = colorScheme.onPrimary,
                        session = sessionA.session,
                        modifier = Modifier.weight(1f),
                    )
                    ComparisonSessionHeaderCard(
                        badge = stringResource(R.string.comparison_badge_b),
                        badgeContainer = colorScheme.tertiary,
                        badgeContent = colorScheme.onTertiary,
                        session = sessionB.session,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Metric switcher (Power W vs Temperature)
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ComparisonMetric.entries.forEachIndexed { index, metric ->
                        SegmentedButton(
                            selected = state.metric == metric,
                            onClick = { onEvent(SessionComparisonEvent.SelectMetric(metric)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ComparisonMetric.entries.size,
                            ),
                            icon = {},
                            modifier = Modifier.heightIn(min = 48.dp),
                            label = {
                                Text(
                                    text = stringResource(
                                        when (metric) {
                                            ComparisonMetric.POWER -> R.string.comparison_metric_power
                                            ComparisonMetric.TEMPERATURE -> R.string.comparison_metric_temp
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                // Overlay Chart Card (20dp outer concentric around 12dp inner plot)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colorScheme.surfaceContainerLow,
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
                                text = stringResource(R.string.comparison_chart_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ComparisonLegendPill(
                                    color = colorScheme.primary,
                                    label = stringResource(R.string.comparison_badge_a),
                                )
                                ComparisonLegendPill(
                                    color = colorScheme.tertiary,
                                    label = stringResource(R.string.comparison_badge_b),
                                )
                            }
                        }

                        if (sessionA.samples.size < 2 && sessionB.samples.size < 2) {
                            Text(
                                text = stringResource(R.string.session_detail_samples_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp),
                            )
                        } else {
                            SessionComparisonChart(
                                sessionA = sessionA,
                                sessionB = sessionB,
                                metric = state.metric,
                                temperatureUnit = state.temperatureUnit,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // Side-by-Side Benchmark Table
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.comparison_benchmark_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                                modifier = Modifier.weight(1.2f),
                            )
                            Text(
                                text = stringResource(R.string.comparison_badge_a),
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.primary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.9f),
                            )
                            Text(
                                text = stringResource(R.string.comparison_badge_b),
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.tertiary,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(0.9f),
                            )
                        }

                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.45f))

                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_peak_power),
                            valueA = stringResource(R.string.meter_watts_format, sessionA.session.peakWatts),
                            valueB = stringResource(R.string.meter_watts_format, sessionB.session.peakWatts),
                            highlightA = sessionA.session.peakWatts > sessionB.session.peakWatts,
                            highlightB = sessionB.session.peakWatts > sessionA.session.peakWatts,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_avg_power),
                            valueA = stringResource(R.string.meter_watts_format, sessionA.session.avgWatts),
                            valueB = stringResource(R.string.meter_watts_format, sessionB.session.avgWatts),
                            highlightA = sessionA.session.avgWatts > sessionB.session.avgWatts,
                            highlightB = sessionB.session.avgWatts > sessionA.session.avgWatts,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_energy),
                            valueA = String.format(
                                Locale.US,
                                "%.2f %s",
                                sessionA.session.accumulatedWh,
                                stringResource(R.string.meter_unit_wh),
                            ),
                            valueB = String.format(
                                Locale.US,
                                "%.2f %s",
                                sessionB.session.accumulatedWh,
                                stringResource(R.string.meter_unit_wh),
                            ),
                            highlightA = sessionA.session.accumulatedWh > sessionB.session.accumulatedWh,
                            highlightB = sessionB.session.accumulatedWh > sessionA.session.accumulatedWh,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        val gainA = (sessionA.session.endLevelPct - sessionA.session.startLevelPct).coerceAtLeast(0)
                        val gainB = (sessionB.session.endLevelPct - sessionB.session.startLevelPct).coerceAtLeast(0)
                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_soc_gain),
                            valueA = "+$gainA%",
                            valueB = "+$gainB%",
                            highlightA = gainA > gainB,
                            highlightB = gainB > gainA,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_duration),
                            valueA = formatElapsed(sessionA.session.durationSecondsAt(nowMs)),
                            valueB = formatElapsed(sessionB.session.durationSecondsAt(nowMs)),
                            highlightA = false,
                            highlightB = false,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))

                        ComparisonMetricRow(
                            label = stringResource(R.string.comparison_row_max_temp),
                            valueA = String.format(Locale.US, "%.1f %s", maxTempA, tempUnitStr),
                            valueB = String.format(Locale.US, "%.1f %s", maxTempB, tempUnitStr),
                            // Lower peak temp is better thermally
                            highlightA = sessionA.session.maxTempCelsius < sessionB.session.maxTempCelsius,
                            highlightB = sessionB.session.maxTempCelsius < sessionA.session.maxTempCelsius,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ComparisonSessionHeaderCard(
    badge: String,
    badgeContainer: Color,
    badgeContent: Color,
    session: ChargingSessionSummary,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val formattedDate = remember(session.startTimeEpochMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(session.startTimeEpochMs))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(badgeContainer),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeContent,
                    )
                }
                Text(
                    text = session.chargerTag ?: formattedDate,
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(
                    R.string.format_two_part_bullet,
                    plugSourceLabel(session.plugSource),
                    stringResource(
                        R.string.history_level_delta,
                        session.startLevelPct,
                        session.endLevelPct,
                    ),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (session.chargerTag != null) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ComparisonLegendPill(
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
private fun ComparisonMetricRow(
    label: String,
    valueA: String,
    valueB: String,
    highlightA: Boolean,
    highlightB: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.2f),
        )
        Text(
            text = valueA,
            style = mono.telemetryMedium,
            color = if (highlightA) colorScheme.primary else colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f),
        )
        Text(
            text = valueB,
            style = mono.telemetryMedium,
            color = if (highlightB) colorScheme.tertiary else colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f),
        )
    }
}
