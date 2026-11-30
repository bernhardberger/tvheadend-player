@file:Suppress("MagicNumber", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvheadend.sdk.core.StreamProfile
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvhplayer.settings.AudioFormatPreference
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.STARTUP_BUFFER_AUTOMATIC
import at.bernhardberger.tvhplayer.settings.STARTUP_BUFFER_FIXED_MILLIS
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.labelRes
import at.bernhardberger.tvhplayer.touch.ui.summaryRes
import at.bernhardberger.tvhplayer.touch.ui.touchSegmentedItemColors
import java.util.Locale

@Composable
internal fun SettingsPlaybackSection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state.streamProfiles.isNotEmpty()) {
            SettingsSectionLabel(stringResource(R.string.settings_playback_profile))
            StreamProfileList(
                profiles = state.streamProfiles,
                selectedId = state.selectedStreamProfileId,
                onSelect = actions.onSelectStreamProfile,
            )
        }
        SettingsSectionLabel(stringResource(R.string.settings_scaling_section))
        VideoScalingList(selected = state.player.videoScaling, onSelect = actions.onVideoScaling)
        SettingsSectionLabel(stringResource(R.string.settings_playback_section))
        PlaybackOptionsGroup(state.player, actions)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VideoScalingList(
    selected: VideoScalingPreset,
    onSelect: (VideoScalingPreset) -> Unit,
) {
    val entries = VideoScalingPreset.entries
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        entries.forEachIndexed { index, preset ->
            val picked = preset == selected
            SegmentedListItem(
                selected = picked,
                onClick = { onSelect(preset) },
                shapes = ListItemDefaults.segmentedShapes(index, entries.size),
                colors = colors,
                leadingContent = { RadioButton(selected = picked, onClick = null) },
                supportingContent = { Text(stringResource(preset.summaryRes)) },
            ) {
                Text(stringResource(preset.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreamProfileList(
    profiles: List<StreamProfile>,
    selectedId: StreamProfileId?,
    onSelect: (StreamProfileId?) -> Unit,
) {
    val entries = listOf<StreamProfile?>(null) + profiles
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        entries.forEachIndexed { index, profile ->
            val selected = profile?.id == selectedId
            val label = profile?.let { it.name.ifBlank { it.id.value } }
                ?: stringResource(R.string.settings_playback_profile_auto)
            SegmentedListItem(
                selected = selected,
                onClick = { onSelect(profile?.id) },
                shapes = ListItemDefaults.segmentedShapes(index, entries.size),
                colors = colors,
                leadingContent = { RadioButton(selected = selected, onClick = null) },
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PlaybackOptionsGroup(player: PlayerSettings, actions: SettingsActions) {
    val colors = touchSegmentedItemColors()
    val deinterlaceEnabled = player.deinterlacing == DeinterlaceMode.AUTOMATIC
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedListItem(
            selected = false,
            onClick = { actions.onTimeshift(!player.timeshiftEnabled) },
            shapes = ListItemDefaults.segmentedShapes(0, 3),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_timeshift_summary)) },
            trailingContent = {
                Switch(checked = player.timeshiftEnabled, onCheckedChange = actions.onTimeshift)
            },
        ) {
            Text(stringResource(R.string.settings_timeshift_title))
        }
        SegmentedListItem(
            selected = false,
            onClick = {
                actions.onDeinterlacing(
                    if (deinterlaceEnabled) DeinterlaceMode.OFF else DeinterlaceMode.AUTOMATIC,
                )
            },
            shapes = ListItemDefaults.segmentedShapes(1, 3),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_deinterlacing_summary)) },
            trailingContent = {
                Switch(
                    checked = deinterlaceEnabled,
                    onCheckedChange = {
                        actions.onDeinterlacing(if (it) DeinterlaceMode.AUTOMATIC else DeinterlaceMode.OFF)
                    },
                )
            },
        ) {
            Text(stringResource(R.string.settings_deinterlacing_title))
        }
        Surface(
            Modifier.fillMaxWidth(),
            shape = ListItemDefaults.segmentedShapes(2, 3).shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.settings_startup_buffer), style = MaterialTheme.typography.titleMedium)
                val choices = listOf(STARTUP_BUFFER_AUTOMATIC) + STARTUP_BUFFER_FIXED_MILLIS
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { millis ->
                        val label = if (millis == STARTUP_BUFFER_AUTOMATIC) {
                            stringResource(R.string.settings_startup_buffer_auto)
                        } else {
                            val sec = if (millis % 1000 == 0) "${millis / 1000}" else "${millis / 1000.0}"
                            stringResource(R.string.settings_startup_buffer_seconds, sec)
                        }
                        FilterChip(
                            selected = player.startupBufferMillis == millis,
                            onClick = { actions.onStartupBuffer(millis) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsAudioSection(
    player: PlayerSettings,
    actions: SettingsActions,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AudioLanguagesCard(player.audioLanguages, actions.onAudioLanguages)
        AudioPreferencesGroup(player, actions)
        SubtitleLanguageCard(player.subtitleLanguage, actions.onSubtitleLanguage)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioLanguagesCard(selected: List<String>, onChange: (List<String>) -> Unit) {
    val codes = (DEFAULT_LANGUAGE_CODES + selected).distinct()
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_audio_languages), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_audio_languages_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                codes.forEach { code ->
                    val rank = selected.indexOf(code)
                    val active = rank >= 0
                    val name = displayLanguageName(code)
                    FilterChip(
                        selected = active,
                        onClick = {
                            val next = if (active) selected - code else selected + code
                            onChange(next)
                        },
                        label = { Text(if (active) "${rank + 1}. $name" else name) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AudioPreferencesGroup(player: PlayerSettings, actions: SettingsActions) {
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = ListItemDefaults.segmentedShapes(0, 2).shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.settings_audio_format), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AudioFormatPreference.entries.forEach { pref ->
                        FilterChip(
                            selected = player.audioFormat == pref,
                            onClick = { actions.onAudioFormat(pref) },
                            label = { Text(stringResource(pref.labelRes())) },
                        )
                    }
                }
            }
        }
        SegmentedListItem(
            selected = false,
            onClick = { actions.onAudioDescription(!player.audioDescription) },
            shapes = ListItemDefaults.segmentedShapes(1, 2),
            colors = colors,
            supportingContent = { Text(stringResource(R.string.settings_audio_description_summary)) },
            trailingContent = {
                Switch(checked = player.audioDescription, onCheckedChange = actions.onAudioDescription)
            },
        ) {
            Text(stringResource(R.string.settings_audio_description))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleLanguageCard(selected: String?, onChange: (String?) -> Unit) {
    val codes = (DEFAULT_LANGUAGE_CODES + listOfNotNull(selected)).distinct()
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.settings_subtitles_default), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selected == null,
                    onClick = { onChange(null) },
                    label = { Text(stringResource(R.string.settings_subtitles_off)) },
                )
                codes.forEach { code ->
                    FilterChip(
                        selected = selected == code,
                        onClick = { onChange(code) },
                        label = { Text(displayLanguageName(code)) },
                    )
                }
            }
        }
    }
}

private fun AudioFormatPreference.labelRes(): Int = when (this) {
    AudioFormatPreference.AUTOMATIC -> R.string.settings_audio_format_auto
    AudioFormatPreference.PREFER_DOLBY -> R.string.settings_audio_format_dolby
    AudioFormatPreference.PREFER_STEREO -> R.string.settings_audio_format_stereo
}

internal fun displayLanguageName(code: String): String =
    Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar {
        if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
    }.ifBlank { code }

private val DEFAULT_LANGUAGE_CODES = listOf("de", "en", "fr", "es", "it", "nl")
