package at.bernhardberger.tvhplayer.touch.recordings

import android.content.Context
import androidx.compose.runtime.Composable
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvhplayer.core.AutomaticRecordingKind
import at.bernhardberger.tvhplayer.core.AutomaticRecordingListItem
import at.bernhardberger.tvhplayer.core.toDraft
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.screens.automaticRecordingChannelLabel
import at.bernhardberger.tvhplayer.ui.screens.automaticRecordingChannelTimeLabel
import at.bernhardberger.tvhplayer.ui.screens.automaticRecordingDaysLabel
import at.bernhardberger.tvhplayer.ui.screens.automaticRecordingKeepLabel
import at.bernhardberger.tvhplayer.ui.screens.automaticRecordingWindowLabel
import at.bernhardberger.tvhplayer.ui.screens.formatTimerRecordingDays
import java.time.LocalDate
import java.util.Locale

internal fun AutomaticRecordingListItem.kindLabel(): Int = when (kind) {
    AutomaticRecordingKind.SERIES -> R.string.automatic_recording_kind_series
    AutomaticRecordingKind.TITLE -> R.string.automatic_recording_kind_title
    AutomaticRecordingKind.KEYWORD -> R.string.automatic_recording_kind_keyword
    AutomaticRecordingKind.TIMER -> R.string.automatic_recording_new_timer
}

internal fun AutomaticRecordingListItem.displayName(context: Context): String =
    headline.ifBlank { context.getString(kindLabel()) }

@Composable
internal fun AutomaticRecordingListItem.channelTimeLabel(
    context: Context, channels: List<Channel>, locale: Locale,
): String =
    when (this) {
        is AutomaticRecordingListItem.Automatic -> automaticRecordingChannelTimeLabel(context, rule.toDraft(), channels)
        is AutomaticRecordingListItem.Timer ->
            joinParts(listOf(channelLabel(context, channels), whenLabel(context, locale)))
    }

internal fun AutomaticRecordingListItem.channelLabel(context: Context, channels: List<Channel>): String = when (this) {
    is AutomaticRecordingListItem.Automatic -> automaticRecordingChannelLabel(context, rule.toDraft(), channels)
    is AutomaticRecordingListItem.Timer -> channels.firstOrNull { it.id == channelId }?.name
        ?: context.getString(R.string.autorec_editor_channel_unavailable)
}

@Composable
internal fun AutomaticRecordingListItem.whenLabel(context: Context, locale: Locale): String = when (this) {
    is AutomaticRecordingListItem.Automatic -> rule.toDraft().let { draft ->
        joinParts(listOf(
            automaticRecordingDaysLabel(context, draft.days),
            automaticRecordingWindowLabel(context, draft.startWindow),
        ))
    }
    is AutomaticRecordingListItem.Timer -> rule.toDraft(LocalDate.MIN).let { draft ->
        joinParts(listOf(
            formatTimerRecordingDays(context, draft.days),
            "${formatClock(draft.start, locale)}–${formatClock(draft.end, locale)}",
        ))
    }
}

internal fun AutomaticRecordingListItem.keepLabel(context: Context): String = automaticRecordingKeepLabel(
    context, when (this) {
        is AutomaticRecordingListItem.Automatic -> rule.toDraft().removal
        is AutomaticRecordingListItem.Timer -> rule.toDraft(LocalDate.MIN).removal
    },
)
