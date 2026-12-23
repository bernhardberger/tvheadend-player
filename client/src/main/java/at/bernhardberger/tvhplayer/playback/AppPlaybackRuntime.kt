@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.playback

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.PlaybackBinding
import at.bernhardberger.tvheadend.sdk.core.PlaybackBindingResult
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.media3.LivePlaybackObservation
import at.bernhardberger.tvheadend.sdk.media3.LivePlaybackOptions
import at.bernhardberger.tvheadend.sdk.media3.LivePlaybackTargetResult
import at.bernhardberger.tvheadend.sdk.media3.LiveTimeshiftState
import at.bernhardberger.tvheadend.sdk.media3.PausedSeekConfirmation
import at.bernhardberger.tvheadend.sdk.media3.PlaybackRecoveryReason
import at.bernhardberger.tvheadend.sdk.media3.PlaybackStopOutcome
import at.bernhardberger.tvheadend.sdk.media3.PlaybackStopResult
import at.bernhardberger.tvheadend.sdk.media3.PlaybackTargetResult
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.media3.RecordingReleaseResult
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandDisposition
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandResult
import at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider
import at.bernhardberger.tvheadend.sdk.media3.TvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvheadend.sdk.playback.LiveSubscriptionPriority
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionIssue
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.core.RecordingFailureDetail
import at.bernhardberger.tvhplayer.core.RecordingPlayNextPolicy
import at.bernhardberger.tvhplayer.core.recordingEndFileStart
import at.bernhardberger.tvhplayer.core.recordingPlayNextOffer
import at.bernhardberger.tvhplayer.core.toPlaybackStart
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.UserConnection
import at.bernhardberger.tvhplayer.settings.FrameRateSwitching
import at.bernhardberger.tvhplayer.settings.ItemChoices
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.ViewingPolicy
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** App presentation adapter over the released coordinator and app-owned player. */
class AppPlaybackRuntime(
    val player: ExoPlayer,
    private val session: TvheadendSession,
    private val coordinator: TvheadendPlaybackCoordinator,
    private val settings: PlayerSettingsStore,
    private val profileOwner: AppProfileOwner,
    private val scope: CoroutineScope,
    private val audioOutput: TvheadendAudioOutputProvider,
    private val audioFocus: PlaybackAudioFocus,
    private val policy: PlaybackRuntimePolicy,
    private val noticeCenter: NoticeCenter,
    private val elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    private val startupBuffer: StartupBufferController? = null,
    private val audioOutputs: PlaybackAudioOutputs = PlaybackAudioOutputs.None,
    private val clock: Clock = Clock.System,
    private val viewingPolicy: suspend () -> ViewingPolicy = { settings.viewingPolicy.first() },
) {
    fun recordingOffersNow(): Instant = clock.now()

    private val targetCommands = PlaybackTargetCommandSerialization()
    private val foregroundPlaybackLifecycle = ForegroundPlaybackLifecycle()
    private var keepTimer: Job? = null
    /**
     * The last server stop or issue seen for a live target, recorded as it is observed. A queued
     * check releases a kept target on it even if the flag has cleared meanwhile: a restart
     * discards the kept timeshift, and an ended subscription clears the flag as well.
     */
    @Volatile
    private var observedLiveLoss: ObservedLiveLoss? = null
    private val _backgroundNotice = MutableStateFlow<BackgroundPlaybackNotice?>(null)
    val backgroundNotice = _backgroundNotice.asStateFlow()
    /**
     * The viewing-intent generation, bumped synchronously before any command waits for the
     * serializer. Intent is: a live or recording start ([playLive] without an intent of its
     * own, [playRecording]), a retry ([retryLive], including the live screen's automatic
     * retry after a reconnect, and [retryRecording]), a channel the live screen accepted
     * ([notePlaybackIntent], carried to its delayed [playLive]), a launch request (appliance
     * entry or startup autoplay, [notePlaybackIntent]), a warm opening action that starts
     * nothing (a click on the channel already playing, noted at the click and carried to
     * [playLive]; a warm return; both [notePlaybackIntent]), and opening a player screen
     * unless a user stop is the latest playback event ([enterPlayerScreen]). Not intent:
     * recovery, [restoreRecordingRoute], and automatic stops ([stopAfterLoss]).
     */
    private val playbackRequests = AtomicLong()
    private val playerEntries = AtomicLong()

    /**
     * The newest intent generation the installed live target serves: the one it was started
     * or retried under (recorded when that target commits, not when its start is admitted: a
     * start cancelled before it commits leaves the previous target with its own intent), or a
     * later warm entry that found it already playing
     * ([notePlaybackIntentServed]). Returning from the background resumes a channel only
     * while no newer intent exists; a channel the viewer zapped away from before leaving
     * is not tuned again.
     */
    private val servedIntent = AtomicLong()

    /**
     * Guards [userStopIntent] and the pending session Stops against [enterPlayerScreen] and
     * the session Stop's check.
     */
    private val intentLock = Any()

    /**
     * The intent generation under which the latest user stop was asked for ([stop],
     * [stopFromSession]); -1 before any. A user stop is the latest playback event while this
     * equals [playbackRequests].
     */
    private var userStopIntent = -1L

    /**
     * Session Stops that arrived but have not run their check yet: the generation of the
     * latest arrivals and how many arrived under it. Arrivals under an older generation
     * are already stale (newer intent wins over them), so only the latest one counts.
     */
    private var pendingStopIntent = -1L
    private var pendingStops = 0

    /**
     * The live channel the viewer accepted last, until its start commits or ends
     * ([noteLiveSelection], [playLive]): its intent generation (-1 for none) and whether the
     * viewer paused it meanwhile. It counts only while it is the latest intent and no user stop
     * came under it or later, so a newer selection or Stop replaces it. While it counts, Pause
     * and Play address it and never the target still installed. Guarded by [intentLock].
     */
    private var pendingLiveSelection = -1L
    private var pendingLiveSelectionPaused = false

    /** The generation the latest completed session Stop arrived under; -1 before any. */
    private val lastSessionStop = MutableStateFlow(-1L)
    private val _stopSequence = MutableStateFlow(0L)
    private val _stoppedRecordingEnd = MutableStateFlow<FinishedRecording?>(null)
    val stoppedRecordingEnd = _stoppedRecordingEnd.asStateFlow()
    private val viewingIntent = MutableStateFlow(0L)

    /**
     * The latest media-session Stop that tore down its target, delivered while no user
     * viewing intent was noted after that Stop arrived: later intent wins over an earlier
     * Stop. The runtime has already stopped, so a showing player screen only closes. The
     * latest Stop is kept, so a screen whose entry the Stop was pending against still closes
     * when it starts collecting after the Stop ran; any screen entered or tuned later has
     * noted newer intent and ignores it. Browse screens do not collect.
     */
    val sessionStops: Flow<Unit> = lastSessionStop.filter { it >= 0 && it == playbackRequests.get() }.map { }

    private val _sessionChannelStep = MutableStateFlow<((Int) -> Unit)?>(null)
    internal val sessionChannelStep = _sessionChannelStep.asStateFlow()

    /** The showing live player owns channel order, scope and zap pacing. Returns its cleanup. */
    fun registerSessionChannelStep(handler: (Int) -> Unit): () -> Unit {
        _sessionChannelStep.value = handler
        return { _sessionChannelStep.compareAndSet(handler, null) }
    }

    fun consumeBackgroundNotice(notice: BackgroundPlaybackNotice) {
        _backgroundNotice.compareAndSet(notice, null)
    }

    fun consumeLivePauseNotice(notice: LivePauseUnavailableNotice) {
        livePauseController.consumeLivePauseNotice(notice)
    }
    private val audioSelection = SessionAudioSelection()
    private val presentationEpoch = PlaybackPresentationEpoch()
    private val _activeTarget = MutableStateFlow<AppPlaybackTarget?>(null)
    // The presentation publisher is the only writer of [state]; it (and the recovery attempts it
    // reads) is built before the collaborators that read that state.
    private val liveRecovery: LiveRecoveryController = LiveRecoveryController(
        scope = scope,
        targetCommands = targetCommands,
        publishResolvedRecoveryPlayerState = ::publishResolvedRecoveryPlayerState,
    )
    private val presentation = PlaybackPresentationPublisher(
        player = player,
        session = session,
        policy = policy,
        startupBuffer = startupBuffer,
        targetCommands = targetCommands,
        recoveryAttempts = liveRecovery.recoveryAttempts,
        livePlaybackObservation = coordinator.livePlaybackObservation,
        _activeTarget = _activeTarget,
        activeTargetEpoch = { activeTargetEpoch },
        targetInstallationInProgress = { targetInstallationInProgress },
        publishPlayerErrorFromPlayer = ::publishPlayerErrorFromPlayer,
        onPlayerPresented = ::retirePresentedRecordingContinuation,
        onTargetPresented = { liveRecovery.notePresented() },
        elapsedRealtime = elapsedRealtime,
        stallRecoveries = { stallRecoveries },
        freshDecoderPerZap = { freshDecoderPerZap },
        tunneling = { audioTracks.tunnelingState() },
    )
    private val livePauseController = LivePauseController(
        player = player,
        coordinator = coordinator,
        scope = scope,
        targetCommands = targetCommands,
        livePlaybackObservation = coordinator.livePlaybackObservation,
        _state = presentation.state,
        _activeTarget = _activeTarget,
        activeTargetEpoch = { activeTargetEpoch },
        foreground = { foreground },
        interruption = { audioInterruptions.interruption },
        stopPausedRetune = ::stopPausedRetune,
        playStartedTarget = { audioInterruptions.playWithAudioFocusLocked() },
        resumeOwedRecovery = { resumeInterruptedLiveRecoveryLocked() },
        pendingLiveSelectionPlayWhenReady = ::pendingLiveSelectionPlayWhenReady,
        pausedSeekRefresh = { pausedSeekNudging },
    )
    val livePause = livePauseController.livePause
    val livePauseNotice = livePauseController.livePauseNotice
    val frameRate = PlaybackFrameRate()
    private val audioTracks = PlaybackAudioTracks(
        player = player,
        settings = settings,
        profileOwner = profileOwner,
        scope = scope,
        audioOutput = audioOutput,
        targetCommands = targetCommands,
        audioSelection = audioSelection,
        _activeTarget = _activeTarget,
        targetInstallationInProgress = { targetInstallationInProgress },
        interruptionMuted = { audioInterruptions.interruptionMuted },
        preserveInterruptionMute = { audioInterruptions.preserveInterruptionMute() },
        frameRate = frameRate,
    )
    val audioPassthroughChangeFailed = audioTracks.audioPassthroughChangeFailed
    val audioAutomatic = audioTracks.audioAutomatic
    val tunnelingFallbackActive = audioTracks.tunnelingFallbackActive
    private val subtitleTracks = PlaybackSubtitleTracks(
        player, settings, profileOwner, scope, targetCommands, _activeTarget,
        targetInstallationInProgress = { targetInstallationInProgress },
    )
    val subtitlesDefault = subtitleTracks.subtitlesDefault
    private val _recordingSelection = MutableStateFlow<RecordingPlaybackSelection?>(null)
    private val _recordingAdmission = MutableStateFlow<RecordingPlaybackAdmission?>(null)
    @OptIn(ExperimentalTvheadendApi::class)
    private val recordingMarkers = RecordingMarkers(
        player = player,
        session = session,
        scope = scope,
        targetCommands = targetCommands,
        noticeCenter = noticeCenter,
        pendingRecordingRecoveryPosition = coordinator.pendingRecordingRecoveryPosition,
        targetInstallationInProgress = { targetInstallationInProgress },
    )
    val recordingCutpoints = recordingMarkers.recordingCutpoints
    val recordingChapterStartsMs = recordingMarkers.recordingChapterStartsMs
    val recordingMarkerRevision = recordingMarkers.recordingMarkerRevision
    val recordingMarks = recordingMarkers.marks
    val recordingChapters = recordingMarkers.recordingChapters
    val recordingSkipPrompt = recordingMarkers.skipPrompt
    val recordingControlsSkip = recordingMarkers.controlsSkip
    @Volatile
    private var activeTargetEpoch: Long? = null
    // Capture once per fresh file install, even if it is growing. With no observed start,
    // a single file can use the padded start; an unknown multi-file origin stays unknown.
    @Volatile private var recordingFileOrigin: Instant? = null
    // The policy reference is read and replaced under intentLock; its crossing is volatile.
    private var playNextPolicy = RecordingPlayNextPolicy()
    private var settledRecordingNext: Pair<RecordingPlaybackSelection, RecordingEndStart>? = null
    private var pendingRecordingContinuation: Pair<RecordingPlaybackSelection, Instant>? = null
    @Volatile private var recordingTargetIntent = -1L
    private val endedTargetEpoch = MutableStateFlow<Long?>(null)
    private val _finishedRecording = MutableStateFlow<FinishedRecording?>(null)
    val finishedRecording = _finishedRecording.asStateFlow()

    private var endOfferIntent: Long? = null
    private var endCleanupSequence = 0L
    private fun ownsRecordingEnd(finished: FinishedRecording): Boolean {
        val intent = endOfferIntent ?: finished.intent
        return targetCommands.isOpen() && _finishedRecording.value === finished &&
            intent == playbackRequests.get() && !isPlaybackIntentStopped(intent)
    }

    private fun canPlayRecordingEnd(finished: FinishedRecording): Boolean =
        ownsRecordingEnd(finished) && session.observation.value.currentSession === finished.selection.currentSession

    fun isCurrentFinishedRecording(finished: FinishedRecording): Boolean =
        ownsRecordingEnd(finished) && endOfferIntent == null && activeTargetEpoch == finished.epoch &&
            _stopSequence.value == finished.stopSequence

    /**
     * | Transition | Fence |
     * | --- | --- |
     * | End screen accepts an offer | Finished snapshot, viewing intent, session owner, pending Stop |
     * | Play next accepts a press | Origin install epoch, viewing intent, session owner, pending Stop |
     * | Either offer installs | Original session owner and current offer eligibility |
     * | Either offer hands off | Same intent and presented replacement install |
     * | End screen dismisses | Finished snapshot ownership and cleanup stop generation |
     */
    suspend fun playRecordingEndOffer(
        finished: FinishedRecording,
        offer: RecordingEndOffer,
        stillEligible: () -> Boolean = { true },
        onPresented: () -> Boolean,
    ): RecordingEndOutcome {
        val target = when (offer) {
            is RecordingEndOffer.Recording -> AppPlaybackTarget.Recording(offer.entry.id)
            is RecordingEndOffer.WatchLive -> AppPlaybackTarget.Live(offer.channelId)
        }
        var stale = false
        fun checkEligibility(): Boolean = stillEligible().also { if (!it) stale = true }
        val intent = reserveRecordingEndOffer(finished, ::checkEligibility)
            ?: return if (stale) RecordingEndOutcome.STALE else RecordingEndOutcome.SUPERSEDED

        val result = installRecordingOffer(finished.selection.currentSession, offer, intent,
            installAllowed = ::checkEligibility)
        return if (stale && result?.isStarted != true) {
            if (canPlayRecordingEnd(finished)) RecordingEndOutcome.STALE else RecordingEndOutcome.SUPERSEDED
        } else awaitRecordingOffer(target, intent, result,
            owns = { canPlayRecordingEnd(finished) && endOfferIntent == intent },
            onPresented = {
                if (!onPresented()) false else {
                    endOfferIntent = null
                    _finishedRecording.value = null
                    true
                }
            },
            onFailed = { installed ->
                // Back can cancel the offer, but its accepted stop and fence must settle together.
                if (installed) stopPlayback()
                endCleanupSequence = _stopSequence.value
            },
        )
    }

    private suspend fun reserveRecordingEndOffer(finished: FinishedRecording, eligible: () -> Boolean): Long? =
        targetCommands.serialize(onClosed = { null }) {
            synchronized(intentLock) {
                val previous = endOfferIntent ?: finished.intent
                if (!canPlayRecordingEnd(finished) || pendingStops > 0 && pendingStopIntent == previous) null
                else if (!eligible()) null
                else notePlaybackIntent().also { endOfferIntent = it }
            }
        }

    fun recordingBroadcastTime(selection: RecordingPlaybackSelection, positionMs: Long): Instant? =
        recordingFileOrigin?.takeIf { _recordingSelection.value == selection && positionMs >= 0 }
            ?.plus(positionMs.milliseconds)

    fun recordingPlayNextPolicy(selection: RecordingPlaybackSelection?) = synchronized(intentLock) {
        playNextPolicy.takeIf { selection != null && _recordingSelection.value == selection &&
            _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId) }
    }

    /** Called by the main-thread activation handler, before any playback command can queue. */
    fun captureRecordingPlayNextPress(
        selection: RecordingPlaybackSelection,
        shown: RecordingEndOffer.Recording,
    ): RecordingPlayNextPress? = synchronized(intentLock) {
        val epoch = activeTargetEpoch ?: return@synchronized null
        val intent = playbackRequests.get()
        val isCurrent = _recordingSelection.value == selection &&
            _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId)
        if (!isCurrent || recordingTargetIntent != intent) return@synchronized null
        RecordingPlayNextPress(
            selection, shown.entry.id, shown.kind, shown.start,
            recordingBroadcastTime(selection, player.currentPosition), intent, epoch,
        )
    }

    suspend fun playRecordingNext(
        press: RecordingPlayNextPress,
        shouldStopOriginInBrowse: () -> Boolean = { false },
        onAccepted: () -> Unit = {},
        onRoute: (RecordingEndOffer.Recording) -> Boolean,
    ) {
        val handoff = RecordingNextHandoff(press, _stopSequence.value)
        try {
            val offer = reserveRecordingNext(handoff) ?: return
            playReservedRecordingNext(handoff, offer, onAccepted, onRoute)
        } finally {
            finishRecordingNext(handoff, shouldStopOriginInBrowse)
        }
    }

    private class RecordingNextHandoff(val press: RecordingPlayNextPress, val originStopSequence: Long) {
        val origin = AppPlaybackTarget.Recording(press.selection.recordingId)
        var intent: Long? = null
        var replacement: AppPlaybackTarget.Recording? = null
        var routeAdopted = false
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private fun currentRecordingNextOffer(press: RecordingPlayNextPress): RecordingEndOffer.Recording? {
        val current = press.selection
        val observation = session.observation.value
        if (observation.currentSession !== current.currentSession) return null
        // The playhead is frozen at the press; eligibility and resume metadata are not.
        return recordingPlayNextOffer(observation, current.recordingId, press.reachedAt, recordingOffersNow())
            ?.takeIf {
                it.entry.id == press.shownId && it.kind == press.shownKind &&
                    (it.start == press.shownStart ||
                        it.start is RecordingEndStart.AtTime && press.shownStart is RecordingEndStart.AtTime)
            }
    }

    private suspend fun reserveRecordingNext(handoff: RecordingNextHandoff) =
        targetCommands.serialize(onClosed = { null }) {
            val press = handoff.press
            val candidate = currentRecordingNextOffer(press) ?: return@serialize null
            synchronized(intentLock) {
                val correctInstall = activeTargetEpoch == press.epoch && _recordingSelection.value == press.selection &&
                    _activeTarget.value == handoff.origin
                val activeIntent = playbackRequests.get() == press.intent && !isPlaybackIntentStopped(press.intent) &&
                    !(pendingStops > 0 && pendingStopIntent == press.intent)
                if (!correctInstall || !activeIntent || state.value == AppPlaybackState.Finished) null
                else candidate.also {
                    handoff.intent = notePlaybackIntent().also { endOfferIntent = it }
                }
            }
        }

    private fun ownsRecordingNext(handoff: RecordingNextHandoff, intent: Long): Boolean =
        playbackRequests.get() == intent && !isPlaybackIntentStopped(intent) &&
            session.observation.value.currentSession === handoff.press.selection.currentSession

    private suspend fun playReservedRecordingNext(
        handoff: RecordingNextHandoff, offer: RecordingEndOffer.Recording, onAccepted: () -> Unit,
        onRoute: (RecordingEndOffer.Recording) -> Boolean,
    ) {
        val intent = requireNotNull(handoff.intent)
        val owner = handoff.press.selection.currentSession
        val target = AppPlaybackTarget.Recording(offer.entry.id).also { handoff.replacement = it }
        var stale = false
        val result = installRecordingOffer(owner, offer, intent, keepOriginalRequest = true,
            installAllowed = { (currentRecordingNextOffer(handoff.press) != null).also { if (!it) stale = true } })
        if (result?.isStarted != true && (stale || !ownsRecordingNext(handoff, intent))) return
        onAccepted()
        awaitRecordingOffer(target, intent, result, { ownsRecordingNext(handoff, intent) },
            onPresented = { onRoute(offer).also { handoff.routeAdopted = it } },
            onFailed = { settleRecordingNextFailure(handoff, offer, target, intent, result, onRoute) },
        )
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private fun settleRecordingNextFailure(
        handoff: RecordingNextHandoff, offer: RecordingEndOffer.Recording, target: AppPlaybackTarget.Recording,
        intent: Long, result: PlaybackTargetResult?, onRoute: (RecordingEndOffer.Recording) -> Boolean,
    ) {
        synchronized(intentLock) {
            if (ownsRecordingNext(handoff, intent)) {
                if (healthyActiveTarget() == handoff.origin) {
                    recordingTargetIntent = intent
                    playNextPolicy.reject(offer.entry.id)
                    noticeCenter.post(Notice.RecordingPlaybackStartFailed, noticeCenter.context())
                } else {
                    val selection = RecordingPlaybackSelection(handoff.press.selection.currentSession, offer.entry.id)
                    if ((state.value as? AppPlaybackState.Failed)?.target != target) {
                        val reason = result?.takeUnless { it.isStarted } ?: PlaybackTargetResult.TARGET_UNAVAILABLE
                        publishTargetFailure(
                            presentationEpoch.snapshot(), target, AppPlaybackFailureReason.RECORDING_READ_FAILED,
                            reason, recordingSelection = selection,
                            recordingAdmission = session.observation.value.recordingPlaybackAdmission(offer.entry),
                        )
                    }
                    handoff.routeAdopted = onRoute(offer)
                    if (handoff.routeAdopted) {
                        lastRecordingRequest = selection.recordingId to offer.start.toPlaybackStart()
                        settledRecordingNext = selection to offer.start
                        forgetRecordingRecoveryLocked()
                    }
                }
            }
        }
    }

    private fun recordingNextOriginSurvived(handoff: RecordingNextHandoff, intent: Long): Boolean {
        val press = handoff.press
        val matchesInstall = activeTargetEpoch == press.epoch && _activeTarget.value == handoff.origin &&
            _recordingSelection.value == press.selection
        val matchesIntent = playbackRequests.get() == intent &&
            (recordingTargetIntent == press.intent || recordingTargetIntent == handoff.intent)
        val stopping = isPlaybackIntentStopped(intent) || pendingStops > 0 && pendingStopIntent == intent
        return matchesInstall && matchesIntent && !stopping
    }

    private fun unadoptedRecordingNextIsCurrent(handoff: RecordingNextHandoff, reserved: Long?): Boolean {
        val unadopted = !handoff.routeAdopted && reserved != null && handoff.replacement != null
        val matchesIntent = playbackRequests.get() == reserved && recordingTargetIntent == reserved
        return unadopted && matchesIntent && _activeTarget.value == handoff.replacement
    }

    private suspend fun finishRecordingNext(handoff: RecordingNextHandoff, shouldStopOriginInBrowse: () -> Boolean) {
        val originIntent = handoff.press.intent
        withContext(NonCancellable) {
            targetCommands.serialize(onClosed = {}, countsAsArrival = false) {
                val reserved = handoff.intent
                val intent = reserved ?: originIntent
                var replayOriginEnd = false
                val stopOrigin = synchronized(intentLock) {
                    if (reserved != null && endOfferIntent == reserved) endOfferIntent = null
                    val originSurvived = recordingNextOriginSurvived(handoff, intent)
                    // This is browse policy, not handoff cancellation. Only the original
                    // install can take the Off cleanup that browse deferred.
                    if (originSurvived && shouldStopOriginInBrowse()) {
                        userStopIntent = intent
                        true
                    } else {
                        replayOriginEnd = originSurvived && reserved != null &&
                            settleRecordingNextOrigin(handoff, intent)
                        false
                    }
                }
                if (stopOrigin) {
                    publishExplicitStopLocked()
                    forgetRecordingRecoveryLocked()
                    explicitStopLocked()
                } else if (replayOriginEnd) {
                    presentation.publishPlayerState()
                } else if (unadoptedRecordingNextIsCurrent(handoff, reserved)) stopPlayback()
            }
        }
    }

    private fun settleRecordingNextOrigin(handoff: RecordingNextHandoff, intent: Long): Boolean {
        if (session.observation.value.currentSession !== handoff.press.selection.currentSession) return false
        val replayEnd = _stopSequence.value == handoff.originStopSequence &&
            !coordinator.playerCleanupPending.value && player.playbackState == Player.STATE_ENDED
        if (replayEnd || healthyActiveTarget() == handoff.origin) recordingTargetIntent = intent
        if (replayEnd) {
            // The reservation can suppress the original EOF callback even when nothing installs.
            val reachedAt = recordingFileOrigin?.plus(player.currentPosition.milliseconds)
            recordTargetEndLocked(handoff.press.epoch, reachedAt)
        }
        return replayEnd
    }

    private suspend fun installRecordingOffer(
        owner: CurrentSessionObservation,
        offer: RecordingEndOffer,
        intent: Long,
        keepOriginalRequest: Boolean = false,
        installAllowed: () -> Boolean = { true },
    ): PlaybackTargetResult? {
        val observation = session.observation.value
        return try {
            if (observation.currentSession !== owner) null else when (offer) {
                is RecordingEndOffer.Recording ->
                    playRecording(RecordingPlaybackSelection(owner, offer.entry.id),
                        offer.start.toPlaybackStart(),
                        (offer.start as? RecordingEndStart.AtTime)?.at, intent,
                        keepOriginalRequest = keepOriginalRequest, requireOriginalOwner = true,
                        installAllowed = installAllowed,
                    )
                is RecordingEndOffer.WatchLive ->
                    LivePlaybackSelection(owner, offer.channelId).let {
                        playLive(it, intent, LiveOfferFence(it, intent, installAllowed))
                    }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun recordingOfferOutcome(
        target: AppPlaybackTarget, continuity: Long?, owns: () -> Boolean,
    ): RecordingEndOutcome? = when {
        !owns() -> RecordingEndOutcome.SUPERSEDED
        !recordingOfferInstalled(target, continuity) -> RecordingEndOutcome.FAILED
        state.value is AppPlaybackState.Failed || activeTargetEpoch == endedTargetEpoch.value ->
            RecordingEndOutcome.FAILED
        state.value.presented -> RecordingEndOutcome.PRESENTED
        else -> null // The same install is still starting or recovering.
    }

    private fun recordingOfferInstalled(target: AppPlaybackTarget, continuity: Long?): Boolean =
        continuity != null && _activeTarget.value == target && targetContinuity == continuity

    private fun settleRecordingOfferPresentation(
        outcome: RecordingEndOutcome?, onPresented: () -> Boolean,
    ): RecordingEndOutcome? = when {
        outcome != RecordingEndOutcome.PRESENTED -> outcome
        player.playbackState == Player.STATE_ENDED -> RecordingEndOutcome.FAILED
        !onPresented() -> RecordingEndOutcome.SUPERSEDED
        else -> outcome
    }

    private suspend fun awaitRecordingOffer(
        target: AppPlaybackTarget,
        intent: Long,
        result: PlaybackTargetResult?,
        owns: () -> Boolean,
        onPresented: () -> Boolean,
        onFailed: suspend (installed: Boolean) -> Unit,
    ): RecordingEndOutcome {
        val continuity = targetCommands.serialize(onClosed = { null }, countsAsArrival = false) {
            val installed = when (target) {
                is AppPlaybackTarget.Live -> servedIntent.get() == intent
                is AppPlaybackTarget.Recording -> recordingTargetIntent == intent
            }
            targetContinuity.takeIf { result?.isStarted == true && installed && _activeTarget.value == target }
        }
        fun outcome() = recordingOfferOutcome(target, continuity, owns)
        val superseded = { RecordingEndOutcome.SUPERSEDED }
        while (true) {
            combine(state, activeTarget, viewingIntent, endedTargetEpoch, session.observation) { _, _, _, _, _ ->
                outcome() != null
            }.first { it }
            val resolved = targetCommands.serialize(onClosed = superseded, countsAsArrival = false) {
                val current = synchronized(intentLock) {
                    // Hand off the route under the same ownership check as presentation.
                    settleRecordingOfferPresentation(outcome(), onPresented)
                }
                if (current == RecordingEndOutcome.FAILED) withContext(NonCancellable) {
                    onFailed(recordingOfferInstalled(target, continuity))
                }
                current
            }
            if (resolved != null) return resolved
        }
    }
    @Volatile
    private var activeLiveSelection: LivePlaybackSelection? = null
    private var activeTargetUserConnection: UserConnection? = null
    /** The profile configuration [activeLiveSelection] was tuned under; a reconnect retunes only within it. */
    private var activeLiveProfileGeneration = -1L
    /** The target whose reconnect retune failed: its recovery attempts retry until one starts or the budget runs out. */
    private var reconnectRecoveryEpoch: Long? = null
    /**
     * The epoch of the target the active one continues: a live recovery retune of the same
     * channel keeps it, every other commit begins its own. Written after [activeTargetEpoch], so a
     * reader that sees a new value also sees that commit's epoch.
     */
    @Volatile
    private var targetContinuity: Long? = null
    @Volatile
    private var targetInstallationInProgress = false
    /** Nonempty current-item replacement witnesses; removing the predecessor is not a new source. */
    @Volatile
    private var playerSources = 0L
    /** The live install in progress, for the escalations its new source already reports. */
    @Volatile
    private var liveInstall: LiveInstallAttribution? = null

    /** Exact installed item, never a media-id match against an application replacement. */
    @Volatile
    private var ownedMediaItem: MediaItem? = null
    private val tunnelingRecoveryError = MutableStateFlow<PlaybackException?>(null)
    // A retry or a first picture spends this option for the rest of the zap/start, across retunes.
    private var decoderRetrySpentContinuity: Long? = null
    // Unlike command arrivals, these are viewer transport/lifecycle changes, not settings work.
    private val decoderRetryTransportGeneration = AtomicLong()
    private var departedEpoch: Long? = null
    private var bufferRecovery: LiveRecoveryFence? = null
    @Volatile
    private var exhaustedRecoveryEpoch: Long? = null
    @Volatile
    private var exhaustedRecoveryInstall: LiveInstallAttribution? = null
    /** Presentation fence for a coordinator stop retry, never Player cleanup identity. */
    private data class LiveRetirementRetry(
        val epoch: Long?,
        val install: LiveInstallAttribution?,
        val target: AppPlaybackTarget?,
        val intent: Long,
    )
    @Volatile
    private var liveRetirement: LiveRetirementRetry? = null

    /**
     * [sourceGeneration]: [playerSources] when the install began; [selection]: the session-bound
     * selection it installs; [committedEpoch]: its commit, if it commits.
     */
    private class LiveInstallAttribution(
        val sourceGeneration: Long,
        val selection: LivePlaybackSelection,
        val intent: Long,
    ) {
        @Volatile
        var committedEpoch: Long? = null
    }
    private var lastLiveChannelId: ChannelId? = null
    // Simple continuation owns a channel and intent together; Full Retry keeps its last request.
    @Volatile
    private var lastLiveAttempt: Pair<ChannelId, Long>? = null
    // Paired with the actual published state, not the next tune.
    @Volatile
    private var publishedLiveFailure: Pair<AppPlaybackState.Failed, Long>? = null

    /** The viewing intent whose start last refilled the live retune budget. */
    private var liveBudgetIntent: Long? = null
    private var installedLiveStreamProfileId: StreamProfileId? = null
    private var lastRecordingRequest: Pair<DvrEntryId, RecordingPlaybackStart>? = null
    /** A released source, not a stopped viewing target; only foreground may reopen it. */
    private var backgroundRecordingEpoch: Long? = null
    private var backgroundRecordingPlayWhenReady = false
    private var ownsKeptAudioDisable = false
    // Where the failed or lost recording target last stood; only Retry and route restoration read it.
    private var recordingRecovery: RecordingRecoveryPosition? = null
    /** Written under the command serializer, read at arrival by the transport commands. */
    @Volatile
    private var foreground = true
    // The stall watchdog samples on the player's thread; its recovery runs as a serialized command.
    private val stallHandler = Handler(player.applicationLooper)
    private val stallWatch = PlaybackStallWatch()
    private var stallPolling = false
    @Volatile
    private var stallRecoveryQueued = false
    /** The last automatic stall recovery, its budget. Read and written under the serializer. */
    private var lastStallRecovery: StallRecovery? = null
    /** The stall recovery whose install retires the stuck target first, so its decoders are fresh. */
    private var freshDecoderRecovery: Any? = null
    /** The target epoch whose source [stopForFreshDecoder] retired during the install in progress. */
    private var retiredTargetEpoch: Long? = null
    /** Whether a recovery, not a viewer's zap or retry, retired [retiredTargetEpoch]. */
    private var retiredForRecovery = false
    @Volatile
    private var stallRecoveries = 0
    /**
     * A live stall recovered once: this device's decoders do not survive a live source switch,
     * so for the rest of the process every live zap stops the old target first. Memory only and
     * off by default, so devices that never stall keep the fast zap.
     */
    @Volatile
    private var freshDecoderPerZap = false
    /** A paused seek's picture refresh plays the player ([nudgePausedSeekLocked]); written under the serializer. */
    @Volatile
    private var pausedSeekNudging = false
    private val audioInterruptions: AudioInterruptionController = AudioInterruptionController(
        player = player,
        coordinator = coordinator,
        scope = scope,
        targetCommands = targetCommands,
        audioFocus = audioFocus,
        audioTracks = audioTracks,
        livePauseController = livePauseController,
        livePlaybackObservation = coordinator.livePlaybackObservation,
        _activeTarget = _activeTarget,
        foreground = { foreground },
        activeTargetEpoch = { activeTargetEpoch },
        cancelRecoveryForInterruptionLocked = liveRecovery::cancelOnInterruptionLocked,
        resumeInterruptedRecoveryLocked = ::resumeInterruptedLiveRecoveryLocked,
        holdPlayingPicture = { presentation.holdPlayingPictureLocked(it) },
    )
    val isInterruptionMuted: Boolean get() = audioInterruptions.interruptionMuted
    val hasAudioInterruption: Boolean get() = audioInterruptions.interruption != null
    val state = presentation.state
    val activeTarget = _activeTarget.asStateFlow()
    private val _liveStartUndisturbed = MutableStateFlow(false)
    /** This live tune has not paused or received a Pause/Play command, including during admission. */
    val liveStartUndisturbed = _liveStartUndisturbed.asStateFlow()
    private var pendingLiveSelectionDisturbed = false
    /** The installed or rejected recording selection owning [recordingAdmission]; not proof of playback. */
    val recordingSelection = _recordingSelection.asStateFlow()
    val recordingAdmission = _recordingAdmission.asStateFlow()
    @OptIn(ExperimentalTvheadendApi::class)
    val recordingPlaybackFailure = coordinator.recordingPlaybackFailure.combine(tunnelingRecoveryError) { _, _ ->
        // Read both current values: a retired SDK failure must not pair with a released claim.
        coordinator.recordingPlaybackFailure.value?.takeIf { tunnelingRecoveryError.value == null }
            ?.let { RecordingFailureDetail(it.category, it.detail) }
    }.stateIn(scope, SharingStarted.Eagerly, null)
    val livePlaybackObservation = coordinator.livePlaybackObservation
    val diagnostics = presentation.diagnostics
    val videoPresentation = presentation.videoPresentation

    @OptIn(ExperimentalTvheadendApi::class)
    private val recordingContinuationJob = scope.launch {
        coordinator.pendingRecordingRecoveryPosition.collect {
            targetCommands.runIfOpen {
                if (!targetInstallationInProgress && state.value.presented) retirePresentedRecordingContinuation()
            }
        }
    }

    private val settingsJob = scope.launch {
        launch {
            settings.playerSettings.map { it.tunnelingEnabled }.distinctUntilChanged().collect {
                audioTracks.observeTunnelingSetting(it)
            }
        }
        launch {
            settings.playerSettings.distinctUntilChanged().collect {
                targetCommands.serialize(onClosed = {}) {
                    val latest = settings.playerSettings.first()
                    recordingMarkers.applySettings(recordingMarkSettings(latest, playingRecording()))
                    audioTracks.applyPlayerSettingsLocked(latest)
                    audioTracks.applyAudioPassthroughLocked(effectiveAudioPassthrough(
                        latest.audioPassthroughEnabled, audioOutputs.personalOutputConnected.value,
                    ))
                    presentation.publishDiagnostics()
                }
            }
        }
        launch {
            settings.recordingAdBreaks.choices.collect {
                targetCommands.serialize(onClosed = {}) {
                    // Only the marks follow this choice: track preferences are not reapplied.
                    recordingMarkers.applySettings(
                        recordingMarkSettings(settings.playerSettings.first(), playingRecording()),
                    )
                }
            }
        }
        launch {
            audioOutputs.personalOutputConnected.collect {
                targetCommands.serialize(onClosed = {}) {
                    // Read both sources after acquiring the lock; output changes must not
                    // reapply unrelated track preferences. The tracks owner deduplicates
                    // applied modes while still allowing later inputs to retry a failure.
                    val latest = settings.playerSettings.first()
                    audioTracks.applyAudioPassthroughLocked(effectiveAudioPassthrough(
                        latest.audioPassthroughEnabled, audioOutputs.personalOutputConnected.value,
                    ))
                }
            }
        }
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private val declaredVideoFrameDuration = coordinator.declaredVideoFrameDuration

    /** The server's declared frame duration is the display rate request's only source. */
    private val declaredFrameDurationJob = scope.launch {
        declaredVideoFrameDuration.collect(frameRate::onDeclared)
    }

    /**
     * Records a stop, issue or full buffer as it shows. Reactions wait behind a running command, so a
     * stop the server restarts meanwhile would never reach them.
     */
    private val liveLossJob = scope.launch {
        livePlaybackObservation.collect { observation ->
            val observedEpoch = activeTargetEpoch
            if (observation is LivePlaybackObservation.Active && observedEpoch != null) {
                val notice = observation.keptLiveLossNotice() ?: BackgroundPlaybackNotice.TUNER_LOST.takeIf {
                    foregroundPlaybackLifecycle.isKeeping(observedEpoch) &&
                        observation.timeshiftState == LiveTimeshiftState.Unavailable &&
                        observedLiveLoss?.epoch != observedEpoch
                }
                if (notice != null &&
                    (notice != BackgroundPlaybackNotice.LIMIT_EXPIRED || observedLiveLoss?.epoch != observedEpoch)
                ) {
                    observedLiveLoss = ObservedLiveLoss(observedEpoch, notice)
                }
            }
        }
    }

    private val livePlaybackObservationJob = scope.launch {
        livePlaybackObservation.collect { observation ->
            val observedEpoch = activeTargetEpoch
            // Observations arrive several times a second: they must not end a paused seek's refresh.
            targetCommands.serialize(onClosed = {}, countsAsArrival = false) {
                if (livePlaybackObservation.value == LivePlaybackObservation.Departed) {
                    withdrawDepartedTargetLocked()
                    return@serialize
                }
                // The recorded stop releases the keep even if the server restarted the stream since.
                if (observedEpoch == activeTargetEpoch && foregroundPlaybackLifecycle.isKeeping(observedEpoch)) {
                    keptLiveLoss(observedEpoch)?.let { notice ->
                        applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(observedEpoch, notice))
                        return@serialize
                    }
                }
                // Before the play intent: an unresolved local pause is not a server resume, and a
                // just-resolved one keeps its own outcome (an ambiguous result stays paused).
                val resolvedPause = livePauseController.resolvePendingLivePauseLocked()
                livePauseController.publishLivePause()
                val active = livePlaybackObservation.value as? LivePlaybackObservation.Active
                val timeshift = active?.timeshiftState as? LiveTimeshiftState.Available
                if (timeshift?.playbackPaused == true) _liveStartUndisturbed.value = false
                if (foreground && !targetInstallationInProgress && !audioInterruptions.interruptionPaused && !audioInterruptions.interruptionMuted &&
                    !resolvedPause && livePauseController.pendingLivePauseEpoch != activeTargetEpoch
                ) {
                    observedLivePlayIntent(
                        activeTarget = _activeTarget.value,
                        serverPaused = timeshift?.playbackPaused,
                    )?.let { play ->
                        val resumed = play && !player.playWhenReady
                        player.playWhenReady = play
                        // Playing again without the viewer's Play: a recovery its pause held goes on.
                        if (resumed) resumeInterruptedLiveRecoveryLocked()
                    }
                }
                presentation.publishDiagnostics()
            }
        }
    }

    private open inner class MarkerCommandsListener : Player.Listener {
        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
            recordingMarkers.onPlaybackChanged()
        }
    }

    private val listener = object : MarkerCommandsListener() {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            stallWatch.reset()
            watchForStall()
            resumeRecoveryOnPlayerChange()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            stallWatch.reset()
            recordingMarkers.onPositionDiscontinuity()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            resumeRecoveryOnPlayerChange()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (livePlaybackObservation.value != LivePlaybackObservation.Departed) {
                audioTracks.onMediaItemTransition()
                subtitleTracks.onMediaItemTransition()
            }
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
            if (livePlaybackObservation.value != LivePlaybackObservation.Departed) {
                audioTracks.onTrackSelectionParametersChanged(parameters)
                subtitleTracks.onTrackSelectionParametersChanged(parameters)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            presentation.endChannelStartIfAudioPlaying(tracks)
            recordingMarkers.onTracksChanged()
            // Known tracks without video (radio): nothing to request. Empty tracks during a zap keep the rate.
            if (tracks.groups.isNotEmpty() && !tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO)) {
                frameRate.reset()
            } else if (tracks.containsType(androidx.media3.common.C.TRACK_TYPE_VIDEO)) {
                // Video again after a reset: the declaration may be unchanged, so the flow says nothing.
                frameRate.onDeclared(declaredVideoFrameDuration.value)
            }
            if (livePlaybackObservation.value != LivePlaybackObservation.Departed) {
                audioTracks.onTracksChanged()
                subtitleTracks.onTracksChanged()
            }
            stallWatch.reset()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            watchForStall()
            if (!holdsPlayerStateCallbacks() && !coordinator.playerCleanupPending.value && targetCommands.isOpen()) {
                if (policy.trace.enabled && playbackState == Player.STATE_READY) {
                    policy.trace.ready(activeTargetEpoch)
                }
                if (playbackState == Player.STATE_ENDED && activeTarget.value is AppPlaybackTarget.Recording) {
                    val epoch = activeTargetEpoch
                    val stopSequence = _stopSequence.value
                    val reachedAt = recordingFileOrigin?.plus(player.currentPosition.milliseconds)
                    scope.launch {
                        targetCommands.serialize(onClosed = {}, countsAsArrival = false) {
                            if (epoch == null || activeTargetEpoch != epoch || _stopSequence.value != stopSequence) {
                                return@serialize
                            }
                            recordTargetEndLocked(epoch, reachedAt)
                            presentation.publishPlayerState()
                        }
                    }
                } else {
                    presentation.publishPlayerState()
                }
                if (playbackState == Player.STATE_READY) livePauseController.onTargetReady(activeTargetEpoch)
            }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            recordingMarkers.onPlaybackChanged()
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                val currentItem = player.currentMediaItem
                if (currentItem != null && currentItem !== ownedMediaItem) playerSources++
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            recordingMarkers.onPlaybackChanged()
            watchForStall()
            val canPublish = !holdsPlayerStateCallbacks() && !coordinator.playerCleanupPending.value &&
                targetCommands.isOpen()
            val endedRecording = player.playbackState == Player.STATE_ENDED &&
                activeTarget.value is AppPlaybackTarget.Recording
            if (canPublish && !endedRecording) {
                presentation.publishPlayerState()
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // A source replacement can clear its predecessor's error within this dispatch.
            if (events.contains(Player.EVENT_PLAYER_ERROR) &&
                !targetInstallationInProgress && targetCommands.isOpen()
            ) {
                publishPlayerError()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            targetCommands.runIfOpen { recoverRefusedTunneling(error) }
        }
    }

    private fun holdsPlayerStateCallbacks(): Boolean =
        backgroundRecordingEpoch != null || targetInstallationInProgress

    /** Samples while Media3 has a target to play; player events start it again after a pause. */
    private val stallPoll = object : Runnable {
        override fun run() {
            stallPolling = false
            val sample = targetCommands.readIfOpen { stallSampleLocked() }
            if (sample == null) stallWatch.reset()
            else stallWatch.onSample(sample, SystemClock.uptimeMillis())?.let { recoverStall(it, sample.epoch) }
            watchForStall()
        }
    }

    init {
        targetCommands.runIfOpen {
            player.addListener(listener)
            // The app votes on the video surface itself (PlayerVideoSurface); Media3 never does.
            player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            player.setVideoFrameMetadataListener(frameRate.listener)
            presentation.seekDiagnosticsListener?.let(player::addAnalyticsListener)
        }
    }

    /**
     * Starts [selection]. Without [intent] this call is new viewing intent. With the intent
     * the live screen noted when it accepted the channel ([notePlaybackIntent]) it adds none,
     * and returns null without touching playback when a user stop was asked for under that
     * intent or later (see [isPlaybackIntentStopped]): the viewer's Stop came last.
     * While it is the latest intent the selection is pending from this call on (unless
     * [noteLiveSelection] registered it earlier): a Pause meanwhile belongs to it. A call
     * cancelled or shut down before its start ended the selection abandons it
     * ([abandonLiveSelection]); a restart registers it again.
     * A restart under the same [intent] (the screen's resume or wake of its channel) keeps the
     * retune budget that intent has spent: one viewing intent, one deadline.
     */
    suspend fun playLive(selection: LivePlaybackSelection, intent: Long? = null): PlaybackTargetResult? =
        playLive(selection, intent, offer = null)

    private class LiveOfferFence(
        val selection: LivePlaybackSelection,
        val intent: Long,
        val stillEligible: () -> Boolean,
    )

    private suspend fun playLive(
        selection: LivePlaybackSelection,
        intent: Long?,
        offer: LiveOfferFence?,
    ): PlaybackTargetResult? {
        val generation = intent ?: notePlaybackIntent()
        noteLiveSelection(generation)
        try {
            return startLiveSelection(selection, intent, generation, offer)
        } finally {
            // Nothing left if the start committed, failed or was withdrawn: they ended it.
            abandonLiveSelection(generation)
        }
    }

    /** The installed live tune's presentation, not independently consumed UI state/track snapshots. */
    fun liveTargetPresentation(selection: LivePlaybackSelection, intent: Long? = null): AppLiveTargetPresentation? =
        liveTargetPresentation(selection, intent, acceptNewerIntent = false)

    fun currentLiveRequestPresentation(selection: LivePlaybackSelection, minimumIntent: Long?): AppLiveTargetPresentation? =
        liveTargetPresentation(selection, minimumIntent, acceptNewerIntent = true)

    /** The saved-settings identity captured with this installed playback session. */
    fun liveTargetUserConnection(selection: LivePlaybackSelection): UserConnection? =
        targetCommands.readIfOpen {
            activeTargetUserConnection.takeIf {
                installedLiveTargetEpochLocked(selection, intent = null) != null &&
                    session.observation.value.currentSession === selection.currentSession
            }
        }

    fun recordingTargetUserConnection(selection: RecordingPlaybackSelection): UserConnection? =
        targetCommands.readIfOpen {
            activeTargetUserConnection.takeIf {
                !targetInstallationInProgress && activeTargetEpoch != null &&
                    _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId) &&
                    _recordingSelection.value == selection &&
                    session.observation.value.currentSession === selection.currentSession
            }
        }

    private fun liveTargetPresentation(
        selection: LivePlaybackSelection,
        intent: Long?,
        acceptNewerIntent: Boolean,
    ): AppLiveTargetPresentation? =
        targetCommands.readIfOpen {
            val frame = videoPresentation.value
            val ownsIntent = if (acceptNewerIntent) {
                ownsLiveOutcome(selection.channelId, intent, _activeTarget.value, servedIntent.get())
            } else intent == null || intent == playbackRequests.get() && !isPlaybackIntentStopped(intent)
            if (!ownsIntent || installedLiveTargetEpochLocked(selection, intent.takeUnless { acceptNewerIntent }) != frame.epoch ||
                session.observation.value.currentSession !== selection.currentSession
            ) return@readIfOpen null
            val tracks = player.currentTracks
            AppLiveTargetPresentation(
                epoch = frame.epoch,
                visible = frame.visible,
                playing = state.value is AppPlaybackState.Playing && player.isPlaying && player.playerError == null,
                audioOnly = tracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected } &&
                    tracks.groups.none { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO },
            )
        }

    /** A queued selection must not inherit the previous attempt's terminal state. */
    fun liveRequestFailure(channel: ChannelId, intent: Long?, state: AppPlaybackState): AppPlaybackState.Failed? =
        targetCommands.readIfOpen {
            val (failure, failureIntent) = publishedLiveFailure ?: return@readIfOpen null
            failure.takeIf {
                it === state && it === presentation.state.value &&
                    ownsLiveOutcome(channel, intent, it.target, failureIntent)
            }
        }

    private fun ownsLiveOutcome(
        channel: ChannelId, minimumIntent: Long?, target: AppPlaybackTarget?, intent: Long): Boolean =
        target is AppPlaybackTarget.Live && !isPlaybackIntentStopped(intent) &&
            ownsCurrentLiveOutcome(channel, minimumIntent, target, intent, playbackRequests.get())

    /** Installation receipt for cleanup, even if the profile or a newer intent withdrew visibility. */
    fun installedLiveTargetEpoch(selection: LivePlaybackSelection, intent: Long): Long? =
        targetCommands.readIfOpen { installedLiveTargetEpochLocked(selection, intent) }

    private fun installedLiveTargetEpochLocked(selection: LivePlaybackSelection, intent: Long?): Long? =
        activeTargetEpoch?.takeIf {
            !targetInstallationInProgress &&
                _activeTarget.value == AppPlaybackTarget.Live(selection.channelId) &&
                activeLiveSelection?.channelId == selection.channelId &&
                activeLiveSelection?.currentSession === selection.currentSession &&
                (intent == null || intent == servedIntent.get())
        }

    private suspend fun startLiveSelection(
        selection: LivePlaybackSelection,
        intent: Long?,
        generation: Long,
        offer: LiveOfferFence?,
    ): PlaybackTargetResult? =
        serializeViewerStart(generation, onClosed = { PlaybackTargetResult.SHUT_DOWN }) {
            if (intent != null && isPlaybackIntentStopped(intent) || !liveOfferStillCurrent(offer)) {
                endLiveSelection(generation)
                return@serializeViewerStart null
            }
            // A restart under the same intent (a resume, a wake) keeps the start's budget:
            // otherwise a channel that never presents would restart its wait on every resume.
            val refill = generation != liveBudgetIntent || lastLiveChannelId != selection.channelId
            if (refill) {
                liveRecovery.resetBackoffLocked()
                liveBudgetIntent = generation
            } else if (refusesUnpresentedRestartLocked(selection.channelId)) {
                endLiveSelection(generation)
                return@serializeViewerStart null
            }
            if (policy.trace.enabled) policy.trace.tuneAdmitted()
            val previousLiveStart = synchronized(intentLock) {
                val previous = _liveStartUndisturbed.value
                _liveStartUndisturbed.value = !pendingLiveSelectionDisturbed
                previous
            }
            lastLiveChannelId = selection.channelId
            if (offer == null) forgetRecordingRecoveryLocked()
            val startEpoch = presentationEpoch.snapshot()
            var started = false
            val result = try {
                playLive(
                    channelId = selection.channelId,
                    recovering = false,
                    expectedPresentationEpoch = startEpoch,
                    servedGeneration = generation,
                    offer = offer,
                ).also {
                    started = it?.isStarted == true
                    if (!refill) liveRecovery.noteRetuneLocked(it)
                }
            } finally {
                if (!started) {
                    val retainedLive = healthyActiveTarget() is AppPlaybackTarget.Live
                    synchronized(intentLock) {
                        _liveStartUndisturbed.value = retainedLive && previousLiveStart && !pendingLiveSelectionDisturbed
                    }
                }
                settleCancelledStartLocked(startEpoch, generation)
            }
            // A commit ended the selection. Otherwise the start failed while the previous live
            // target stayed: a Pause the viewer gave meanwhile is still the latest transport
            // intent, so it applies to that retained target.
            if (endLiveSelection(generation)) pauseRetainedLiveTargetLocked()
            if (result?.isStarted != true && result != PlaybackTargetResult.DEPARTED &&
                generation == playbackRequests.get() && !isPlaybackIntentStopped(generation) &&
                healthyActiveTarget() is AppPlaybackTarget.Live &&
                livePlaybackObservation.value is LivePlaybackObservation.Active
            ) {
                // The completed selection fell back to the retained target. Old queued reports
                // keep their old intent; fresh reports now belong to this completed selection.
                servedIntent.set(generation)
            }
            result
        }

    /**
     * Applies a Pause held for a selection that ended without installing a target of its own
     * to the live target that plays instead. A rejection restores its play state and shows
     * [livePauseNotice], as a dropped pending pause does; an ambiguous result stays paused.
     */
    private suspend fun pauseRetainedLiveTargetLocked() {
        if (!foreground || activeTargetEpoch == null || _activeTarget.value !is AppPlaybackTarget.Live) return
        val result = pauseTimeshiftPlaybackLocked()
        if (result?.disposition == TimeshiftCommandDisposition.NOT_ACCEPTED && foreground &&
            targetCommands.isOpen()
        ) {
            livePauseController.noticeLivePauseUnavailable()
        }
    }

    private fun liveOfferStillCurrent(offer: LiveOfferFence?): Boolean = offer == null ||
        offer.intent == playbackRequests.get() && !isPlaybackIntentStopped(offer.intent) &&
        session.observation.value.currentSession === offer.selection.currentSession && offer.stillEligible()

    private suspend fun installLiveTarget(
        selection: LivePlaybackSelection,
        options: LivePlaybackOptions,
        offer: LiveOfferFence?,
        expectedPresentationEpoch: Long,
        stillEligible: () -> Boolean,
        retainInterruptionMute: Boolean,
    ): PlaybackTargetResult {
        val result = when (val target = coordinator.setLiveTarget(
            session = session,
            currentSession = selection.currentSession,
            channelId = selection.channelId,
            options = options,
        )) {
            is LivePlaybackTargetResult.Bound -> target.result
            LivePlaybackTargetResult.ObservationExpired -> PlaybackTargetResult.NOT_READY
            LivePlaybackTargetResult.TargetUnavailable -> PlaybackTargetResult.TARGET_UNAVAILABLE
        }
        if (!result.isStarted || liveOfferStillCurrent(offer) && stillEligible()) return result
        // The SDK owns this source now, but it hasn't received Play or an app target receipt.
        // Still under the same target command: retire it before a successor can install.
        withContext(NonCancellable) {
            if (targetCommands.isOpen() && presentationEpoch.isCurrent(expectedPresentationEpoch)) {
                stopPlayback(preserveInterruptionMute = retainInterruptionMute)
                endCleanupSequence = _stopSequence.value
            }
        }
        return PlaybackTargetResult.NOT_READY
    }

    private suspend fun playLive(
        channelId: ChannelId,
        recovering: Boolean,
        expectedPresentationEpoch: Long = presentationEpoch.snapshot(),
        recoverySelection: LivePlaybackSelection? = null,
        playWhenReady: Boolean = true,
        // The intent a start or retry installs for; the committed target serves it (servedIntent).
        servedGeneration: Long? = null,
        // The viewer's Retry (see retryLive): a fresh start, not recovery, for presentation and audio.
        viewerRetry: Boolean = false,
        recoveryFence: LiveRecoveryFence? = null,
        // retuneAfterReconnect: the profile generation it admitted, which must hold until install.
        reconnectGeneration: Long? = null,
        offer: LiveOfferFence? = null,
        decoderRetryArrival: Long? = null,
        publishRetryStarting: Boolean = true,
        stillEligible: () -> Boolean = { true },
    ): PlaybackTargetResult? {
        if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
        fun offerOwnerMatches() = stillEligible() && liveOfferStillCurrent(offer)
        if (!offerOwnerMatches()) return null
        val attemptIntent = servedGeneration ?: recoveryFence?.viewingIntent ?: servedIntent.get()
        lastLiveAttempt = channelId to attemptIntent
        val recoveryIntent = playbackRequests.get()
        fun canContinueRecovery() = recoveryFence == null ||
            canContinueRecoveryLocked(recoveryFence, playWhenReady, decoderRetryArrival)
        val reconnectAdmitted = { reconnectGeneration == null || profileStillCurrent(reconnectGeneration) }
        val keptTarget = if (reconnectGeneration != null) ::reconnectingActiveTarget else ::healthyActiveTarget
        presentationEpoch.publishIfCurrent(expectedPresentationEpoch) {
            if (!recovering && _activeTarget.value == null ||
                publishRetryStarting && viewerRetry && healthyActiveTarget() == null
            ) {
                presentation.publishStarting()
            }
        }
        val playerSettings = settings.playerSettings.first()
        if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
        if (!offerOwnerMatches()) return null
        if (!canContinueRecovery()) return null
        // An explicit first request configures persisted output even when its target is
        // unavailable. Recovery defers all Player configuration until its reads are rechecked.
        if (recoveryFence == null) audioTracks.configureAudioOutputBeforeFirstTargetLocked(effectiveAudioPassthrough(
            playerSettings.audioPassthroughEnabled, audioOutputs.personalOutputConnected.value,
        ))
        // A server save counts its generation before it replaces the session: until the profile is
        // applied again, the session read below may still be the previous server's.
        val profileGeneration = profileOwner.configurationGeneration.value
            .takeIf { profileOwner.serverProfile.value != null } ?: -1L
        if (!reconnectAdmitted()) return null
        val profileSelection = currentLivePlaybackSelection(session.observation.value, channelId)
        val userConnection = profileOwner.playbackUserConnection
        if (profileSelection == null) {
            return completeUnavailableTarget(
                expectedPresentationEpoch = expectedPresentationEpoch,
                target = AppPlaybackTarget.Live(channelId),
                result = unavailableLiveTargetResult(channelId),
                failureReason = AppPlaybackFailureReason.OTHER,
                keptTarget = keptTarget,
                liveIntent = attemptIntent,
            )
        }
        if (
            recoverySelection != null &&
            profileSelection.currentSession !== recoverySelection.currentSession
        ) {
            return completeUnavailableTarget(
                expectedPresentationEpoch = expectedPresentationEpoch,
                target = AppPlaybackTarget.Live(channelId),
                result = PlaybackTargetResult.NOT_READY,
                failureReason = AppPlaybackFailureReason.OTHER,
                keptTarget = keptTarget,
                liveIntent = attemptIntent,
            )
        }
        val streamProfileId = profileOwner.selectedStreamProfileIdFor(profileSelection.currentSession, channelId)
        val liveTarget = AppPlaybackTarget.Live(channelId)
        val audioResult = audioTracks.loadStoredAudioLocked(liveTarget, canApply = ::canContinueRecovery)
        if (!canContinueRecovery()) return null
        audioResult?.let { return it }
        val subtitleResult = subtitleTracks.loadStoredSubtitlesLocked(liveTarget, canApply = ::canContinueRecovery)
        if (!canContinueRecovery()) return null
        subtitleResult?.let { return it }
        if (!offerOwnerMatches()) return null
        val selection = offer?.selection ?: currentLivePlaybackSelection(session.observation.value, channelId)
        if (selection == null) {
            return completeUnavailableTarget(
                expectedPresentationEpoch = expectedPresentationEpoch,
                target = AppPlaybackTarget.Live(channelId),
                result = unavailableLiveTargetResult(channelId),
                failureReason = AppPlaybackFailureReason.OTHER,
                keptTarget = keptTarget,
                liveIntent = attemptIntent,
            )
        }
        if (
            selection.currentSession !== profileSelection.currentSession ||
            recoverySelection != null &&
            selection.currentSession !== recoverySelection.currentSession
        ) {
            return completeUnavailableTarget(
                expectedPresentationEpoch = expectedPresentationEpoch,
                target = AppPlaybackTarget.Live(channelId),
                result = PlaybackTargetResult.NOT_READY,
                failureReason = AppPlaybackFailureReason.OTHER,
                keptTarget = keptTarget,
                liveIntent = attemptIntent,
            )
        }
        fun decoderRetrySuperseded() = decoderRetryArrival != null &&
            decoderRetryOvertaken(decoderRetryArrival, recoveryIntent, selection.currentSession)
        fun decoderRetryStopPending() = decoderRetryArrival != null && hasPendingSessionStop(recoveryIntent)
        val retainInterruptionMute = recovering && !viewerRetry && audioInterruptions.interruptionMuted
        if (recoveryFence != null) audioTracks.configureAudioOutputBeforeFirstTargetLocked(effectiveAudioPassthrough(
            playerSettings.audioPassthroughEnabled, audioOutputs.personalOutputConnected.value,
        ))
        val timeshiftPeriod = policy.liveTimeshiftPeriod(playerSettings)
        val liveOptions = LivePlaybackOptions(streamProfileId = streamProfileId, timeshiftPeriod = timeshiftPeriod)
        var committed = false
        // The viewer paused this channel before it started: that Pause replaces the startup Play.
        var heldPause = false
        var checkStartupError = false
        // The load control must know the target kind before the source is prepared.
        startupBuffer?.targetInstalling(live = true)
        backgroundRecordingEpoch = null
        // Read before the SDK can replace the player's source for this install.
        val install =
            LiveInstallAttribution(sourceGeneration = playerSources, selection = selection, intent = attemptIntent)
        liveInstall = install
        val result = try { installTargetForPresentation(
            expectedPresentationEpoch = expectedPresentationEpoch,
            canInstall = { offerOwnerMatches() && reconnectAdmitted() && canContinueRecovery() },
            keptTarget = keptTarget,
            installTarget = {
                if (!targetCommands.isOpen()) {
                    PlaybackTargetResult.SHUT_DOWN
                } else if (!offerOwnerMatches() || !reconnectAdmitted()) {
                    PlaybackTargetResult.NOT_READY
                } else if (recoverySelection != null &&
                    (recoveryIntent != playbackRequests.get() || isPlaybackIntentStopped(recoveryIntent) ||
                        livePlaybackObservation.value == LivePlaybackObservation.Departed)
                ) {
                    PlaybackTargetResult.NOT_READY
                } else if (decoderRetryArrival != null) {
                    installDecoderRetry(selection, liveOptions) {
                        decoderRetrySuperseded() || decoderRetryStopPending()
                    }
                } else {
                    stopOtherKindBeforeInstall(live = true, expectedPresentationEpoch)
                    stopForFreshDecoder(recoveryFence, liveZap = true)
                    if (!offerOwnerMatches()) return@installTargetForPresentation PlaybackTargetResult.NOT_READY
                    installLiveTarget(
                        selection, liveOptions, offer, expectedPresentationEpoch, stillEligible, retainInterruptionMute)
                }
            },
            onStarted = started@{
                val epoch = presentationEpoch.beginIfCurrent(expectedPresentationEpoch)
                    ?: return@started
                presentationEpoch.publishIfCurrent(epoch) {
                    committed = true
                    if (retainInterruptionMute) {
                        // Recovery is not viewer consent to resume audio. Retire the old epoch's
                        // callback and keep consuming silently until an explicit focus request.
                        audioInterruptions.retainInterruptionMuteLocked()
                    } else audioInterruptions.clearAudioInterruptionLocked()
                    // A recovery retune replaces the very target its fence validated in this
                    // command, a reconnect retune the very target retuneAfterReconnect validated.
                    val continuesTarget = (recoverySelection != null || reconnectGeneration != null) &&
                        activeTargetEpoch == expectedPresentationEpoch &&
                        _activeTarget.value == AppPlaybackTarget.Live(selection.channelId)
                    if (continuesTarget && presentation.hasStartedPicture(expectedPresentationEpoch)) {
                        decoderRetrySpentContinuity = targetContinuity
                    }
                    activeTargetEpoch = epoch
                    activeLiveSelection = selection
                    activeTargetUserConnection = userConnection
                    installedLiveStreamProfileId = streamProfileId
                    activeLiveProfileGeneration = profileGeneration
                    // Whichever target this is, its epoch is new: no reconnect retry owns it.
                    reconnectRecoveryEpoch = null
                    if (!continuesTarget) targetContinuity = epoch
                    servedGeneration?.let(servedIntent::set)
                    livePauseController.dropPendingLivePauseLocked()
                    // From here on Pause and Play address this target itself.
                    heldPause = servedGeneration != null && endLiveSelection(servedGeneration)
                    livePauseController.noteTimeshiftRequestedLocked(epoch.takeIf { timeshiftPeriod > Duration.ZERO })
                    _activeTarget.value = AppPlaybackTarget.Live(selection.channelId)
                    if (offer != null) forgetRecordingRecoveryLocked()
                    install.committedEpoch = epoch
                    lastLiveChannelId = selection.channelId
                    _recordingSelection.value = null
                    _recordingAdmission.value = null
                    recordingMarkers.clearRecordingMarkers()
                    presentation.publishStarting()
                    if (policy.trace.enabled) policy.trace.tuneBound(epoch)
                    presentation.beginTargetPresentationLocked(epoch)
                    // Installation deliberately pauses the player. Judge a decoder error
                    // already on the committed item after applying the intended Play/Pause.
                    checkStartupError = player.playerError?.let(::isStartupDecoderError) == true
                    if (!checkStartupError && !decoderRetrySuperseded() && !decoderRetryStopPending()) {
                        if (offer == null) presentation.publishInstalledPlayerStateLocked()
                        else publishInstalledTargetStateLocked(epoch)
                    }
                    livePauseController.publishLivePause()
                }
            },
            onFailed = { targetResult ->
                if (stillEligible() && !decoderRetrySuperseded() && !decoderRetryStopPending()) publishTargetFailure(
                    expectedPresentationEpoch = expectedPresentationEpoch,
                    reason = AppPlaybackFailureReason.OTHER,
                    targetResult = targetResult,
                    target = AppPlaybackTarget.Live(channelId),
                    liveIntent = attemptIntent,
                )
            }
        ) } finally {
            if (liveInstall === install) liveInstall = null
        }
        if (committed) {
            val stopPending = decoderRetryStopPending()
            // An SDK install already completed: keep ownership for the queued command, but
            // don't hand the superseded replacement's picture or Play intent to presentation.
            if (stopPending || decoderRetrySuperseded()) {
                if (stopPending) retireDecoderRetryForPendingStop(recoveryIntent)
                return result
            }
            // STATE_READY reported while installation was in progress was not observed.
            if (player.playbackState == Player.STATE_READY) livePauseController.onTargetReady(activeTargetEpoch)
            // A start cut short leaves the install's stopped player: only a start meant to play
            // still owes its play.
            val plays = foreground && (retainInterruptionMute || (playWhenReady && !heldPause))
            var applied = false
            try {
                if (retainInterruptionMute && foreground) player.play()
                else applyPlayIntentToStartedTarget(result, playWhenReady, heldPause = heldPause)
                applied = true
            } finally {
                presentation.presentStartedTargetLocked(install.committedEpoch, playStillPending = plays && !applied)
                if (checkStartupError) publishPlayerError()
            }
            // Only a start the viewer is waiting for opens a start-up buffer window.
            startupBuffer?.liveStartApplied()
        }
        return result
    }

    private suspend fun installDecoderRetry(
        selection: LivePlaybackSelection, options: LivePlaybackOptions, superseded: () -> Boolean,
    ): PlaybackTargetResult {
        currentCoroutineContext().ensureActive()
        val binding = session.bindLivePlayback(selection.currentSession, selection.channelId)
        currentCoroutineContext().ensureActive()
        // Binding does not replace the source. A queued viewer command can still prevent install.
        if (superseded()) return PlaybackTargetResult.NOT_READY
        return when (binding) {
            is PlaybackBindingResult.Bound -> coordinator.setLiveTarget(binding.binding, options)
            PlaybackBindingResult.ObservationExpired -> PlaybackTargetResult.NOT_READY
            PlaybackBindingResult.TargetUnavailable -> PlaybackTargetResult.TARGET_UNAVAILABLE
        }
    }

    private fun hasPendingSessionStop(intent: Long): Boolean = synchronized(intentLock) {
        pendingStops > 0 && pendingStopIntent == intent && playbackRequests.get() == intent
    }

    private suspend fun retireDecoderRetryForPendingStop(intent: Long) {
        // A Stop that arrived inside SDK installation can still decline (e.g. its session
        // detached). Retire our replacement before yielding and leave the original failure.
        val error = checkNotNull(tunnelingRecoveryError.value)
        val failure = AppPlaybackState.Failed(
            reason = AppPlaybackFailureReason.OTHER,
            playerErrorCode = error.errorCodeName,
            playerErrorNumber = error.errorCode,
            playerErrorClassification = classifyPlaybackError(error),
            deviceFault = isDevicePlaybackFault(error),
            target = _activeTarget.value,
        )
        stopPlayback()
        targetCommands.runIfOpen {
            if (playbackRequests.get() == intent) publishAttributedFailure(failure, intent)
        }
    }

    suspend fun playRecording(
        selection: RecordingPlaybackSelection,
        start: RecordingEndStart,
        intent: Long? = null,
    ): PlaybackTargetResult? =
        playRecording(selection, start.toPlaybackStart(), (start as? RecordingEndStart.AtTime)?.at, intent)

    suspend fun playRecording(
        selection: RecordingPlaybackSelection,
        start: RecordingPlaybackStart,
        onInstalling: (() -> Unit)? = null,
    ): PlaybackTargetResult? = playRecording(selection, start, continueAt = null, onInstalling = onInstalling)

    private suspend fun playRecording(
        selection: RecordingPlaybackSelection,
        start: RecordingPlaybackStart,
        continueAt: Instant?,
        intent: Long? = null,
        keepOriginalRequest: Boolean = false,
        requireOriginalOwner: Boolean = false,
        installAllowed: () -> Boolean = { true },
        onInstalling: (() -> Unit)? = null,
    ): PlaybackTargetResult? {
        val request = intent ?: notePlaybackIntent()
        return serializeViewerStart(request, onClosed = { PlaybackTargetResult.SHUT_DOWN }) {
            if (intent != null && (intent != playbackRequests.get() || isPlaybackIntentStopped(intent)))
                return@serializeViewerStart null
            // The viewer's start choice applies to a new play; no earlier position carries over.
            if (!keepOriginalRequest && !requireOriginalOwner) forgetRecordingRecoveryLocked()
            val startEpoch = presentationEpoch.snapshot()
            try {
                playRecordingLocked(selection.recordingId, start, requestedSelection = selection,
                    continueAt = continueAt, intent = request, keepOriginalRequest = keepOriginalRequest,
                    requireOriginalOwner = requireOriginalOwner, installAllowed = installAllowed,
                    onInstalling = onInstalling)
            } finally {
                settleCancelledStartLocked(startEpoch, request)
            }
        }
    }

    /**
     * Settles a viewer start cancelled before it committed, so neither its Starting and cover
     * nor a source it or the stopped other kind left stays behind: it ends as [stopPlayback]
     * does, Idle without a target, which is no user stop. A start superseded by a newer request
     * or presentation leaves the presentation to that one and shows no failure, but the SDK
     * still retires the source no app target owns, so the newer install gets fresh decoders.
     */
    private suspend fun settleCancelledStartLocked(startEpoch: Long, request: Long) {
        if (currentCoroutineContext().isActive || !targetCommands.isOpen() || _activeTarget.value != null) return
        withContext(NonCancellable) {
            if (presentationEpoch.isCurrent(startEpoch) && request == playbackRequests.get()) {
                stopPlayback(preserveChannelStart = true)
            } else {
                // As during an install, the retired source's IDLE is no state of the newer request.
                targetInstallationInProgress = true
                try {
                    coordinator.stop()
                } finally {
                    targetInstallationInProgress = false
                }
            }
        }
    }

    /**
     * Runs viewer start [request]'s [command] under the serializer. A start cancelled while it
     * still waited there is owed nothing itself, but as the latest request it inherits the
     * Starting an earlier superseded start left without a target, and settles that as
     * [settleCancelledStartLocked] would have. That runs later in the runtime's scope, so the
     * cancelled caller never waits for the serializer.
     */
    private suspend fun <T> serializeViewerStart(request: Long, onClosed: () -> T, command: suspend () -> T): T {
        var admitted = false
        try {
            return targetCommands.serialize(onClosed) {
                admitted = true
                command()
            }
        } catch (cancelled: CancellationException) {
            if (!admitted) scope.launch {
                targetCommands.serialize(onClosed = {}) {
                    if (_activeTarget.value == null && state.value == AppPlaybackState.Starting &&
                        request == playbackRequests.get()
                    ) stopPlayback(preserveChannelStart = true)
                }
            }
            throw cancelled
        }
    }

    /**
     * Notes viewing intent that has no command yet (a channel the live screen accepted
     * before its zap settles, a launch request whose live player starts the
     * channel itself) and returns its generation for [playLive]. A
     * media-session Stop that arrived earlier then loses: it neither stops nor closes.
     */
    fun notePlaybackIntent(): Long = synchronized(intentLock) {
        playbackRequests.incrementAndGet().also { viewingIntent.value = it }
    }

    private fun pendingLiveSelectionLocked(): Long? =
        pendingLiveSelection.takeIf { it >= 0 && it == playbackRequests.get() && userStopIntent < it }

    /** Null without a pending live selection, else whether the viewer wants it to play. */
    private fun pendingLiveSelectionPlayWhenReady(): Boolean? = synchronized(intentLock) {
        pendingLiveSelectionLocked()?.let { !pendingLiveSelectionPaused }
    }

    /**
     * Registers the live channel the screen accepted under [generation], the intent it just
     * noted ([notePlaybackIntent]) and will start with [playLive], at once or once a CH+/-
     * burst settles. While [generation] is the latest intent and no user stop came, the channel
     * is the pending selection: a Pause meanwhile is held for it, never sent to the target still
     * installed, and replaces its startup Play.
     */
    fun noteLiveSelection(generation: Long) {
        synchronized(intentLock) {
            if (pendingLiveSelection == generation || generation != playbackRequests.get() ||
                userStopIntent >= generation
            ) return
            pendingLiveSelection = generation
            pendingLiveSelectionPaused = false
            pendingLiveSelectionDisturbed = false
        }
        livePauseController.publishLivePause()
    }

    /** Records Pause or Play for the pending live selection; false when there is none. */
    private fun setPendingLiveSelectionPaused(paused: Boolean): Boolean {
        if (!targetCommands.isOpen()) return false
        synchronized(intentLock) {
            pendingLiveSelectionLocked() ?: return false
            pendingLiveSelectionPaused = paused
            pendingLiveSelectionDisturbed = true
            // Like pending Play/Pause itself, this intent must not wait behind the tune's install.
            _liveStartUndisturbed.value = false
        }
        livePauseController.publishLivePause()
        return true
    }

    /** Drops a Pause held for the pending live selection; the selection itself stays. */
    private fun dropHeldLiveSelectionPause() {
        synchronized(intentLock) {
            if (!pendingLiveSelectionPaused) return
            pendingLiveSelectionPaused = false
        }
        livePauseController.publishLivePause()
    }

    /**
     * The live screen gave up [generation]'s start before it ended: its settling or start was
     * cancelled because the screen stopped or went away, or the session no longer authorizes
     * the channel. The selection stops counting and a Pause held for it goes with it, so later
     * Pause and Play address what actually plays; a restarted start registers it again. No-op
     * for any other generation.
     */
    fun abandonLiveSelection(generation: Long) {
        endLiveSelection(generation)
    }

    /** Ends [generation]'s pending selection; returns whether it still counted and was paused. */
    private fun endLiveSelection(generation: Long): Boolean {
        val paused = synchronized(intentLock) {
            if (pendingLiveSelection != generation) return false
            val paused = pendingLiveSelectionPaused && pendingLiveSelectionLocked() != null
            pendingLiveSelection = -1L
            pendingLiveSelectionPaused = false
            paused
        }
        livePauseController.publishLivePause()
        return paused
    }

    /**
     * The live screen found the channel of [intent] already playing and adopted it without a
     * command: the installed target now serves that intent too, so returning from the
     * background still resumes it. That completes the intent's pending selection: a Pause the
     * viewer gave for it meanwhile applies to the adopted target.
     */
    fun notePlaybackIntentServed(intent: Long) {
        servedIntent.accumulateAndGet(intent, ::maxOf)
        if (intent == playbackRequests.get()) {
            (_activeTarget.value as? AppPlaybackTarget.Live)?.let { lastLiveAttempt = it.channelId to intent }
            presentation.adoptChannelStartTarget()
        }
        if (!endLiveSelection(intent)) return
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (intent == playbackRequests.get() && !isPlaybackIntentStopped(intent)) pauseRetainedLiveTargetLocked()
            }
        }
    }

    /**
     * A player screen's first step, before any of its playback, retune or restore work.
     * Returns null when a user stop is the latest playback event since the last intent (the
     * viewer stopped after asking for this screen's target, so the screen closes and starts
     * nothing). While a session Stop that arrived under the current generation is still
     * pending, returns that generation without noting intent: the Stop is newer than
     * whatever opened the screen, so it still runs, withdraws this entry's start or restore
     * and closes the screen; if it is skipped instead (detached, backgrounded, nothing
     * active), the entry plays. Otherwise notes opening the screen as intent and returns
     * its generation.
     */
    // Only automatic entry owns channel-start identity; an in-app selection waits for its first session in the UI.
    fun enterPlayerScreen(
        livePlayerOwner: Any? = null,
        appInitiated: Boolean = false,
        recordingId: DvrEntryId? = null,
        returningFromLiveGuide: ChannelId? = null,
    ): Long? {
        val entry = playerEntries.incrementAndGet()
        val intent = synchronized(intentLock) {
            val current = playbackRequests.get()
            val adoptsRecording = recordingId != null && _recordingSelection.value?.recordingId == recordingId &&
                _activeTarget.value == AppPlaybackTarget.Recording(recordingId)
            val adoptsLiveFailure = returningFromLiveGuide != null && publishedLiveFailure?.let { (failure, generation) ->
                failure === presentation.state.value &&
                    failure.target == AppPlaybackTarget.Live(returningFromLiveGuide) &&
                    generation == current
            } == true
            when {
                // Back from Guide explicitly asks to watch its originating channel again.
                userStopIntent == current && returningFromLiveGuide != null -> notePlaybackIntent()
                userStopIntent == current -> null
                pendingStops > 0 && pendingStopIntent == current -> current
                adoptsLiveFailure -> current
                adoptsRecording && _finishedRecording.value?.let(::isCurrentFinishedRecording) == true -> current
                else -> notePlaybackIntent().also { if (adoptsRecording) recordingTargetIntent = it }
            }
        }
        if (intent != null && livePlayerOwner != null) {
            presentation.registerLivePlayer(livePlayerOwner, entry, appInitiated)
        }
        return intent
    }

    /** Whether a user stop was asked for under [intent] or a later generation. */
    fun isPlaybackIntentStopped(intent: Long): Boolean = synchronized(intentLock) { userStopIntent >= intent }

    private fun userStopIsLatest(): Boolean = synchronized(intentLock) {
        userStopIntent == playbackRequests.get()
    }

    /**
     * Automatic: restores a recording route's target (first showing, new server session).
     * It is not viewing intent, and it does nothing while a user stop is the latest playback
     * event since the last intent, so it never resurrects a target the viewer stopped.
     * Automatic stops ([stopAfterLoss]) do not block it.
     */
    suspend fun restoreRecordingRoute(
        selection: RecordingPlaybackSelection,
        start: RecordingPlaybackStart,
    ): PlaybackTargetResult? = targetCommands.restoreRecordingIfNeeded(
        onClosed = { PlaybackTargetResult.SHUT_DOWN },
        targetMatches = {
            if (backgroundRecordingEpoch != null) !foreground else currentRecordingPlaybackSelection(
                observation = session.observation.value,
                recordingId = selection.recordingId,
            )?.let { currentSelection ->
                val settledTarget = (state.value as? AppPlaybackState.Failed)?.target
                val settled = settledRecordingNext?.first == currentSelection &&
                    _recordingSelection.value == currentSelection &&
                    settledTarget == AppPlaybackTarget.Recording(currentSelection.recordingId)
                settled || !recordingRouteNeedsRestoration(
                    routeSelection = currentSelection,
                    activeTarget = _activeTarget.value,
                    selectedRecording = _recordingSelection.value,
                )
            } == true
        },
        restore = {
            if (userStopIsLatest()) {
                null
            } else if (backgroundRecordingEpoch != null) {
                if (foreground && backgroundRecordingEpoch == activeTargetEpoch &&
                    _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId)
                ) playRecordingLocked(selection.recordingId, start, continuesTarget = true,
                    requestedSelection = selection, playWhenReady = backgroundRecordingPlayWhenReady,
                    continueReleased = true)
                else null
            } else {
                noteRecordingInterruptionLocked()
                playRecordingLocked(selection.recordingId, start,
                    recoverAt = recordingRecovery, requestedSelection = selection)
            }
        },
    )

    /**
     * Remembers where the recording target being replaced by recovery stands, read from the
     * player before the replacement retires it. A target still owed its recovery seek stands
     * where that seek would take it, not where the player waits. Without a recording target
     * (a failed retry already removed it, or an automatic stop did) the earlier note stays.
     */
    @OptIn(ExperimentalTvheadendApi::class)
    private fun noteRecordingInterruptionLocked() {
        if (backgroundRecordingEpoch != null) return
        val target = _activeTarget.value as? AppPlaybackTarget.Recording ?: return
        recordingRecovery = targetCommands.readIfOpen {
            val pendingPosition = coordinator.pendingRecordingRecoveryPosition.value
            RecordingRecoveryPosition(
                recordingId = target.recordingId,
                positionMs = pendingPosition?.inWholeMilliseconds
                    ?: player.currentPosition.coerceAtLeast(0L),
                // Even an issued seek can look like progress before the recording presents.
                offerOwner = pendingRecordingContinuation?.first
                    ?.takeIf { it == _recordingSelection.value && it.recordingId == target.recordingId }
                    ?.currentSession,
            )
        } ?: recordingRecovery
    }

    /** Retire the owed instant after the committed recording presents and the SDK issues its seek. */
    @OptIn(ExperimentalTvheadendApi::class)
    private fun retirePresentedRecordingContinuation() {
        val (selection) = pendingRecordingContinuation ?: return
        if (_recordingSelection.value == selection &&
            _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId) &&
            coordinator.pendingRecordingRecoveryPosition.value == null
        ) pendingRecordingContinuation = null
    }

    private fun playingRecording(): DvrEntryId? =
        (_activeTarget.value as? AppPlaybackTarget.Recording)?.recordingId

    /** The settings [recording]'s marks follow: its own ad-break choice replaces the setting. */
    private suspend fun recordingMarkSettings(base: PlayerSettings, recording: DvrEntryId?): PlayerSettings {
        val choice = settings.recordingAdBreaks.choices.first()[recording?.value] ?: return base
        return base.copy(adBreakMode = choice)
    }

    /** A new play, live, or Stop: nothing from an earlier recording target carries over. */
    private fun forgetRecordingRecoveryLocked() {
        recordingRecovery = null
        pendingRecordingContinuation = null
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private suspend fun playRecordingLocked(
        recordingId: DvrEntryId,
        start: RecordingPlaybackStart,
        recoverAt: RecordingRecoveryPosition? = null,
        // A stall recovery replaces the very target it validated: Pause and Play still address it.
        continuesTarget: Boolean = false,
        requestedSelection: RecordingPlaybackSelection? = null,
        playWhenReady: Boolean = true,
        continueReleased: Boolean = false,
        continueAt: Instant? = null,
        intent: Long = playbackRequests.get(),
        keepOriginalRequest: Boolean = false,
        requireOriginalOwner: Boolean = false,
        retrySettledNext: Boolean = false,
        installAllowed: () -> Boolean = { true },
        onInstalling: (() -> Unit)? = null,
    ): PlaybackTargetResult? {
        fun canInstall(): Boolean = installAllowed() && (!requireOriginalOwner ||
            session.observation.value.currentSession === requestedSelection?.currentSession)
        if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
        if (requireOriginalOwner && !canInstall()) return null
        val playerSettings = settings.playerSettings.first()
        val markSettings = recordingMarkSettings(playerSettings, recordingId)
        if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
        if (!canInstall()) return PlaybackTargetResult.NOT_READY
        audioTracks.configureAudioOutputBeforeFirstTargetLocked(effectiveAudioPassthrough(
            playerSettings.audioPassthroughEnabled, audioOutputs.personalOutputConnected.value,
        ))
        val expectedPresentationEpoch = presentationEpoch.snapshot()
        if (!keepOriginalRequest) {
            lastRecordingRequest = recordingId to start
            if (!retrySettledNext) settledRecordingNext = null
        }
        presentationEpoch.publishIfCurrent(expectedPresentationEpoch) {
            if (_activeTarget.value == null) presentation.publishStarting()
        }
        val recordingObservation = session.observation.value
        val userConnection = profileOwner.playbackUserConnection
        val selection = if (requireOriginalOwner) requestedSelection
            else currentRecordingPlaybackSelection(recordingObservation, recordingId)
        if (selection == null) {
            if (continueReleased && session.observation.value.currentSession == null) {
                presentation.publishFailed(AppPlaybackState.Failed(
                    AppPlaybackFailureReason.RECORDING_READ_FAILED, PlaybackTargetResult.NOT_READY,
                    target = AppPlaybackTarget.Recording(recordingId),
                ))
                return PlaybackTargetResult.NOT_READY
            }
            backgroundRecordingEpoch = null
            val observation = session.observation.value
            return completeUnavailableRecordingTarget(
                expectedPresentationEpoch = expectedPresentationEpoch,
                target = AppPlaybackTarget.Recording(recordingId),
                result = if (observation.currentSession == null) {
                    PlaybackTargetResult.NOT_READY
                } else {
                    PlaybackTargetResult.TARGET_UNAVAILABLE
                },
                admission = if (observation.currentSession == null) {
                    RecordingPlaybackAdmission.ObservationExpired
                } else {
                    RecordingPlaybackAdmission.TargetUnavailable
                },
                selection = requestedSelection ?: observation.currentSession?.let {
                    RecordingPlaybackSelection(it, recordingId)
                },
            )
        }
        val target = AppPlaybackTarget.Recording(recordingId)
        val continuation = continueAt ?: pendingRecordingContinuation?.let { (owner, at) ->
            at.takeIf { !requireOriginalOwner && owner.recordingId == selection.recordingId &&
                owner.currentSession === selection.currentSession }
        }
        val ownedRecovery = recoverAt?.takeIf {
            it.recordingId == recordingId && (it.offerOwner == null || it.offerOwner === selection.currentSession)
        }
        val recordingChannel = recordingObservation.dvrEntry(recordingId)?.channelId
        val choiceResult = audioTracks.loadStoredAudioLocked(target, recordingChannel, ::canInstall)
            ?: subtitleTracks.loadStoredSubtitlesLocked(target, recordingChannel, ::canInstall)
        if (choiceResult == PlaybackTargetResult.SHUT_DOWN) return choiceResult
        if (requireOriginalOwner && !canInstall()) return null
        var admission: RecordingPlaybackAdmission? = null
        var installedBinding: PlaybackBinding.Recording? = null
        var installedFileOrigin: Instant? = null
        var committed = false
        var continuingPlayWhenReady = playWhenReady
        startupBuffer?.targetInstalling(live = false)
        if (!continueReleased) backgroundRecordingEpoch = null
        val result = installTargetForPresentation(
            expectedPresentationEpoch = expectedPresentationEpoch,
            canInstall = ::canInstall,
            installTarget = {
                if (!targetCommands.isOpen()) return@installTargetForPresentation PlaybackTargetResult.SHUT_DOWN
                if (requireOriginalOwner && !canInstall()) {
                    return@installTargetForPresentation PlaybackTargetResult.NOT_READY
                }
                // Bind against the original observation: entry/session changes during the reads
                // must settle the published start. A profile change also expires this start.
                val binding = if (choiceResult == PlaybackTargetResult.NOT_READY) {
                    PlaybackBindingResult.ObservationExpired
                } else session.bindRecordingPlayback(selection.currentSession, selection.recordingId)
                when (binding) {
                    is PlaybackBindingResult.Bound -> {
                        admission = binding.binding.admission
                        installedBinding = binding.binding
                        if (requireOriginalOwner && !canInstall()) {
                            return@installTargetForPresentation PlaybackTargetResult.NOT_READY
                        }
                        val recovery = ownedRecovery?.takeIf { continuation == null }
                        if (onInstalling != null) {
                            // From here the install can retire live; UI dismissal must not cancel it.
                            currentCoroutineContext().ensureActive()
                            onInstalling()
                        }
                        if (targetCommands.isOpen()) stopOtherKindBeforeInstall(live = false, expectedPresentationEpoch)
                        if (targetCommands.isOpen() && !continueReleased) stopForFreshDecoder(recovery)
                        val observation = session.observation.value
                        if (requireOriginalOwner && !canInstall()) {
                            return@installTargetForPresentation PlaybackTargetResult.NOT_READY
                        }
                        if (observation.currentSession === selection.currentSession) {
                            installedFileOrigin = observation.dvrEntry(recordingId)?.let(::recordingEndFileStart)
                        }
                        if (!targetCommands.isOpen()) {
                            PlaybackTargetResult.SHUT_DOWN
                        } else if (continueReleased) {
                            if (playWhenReady) {
                                continuingPlayWhenReady =
                                    audioInterruptions.playWithAudioFocusLocked() == TimeshiftCommandResult.ACCEPTED
                            }
                            player.playWhenReady = continuingPlayWhenReady
                            val continued = coordinator.continueRecordingTarget(binding.binding)
                            if (playWhenReady && !continued.isStarted) {
                                audioInterruptions.clearAudioInterruptionLocked()
                                player.playWhenReady = false
                            }
                            when {
                                continued.isStarted || continued == PlaybackTargetResult.NOT_READY ||
                                    continued == PlaybackTargetResult.GROWING_RECORDING_DEFERRED ||
                                    continued == PlaybackTargetResult.PLAYER_UNAVAILABLE -> continued
                                else -> {
                                    backgroundRecordingEpoch = null
                                    continued
                                }
                            }
                        } else if (recovery != null) {
                            coordinator.recoverRecordingTarget(
                                binding = binding.binding,
                                position = recovery.positionMs.milliseconds,
                                fallbackStart = start,
                            )
                        } else {
                            // A recording may have rolled over to another file since the offer was built.
                            // A rollover after this read but before the server's fileOpen isn't detectable here.
                            val offset = continuation?.let { at ->
                                if (observation.currentSession !== selection.currentSession) {
                                    return@installTargetForPresentation PlaybackTargetResult.NOT_READY
                                }
                                installedFileOrigin?.let { at - it }?.takeIf { it.isFinite() && it.isPositive() }
                            }
                            if (offset != null) coordinator.setRecordingTarget(binding.binding, position = offset)
                            else coordinator.setRecordingTarget(binding.binding, start)
                        }
                    }
                    PlaybackBindingResult.ObservationExpired -> {
                        admission = RecordingPlaybackAdmission.ObservationExpired
                        PlaybackTargetResult.NOT_READY
                    }
                    PlaybackBindingResult.TargetUnavailable -> {
                        backgroundRecordingEpoch = null
                        admission = RecordingPlaybackAdmission.TargetUnavailable
                        PlaybackTargetResult.TARGET_UNAVAILABLE
                    }
                }
            },
            onStarted = started@{
                val epoch = presentationEpoch.beginIfCurrent(expectedPresentationEpoch)
                    ?: return@started
                presentationEpoch.publishIfCurrent(epoch) {
                    committed = true
                    lastRecordingRequest = recordingId to start
                    settledRecordingNext = null
                    pendingRecordingContinuation = continuation?.let { selection to it }
                    if (requireOriginalOwner) recordingRecovery = null
                    backgroundRecordingEpoch = null
                    if (!continueReleased) audioInterruptions.clearAudioInterruptionLocked()
                    val continues = continuesTarget && activeTargetEpoch == expectedPresentationEpoch &&
                        _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId)
                    val preservesMarkerHistory = (continuesTarget || ownedRecovery != null) &&
                        activeTargetEpoch == expectedPresentationEpoch &&
                        _activeTarget.value == AppPlaybackTarget.Recording(selection.recordingId)
                    activeTargetEpoch = epoch
                    activeTargetUserConnection = userConnection
                    if (!continues) targetContinuity = epoch
                    if (!continueReleased) recordingFileOrigin = installedFileOrigin
                    synchronized(intentLock) {
                        if (!preservesMarkerHistory) playNextPolicy = RecordingPlayNextPolicy()
                        if (intent == playbackRequests.get()) recordingTargetIntent = intent
                    }
                    livePauseController.dropPendingLivePauseLocked()
                    _activeTarget.value = AppPlaybackTarget.Recording(selection.recordingId)
                    _liveStartUndisturbed.value = false
                    _recordingSelection.value = selection
                    _recordingAdmission.value = admission
                    recordingMarkers.applySettings(markSettings)
                    recordingMarkers.observeRecordingMarkersLocked(
                        requireNotNull(installedBinding),
                        selection.recordingId,
                        continuesTarget = preservesMarkerHistory,
                        fileOrigin = recordingFileOrigin,
                    )
                    presentation.publishStarting()
                    presentation.beginTargetPresentationLocked(
                        epoch,
                        resumesReleasedRecording = continueReleased && playWhenReady,
                    )
                    publishInstalledTargetStateLocked(epoch)
                    livePauseController.publishLivePause()
                }
            },
            onFailed = { targetResult ->
                if (continueReleased && backgroundRecordingEpoch == activeTargetEpoch) {
                    presentation.publishFailed(AppPlaybackState.Failed(
                        AppPlaybackFailureReason.RECORDING_READ_FAILED, targetResult,
                        target = AppPlaybackTarget.Recording(recordingId),
                    ))
                } else publishTargetFailure(
                    expectedPresentationEpoch = expectedPresentationEpoch,
                    reason = AppPlaybackFailureReason.RECORDING_READ_FAILED,
                    targetResult = targetResult,
                    target = AppPlaybackTarget.Recording(recordingId),
                    recordingAdmission = admission,
                    recordingSelection = selection,
                )
            }
        )
        if (committed) {
            // Recovery continues where the lost target stood; the viewer's start applied once.
            recordingRecovery = ownedRecovery
            val epoch = activeTargetEpoch
            var applied = false
            try {
                applyPlayIntentToStartedTarget(result, continuingPlayWhenReady)
                applied = true
            } finally {
                presentation.presentStartedTargetLocked(epoch, playStillPending = foreground && !applied)
            }
        }
        return result
    }

    /**
     * The user's (or a terminal) stop: Stop buttons, the no-target Stop key, a finished
     * recording, the root exit. Recorded under the intent current when it was asked for.
     */
    suspend fun stop(): PlaybackStopResult {
        decoderRetryTransportGeneration.incrementAndGet()
        val intent = playbackRequests.get()
        return targetCommands.serialize(
            onClosed = { PlaybackStopResult.SHUT_DOWN },
        ) {
            synchronized(intentLock) { userStopIntent = maxOf(userStopIntent, intent) }
            publishExplicitStopLocked()
            forgetRecordingRecoveryLocked()
            explicitStopLocked()
        }
    }

    private fun publishInstalledTargetStateLocked(epoch: Long) {
        if (player.playerError == null && player.playbackState == Player.STATE_ENDED) {
            recordTargetEndLocked(epoch, recordingFileOrigin?.plus(player.currentPosition.milliseconds))
        }
        presentation.publishInstalledPlayerStateLocked()
    }

    private fun recordTargetEndLocked(epoch: Long, reachedAt: Instant?) {
        endedTargetEpoch.value = epoch
        val selection = _recordingSelection.value ?: return
        synchronized(intentLock) {
            val intent = recordingTargetIntent
            // Reserving Play next advances viewing intent before it installs, so callbacks
            // from the recording it is leaving cannot publish an end-screen snapshot.
            val superseded = intent != playbackRequests.get() || userStopIntent >= intent
            if (superseded || endOfferIntent == intent || _finishedRecording.value?.epoch == epoch) return
            endOfferIntent = null
            endCleanupSequence = _stopSequence.value
            _finishedRecording.value = FinishedRecording(selection, reachedAt, playNextPolicy.dismissed,
                playNextPolicy.rejectedEntry, intent, endCleanupSequence, epoch)
        }
    }

    suspend fun stopUnownedFinishedRecording(id: DvrEntryId): Boolean {
        val intent = playbackRequests.get()
        val epoch = activeTargetEpoch ?: return false
        return targetCommands.serialize(onClosed = { false }) {
            val superseded = intent != playbackRequests.get() || endOfferIntent == intent || activeTargetEpoch != epoch
            val finished = _activeTarget.value == AppPlaybackTarget.Recording(id) &&
                state.value == AppPlaybackState.Finished
            val owned = _finishedRecording.value?.let(::isCurrentFinishedRecording) == true
            if (superseded || !finished || owned) return@serialize false
            forgetRecordingRecoveryLocked()
            explicitStopLocked()
            true
        }
    }

    /** Back from an end screen must not retire a selection made after returning to browse. */
    suspend fun stopRecordingEnd(finished: FinishedRecording, explicit: Boolean = false): Boolean =
        targetCommands.serialize(onClosed = { false }) {
            val owned = synchronized(intentLock) {
                if (!ownsRecordingEnd(finished) || endCleanupSequence != _stopSequence.value) false
                else {
                    if (explicit) userStopIntent = endOfferIntent ?: finished.intent
                    true
                }
            }
            if (!owned) {
                // A newer intent can own playback, but the dismissed snapshot is still ours to discard.
                if (!explicit) _finishedRecording.compareAndSet(finished, null)
                return@serialize false
            }
            if (explicit) publishExplicitStopLocked()
            forgetRecordingRecoveryLocked()
            // Retirement can leave a targetless failure; only an already idle runtime needs no reset.
            if (explicit || _activeTarget.value != null || state.value != AppPlaybackState.Idle) explicitStopLocked()
            if (!explicit) _finishedRecording.value = null
            true
        }

    private fun publishExplicitStopLocked() {
        _finishedRecording.value?.let { _stoppedRecordingEnd.value = it }
        _finishedRecording.value = null
    }

    /**
     * The same teardown as [stop] for automatic stops (connection lost, a rejected start):
     * no user stop is recorded, so it neither blocks a later restore nor closes a player
     * screen entered afterwards.
     */
    suspend fun stopAfterLoss(unlessChannelStarting: Boolean = false): PlaybackStopResult? = targetCommands.serialize(
        onClosed = { PlaybackStopResult.SHUT_DOWN },
    ) {
        if (unlessChannelStarting && videoPresentation.value.channelStartAtMillis != null) return@serialize null
        noteRecordingInterruptionLocked()
        explicitStopLocked(preserveChannelStart = true, refill = false)
    }

    /** A cancelled startup can retire only its own still-unpresented install, never a replacement. */
    suspend fun stopAfterLoss(
        selection: LivePlaybackSelection,
        epoch: Long,
        intent: Long,
    ): PlaybackStopResult? = targetCommands.serialize(onClosed = { PlaybackStopResult.SHUT_DOWN }) {
        val ownsInstall = targetCommands.readIfOpen { installedLiveTargetEpochLocked(selection, intent) == epoch } == true
        if (!ownsInstall) return@serialize null
        val frame = videoPresentation.value
        val tracks = player.currentTracks
        val audioOnlyPlaying = state.value is AppPlaybackState.Playing && player.isPlaying && player.playerError == null &&
            tracks.groups.any { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.isSelected } &&
            tracks.groups.none { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
        if (frame.epoch == epoch && frame.visible || audioOnlyPlaying) return@serialize null
        noteRecordingInterruptionLocked()
        explicitStopLocked(preserveChannelStart = true, refill = false)
    }

    /** [refill]: a stop the viewer chose refills the retune budget; one after a loss does not. */
    private suspend fun explicitStopLocked(
        preserveChannelStart: Boolean = false,
        refill: Boolean = true,
    ): PlaybackStopResult {
        foregroundPlaybackLifecycle.onExplicitStop()
        cancelKeepTimer()
        _backgroundNotice.value = null
        if (refill) liveRecovery.resetBackoffLocked()
        return stopPlayback(preserveChannelStart)
    }

    /** Closing the live surface withdraws an entry still waiting for a connection. */
    fun onLivePlayerClosed(owner: Any) = presentation.unregisterLivePlayer(owner)

    fun onAppBackgrounded(interactive: Boolean = true) {
        if (foreground) decoderRetryTransportGeneration.incrementAndGet()
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (!foreground) {
                    if (!interactive) applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(activeTargetEpoch))
                    return@serialize
                }
                foreground = false
                recordingMarkers.setForeground(false)
                val currentJob = currentCoroutineContext().job
                val recoveryPending = liveRecovery.cancelOnBackgroundLocked(currentJob, activeTargetEpoch)
                val recordingPlayWhenReady =
                    if (backgroundRecordingEpoch != null && backgroundRecordingEpoch == activeTargetEpoch) {
                        backgroundRecordingPlayWhenReady
                    } else targetCommands.readIfOpen { player.playWhenReady } ?: return@serialize
                if (_activeTarget.value is AppPlaybackTarget.Recording) {
                    backgroundRecordingPlayWhenReady = recordingPlayWhenReady
                }
                player.pause()
                // A pending pause is already a local pause: the paused intent below carries it.
                livePauseController.dropPendingLivePauseLocked()
                dropHeldLiveSelectionPause()
                livePauseController.publishLivePause()
                audioInterruptions.clearAudioInterruptionLocked()
                val playerSettings = settings.playerSettings.first()
                val timeshift = (livePlaybackObservation.value as? LivePlaybackObservation.Active)?.timeshiftState as? LiveTimeshiftState.Available
                val latestIntent = playbackRequests.get()
                val viewing = viewingPolicy()
                val simpleContinuation = viewing.simpleMode && !viewing.pauseAndRewind &&
                    !isPlaybackIntentStopped(latestIntent)
                val attemptedChannel = if (simpleContinuation) liveAttemptChannel(latestIntent) else null
                val simpleLiveChannel = if (simpleContinuation) {
                    attemptedChannel
                        ?: (_activeTarget.value as? AppPlaybackTarget.Live)?.channelId
                        ?: (presentation.state.value as? AppPlaybackState.Failed)
                            ?.let { it.target as? AppPlaybackTarget.Live }?.channelId
                } else null
                // A failed attempt can own the current channel without a committed subscription.
                // Do not remember it under the intent of a newer, queued channel choice.
                val backgroundIntent = if (attemptedChannel != null) latestIntent else servedIntent.get()
                applyForegroundPlaybackAction(
                    foregroundPlaybackLifecycle.onBackgrounded(
                        activeTarget = _activeTarget.value,
                        activeTargetEpoch = activeTargetEpoch,
                        recordingPlayWhenReady = recordingPlayWhenReady,
                        timeshiftAvailable = policy.liveTimeshiftPeriod(playerSettings) > Duration.ZERO && timeshift != null,
                        serverPaused = timeshift?.serverPaused == true || timeshift?.playbackPaused == true,
                        keepLimit = policy.keepTunedLimit(playerSettings),
                        interactive = interactive,
                        nowMillis = elapsedRealtime(),
                        recoveryPending = recoveryPending,
                        targetIntent = backgroundIntent,
                        simpleLiveChannel = simpleLiveChannel,
                    ),
                )
            }
        }
    }

    fun onAppForegrounded() {
        val livePlayerOwner = presentation.livePlayerOwner()
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                val keptEpoch = activeTargetEpoch
                if (foregroundPlaybackLifecycle.isKeeping(keptEpoch)) {
                    keptLiveLoss(keptEpoch)?.let { notice ->
                        applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(keptEpoch, notice))
                    }
                }
                foreground = true
                recordingMarkers.setForeground(true)
                cancelKeepTimer()
                applyForegroundPlaybackAction(
                    foregroundPlaybackLifecycle.onForegrounded(
                        activeTarget = _activeTarget.value,
                        activeTargetEpoch = activeTargetEpoch,
                        nowMillis = elapsedRealtime(),
                        latestIntent = playbackRequests.get(),
                    ),
                    livePlayerOwner,
                )
                resumeBufferRecoveryLocked()
            }
        }
    }

    /**
     * Retunes a live target whose session ended (the server restarted or the connection
     * dropped) once a session of the same profile is current again; until then it shows the
     * ended stream's last picture. For warm playback behind browse, whose owner calls this
     * when a session becomes current: a showing live screen stops its own target at the loss
     * and retunes it itself, and startup retires its own. Recovery, not new intent: the retune
     * serves the intent the target served. Null when nothing was owed.
     *
     * With [stopIfPaused] a target the viewer paused is stopped instead: the restart ended its
     * timeshift buffer, so a retune could neither resume where it paused nor stay paused
     * truthfully. A retune that fails retries as a live recovery, with its backoff, and stops
     * the target once that budget runs out, rather than leaving the ended stream on screen.
     */
    suspend fun retuneAfterReconnect(stopIfPaused: Boolean = false): PlaybackTargetResult? = targetCommands.serialize(
        onClosed = { PlaybackTargetResult.SHUT_DOWN },
    ) {
        val selection = activeLiveSelection ?: return@serialize null
        val current = session.observation.value.currentSession ?: return@serialize null
        val epoch = activeTargetEpoch
        if (!foreground || selection.currentSession === current ||
            epoch == null || _activeTarget.value != AppPlaybackTarget.Live(selection.channelId) ||
            activeLiveProfileGeneration != profileOwner.configurationGeneration.value
        ) return@serialize null
        if (reconnectRetuneYieldsLocked(selection.channelId)) return@serialize null
        if (stopIfPaused && viewerPausedLocked(epoch)) {
            // The viewer paused; a stop the reconnect forces refills nothing.
            explicitStopLocked(refill = false)
            return@serialize null
        }
        val startEpoch = presentationEpoch.snapshot()
        val generation = playbackRequests.get()
        val result = try {
            playLive(
                channelId = selection.channelId,
                recovering = true,
                expectedPresentationEpoch = startEpoch,
                reconnectGeneration = activeLiveProfileGeneration,
            ).also(liveRecovery::noteRetuneLocked)
        } finally {
            settleCancelledStartLocked(startEpoch, generation)
        }
        // Another server saved meanwhile: the current session is not this channel's to retry on.
        if (reconnectRetuneFailed(result) && activeTargetEpoch == epoch &&
            profileStillCurrent(activeLiveProfileGeneration)
        ) recoverFailedReconnectRetuneLocked(epoch)
        result
    }

    /**
     * The reconnect retune of [channelId] gives way: the viewer already chose another start, which
     * installs itself (so the channel left stays left), or the start is past its unpresented limit.
     */
    private suspend fun reconnectRetuneYieldsLocked(channelId: ChannelId): Boolean =
        synchronized(intentLock) { pendingLiveSelectionLocked() } != null ||
            !viewingPolicy().simpleMode && refusesUnpresentedRestartLocked(channelId)

    /** The reconnect retune of [epoch] failed before it started: it retries as a live recovery. */
    private suspend fun recoverFailedReconnectRetuneLocked(epoch: Long) {
        val fence = currentLiveRecoveryFence(
            reason = PlaybackRecoveryReason.LIVE_ENDED,
            observation = session.observation.value,
            activeTarget = _activeTarget.value,
            activeTargetEpoch = epoch,
        )
        if (fence == null) {
            publishRecoveryExhausted(PlaybackRecoveryReason.LIVE_ENDED)
        } else {
            // The viewer asked for nothing new: a reconnect keeps the budget the target spent.
            reconnectRecoveryEpoch = epoch
            dispatchLiveRecovery(fence.reason, origin = fence)
        }
    }

    /** The server profile of [generation] is still the applied one, with no save since. */
    private fun profileStillCurrent(generation: Long): Boolean =
        profileOwner.serverProfile.value != null && profileOwner.configurationGeneration.value == generation

    /** Failed before it could start, and the target (its ended stream) is still there. */
    private fun reconnectRetuneFailed(result: PlaybackTargetResult?): Boolean =
        result != null && !result.isStarted &&
            result != PlaybackTargetResult.SHUT_DOWN && result != PlaybackTargetResult.DEPARTED

    fun onDeviceStandby() {
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(activeTargetEpoch))
            }
        }
    }

    private fun cancelKeepTimer() {
        keepTimer?.cancel()
        keepTimer = null
    }

    private suspend fun stopPlayback(
        preserveChannelStart: Boolean = false,
        preserveInterruptionMute: Boolean = false,
    ): PlaybackStopResult {
        if (!targetCommands.isOpen()) return PlaybackStopResult.SHUT_DOWN
        _stopSequence.value++
        if (livePlaybackObservation.value != LivePlaybackObservation.Departed) restoreKeptAudioLocked()
        backgroundRecordingEpoch = null
        if (!preserveChannelStart) presentation.endChannelStart()
        _liveStartUndisturbed.value = false
        // A timer executing this stop must not cancel its own serialized cleanup.
        val timer = keepTimer
        keepTimer = null
        if (timer !== currentCoroutineContext().job) timer?.cancel()
        bufferRecovery = null
        reconnectRecoveryEpoch = null
        if (ownedMediaItem != null && player.currentMediaItem === ownedMediaItem &&
            livePlaybackObservation.value != LivePlaybackObservation.Departed
        ) player.pause()
        livePauseController.dropPendingLivePauseLocked()
        if (livePlaybackObservation.value == LivePlaybackObservation.Departed) {
            audioInterruptions.withdrawAudioInterruptionLocked(additionalOwnedAudioDisable = ownsKeptAudioDisable)
            ownsKeptAudioDisable = false
        } else if (preserveInterruptionMute) audioInterruptions.retainInterruptionMuteLocked()
        else audioInterruptions.clearAudioInterruptionLocked()
        recordingMarkers.clearRecordingMarkers()
        val epoch = presentationEpoch.begin()
        presentation.endTargetPresentationLocked(epoch)
        val currentJob = currentCoroutineContext().job
        liveRecovery.cancelOnStopLocked(currentJob)
        val result = coordinator.stop()
        if (!targetCommands.isOpen()) return PlaybackStopResult.SHUT_DOWN
        presentationEpoch.publishIfCurrent(epoch) {
            _activeTarget.value = null
            frameRate.reset()
            _recordingSelection.value = null
            _recordingAdmission.value = null
            activeTargetEpoch = null
            livePauseController.publishLivePause()
            presentation.publishIdle()
            presentation.publishDiagnostics()
        }
        return result
    }

    /**
     * Stops a target of the other kind before the SDK installs [live]'s replacement, which it
     * would otherwise set over the old source and play through the old target's decoders. Not a
     * user stop: no stop intent, no recording interruption, and the install keeps its cover and
     * presentation epoch, so the old target's IDLE never shows. A failed install then publishes
     * its failure with no target left behind.
     */
    private suspend fun stopOtherKindBeforeInstall(live: Boolean, expectedPresentationEpoch: Long) {
        val previous = _activeTarget.value ?: return
        if ((previous is AppPlaybackTarget.Live) == live) return
        if (!live) _liveStartUndisturbed.value = false
        bufferRecovery = null
        livePauseController.dropPendingLivePauseLocked()
        if (livePlaybackObservation.value == LivePlaybackObservation.Departed) {
            audioInterruptions.withdrawAudioInterruptionLocked()
        } else audioInterruptions.clearAudioInterruptionLocked()
        recordingMarkers.clearRecordingMarkers()
        liveRecovery.cancelOnStopLocked(currentCoroutineContext().job)
        // Cancellation must not split the SDK's stop from the app's release of the target.
        withContext(NonCancellable) {
            // PLAYER_UNAVAILABLE is let go as in stopPlayback: the SDK keeps that cleanup, and the
            // replacement's installation is the retry it documents.
            coordinator.stop()
            if (!targetCommands.isOpen()) return@withContext
            _activeTarget.value = null
            _recordingSelection.value = null
            _recordingAdmission.value = null
            activeTargetEpoch = null
            livePauseController.publishLivePause()
            presentationEpoch.publishIfCurrent(expectedPresentationEpoch) {
                presentation.publishStarting()
                presentation.publishDiagnostics()
            }
        }
    }

    /** A committed channel choice outlives its sheet, but never its target or connection. */
    fun selectChannelStreamProfile(
        channelId: ChannelId,
        id: StreamProfileId?,
        onResult: (PlaybackTargetResult?) -> Unit = {},
    ): Job {
        val targetEpoch = activeTargetEpoch
        val presentation = presentationEpoch.snapshot()
        val currentSession = session.observation.value.currentSession
        val profile = profileOwner.audioProfileId
        val request = playbackRequests.get()
        return scope.launch {
            val result = targetCommands.serialize(onClosed = { null }) {
                fun current() = channelStreamProfileRequestCurrent(
                    channelId, request, currentSession, profile, targetEpoch, presentation,
                )
                if (!current()) return@serialize null
                if (!channelStreamProfileAvailable(id)) return@serialize null
                try {
                    if (!settings.channelStreamProfiles.set(profile, channelId.value, id?.value)) return@serialize null
                } catch (_: java.io.IOException) {
                    return@serialize null
                }
                val effective = profileOwner.selectedStreamProfileIdFor(currentSession!!, channelId)
                if (!current()) return@serialize null
                // A rejected zap can keep a healthy predecessor, including its Playing state.
                // lastLiveChannelId still names the viewer's requested channel, not that target.
                if (!channelStreamProfileUnavailable(channelId) && effective == installedLiveStreamProfileId) {
                    return@serialize null
                }
                // A viewer choice is a fresh live start, including recovery from a bad profile.
                retryLiveCommandLocked(notePlaybackIntent(), viewerRetry = true)
            }
            onResult(result)
        }
    }

    private fun channelStreamProfileRequestCurrent(
        channelId: ChannelId,
        request: Long,
        currentSession: CurrentSessionObservation?,
        profile: String?,
        targetEpoch: Long?,
        presentation: Long,
    ): Boolean = lastLiveChannelId == channelId && request == playbackRequests.get() &&
        currentSession != null && currentSession === session.observation.value.currentSession &&
        profile == profileOwner.audioProfileId && targetEpoch == activeTargetEpoch &&
        presentation == presentationEpoch.snapshot() && !targetInstallationInProgress

    private fun channelStreamProfileAvailable(id: StreamProfileId?): Boolean =
        id == null || (profileOwner.streamProfiles.value as? StreamProfilesResult.Available)
            ?.profiles?.none { it.id == id } == false

    private fun channelStreamProfileUnavailable(channelId: ChannelId): Boolean {
        val live = livePlaybackObservation.value as? LivePlaybackObservation.Active
        return _activeTarget.value != AppPlaybackTarget.Live(channelId) ||
            state.value is AppPlaybackState.Failed || healthyActiveTarget() == null ||
            live?.serverStopped == true || live?.subscriptionIssue != null
    }

    val streamProfiles = profileOwner.streamProfiles
    val selectedStreamProfileId = profileOwner.selectedStreamProfileId
    val channelStreamProfiles: StateFlow<ItemChoices<String>?> = settings.channelStreamProfiles.choices
        .catch { if (it !is IOException) throw it }
        .stateIn(scope, SharingStarted.Eagerly, null)
    val subtitleLanguage: StateFlow<String?> = settings.playerSettings.map { it.subtitleLanguage }
        .distinctUntilChanged()
        .catch { if (it !is IOException) throw it }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Retunes the last live channel. [viewerRetry]: the viewer pressed Retry, which is a fresh
     * start: without a playable target it shows Starting at once, and once the new target
     * commits it drops the old interruption (mute included) and asks for audio focus like any
     * start. Otherwise (the live screen's automatic retry after a reconnect) it is recovery,
     * which keeps an interruption mute.
     */
    suspend fun retryLive(viewerRetry: Boolean = false): PlaybackTargetResult? {
        return retryLiveCommand(notePlaybackIntent(), viewerRetry)
    }

    suspend fun retrySimpleLive(
        channelId: ChannelId,
        viewerRetry: Boolean,
        stillOwned: () -> Boolean,
    ): PlaybackTargetResult? {
        val intent = playbackRequests.get()
        fun currentRequest() = playbackRequests.get() == intent &&
            !isPlaybackIntentStopped(intent) && (liveAttemptChannel(intent) ?: lastLiveChannelId) == channelId
        fun stillEligible() = currentRequest() && foreground && stillOwned()
        return targetCommands.serialize(onClosed = { PlaybackTargetResult.SHUT_DOWN }) {
            if (!stillEligible() || !viewingPolicy().simpleMode || !stillEligible()) return@serialize null
            val priorFailure = liveRequestFailure(channelId, intent, presentation.state.value)
            try {
                // Simple mode never gives up: each try, automatic or by OK, is a new start.
                retryLiveCommandLocked(intent, viewerRetry, refill = true, ::stillEligible,
                    publishRetryStarting = false, channelId = channelId)
            } finally {
                // A withdrawn install may have retired an SDK source and published Idle.
                // Keep the accepted request recoverable without presenting an unsettled start.
                if (targetCommands.isOpen() && currentRequest() && !stillEligible() && _activeTarget.value == null) {
                    val target = AppPlaybackTarget.Live(channelId)
                    publishAttributedFailure(
                        priorFailure ?: AppPlaybackState.Failed(AppPlaybackFailureReason.OTHER, target = target),
                        intent,
                    )
                }
            }
        }
    }

    private fun liveAttemptChannel(intent: Long): ChannelId? = lastLiveAttempt?.takeIf { it.second == intent }?.first

    private suspend fun retryLiveCommand(
        generation: Long,
        viewerRetry: Boolean,
    ): PlaybackTargetResult? = targetCommands.serialize(
        onClosed = { PlaybackTargetResult.SHUT_DOWN },
    ) {
        // Simple mode never gives up, so its reconnect retune is a new start too.
        retryLiveCommandLocked(generation, viewerRetry, refill = viewerRetry || viewingPolicy().simpleMode)
    }

    /** [refill]: the start counts as a new one, with a fresh retune budget. */
    private suspend fun retryLiveCommandLocked(
        generation: Long,
        viewerRetry: Boolean,
        refill: Boolean = viewerRetry,
        stillEligible: () -> Boolean = { true },
        publishRetryStarting: Boolean = true,
        channelId: ChannelId? = lastLiveChannelId,
    ): PlaybackTargetResult? {
        // An explicit retry is a user decision, so it refills the budget an exhausted target used;
        // the live screen's automatic retry after a reconnect does not.
        if (refill) liveRecovery.resetBackoffLocked()
        return channelId?.let {
            if (!refill && refusesUnpresentedRestartLocked(channelId)) return null
            val startEpoch = presentationEpoch.snapshot()
            try {
                playLive(
                    channelId = channelId,
                    recovering = true,
                    expectedPresentationEpoch = startEpoch,
                    servedGeneration = generation,
                    viewerRetry = viewerRetry,
                    stillEligible = stillEligible,
                    publishRetryStarting = publishRetryStarting,
                ).also { if (!refill) liveRecovery.noteRetuneLocked(it) }
            } finally {
                settleCancelledStartLocked(startEpoch, generation)
            }
        }
    }

    suspend fun retryRecording(): PlaybackTargetResult? {
        notePlaybackIntent()
        return retryRecordingCommand()
    }

    private suspend fun retryRecordingCommand(): PlaybackTargetResult? = targetCommands.retryRecording(
        onClosed = { PlaybackTargetResult.SHUT_DOWN },
        currentRequest = { lastRecordingRequest },
    ) { (recordingId, start) ->
        val settled = settledRecordingNext?.takeIf { (selection, _) ->
            selection.recordingId == recordingId &&
                session.observation.value.currentSession === selection.currentSession &&
                (state.value as? AppPlaybackState.Failed)?.target == AppPlaybackTarget.Recording(recordingId)
        }
        if (settled != null) {
            playRecordingLocked(recordingId, start, requestedSelection = settled.first,
                continueAt = (settled.second as? RecordingEndStart.AtTime)?.at,
                requireOriginalOwner = true, retrySettledNext = true)
        } else if (backgroundRecordingEpoch != null) {
            if (foreground && backgroundRecordingEpoch == activeTargetEpoch &&
                _activeTarget.value == AppPlaybackTarget.Recording(recordingId)
            ) playRecordingLocked(recordingId, start, continuesTarget = true,
                playWhenReady = backgroundRecordingPlayWhenReady, continueReleased = true)
            else null
        } else {
            noteRecordingInterruptionLocked()
            playRecordingLocked(recordingId, start, recoverAt = recordingRecovery)
        }
    }
    suspend fun pauseTimeshift(): TimeshiftCommandResult = targetCommands.serialize(
        onClosed = { TimeshiftCommandResult.SHUT_DOWN },
    ) {
        _liveStartUndisturbed.value = false
        if (audioInterruptions.interruptionMuted) TimeshiftCommandResult.UNAVAILABLE else coordinator.pauseTimeshift()
    }

    /**
     * Atomically restores interruption-muted sound or pauses local and server playback.
     * Null means the request was handled without a server result: no timeshift feedback or
     * rollback. That is a sound restoration, or a live pause before the target first reached
     * STATE_READY (grant undecided, or granted before the first picture): playback pauses locally
     * at once and the server pause follows once the first picture is ready, or the pause is
     * dropped with [livePauseNotice] when there is no grant. A server hold before the first
     * picture would leave the viewer on the tuning screen.
     * Otherwise returns the server result; rejected pauses restore local intent here without
     * requesting focus. Ambiguous results (such as TIMEOUT) leave playback locally paused.
     * Only for live timeshift targets; other targets pause locally.
     * While a live selection is pending ([noteLiveSelection]) the Pause is held for that channel
     * at once, before any queued command, and returns null: the target still installed gets
     * nothing, and the held Pause replaces the new channel's startup Play.
     */
    suspend fun pauseTimeshiftPlayback(): TimeshiftCommandResult? {
        val arrival = playbackRequests.get()
        if (foreground && setPendingLiveSelectionPaused(true)) return null
        return targetCommands.serialize(
            onClosed = { TimeshiftCommandResult.SHUT_DOWN },
        ) {
            // A channel change (or other viewing intent) noted while this Pause waited supersedes
            // it: it touches neither the target it was meant for nor the new one.
            if (arrival != playbackRequests.get()) null else pauseTimeshiftPlaybackLocked()
        }
    }

    private suspend fun pauseTimeshiftPlaybackLocked(): TimeshiftCommandResult? {
        if (!foreground) return TimeshiftCommandResult.UNAVAILABLE
        _liveStartUndisturbed.value = false
        if (audioInterruptions.interruptionMuted) {
            audioInterruptions.playWithAudioFocusLocked(restoreSoundOnly = true)
            return null
        }
        val wasPlaying = player.playWhenReady
        audioInterruptions.forgetInterruptionResumeLocked()
        player.pause()
        presentation.settlePausedPictureLocked()
        // The interruption already holds the server; a second pause adds nothing.
        if (audioInterruptions.interruptionPaused) {
            decoderRetryTransportGeneration.incrementAndGet()
            return null
        }
        val epoch = activeTargetEpoch
        if (epoch != null && audioInterruptions.interruption == null && targetCommands.isOpen() &&
            livePauseController.awaitsFirstPicture(epoch, livePauseController.currentLivePauseAvailability())
        ) {
            if (livePauseController.pendingLivePauseEpoch != epoch) livePauseController.startPendingLivePauseLocked(epoch, wasPlaying = wasPlaying, failClosed = false)
            decoderRetryTransportGeneration.incrementAndGet()
            return null
        }
        return coordinator.pauseTimeshift().also { result ->
            if (result.disposition == TimeshiftCommandDisposition.NOT_ACCEPTED &&
                foreground && audioInterruptions.interruption == null && targetCommands.isOpen()
            ) {
                player.playWhenReady = wasPlaying
                if (wasPlaying) resumeInterruptedLiveRecoveryLocked()
            } else decoderRetryTransportGeneration.incrementAndGet()
        }
    }

    /**
     * While a live selection is pending, Play only withdraws a Pause held for it: ACCEPTED.
     * Viewing intent noted while it waited supersedes it: it resumes nothing and returns
     * ACCEPTED, as the newer target starts playing on its own and there is nothing to roll back.
     */
    suspend fun resumeTimeshift(): TimeshiftCommandResult {
        val arrival = playbackRequests.get()
        if (foreground && setPendingLiveSelectionPaused(false)) return TimeshiftCommandResult.ACCEPTED
        return targetCommands.serialize(
            onClosed = { TimeshiftCommandResult.SHUT_DOWN },
        ) {
            if (arrival != playbackRequests.get()) TimeshiftCommandResult.ACCEPTED
            else {
                _liveStartUndisturbed.value = false
                audioInterruptions.playWithAudioFocusLocked(resumeTimeshift = true)
            }
        }
    }
    suspend fun goLive(): TimeshiftCommandResult = targetCommands.serialize(
        onClosed = { TimeshiftCommandResult.SHUT_DOWN },
    ) {
        serverSkip({ it.disposition != TimeshiftCommandDisposition.NOT_ACCEPTED }) { coordinator.returnToLive() }
    }
    fun play() {
        if (foreground && setPendingLiveSelectionPaused(false)) return
        val epoch = activeTargetEpoch
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (epoch != null && epoch == activeTargetEpoch) audioInterruptions.playWithAudioFocusLocked()
            }
        }
    }
    @OptIn(ExperimentalTvheadendApi::class)
    suspend fun seekTimeshift(target: at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentTarget) =
        targetCommands.serializeArrival(
            onClosed = { at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult.Replaced },
        ) { arrival ->
            serverSkip({ it.startedServerSkip() }) { coordinator.seekTimeshift(target) }
                .also { if (it.startedServerSkip()) nudgePausedSeek(arrival) }
        }

    @OptIn(ExperimentalTvheadendApi::class)
    suspend fun seekTimeshift(selection: at.bernhardberger.tvheadend.sdk.media3.TimeshiftSeekSelection) =
        targetCommands.serializeArrival(
            onClosed = { at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult.Replaced },
        ) { arrival ->
            presentation.diagnoseSeekLocked(selection) {
                serverSkip({ it.startedServerSkip() }) { coordinator.seekTimeshift(selection) }
            }.also { if (it.startedServerSkip()) nudgePausedSeek(arrival) }
        }

    /**
     * A tunnelled decoder can hold the first frame of a paused seek until playback starts
     * ([PausedSeekConfirmation.KEY_FRAME_QUEUED], or a confirmation this app does not know): the
     * old picture would stay. A brief silent local play shows the new one while the server stays
     * paused. It queues behind the seek, so the seek returns at once, and runs only while no
     * command arrived after the seek's [arrival]: of rapid seeks only the last refreshes.
     * Internal so JVM tests can stand in for a confirmation their fake stream never produces:
     * [confirmation] as the seek returned, [latestConfirmation] as it is read later.
     */
    @OptIn(ExperimentalTvheadendApi::class)
    internal fun nudgePausedSeek(
        arrival: Long = targetCommands.arrivalCount,
        confirmation: PausedSeekConfirmation? = coordinator.pausedSeekConfirmation.value,
        latestConfirmation: () -> PausedSeekConfirmation? = { coordinator.pausedSeekConfirmation.value },
    ) {
        // Read right after the seek returns: the SDK clears it on the next command or once playing.
        if (confirmation == null || confirmation == PausedSeekConfirmation.FRAME_RENDERED) return
        if (!player.trackSelectionParameters.tunnelingRequested || player.playWhenReady) return
        val epoch = activeTargetEpoch ?: return
        val intent = playbackRequests.get()
        val item = player.currentMediaItem
        scope.launch {
            targetCommands.serialize(onClosed = {}, countsAsArrival = false) {
                // The decoder may have rendered the new picture while the refresh waited its turn.
                if (!pausedSeekSuperseded(arrival, intent, epoch) && player.currentMediaItem === item &&
                    !player.playWhenReady &&
                    latestConfirmation() != PausedSeekConfirmation.FRAME_RENDERED
                ) {
                    refreshPausedSeekPictureLocked(arrival, intent, epoch, item, latestConfirmation)
                }
            }
        }
    }

    private fun pausedSeekSuperseded(arrival: Long, intent: Long, epoch: Long): Boolean =
        !targetCommands.isOpen() || !foreground || arrival != targetCommands.arrivalCount ||
            intent != playbackRequests.get() || epoch != activeTargetEpoch ||
            livePlaybackObservation.value == LivePlaybackObservation.Departed ||
            audioInterruptions.interruption != null || player.playerError != null

    /**
     * A further frame on the [baseline] counters, or any frame on counters a re-enabled video
     * renderer started afresh (the identity [PlaybackPresentationPublisher] checks for its first
     * frame). Without counters the refresh waits for its budget.
     */
    private fun pausedSeekFrameRendered(baseline: DecoderCounters?, renderedBefore: Int): Boolean {
        val current = player.videoDecoderCounters ?: return false
        current.ensureUpdated()
        return if (current === baseline) current.renderedOutputBufferCount > renderedBefore
        else current.renderedOutputBufferCount > 0
    }

    /**
     * Plays muted until the video decoder renders a further frame, the SDK confirms the rendered
     * picture, [PAUSED_SEEK_NUDGE_MILLIS] pass, or a newer command arrives; then pauses again
     * (unless the target departed, so a withdrawal's replacement is never paused) and restores the
     * volume as it was. It holds the command lock throughout, so a newer command runs only after
     * the player is paused and audible again: no stale pause or volume reaches it.
     */
    @OptIn(ExperimentalTvheadendApi::class)
    private suspend fun refreshPausedSeekPictureLocked(
        arrival: Long,
        intent: Long,
        epoch: Long,
        item: MediaItem?,
        latestConfirmation: () -> PausedSeekConfirmation?,
    ) {
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        val renderedBefore = counters?.renderedOutputBufferCount ?: 0
        // The SDK can replace the source of the same target itself (a restarted segment): that ends
        // the refresh, and the viewer's paused target stays paused.
        val volume = player.volume
        val deadline = elapsedRealtime() + PAUSED_SEEK_NUDGE_MILLIS
        // Published before the play: the viewer's paused controls must not show it.
        pausedSeekNudging = true
        livePauseController.publishLivePause()
        if (policy.trace.enabled) policy.trace.pausedSeekNudge(PausedSeekNudgePhase.START)
        var phase = PausedSeekNudgePhase.CANCELLED
        try {
            player.volume = 0f
            player.play()
            while (true) {
                if (pausedSeekSuperseded(arrival, intent, epoch) || player.currentMediaItem !== item ||
                    !player.playWhenReady
                ) break
                if (pausedSeekFrameRendered(counters, renderedBefore) ||
                    latestConfirmation() == PausedSeekConfirmation.FRAME_RENDERED
                ) {
                    phase = PausedSeekNudgePhase.SHOWN
                    break
                }
                if (elapsedRealtime() >= deadline) {
                    phase = PausedSeekNudgePhase.TIMEOUT
                    break
                }
                delay(MOTION_POLL_MILLIS)
            }
        } finally {
            if (livePlaybackObservation.value != LivePlaybackObservation.Departed) player.pause()
            player.volume = volume
            // Cleared after the pause, so the paused controls never see a play in between.
            pausedSeekNudging = false
            livePauseController.publishLivePause()
            if (policy.trace.enabled) policy.trace.pausedSeekNudge(phase)
        }
    }

    /**
     * Samples the presented timeshift position.
     *
     * Segment replacement (including same-subscription restart) invalidates a sample.
     * [toAppPresentation] detects that from the history the sample carries. Rejecting every
     * observation that changed during the
     * round trip also rejected ordinary subscription diagnostics, which arrive several times a
     * second and blanked the timeline that often.
     */
    suspend fun sampleTimeshiftPresentation(): AppTimeshiftState {
        val sample = coordinator.timeshiftPlaybackPosition()
        return (livePlaybackObservation.value as? LivePlaybackObservation.Active)
            ?.timeshiftState?.toAppPresentation(sample) ?: AppTimeshiftState()
    }
    /** Pauses the target it arrived for, or the recovery replacement that continues it. */
    fun pause() {
        // Continuity first: a commit writes it after the epoch (see targetContinuity).
        val continuity = targetContinuity
        val epoch = activeTargetEpoch
        scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (epoch == null || activeTargetEpoch == null ||
                    epoch != activeTargetEpoch && continuity != targetContinuity
                ) return@serialize
                pauseLocallyOrRestoreSound()
            }
        }
    }

    /** Returns true only when a local pause was applied, not when restoring muted sound. */
    private suspend fun pauseLocallyOrRestoreSound(): Boolean {
        if (audioInterruptions.interruptionMuted) {
            audioInterruptions.playWithAudioFocusLocked()
            return false
        }
        decoderRetryTransportGeneration.incrementAndGet()
        audioInterruptions.forgetInterruptionResumeLocked()
        player.pause()
        presentation.settlePausedPictureLocked()
        return true
    }

    /**
     * System controls use the same local/server intent as the player keys, atomically: while a
     * live selection is pending they hold or withdraw its Pause at once. A live target pauses
     * through the pending live pause while its grant or first picture is outstanding; without
     * timeshift (OFF, UNAVAILABLE) it neither pauses nor plays. Viewing intent noted while it
     * waited supersedes it: it does nothing. A Retry already under way when it arrived is not
     * newer: the retried target it commits is the one it addresses. Nor is a recovery retune of
     * the target it arrived for: the recovered target is the same channel for the same intent.
     */
    fun setSessionPlayWhenReady(playWhenReady: Boolean, isAttached: () -> Boolean): Job {
        val arrival = playbackRequests.get()
        if (isAttached() && foreground && setPendingLiveSelectionPaused(!playWhenReady)) return Job().apply { complete() }
        // Continuity first: a commit writes it after the epoch (see targetContinuity).
        val continuity = targetContinuity
        val epoch = activeTargetEpoch
        val servedAtArrival = servedIntent.get()
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (!isAttached() || !foreground || activeTargetEpoch == null) return@serialize
                if (arrival != playbackRequests.get()) return@serialize
                // A start of the arrival intent that was still under way (a Retry, the automatic
                // reconnect) and committed while this waited serves that intent, and a recovery
                // retune continues the arrival target: the command addresses the target either
                // committed. Any other replacement drops it.
                val continued = epoch != null && continuity == targetContinuity
                val servesArrival = servedAtArrival != arrival && servedIntent.get() == arrival
                if (epoch != activeTargetEpoch && !continued && !servesArrival) return@serialize
                val timeshift = audioInterruptions.currentInterruptionContent() == AudioInterruptionContent.LIVE_TIMESHIFT
                val live = _activeTarget.value is AppPlaybackTarget.Live
                if (live && !timeshift && !livePauseController.currentLivePauseAvailability().acceptsPause() &&
                    !(playWhenReady && hasExhaustedRecovery())
                ) return@serialize
                _liveStartUndisturbed.value = false
                if (playWhenReady) {
                    val result = audioInterruptions.playWithAudioFocusLocked(resumeTimeshift = timeshift)
                    // A denied focus request retains its interruption hold/mute. Only a
                    // granted request follows the player-key server-rejection rollback.
                    if (timeshift && audioInterruptions.interruption == null && result != TimeshiftCommandResult.ACCEPTED) {
                        player.pause()
                    }
                } else if (live) {
                    pauseTimeshiftPlaybackLocked()
                } else {
                    pauseLocallyOrRestoreSound()
                }
            }
        }
    }

    /**
     * The player's Stop for system controls, fenced on viewing intent: user intent noted
     * after it arrived cancels it outright. While it is still the viewer's latest action it
     * stops whatever target is active when it runs (a channel or recording still starting
     * when it arrived included), provided the session is attached and the app is in the
     * foreground. Also stops a targetless Starting hand-over and clears a terminal failure
     * after its target has retired.
     * Registered as pending from arrival until its check (see
     * [enterPlayerScreen]). Announces itself on [sessionStops] together with the intent
     * generation current when it arrived.
     */
    fun stopFromSession(isAttached: () -> Boolean): Job {
        val request = synchronized(intentLock) {
            playbackRequests.get().also { request ->
                if (request != pendingStopIntent) {
                    pendingStopIntent = request
                    pendingStops = 0
                }
                pendingStops++
            }
        }
        // Guarded by intentLock. Every path (run, skipped, runtime closed, cancelled before
        // it ran) ends the registration exactly once: at the check, or on completion.
        var pending = true
        fun endPendingLocked() {
            if (!pending) return
            pending = false
            if (pendingStopIntent == request && pendingStops > 0) pendingStops--
        }
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                val current = synchronized(intentLock) {
                    endPendingLocked()
                    (isAttached() && foreground &&
                        (activeTargetEpoch != null || _finishedRecording.value?.let(::ownsRecordingEnd) == true ||
                            (_activeTarget.value == null &&
                            (state.value == AppPlaybackState.Starting || state.value is AppPlaybackState.Failed))) &&
                        request == playbackRequests.get())
                        .also { if (it) userStopIntent = maxOf(userStopIntent, request) }
                }
                if (!current) return@serialize
                publishExplicitStopLocked()
                explicitStopLocked()
                if (targetCommands.isOpen()) lastSessionStop.value = request
            }
        }.also { job -> job.invokeOnCompletion { synchronized(intentLock) { endPendingLocked() } } }
    }

    fun seekRecordingFromSession(positionMs: Long, isAttached: () -> Boolean): Job {
        val epoch = activeTargetEpoch
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (!isAttached() || !foreground || epoch == null || epoch != activeTargetEpoch ||
                    _activeTarget.value !is AppPlaybackTarget.Recording) return@serialize
                if (player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) &&
                    player.isCurrentMediaItemSeekable) {
                    recordingMarkers.deliberateSeek(positionMs)
                    player.seekTo(positionMs)
                }
            }
        }
    }

    fun seekTo(positionMs: Long) { targetCommands.runIfOpen {
        recordingMarkers.deliberateSeek(positionMs)
        player.seekTo(positionMs)
    } }
    fun skipRecordingAdBreak(action: RecordingSkipAction, fromControls: Boolean = false): Boolean =
        recordingMarkers.skipAdBreak(action, fromControls)

    fun dismissRecordingSkipPrompt(offer: RecordingSkipAction) {
        recordingMarkers.dismissSkipPrompt(offer)
    }
    fun seekRecordingMarker(positionMs: Long, expectedRevision: Long, programMarks: List<at.bernhardberger.tvhplayer.core.RecordingMark> = emptyList()) {
        recordingMarkers.seekRecordingMarker(positionMs, expectedRevision, programMarks)
    }
    /** Each showing diagnostics consumer withdraws only its own identity-keyed claim. */
    fun setDiagnosticsClaim(owner: Any, enabled: Boolean) {
        presentation.setDiagnosticsClaim(owner, enabled)
    }
    fun setFrameRateSwitching(switching: FrameRateSwitching) {
        audioTracks.setFrameRateSwitching(switching)
    }
    fun onRecoveryRequired(reason: PlaybackRecoveryReason) {
        // The escalation belongs to the target playing when the SDK reports it, not to a
        // replacement that commits before it is admitted.
        val origin = activeTargetEpoch?.let { epoch ->
            activeLiveSelection?.let { LiveRecoveryFence(reason, it, epoch, servedIntent.get()) }
        }
        val reportedInstall = liveInstall?.takeIf { it.sourceGeneration != playerSources }
        if (reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED ||
            reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED_RETIREMENT_FAILED ||
            reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED_PLAYER_CLEANUP_FAILED
        ) {
            // The source being installed owns its callback even while the predecessor's epoch
            // is still active. Deduplicate that receipt, not the predecessor's exhaustion.
            val duplicate = if (reportedInstall != null) {
                exhaustedRecoveryInstall === reportedInstall
            } else {
                activeTargetEpoch != null && (exhaustedRecoveryEpoch == activeTargetEpoch ||
                    exhaustedRecoveryInstall?.committedEpoch == activeTargetEpoch)
            }
            if (duplicate) {
                resumeRecoveryOnPlayerChange()
                return
            }
            if (reportedInstall != null) exhaustedRecoveryInstall = reportedInstall
            else exhaustedRecoveryEpoch = activeTargetEpoch
            // Record installation work at the callback boundary, before a newer viewing intent
            // can enter the command lock. Its cleanup is not a permission to retune that intent.
            val retirement = LiveRetirementRetry(
                activeTargetEpoch,
                reportedInstall,
                (reportedInstall?.selection ?: origin?.selection)?.let { AppPlaybackTarget.Live(it.channelId) }
                    ?: _activeTarget.value,
                reportedInstall?.intent ?: origin?.viewingIntent ?: servedIntent.get(),
            ).takeIf { reason != PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED }
            if (retirement != null) liveRetirement = retirement
            scope.launch {
                targetCommands.serialize(onClosed = {}) {
                    val installed = reportedInstall?.committedEpoch?.let {
                        LiveRecoveryFence(reason, reportedInstall.selection, it, servedIntent.get())
                    }
                    val fence = (installed ?: origin)?.takeIf(::liveRecoveryFenceMatches)
                    if (retirement != null && liveRetirement === retirement && !retryLiveRetirementLocked()) {
                        // Keep this report owed. A later callback or Player event retries cleanup,
                        // not a second installation, and does not spend a recovery attempt.
                        bufferRecovery = fence
                        return@serialize
                    }
                    if (fence == null) return@serialize
                    if (bufferRecovery != null) return@serialize
                    exhaustedRecoveryEpoch = fence.targetEpoch
                    bufferRecovery = fence
                    resumeBufferRecoveryLocked()
                }
            }
            return
        }
        // The SDK reports a target's escalations only while that target owns the player's
        // source, and may report the new source's before the install that set it commits here.
        // Once the install replaced the source, the report is the install's if it commits;
        // if it fails, the SDK restored the previous target, whose report it then is.
        val install = liveInstall?.takeIf { it.sourceGeneration != playerSources }
        dispatchLiveRecovery(reason, origin, install)
    }

    /**
     * Dispatches a recovery the SDK requested, or a deferred one once playback may continue.
     * Either belongs to the target it was requested for ([origin]): it is admitted only while
     * that target plays, and otherwise dropped before it touches the budget or the state. It
     * waits (still unadmitted) while an interruption or the viewer's own Pause holds that
     * target, and once admitted it revalidates that Pause where it retunes, after its backoff.
     * One reported during a live [install] belongs to the target that install commits, or to
     * [origin] (the target that stays) if it commits none; either fence is validated the same way.
     */
    @OptIn(ExperimentalTvheadendApi::class)
    private fun dispatchLiveRecovery(
        reason: PlaybackRecoveryReason?,
        origin: LiveRecoveryFence?,
        install: LiveInstallAttribution? = null,
    ) {
        if (reason == null) {
            publishPlayerError()
            return
        }
        val reportedEpoch = activeTargetEpoch
        liveRecovery.dispatch(
            reason = reason,
            admitLocked = admit@{ _ ->
                // Admission waits for the install, so its outcome is known here: a commit owns
                // the report (with the selection it installed, never the current session's).
                val installed = install?.committedEpoch?.let { LiveRecoveryFence(reason, install.selection, it, servedIntent.get()) }
                val requestedEpoch = installed?.targetEpoch ?: reportedEpoch
                if (foregroundPlaybackLifecycle.isKeeping(activeTargetEpoch)) {
                    if (requestedEpoch != activeTargetEpoch) return@admit null
                    applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(requestedEpoch, BackgroundPlaybackNotice.TUNER_LOST))
                    return@admit null
                }
                if (!foreground) return@admit null
                // Checked before the budget: a replacement that committed meanwhile owns its own.
                val fence = (installed ?: origin)?.takeIf(::liveRecoveryFenceMatches) ?: return@admit null
                if (recoveryPlaybackBlocked(fence.targetEpoch)) {
                    // The SDK does not escalate this target again: keep the request, without
                    // claiming an attempt, until playback may continue (the interruption ends,
                    // or the viewer plays again after a Pause).
                    liveRecovery.deferLocked(fence)
                    return@admit null
                }
                if (viewingPolicy().simpleMode) {
                    // The Simple player owns the visible countdown and retry lifetime.
                    publishRecoveryExhausted(reason, preserveInterruptionMute = audioInterruptions.interruptionMuted)
                    return@admit null
                }
                val attempt = liveRecovery.nextAttemptLocked()
                if (attempt == null) {
                    publishRecoveryExhausted(reason)
                    return@admit null
                }
                liveRecovery.admitLocked(fence)
                presentationEpoch.publishIfCurrent(fence.targetEpoch) {
                    presentation.publishRecovering(
                        reason = reason,
                        retryDelayMillis = attempt.delay.inWholeMilliseconds,
                    )
                    presentation.publishDiagnostics()
                }
                fence to attempt
            },
            retryLocked = ::retryResumedLiveRecoveryLocked,
        )
    }

    private suspend fun retryLiveRecoveryLocked(
        fence: LiveRecoveryFence, playWhenReady: Boolean = true,
        decoderRetryArrival: Long? = null,
    ): PlaybackTargetResult? {
        // Every live retune (recovery, stall, decoder or tunnelling retry) counts against a start
        // that has not presented, and none installs it past its limit.
        if (recoveryPlaybackBlocked(fence.targetEpoch, allowPaused = !playWhenReady) ||
            !liveRecoveryFenceMatches(fence) || refusesUnpresentedRestartLocked(fence.selection.channelId)
        ) return null
        return playLive(
            channelId = fence.selection.channelId,
            recovering = true,
            expectedPresentationEpoch = fence.targetEpoch,
            recoverySelection = fence.selection,
            recoveryFence = fence,
            playWhenReady = playWhenReady,
            // A reconnect retry stays within the profile its retune was admitted for.
            reconnectGeneration = activeLiveProfileGeneration.takeIf { reconnectRecoveryEpoch == fence.targetEpoch },
            decoderRetryArrival = decoderRetryArrival,
        ).also(liveRecovery::noteRetuneLocked)
    }

    /**
     * Every attempt (after its backoff, or resumed) revalidates the viewer's transport intent
     * where it runs: a Pause accepted meanwhile wins, and the retune's startup Play would
     * override it. The attempt, already budgeted, then stays owed until the viewer plays again.
     */
    private suspend fun retryResumedLiveRecoveryLocked(fence: LiveRecoveryFence): PlaybackTargetResult? {
        if (foreground && recoveryPlaybackBlocked(fence.targetEpoch) && liveRecoveryFenceMatches(fence)) {
            liveRecovery.oweAgainLocked(fence)
            return null
        }
        return retryLiveRecoveryLocked(fence)
    }

    /** The viewer's own Pause holds [epoch]: paused, or a pause still pending for it. */
    private fun viewerPausedLocked(epoch: Long): Boolean =
        !player.playWhenReady || livePauseController.pendingLivePauseEpoch == epoch

    private fun decoderRetryOvertaken(arrival: Long, intent: Long, currentSession: CurrentSessionObservation): Boolean =
        arrival != decoderRetryTransportGeneration.get() || intent != playbackRequests.get() ||
            session.observation.value.currentSession !== currentSession || isPlaybackIntentStopped(intent)

    private fun recoveryPlaybackBlocked(epoch: Long, allowPaused: Boolean = false): Boolean =
        !foreground || audioInterruptions.interruptionPaused || (!allowPaused && viewerPausedLocked(epoch)) ||
            player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE

    private fun hasExhaustedRecovery(): Boolean =
        listOfNotNull(bufferRecovery, liveRecovery.deferredRecovery, liveRecovery.interruptedRecovery).any {
            it.reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED ||
                it.reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED_RETIREMENT_FAILED ||
                it.reason == PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED_PLAYER_CLEANUP_FAILED
        }

    private fun canContinueRecoveryLocked(
        fence: LiveRecoveryFence, playWhenReady: Boolean, decoderRetryArrival: Long?,
    ): Boolean {
        if (!liveRecoveryFenceMatches(fence)) return false
        if (decoderRetryArrival != null) {
            if (decoderRetryOvertaken(decoderRetryArrival, checkNotNull(fence.viewingIntent), fence.selection.currentSession)) {
                return false
            }
            if (player.playerError !== tunnelingRecoveryError.value) return false
            if (presentation.hasStartedPicture(fence.targetEpoch)) return false
        }
        if (player.currentMediaItem?.let { it !== ownedMediaItem } == true) {
            withdrawDepartedTargetLocked()
            return false
        }
        if (!playWhenReady && player.playWhenReady) return false
        if (recoveryPlaybackBlocked(fence.targetEpoch, allowPaused = !playWhenReady)) {
            if (decoderRetryArrival == null) liveRecovery.oweAgainLocked(fence)
            return false
        }
        return true
    }

    private fun resumeRecoveryOnPlayerChange() {
        scope.launch {
            // A paused seek's refresh changes the play intent itself: this reaction waits for its end.
            targetCommands.serialize(onClosed = {}, countsAsArrival = false) {
                resumeBufferRecoveryLocked()
                resumeInterruptedLiveRecoveryLocked()
            }
        }
    }

    private suspend fun resumeBufferRecoveryLocked() {
        if (!retryLiveRetirementLocked()) return
        val fence = bufferRecovery ?: return
        if (!liveRecoveryFenceMatches(fence)) {
            bufferRecovery = null
            return
        }
        if (player.currentMediaItem?.let { it !== ownedMediaItem } == true) {
            withdrawDepartedTargetLocked()
            return
        }
        if (!foreground) return
        // Admission, blocked transport, backoff and the attempt budget have one owner.
        bufferRecovery = null
        dispatchLiveRecovery(fence.reason, fence)
    }

    private suspend fun retryLiveRetirementLocked(): Boolean {
        val obligation = liveRetirement ?: return true
        val epoch = obligation.install?.committedEpoch ?: obligation.epoch
        // A later explicit installation already replaced/retired this SDK target. Never
        // stop that newer installation merely because the older callback arrived late.
        if (activeTargetEpoch == epoch ||
            activeTargetEpoch == null && departedEpoch == epoch
        ) {
            val result = try {
                coordinator.stop()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: RuntimeException) {
                publishAttributedFailure(
                    AppPlaybackState.Failed(AppPlaybackFailureReason.OTHER, target = obligation.target),
                    obligation.intent)
                return false
            }
            when (result.outcome) {
                PlaybackStopOutcome.STOPPED, PlaybackStopOutcome.RETIRED_AFTER_DEPARTURE,
                PlaybackStopOutcome.ALREADY_STOPPED -> Unit
                PlaybackStopOutcome.PLAYER_UNAVAILABLE -> {
                    if (epoch != null && activeTargetEpoch == epoch &&
                        player.currentMediaItem === ownedMediaItem
                    ) presentationEpoch.publishIfCurrent(epoch) {
                        publishAttributedFailure(
                            AppPlaybackState.Failed(AppPlaybackFailureReason.OTHER, target = obligation.target),
                            obligation.intent)
                    }
                    return false
                }
                else -> {
                    publishAttributedFailure(recoveryExhaustedState(result,
                        PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED_RETIREMENT_FAILED, obligation.target),
                        obligation.intent)
                    return false
                }
            }
        }
        if (liveRetirement === obligation) liveRetirement = null
        return true
    }

    /** Withdraw attribution without pausing, preparing or changing replacement playback. */
    private fun withdrawDepartedTargetLocked() {
        _liveStartUndisturbed.value = false
        departedEpoch = activeTargetEpoch
        bufferRecovery = null
        liveRecovery.dropDeferredLocked()
        liveRecovery.dropInterruptedLocked()
        val epoch = presentationEpoch.begin()
        presentation.endTargetPresentationLocked(epoch)
        activeTargetEpoch = null
        activeLiveSelection = null
        activeTargetUserConnection = null
        _activeTarget.value = null
        frameRate.reset()
        _recordingSelection.value = null
        _recordingAdmission.value = null
        livePauseController.dropPendingLivePauseLocked()
        audioInterruptions.withdrawAudioInterruptionLocked(additionalOwnedAudioDisable = ownsKeptAudioDisable)
        ownsKeptAudioDisable = false
        backgroundRecordingEpoch = null
        recordingMarkers.clearRecordingMarkers()
        presentation.publishIdle()
        presentation.publishDiagnostics()
    }

    /**
     * Playback may continue after an audio interruption (focus returned, a play acquired it, or a
     * rejected hold went on muted) or the viewer's Pause: the admitted recovery the interruption
     * or Pause stopped retunes its target now, and a recovery requested meanwhile is admitted
     * now, if that target (channel, epoch and session) is still the one playing. Either stays
     * owed while the interruption or the viewer's own Pause holds playback.
     */
    private fun resumeInterruptedLiveRecoveryLocked() {
        if (bufferRecovery != null) scope.launch {
            targetCommands.serialize(onClosed = {}) { resumeBufferRecoveryLocked() }
        }
        val interrupted = liveRecovery.interruptedRecovery
        if (interrupted != null && !liveRecoveryFenceMatches(interrupted)) liveRecovery.dropInterruptedLocked()
        val deferred = liveRecovery.deferredRecovery
        if (deferred != null && !liveRecoveryFenceMatches(deferred)) liveRecovery.dropDeferredLocked()
        val epoch = activeTargetEpoch ?: return
        if (liveRecovery.interruptedRecovery == null && liveRecovery.deferredRecovery == null) return
        if (recoveryPlaybackBlocked(epoch)) return
        if (liveRecovery.interruptedRecovery != null) {
            liveRecovery.resumeInterruptedLocked(::retryResumedLiveRecoveryLocked) { fence ->
                presentationEpoch.publishIfCurrent(fence.targetEpoch) {
                    val reason = fence.reason
                    if (reason == null) presentation.publishStarting()
                    else presentation.publishRecovering(reason = reason, retryDelayMillis = 0L)
                    presentation.publishDiagnostics()
                }
            }
            return
        }
        // Admission claims its attempt (and backoff) now, as for any other escalation, for the
        // target the request was deferred for.
        liveRecovery.takeDeferredLocked()?.let { dispatchLiveRecovery(it.reason, origin = it) }
    }

    private fun liveRecoveryFenceMatches(fence: LiveRecoveryFence): Boolean =
        livePlaybackObservation.value != LivePlaybackObservation.Departed && departedEpoch != fence.targetEpoch &&
        (fence.viewingIntent == null || fence.viewingIntent == playbackRequests.get()) &&
        !isPlaybackIntentStopped(fence.viewingIntent ?: servedIntent.get()) && fence.matches(
        activeTarget = _activeTarget.value,
        activeTargetEpoch = activeTargetEpoch,
        observation = session.observation.value,
    )

    /**
     * Retires a target the SDK keeps reporting as stuck.
     *
     * Recovery cannot succeed indefinitely, and a still-running subscription keeps consuming a
     * tuner. Surfacing a failure lets the user choose, instead of retuning forever.
     */
    private suspend fun publishRecoveryExhausted(
        recoveryReason: PlaybackRecoveryReason,
        target: AppPlaybackTarget? = _activeTarget.value,
        preserveInterruptionMute: Boolean = false,
    ) {
        val intent = servedIntent.get()
        _liveStartUndisturbed.value = false
        val stopResult = stopPlayback(preserveInterruptionMute = preserveInterruptionMute)
        if (!targetCommands.isOpen()) return
        publishAttributedFailure(recoveryExhaustedState(stopResult, recoveryReason, target), intent)
        presentation.publishDiagnostics()
    }

    /**
     * An automatic start (a resume, a reconnect, the screen's retry) of a start that has taken its
     * unpresented retunes installs nothing: it fails as that start's recovery did, and a failure
     * already shown for [channelId] stays. Only the viewer's start or Retry refills it.
     */
    private suspend fun refusesUnpresentedRestartLocked(channelId: ChannelId): Boolean {
        if (!liveRecovery.unpresentedLimitReachedLocked()) return false
        val target = AppPlaybackTarget.Live(channelId)
        if ((state.value as? AppPlaybackState.Failed)?.target != target) {
            publishRecoveryExhausted(PlaybackRecoveryReason.LIVE_ENDED, target)
        }
        return true
    }

    private fun watchForStall() {
        val state = player.playbackState
        if (stallPolling || !targetCommands.isOpen() || !player.playWhenReady ||
            state != Player.STATE_BUFFERING && state != Player.STATE_READY
        ) return
        stallPolling = true
        stallHandler.postDelayed(stallPoll, STALL_POLL_MILLIS)
    }

    /**
     * The installed target the viewer wants playing, or null while nothing may count as a stall:
     * an install, cleanup or recovery in progress, the viewer's Pause or Stop, the background, an
     * audio interruption that pauses it. An interruption mutes only live TV, which plays on and is
     * watched; its recovery keeps the mute. The picture is watched with the counters of this
     * target's decoder, also while its cover still waits for a moving picture, and not when
     * tunnelling or without a selected video track (radio).
     */
    private fun stallSampleLocked(): StallSample? {
        val epoch = activeTargetEpoch ?: return null
        if (_activeTarget.value == null) return null
        val state = player.playbackState
        if (targetInstallationInProgress || coordinator.playerCleanupPending.value ||
            state != Player.STATE_BUFFERING && state != Player.STATE_READY ||
            recoveryPlaybackBlocked(epoch) || player.currentMediaItem.let { it == null || it !== ownedMediaItem } ||
            bufferRecovery != null || liveRecovery.deferredRecovery != null || liveRecovery.interruptedRecovery != null ||
            presentation.state.value.let { it is AppPlaybackState.Recovering || it is AppPlaybackState.Failed }
        ) return null
        val video = presentation.videoPresentation.value
        val counters = player.videoDecoderCounters?.takeIf {
            video.epoch == epoch && !player.trackSelectionParameters.tunnelingRequested &&
                player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        }
        counters?.ensureUpdated()
        return StallSample(
            epoch = epoch,
            buffering = state == Player.STATE_BUFFERING,
            bufferedAheadMillis = player.totalBufferedDuration,
            playing = player.isPlaying,
            positionMillis = player.currentPosition,
            videoCounters = counters,
            renderedFrames = counters?.renderedOutputBufferCount ?: 0,
            pictureShown = video.epoch == epoch && video.visible,
        )
    }

    /** Queues one recovery at a time; the watch keeps sampling, so progress meanwhile supersedes it. */
    private fun recoverStall(stall: PlaybackStall, epoch: Long) {
        if (stallRecoveryQueued) return
        if (policy.trace.enabled) policy.trace.stall(stall, epoch)
        val intent = playbackRequests.get()
        val evidence = stallWatch.evidence
        stallRecoveryQueued = true
        scope.launch {
            targetCommands.serialize(onClosed = {}) { recoverStallLocked(epoch, intent, evidence) }
        }.invokeOnCompletion { stallRecoveryQueued = false }
    }

    /**
     * Restarts the stalled target of [epoch] once with fresh decoders: live retunes the channel
     * (the live edge, as any recovery retune), a recording resumes where it stood. A second stall
     * of the same target and [intent] within [STALL_RECOVERY_WINDOW_MILLIS] fails it instead.
     * Dropped, with its budget untouched, when the target progressed or was reset since the watch
     * reported it ([evidence]), when a newer command replaced the target, or when it may no longer
     * count as a stall at all: the viewer paused or stopped it, the app went to the background,
     * an audio interruption holds it.
     */
    private suspend fun recoverStallLocked(epoch: Long, intent: Long, evidence: Long) {
        val target = _activeTarget.value ?: return
        val sample = stallSampleLocked()?.takeIf { it.epoch == epoch } ?: return
        if (playbackRequests.get() != intent || isPlaybackIntentStopped(intent)) return
        // Progress since the last poll supersedes the report just as progress at a poll does.
        stallWatch.onSample(sample, SystemClock.uptimeMillis())
        if (stallWatch.evidence != evidence) return
        val now = elapsedRealtime()
        if (!lastStallRecovery.allowsRecovery(target, intent, now)) {
            failStalledTargetLocked(target)
            return
        }
        when (target) {
            is AppPlaybackTarget.Live -> {
                val fence = activeLiveSelection?.let {
                    LiveRecoveryFence(PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED, it, epoch, servedIntent.get())
                }?.takeIf(::liveRecoveryFenceMatches) ?: return
                lastStallRecovery = StallRecovery(target, intent, now)
                stallRecoveries++
                if (!freshDecoderPerZap) {
                    freshDecoderPerZap = true
                    if (policy.trace.enabled) policy.trace.freshDecoderPerZap()
                }
                // Kept for a recovery its fence owes until the viewer plays again (see stopForFreshDecoder).
                freshDecoderRecovery = fence
                retryLiveRecoveryLocked(fence)
            }
            is AppPlaybackTarget.Recording -> {
                val (recordingId, start) = lastRecordingRequest?.takeIf { it.first == target.recordingId } ?: return
                lastStallRecovery = StallRecovery(target, intent, now)
                stallRecoveries++
                noteRecordingInterruptionLocked()
                val recoverAt = recordingRecovery
                freshDecoderRecovery = recoverAt
                try {
                    playRecordingLocked(recordingId, start, recoverAt = recoverAt, continuesTarget = true)
                } finally {
                    freshDecoderRecovery = null
                }
            }
        }
        presentation.publishDiagnostics()
    }

    /** The second stall in the window: live gives up as exhausted recovery, a recording fails to read. */
    private suspend fun failStalledTargetLocked(target: AppPlaybackTarget) {
        if (target is AppPlaybackTarget.Live) {
            publishRecoveryExhausted(PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED)
            return
        }
        // Retry continues where the recording stood.
        noteRecordingInterruptionLocked()
        stopPlayback()
        if (!targetCommands.isOpen()) return
        presentation.publishFailed(AppPlaybackState.Failed(AppPlaybackFailureReason.RECORDING_READ_FAILED, target = target))
        presentation.publishDiagnostics()
    }

    /**
     * Retires the stalled target before [recovery]'s replacement installs: set over the old source,
     * the replacement would play through the stuck decoders. Unlike [stopOtherKindBeforeInstall] the
     * app keeps its target and interruption state, as any recovery does; the retired source is IDLE,
     * so a failed install still publishes its failure, and a viewer's cancelled one lets the target
     * go ([settleRetiredTargetLocked]). A [liveZap] over a live target stops it the same way once
     * [freshDecoderPerZap] is on.
     */
    private suspend fun stopForFreshDecoder(recovery: Any?, liveZap: Boolean = false) {
        val recovers = recovery != null && recovery == freshDecoderRecovery
        if (!recovers && !(liveZap && freshDecoderPerZap && _activeTarget.value is AppPlaybackTarget.Live)) return
        if (recovers) freshDecoderRecovery = null
        // Cancellation must not split the SDK's stop from the note that the target is gone.
        withContext(NonCancellable) {
            retiredTargetEpoch = activeTargetEpoch
            retiredForRecovery = recovery != null
            coordinator.stop()
        }
    }

    /**
     * An install cancelled after [stopForFreshDecoder] retired its predecessor leaves no source
     * behind that target. A viewer's zap or retry lets it go as [stopOtherKindBeforeInstall] does,
     * the install's presentation keeping its cover, and then settles as any cancelled start
     * ([settleCancelledStartLocked]). A newer recovery no longer cancels a recovery install (it
     * waits for the command lock), so a recovery install is cancelled here only when its scope
     * ends without a detach. It then leaves the target with the viewer's [previousPlayWhenReady]
     * back, so the install's pause does not hold a next attempt as the viewer's Pause. A source
     * the SDK installed for the cancelled install is not the app's: it stays paused and the target
     * departs, as [canContinueRecoveryLocked] would withdraw it.
     * An install that ran to its end published its own outcome.
     */
    private fun settleRetiredTargetLocked(
        expectedPresentationEpoch: Long,
        cancelled: Boolean,
        previousPlayWhenReady: Boolean,
    ) {
        val retired = retiredTargetEpoch ?: return
        retiredTargetEpoch = null
        if (!cancelled || !targetCommands.isOpen() || activeTargetEpoch != retired) return
        if (retiredForRecovery) {
            if (player.currentMediaItem.let { it != null && it !== ownedMediaItem }) withdrawDepartedTargetLocked()
            else if (foreground) player.playWhenReady = previousPlayWhenReady
            return
        }
        _activeTarget.value = null
        _recordingSelection.value = null
        _recordingAdmission.value = null
        activeTargetEpoch = null
        _liveStartUndisturbed.value = false
        livePauseController.publishLivePause()
        presentationEpoch.publishIfCurrent(expectedPresentationEpoch) {
            presentation.publishStarting()
            presentation.publishDiagnostics()
        }
    }

    private fun lastSubscriptionIssue(): SubscriptionIssue? =
        (livePlaybackObservation.value as? LivePlaybackObservation.Active)?.subscriptionIssue

    suspend fun detach() {
        if (!targetCommands.close()) return
        _finishedRecording.value = null
        notePlaybackIntent()
        audioOutputs.close()
        cancelKeepTimer()
        recordingMarkers.clearRecordingMarkersAndJoin()
        val pendingRecovery = liveRecovery.cancelOnDetach()
        liveLossJob.cancel()
        livePlaybackObservationJob.cancel()
        settingsJob.cancel()
        recordingContinuationJob.cancel()
        declaredFrameDurationJob.cancel()
        pendingRecovery?.join()
        liveLossJob.join()
        livePlaybackObservationJob.join()
        settingsJob.join()
        recordingContinuationJob.join()
        declaredFrameDurationJob.join()
        targetCommands.awaitIdle {
            _liveStartUndisturbed.value = false
            restoreKeptAudioLocked()
            backgroundRecordingEpoch = null
            recordingRecovery = null
            livePauseController.dropPendingLivePauseLocked()
            dropHeldLiveSelectionPause()
            audioInterruptions.clearAudioInterruptionLocked()
            presentation.removeTargetFrameListenerLocked()
            player.removeListener(listener)
            stallHandler.removeCallbacks(stallPoll)
            player.clearVideoFrameMetadataListener(frameRate.listener)
            frameRate.close()
            presentation.seekDiagnosticsListener?.let(player::removeAnalyticsListener)
            audioTracks.clearSessionAudioLocked()
            subtitleTracks.clearSessionLocked()
        }
        audioTracks.joinAudioWrites()
        subtitleTracks.joinWrites()
    }

    private suspend fun installTargetForPresentation(
        expectedPresentationEpoch: Long,
        canInstall: () -> Boolean = { true },
        // The active target a failed install leaves in place.
        keptTarget: () -> AppPlaybackTarget? = ::healthyActiveTarget,
        installTarget: suspend () -> PlaybackTargetResult,
        onStarted: () -> Unit,
        onFailed: (PlaybackTargetResult) -> Unit,
    ): PlaybackTargetResult {
        if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
        if (!canInstall()) return PlaybackTargetResult.NOT_READY
        val previousPlayWhenReady = player.playWhenReady
        val previousTarget = keptTarget()
        val previousTargetEpoch = activeTargetEpoch
        val previousMediaItem = player.currentMediaItem
        presentation.coverVideoForTargetInstallLocked()
        // A pending SDK source has no app ownership receipt; let the coordinator retry its
        // exact retained sources without pausing an unrelated current replacement.
        if (!coordinator.playerCleanupPending.value) player.pause()
        targetInstallationInProgress = true
        return try {
            val result = completePlaybackTargetInstallation(
                installTarget = installTarget,
                presentationStillCurrent = {
                    targetCommands.isOpen() &&
                        presentationEpoch.isCurrent(expectedPresentationEpoch)
                },
                activeTarget = keptTarget,
                onStarted = {
                    ownedMediaItem = player.currentMediaItem
                    restoreKeptAudioLocked()
                    audioInterruptions.restoreWithdrawnMuteOnCommitLocked()
                    departedEpoch = null
                    bufferRecovery = null
                    onStarted()
                },
                onFailed = { result ->
                    if (result == PlaybackTargetResult.DEPARTED) withdrawDepartedTargetLocked()
                    else onFailed(result)
                },
            )
            if (!targetCommands.isOpen()) return PlaybackTargetResult.SHUT_DOWN
            result
        } finally {
            targetInstallationInProgress = false
            // Also on failure or cancellation, so the load control follows the target that stays.
            startupBuffer?.targetInstallFinished(
                committed = activeTargetEpoch != previousTargetEpoch,
                activeIsLive = _activeTarget.value is AppPlaybackTarget.Live,
            )
            settleRetiredTargetLocked(expectedPresentationEpoch, !currentCoroutineContext().isActive, previousPlayWhenReady)
            val previousTargetStays = targetCommands.isOpen() &&
                presentationEpoch.isCurrent(expectedPresentationEpoch) &&
                previousTarget != null && keptTarget() == previousTarget &&
                activeTargetEpoch == previousTargetEpoch && player.currentMediaItem == previousMediaItem
            if (previousTargetStays) {
                presentation.restoreVideoAfterFailedInstallLocked(resumesPlaying = foreground && previousPlayWhenReady)
            }
            if (foreground && previousTargetStays) {
                player.playWhenReady = previousPlayWhenReady
                presentation.publishPlayerState()
            }
            if (_activeTarget.value != null && livePlaybackObservation.value != LivePlaybackObservation.Departed) {
                val committed = activeTargetEpoch != previousTargetEpoch
                audioTracks.activateAudioAfterInstallLocked(committed)
                subtitleTracks.activateAfterInstallLocked(committed)
            }
        }
    }

    private suspend fun completeUnavailableTarget(
        expectedPresentationEpoch: Long,
        target: AppPlaybackTarget,
        result: PlaybackTargetResult,
        failureReason: AppPlaybackFailureReason,
        keptTarget: () -> AppPlaybackTarget? = ::healthyActiveTarget,
        liveIntent: Long,
    ): PlaybackTargetResult = installTargetForPresentation(
        expectedPresentationEpoch = expectedPresentationEpoch,
        keptTarget = keptTarget,
        installTarget = { result },
        onStarted = {},
        onFailed = { targetResult ->
            publishTargetFailure(
                expectedPresentationEpoch = expectedPresentationEpoch,
                reason = failureReason,
                targetResult = targetResult,
                target = target,
                liveIntent = liveIntent,
            )
        },
    )

    private suspend fun completeUnavailableRecordingTarget(
        expectedPresentationEpoch: Long,
        target: AppPlaybackTarget.Recording,
        result: PlaybackTargetResult,
        admission: RecordingPlaybackAdmission,
        selection: RecordingPlaybackSelection?,
    ): PlaybackTargetResult = installTargetForPresentation(
        expectedPresentationEpoch = expectedPresentationEpoch,
        installTarget = { result },
        onStarted = {},
        onFailed = { targetResult ->
            publishTargetFailure(
                expectedPresentationEpoch = expectedPresentationEpoch,
                reason = AppPlaybackFailureReason.RECORDING_READ_FAILED,
                targetResult = targetResult,
                recordingAdmission = admission,
                recordingSelection = selection,
                target = target,
            )
        },
    )

    private fun unavailableLiveTargetResult(channelId: ChannelId): PlaybackTargetResult {
        val observation = session.observation.value
        return if (observation.currentSession == null) {
            PlaybackTargetResult.NOT_READY
        } else if (observation.channel(channelId) == null) {
            PlaybackTargetResult.TARGET_UNAVAILABLE
        } else {
            PlaybackTargetResult.NOT_READY
        }
    }

    private fun publishTargetFailure(
        expectedPresentationEpoch: Long,
        target: AppPlaybackTarget,
        reason: AppPlaybackFailureReason,
        targetResult: PlaybackTargetResult,
        recordingAdmission: RecordingPlaybackAdmission? = null,
        recordingSelection: RecordingPlaybackSelection? = null,
        liveIntent: Long? = null,
    ) {
        if (!targetCommands.isOpen()) return
        if (healthyActiveTarget() != null) return
        _liveStartUndisturbed.value = false
        if (coordinator.playerCleanupPending.value && activeTargetEpoch != null) {
            // A failed stop can leave Media3 non-IDLE, but that source is no longer playable.
            // Keep the target epoch so the serialized retirement retry still owns its fence.
            presentationEpoch.publishIfCurrent(expectedPresentationEpoch) {
                publishAttributedFailure(AppPlaybackState.Failed(reason, targetResult, target = target), liveIntent)
                presentation.publishDiagnostics()
            }
            return
        }
        val epoch = presentationEpoch.beginIfCurrent(expectedPresentationEpoch) ?: return
        presentationEpoch.publishIfCurrent(epoch) {
            presentation.endTargetPresentationLocked(epoch)
            activeTargetEpoch = null
            livePauseController.dropPendingLivePauseLocked()
            _activeTarget.value = null
            frameRate.reset()
            livePauseController.publishLivePause()
            // Rejection has no active target, but its admission still belongs to this recording
            // and server session. Keep that identity so another route cannot inherit its reason.
            _recordingSelection.value = recordingSelection
            _recordingAdmission.value = recordingAdmission
            recordingMarkers.clearRecordingMarkers()
            publishAttributedFailure(AppPlaybackState.Failed(reason, targetResult, target = target), liveIntent)
            presentation.publishDiagnostics()
        }
    }

    private fun publishAttributedFailure(failure: AppPlaybackState.Failed, liveIntent: Long?) {
        publishedLiveFailure = if (failure.target is AppPlaybackTarget.Live && liveIntent != null) {
            // StateFlow retains its current instance when two consecutive failures compare equal.
            val published = (presentation.state.value as? AppPlaybackState.Failed)?.takeIf { it == failure } ?: failure
            published to liveIntent
        } else null
        presentation.publishFailed(failure)
    }

    private fun healthyActiveTarget(): AppPlaybackTarget? = targetCommands.readIfOpen {
        _activeTarget.value.takeIf {
            !coordinator.playerCleanupPending.value &&
            livePlaybackObservation.value != LivePlaybackObservation.Departed && departedEpoch != activeTargetEpoch &&
            activePlayerTargetIsHealthy(
                playerErrorPresent = player.playerError != null,
                playbackState = player.playbackState,
            )
        }
    }

    /**
     * The target a reconnect retune keeps when it fails. The restart ended its stream, so the
     * player's error (or idle player) is expected: the retries keep the target until their
     * budget runs out, whenever that error arrives.
     */
    private fun reconnectingActiveTarget(): AppPlaybackTarget? = targetCommands.readIfOpen {
        _activeTarget.value.takeIf {
            !coordinator.playerCleanupPending.value &&
            livePlaybackObservation.value != LivePlaybackObservation.Departed && departedEpoch != activeTargetEpoch
        }
    }

    /**
     * [heldPause]: the viewer paused this channel before it started. It replaces the startup Play
     * as an ordinary pending live pause: one server pause once the grant and the first picture
     * are there, else it is dropped with its notice and playback starts.
     */
    private suspend fun applyPlayIntentToStartedTarget(
        result: PlaybackTargetResult?,
        playWhenReady: Boolean = true,
        heldPause: Boolean = false,
    ) {
        if (result?.isStarted != true) return
        val target = _activeTarget.value ?: return
        val targetEpoch = activeTargetEpoch ?: return
        cancelKeepTimer()
        _backgroundNotice.value = null
        val action = foregroundPlaybackLifecycle.onTargetStarted(target, targetEpoch, servedIntent.get())
        if (foreground) {
            if (playWhenReady && heldPause) {
                player.pause()
                livePauseController.startPendingLivePauseLocked(
                    targetEpoch, wasPlaying = true, failClosed = false, startupPlay = true,
                )
                val availability = livePauseController.currentLivePauseAvailability()
                if (!livePauseController.awaitsFirstPicture(targetEpoch, availability)) {
                    livePauseController.resolvePendingLivePauseLocked()
                }
            } else if (playWhenReady) audioInterruptions.playWithAudioFocusLocked()
            else {
                player.pause()
                if (target is AppPlaybackTarget.Recording) return
                // A player that failed during installation never reaches READY to resolve a pause.
                if (state.value is AppPlaybackState.Failed) {
                    stopPausedRetune()
                } else if (livePauseController.readyReachedEpoch != targetEpoch) {
                    // The server pause waits for the first picture (and the grant): a hold before
                    // it leaves the viewer on the tuning screen.
                    livePauseController.startPendingLivePauseLocked(targetEpoch, wasPlaying = false, failClosed = true)
                } else if (coordinator.pauseTimeshift() != TimeshiftCommandResult.ACCEPTED ||
                    state.value is AppPlaybackState.Failed
                ) {
                    stopPausedRetune()
                }
            }
            return
        }
        applyForegroundPlaybackAction(action)
    }

    /**
     * A paused kept channel never plays without its server pause: stop with the tuner-loss,
     * interruption or buffer-limit notice, according to the observed reason.
     */
    private suspend fun stopPausedRetune() {
        val notice = currentLiveLossNotice() ?: BackgroundPlaybackNotice.TUNER_LOST
        stopPlayback()
        _backgroundNotice.value = notice
    }

    /**
     * The loss that ends the kept target [epoch]: the current observation's stop, issue or limit, or a
     * stop observed for [epoch] since the keep began. The latter holds even if the server has
     * restarted the stream meanwhile, because the restart discards the kept timeshift.
     */
    private fun keptLiveLoss(epoch: Long?): BackgroundPlaybackNotice? {
        val current = livePlaybackObservation.value.keptLiveLossNotice()
        val observed = observedLiveLoss?.takeIf { it.epoch == epoch }?.notice
        return (if (current == BackgroundPlaybackNotice.LIMIT_EXPIRED) observed ?: current else current ?: observed)
            ?: BackgroundPlaybackNotice.TUNER_LOST.takeIf {
                (livePlaybackObservation.value as? LivePlaybackObservation.Active)
                    ?.timeshiftState == LiveTimeshiftState.Unavailable
            }
    }

    /** The current live target's stop, issue or buffer-limit notice; null without a live target. */
    private fun currentLiveLossNotice(): BackgroundPlaybackNotice? =
        (livePlaybackObservation.value as? LivePlaybackObservation.Active)?.keptLiveLossNotice()

    private fun restoreKeptAudioLocked() {
        if (!ownsKeptAudioDisable) return
        ownsKeptAudioDisable = false
        when {
            livePlaybackObservation.value == LivePlaybackObservation.Departed ||
                player.currentMediaItem?.let { it !== ownedMediaItem } == true ->
                audioInterruptions.withdrawAudioInterruptionLocked(additionalOwnedAudioDisable = true)
            audioInterruptions.interruptionMuted ->
                audioInterruptions.preserveInterruptionMute(additionalOwnedAudioDisable = true)
            else -> {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
                audioTracks.restoreAudioAfterInterruptionLocked()
            }
        }
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private suspend fun releaseBackgroundRecordingLocked() {
        if (backgroundRecordingEpoch == null || backgroundRecordingEpoch != activeTargetEpoch) {
            backgroundRecordingEpoch = activeTargetEpoch
            // Suppress source-retirement callbacks, not the SDK's retained position.
            val released = coordinator.releaseRecordingTarget()
            if (released != RecordingReleaseResult.RELEASED &&
                released != RecordingReleaseResult.PLAYER_UNAVAILABLE
            ) backgroundRecordingEpoch = null
        }
    }

    private suspend fun resumeBackgroundRecordingLocked(play: Boolean) {
        if (state.value == AppPlaybackState.Finished) return
        val target = _activeTarget.value as? AppPlaybackTarget.Recording
        val request = lastRecordingRequest?.takeIf { it.first == target?.recordingId }
        if (foreground && request != null && backgroundRecordingEpoch == activeTargetEpoch) {
            backgroundRecordingPlayWhenReady = play
            playRecordingLocked(request.first, request.second,
                continuesTarget = true, playWhenReady = play, continueReleased = true)
        }
    }

    private suspend fun keepLiveLocked(keep: ForegroundPlaybackAction.KeepLive) {
        // Evidence from before this keep is superseded by the current observation below.
        observedLiveLoss = null
        player.pause()
        ownsKeptAudioDisable = C.TRACK_TYPE_AUDIO !in player.trackSelectionParameters.disabledTrackTypes
        if (ownsKeptAudioDisable) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        }
        val paused = coordinator.pauseTimeshift() == TimeshiftCommandResult.ACCEPTED
        val yielded = paused && coordinator.setLivePriority(LiveSubscriptionPriority.YIELD) == TimeshiftCommandResult.ACCEPTED
        if (targetCommands.isOpen() && activeTargetEpoch == keep.epoch) {
            // A stop, issue or full buffer that arrived before admission releases the keep now.
            val lossNotice = if (livePlaybackObservation.value is LivePlaybackObservation.Active) keptLiveLoss(keep.epoch) else null
            if (!yielded) {
                val notice = observedLiveLoss?.takeIf { it.epoch == keep.epoch }?.notice
                applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(keep.epoch, notice))
            } else if (lossNotice != null) {
                applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(keep.epoch, lossNotice))
            } else {
                keepTimer = scope.launch {
                    delay((keep.deadlineMillis - elapsedRealtime()).coerceAtLeast(0))
                    targetCommands.serialize(onClosed = {}) {
                        applyForegroundPlaybackAction(foregroundPlaybackLifecycle.releaseKept(keep.epoch, BackgroundPlaybackNotice.LIMIT_EXPIRED))
                    }
                }
            }
        }
    }

    private suspend fun resumeKeptLiveLocked(kept: ForegroundPlaybackAction.ResumeKeptLive, livePlayerOwner: Any?) {
        restoreKeptAudioLocked()
        if (activeTargetEpoch == kept.epoch) {
            presentation.beginChannelStart(livePlayerOwner)
            val restored = coordinator.setLivePriority(LiveSubscriptionPriority.NORMAL) == TimeshiftCommandResult.ACCEPTED
            if (targetCommands.isOpen() && activeTargetEpoch == kept.epoch) {
                val resumed = if (restored && kept.resume) audioInterruptions.playWithAudioFocusLocked(resumeTimeshift = true)
                    else TimeshiftCommandResult.ACCEPTED
                // Focus denial retains interruption ownership; it is not a server failure.
                val resumeFailed = resumed != TimeshiftCommandResult.ACCEPTED &&
                    resumed != TimeshiftCommandResult.SHUT_DOWN && audioInterruptions.interruption == null
                if (!restored || resumeFailed) {
                    val channel = (_activeTarget.value as? AppPlaybackTarget.Live)?.channelId
                    // A stop the queued loss check has not handled yet is not a lost tuner.
                    val notice = keptLiveLoss(kept.epoch) ?: BackgroundPlaybackNotice.TUNER_LOST
                    stopPlayback(preserveChannelStart = true)
                    channel?.let { playLive(it, recovering = false, playWhenReady = kept.resume) }
                    if (resumeFailed) _backgroundNotice.value = notice
                } else if (videoPresentation.value.visible) {
                    // A successful kept resume still has its picture; no new target is needed.
                    presentation.endChannelStart()
                } else {
                    presentation.endChannelStartIfAudioPlaying()
                }
            }
        }
    }

    private suspend fun applyForegroundPlaybackAction(
        action: ForegroundPlaybackAction,
        livePlayerOwner: Any? = presentation.livePlayerOwner(),
    ) {
        executeForegroundPlaybackAction(
            action = action,
            stopLive = { stopPlayback() },
            releaseRecording = ::releaseBackgroundRecordingLocked,
            resumeLive = resume@{ channelId ->
                val intent = (action as? ForegroundPlaybackAction.ResumeLive)?.simpleIntent
                fun stillEligible() = intent == null ||
                    intent == playbackRequests.get() && !isPlaybackIntentStopped(intent)
                if (!stillEligible()) return@resume
                // Simple mode keeps trying: coming back to it is a new start with a fresh budget.
                if (intent != null) liveRecovery.resetBackoffLocked()
                else if (refusesUnpresentedRestartLocked(channelId)) return@resume
                if (_activeTarget.value != null) stopPlayback()
                if (!stillEligible()) return@resume
                presentation.beginChannelStart(livePlayerOwner)
                lastLiveChannelId = channelId
                val result = playLive(channelId = channelId, recovering = false,
                    servedGeneration = intent, stillEligible = ::stillEligible)
                if (intent == null) liveRecovery.noteRetuneLocked(result)
            },
            resumeRecording = ::resumeBackgroundRecordingLocked,
            keepLive = ::keepLiveLocked,
            resumeKeptLive = { resumeKeptLiveLocked(it, livePlayerOwner) },
            notice = { _backgroundNotice.value = it },
        )
    }

    // A committed UI choice outlives the options sheet, including while another command holds the lock.
    fun useAutomaticAudio(): Job {
        val continuity = targetContinuity
        val target = _activeTarget.value
        val profile = profileOwner.audioProfileId
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (target != _activeTarget.value || targetInstallationInProgress) return@serialize
                if (continuity != targetContinuity || profile != profileOwner.audioProfileId) return@serialize
                audioTracks.applyAutomaticAudioLocked()
            }
        }
    }

    fun useDefaultSubtitles() = selectSubtitles(null, off = false)

    /** Subtitle choices stay ordered with Default and belong to the target on which they were made. */
    fun selectSubtitles(
        override: androidx.media3.common.TrackSelectionOverride?,
        off: Boolean,
        quickListEpoch: Long? = null,
    ): Job {
        // Full-panel choices outlive their sheet too, but must not follow a queued channel switch.
        val epoch = quickListEpoch ?: activeTargetEpoch
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (epoch == null || epoch != activeTargetEpoch || targetInstallationInProgress) return@serialize
                if (quickListEpoch != null && !isQuickListTargetCurrent(quickListEpoch)) return@serialize
                subtitleTracks.selectLocked(override, off)
            }
        }
    }

    /** Installed and presented target, including same-channel retunes; never pending/stale tracks. */
    fun isQuickListTargetCurrent(epoch: Long): Boolean =
        targetCommands.isOpen() && !targetInstallationInProgress && activeTargetEpoch == epoch &&
            state.value.presented

    fun selectAudio(
        override: androidx.media3.common.TrackSelectionOverride?,
        quickListEpoch: Long? = null,
    ): Job {
        val epoch = quickListEpoch ?: activeTargetEpoch
        return scope.launch {
            targetCommands.serialize(onClosed = {}) {
                if (epoch == null || epoch != activeTargetEpoch || targetInstallationInProgress) return@serialize
                if (quickListEpoch != null && !isQuickListTargetCurrent(quickListEpoch)) return@serialize
                audioTracks.selectAudioLocked(override, enableAudio = quickListEpoch == null)
            }
        }
    }

    private fun publishResolvedRecoveryPlayerState(
        fence: LiveRecoveryFence,
        result: PlaybackTargetResult?,
    ) {
        if (reconnectRecoveryEpoch == fence.targetEpoch) {
            if (reconnectRetuneFailed(result)) {
                // A fresh identity, so this resolving attempt cannot claim the next one.
                dispatchLiveRecovery(fence.reason, origin = fence.copy())
                return
            }
            // An attempt that did not run (a Pause owes it again) keeps the target retrying.
            if (result != null) {
                reconnectRecoveryEpoch = null
            } else if (player.playerError != null && !targetInstallationInProgress) {
                // The ended stream's error, held back while the attempt was pending, shows until
                // a retry runs again.
                publishPlayerError()
                return
            }
        }
        if (coordinator.playerCleanupPending.value) return
        if (shouldRepublishPlayerStateAfterRecovery(
                result = result,
                fence = fence,
                activeTarget = _activeTarget.value,
                activeTargetEpoch = activeTargetEpoch,
                observation = session.observation.value,
                healthyActiveTarget = healthyActiveTarget(),
            )
        ) {
            presentation.publishPlayerState(recoveryResolved = true)
        }
    }

    private fun publishPlayerError() {
        targetCommands.runIfOpen { publishPlayerErrorFromPlayer() }
    }

    private fun publishPlayerErrorFromPlayer() {
        val error = player.playerError ?: return
        if (holdOrRecoverPlayerError(error)) return
        // A failed target never completes a pause pressed before its grant. A paused kept-channel
        // retune still has to fail closed, so its pending pause resolves (and stops) serialized.
        val failClosedPauseEpoch = livePauseController.onPlayerErrorUnderAccessLock()
        // The ended stream's error, arriving while a reconnect retry backs off: the retries present
        // the target as recovering until it plays again or their budget runs out. A pause that
        // fails closed still needs the failure.
        val epoch = activeTargetEpoch
        val reconnectRetryPending = epoch != null && reconnectRecoveryEpoch == epoch &&
            failClosedPauseEpoch == null && liveRecovery.attemptPendingFor(epoch)
        if (!reconnectRetryPending) {
            if (healthyActiveTarget() == null) _liveStartUndisturbed.value = false
            publishAttributedFailure(
                AppPlaybackState.Failed(
                    reason = if (_activeTarget.value is AppPlaybackTarget.Recording) {
                        AppPlaybackFailureReason.RECORDING_READ_FAILED
                    } else {
                        AppPlaybackFailureReason.OTHER
                    },
                    playerErrorCode = error.errorCodeName,
                    playerErrorNumber = error.errorCode,
                    playerErrorClassification = classifyPlaybackError(error),
                    subscriptionIssue = lastSubscriptionIssue(),
                    deviceFault = isDevicePlaybackFault(error),
                    target = _activeTarget.value,
                ),
                servedIntent.get(),
            )
        }
        livePauseController.publishLivePause()
        presentation.publishDiagnosticsUnderAccessLock()
        if (failClosedPauseEpoch != null) livePauseController.launchPendingLivePauseResolution(failClosedPauseEpoch)
    }

    private fun holdOrRecoverPlayerError(error: PlaybackException): Boolean {
        val held = tunnelingRecoveryError.value
        return when {
            error === held || holdInterruptedTunnelingError(error) -> true
            // The retry can report its own error while the old claim is still held.
            held?.let(::isStartupDecoderError) == true -> targetContinuity == decoderRetrySpentContinuity
            else -> held == null && isStartupDecoderError(error) && recoverLiveStartupDecoder(error)
        }
    }

    private fun holdInterruptedTunnelingError(error: PlaybackException): Boolean {
        val interrupted = liveRecovery.interruptedRecovery
        val held = interrupted != null && interrupted.reason == null && interrupted.targetEpoch == activeTargetEpoch
        if (held) presentation.publishPlayerState(recoveryResolved = true, heldRecoveryError = error)
        return held
    }

    private fun canFallbackFrom(error: PlaybackException): Boolean =
        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED &&
            player.trackSelectionParameters.tunnelingRequested && tunnelingRecoveryError.value == null &&
            _activeTarget.value != null && activeTargetEpoch != null &&
            session.observation.value.currentSession != null && ownedMediaItem != null &&
            !targetInstallationInProgress && !coordinator.playerCleanupPending.value

    private fun tunnelingRecoveryMatches(
        target: AppPlaybackTarget, epoch: Long, currentSession: CurrentSessionObservation,
        item: MediaItem, intent: Long,
    ): Boolean = targetCommands.isOpen() && !targetInstallationInProgress &&
        !coordinator.playerCleanupPending.value && _activeTarget.value == target &&
        activeTargetEpoch == epoch && departedEpoch != epoch &&
        session.observation.value.currentSession === currentSession &&
        playbackRequests.get() == intent && !isPlaybackIntentStopped(intent) &&
        player.currentMediaItem === item

    private fun recoverRefusedTunneling(error: PlaybackException) {
        if (!canFallbackFrom(error)) return
        recoverPlayerStartup(error)
    }

    private fun isStartupDecoderError(error: PlaybackException): Boolean =
        (error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED) &&
            error is ExoPlaybackException && error.type == ExoPlaybackException.TYPE_RENDERER &&
            error.rendererIndex in 0 until player.rendererCount &&
            player.getRendererType(error.rendererIndex) == C.TRACK_TYPE_VIDEO

    private fun recoverLiveStartupDecoder(error: PlaybackException): Boolean {
        val epoch = activeTargetEpoch
        val selection = activeLiveSelection
        val item = ownedMediaItem
        if (epoch == null || selection == null || item == null) return false
        val unused = decoderRetrySpentContinuity != targetContinuity &&
            !presentation.hasStartedPicture(epoch) && !recoveryPlaybackBlocked(epoch)
        val intent = servedIntent.get()
        val target = AppPlaybackTarget.Live(selection.channelId)
        val fence = LiveRecoveryFence(null, selection, epoch, intent)
        return if (unused && tunnelingRecoveryMatches(target, epoch, selection.currentSession, item, intent) &&
            liveRecoveryFenceMatches(fence)
        ) {
            decoderRetrySpentContinuity = targetContinuity
            recoverPlayerStartup(error, decoderFence = fence)
            true
        } else false
    }

    private fun recoverPlayerStartup(error: PlaybackException, decoderFence: LiveRecoveryFence? = null) {
        val target = checkNotNull(_activeTarget.value)
        val epoch = checkNotNull(activeTargetEpoch)
        val currentSession = checkNotNull(session.observation.value.currentSession)
        val item = checkNotNull(ownedMediaItem)
        val intent = if (target is AppPlaybackTarget.Live) servedIntent.get() else playbackRequests.get()
        val playWhenReady = player.playWhenReady
        val allowPaused = !playWhenReady
        val arrival = decoderRetryTransportGeneration.get()
        val decoderContinuity = targetContinuity.takeIf { decoderFence != null }
        fun canRecover() = tunnelingRecoveryMatches(target, epoch, currentSession, item, intent) &&
            player.playWhenReady == playWhenReady && !recoveryPlaybackBlocked(epoch, allowPaused)
        val selection = activeLiveSelection
        tunnelingRecoveryError.value = error
        if (decoderFence == null) audioTracks.noteTunnelingRefused()
        presentation.publishDiagnostics()
        if (target is AppPlaybackTarget.Recording) noteRecordingInterruptionLocked()
        if (!recoveryPlaybackBlocked(epoch, allowPaused)) presentation.publishStarting()
        scope.launch {
            try {
                targetCommands.serialize(onClosed = {}, countsAsArrival = decoderFence == null) {
                    if (!canRecover()) return@serialize
                    if (decoderFence != null) {
                        if (!decoderRetryOvertaken(arrival, intent, currentSession) && player.playerError === error) {
                            // Media3 resets failed renderers before it reports a fatal decoder error.
                            retryLiveRecoveryLocked(decoderFence, decoderRetryArrival = arrival)
                        }
                    } else if (tunnelingFallbackActive.value) {
                        retryWithoutTunnelingLocked(target, epoch, intent, selection, playWhenReady, ::canRecover)
                    }
                }
            } finally {
                tunnelingRecoveryError.value = null
                targetCommands.runIfOpen { publishStartupRecoveryResult(error, target, epoch, decoderContinuity) }
            }
        }
    }

    private fun publishStartupRecoveryResult(
        error: PlaybackException, target: AppPlaybackTarget, epoch: Long, decoderContinuity: Long?,
    ) {
        val currentError = player.playerError ?: return
        if (_activeTarget.value != target) return
        if (currentError === error && activeTargetEpoch == epoch) {
            publishPlayerErrorFromPlayer()
        } else if (decoderContinuity != null && targetContinuity == decoderContinuity &&
            player.currentMediaItem === ownedMediaItem
        ) {
            // The retry can fail during its install; 5001 still gets the existing fallback.
            recoverRefusedTunneling(currentError)
            publishPlayerErrorFromPlayer()
        }
    }

    private suspend fun retryWithoutTunnelingLocked(
        target: AppPlaybackTarget, epoch: Long, intent: Long,
        selection: LivePlaybackSelection?, playWhenReady: Boolean, canInstall: () -> Boolean,
    ) {
        when (target) {
            is AppPlaybackTarget.Live -> {
                val liveSelection = selection ?: return
                retryLiveRecoveryLocked(LiveRecoveryFence(
                    null, liveSelection, epoch, intent,
                ), playWhenReady = playWhenReady)
            }
            is AppPlaybackTarget.Recording -> {
                val request = lastRecordingRequest?.takeIf { it.first == target.recordingId } ?: return
                playRecordingLocked(
                    target.recordingId, request.second, recoverAt = recordingRecovery,
                    continuesTarget = true, playWhenReady = playWhenReady, installAllowed = canInstall,
                )
            }
        }
    }

    /** Reports a server skip to the start-up buffer; a cancelled or failed request counts as not accepted. */
    private inline fun <T> serverSkip(accepted: (T) -> Boolean, request: () -> T): T {
        startupBuffer?.timeshiftSeeking()
        var started = false
        try {
            return request().also { started = accepted(it) }
        } finally {
            startupBuffer?.timeshiftSeekFinished(accepted = started)
        }
    }
}

