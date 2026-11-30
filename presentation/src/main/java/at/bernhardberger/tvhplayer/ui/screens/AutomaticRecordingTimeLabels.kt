package at.bernhardberger.tvhplayer.ui.screens

import android.content.Context
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.DvrRemoval
import at.bernhardberger.tvheadend.sdk.core.RecordingRuleChannel
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.AutorecDraft
import at.bernhardberger.tvhplayer.core.RecordingStartWindow
import at.bernhardberger.tvhplayer.ui.common.formatClock
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

fun automaticRecordingChannelLabel(context: Context, draft: AutorecDraft, channels: List<Channel>): String =
    when (val selected = draft.channel) {
        RecordingRuleChannel.AllChannels -> context.getString(R.string.all_channels)
        is RecordingRuleChannel.SpecificChannel -> channels.firstOrNull { it.id == selected.channelId }?.name
            ?: context.getString(R.string.autorec_editor_channel_unavailable)
    }

fun automaticRecordingDaysLabel(context: Context, days: Set<DayOfWeek>): String =
    when {
        days.isEmpty() -> context.getString(R.string.autorec_editor_no_day)
        days.size == DayOfWeek.entries.size -> context.getString(R.string.autorec_editor_any_day)
        else -> days.sortedBy { it.value }.joinToString(", ") {
            it.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        }
    }

fun automaticRecordingWindowLabel(context: Context, window: RecordingStartWindow): String {
    return when (window) {
        RecordingStartWindow.AnyTime -> context.getString(R.string.autorec_editor_any_time)
        is RecordingStartWindow.After -> context.getString(
            R.string.autorec_editor_after_time, formatClock(window.time),
        )
        is RecordingStartWindow.Before -> context.getString(
            R.string.autorec_editor_before_time, formatClock(window.time),
        )
        is RecordingStartWindow.Stored -> context.getString(
            R.string.autorec_editor_current,
            "${formatClock(window.start.time)}–${formatClock(window.end.time)}",
        )
    }
}

fun automaticRecordingChannelTimeLabel(context: Context, draft: AutorecDraft, channels: List<Channel>): String =
    listOf(
        automaticRecordingChannelLabel(context, draft, channels),
        automaticRecordingDaysLabel(context, draft.days),
        automaticRecordingWindowLabel(context, draft.startWindow),
    ).joinToString(" • ")

fun automaticRecordingKeepLabel(context: Context, value: DvrRemoval?): String = when (value) {
    null, DvrRemoval.ServerDefault -> context.getString(R.string.profile_server_default)
    is DvrRemoval.Days -> context.resources.getQuantityString(
        R.plurals.autorec_editor_days_after_recording, value.days, value.days,
    )
    DvrRemoval.UntilSpaceNeeded -> context.getString(R.string.recording_keep_until_space_needed)
    DvrRemoval.Forever -> context.getString(R.string.recording_keep_until_forever)
}

fun automaticRecordingKeepChoiceLabel(context: Context, value: DvrRemoval?): String = when (value) {
    is DvrRemoval.Days -> when (value.days) {
        7 -> context.getString(R.string.autorec_editor_keep_week)
        30 -> context.getString(R.string.autorec_editor_keep_month)
        90 -> context.getString(R.string.autorec_editor_keep_three_months)
        180 -> context.getString(R.string.autorec_editor_keep_six_months)
        365 -> context.getString(R.string.autorec_editor_keep_year)
        else -> automaticRecordingKeepLabel(context, value)
    }
    else -> automaticRecordingKeepLabel(context, value)
}
