package at.bernhardberger.tvhplayer.ui.screens

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Checkbox
import androidx.tv.material3.CheckboxDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.RadioButton
import androidx.tv.material3.RadioButtonDefaults
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrConfigId
import at.bernhardberger.tvheadend.sdk.core.DvrConfiguration
import at.bernhardberger.tvheadend.sdk.core.DvrPriority
import at.bernhardberger.tvheadend.sdk.core.DvrRemoval
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.orderBrowseChannels
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.components.GuidedStepAction
import at.bernhardberger.tvhplayer.ui.components.PiconBox
import java.time.LocalTime
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@Composable
internal fun RecordingEditorRadio(
    navigation: RecordingEditorNavigation,
    id: String,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
) {
    GuidedStepAction(
        title, { if (navigation.canNavigate()) onClick() }, modifier.then(editorRowModifier(navigation, id)).semantics {
            role = Role.RadioButton; this.selected = selected
        },
        leadingIcon = leadingIcon,
        subtitleMaxLines = 2, subtitle = subtitle,
        trailingContent = { RecordingEditorRadioMark(selected) },
    )
}

@Composable
internal fun RecordingEditorChannels(
    navigation: RecordingEditorNavigation,
    channels: List<Channel>,
    current: ChannelId?,
    onChoice: (ChannelId) -> Unit,
    onCurrent: () -> Unit,
    onAll: (() -> Unit)? = null,
) {
    val orderedChannels = remember(channels) { orderBrowseChannels(channels) }
    val rowIds = remember(orderedChannels, current, onAll != null) {
        recordingEditorChannelRowIds(orderedChannels, current, hasAll = onAll != null)
    }
    val latestRowIds by rememberUpdatedState(rowIds)
    LaunchedEffect(rowIds.first(), navigation.focusedRow in rowIds) {
        val liveRows = latestRowIds
        if (navigation.page.level == AutomaticRecordingEditorLevel.CHANNEL && navigation.focusedRow !in liveRows) {
            navigation.restoreFocus(liveRows.first())
        }
    }
    if (rowIds.first() == "done") {
        GuidedStepAction(
            stringResource(R.string.autorec_editor_done), onCurrent, editorRowModifier(navigation, "done"),
            subtitle = stringResource(R.string.error_108_title),
        )
        return
    }
    if (onAll != null) RecordingEditorRadio(
        navigation, "channel-all", stringResource(R.string.all_channels), current == null, onAll,
    )
    if (current != null && channels.none { it.id == current }) RecordingEditorRadio(
        navigation, "channel-${current.value}",
        stringResource(R.string.autorec_editor_current, stringResource(R.string.autorec_editor_channel_unavailable)),
        true, onCurrent,
    )
    for (channel in orderedChannels) key(channel.id) {
        var focused by remember { mutableStateOf(false) }
        RecordingEditorRadio(
            navigation, "channel-${channel.id.value}", channel.name.orEmpty(), current == channel.id,
            { onChoice(channel.id) },
            modifier = Modifier.onFocusChanged { focused = it.isFocused },
            leadingIcon = {
                val restingFill = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f)
                val focusedFill = MaterialTheme.colorScheme.onSurface
                PiconBox(channel.icon, Modifier.size(40.dp, 28.dp),
                    ground = if (focused) focusedFill else restingFill,
                    prefetchGround = if (focused) restingFill else focusedFill)
            },
        )
    }
}

private fun recordingEditorChannelRowIds(
    orderedChannels: List<Channel>,
    current: ChannelId?,
    hasAll: Boolean,
): List<String> = buildList {
    if (hasAll) add("channel-all")
    orderedChannels.forEach { add("channel-${it.id.value}") }
    if (current != null && orderedChannels.none { it.id == current }) add("channel-${current.value}")
    if (isEmpty()) add("done")
}

@Composable
internal fun RecordingEditorKeep(
    navigation: RecordingEditorNavigation,
    current: DvrRemoval?,
    baseline: DvrRemoval?,
    onChoice: (DvrRemoval?) -> Unit,
    onCurrent: () -> Unit,
) {
    val default = baseline.takeIf { it == DvrRemoval.ServerDefault }
    val values = listOf(default, DvrRemoval.Days(7), DvrRemoval.Days(30), DvrRemoval.Days(90), DvrRemoval.Days(180),
        DvrRemoval.Days(365), DvrRemoval.UntilSpaceNeeded, DvrRemoval.Forever)
    if (current != null && current !in values) RecordingEditorRadio(
        navigation, "keep-$current",
        stringResource(R.string.autorec_editor_current, automaticRecordingKeepLabel(LocalContext.current, current)),
        true, onCurrent,
    )
    for (value in values) RecordingEditorRadio(
        navigation, "keep-$value", automaticRecordingKeepChoiceLabel(LocalContext.current, value),
        current == value, { onChoice(value) },
    )
}

