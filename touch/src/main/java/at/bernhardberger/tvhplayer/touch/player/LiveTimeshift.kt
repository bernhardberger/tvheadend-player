package at.bernhardberger.tvhplayer.touch.player

import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.PauseUnavailableReason
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandDisposition
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandResult
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftTimeline
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.AppTimeshiftState
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * The player's timeshift: samples the runtime into the bar and sends the transport's commands.
 * Commands run in [scope], the screen's; the runtime serializes them against each other.
 */
internal class LiveTimeshift(private val runtime: AppPlaybackRuntime, private val scope: CoroutineScope) {
    private val bar = mutableStateOf<LiveTimeline?>(null)
    private val shown = mutableStateOf(ShownPrograms(null, null))
    private var sample = AppTimeshiftState()
    private var held: TimeshiftTimeline? = null
    private var pending: PendingLiveMove? = null
    private var nextMoveId = 0L
    private var pendingTimeoutJob: Job? = null
    private var activeChannelId: ChannelId? = null
    private val sampleWake = Channel<Unit>(Channel.CONFLATED)
    private var liveStart: () -> Boolean = { false }
    private var eventAt: (Instant) -> EpgEvent? = { null }
    private var nextAt: (Instant) -> EpgEvent? = { null }

    /** Read only by what draws the bar. */
    val timeline: State<LiveTimeline?> get() = bar

    /** The program the viewer is in and the one after it, by the TV's rule ([shownPrograms]). */
    val programs: State<ShownPrograms> get() = shown

    /** Samples every [intervalMs] while [channelId] is the runtime's target; another target samples nothing. */
    suspend fun follow(
        channelId: ChannelId,
        intervalMs: Long,
        liveStart: () -> Boolean,
        eventAt: (Instant) -> EpgEvent?,
        nextAt: (Instant) -> EpgEvent?,
    ) {
        if (activeChannelId != channelId) {
            activeChannelId = channelId
            clearPending()
        }
        this.liveStart = liveStart
        this.eventAt = eventAt
        this.nextAt = nextAt
        while (true) {
            val raw = if (runtime.activeTarget.value == AppPlaybackTarget.Live(channelId)) {
                runtime.sampleTimeshiftPresentation()
            } else AppTimeshiftState()
            held = heldHistoryStart(held, raw)
            sample = raw.copy(historyStartTimeline = held)
            if (pending?.let { shouldClearPendingLiveMove(sample, it) } == true) {
                clearPending()
            }
            publishPresentation()
            withTimeoutOrNull(if (pending != null) FAST_SAMPLE_MS else intervalMs) {
                sampleWake.receive()
            }
        }
    }

    /** Paused resumes, the TV's way: a resume the server refuses leaves the player paused. */
    fun toggle(paused: Boolean) {
        scope.launch {
            if (!paused) runtime.pauseTimeshiftPlayback()
            else if (runtime.resumeTimeshift().disposition == TimeshiftCommandDisposition.NOT_ACCEPTED) runtime.pause()
            sampleWake.trySend(Unit)
        }
    }

    fun skip(deltaMs: Long) = move(skipMove(effectiveTimeshiftSample(sample, pending), deltaMs))

    /** The drag let go at [target] seconds into the program. */
    fun seek(target: Int) {
        move(dragMove(bar.value ?: return, target))
    }

    fun goLive() = move(TimeshiftMove.GoLive)

    private fun move(move: TimeshiftMove) {
        when (move) {
            TimeshiftMove.None -> Unit
            TimeshiftMove.GoLive -> startGoLive()
            is TimeshiftMove.By -> startSeekBy(move.deltaMs)
        }
    }

    private fun startGoLive() {
        val moveId = ++nextMoveId
        pendingTimeoutJob?.cancel()
        pending = PendingLiveMove.GoLive(moveId, sample.timeline)
        publishPresentation()
        scope.launch {
            if (pending?.id == moveId) {
                val result = runtime.goLive()
                runtime.play()
                if (pending?.id == moveId) {
                    if (result.disposition == TimeshiftCommandDisposition.NOT_ACCEPTED ||
                        result == TimeshiftCommandResult.SHUT_DOWN
                    ) {
                        clearPending()
                        publishPresentation()
                    } else {
                        schedulePendingTimeout(moveId)
                    }
                }
                sampleWake.trySend(Unit)
            }
        }
    }

