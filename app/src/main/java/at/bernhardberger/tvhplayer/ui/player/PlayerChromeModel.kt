package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvhplayer.core.PlayerStateCell
import at.bernhardberger.tvhplayer.core.GlanceBadge
import at.bernhardberger.tvhplayer.core.showChannelRecordingMark
import at.bernhardberger.tvhplayer.playback.AppTimeshiftState
import at.bernhardberger.tvhplayer.playback.LivePauseAvailability
import at.bernhardberger.tvhplayer.playback.TimeshiftSeekDecision

/**
 * What the player chrome shows. The Banner is passive (header, info bar and timeline, nothing
 * focusable); a quick step on the hidden player shows its preview in the Banner; the controls add
 * the focusable timeline and the action row.
 */
internal enum class PlayerChromeMode { HIDDEN, BANNER, BANNER_STEP, CONTROLS }

internal val PlayerChromeMode.isBanner: Boolean
    get() = this == PlayerChromeMode.BANNER || this == PlayerChromeMode.BANNER_STEP

/** The controls win over the Banner; the Banner shows a quick step's preview while one is showing. */
internal fun playerChromeMode(controls: Boolean, banner: Boolean, stepPreview: Boolean): PlayerChromeMode = when {
    controls -> PlayerChromeMode.CONTROLS
    banner && stepPreview -> PlayerChromeMode.BANNER_STEP
    banner -> PlayerChromeMode.BANNER
    else -> PlayerChromeMode.HIDDEN
}

/** The header's clock, the info bar's identity and programme, and the bar row's state cell. */
internal data class PlayerChromeContent(
    /** The wall clock's minute, in epoch seconds: see [wallClockMinute]. */
    val clockSec: Long,
    val info: PlayerInfoBarData,
    /** What playback is doing: the bar row's state cell, always the real state, also during a step. */
    val state: PlayerStateCell = PlayerStateCell.PLAYING,
    val badges: List<GlanceBadge> = emptyList(),
    val picon: ChannelIcon? = null,
    /** The programme's artwork, the identity card's backdrop. */
    val artwork: ChannelIcon? = null,
    /** The channel whose colour is the identity card's backdrop without [artwork]. */
    val channelId: at.bernhardberger.tvheadend.sdk.core.ChannelId? = null,
    /** A recording with no channel: the artwork's place shows the recordings symbol instead of an empty channel. */
    val withoutChannel: Boolean = false,
    /** A DVR entry is running in its unpadded window on the live channel. */
    val channelRecording: Boolean = false,
) {
    val showChannelMark: Boolean get() = showChannelRecordingMark(channelRecording, info.nowRecording != null)
}

/** Now floored to the minute, so the chrome's content changes only when the wall clock does. */
internal fun wallClockMinute(nowSec: Long): Long = Math.floorDiv(nowSec, 60L) * 60L