@Composable
internal fun RecordingEditorPriorities(
    navigation: RecordingEditorNavigation,
    current: DvrPriority?,
    baseline: DvrPriority?,
    onChoice: (DvrPriority?) -> Unit,
    onCurrent: () -> Unit,
) {
    val default = baseline.takeIf { it == DvrPriority.DEFAULT }
    val values = listOf(default, DvrPriority.IMPORTANT, DvrPriority.HIGH, DvrPriority.NORMAL,
        DvrPriority.LOW, DvrPriority.UNIMPORTANT)
    if (current !in values) RecordingEditorRadio(
        navigation, "choice-$current", automaticRecordingPriorityLabel(current), true, onCurrent,
    )
    for (value in values) RecordingEditorRadio(
        navigation, "choice-$value", automaticRecordingPriorityLabel(value), current == value, { onChoice(value) },
    )
}

@Composable
internal fun RecordingEditorPadding(
    navigation: RecordingEditorNavigation,
    current: Duration?,
    baseline: Duration?,
    onChoice: (Duration?) -> Unit,
    onCurrent: () -> Unit,
) {
    val values = listOf(baseline.takeIf { it == Duration.ZERO }) + listOf(1, 2, 5, 10, 15, 30, 60).map { it.minutes }
    if (current !in values) RecordingEditorRadio(
        navigation, "choice-$current",
        stringResource(R.string.autorec_editor_current, automaticRecordingPaddingLabel(current)), true, onCurrent,
    )
    for (value in values) RecordingEditorRadio(
        navigation, "choice-$value", automaticRecordingPaddingLabel(value), current == value, { onChoice(value) },
    )
}

@Composable
internal fun RecordingEditorProfiles(
    navigation: RecordingEditorNavigation,
    configurations: List<DvrConfiguration>,
    current: DvrConfigId?,
    onChoice: (DvrConfigId) -> Unit,
    onCurrent: () -> Unit,
) {
    if (current == null || configurations.none { it.id == current }) RecordingEditorRadio(
        navigation, "choice-${current?.value}", stringResource(if (current == null)
            R.string.profile_server_default else R.string.autorec_editor_current_setting),
        true, onCurrent,
    )
    for (configuration in configurations) RecordingEditorRadio(
        navigation, "choice-${configuration.id.value}", configuration.name, current == configuration.id,
        { onChoice(configuration.id) },
    )
}

@Composable
internal fun RecordingEditorHour(
    navigation: RecordingEditorNavigation,
    hour: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    GuidedStepAction(
        formatClock(LocalTime.of(hour, 0)), onClick,
        modifier.then(editorRowModifier(navigation, "hour-$hour")),
        trailingIcon = AppR.drawable.ic_keyboard_arrow_right,
        enabled = enabled && navigation.canNavigate(),
    )
}

@Composable
internal fun RecordingEditorDay(
    navigation: RecordingEditorNavigation,
    day: DayOfWeek,
    checked: Boolean,
    onClick: () -> Unit,
) {
    GuidedStepAction(
        day.getDisplayName(TextStyle.FULL, LocalConfiguration.current.locales[0]),
        { if (navigation.canNavigate()) onClick() },
        editorRowModifier(navigation, "day-${day.value}").semantics {
            role = Role.Checkbox; toggleableState = ToggleableState(checked)
        },
        trailingContent = {
            RecordingEditorCheckboxMark(checked)
        },
    )
}

@Composable
internal fun RecordingEditorRadioMark(selected: Boolean) {
    RadioButton(selected, onClick = null, modifier = Modifier.clearAndSetSemantics {},
        colors = RadioButtonDefaults.colors(selectedColor = LocalContentColor.current,
            unselectedColor = LocalContentColor.current))
}

@Composable
internal fun RecordingEditorCheckboxMark(checked: Boolean) {
    val color = LocalContentColor.current
    val scheme = MaterialTheme.colorScheme
    Checkbox(checked, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics {},
        colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color,
            checkmarkColor = if (color == scheme.onSurface) scheme.inverseOnSurface else scheme.onSurface))
}
