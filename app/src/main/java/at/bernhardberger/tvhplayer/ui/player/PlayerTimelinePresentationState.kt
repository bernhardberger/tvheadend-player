package at.bernhardberger.tvhplayer.ui.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandResult
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentTarget
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftSeekSelection
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftTimeline
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftSeekToken
import kotlin.time.Duration.Companion.milliseconds
import at.bernhardberger.tvhplayer.core.PlayerSeekPreviewPhase
import at.bernhardberger.tvhplayer.core.TimeshiftSeekQueueState
import at.bernhardberger.tvhplayer.core.beginTimeshiftSeekDispatch
import at.bernhardberger.tvhplayer.core.cancelPendingTimeshiftSeek
import at.bernhardberger.tvhplayer.core.completeTimeshiftSeekDispatch
import at.bernhardberger.tvhplayer.core.playerPlaybackProgressing
import at.bernhardberger.tvhplayer.core.recordingSeekFeedbackSettled
import at.bernhardberger.tvhplayer.core.recordingStackedSeekTarget
import at.bernhardberger.tvhplayer.core.nextPlayerScrubSpeed
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppTimeshiftState
import at.bernhardberger.tvhplayer.playback.TimeshiftSeekDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TIMESHIFT_SEEK_DEBOUNCE_MS = 400L
private const val TIMESHIFT_SEEK_FEEDBACK_MS = 950L
private const val RECORDING_POSITION_POLL_MS = 250L
private const val RECORDING_SEEK_DEBOUNCE_MS = 400L
private const val RECORDING_SEEK_FEEDBACK_MIN_MS = 600L
private const val RECORDING_SEEK_FEEDBACK_POLL_MS = 100L
private const val RECORDING_SEEK_FEEDBACK_SETTLED_GRACE_MS = 350L

/**
 * The identity of one queued step: a fresh object each, so unlike a token number it is never equal
 * to a step of another source generation, and a report about it cannot reach a different step.
 */
internal class SeekStepId

internal data class LiveTimeshiftSeekPreview(
    val token: Int,
    val id: SeekStepId,
    val feedbackToken: Long,
    val decision: TimeshiftSeekDecision,
    val dispatched: Boolean,
    val target: TimeshiftContentTarget,
    val selection: TimeshiftSeekSelection,
    val mappingTimeline: TimeshiftTimeline? = null,
    val acceptedSeek: TimeshiftSeekToken? = null,
)

private class LiveTimelineSourceGeneration(
    initialFeedbackToken: Long,
) {
    var seekQueue by mutableStateOf(TimeshiftSeekQueueState())
    var selectionTimeline: TimeshiftTimeline? = null
    var pendingContentTarget: TimeshiftSeekSelection? = null
    var seekJob: Job? = null
    var seekFeedbackJob: Job? = null
    var seekToken = 0
    var previewDismissalEpoch = 0L
    /** The step whose announcement the screen reported, and the finished step waiting for it. */
    var announcedId: SeekStepId? = null
    var clearWhenAnnounced: SeekStepId? = null
    var seekQueuedAtMs = 0L
    var commitRequested = false
    var resumeAfterSeek: (() -> Unit)? = null
    var positionSampleEpoch = 0L
    var positionCommandsInFlight = 0
    val seekWake = Channel<Unit>(Channel.CONFLATED)
    var feedback by mutableStateOf<String?>(null)
    var feedbackIsError by mutableStateOf(false)
    var preview by mutableStateOf<LiveTimeshiftSeekPreview?>(null)
    var feedbackToken by mutableLongStateOf(initialFeedbackToken)
    var displayTimeline: TimeshiftTimeline? = null
    var displayOriginMs = 0L
    var displayEnd = at.bernhardberger.tvhplayer.core.GrowingTimelineDisplayEnd()
    var displayLiveEdgeMs: Long? = null
    var historyStartTimeline: TimeshiftTimeline? = null
}

