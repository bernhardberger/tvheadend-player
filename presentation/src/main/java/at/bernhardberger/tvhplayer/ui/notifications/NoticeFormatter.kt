package at.bernhardberger.tvhplayer.ui.notifications

import android.content.Context
import at.bernhardberger.tvheadend.sdk.core.DvrChangeKind
import at.bernhardberger.tvheadend.sdk.core.DvrChangeOrigin
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrMutationKind
import at.bernhardberger.tvheadend.sdk.core.DvrSubscriptionError
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.notices.ConnectionNoticeKind
import at.bernhardberger.tvhplayer.notices.DvrMutationFeedback
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.PauseUnavailableReason
import at.bernhardberger.tvhplayer.notices.RecordUnavailableReason
import at.bernhardberger.tvhplayer.playback.BackgroundPlaybackNotice
import at.bernhardberger.tvhplayer.ui.common.formatClock
import java.time.ZoneId
import java.time.format.TextStyle
import kotlin.time.Clock
import kotlin.time.Instant

enum class AppNoticeIcon {
    SCHEDULE, RECORDING, CHECK, STOP, WARNING, CANCEL, DELETE, CONNECTED, DISCONNECTED, SIGN_IN_REJECTED
}
data class FormattedNotice(val headline: String, val detail: String? = null, val icon: AppNoticeIcon? = null)

private fun dvrFailureReason(failure: DvrMutationFeedback): Int = when (failure) {
    DvrMutationFeedback.PERMISSION_DENIED -> R.string.recording_action_permission
    DvrMutationFeedback.CONNECTION_LIMIT -> R.string.recording_action_conn_limit
    DvrMutationFeedback.REJECTED -> R.string.recording_action_rejected
    DvrMutationFeedback.NOT_SUPPORTED -> R.string.recording_action_not_supported
    DvrMutationFeedback.TIMEOUT, DvrMutationFeedback.UNKNOWN_OUTCOME -> R.string.recording_action_check_first
    DvrMutationFeedback.CONNECTION_UNAVAILABLE -> R.string.recording_action_connection
    DvrMutationFeedback.CONFIRMED, DvrMutationFeedback.ACCEPTED_UNCONFIRMED -> error("Not an action failure")
}

/** The only resource/wording boundary for transient feedback. */
class NoticeFormatter(private val context: Context) {
    fun format(notice: Notice, now: Instant = Clock.System.now()): FormattedNotice = when (notice) {
        is Notice.RecordUnavailable -> FormattedNotice(context.getString(R.string.record_unavailable),
            notice.reason?.let { context.getString(when (it) {
                RecordUnavailableReason.ENDED -> R.string.record_unavailable_ended
                RecordUnavailableReason.NO_PROGRAMME -> R.string.record_unavailable_no_programme
                RecordUnavailableReason.PERMISSION_DENIED -> R.string.record_unavailable_permission
            }) })
        is Notice.ServerProfileRemoved ->
            FormattedNotice(context.getString(R.string.server_profile_removed, notice.name))
        Notice.ServerProfileAlreadyExists -> FormattedNotice(context.getString(R.string.server_profile_already_exists))
        Notice.ServerProfileWriteFailed -> FormattedNotice(context.getString(R.string.server_profile_write_failed))
        is Notice.ServerConnectionFailed -> FormattedNotice(
            context.getString(R.string.server_connection_failed, notice.name),
            icon = AppNoticeIcon.DISCONNECTED)
        is Notice.ServerSwitched -> FormattedNotice(context.getString(R.string.server_switched, notice.name),
            icon = AppNoticeIcon.CONNECTED)
        is Notice.ServerSignInRejected -> FormattedNotice(
            context.getString(R.string.server_sign_in_rejected, notice.name),
            icon = AppNoticeIcon.SIGN_IN_REJECTED)
        is Notice.AutomaticAdBreakSkip -> FormattedNotice(context.getString(R.string.recording_ad_break_skipped))
        Notice.AudioSyncSaveFailed -> FormattedNotice(
            context.getString(R.string.audio_sync_save_failed), icon = AppNoticeIcon.WARNING)
        Notice.RecordingPlaybackStartFailed -> FormattedNotice(
            context.getString(R.string.recording_playback_start_failed), icon = AppNoticeIcon.WARNING)
        is Notice.Dvr -> formatDvr(notice, now)
        is Notice.DvrActionFailed -> formatRecordingFailure(notice)
        is Notice.DvrRuleActionFailed -> formatAutomaticRecordingFailure(notice)
        is Notice.AutomaticRecordingEpisodesNotApplied -> formatEpisodeChoicesFailure(notice)
        is Notice.DvrFolderActionFailed -> FormattedNotice(context.resources.getQuantityString(
            if (notice.action == DvrMutationKind.DELETE) R.plurals.recording_folder_action_failed_delete
            else R.plurals.recording_folder_action_failed_change,
            notice.total, notice.failed, notice.total,
        ), context.getString(dvrFailureReason(notice.failure)), AppNoticeIcon.WARNING)
        is Notice.DvrProblemsClearFailed -> FormattedNotice(context.resources.getQuantityString(
            R.plurals.problems_clear_failed, notice.total, notice.failed, notice.total,
        ), context.getString(dvrFailureReason(notice.failure)), AppNoticeIcon.WARNING)
        is Notice.Connection -> FormattedNotice(context.getString(when (notice.kind) {
            ConnectionNoticeKind.LOST -> if (notice.showingSavedChannels) R.string.connection_notice_lost_saved
                else R.string.connection_notice_lost
            ConnectionNoticeKind.RESTORED -> R.string.connection_notice_restored
            ConnectionNoticeKind.LOGIN_REJECTED -> R.string.connection_notice_login_rejected
        }), icon = when (notice.kind) {
            ConnectionNoticeKind.RESTORED -> AppNoticeIcon.CONNECTED
            ConnectionNoticeKind.LOST -> AppNoticeIcon.DISCONNECTED
            ConnectionNoticeKind.LOGIN_REJECTED -> AppNoticeIcon.SIGN_IN_REJECTED
        })
        is Notice.CacheClear -> FormattedNotice(context.getString(
            if (notice.success) R.string.cache_notice_cleared else R.string.cache_notice_failed))
        is Notice.PauseUnavailable -> FormattedNotice(context.getString(when (notice.reason) {
            PauseUnavailableReason.SETTINGS_OFF -> R.string.pause_timeshift_off
            PauseUnavailableReason.CHANNEL_UNAVAILABLE -> R.string.pause_unavailable_channel
        }))
        is Notice.BackgroundPlayback -> FormattedNotice(context.getString(when (notice.reason) {
            BackgroundPlaybackNotice.LIMIT_EXPIRED -> R.string.background_live_stopped
            BackgroundPlaybackNotice.TUNER_LOST -> R.string.background_tuner_lost
            BackgroundPlaybackNotice.INTERRUPTED -> R.string.background_live_interrupted
        }))
    }

