package com.aipos.chargewatt.ui.history

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.SessionDetailData
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.history.components.SessionDualCurveChart
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.meter.plugSourceLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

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
                        clipData = ClipData.newRawUri("", effect.uri)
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

@Composable
fun SessionDetailScreen(
    state: SessionDetailUiState,
    onEvent: (SessionDetailEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail = state.detail

    SessionDetailPane(
        detail = detail,
        temperatureUnit = state.temperatureUnit,
        highTempThresholdCelsius = state.highTempThresholdCelsius,
        showBackButton = true,
        onNavigateBack = onNavigateBack,
        onOpenEditTag = { onEvent(SessionDetailEvent.OpenEditTagDialog) },
        onExportCsv = { onEvent(SessionDetailEvent.ExportCsv) },
        onRequestDelete = { onEvent(SessionDetailEvent.RequestDelete) },
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    )

    if (state.showEditTagDialog && detail != null) {
        SessionTagDialog(
            initialTag = detail.session.chargerTag,
            initialNotes = detail.session.notes,
            recentTags = state.recentChargerTags,
            onDismiss = { onEvent(SessionDetailEvent.DismissEditTagDialog) },
            onSave = { tag, notes ->
                onEvent(SessionDetailEvent.SaveMetadata(chargerTag = tag, notes = notes))
            },
        )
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

/**
 * Reusable Session Detail pane shared between compact full-screen navigation (with Back button)
 * and wide-screen adaptive two-pane History layout (without Back button).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionDetailPane(
    detail: SessionDetailData?,
    temperatureUnit: TemperatureUnit,
    showBackButton: Boolean,
    onNavigateBack: () -> Unit,
    onOpenEditTag: () -> Unit,
    onExportCsv: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
    highTempThresholdCelsius: Int = 40,
    containerColor: Color = MaterialTheme.colorScheme.surface,
) {
    val colorScheme = MaterialTheme.colorScheme

    Column(modifier = modifier) {
        if (showBackButton) {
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
                        DetailActionIcons(
                            onOpenEditTag = onOpenEditTag,
                            onExportCsv = onExportCsv,
                            onRequestDelete = onRequestDelete,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = containerColor,
                ),
            )
        } else if (detail != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.session_detail_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DetailActionIcons(
                        onOpenEditTag = onOpenEditTag,
                        onExportCsv = onExportCsv,
                        onRequestDelete = onRequestDelete,
                    )
                }
            }
        }

        if (detail != null) {
            val session = detail.session
            val liveElapsedSeconds by produceState(
                initialValue = session.durationSecondsAt(System.currentTimeMillis()),
                key1 = session.id,
                key2 = session.isActive,
                key3 = session.endTimeEpochMs,
            ) {
                value = session.durationSecondsAt(System.currentTimeMillis())
                if (session.isActive) {
                    while (true) {
                        delay(1_000L)
                        value = session.durationSecondsAt(System.currentTimeMillis())
                    }
                }
            }
            val formattedDate = remember(session.startTimeEpochMs) {
                DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT)
                    .format(Date(session.startTimeEpochMs))
            }
            val tempUnitStr = stringResource(
                if (temperatureUnit == TemperatureUnit.CELSIUS) R.string.meter_unit_celsius
                else R.string.meter_unit_fahrenheit
            )
            val maxTempFormatted = PowerCalculator.formatTemperature(
                session.maxTempCelsius,
                temperatureUnit,
            )
            val thresholdFormatted = PowerCalculator.formatTemperatureWithUnit(
                highTempThresholdCelsius.toDouble(),
                temperatureUnit,
            )
            val analytics = remember(detail.samples, session, highTempThresholdCelsius) {
                PowerCalculator.computeSessionAnalytics(
                    samples = detail.samples,
                    sessionStartEpochMs = session.startTimeEpochMs,
                    sessionEndEpochMs = session.endTimeEpochMs,
                    startLevelPct = session.startLevelPct,
                    endLevelPct = session.endLevelPct,
                    thermalThresholdCelsius = highTempThresholdCelsius.toDouble(),
                    sessionType = session.sessionType,
                )
            }
            val isDischarge = session.sessionType == SessionType.DISCHARGE
            val cardColor = if (showBackButton) {
                colorScheme.surfaceContainerLow
            } else {
                colorScheme.surfaceContainer
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.format_two_part_bullet,
                        formattedDate,
                        if (isDischarge) {
                            stringResource(R.string.history_session_type_discharge)
                        } else {
                            plugSourceLabel(session.plugSource)
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )

                // Charger / Cable Tag & Notes Interactive Surface
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenEditTag)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_label),
                            contentDescription = null,
                            tint = if (session.chargerTag != null) colorScheme.primary else colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.session_tag_section_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = session.chargerTag ?: stringResource(R.string.session_tag_add_prompt),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (session.chargerTag != null) colorScheme.onSurface else colorScheme.primary,
                            )
                            if (!session.notes.isNullOrBlank()) {
                                Text(
                                    text = session.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Concentric outer 20dp surface around 12dp inner chart plot (20 - 12 = 8..16dp concentric rhythm)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cardColor,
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
                                if (analytics.warmThrottleSeconds > 0L ||
                                    session.maxTempCelsius >= highTempThresholdCelsius
                                ) {
                                    ChartLegendDot(
                                        color = colorScheme.error.copy(alpha = 0.7f),
                                        label = stringResource(
                                            R.string.session_detail_legend_thermal_zone,
                                            thresholdFormatted,
                                        ),
                                    )
                                }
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
                                sessionStartEpochMs = session.startTimeEpochMs,
                                temperatureUnit = temperatureUnit,
                                thermalThresholdCelsius = highTempThresholdCelsius.toDouble(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // Session Summary Metrics Table
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardColor,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_peak_power),
                            value = stringResource(R.string.meter_watts_format, session.peakWatts),
                            valueColor = colorScheme.tertiary,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_avg_power),
                            value = stringResource(R.string.meter_watts_format, session.avgWatts),
                            valueColor = colorScheme.primary,
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(
                                if (isDischarge) R.string.session_detail_energy_used else R.string.session_detail_energy
                            ),
                            value = String.format(
                                Locale.US,
                                "%.2f %s",
                                session.accumulatedWh,
                                stringResource(R.string.meter_unit_wh),
                            ),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_charge_range),
                            value = stringResource(
                                R.string.history_level_delta,
                                session.startLevelPct,
                                session.endLevelPct,
                            ),
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_max_temp),
                            value = String.format(Locale.US, "%.1f %s", maxTempFormatted, tempUnitStr),
                            valueColor = if (session.maxTempCelsius >= highTempThresholdCelsius) {
                                colorScheme.error
                            } else {
                                colorScheme.onSurface
                            },
                        )
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_time_above_temp, thresholdFormatted),
                            value = if (analytics.warmThrottleSeconds > 0L) {
                                formatElapsed(analytics.warmThrottleSeconds)
                            } else {
                                stringResource(R.string.session_detail_time_above_temp_none)
                            },
                            valueColor = if (analytics.warmThrottleSeconds > 0L) {
                                colorScheme.error
                            } else {
                                ChargeWattThemeExtras.extendedColors.success
                            },
                        )
                        if (analytics.chargeRatePctPer10Min != null) {
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                            DetailMetricRow(
                                label = stringResource(R.string.session_detail_charge_rate),
                                value = stringResource(
                                    R.string.session_detail_charge_rate_format,
                                    analytics.chargeRatePctPer10Min,
                                ),
                                valueColor = colorScheme.primary,
                            )
                        }
                        if (analytics.drainRatePctPerHour != null) {
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                            DetailMetricRow(
                                label = stringResource(R.string.session_detail_drain_rate),
                                value = stringResource(
                                    R.string.session_detail_drain_rate_format,
                                    analytics.drainRatePctPerHour,
                                ),
                                valueColor = colorScheme.tertiary,
                            )
                        }
                        if (session.deepSleepRatio != null) {
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                            DetailMetricRow(
                                label = stringResource(R.string.session_detail_deep_sleep),
                                value = String.format(
                                    Locale.US,
                                    "%.1f%%",
                                    (session.deepSleepRatio * 100.0).coerceIn(0.0, 100.0),
                                ),
                                valueColor = ChargeWattThemeExtras.extendedColors.success,
                            )
                        }
                        HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        DetailMetricRow(
                            label = stringResource(R.string.session_detail_duration),
                            value = formatElapsed(liveElapsedSeconds),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DetailActionIcons(
    onOpenEditTag: () -> Unit,
    onExportCsv: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    IconButton(onClick = onOpenEditTag) {
        Icon(
            painter = painterResource(R.drawable.ic_edit),
            contentDescription = stringResource(R.string.session_tag_edit_action),
        )
    }
    IconButton(onClick = onExportCsv) {
        Icon(
            painter = painterResource(R.drawable.ic_share),
            contentDescription = stringResource(R.string.action_share_csv),
        )
    }
    IconButton(onClick = onRequestDelete) {
        Icon(
            painter = painterResource(R.drawable.ic_delete),
            contentDescription = stringResource(R.string.action_delete),
        )
    }
}

@Composable
internal fun SessionTagDialog(
    initialTag: String?,
    initialNotes: String?,
    recentTags: List<String>,
    onDismiss: () -> Unit,
    onSave: (String?, String?) -> Unit,
) {
    var tagInput by rememberSaveable(initialTag) { mutableStateOf(initialTag.orEmpty()) }
    var notesInput by rememberSaveable(initialNotes) { mutableStateOf(initialNotes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.session_tag_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it.take(60) },
                    label = { Text(text = stringResource(R.string.session_tag_field_label)) },
                    placeholder = { Text(text = stringResource(R.string.session_tag_field_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (recentTags.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.session_tag_recent_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            recentTags.forEach { suggestion ->
                                SuggestionChip(
                                    onClick = { tagInput = suggestion },
                                    label = {
                                        Text(
                                            text = suggestion,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it.take(180) },
                    label = { Text(text = stringResource(R.string.session_notes_field_label)) },
                    placeholder = { Text(text = stringResource(R.string.session_notes_field_hint)) },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        tagInput.trim().takeIf { it.isNotEmpty() },
                        notesInput.trim().takeIf { it.isNotEmpty() },
                    )
                },
            ) {
                Text(text = stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
    )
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