internal class LiveTimelinePresentationState(
    private val scope: CoroutineScope,
    currentEpochMillis: () -> Long = System::currentTimeMillis,
    private val monotonicTimeMillis: () -> Long = SystemClock::uptimeMillis,
) {
    private val currentEpochMillis = currentEpochMillis
    private var sourceGeneration by mutableStateOf(LiveTimelineSourceGeneration(0L))
    private val sourceGenerations = mutableSetOf(sourceGeneration)
    private var disposed = false

    var scrubSpeed by mutableStateOf(0)
        private set

    fun startScrub(direction: Int) {
        if (!disposed) scrubSpeed = nextPlayerScrubSpeed(scrubSpeed, direction)
    }

    fun stopScrub() {
        scrubSpeed = 0
        sourceGeneration.seekWake.trySend(Unit)
    }

    fun advanceScrubFrame(
        state: AppTimeshiftState,
        speed: Int,
        deltaMs: Long,
        queueSeek: (AppTimeshiftState, Long) -> Unit,
        resumeAfterSeek: () -> Unit,
    ): Boolean {
        if (!state.available) {
            cancelPendingSeek()
            return false
        }
        // A frame can see the new sample before the timeline collector does.
        val hadPreview = preview != null
        updateTimeline(state.timeline)
        val currentPreview = preview
        val cancelled = scrubSpeed != speed || (hadPreview && currentPreview == null)
        return if (cancelled) {
            false
        } else {
            // Fast-forward pressed at live can start without a preview and resume at the edge.
            val target = currentPreview?.decision?.targetMs ?: state.positionMs
            val start = (state.bufferStartMs + 1_000L).coerceAtMost(state.liveEdgeMs)
            val next = (target + deltaMs).coerceIn(start, state.liveEdgeMs)
            queueSeek(state, next - target)
            val reachedStart = speed < 0 && next <= start
            val reachedLiveEdge = speed > 0 && next >= state.liveEdgeMs
            val reachedEdge = reachedStart || reachedLiveEdge
            if (reachedEdge) commitPendingSeek(resumeAfterSeek)
            !reachedEdge
        }
    }

    var nowEpochSec by mutableLongStateOf(currentEpochMillis() / 1_000L)
        private set
    var playbackProgressing by mutableStateOf(false)
        private set
    val feedback: String?
        get() = sourceGeneration.feedback
    val feedbackIsError: Boolean
        get() = sourceGeneration.feedback != null && sourceGeneration.feedbackIsError
    val preview: LiveTimeshiftSeekPreview?
        get() = sourceGeneration.preview
    val feedbackToken: Long
        get() = sourceGeneration.feedbackToken
    val displayLiveEdgeMs: Long?
        get() = sourceGeneration.displayLiveEdgeMs
    val historyStartTimeline: TimeshiftTimeline?
        get() = sourceGeneration.historyStartTimeline

    val seekPending: Boolean
        get() = scrubSpeed != 0 || sourceGeneration.seekQueue.pendingDeltaMs != 0L

    fun seekPreviewPhase(controlsVisible: Boolean): PlayerSeekPreviewPhase = when {
        preview == null -> PlayerSeekPreviewPhase.NONE
        requireNotNull(preview).dispatched -> PlayerSeekPreviewPhase.DISPATCHED
        else -> PlayerSeekPreviewPhase.PENDING
    }

    fun beginFeedbackOperation(): Long {
        sourceGeneration.feedback = null
        sourceGeneration.feedbackToken += 1L
        return sourceGeneration.feedbackToken
    }

    fun applyFeedback(token: Long, value: String?): Boolean {
        val generation = sourceGeneration
        if (token != generation.feedbackToken) return false
        generation.feedback = value
        generation.feedbackIsError = value != null
        return true
    }

    fun showFeedback(value: String?) {
        sourceGeneration.feedback = value
        sourceGeneration.feedbackIsError = value != null
    }

    fun clearFeedback() {
        sourceGeneration.feedback = null
    }

    fun previewForTimeline(timeline: TimeshiftTimeline?): LiveTimeshiftSeekPreview? =
        preview?.takeIf { it.mappingTimeline?.describesSameSegment(timeline) == true }

    fun updateTimeline(timeline: TimeshiftTimeline?) {
        val selection = sourceGeneration.selectionTimeline ?: return
        if (!selection.describesSameSegment(timeline)) {
            // Drop queued coordinates, but let an in-flight SDK operation settle without
            // cancelling it: operation cancellation can retire the playback owner.
            cancelPendingSeek()
            return
        }
        val generation = sourceGeneration
        val preview = generation.preview ?: return
        if (preview.dispatched) return
        val refreshed = timeline?.resolveSelection(preview.target, preview.selection) ?: return
        generation.preview = preview.copy(
            target = refreshed.target,
            selection = refreshed,
            decision = TimeshiftSeekDecision(refreshed.target.position.inWholeMilliseconds,
                refreshed.displacement.inWholeMilliseconds, refreshed.boundary != TimeshiftSeekSelection.Boundary.NONE),
        )
        generation.pendingContentTarget = refreshed
        generation.seekQueue = generation.seekQueue.copy(pendingTargetMs = refreshed.target.position.inWholeMilliseconds)
    }

    suspend fun sampleTimeshiftPresentation(sample: suspend () -> AppTimeshiftState): AppTimeshiftState? {
        val generation = sourceGeneration
        if (disposed || generation.positionCommandsInFlight != 0) return null
        val epoch = generation.positionSampleEpoch
        val result = sample()
        // A seek can suspend independently of sampling. Only admit evidence from one
        // uninterrupted command epoch; numeric direction is not evidence of staleness.
        if (disposed || generation !== sourceGeneration ||
            epoch != generation.positionSampleEpoch || generation.positionCommandsInFlight != 0
        ) return null
        val pending = generation.preview
        if (pending?.acceptedSeek != null && result.timingKnown &&
            pending.mappingTimeline?.describesSameSegment(result.timeline) == true &&
            result.playbackSeek === pending.acceptedSeek
        ) {
            // Correlated Player-position evidence, not a decoded/displayed frame acknowledgement.
            // The finished step is still to be spoken: its preview goes once that has been
            // announced, or after a grace period if nothing shows it.
            if (generation.announcedId === pending.id) clearPreview(generation)
            else if (generation.clearWhenAnnounced !== pending.id) {
                generation.clearWhenAnnounced = pending.id
                generation.seekFeedbackJob?.cancel()
                generation.seekFeedbackJob = scope.launch {
                    delay(TIMESHIFT_SEEK_FEEDBACK_MS)
                    if (generation === sourceGeneration && generation.preview?.id === pending.id) {
                        generation.seekFeedbackJob = null
                        clearPreview(generation)
                    }
                    releaseGenerationIfInactive(generation)
                }
            }
        }
        if (!result.available || generation.historyStartTimeline?.describesSameSegment(result.timeline) != true) {
            generation.historyStartTimeline = result.timeline?.takeIf {
                result.available && it.wallClockMapping is at.bernhardberger.tvheadend.sdk.media3.TimeshiftWallClockMapping.Estimate
            }
        }
        if (!result.available || !result.timingKnown || result.timeline == null) {
            generation.displayTimeline = null
            generation.displayLiveEdgeMs = null
        } else {
            if (generation.displayTimeline?.describesSameSegment(result.timeline) != true) {
                generation.displayEnd = at.bernhardberger.tvhplayer.core.GrowingTimelineDisplayEnd()
                generation.displayOriginMs = result.bufferStartMs
            }
            generation.displayTimeline = result.timeline
            generation.displayLiveEdgeMs = generation.displayOriginMs + generation.displayEnd.update(
                result.liveEdgeMs - generation.displayOriginMs,
                monotonicTimeMillis(),
                growing = true,
            )
        }
        return result
    }

    suspend fun <T> positionCommand(command: suspend () -> T): T {
        val generation = sourceGeneration
        generation.positionSampleEpoch++
        generation.positionCommandsInFlight++
        return try {
            command()
        } finally {
            generation.positionSampleEpoch++
            generation.positionCommandsInFlight--
        }
    }

    fun queueRelativeSeek(
        state: AppTimeshiftState,
        requestedDeltaMs: Long,
        unavailableText: String,
        expiredText: String,
        replacedText: String,
        uncertainText: String,
        seekContent: suspend (TimeshiftSeekSelection) -> TimeshiftContentSeekResult,
    ) {
        updateTimeline(state.timeline)
        if (disposed || !state.available) return
        val generation = sourceGeneration
        val pendingSelection = generation.preview?.takeIf {
            !it.dispatched || generation.seekQueue.dispatchInFlight || it.acceptedSeek != null
        }
        if (!state.timingKnown && pendingSelection == null) return
        if (generation.selectionTimeline?.describesSameSegment(state.timeline) == false) return
        if (generation.preview == null && requestedDeltaMs < 0L && state.positionMs <= state.bufferStartMs) return
        if (generation.preview == null && requestedDeltaMs > 0L && state.positionMs >= state.liveEdgeMs) return
        val latestTimeline = state.timeline ?: return
        val selectionTimeline = generation.selectionTimeline ?: latestTimeline
        val anchor = pendingSelection?.target ?: state.playbackTarget ?: return
        val selection = latestTimeline.resolveSelection(anchor, pendingSelection?.selection, requestedDeltaMs.milliseconds)
            ?: return
        generation.selectionTimeline = selectionTimeline
        val target = selection.target
        val decision = TimeshiftSeekDecision(target.position.inWholeMilliseconds,
            selection.displacement.inWholeMilliseconds, selection.boundary != TimeshiftSeekSelection.Boundary.NONE)
        val dispatchBase = generation.seekQueue.inFlightTargetMs
            ?: generation.seekQueue.projectedPositionMs ?: state.positionMs
        val nextQueue = generation.seekQueue.copy(
            pendingDeltaMs = target.position.inWholeMilliseconds - dispatchBase,
            pendingTargetMs = target.position.inWholeMilliseconds,
            pendingClamped = decision.clamped,
        )
        val operationFeedbackToken = beginFeedbackOperation()
        generation.seekQueue = nextQueue
        generation.seekToken++
        val token = generation.seekToken
        generation.pendingContentTarget = selection
        generation.seekQueuedAtMs = monotonicTimeMillis()
        generation.preview = LiveTimeshiftSeekPreview(
            token = token,
            id = SeekStepId(),
            feedbackToken = operationFeedbackToken,
            decision = decision,
            dispatched = false,
            target = target,
            selection = selection,
            mappingTimeline = selectionTimeline,
        )
        generation.seekFeedbackJob?.cancel()
        generation.seekFeedbackJob = null
        if (generation.seekJob?.isActive == true) return
        generation.seekJob = scope.launch {
            try {
                while (true) {
                    if (!generation.commitRequested && scrubSpeed != 0) {
                        generation.seekWake.receive()
                        continue
                    }
                    val debounceRemainingMs = (
                        generation.seekQueuedAtMs + TIMESHIFT_SEEK_DEBOUNCE_MS -
                            monotonicTimeMillis()
                        ).coerceAtLeast(0L)
                    if (!generation.commitRequested && debounceRemainingMs > 0L) {
                        withTimeoutOrNull(debounceRemainingMs) { generation.seekWake.receive() }
                        // Repeats can move the deadline while this owner is asleep.
                        continue
                    }

                    generation.commitRequested = false
                    val dispatch = beginTimeshiftSeekDispatch(generation.seekQueue)
                    if (dispatch == null) {
                        generation.seekQueue = cancelPendingTimeshiftSeek(generation.seekQueue)
                        if (generation.preview?.dispatched == false) generation.preview = null
                        break
                    }
                    generation.seekQueue = dispatch.queue
                    val dispatchToken = generation.preview?.token ?: generation.seekToken
                    val dispatchFeedbackToken = generation.preview?.feedbackToken
                        ?: generation.feedbackToken
                    generation.preview = generation.preview
                        ?.takeIf { it.token == dispatchToken }
                        ?.copy(dispatched = true)
                    var dispatchedPreview = generation.preview
                    val dispatchPreviewEpoch = generation.previewDismissalEpoch

                    val contentTarget = generation.pendingContentTarget ?: break
                    generation.pendingContentTarget = null
                    val resumeAfterSeek = generation.resumeAfterSeek
                    generation.resumeAfterSeek = null
                    val result = positionCommand { seekContent(contentTarget) }
                    val completed = result as? TimeshiftContentSeekResult.Completed
                    completed?.selection?.let { resolved ->
                        dispatchedPreview = dispatchedPreview?.copy(
                            selection = resolved,
                            target = resolved.target,
                            decision = TimeshiftSeekDecision(resolved.target.position.inWholeMilliseconds,
                                resolved.displacement.inWholeMilliseconds, resolved.boundary != TimeshiftSeekSelection.Boundary.NONE),
                        )
                        if (generation === sourceGeneration && generation.preview?.token == dispatchToken &&
                            generation.previewDismissalEpoch == dispatchPreviewEpoch
                        ) generation.preview = dispatchedPreview
                    }
                    val command = completed?.command
                    val accepted = command === TimeshiftCommandResult.ACCEPTED && completed.seek != null
                    generation.seekQueue = completeTimeshiftSeekDispatch(
                        generation.seekQueue,
                        accepted,
                    )
                    if (generation !== sourceGeneration) break
                    if (accepted) resumeAfterSeek?.invoke()
                    if (generation.preview?.token == dispatchToken || !accepted) {
                        // Rejection discards stacked input too; explain that outcome rather
                        // than silently removing the newer preview. Preserve unrelated feedback.
                        if (dispatchFeedbackToken == generation.feedbackToken ||
                            (!accepted && generation.preview?.feedbackToken == generation.feedbackToken)
                        ) {
                            generation.feedback = when {
                                command?.isOutcomeUncertain == true -> uncertainText
                                command?.isTerminal == true -> unavailableText
                                command?.isAccepted == true -> null
                                result == TimeshiftContentSeekResult.Expired -> expiredText
                                result == TimeshiftContentSeekResult.Replaced -> replacedText
                                else -> unavailableText
                            }
                            generation.feedbackIsError = !accepted
                        }
                        if (!accepted && generation.preview != null) {
                            // Discard stacked input, but keep the attempted request's outcome
                            // visible in compact mode. Never restore a dismissed preview.
                            generation.preview = dispatchedPreview.takeIf {
                                generation.previewDismissalEpoch == dispatchPreviewEpoch
                            }
                        }
                        generation.seekFeedbackJob?.cancel()
                        if (accepted) {
                            val resolved = completed.selection
                            generation.preview = generation.preview
                                ?.takeIf { it.token == dispatchToken }
                                ?.let { current -> current.copy(
                                    acceptedSeek = completed.seek,
                                    selection = resolved ?: current.selection,
                                    target = resolved?.target ?: current.target,
                                    decision = resolved?.let { TimeshiftSeekDecision(it.target.position.inWholeMilliseconds,
                                        it.displacement.inWholeMilliseconds, it.boundary != TimeshiftSeekSelection.Boundary.NONE) }
                                        ?: current.decision,
                                ) }
                        }
                        generation.seekFeedbackJob = if (accepted) null else scope.launch {
                            delay(TIMESHIFT_SEEK_FEEDBACK_MS)
                            if (
                                generation === sourceGeneration &&
                                generation.preview?.token == dispatchToken
                            ) {
                                generation.seekFeedbackJob = null
                                clearPreview(generation)
                            }
                            releaseGenerationIfInactive(generation)
                        }
                    }
                }
            } finally {
                if (generation.seekQueue.dispatchInFlight) {
                    generation.seekQueue = completeTimeshiftSeekDispatch(
                        generation.seekQueue,
                        accepted = false,
                    )
                }
                if (generation.preview == null) {
                    generation.selectionTimeline = null
                    generation.seekQueue = TimeshiftSeekQueueState()
                    generation.pendingContentTarget = null
                }
                generation.seekJob = null
                releaseGenerationIfInactive(generation)
            }
        }
    }

    fun cancelPendingSeek() {
        stopScrub()
        val generation = sourceGeneration
        generation.commitRequested = false
        generation.resumeAfterSeek = null
        generation.seekQueue = cancelPendingTimeshiftSeek(generation.seekQueue)
        generation.pendingContentTarget = null
        generation.seekToken++
        clearPreview(generation)
    }

    fun dismissDispatchedFeedback() {
        clearPreview(sourceGeneration)
    }

    /**
     * The screen has put the spoken value of step [id] in front of the accessibility bridge. A
     * finished step's preview, kept for that, goes now. A report about any other step, one of a
     * replaced source included, is not about the current one and changes nothing.
     */
    fun stepAnnounced(id: SeekStepId) {
        val generation = sourceGeneration
        if (generation.preview?.id !== id) return
        generation.announcedId = id
        if (generation.clearWhenAnnounced === id) clearPreview(generation)
    }

    fun commitPendingSeek() = commitPendingSeek(null)

    fun commitPendingSeek(resumeAfterSeek: (() -> Unit)?) {
        stopScrub()
        val generation = sourceGeneration
        if (disposed) return
        if (generation.seekQueue.pendingDeltaMs == 0L) {
            if (resumeAfterSeek != null) {
                cancelPendingSeek()
                resumeAfterSeek()
            }
            return
        }
        generation.resumeAfterSeek = resumeAfterSeek
        generation.commitRequested = true
        generation.seekWake.trySend(Unit)
    }

    fun invalidateForSourceChange() {
        stopScrub()
        val previousGeneration = sourceGeneration
        previousGeneration.seekJob?.cancel()
        previousGeneration.seekJob = null
        previousGeneration.seekQueue = cancelPendingTimeshiftSeek(previousGeneration.seekQueue)
        previousGeneration.seekToken++
        clearPreview(previousGeneration)

        val nextGeneration = LiveTimelineSourceGeneration(
            initialFeedbackToken = previousGeneration.feedbackToken + 1L,
        )
        sourceGenerations += nextGeneration
        sourceGeneration = nextGeneration
        releaseGenerationIfInactive(previousGeneration)
    }

    fun updatePlaybackProgressing(isPlaying: Boolean, playbackState: Int) {
        playbackProgressing = playerPlaybackProgressing(
            isPlaying = isPlaying,
            playerReady = playbackState == Player.STATE_READY,
        )
    }

    suspend fun observeClock() {
        while (true) {
            nowEpochSec = currentEpochMillis() / 1_000L
            delay(1_000L)
        }
    }

    fun dispose() {
        stopScrub()
        disposed = true
        sourceGenerations.toList().forEach { generation ->
            generation.seekJob?.cancel()
            generation.seekFeedbackJob?.cancel()
            generation.seekJob = null
            generation.seekFeedbackJob = null
        }
        sourceGenerations.clear()
    }

    private fun clearPreview(generation: LiveTimelineSourceGeneration) {
        if (generation === sourceGeneration) stopScrub()
        generation.previewDismissalEpoch++
        generation.seekFeedbackJob?.cancel()
        generation.seekFeedbackJob = null
        generation.clearWhenAnnounced = null
        generation.preview = null
        if (!generation.seekQueue.dispatchInFlight) {
            generation.selectionTimeline = null
            generation.seekQueue = TimeshiftSeekQueueState()
            generation.pendingContentTarget = null
        }
    }

    private fun releaseGenerationIfInactive(generation: LiveTimelineSourceGeneration) {
        if (
            generation !== sourceGeneration &&
            generation.seekJob == null &&
            generation.seekFeedbackJob == null
        ) {
            sourceGenerations -= generation
        }
    }
}