    private fun formatRecordingFailure(notice: Notice.DvrActionFailed): FormattedNotice =
        FormattedNotice(context.getString(when (notice.failure) {
            DvrMutationFeedback.TIMEOUT, DvrMutationFeedback.UNKNOWN_OUTCOME -> R.string.recording_action_not_confirmed
            else -> when (notice.action) {
                DvrMutationKind.SCHEDULE -> R.string.recording_action_failed_schedule
                DvrMutationKind.STOP -> R.string.recording_action_failed_stop
                DvrMutationKind.CANCEL -> R.string.recording_action_failed_cancel
                DvrMutationKind.DELETE -> R.string.recording_action_failed_delete
                else -> R.string.recording_action_failed_change
            }
        }), context.getString(dvrFailureReason(notice.failure))
            .let { generic -> notice.serverMessage?.let { "$generic $it" } ?: generic }, AppNoticeIcon.WARNING)

    private fun formatEpisodeChoicesFailure(notice: Notice.AutomaticRecordingEpisodesNotApplied): FormattedNotice =
        FormattedNotice(context.getString(
            if (notice.created) R.string.automatic_recording_episodes_not_applied_create
            else R.string.automatic_recording_episodes_not_applied_change,
        ), icon = AppNoticeIcon.WARNING)

    private fun formatAutomaticRecordingFailure(notice: Notice.DvrRuleActionFailed): FormattedNotice {
        val headline = when (notice.failure) {
            DvrMutationFeedback.TIMEOUT,
            DvrMutationFeedback.UNKNOWN_OUTCOME -> R.string.automatic_recording_action_not_confirmed
            else -> when (notice.action) {
                DvrMutationKind.SCHEDULE -> R.string.automatic_recording_action_failed_create
                DvrMutationKind.DELETE -> R.string.automatic_recording_action_failed_delete
                else -> R.string.automatic_recording_action_failed_change
            }
        }
        val reason = if (notice.failure == DvrMutationFeedback.TIMEOUT ||
            notice.failure == DvrMutationFeedback.UNKNOWN_OUTCOME) R.string.automatic_recording_action_check_first
            else dvrFailureReason(notice.failure)
        val detail = context.getString(reason).let { generic ->
            notice.serverMessage?.let { "$generic $it" } ?: generic
        }
        return FormattedNotice(context.getString(headline), detail, AppNoticeIcon.WARNING)
    }

