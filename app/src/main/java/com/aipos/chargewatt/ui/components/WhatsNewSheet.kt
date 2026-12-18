package com.aipos.chargewatt.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aipos.chargewatt.BuildConfig
import com.aipos.chargewatt.R
import com.aipos.chargewatt.ui.theme.ChargeWattThemeExtras

enum class WhatsNewTone {
    PRIMARY,
    SECONDARY,
    TERTIARY,
    ERROR,
}

@Immutable
data class WhatsNewItem(
    @param:DrawableRes val iconRes: Int,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val tone: WhatsNewTone,
)

object WhatsNewCatalog {
    /**
     * Increment this monotonically whenever shipping a release with new highlights
     * so returning users see the What's New sheet once.
     */
    const val CURRENT_RELEASE_ID = 3

    val items: List<WhatsNewItem> = listOf(
        WhatsNewItem(
            iconRes = R.drawable.ic_drain_filled,
            titleRes = R.string.whats_new_item_drain_title,
            descriptionRes = R.string.whats_new_item_drain_desc,
            tone = WhatsNewTone.PRIMARY,
        ),
        WhatsNewItem(
            iconRes = R.drawable.ic_pip_overlay,
            titleRes = R.string.whats_new_item_overlay_title,
            descriptionRes = R.string.whats_new_item_overlay_desc,
            tone = WhatsNewTone.TERTIARY,
        ),
        WhatsNewItem(
            iconRes = R.drawable.ic_battery_saver_filled,
            titleRes = R.string.whats_new_item_wear_title,
            descriptionRes = R.string.whats_new_item_wear_desc,
            tone = WhatsNewTone.PRIMARY,
        ),
        WhatsNewItem(
            iconRes = R.drawable.ic_history_filled,
            titleRes = R.string.whats_new_item_discharge_title,
            descriptionRes = R.string.whats_new_item_discharge_desc,
            tone = WhatsNewTone.SECONDARY,
        ),
        WhatsNewItem(
            iconRes = R.drawable.ic_thermostat,
            titleRes = R.string.whats_new_item_safety_decoupled_title,
            descriptionRes = R.string.whats_new_item_safety_decoupled_desc,
            tone = WhatsNewTone.ERROR,
        ),
        WhatsNewItem(
            iconRes = R.drawable.ic_bolt,
            titleRes = R.string.whats_new_item_fast_launch_title,
            descriptionRes = R.string.whats_new_item_fast_launch_desc,
            tone = WhatsNewTone.SECONDARY,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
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
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(top = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header: Brand emblem, version badge, close button, headline & supporting subtitle
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(colorScheme.primaryContainer),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_brand_mark),
                                contentDescription = null,
                                tint = colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.whats_new_version_badge,
                                    BuildConfig.VERSION_NAME,
                                ),
                                style = mono.telemetryLabel,
                                color = colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.whats_new_close_desc),
                            tint = colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.whats_new_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.whats_new_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant,
                )
            }

            // Scrollable tonal highlight list (adapts gracefully to compact & landscape screens)
            Surface(
                shape = RoundedCornerShape(20.dp),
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
                    WhatsNewCatalog.items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        WhatsNewFeatureRow(item = item)
                    }
                }
            }

            Spacer(modifier = Modifier.height(0.dp))

            // Primary verb-first Material 3 pill CTA
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Text(
                    text = stringResource(R.string.whats_new_action_continue),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun WhatsNewFeatureRow(
    item: WhatsNewItem,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val (badgeContainer, badgeContent) = when (item.tone) {
        WhatsNewTone.PRIMARY -> colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        WhatsNewTone.SECONDARY -> colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
        WhatsNewTone.TERTIARY -> colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer
        WhatsNewTone.ERROR -> colorScheme.errorContainer to colorScheme.onErrorContainer
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(badgeContainer),
        ) {
            Icon(
                painter = painterResource(item.iconRes),
                contentDescription = null,
                tint = badgeContent,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(item.titleRes),
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
            )
            Text(
                text = stringResource(item.descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )
        }
    }
}