@Composable
internal fun rememberLiveTimelinePresentationState(player: Player): LiveTimelinePresentationState {
    val scope = rememberCoroutineScope()
    val state = remember(player, scope) {
        LiveTimelinePresentationState(scope = scope)
    }

    LaunchedEffect(state) {
        state.observeClock()
    }
    DisposableEffect(player, state) {
        fun updatePlaybackProgressing() {
            state.updatePlaybackProgressing(player.isPlaying, player.playbackState)
        }

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = updatePlaybackProgressing()

            override fun onPlaybackStateChanged(playbackState: Int) = updatePlaybackProgressing()
        }
        player.addListener(listener)
        updatePlaybackProgressing()
        onDispose {
            player.removeListener(listener)
            state.dispose()
        }
    }
    return state
}

internal class RecordingTimelinePresentationState(
    private val scope: CoroutineScope,
    private val currentPositionMs: () -> Long,
    private val currentDurationMs: () -> Long,
    private val currentIsPlaying: () -> Boolean,
    private val currentCanSeek: () -> Boolean,
    currentEpochMillis: () -> Long = System::currentTimeMillis,
    private val seekAbsolute: (Long) -> Unit,
    private val feedbackSettled: () -> Boolean,
    private val currentMonotonicMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val displayEnd = at.bernhardberger.tvhplayer.core.GrowingTimelineDisplayEnd()
    var displayDurationMs by mutableLongStateOf(C.TIME_UNSET)
        private set
    private val currentEpochMillis = currentEpochMillis
    private var seekJob: Job? = null
    private var seekFeedbackJob: Job? = null
    private var seekToken = 0
    private var disposed = false

    var scrubSpeed by mutableStateOf(0)
        private set

    fun startScrub(direction: Int) {
        if (disposed || !currentCanSeek()) return
        scrubSpeed = nextPlayerScrubSpeed(scrubSpeed, direction)
        queueSeek(direction.toLong(), automatic = true)
    }

    fun stopScrub() {
        scrubSpeed = 0
    }

    /** The step being collected or dispatched; every queued step is a new one, also unseen by composition. */
    var stepId by mutableStateOf<SeekStepId?>(null)
        private set

    /** The shown position: a pending or dispatched seek's target, otherwise the playback position. */
    var positionMs by mutableLongStateOf(0L)
        private set
    /** Where playback is, also while a seek target is pending. */
    var playbackPositionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(C.TIME_UNSET)
        private set
    var nowEpochSec by mutableLongStateOf(currentEpochMillis() / 1_000L)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var canSeek by mutableStateOf(false)
        private set
    var pendingTargetMs by mutableStateOf<Long?>(null)
        private set
    var pendingOriginMs by mutableStateOf<Long?>(null)
        private set
    private var pendingDispatched by mutableStateOf(false)

    val seekPending: Boolean
        get() = pendingTargetMs != null

    /** The pending target's seek has been dispatched; false while stepping still collects. */
    val seekDispatched: Boolean
        get() = pendingTargetMs != null && pendingDispatched

    fun seekPreviewPhase(controlsVisible: Boolean): PlayerSeekPreviewPhase = when {
        pendingTargetMs == null -> PlayerSeekPreviewPhase.NONE
        pendingDispatched -> PlayerSeekPreviewPhase.DISPATCHED
        else -> PlayerSeekPreviewPhase.PENDING
    }

    fun queueSeek(deltaMs: Long, automatic: Boolean = false) {
        if (!automatic) stopScrub()
        if (disposed || !currentCanSeek()) return
        val currentPosition = currentPositionMs().coerceAtLeast(0L)
        if (pendingTargetMs == null) pendingOriginMs = currentPosition
        pendingDispatched = false
        pendingTargetMs = recordingStackedSeekTarget(
            currentMs = currentPosition,
            pendingTargetMs = pendingTargetMs,
            durationMs = currentDurationMs().takeIf { it != C.TIME_UNSET && it > 0L },
            deltaMs = deltaMs,
        )
        positionMs = requireNotNull(pendingTargetMs)
        seekToken++
        val token = seekToken
        stepId = SeekStepId()
        seekJob?.cancel()
        seekFeedbackJob?.cancel()
        if (automatic) return
        seekJob = scope.launch {
            delay(RECORDING_SEEK_DEBOUNCE_MS)
            if (token != seekToken) return@launch
            commitPendingSeek()
        }
    }

    fun commitPendingSeek() {
        stopScrub()
        if (disposed || pendingDispatched) return
        val target = pendingTargetMs ?: return
        if (!currentCanSeek()) {
            clearPendingState()
            return
        }
        pendingDispatched = true
        seekAbsolute(target)
        val token = seekToken
        seekFeedbackJob?.cancel()
        seekFeedbackJob = scope.launch {
            delay(RECORDING_SEEK_FEEDBACK_MIN_MS)
            while (!feedbackSettled()) {
                delay(RECORDING_SEEK_FEEDBACK_POLL_MS)
            }
            delay(RECORDING_SEEK_FEEDBACK_SETTLED_GRACE_MS)
            if (token != seekToken) return@launch
            clearPendingState()
            seekFeedbackJob = null
        }
    }

    fun cancelPendingSeek() {
        stopScrub()
        seekToken++
        seekJob?.cancel()
        seekJob = null
        seekFeedbackJob?.cancel()
        seekFeedbackJob = null
        clearPendingState()
    }

    fun dismissDispatchedFeedback() {
        cancelPendingSeek()
    }

    suspend fun observePlayback(growing: Boolean = false) {
        while (true) {
            playbackPositionMs = currentPositionMs().coerceAtLeast(0L)
            positionMs = pendingTargetMs ?: playbackPositionMs
            durationMs = currentDurationMs()
            displayDurationMs = displayEnd.update(durationMs, currentMonotonicMillis(), growing)
            isPlaying = currentIsPlaying()
            canSeek = currentCanSeek()
            nowEpochSec = currentEpochMillis() / 1_000L
            delay(RECORDING_POSITION_POLL_MS)
        }
    }

    fun dispose() {
        stopScrub()
        disposed = true
        seekToken++
        seekJob?.cancel()
        seekJob = null
        seekFeedbackJob?.cancel()
        seekFeedbackJob = null
    }

    private fun clearPendingState() {
        pendingTargetMs = null
        pendingOriginMs = null
        pendingDispatched = false
    }
}

@Composable
internal fun rememberRecordingTimelinePresentationState(
    player: Player,
    session: AppPlaybackRuntime,
    playbackAvailable: Boolean,
    growing: Boolean,
): RecordingTimelinePresentationState {
    val scope = rememberCoroutineScope()
    val state = remember(player, session, scope) {
        RecordingTimelinePresentationState(
            scope = scope,
            currentPositionMs = player::getCurrentPosition,
            currentDurationMs = player::getDuration,
            currentIsPlaying = player::isPlaying,
            currentCanSeek = {
                player.isCurrentMediaItemSeekable &&
                    player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            },
            seekAbsolute = session::seekTo,
            feedbackSettled = {
                recordingSeekFeedbackSettled(
                    playerReady = player.playbackState == Player.STATE_READY,
                    playerEnded = player.playbackState == Player.STATE_ENDED,
                    playWhenReady = player.playWhenReady,
                    isPlaying = player.isPlaying,
                    playbackFailed = session.state.value is AppPlaybackState.Failed,
                )
            },
        )
    }
    LaunchedEffect(state, playbackAvailable, growing) {
        if (playbackAvailable) state.observePlayback(growing)
    }
    DisposableEffect(state) {
        onDispose(state::dispose)
    }
    return state
}