    private fun formatDvr(notice: Notice.Dvr, now: Instant): FormattedNotice {
        val canceled = notice.entry.state == DvrEntryState.SCHEDULED ||
            (notice.origin as? DvrChangeOrigin.ThisClient)?.mutation == DvrMutationKind.CANCEL
        val (headline, icon) = when (notice.kind) {
            DvrChangeKind.SCHEDULED -> (if (notice.count > 1) R.string.recording_notice_series_scheduled
                else R.string.recording_notice_scheduled) to AppNoticeIcon.SCHEDULE
            DvrChangeKind.RECORDING_STARTED -> R.string.recording_notice_started to AppNoticeIcon.RECORDING
            DvrChangeKind.RECORDING_COMPLETED -> R.string.recording_notice_finished to AppNoticeIcon.CHECK
            DvrChangeKind.RECORDING_STOPPED -> R.string.recording_notice_stopped to AppNoticeIcon.STOP
            DvrChangeKind.RECORDING_ABORTED -> R.string.recording_notice_aborted to AppNoticeIcon.CANCEL
            DvrChangeKind.RECORDING_FAILED -> R.string.recording_notice_failed to AppNoticeIcon.WARNING
            DvrChangeKind.MISSED -> R.string.recording_notice_missed to AppNoticeIcon.WARNING
            DvrChangeKind.REMOVED -> if (canceled) R.string.recording_notice_canceled to AppNoticeIcon.CANCEL
                else R.string.recording_notice_deleted to AppNoticeIcon.DELETE
            else -> R.string.recording_notice_fallback to AppNoticeIcon.RECORDING
        }
        val entry = notice.entry
        val channel = entry.channelName?.trim()?.takeIf(String::isNotEmpty)
        val name = entry.title?.trim()?.takeIf(String::isNotEmpty) ?: channel ?: context.getString(R.string.recording_notice_fallback)
        val detail = buildList {
            add(name)
            if (notice.count == 1) entry.subtitle?.trim()?.takeIf { it.isNotEmpty() && it != name }?.let(::add)
            when (notice.kind) {
                DvrChangeKind.SCHEDULED -> if (notice.count > 1) {
                    add(context.resources.getQuantityString(R.plurals.recording_notice_count, notice.count, notice.count))
                } else {
                    if (channel != null && channel != name) add(channel)
                    entry.start?.let { start ->
                        val locale = context.resources.configuration.locales[0]
                        val zone = ZoneId.systemDefault()
                        val date = java.time.Instant.ofEpochMilli(start.toEpochMilliseconds()).atZone(zone)
                        val today = java.time.Instant.ofEpochMilli(now.toEpochMilliseconds()).atZone(zone).toLocalDate()
                        val day = when (date.toLocalDate()) {
                            today -> context.getString(R.string.today)
                            today.plusDays(1) -> context.getString(R.string.tomorrow)
                            else -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                        }
                        add("$day ${formatClock(date, locale)}")
                    }
                }
                DvrChangeKind.RECORDING_STARTED -> if (channel != null && channel != name) add(channel)
                DvrChangeKind.RECORDING_FAILED -> entry.subscriptionError?.let { add(it.label(context)) }
                else -> Unit
            }
        }.joinToString(" • ")
        val title = if (notice.kind == DvrChangeKind.REMOVED && canceled && notice.count > 1) {
            context.resources.getQuantityString(R.plurals.recording_notice_canceled_count, notice.count, notice.count)
        } else context.getString(headline)
        return FormattedNotice(title, detail, icon)
    }
}

fun DvrSubscriptionError.label(context: Context): String = context.getString(when (this) {
    DvrSubscriptionError.NO_FREE_ADAPTER -> R.string.error_201_title
    DvrSubscriptionError.BAD_SIGNAL, DvrSubscriptionError.TUNING_FAILED, DvrSubscriptionError.NO_SERVICE,
    DvrSubscriptionError.INVALID_SERVICE, DvrSubscriptionError.WEAK_STREAM -> R.string.error_202_title
    DvrSubscriptionError.MUX_NOT_ENABLED -> R.string.error_203_title
    DvrSubscriptionError.SCRAMBLED -> R.string.error_204_title
    DvrSubscriptionError.USER_ACCESS -> R.string.error_205_title
    DvrSubscriptionError.SUBSCRIPTION_OVERRIDDEN -> R.string.error_206_title
    DvrSubscriptionError.USER_LIMIT -> R.string.error_208_title
    DvrSubscriptionError.NO_DISK_SPACE -> R.string.recording_notice_disk_full
    DvrSubscriptionError.INVALID_TARGET -> R.string.recording_notice_invalid_target
    else -> R.string.recording_notice_unknown_error
})
