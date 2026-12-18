package com.aipos.chargewatt.ui.history

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipos.chargewatt.R
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargerBenchmarkEntry
import com.aipos.chargewatt.domain.model.ChargingSessionSummary
import com.aipos.chargewatt.domain.model.LifetimeStats
import com.aipos.chargewatt.domain.model.SessionType
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.ui.meter.formatElapsed
import com.aipos.chargewatt.ui.meter.plugSourceLabel
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryRoute(
    snackbarHostState: SnackbarHostState,
    isWideScreen: Boolean,
    onOpenSession: (Long) -> Unit,
    onOpenComparison: (Long, Long) -> Unit,
    onNavigateToMeter: () -> Unit,
    modifier: Modifier = Modifier,
    initialSelectedSessionId: Long? = null,
    onConsumeInitialSelectedSession: () -> Unit = {},
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onEvent(HistoryEvent.ImportFullJsonBackup(uri))
        }
    }

    LaunchedEffect(initialSelectedSessionId) {
        if (initialSelectedSessionId != null) {
            viewModel.onEvent(HistoryEvent.SelectSession(initialSelectedSessionId))
            onConsumeInitialSelectedSession()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is HistoryEffect.ShareFile -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = effect.mimeType
                        putExtra(Intent.EXTRA_STREAM, effect.uri)
                        clipData = ClipData.newRawUri("", effect.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(
                            shareIntent,
                            resources.getString(effect.chooserTitleRes),
                        )
                    )
                }
                is HistoryEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                is HistoryEffect.ShowImportResult -> {
                    val result = effect.result
                    val message = when {
                        result.importedCount == 0 && result.skippedDuplicates == 0 ->
                            resources.getString(R.string.history_import_empty_file)
                        result.importedCount == 0 ->
                            resources.getQuantityString(
                                R.plurals.history_import_all_duplicates,
                                result.skippedDuplicates,
                                result.skippedDuplicates,
                            )
                        result.skippedDuplicates > 0 ->
                            resources.getQuantityString(
                                R.plurals.history_import_success_with_skipped,
                                result.importedCount,
                                result.importedCount,
                                result.skippedDuplicates,
                            )
                        else ->
                            resources.getQuantityString(
                                R.plurals.history_import_success,
                                result.importedCount,
                                result.importedCount,
                            )
                    }
                    snackbarHostState.showSnackbar(message)
                }
            }
        }
    }

    HistoryScreen(
        state = state,
        isWideScreen = isWideScreen,
        onEvent = viewModel::onEvent,
        onRequestImportJson = {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        },
        onOpenSession = onOpenSession,
        onOpenComparison = { idA, idB ->
            viewModel.onEvent(HistoryEvent.ToggleCompareMode)
            onOpenComparison(idA, idB)
        },
        onNavigateToMeter = onNavigateToMeter,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    isWideScreen: Boolean,
    onEvent: (HistoryEvent) -> Unit,
    onRequestImportJson: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onOpenComparison: (Long, Long) -> Unit,
    onNavigateToMeter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    var showExportMenu by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
            },
            actions = {
                if (state.sessions.size >= 2) {
                    IconButton(onClick = { onEvent(HistoryEvent.ToggleCompareMode) }) {
                        Icon(
                            painter = painterResource(
                                if (state.isCompareMode) R.drawable.ic_close else R.drawable.ic_compare,
                            ),
                            contentDescription = stringResource(
                                if (state.isCompareMode) R.string.history_compare_exit else R.string.history_compare_action,
                            ),
                            tint = if (state.isCompareMode) colorScheme.primary else colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showExportMenu = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = stringResource(R.string.history_export_menu),
                            tint = colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = showExportMenu,
                        onDismissRequest = { showExportMenu = false },
                    ) {
                        if (state.sessions.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.history_export_all_csv)) },
                                onClick = {
                                    showExportMenu = false
                                    onEvent(HistoryEvent.ExportAllSummaryCsv)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.history_export_full_json)) },
                                onClick = {
                                    showExportMenu = false
                                    onEvent(HistoryEvent.ExportFullJsonBackup)
                                },
                            )
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                        DropdownMenuItem(
                            text = { Text(text = stringResource(R.string.history_import_json)) },
                            onClick = {
                                showExportMenu = false
                                onRequestImportJson()
                            },
                        )
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colorScheme.surface,
            ),
        )

        AnimatedVisibility(visible = state.isCompareMode) {
            val selectedCount = state.compareSelectedIds.size
            Surface(
                color = colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedCount == 2) {
                            stringResource(R.string.history_compare_banner_ready)
                        } else {
                            stringResource(R.string.history_compare_banner_pick_two, selectedCount)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = {
                            if (state.compareSelectedIds.size == 2) {
                                onOpenComparison(
                                    state.compareSelectedIds[0],
                                    state.compareSelectedIds[1],
                                )
                            }
                        },
                        enabled = selectedCount == 2,
                    ) {
                        Text(text = stringResource(R.string.history_compare_go))
                    }
                }
            }
        }

        val contentModifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .let { if (isWideScreen) it.navigationBarsPadding() else it }

        if (!state.isLoading && state.sessions.isEmpty()) {
            HistoryEmptyState(
                onNavigateToMeter = onNavigateToMeter,
                onRequestImportJson = onRequestImportJson,
                modifier = contentModifier.padding(horizontal = 24.dp),
            )
        } else if (isWideScreen) {
            // Adaptive Two-Pane List-Detail layout (>= 720dp)
            Row(
                modifier = contentModifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                HistorySessionList(
                    state = state,
                    isTwoPane = true,
                    onEvent = onEvent,
                    onSessionClicked = { id ->
                        if (state.isCompareMode) {
                            onEvent(HistoryEvent.ToggleCompareSelection(id))
                        } else {
                            onEvent(HistoryEvent.SelectSession(id))
                        }
                    },
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight(),
                )

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight()
                        .padding(bottom = 16.dp),
                ) {
                    val selectedDetail = state.selectedDetail
                    if (selectedDetail != null) {
                        SessionDetailPane(
                            detail = selectedDetail,
                            temperatureUnit = state.temperatureUnit,
                            highTempThresholdCelsius = state.highTempThresholdCelsius,
                            showBackButton = false,
                            onNavigateBack = {},
                            onOpenEditTag = { onEvent(HistoryEvent.OpenSelectedEditTagDialog) },
                            onExportCsv = { onEvent(HistoryEvent.ExportSelectedCsv) },
                            onRequestDelete = { onEvent(HistoryEvent.RequestDelete(selectedDetail.session.id)) },
                            containerColor = colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        HistoryDetailPlaceholder(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                        )
                    }
                }
            }
        } else {
            HistorySessionList(
                state = state,
                isTwoPane = false,
                onEvent = onEvent,
                onSessionClicked = { id ->
                    if (state.isCompareMode) {
                        onEvent(HistoryEvent.ToggleCompareSelection(id))
                    } else {
                        onOpenSession(id)
                    }
                },
                modifier = contentModifier,
            )
        }
    }

    if (state.showEditTagDialog && state.selectedDetail != null) {
        SessionTagDialog(
            initialTag = state.selectedDetail.session.chargerTag,
            initialNotes = state.selectedDetail.session.notes,
            recentTags = state.recentChargerTags,
            onDismiss = { onEvent(HistoryEvent.DismissSelectedEditTagDialog) },
            onSave = { tag, notes ->
                onEvent(HistoryEvent.SaveSelectedMetadata(chargerTag = tag, notes = notes))
            },
        )
    }

    if (state.showLeaderboardSheet && state.chargerLeaderboard.isNotEmpty()) {
        ChargerLeaderboardSheet(
            entries = state.chargerLeaderboard,
            temperatureUnit = state.temperatureUnit,
            onSelectCharger = { tag ->
                onEvent(HistoryEvent.DismissLeaderboard)
                onEvent(HistoryEvent.SelectTagFilter(tag))
            },
            onDismiss = { onEvent(HistoryEvent.DismissLeaderboard) },
        )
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
private fun HistorySessionList(
    state: HistoryUiState,
    isTwoPane: Boolean,
    onEvent: (HistoryEvent) -> Unit,
    onSessionClicked: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = if (isTwoPane) 0.dp else 16.dp,
            end = if (isTwoPane) 0.dp else 16.dp,
            top = 4.dp,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "lifetime_stats", contentType = "stats_header") {
            LifetimeStatsStrip(stats = state.stats)
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (state.chargerLeaderboard.isNotEmpty()) {
            item(key = "charger_leaderboard", contentType = "leaderboard_banner") {
                ChargerLeaderboardBanner(
                    topEntry = state.chargerLeaderboard.first(),
                    totalChargers = state.chargerLeaderboard.size,
                    onClick = { onEvent(HistoryEvent.OpenLeaderboard) },
                )
            }
        }

        if (state.hasDischargeSessions) {
            item(key = "type_filters", contentType = "type_filter_bar") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SessionTypeFilter.entries.forEachIndexed { index, filter ->
                        val labelRes = when (filter) {
                            SessionTypeFilter.ALL -> R.string.history_filter_all
                            SessionTypeFilter.CHARGING -> R.string.history_filter_charging
                            SessionTypeFilter.DISCHARGE -> R.string.history_filter_discharge
                        }
                        SegmentedButton(
                            selected = state.selectedTypeFilter == filter,
                            onClick = { onEvent(HistoryEvent.SelectTypeFilter(filter)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = SessionTypeFilter.entries.size,
                            ),
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (state.availableTags.size >= 2 && state.selectedTypeFilter != SessionTypeFilter.DISCHARGE) {
            item(key = "tag_filters", contentType = "tag_filter_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.availableTags.forEach { tag ->
                        val isSelected = state.selectedTagFilter == tag
                        FilterChip(
                            selected = isSelected,
                            onClick = { onEvent(HistoryEvent.SelectTagFilter(tag)) },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_label),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }

        items(
            items = state.visibleSessions,
            key = { it.id },
            contentType = { "session_row" },
        ) { session ->
            val onOpen = remember(session.id, state.isCompareMode) { { onSessionClicked(session.id) } }
            val onDelete = remember(session.id) { { onEvent(HistoryEvent.RequestDelete(session.id)) } }
            val compareIndex = if (state.isCompareMode) {
                state.compareSelectedIds.indexOf(session.id)
            } else {
                -1
            }
            SessionHistoryItem(
                session = session,
                isSelected = (isTwoPane && !state.isCompareMode && session.id == state.selectedSessionId) ||
                    compareIndex >= 0,
                compareBadgeIndex = compareIndex,
                isCompareMode = state.isCompareMode,
                onClick = onOpen,
                onRequestDelete = onDelete,
            )
        }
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
        color = colorScheme.surfaceContainer,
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
                color = colorScheme.outlineVariant.copy(alpha = 0.4f),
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
                color = colorScheme.outlineVariant.copy(alpha = 0.4f),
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
    isSelected: Boolean,
    compareBadgeIndex: Int,
    isCompareMode: Boolean,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val formattedDate = remember(session.startTimeEpochMs) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(session.startTimeEpochMs))
    }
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
    val containerColor = if (isSelected) {
        colorScheme.secondaryContainer
    } else {
        colorScheme.surfaceContainerLow
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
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
                    val sourceOrTypeLabel = if (session.sessionType == SessionType.DISCHARGE) {
                        stringResource(R.string.history_session_type_discharge)
                    } else {
                        plugSourceLabel(session.plugSource)
                    }
                    Text(
                        text = stringResource(
                            R.string.format_two_part_bullet,
                            sourceOrTypeLabel,
                            formatElapsed(liveElapsedSeconds),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    if (!session.chargerTag.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colorScheme.primaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_label),
                                contentDescription = null,
                                tint = colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = session.chargerTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (isCompareMode) {
                    val badgeContainer = when (compareBadgeIndex) {
                        0 -> colorScheme.primary
                        1 -> colorScheme.tertiary
                        else -> colorScheme.surfaceContainerHighest
                    }
                    val badgeContent = when (compareBadgeIndex) {
                        0 -> colorScheme.onPrimary
                        1 -> colorScheme.onTertiary
                        else -> colorScheme.onSurfaceVariant
                    }
                    val badgeLabel = when (compareBadgeIndex) {
                        0 -> stringResource(R.string.comparison_badge_a)
                        1 -> stringResource(R.string.comparison_badge_b)
                        else -> ""
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(badgeContainer),
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeContent,
                        )
                    }
                } else {
                    IconButton(onClick = onRequestDelete) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.action_delete),
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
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
private fun HistoryDetailPlaceholder(
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_history_outlined),
            contentDescription = null,
            tint = colorScheme.primary,
            modifier = Modifier.size(32.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.history_detail_placeholder_title),
            style = MaterialTheme.typography.titleMedium,
            color = colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.history_detail_placeholder_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HistoryEmptyState(
    onNavigateToMeter: () -> Unit,
    onRequestImportJson: () -> Unit,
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
        Spacer(modifier = Modifier.height(8.dp))
        FilledTonalButton(
            onClick = onRequestImportJson,
            shape = CircleShape,
        ) {
            Text(text = stringResource(R.string.history_import_json))
        }
    }
}

@Composable
private fun ChargerLeaderboardBanner(
    topEntry: ChargerBenchmarkEntry,
    totalChargers: Int,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colorScheme.primaryContainer),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_electric_bolt),
                    contentDescription = null,
                    tint = colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.history_leaderboard_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.history_leaderboard_subtitle,
                        totalChargers,
                        totalChargers,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.widthIn(max = 116.dp),
            ) {
                Text(
                    text = stringResource(R.string.history_avg_chip, topEntry.avgWatts),
                    style = mono.telemetryLabel,
                    color = colorScheme.primary,
                )
                Text(
                    text = topEntry.chargerTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChargerLeaderboardSheet(
    entries: List<ChargerBenchmarkEntry>,
    temperatureUnit: TemperatureUnit,
    onSelectCharger: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val mono = ChargeWattThemeExtras.monoTypography
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 560.dp,
        sheetGesturesEnabled = false,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.history_leaderboard_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.history_leaderboard_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_close_sheet),
                        tint = colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(weight = 1f, fill = false),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCharger(entry.chargerTag) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (index == 0) colorScheme.primaryContainer
                                        else colorScheme.surfaceContainerHighest
                                    ),
                            ) {
                                Text(
                                    text = stringResource(R.string.history_leaderboard_rank, index + 1),
                                    style = mono.telemetryLabel,
                                    color = if (index == 0) colorScheme.onPrimaryContainer
                                    else colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = entry.chargerTag,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.format_two_part_bullet,
                                        pluralStringResource(
                                            R.plurals.history_leaderboard_sessions_count,
                                            entry.sessionCount,
                                            entry.sessionCount,
                                        ),
                                        stringResource(
                                            R.string.history_leaderboard_avg_temp,
                                            PowerCalculator.formatTemperatureWithUnit(
                                                entry.avgMaxTempCelsius,
                                                temperatureUnit,
                                            ),
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = stringResource(R.string.history_avg_chip, entry.avgWatts),
                                    style = mono.telemetryMedium,
                                    color = colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.history_peak_chip, entry.peakWatts),
                                    style = mono.telemetryLabel,
                                    color = colorScheme.tertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