    private fun startSeekBy(deltaMs: Long) {
        val timeline = sample.timeline
        val previous = (pending as? PendingLiveMove.Seek)?.takeIf {
            timeline != null && it.timeline.describesSameSegment(timeline)
        }
        val anchor = previous?.selection?.target ?: sample.playbackTarget
        val selection = if (timeline != null && anchor != null) {
            timeline.resolveSelection(anchor, previous?.selection, deltaMs.milliseconds)
        } else null
        if (timeline != null && selection != null) {
            val moveId = ++nextMoveId
            pendingTimeoutJob?.cancel()
            pending = PendingLiveMove.Seek(moveId, selection, timeline)
            publishPresentation()
            scope.launch {
                if (pending?.id == moveId) {
                    val result = runtime.seekTimeshift(selection)
                    if (pending?.id == moveId) {
                        val completed = result as? TimeshiftContentSeekResult.Completed
                        if (completed?.command === TimeshiftCommandResult.ACCEPTED && completed.seek != null) {
                            pending = PendingLiveMove.Seek(
                                moveId, completed.selection ?: selection, timeline, acceptedSeek = completed.seek,
                            )
                            publishPresentation()
                            schedulePendingTimeout(moveId)
                        } else {
                            clearPending()
                            publishPresentation()
                        }
                    }
                    sampleWake.trySend(Unit)
                }
            }
        }
    }

    private fun publishPresentation() {
        val effective = effectiveTimeshiftSample(sample, pending)
        val nowSec = System.currentTimeMillis() / MS_PER_SECOND
        bar.value = liveTimeline(effective, nowSec, ZoneId.systemDefault(), eventAt)
        shown.value = shownPrograms(effective, liveStart(), Instant.fromEpochSeconds(nowSec), eventAt, nextAt)
    }

    private fun schedulePendingTimeout(moveId: Long) {
        pendingTimeoutJob?.cancel()
        pendingTimeoutJob = scope.launch {
            delay(PENDING_SETTLE_TIMEOUT_MS)
            if (pending?.id == moveId) {
                clearPending()
                publishPresentation()
            }
        }
    }

    private fun clearPending() {
        pending = null
        pendingTimeoutJob?.cancel()
        pendingTimeoutJob = null
    }
}

/**
 * The player's own play/pause intent, which the live pause state can override. Read again once the
 * listener is in place, as the TV's `rememberPlaybackIntent` does: a change between composition and
 * the listener would otherwise never arrive.
 */
@Composable
internal fun rememberPlayWhenReady(player: Player): State<Boolean> = produceState(player.playWhenReady, player) {
    val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            value = playWhenReady
        }
    }
    player.addListener(listener)
    value = player.playWhenReady
    awaitDispose { player.removeListener(listener) }
}

/**
 * A pause the runtime dropped because the channel turned out to have no timeshift. The touch
 * design has no notice for it yet: the transport goes away with the channel's pause.
 */
@Composable
internal fun ConsumePauseNotices(runtime: AppPlaybackRuntime, notices: NoticeCenter) {
    val notice by runtime.livePauseNotice.collectAsStateWithLifecycle()
    LaunchedEffect(notice) {
        // A pause asked for while timeshift was starting was dropped: no grant for this channel, as the TV says.
        notice?.let {
            notices.post(Notice.PauseUnavailable(PauseUnavailableReason.CHANNEL_UNAVAILABLE), notices.context())
            runtime.consumeLivePauseNotice(it)
        }
    }
}

/** Samples at the TV player's cadence while the bar shows and moves; the thin line and a paused bar need less. */
@Composable
internal fun FollowTimeshift(
    timeshift: LiveTimeshift,
    channelId: ChannelId,
    fast: Boolean,
    liveStart: Boolean,
    eventAt: (Instant) -> EpgEvent?,
    nextAt: (Instant) -> EpgEvent?,
) {
    val interval = if (fast) FAST_SAMPLE_MS else SLOW_SAMPLE_MS
    val latestLiveStart by rememberUpdatedState(liveStart)
    val latestEventAt by rememberUpdatedState(eventAt)
    val latestNextAt by rememberUpdatedState(nextAt)
    LaunchedEffect(timeshift, channelId, interval) {
        timeshift.follow(channelId, interval, { latestLiveStart }, { latestEventAt(it) }, { latestNextAt(it) })
    }
}

private const val FAST_SAMPLE_MS = 250L
private const val SLOW_SAMPLE_MS = 1_000L
private const val PENDING_SETTLE_TIMEOUT_MS = 2_000L