/** Where a recording target stood when recovery (Retry, route restoration) replaced it. */
internal data class RecordingRecoveryPosition(
    val recordingId: DvrEntryId,
    val positionMs: Long,
    val offerOwner: CurrentSessionObservation? = null,
)

/**
 * Why a kept live target should be released, or null while it can stay kept. A server stop
 * without an issue is only an interruption; one with an issue, or no target, lost the tuner.
 */
private fun LivePlaybackObservation.keptLiveLossNotice(): BackgroundPlaybackNotice? = when {
    this !is LivePlaybackObservation.Active || subscriptionIssue != null -> BackgroundPlaybackNotice.TUNER_LOST
    serverStopped -> BackgroundPlaybackNotice.INTERRUPTED
    (timeshiftState as? LiveTimeshiftState.Available)?.bufferFull == true -> BackgroundPlaybackNotice.LIMIT_EXPIRED
    else -> null
}

/** A server stop or issue observed for the live target [epoch]. */
private class ObservedLiveLoss(val epoch: Long, val notice: BackgroundPlaybackNotice)

/** A seek skipped on the server unless it never ran or the server refused it. */
private fun at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult.startedServerSkip(): Boolean =
    this is at.bernhardberger.tvheadend.sdk.media3.TimeshiftContentSeekResult.Completed &&
        seekCommand.disposition != TimeshiftCommandDisposition.NOT_ACCEPTED
