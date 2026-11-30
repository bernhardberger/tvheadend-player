package at.bernhardberger.tvhplayer.touch.recordings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.core.AutomaticRecordingKind
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.RuleSchedule
import at.bernhardberger.tvhplayer.touch.ui.joinParts

@Composable
internal fun ScheduledBrowse(
    state: RecordingsState,
    layout: RecordingsLayout,
    margin: Modifier,
    picked: RecordingItem?,
    actions: RecordingsActions,
    onPick: (String) -> Unit,
) {
    val level = state.scheduled
    when {
        level == null || level.recordings.isEmpty() ->
            RecordingsMessage(R.drawable.channels_schedule, SharedR.string.schedule_automatic_nothing)
        layout == RecordingsLayout.Wide -> RecordingsListAndPane(margin, list = {
            ScheduledList(level, state.clock, picked?.id, onPick, Modifier.weight(1f))
        }) {
            if (picked == null) Placeholder(level) else RecordingPane(picked, state.clock, actions)
        }
        else -> ScheduledList(level, state.clock, null, onPick, margin)
    }
}

@Composable
internal fun RecordingsListAndPane(
    margin: Modifier,
    list: @Composable RowScope.() -> Unit,
    pane: @Composable () -> Unit,
) {
    Row(margin.fillMaxSize()) {
        list()
        Spacer(Modifier.width(24.dp))
        Surface(
            Modifier.weight(1f).padding(top = 16.dp, bottom = 8.dp).testTag("recordings-pane"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            content = pane,
        )
    }
}

@Composable
private fun ScheduledList(
    level: RecordingFolder,
    clock: RecordingClock,
    pickedId: String?,
    onPick: (String) -> Unit,
    modifier: Modifier,
) {
    RecordingList(level, clock, oneChannel = false, pickedId, head = {}, onOpen = {}, onPick, modifier)
}

@Composable
internal fun ScheduleMark(schedule: ScheduledRecording) {
    val mark = schedule.mark
    Icon(
        painterResource(mark?.icon ?: R.drawable.channels_schedule),
        stringResource(mark?.markDescription ?: SharedR.string.recording_state_scheduled),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun ScheduledControls(schedule: ScheduledRecording, actions: RecordingsActions) {
    val label = if (schedule.mark == RuleSchedule.Skipped) {
        stringResource(SharedR.string.autorec_editor_skipped)
    } else {
        joinParts(listOfNotNull(
            stringResource(SharedR.string.recording_state_scheduled),
            schedule.rule?.let { stringResource(ruleDescription(it)) },
        ))
    }
    Text(
        label, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val action = schedule.action
    val onAction = actions.onScheduleAction
    if (action != null && onAction != null) {
        FilledTonalButton(
            onClick = { onAction(schedule.id, action) },
            enabled = !actions.scheduleActionInFlight,
            modifier = Modifier.padding(top = 8.dp),
        ) {
            val icon = when (action) {
                BrowseContextAction.CANCEL -> R.drawable.dvr_stop
                BrowseContextAction.SKIP -> R.drawable.guide_event_busy
                BrowseContextAction.UNSKIP -> R.drawable.channels_record
                else -> error("Not a schedule action")
            }
            Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(scheduleActionLabel(action, schedule.rule)))
        }
    }
}

private fun ruleDescription(rule: AutomaticRecordingKind): Int = when (rule) {
    AutomaticRecordingKind.SERIES -> SharedR.string.recording_from_series_rule
    AutomaticRecordingKind.TIMER -> SharedR.string.recording_from_timer_rule
    AutomaticRecordingKind.TITLE, AutomaticRecordingKind.KEYWORD -> SharedR.string.recording_from_automatic
}

private fun scheduleActionLabel(action: BrowseContextAction, rule: AutomaticRecordingKind?): Int = when (action) {
    BrowseContextAction.CANCEL -> SharedR.string.cancel_recording
    BrowseContextAction.SKIP -> when (rule) {
        AutomaticRecordingKind.SERIES -> SharedR.string.context_skip_episode
        AutomaticRecordingKind.TIMER -> SharedR.string.context_skip_timer
        else -> SharedR.string.context_skip_program
    }
    BrowseContextAction.UNSKIP -> when (rule) {
        AutomaticRecordingKind.SERIES -> SharedR.string.context_unskip_episode
        AutomaticRecordingKind.TIMER -> SharedR.string.context_unskip_timer
        else -> SharedR.string.context_unskip_program
    }
    else -> error("Not a schedule action")
}
