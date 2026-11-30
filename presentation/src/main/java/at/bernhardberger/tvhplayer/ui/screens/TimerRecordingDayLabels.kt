package at.bernhardberger.tvhplayer.ui.screens

import android.content.Context
import at.bernhardberger.tvhplayer.presentation.R
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

fun formatTimerRecordingDays(context: Context, days: Set<DayOfWeek>): String = when {
    days.isEmpty() -> context.getString(R.string.autorec_editor_no_day)
    days.size == DayOfWeek.entries.size -> context.getString(R.string.timer_editor_every_day)
    days == DayOfWeek.entries.take(5).toSet() -> context.getString(R.string.timer_editor_weekdays)
    days == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> context.getString(R.string.timer_editor_weekends)
    else -> days.sortedBy { it.value }.joinToString(", ") {
        it.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
}