/** Facts the chrome's timeline shows. */
internal sealed interface PlayerChromeTimeline {
    /**
     * Live TV: the programme window, the timeshift range with its rewindable span and live edge,
     * or the airing progress without timeshift.
     */
    data class Live(
        /** The state the timeline shows: projected to the seek target while [previewing]. */
        val timeshift: AppTimeshiftState,
        val nowSec: Long,
        /** The broadcast airing now, for the schedule progress without a seekable timeshift. */
        val programme: EpgEvent? = null,
        /** The state playback is committed to. */
        val committedTimeshift: AppTimeshiftState = timeshift,
        /**
         * Timeshift is available or its grant is not decided yet, such as while a zap tunes: without a
         * programme the bar then keeps the half-hour slot as its axis.
         */
        val timeshiftExpected: Boolean = committedTimeshift.available,
        val committedWindow: ProgrammeWindow? = null,
        /** The programme window at the shown position. */
        val programmeWindow: ProgrammeWindow? = null,
        /** A seek target is pending or dispatched. */
        val previewing: Boolean = false,
        /** The quick step the Banner previews in [PlayerChromeMode.BANNER_STEP]. */
        val step: TimeshiftSeekDecision? = null,
        /** The pending or dispatched seek's net movement since its step sequence began. */
        val stepDeltaMs: Long? = null,
        /** The step's seek has been dispatched: stepping has rested, so its step may be spoken. */
        val stepSettled: Boolean = false,
        /** The settled step has been announced; the seek state may then retire its finished preview. */
        val onStepAnnounced: () -> Unit = {},
        /** The step's identity, told from the one before even if no composition saw the pending state between. */
        val stepId: Any? = null,
        val scrubSpeed: Int = 0,
        /**
         * A live start that has had no pause or timeshift command since, such as right after a zap: it
         * plays the live edge, whether its timing is known yet or not.
         */
        val liveStart: Boolean = false,
        /** The channel plays; false after a failed tune. */
        val liveAvailable: Boolean = true,
        val feedback: String? = null,
        val feedbackIsError: Boolean = feedback != null,
        /** Live-request identity for held rendering and motion, stable across axes within a request. */
        val motionKey: Any? = null,
        /** Tuning, no playback position yet: the bar may show the current schedule instead. */
        val tuning: Boolean = false,
    ) : PlayerChromeTimeline

    /**
     * A recording: elapsed position and length around the bar with its markers, or the elapsed
     * position alone while the length is unknown.
     */
    data class Recording(
        /** The playback position. The elapsed label always shows it, never a step's target. */
        val positionMs: Long,
        /** The recorded length; null while unknown. */
        val durationMs: Long?,
        /** Where a growing recording's bar ends, never before [durationMs]. */
        val displayDurationMs: Long? = durationMs,
        /** Still recording: the length grows and carries the recording mark. */
        val growing: Boolean = false,
        val canSeek: Boolean = false,
        /** A quick step's or the timeline's pending or dispatched target; the bar follows it. */
        val targetMs: Long? = null,
        /** Where the pending step started, for the announced delta. */
        val originMs: Long? = null,
        /** The step's seek has been dispatched: stepping has rested, so its step may be spoken. */
        val stepSettled: Boolean = false,
        /** The step's identity, as for the live timeline. */
        val stepId: Any? = null,
        val scrubSpeed: Int = 0,
        /** The recording's marks, drawn on the bar. */
        val marks: List<at.bernhardberger.tvhplayer.core.RecordingMark> = emptyList(),
        /** The marks row's stops; empty while the recording cannot be sought by mark. */
        val markStops: List<at.bernhardberger.tvhplayer.core.RecordingMarkStop> = emptyList(),
        val markerRevision: Long = 0L,
        val motionKey: Any? = null,
    ) : PlayerChromeTimeline {
        /** The stops' positions, as the marks row steps and seeks them. */
        val markers: List<Long> = markStops.map { it.positionMs }
    }
}

/** The action row's actions and where focus goes. */
internal data class PlayerChromeActions(
    /** The controls own focus: revealed and not covered by a panel. */
    val active: Boolean,
    val paused: Boolean = false,
    /**
     * Live Pause state from the runtime: Pause is dimmed with a reason when it cannot pause. Null
     * (recordings, presentation fixtures) leaves Pause as it is.
     */
    val livePause: LivePauseAvailability? = null,
    /** Test tag of the control that takes focus back, such as after a panel closes. */
    val restoreFocus: String? = null,
    val tracks: PlayerTrackButtons = PlayerTrackButtons(),
    val skip: PlayerSkipAction? = null,
    val onLeaveSimpleMode: (() -> Unit)? = null,
    val showPause: Boolean = onLeaveSimpleMode == null,
    val onGuide: (() -> Unit)? = null,
    val onRecordings: (() -> Unit)? = null,
    val showStop: Boolean = onLeaveSimpleMode == null,
)

internal data class PlayerSkipAction(val identity: Any, val label: String, val onClick: () -> Unit)

/** The action row's Audio button, the playing track of its list; null leaves it out. */
internal data class PlayerTrackButtons(val audio: String? = null)
