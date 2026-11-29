@file:Suppress("TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.SkipLanding
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.player.label
import at.bernhardberger.tvhplayer.touch.ui.touchSegmentedItemColors

@Composable
internal fun SettingsRecordingsSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AdBreakPreferencesGroup(state.player, actions)
        CacheStorageCard(state.cacheBytes, state.clearingCache, actions.onClearCache)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AdBreakPreferencesGroup(player: PlayerSettings, actions: SettingsActions) {
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        AdBreakModeCard(player.adBreakMode, actions.onAdBreakMode)
        SkipLandingCard(player.skipLanding, actions.onSkipLanding)
        SegmentedListItem(
            selected = false,
            onClick = { actions.onSkipCuts(!player.skipCuts) },
            shapes = ListItemDefaults.segmentedShapes(SKIP_CUTS_INDEX, RECORDING_GROUP_COUNT),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_skip_cuts_summary)) },
            trailingContent = { Switch(checked = player.skipCuts, onCheckedChange = actions.onSkipCuts) },
        ) {
            Text(stringResource(R.string.settings_skip_cuts))
        }
        SegmentedListItem(
            selected = false,
            onClick = { actions.onOfferProgramStart(!player.offerProgramStart) },
            shapes = ListItemDefaults.segmentedShapes(PROGRAM_START_INDEX, RECORDING_GROUP_COUNT),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_offer_program_start_summary)) },
            trailingContent = {
                Switch(checked = player.offerProgramStart, onCheckedChange = actions.onOfferProgramStart)
            },
        ) {
            Text(stringResource(R.string.settings_offer_program_start))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AdBreakModeCard(selected: AdBreakMode, onSelect: (AdBreakMode) -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = ListItemDefaults.segmentedShapes(0, RECORDING_GROUP_COUNT).shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(SharedR.string.ad_breaks_setting), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_ad_breaks_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdBreakMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selected == mode,
                        onClick = { onSelect(mode) },
                        label = { Text(stringResource(mode.label)) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SkipLandingCard(selected: SkipLanding, onSelect: (SkipLanding) -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = ListItemDefaults.segmentedShapes(1, RECORDING_GROUP_COUNT).shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_skip_landing), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkipLanding.entries.forEach { landing ->
                    FilterChip(
                        selected = selected == landing,
                        onClick = { onSelect(landing) },
                        label = { Text(stringResource(landing.labelRes())) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CacheStorageCard(bytes: Long, clearing: Boolean, onClear: () -> Unit) {
    val context = LocalContext.current
    val summary = if (bytes > 0L) {
        stringResource(R.string.settings_cache_summary, Formatter.formatShortFileSize(context, bytes))
    } else {
        stringResource(R.string.settings_cache_empty)
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.settings_cache_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onClear, enabled = !clearing) {
                Text(
                    stringResource(if (clearing) R.string.settings_cache_clearing else R.string.settings_cache_clear),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsTagsSection(
    tags: SettingsTagsState,
    actions: SettingsActions,
) {
    when {
        tags.failed -> FilledTonalButton(onClick = actions.onRetryTags) {
            Text(stringResource(SharedR.string.retry))
        }
        tags.rows.isEmpty() -> Text(
            stringResource(R.string.settings_tags_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> {
            val colors = touchSegmentedItemColors()
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                tags.rows.forEachIndexed { index, row ->
                    TagSettingsRow(row, index, tags.rows.size, colors, actions)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TagSettingsRow(
    row: SettingsTagRow,
    index: Int,
    count: Int,
    colors: androidx.compose.material3.ListItemColors,
    actions: SettingsActions,
) {
    SegmentedListItem(
        selected = row.isDefault,
        onClick = { if (row.visible && !row.isDefault) actions.onSelectDefaultTag(row.id) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = colors,
        supportingContent = if (row.isDefault) {
            { Text(stringResource(R.string.settings_tags_default)) }
        } else null,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.visible && !row.isDefault) {
                    TextButton(onClick = { actions.onSelectDefaultTag(row.id) }) {
                        Text(stringResource(R.string.settings_tags_set_default))
                    }
                }
                Switch(
                    checked = row.visible,
                    enabled = row.canDisable || !row.visible,
                    onCheckedChange = { actions.onToggleTag(row.id) },
                )
            }
        },
    ) {
        Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsAboutSection(about: SettingsAboutState) {
    val colors = touchSegmentedItemColors()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedListItem(
            selected = false,
            onClick = {},
            enabled = false,
            shapes = ListItemDefaults.segmentedShapes(0, ABOUT_ROW_COUNT),
            colors = colors,
            supportingContent = { Text(about.versionName.ifBlank { "—" }) },
        ) {
            Text(stringResource(R.string.settings_about_version))
        }
        SegmentedListItem(
            selected = false,
            onClick = {},
            enabled = false,
            shapes = ListItemDefaults.segmentedShapes(1, ABOUT_ROW_COUNT),
            colors = colors,
            supportingContent = {
                Text(about.serverSummary ?: stringResource(SharedR.string.about_not_connected))
            },
        ) {
            Text(stringResource(R.string.settings_about_server))
        }
        SegmentedListItem(
            selected = false,
            onClick = {},
            enabled = false,
            shapes = ListItemDefaults.segmentedShapes(2, ABOUT_ROW_COUNT),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_about_license_summary)) },
        ) {
            Text(stringResource(R.string.settings_about_license))
        }
    }
}

private fun SkipLanding.labelRes(): Int = when (this) {
    SkipLanding.END -> SharedR.string.skip_landing_end
    SkipLanding.TWO_SECONDS_BEFORE -> SharedR.string.skip_landing_two_seconds
    SkipLanding.FIVE_SECONDS_BEFORE -> SharedR.string.skip_landing_five_seconds
}

private const val RECORDING_GROUP_COUNT = 4
private const val SKIP_CUTS_INDEX = 2
private const val PROGRAM_START_INDEX = 3
private const val ABOUT_ROW_COUNT = 3
