package com.aipos.chargewatt.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.meter.plugSourceLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryRoute(
    onOpenSession: (Long) -> Unit,
    onNavigateToMeter: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HistoryScreen(
        state = state,
        onEvent = viewModel::onEvent,
        onOpenSession = onOpenSession,
        onNavigateToMeter = onNavigateToMeter,
        modifier = modifier,
    )
}

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onEvent: (HistoryEvent) -> Unit,
    onOpenSession: (Long) -> Unit,
    onNavigateToMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Text(
            text = stringResource(R.string.history_title),
            style = MaterialTheme.typography.headlineMedium,
            color = colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        )

        if (!state.isLoading && state.sessions.isEmpty()) {
            HistoryEmptyState(
                onNavigateToMeter = onNavigateToMeter,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "lifetime_stats", contentType = "stats_header") {
                    LifetimeStatsStrip(stats = state.stats)
                    Spacer(modifier = Modifier.height(6.dp))
                }

                items(
                    items = state.sessions,
                    key = { it.id },
                    contentType = { "session_row" },
                ) { session ->
                    val onOpen = remember(session.id) { { onOpenSession(session.id) } }
                    val onDelete = remember(session.id) { { onEvent(HistoryEvent.RequestDelete(session.id)) } }
                    SessionHistoryItem(
                        session = session,
                        onClick = onOpen,
                        onRequestDelete = onDelete,
                    )
                }
            }
        }
    }

    if (state.pendingDeleteId != null) {
        AlertDialog(
            onDismissRequest = { onEvent(HistoryEvent.DismissDelete) },
            title = { Text(text = stringResource(R.string.history_delete_dialog_title)) },
            text = { Text(text = stringResource(R.string.history_delete_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = { onEvent(HistoryEvent.ConfirmDelete) },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(text = stringResource(R.string.action_confirm_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(HistoryEvent.DismissDelete) }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun LifetimeStatsStrip(
    stats: LifetimeStats,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(vertical = 14.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.history_stat_sessions),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stats.sessionCount.toString(),
                    style = mono.telemetryMedium,
                    color = colorScheme.onSurface,
                )
            }

            VerticalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxHeight(),
            )

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.history_stat_peak),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.meter_watts_format, stats.highestPeakWatts),
                    style = mono.telemetryMedium,
                    color = colorScheme.tertiary,
                )
            }

            VerticalDivider(
                color = colorScheme.outlineVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxHeight(),
            )

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.history_stat_energy),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1f %s",
                        stats.totalEnergyWh,
                        stringResource(R.string.meter_unit_wh),
                    ),
                    style = mono.telemetryMedium,
                    color = colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun SessionHistoryItem(
    session: ChargingSessionSummary,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val formattedDate = remember(session.startTimeEpochMs) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(session.startTimeEpochMs))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = formattedDate,
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface,
                        )
                        if (session.isActive) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colorScheme.tertiary)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.history_session_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onTertiary,
                                )
                            }
                        }
                    }
                    Text(
                        text = "${plugSourceLabel(session.plugSource)} • ${formatElapsed(session.durationSeconds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(onClick = onRequestDelete) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.action_delete),
                        tint = colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.history_level_delta,
                        session.startLevelPct,
                        session.endLevelPct,
                    ),
                    style = mono.telemetryMedium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.history_peak_chip, session.peakWatts),
                    style = mono.telemetryLabel,
                    color = colorScheme.tertiary,
                )
                Text(
                    text = stringResource(R.string.history_avg_chip, session.avgWatts),
                    style = mono.telemetryLabel,
                    color = colorScheme.primary,
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "%.2f %s",
                        session.accumulatedWh,
                        stringResource(R.string.meter_unit_wh),
                    ),
                    style = mono.telemetryLabel,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HistoryEmptyState(
    onNavigateToMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(colorScheme.surfaceContainerHigh),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_history_outlined),
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.history_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.history_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onNavigateToMeter,
            shape = CircleShape,
        ) {
            Text(text = stringResource(R.string.history_empty_cta))
        }
    }
}

