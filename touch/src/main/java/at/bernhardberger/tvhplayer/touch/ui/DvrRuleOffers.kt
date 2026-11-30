package at.bernhardberger.tvhplayer.touch.ui

import android.content.res.Resources
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.core.AutomaticRecordingKind
import at.bernhardberger.tvhplayer.core.AutomaticRecordingListItem
import at.bernhardberger.tvhplayer.core.dvrMutationTargetIsCurrent
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.screens.DvrMutationAction

/** Autorecs and timers have separate ID namespaces. */
internal val AutomaticRecordingListItem.touchRuleKey: String
    get() = when (this) {
        is AutomaticRecordingListItem.Automatic -> "autorec:$id"
        is AutomaticRecordingListItem.Timer -> "timerec:$id"
    }

internal fun SessionObservation.offersRule(
    opening: CurrentSessionObservation,
    item: AutomaticRecordingListItem,
): Boolean = canWriteDvr && when (item) {
    is AutomaticRecordingListItem.Automatic -> dvrMutationTargetIsCurrent(opening, item.rule, this)
    is AutomaticRecordingListItem.Timer -> dvrMutationTargetIsCurrent(opening, item.rule, this)
}

internal fun AutomaticRecordingListItem.deleteMutation(opening: CurrentSessionObservation): DvrMutationAction =
    when (this) {
        is AutomaticRecordingListItem.Automatic -> DvrMutationAction.DeleteAutorec(opening, rule)
        is AutomaticRecordingListItem.Timer -> DvrMutationAction.DeleteTimerec(opening, rule)
    }

/** Unlike the upcoming preview, deletion affects every linked SCHEDULED entry, even a skipped duplicate. */
internal fun AutomaticRecordingListItem.scheduledCount(observation: SessionObservation): Int =
    observation.dvrSnapshotForDisplay?.entries.orEmpty().count { entry ->
        entry.state == DvrEntryState.SCHEDULED && when (this) {
            is AutomaticRecordingListItem.Automatic -> entry.autorecRuleId == rule.id
            is AutomaticRecordingListItem.Timer -> entry.timerecRuleId == rule.id
        }
    }

internal fun ruleDeleteTitle(kind: AutomaticRecordingKind): Int = when (kind) {
    AutomaticRecordingKind.SERIES -> R.string.autorec_editor_delete_series
    AutomaticRecordingKind.TITLE -> R.string.autorec_editor_delete_title
    AutomaticRecordingKind.KEYWORD -> R.string.autorec_editor_delete_keyword
    AutomaticRecordingKind.TIMER -> R.string.timer_editor_delete
}

internal fun ruleDeleteBody(rule: DvrConfirmationTarget.Rule, resources: Resources): String {
    val quantity = when (rule.item.kind) {
        AutomaticRecordingKind.SERIES -> R.plurals.autorec_editor_delete_episodes
        AutomaticRecordingKind.TIMER -> R.plurals.timer_editor_delete_scheduled
        else -> R.plurals.autorec_editor_delete_programs
    }
    val count = rule.scheduledCount
    return listOf(
        rule.item.headline,
        resources.getQuantityString(quantity, count, count) + " " +
            resources.getString(R.string.autorec_editor_delete_finished),
    ).filter(String::isNotBlank).joinToString("\n\n")
}
