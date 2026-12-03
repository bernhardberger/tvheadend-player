package at.bernhardberger.tvhplayer.ui.player
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key

import at.bernhardberger.tvhplayer.core.GlanceBadgeKind
import at.bernhardberger.tvhplayer.ui.components.PlaybackOptionsOverlayFrame
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession

import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import androidx.compose.ui.platform.testTag
import at.bernhardberger.tvhplayer.core.playerStateCell
import at.bernhardberger.tvhplayer.core.recordingArtwork
import at.bernhardberger.tvhplayer.core.recordingBarEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.MediaPlaybackAction
import at.bernhardberger.tvhplayer.core.PlaybackRetryCommand
import at.bernhardberger.tvhplayer.core.PlayerBackAction
import at.bernhardberger.tvhplayer.core.PlayerBackKeyCycle
import at.bernhardberger.tvhplayer.core.playerBackHoldAllowed
import at.bernhardberger.tvhplayer.core.PlayerAutoHideContext
import at.bernhardberger.tvhplayer.core.PlayerForegroundContext
import at.bernhardberger.tvhplayer.core.PlayerForegroundLayer
import at.bernhardberger.tvhplayer.core.PlayerSurface
import at.bernhardberger.tvhplayer.core.PlayerKeyAction
import at.bernhardberger.tvhplayer.core.PlayerKeyContext
import at.bernhardberger.tvhplayer.core.playerKeyAction
import at.bernhardberger.tvhplayer.core.playerKeyActionStartsOpeningCycle
import at.bernhardberger.tvhplayer.core.playbackSeekStepMs
import at.bernhardberger.tvhplayer.core.mediaPlaybackAction
import at.bernhardberger.tvhplayer.core.playerBackAction
import at.bernhardberger.tvhplayer.core.playerControlsAutoHideEligible
import at.bernhardberger.tvhplayer.core.playerForegroundLayer
import at.bernhardberger.tvhplayer.core.recordingRetryCommand
import at.bernhardberger.tvhplayer.core.RecordingMarkKind
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.recordingPlayNextBoundaries
import at.bernhardberger.tvhplayer.core.recordingPlayNextOffer
import at.bernhardberger.tvhplayer.core.recordingPlayNextTrigger
import at.bernhardberger.tvhplayer.core.recordingProgramMarks
import at.bernhardberger.tvhplayer.core.recordingPlayerAlert
import at.bernhardberger.tvhplayer.core.recordingFailureDetail
import at.bernhardberger.tvhplayer.playback.AppPlaybackFailureReason
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.currentRecordingPlaybackSelection
import at.bernhardberger.tvhplayer.playback.RecordingPlayNextPress
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.components.TvRecoveryOverlay
import at.bernhardberger.tvhplayer.ui.components.rememberPlaybackIntent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private const val RECORDING_LONG_SEEK_MS = 10 * 60_000L
private const val RECORDING_CONTROLS_AUTO_HIDE_MS = 5_000L

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvheadendApi::class)
@Composable
fun RecordingPlayerScreen(
    recordingId: DvrEntryId,
    playbackStart: RecordingPlaybackStart = RecordingPlaybackStart.RESUME,
    tvheadendSession: TvheadendSession = koinInject(),
    session: AppPlaybackRuntime = koinInject(),
    targetAspect: TargetAspect,
    connectionState: ConnectionState,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    onOpenConnectionSettings: (() -> Unit)? = {},
    onShowGuide: (at.bernhardberger.tvheadend.sdk.core.ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit = { _, _ -> },
    statsStore: at.bernhardberger.tvhplayer.di.PlayerStatsStore = koinInject(),
    playerSettingsStore: PlayerSettingsStore = koinInject(),
    playNextPending: Boolean = false,
    onPlayNext: (RecordingPlayNextPress, () -> Unit) -> Unit = { _, _ -> },
    viewingPolicy: at.bernhardberger.tvhplayer.settings.ViewingPolicy = at.bernhardberger.tvhplayer.settings.ViewingPolicy(),
) {
    val simpleMode = viewingPolicy.simpleMode
    val playerSettings by playerSettingsStore.playerSettings.collectAsStateWithLifecycle(PlayerSettings())
    val playerClose = rememberPlayerClose(onClose)
    // First, before the route restore: a user stop since the last intent closes the screen.
    val screenEntry = rememberPlayerEntry({ session.enterPlayerScreen(recordingId = recordingId) }, playerClose)
    val connectionAvailable = connectionState is ConnectionState.Connected
    val scope = rememberCoroutineScope()
    val mutations = remember(tvheadendSession.dvrRepository) {
        at.bernhardberger.tvhplayer.ui.screens.DvrMutationActions(tvheadendSession.dvrRepository)
    }
    val notices: at.bernhardberger.tvhplayer.notices.NoticeCenter = koinInject()
    val playbackState by session.state.collectAsStateWithLifecycle()
    val activeTarget by session.activeTarget.collectAsStateWithLifecycle()
    val videoPresentation by session.videoPresentation.collectAsStateWithLifecycle()
    val recordingSelection by session.recordingSelection.collectAsStateWithLifecycle()
    val recordingAdmission by session.recordingAdmission.collectAsStateWithLifecycle()
    val recordingFailure by session.recordingPlaybackFailure.collectAsStateWithLifecycle()
    val recordingMarks by session.recordingMarks.collectAsStateWithLifecycle()
    val adBreakOption = rememberRecordingAdBreakOption(recordingId, recordingMarks, koinInject())
    val markerRevision by session.recordingMarkerRevision.collectAsStateWithLifecycle()
    val skipPrompt by session.recordingSkipPrompt.collectAsStateWithLifecycle()
    val controlsSkip by session.recordingControlsSkip.collectAsStateWithLifecycle()
    val observation by tvheadendSession.observation.collectAsStateWithLifecycle()
    val currentSession = observation.currentSession
    val routeSelection = currentRecordingPlaybackSelection(observation, recordingId)
    if (screenEntry != null && routeSelection != null) {
        RecordingPlaybackRouteRestorationEffect(
            recordingId = recordingId,
            playbackStart = playbackStart,
            generationAuthority = routeSelection.currentSession,
            restorePlayback = {
                session.restoreRecordingRoute(routeSelection, playbackStart)
            },
        )
    }
    val diagnostics by session.diagnostics.collectAsStateWithLifecycle()
    val rejectedSelectionExpired = activeTarget == null &&
        recordingSelection?.recordingId == recordingId &&
        recordingSelection?.currentSession !== currentSession && when (recordingAdmission) {
            RecordingPlaybackAdmission.GrowingDeferred,
            RecordingPlaybackAdmission.ObservationExpired,
            RecordingPlaybackAdmission.TargetUnavailable -> true
            else -> false
        }
    val retainedSelection = recordingSelection?.takeIf { it.recordingId == recordingId && !rejectedSelectionExpired }
    var targetObservation by remember(recordingId, retainedSelection?.currentSession) {
        mutableStateOf(
            observation.takeIf {
                retainedSelection != null &&
                    it.currentSession === retainedSelection.currentSession
            }
        )
    }
    LaunchedEffect(observation, retainedSelection) {
        if (
            targetObservation == null &&
            retainedSelection != null &&
            observation.currentSession === retainedSelection.currentSession
        ) {
            targetObservation = observation
        }
    }
    val entry = targetObservation?.dvrEntry(recordingId)
    // A rejection is scoped to its server session; only an installed target keeps its snapshot.
    val admission = if (rejectedSelectionExpired) RecordingPlaybackAdmission.ObservationExpired
        else recordingAdmission.takeIf { retainedSelection != null }
    val playbackAvailable = entry != null && when (admission) {
        is RecordingPlaybackAdmission.Completed,
        is RecordingPlaybackAdmission.Growing -> true
        RecordingPlaybackAdmission.GrowingDeferred,
        RecordingPlaybackAdmission.ObservationExpired,
        RecordingPlaybackAdmission.TargetUnavailable,
        null -> false
    }
    val growing = admission is RecordingPlaybackAdmission.Growing &&
        currentRecordingIsGrowing(observation, retainedSelection)
    val recordingResolved = entry != null ||
        admission != null ||
        playbackState is AppPlaybackState.Failed
    val recordingResolving = !recordingResolved && connectionAvailable
    val initialConnectionFailure = !recordingResolved && !connectionAvailable
    val player = remember { session.player }
    val playWhenReady by rememberPlaybackIntent(player)
    val timelineState = androidx.compose.runtime.key(recordingId, retainedSelection?.currentSession) {
        rememberRecordingTimelinePresentationState(
            player = player,
            session = session,
            playbackAvailable = playbackAvailable,
            growing = growing,
        )
    }
    val positionMs = timelineState.positionMs
    val durationMs = timelineState.durationMs
    val displayDurationMs = timelineState.displayDurationMs
    // The marks of the recording this screen plays, while it can be sought by them.
    val canSeekMarks = timelineState.canSeek && retainedSelection != null && retainedSelection.currentSession === currentSession
    val fileOrigin = retainedSelection?.let { session.recordingBroadcastTime(it, 0L) }
    val markEntry = if (canSeekMarks) observation.dvrEntry(recordingId) else null
    val programMarks = remember(markEntry, durationMs, fileOrigin) {
        markEntry?.let {
            recordingProgramMarks(it, durationMs, fileOrigin)
        }.orEmpty()
    }
    val marks = remember(recordingMarks, programMarks, canSeekMarks) {
        if (!canSeekMarks) emptyList()
        else if (programMarks.isEmpty()) recordingMarks else recordingMarks + programMarks
    }
    val markStops = remember(marks, durationMs) { at.bernhardberger.tvhplayer.core.recordingMarkStops(marks, durationMs) }
    val markers = remember(markStops) { markStops.map { it.positionMs } }
    val markerNavigation = remember { RecordingMarkerNavigation() }
    LaunchedEffect(markerRevision, recordingId, currentSession) { markerNavigation.dismiss() }
    fun seekMarker(targetMs: Long) {
        timelineState.cancelPendingSeek()
        session.seekRecordingMarker(targetMs, markerNavigation.ownerRevision, programMarks)
    }
    val nowSec = timelineState.nowEpochSec
    val isPlaying = timelineState.isPlaying
    val playNextPolicy = session.recordingPlayNextPolicy(retainedSelection)
    var playNextWithdrawn by remember(playNextPolicy) { mutableStateOf(false) }
    val playNextTrigger = recordingPlayNextTrigger(durationMs, growing)
    val playNextEligible = playbackAvailable && playbackState != AppPlaybackState.Finished &&
        retainedSelection?.currentSession === currentSession && !playNextWithdrawn
    var playNextPrompt by remember(playNextPolicy, playNextTrigger, playNextEligible) {
        mutableStateOf<RecordingEndOffer.Recording?>(null)
    }
    LaunchedEffect(playNextPolicy, playNextTrigger, playNextEligible, durationMs, timelineState, retainedSelection) {
        if (!playNextEligible) return@LaunchedEffect
        if (playNextTrigger == null || playNextPolicy == null || retainedSelection == null) {
            return@LaunchedEffect
        }
        // DVR refreshes and sampled positions are collected here, not read by the screen.
        tvheadendSession.observation.collectLatest { observed ->
            if (observed.currentSession !== retainedSelection.currentSession) {
                playNextPrompt = null
                return@collectLatest
            }
            val boundaries by lazy { recordingPlayNextBoundaries(observed, observed.dvrEntry(recordingId)) }
            snapshotFlow {
                val position = timelineState.playbackPositionMs
                if (!playNextPolicy.offersAt(playNextTrigger, durationMs, position)) null
                else session.recordingBroadcastTime(retainedSelection, position).let { at ->
                    // Keep equality separate from the two adjacent buckets (file start/stop).
                    val bucket = at?.let { boundaries.binarySearch(it) }
                    bucket to at
                }
            }.distinctUntilChangedBy { it?.let { sample -> true to sample.first } }
                .collect { sample ->
                    playNextPrompt = sample?.let {
                        recordingPlayNextOffer(observed, recordingId, it.second, session.recordingOffersNow())
                    }?.takeUnless { it.entry.id == playNextPolicy.rejectedEntry }
                }
        }
    }
    fun playNextNow() {
        if (playNextPending) return
        val selection = retainedSelection
        val shown = playNextPrompt
        if (selection == null || shown == null) return
        session.captureRecordingPlayNextPress(selection, shown)?.let { press ->
            onPlayNext(press) { playNextWithdrawn = true }
        }
    }
    val lastPlayedStore: LastPlayedChannelStore = koinInject()
    val playingRecording by rememberUpdatedState(isPlaying && activeTarget == AppPlaybackTarget.Recording(recordingId))
    LaunchedEffect(retainedSelection, lastPlayedStore) {
        val selection = retainedSelection ?: return@LaunchedEffect
        // Await actual playback, not a route opening or an unsuccessful target install. Once
        // per recording session: pause, buffering and recomposition must not rewrite recency.
        snapshotFlow { playingRecording }.first { it }
        val connection = session.recordingTargetUserConnection(selection) ?: return@LaunchedEffect
        lastPlayedStore.pushRecentRecordingId(connection, recordingId)
    }
    val rootFocus = remember { FocusRequester() }
    val infoFocus = remember { FocusRequester() }
    // The recording player has no layers of its own; a quick list before any focus returns to pause.
    val layers = rememberPlayerLayerState(RECORDING_CONTROLS_AUTO_HIDE_MS, initialFocusedControl = "player-pause")
    val chrome = layers.chrome
    var focusedControl by remember { mutableStateOf<String?>(null) }
    val aspectRatio = targetAspect.mode
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, chrome) {
        val observer = LifecycleEventObserver { _, event ->
            // A Banner never outlives the stop, nor does its timer.
            if (event == Lifecycle.Event.ON_STOP) {
                if (timelineState.scrubSpeed != 0) timelineState.cancelPendingSeek()
                chrome.hideBanner()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val selectedStatsLevel by statsStore.level.collectAsStateWithLifecycle()
    val statsLevel = if (simpleMode) at.bernhardberger.tvhplayer.di.PlayerStatsLevel.OFF else selectedStatsLevel
    PlayerDiagnosticsEffect(session, statsLevel.enabled)

    fun stopAndClose() {
        scope.launch {
            stopPlaybackAndClose(
                stopPlayback = session::stop,
                closePlayer = playerClose::close,
            )
        }
    }
    CloseOnSessionStop(session.sessionStops, playerClose)

    fun togglePlayPause() {
        if (player.playWhenReady) {
            session.pause()
        } else {
            session.play()
        }
    }

    fun pausePlayback() {
        session.pause()
    }

    fun seekBy(deltaMs: Long) {
        timelineState.queueSeek(deltaMs)
    }

    fun commitScrub() {
        timelineState.commitPendingSeek()
        session.play()
    }

    LaunchedEffect(timelineState, timelineState.scrubSpeed) {
        val speed = timelineState.scrubSpeed
        if (speed == 0) return@LaunchedEffect
        var previous = withFrameNanos { it }
        var remainder = 0L
        while (timelineState.scrubSpeed == speed) {
            val frame = withFrameNanos { it }
            if (timelineState.scrubSpeed != speed) return@LaunchedEffect
            val scaled = (frame - previous) * speed + remainder
            val delta = scaled / 1_000_000L
            remainder = scaled % 1_000_000L
            previous = frame
            val target = timelineState.pendingTargetMs
            if (target == null) {
                timelineState.stopScrub()
                return@LaunchedEffect
            }
            val end = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
            if (speed > 0 && end == null) {
                timelineState.cancelPendingSeek()
                return@LaunchedEffect
            }
            val next = (target + delta).coerceAtLeast(1_000L).let { if (end != null) it.coerceAtMost(end) else it }
            timelineState.queueSeek(next - target, automatic = true)
            if (!player.isCurrentMediaItemSeekable) {
                timelineState.cancelPendingSeek()
                return@LaunchedEffect
            }
            val reachedStart = speed < 0 && next <= 1_000L
            val reachedEnd = speed > 0 && end != null && next >= end
            if (reachedStart || reachedEnd) {
                commitScrub()
                return@LaunchedEffect
            }
        }
    }
    var scrubKeyHeld by remember { mutableStateOf(false) }
    var scrubKeyCode by remember { mutableStateOf<Int?>(null) }

    fun applyKeyAction(
        action: PlayerKeyAction,
        keyCode: Int,
        repeatCount: Int = 0,
    ): Boolean = when (action) {
        PlayerKeyAction.PASS_THROUGH,
        PlayerKeyAction.OPEN_CHANNELS -> false
        PlayerKeyAction.CONSUME,
        PlayerKeyAction.SCHEDULE_PROGRAMME,
        PlayerKeyAction.OPEN_RECORDING_INFO,
        PlayerKeyAction.SCRUB_BACK,
        PlayerKeyAction.SCRUB_FORWARD -> true // Dedicated key cycles are handled before the down-only overlay dispatch.
        PlayerKeyAction.COMMIT_SCRUB -> {
            layers.beginOpeningKeyCycle(keyCode)
            commitScrub()
            true
        }
        PlayerKeyAction.REVEAL_CONTROLS -> {
            if (timelineState.seekPending) {
                timelineState.commitPendingSeek()
            }
            skipPrompt?.let(session::dismissRecordingSkipPrompt)
            layers.restoreInfoFocus = false
            chrome.showControls()
            true
        }
        PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE -> {
            togglePlayPause()
            // Pausing shows the Banner, not the controls, so Left/Right keep stepping.
            chrome.peekBanner()
            true
        }
        PlayerKeyAction.PEEK_BANNER -> {
            chrome.peekBanner()
            true
        }
        PlayerKeyAction.HIDE_CONTROLS -> {
            chrome.hideControls()
            true
        }
        PlayerKeyAction.CLOSE_PLAYER,
        PlayerKeyAction.DISMISS_OVERLAY_ONLY -> {
            playerClose.close()
            true
        }
        PlayerKeyAction.OPEN_INFO -> {
            layers.openInfo()
            true
        }
        // The options keys reach the layers before any other key action.
        PlayerKeyAction.OPEN_OPTIONS -> false
        PlayerKeyAction.SEEK_BACK -> {
            seekBy(playbackSeekStepMs(-1, repeatCount))
            // A quick step on the hidden player shows its preview in the Banner.
            chrome.peekBanner()
            true
        }
        PlayerKeyAction.SEEK_FORWARD -> {
            seekBy(playbackSeekStepMs(1, repeatCount))
            chrome.peekBanner()
            true
        }
    }

    fun recordingKeyContext() = PlayerKeyContext(
        surface = PlayerSurface.RECORDING,
        controlsVisible = chrome.controlsVisible,
        seekbarFocused = chrome.controlsVisible && focusedControl == "player-seekbar",
        timeshiftAvailable = false,
        scrubbing = timelineState.scrubSpeed != 0,
    )

    fun recordingKeyAction(keyCode: Int): PlayerKeyAction = playerKeyAction(recordingKeyContext(), keyCode)

    val autoHideEligible = playerControlsAutoHideEligible(
        PlayerAutoHideContext(
            controlsVisible = chrome.controlsVisible,
            playbackProgressing = isPlaying,
            playbackStable = playbackAvailable &&
                playbackState is AppPlaybackState.Playing,
            seekPending = timelineState.seekPending,
            modalVisible = layers.optionsPage != null || layers.infoOpen || markerNavigation.open,
            recoveryVisible = playbackState is AppPlaybackState.Recovering,
            actionableErrorVisible = initialConnectionFailure ||
                (recordingResolved &&
                    (!playbackAvailable ||
                        playbackState is AppPlaybackState.Failed)),
        )
    )
    SideEffect {
        chrome.updateAutoHideEligibility(autoHideEligible)
    }

    val trackFactsAvailable = playbackAvailable && activeTarget == AppPlaybackTarget.Recording(recordingId) &&
        retainedSelection != null && retainedSelection.currentSession === currentSession
    val trackGlance = rememberTrackGlance(player, rememberPlayerTracks(player), available = trackFactsAvailable)
    val bannerFramePresented = at.bernhardberger.tvhplayer.core.bannerFramePresented(
        tuneConfirmed = trackFactsAvailable,
        videoFrameVisible = videoPresentation.visible,
        playing = playbackState is AppPlaybackState.Playing,
        audioOnly = trackGlance.audioOnly,
    )
    val busyTarget = AppPlaybackTarget.Recording(recordingId)
    val busyKey = Triple(busyTarget, currentSession, videoPresentation.epoch)
    var recordingPresented by remember(busyKey) { mutableStateOf(false) }
    LaunchedEffect(busyKey, bannerFramePresented) {
        if (bannerFramePresented) recordingPresented = true
    }
    var bannerSkipBottomInset by remember { mutableIntStateOf(0) }
    var bannerSkipTextReserve by remember(skipPrompt?.mark?.kind, playNextPrompt?.entry?.id) { mutableStateOf(0.dp) }
    fun showAdSkip() = recordingSkipPromptShown(
        offered = skipPrompt != null && playbackAvailable,
        playing = isPlaying, canSeek = timelineState.canSeek, presented = bannerFramePresented,
    )
    fun offerPlayNext() = skipPrompt == null && !playNextPending && playNextPrompt != null &&
        playbackAvailable && timelineState.canSeek && bannerFramePresented
    fun currentPlayerForegroundContext() =
        PlayerForegroundContext(
            confirmationVisible = false,
            infoVisible = layers.infoOpen && entry != null && playbackAvailable,
            optionsPage = layers.optionsPage,
            optionsQuickList = layers.optionsQuickList && layers.optionsPage != null,
            numberEntryVisible = false,
            channelDrawerVisible = false,
            recoveryVisible = playbackState is AppPlaybackState.Recovering,
            terminalErrorVisible = initialConnectionFailure ||
                (recordingResolved &&
                    (!playbackAvailable ||
                        playbackState is AppPlaybackState.Failed)),
            seekPreviewPhase = timelineState.seekPreviewPhase(chrome.controlsVisible),
            controlsVisible = chrome.controlsVisible && playbackAvailable,
            skipPromptOffered = showAdSkip() || offerPlayNext(),
        )
    val foregroundContext = currentPlayerForegroundContext()
    val seekPreviewPhase = foregroundContext.seekPreviewPhase
    val foregroundLayer = playerForegroundLayer(foregroundContext)
    val showSkip = showAdSkip() && foregroundLayer == PlayerForegroundLayer.SKIP_PROMPT
    // Keep Play next focused through ordinary Left/Right feedback. The seek Banner still
    // shows the step, and the ad-skip prompt keeps its existing foreground priority.
    val showPlayNext = offerPlayNext() &&
        when (foregroundLayer) {
            PlayerForegroundLayer.SKIP_PROMPT, PlayerForegroundLayer.PENDING_SEEK_PREVIEW,
            PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW -> true
            else -> false
        }
    // What the chrome draws. A quick step's preview plays inside the Banner and holds it up even
    // after its timer ran out; the Banner is drawn only with playback available.
    fun chromeMode(layer: PlayerForegroundLayer): PlayerChromeMode {
        val bannerStep = layer == PlayerForegroundLayer.PENDING_SEEK_PREVIEW ||
            layer == PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW
        return playerChromeMode(
            controls = layer == PlayerForegroundLayer.CONTROLS,
            banner = bannerStep || (chrome.bannerVisible &&
                (layer == PlayerForegroundLayer.NONE || layer == PlayerForegroundLayer.SKIP_PROMPT)),
            stepPreview = bannerStep,
        )
    }
    val recordedLengthMs = durationMs.takeIf { it != C.TIME_UNSET && it > 0L }
    val chromeState = playerStateCell(paused = !playWhenReady)
    val busyBlocked = foregroundContext.recoveryVisible || foregroundContext.terminalErrorVisible
    val startingEligible = tuningStatusEligible(
        playbackState, playWhenReady, activeTarget, busyTarget,
        playbackAvailable && retainedSelection != null && retainedSelection.currentSession === currentSession,
        busyBlocked, recordingPresented || bannerFramePresented,
    )
    val startingVisible by rememberBusyVisible(
        busyKey, !recordingResolving && startingEligible, PlayerBusyStatus.RECORDING_STARTING,
    )
    val resumingVisible = startingVisible && videoPresentation.resumesReleasedRecording
    // Startup owns feedback until a frame; later seeks use the ordinary buffering ring.
    val bufferingEligible = bufferingStatusEligible(
        playbackState, playWhenReady, activeTarget, busyTarget,
        playbackAvailable && retainedSelection != null && retainedSelection.currentSession === currentSession,
        foregroundBlocked = recordingResolving || startingEligible || busyBlocked,
    )
    val bufferingVisible by rememberBusyVisible(busyKey, bufferingEligible, PlayerBusyStatus.BUFFERING)
    val busyStatus = when {
        startingVisible -> PlayerBusyStatus.RECORDING_STARTING
        bufferingVisible -> PlayerBusyStatus.BUFFERING
        else -> null
    }
    SideEffect {
        chrome.onBannerFramePresented(bannerFramePresented)
        chrome.holdBanner(!playWhenReady)
    }
    LaunchedEffect(foregroundLayer) {
        if (foregroundLayer != PlayerForegroundLayer.CONTROLS) markerNavigation.dismiss()
    }
    val failureReason = (playbackState as? AppPlaybackState.Failed)?.reason
    val retryTargetAvailable =
        initialConnectionFailure ||
            (playbackAvailable && retainedSelection != null &&
                failureReason == AppPlaybackFailureReason.RECORDING_READ_FAILED)
    val retryCommand = recordingRetryCommand(
        connectionState = connectionState,
        retryTargetAvailable = retryTargetAvailable,
    )

    fun dispatchRecoveryRetry() {
        when (retryCommand) {
            PlaybackRetryCommand.RECONNECT -> onReconnect()
            PlaybackRetryCommand.RESUME_RECORDING -> scope.launch { session.retryRecording() }
            PlaybackRetryCommand.RETRY_LIVE,
            PlaybackRetryCommand.NONE -> Unit
        }
    }

    // Info always closes into the controls, focused on its button.
    fun closeInfo() {
        layers.closeInfo(controls = true)
    }

    val handlePlaybackBack: () -> Unit = handle@{
        if (markerNavigation.open) {
            markerNavigation.dismiss()
            chrome.onUserInteraction()
            return@handle
        }
        val action = if (showPlayNext) PlayerBackAction.DISMISS_SKIP_PROMPT else playerBackAction(
            surface = PlayerSurface.RECORDING,
            context = currentPlayerForegroundContext().copy(skipPromptOffered = showSkip),
            // Back hides a Banner only when one is drawn: not while the recording still loads.
            bannerVisible = playbackAvailable && chrome.bannerVisible,
        )
        // The recording player has no confirmation, schedule, number entry or channel drawer.
        if (!layers.applyBackAction(action)) when (action) {
            PlayerBackAction.CLOSE_INFO -> closeInfo()
            PlayerBackAction.CLOSE_PLAYER -> playerClose.close()
            PlayerBackAction.CANCEL_PENDING_SEEK -> timelineState.cancelPendingSeek()
            PlayerBackAction.DISMISS_SEEK_FEEDBACK ->
                timelineState.dismissDispatchedFeedback()
            PlayerBackAction.DISMISS_SKIP_PROMPT -> {
                if (showPlayNext) {
                    playNextPolicy?.dismiss()
                    playNextWithdrawn = true
                } else if (showSkip) skipPrompt?.let(session::dismissRecordingSkipPrompt)
            }
            else -> Unit
        }
    }

    PlayerRootFocusEffect(if (showPlayNext) PlayerForegroundLayer.SKIP_PROMPT else foregroundLayer, rootFocus)


    PlayerBackHandler(handlePlaybackBack)
    val backCycle = remember { PlayerBackKeyCycle() }
    val activityKeyCycleOwner = at.bernhardberger.tvhplayer.ui.startup.LocalMainStartupKeyCycleOwner.current
    val playerModals = remember { mutableStateListOf<PlayerModalBackOwner>() }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    CompositionLocalProvider(LocalPlayerModalRegistry provides playerModals) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) layers.onKeyDown()
                if (backCycle.intercept(event,
                        holdAllowed = !simpleMode && playerBackHoldAllowed(foregroundLayer) &&
                            !markerNavigation.open && playerModals.isEmpty(),
                        onBack = {
                            if (playerModals.isNotEmpty() || layers.infoOpen) backDispatcher?.onBackPressed() else handlePlaybackBack()
                        }, stopAndClose = ::stopAndClose,
                        activityKeyCycleOwner = activityKeyCycleOwner,
                        backOwner = playerModals.lastOrNull() ?: if (markerNavigation.open)
                            Triple(markerNavigation, markerNavigation.ownerRevision, markerNavigation.restoration)
                            else foregroundLayer to layers.optionsPage)) return@onPreviewKeyEvent true
                val keyCode = event.nativeKeyEvent.keyCode
                if (keyCode == AndroidKeyEvent.KEYCODE_MEDIA_RECORD) return@onPreviewKeyEvent true
                if (simpleMode && keyCode == AndroidKeyEvent.KEYCODE_MEDIA_STOP) return@onPreviewKeyEvent true
                // Only a fresh OK belongs to the prompt; the opening key still completes its cycle.
                if ((foregroundLayer == PlayerForegroundLayer.SKIP_PROMPT || showPlayNext) &&
                    event.key in RecordingSkipActivationKeys
                ) {
                    return@onPreviewKeyEvent layers.consumesRevealingKey(event)
                }
                if (markerNavigation.handle(event, markers, ::seekMarker)) {
                    chrome.onUserInteraction()
                    return@onPreviewKeyEvent true
                }
                if (layers.consumesRevealingKey(event)) return@onPreviewKeyEvent true
                if (layers.infoOpen) {
                    return@onPreviewKeyEvent when (event.key) {
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> false
                        else -> true
                    }
                }
                if (handlePlayerStopKeyWithoutTarget(
                        event = event,
                        hasActiveTarget = session.activeTarget.value != null,
                        beginKeyCycle = layers::beginOpeningKeyCycle,
                        stopAndClose = ::stopAndClose,
                    )
                ) {
                    return@onPreviewKeyEvent true
                }
                // A focused Compose target swallows the Back cycle on the TV before the
                // BackHandler can fire, so Back is decided here. Menu, audio-track and captions
                // keys reach the options from any layer; a recording's quick list is always there.
                val scrubContext = recordingKeyContext().copy(
                    optionsOpen = layers.optionsPage != null,
                    infoOpen = layers.infoOpen,
                    confirmationOpen = playerModals.isNotEmpty() || markerNavigation.open,
                )
                val scrubRequested = playerKeyAction(scrubContext, keyCode) in
                    listOf(PlayerKeyAction.SCRUB_BACK, PlayerKeyAction.SCRUB_FORWARD)
                val playbackBlocked = foregroundLayer == PlayerForegroundLayer.RECOVERY ||
                    foregroundLayer == PlayerForegroundLayer.TERMINAL_ERROR
                val mediaSeekKey = keyCode in
                    listOf(AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, AndroidKeyEvent.KEYCODE_MEDIA_REWIND)
                if (scrubRequested && !playbackBlocked && mediaSeekKey) {
                    val direction = if (keyCode == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 1 else -1
                    if (event.type == KeyEventType.KeyDown) {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            scrubKeyCode = keyCode
                            scrubKeyHeld = false
                        } else if (scrubKeyCode == keyCode) {
                            scrubKeyHeld = true
                            seekBy(playbackSeekStepMs(direction, event.nativeKeyEvent.repeatCount))
                            chrome.peekBanner()
                        }
                    } else if (event.type == KeyEventType.KeyUp && scrubKeyCode == keyCode) {
                        scrubKeyCode = null
                        if (!scrubKeyHeld && !event.nativeKeyEvent.isCanceled) {
                            timelineState.startScrub(direction)
                            chrome.peekBanner()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                layers.handleOverlayKey(
                    event = event,
                    keyContext = recordingKeyContext(),
                    foregroundLayer = foregroundLayer,
                    quickListAvailable = true,
                    onBack = handlePlaybackBack,
                    onOptionsOpened = { if (timelineState.seekPending) timelineState.commitPendingSeek() },
                )?.let { return@onPreviewKeyEvent it }

                val mediaAction = mediaPlaybackAction(
                    keyCode = keyCode,
                    playKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PLAY,
                    pauseKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PAUSE,
                    toggleKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                )
                if (mediaAction != MediaPlaybackAction.NONE) {
                    layers.beginOpeningKeyCycle(keyCode)
                    if (timelineState.scrubSpeed != 0) {
                        commitScrub()
                        return@onPreviewKeyEvent true
                    }
                    if (!chrome.controlsVisible) {
                        togglePlayPause()
                        chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    when (mediaAction) {
                        MediaPlaybackAction.PLAY -> session.play()
                        MediaPlaybackAction.PAUSE -> pausePlayback()
                        MediaPlaybackAction.TOGGLE -> togglePlayPause()
                        MediaPlaybackAction.NONE -> Unit
                    }
                    chrome.showControls()
                    return@onPreviewKeyEvent true
                }

                val keyAction = recordingKeyAction(keyCode)
                if (playerKeyActionStartsOpeningCycle(keyAction)) {
                    layers.beginOpeningKeyCycle(keyCode)
                }
                applyKeyAction(
                    action = keyAction,
                    keyCode = keyCode,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                )
            }
            .focusRequester(rootFocus)
            .playerRootSemantics(stringResource(R.string.player_recording_surface))
            .focusable(),
    ) {
        // Keep the passive wake scrim below the chrome so it does not dim the focused control.
        if (resumingVisible) {
            TvRecoveryOverlay(
                visible = true,
                message = stringResource(R.string.main_startup_message_resuming_playback),
                opaque = false,
            )
        }
        val chromePanelOpen = layers.optionsPage != null || layers.infoOpen
        // Passive diagnostics remain below every foreground layer, including recovery.
        PlaybackStatsVisibility(
            visible = statsLevel.enabled && foregroundLayer != PlayerForegroundLayer.RECOVERY &&
                foregroundLayer != PlayerForegroundLayer.TERMINAL_ERROR,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin, top = 100.dp),
        ) {
            PlaybackStatsOverlay(
                diagnostics = diagnostics,
                aspectRatio = aspectRatio,
                frameRate = session.frameRate,
                // While the lower chrome is drawn the debug level draws the stream path card only.
                level = presentedStatsLevel(statsLevel,
                    playbackAvailable && chromeMode(foregroundLayer) != PlayerChromeMode.HIDDEN && !chromePanelOpen),
                accessible = foregroundLayer == PlayerForegroundLayer.NONE,
                targetKey = activeTarget,
                raster = trackGlance.badges.firstOrNull { it.kind == GlanceBadgeKind.RASTER }?.value,
            )
        }
        if (playbackAvailable) {
            val entry = requireNotNull(entry)
            val channel = entry.channelId?.let { targetObservation?.channel(it) }
            // The same availability as the options sheet's quick lists the buttons open.
            val trackButtons = rememberPlayerTrackButtons(
                player, available = activeTarget == AppPlaybackTarget.Recording(recordingId))
            // The chrome shows its pictures with the session of the recording it plays.
            ProvideArtworkSession(retainedSelection?.currentSession, targetObservation) { PlayerChrome(
                mode = chromeMode(foregroundLayer),
                onBannerSkipBottomInset = { bannerSkipBottomInset = it },
                bannerSkipTextReserve = bannerSkipTextReserve,
                content = PlayerChromeContent(
                    clockSec = wallClockMinute(nowSec),
                    info = recordingInfoBarData(entry, channel?.number, nowSec, timelineState.playbackPositionMs,
                        recordedLengthMs, growing),
                    state = chromeState,
                    badges = trackGlance.badges,
                    picon = channel?.icon,
                    artwork = recordingArtwork(entry),
                    channelId = entry.channelId,
                    withoutChannel = channel == null,
                ),
                timeline = PlayerChromeTimeline.Recording(
                    positionMs = timelineState.playbackPositionMs,
                    durationMs = recordedLengthMs,
                    displayDurationMs = displayDurationMs.takeIf { it != C.TIME_UNSET && it > 0L },
                    growing = growing,
                    canSeek = timelineState.canSeek,
                    targetMs = timelineState.pendingTargetMs,
                    originMs = timelineState.pendingOriginMs,
                    stepSettled = timelineState.seekDispatched,
                    stepId = timelineState.stepId,
                    scrubSpeed = timelineState.scrubSpeed,
                    marks = marks,
                    markStops = markStops,
                    markerRevision = markerRevision,
                    motionKey = recordingId,
                ),
                actions = PlayerChromeActions(
                    active = chrome.controlsVisible && layers.optionsPage == null,
                    paused = !playWhenReady,
                    restoreFocus = when {
                        layers.restoreControl != null -> layers.restoreControl
                        layers.restoreInfoFocus -> "player-info"
                        layers.restoreOptionsFocus -> "player-settings"
                        else -> null
                    },
                    tracks = trackButtons,
                    showStop = !simpleMode,
                    skip = controlsSkip?.takeIf { playbackAvailable && canSeekMarks }?.let { action ->
                        PlayerSkipAction(
                            identity = action,
                            label = stringResource(if (action.mark.kind == RecordingMarkKind.PROGRAM_START)
                                R.string.skip_to_program_start else R.string.skip_ad_break),
                            onClick = {
                                if (session.skipRecordingAdBreak(action, fromControls = true)) {
                                    timelineState.cancelPendingSeek()
                                }
                            },
                        )
                    },
                ),
                entry = chrome.controlsEntry,
                panelOpen = chromePanelOpen,
                modifier = Modifier.align(Alignment.BottomCenter),
                onTogglePause = ::togglePlayPause,
                onSeek = ::seekBy,
                onStop = ::stopAndClose,
                onInfo = layers::openInfo,
                onOptions = layers::openOptions,
                onAudioList = {
                    // Unlike the live player, the Audio button forgets a pending return to the gear.
                    layers.restoreOptionsFocus = false
                    layers.showAudioPicker()
                },
                onInteraction = chrome::onUserInteraction,
                onCommitSeek = timelineState::commitPendingSeek,
                onActionFocused = layers::onActionFocused,
                onControlFocused = { focusedControl = it },
                onFocusRestored = layers::onFocusRestored,
                markerNavigation = markerNavigation,
                onSeekMarker = ::seekMarker,
            ) }

            if (foregroundLayer == PlayerForegroundLayer.INFO) {
                RecordingPlayerDetails(entry, requireNotNull(targetObservation), observation,
                    { tvheadendSession.observation.value }, nowSec, mutations, notices, scope,
                    onShowGuide = onShowGuide,
                    viewingPolicy = viewingPolicy,
                    onPlayRecording = { selection, start ->
                        closeInfo()
                        scope.launch { session.playRecording(selection, start) }
                    }, onClose = ::closeInfo)
            }

            val nearEndPill = playNextPrompt?.takeIf { showPlayNext }
            val pillLabel = nearEndPill?.let { recordingPlayNextLabel(it) }
            skipPrompt?.takeIf {
                chromeMode(foregroundLayer).isBanner &&
                    (it.mark.kind != RecordingMarkKind.PROGRAM_START || playerSettings.offerProgramStart)
            }?.let { offer ->
                RecordingSkipReserve(offer, Modifier.padding(end = TvGridHorizontalMargin)) {
                    bannerSkipTextReserve = it
                }
            }
            if (pillLabel != null && chromeMode(foregroundLayer).isBanner) {
                RecordingPlayNextReserve(pillLabel) { bannerSkipTextReserve = it }
            }
            RecordingSkipPrompt(
                prompt = skipPrompt,
                shown = showSkip,
                bannerShown = chrome.bannerVisible,
                bannerSkipBottomInset = { bannerSkipBottomInset },
                onSkip = { if (session.skipRecordingAdBreak(it)) timelineState.cancelPendingSeek() },
                onTimeout = session::dismissRecordingSkipPrompt,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = TvGridHorizontalMargin, bottom = TvGridVerticalMargin),
            )
            RecordingPlayNextPrompt(
                offer = playNextPrompt,
                shown = showPlayNext,
                currentTitle = entry?.title.orEmpty(),
                remainingMs = { durationMs - timelineState.playbackPositionMs },
                bannerShown = chromeMode(foregroundLayer).isBanner,
                bannerSkipBottomInset = { bannerSkipBottomInset },
                onPlay = ::playNextNow,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(end = TvGridHorizontalMargin, bottom = TvGridVerticalMargin),
            )

        }
        if (!busyBlocked && !resumingVisible) {
            PlayerBusyIndicator(busyStatus, Modifier.align(Alignment.Center))
        }
        PlayerHiddenStatusChip(
            state = hiddenChipState(
                chromeState, hidden = (foregroundLayer == PlayerForegroundLayer.NONE ||
                    foregroundLayer == PlayerForegroundLayer.SKIP_PROMPT) && !chrome.bannerVisible,
                available = playbackAvailable,
            ),
            end = recordingBarEnd(timelineState.playbackPositionMs, recordedLengthMs, growing),
            modifier = Modifier.align(Alignment.BottomStart).padding(playerHiddenChipPadding()),
        )
        TvRecoveryOverlay(
            visible = recordingResolving && !busyBlocked,
            message = stringResource(R.string.recording_loading),
            opaque = false,
        )
        LivePlayerAlertOverlay(
            visible = foregroundLayer == PlayerForegroundLayer.RECOVERY ||
                foregroundLayer == PlayerForegroundLayer.TERMINAL_ERROR,
            alert = recordingPlayerAlert(
                connectionState, initialConnectionFailure, playbackState, entry, admission, retryCommand,
                recordingFailure,
            ),
            onRetry = { dispatchRecoveryRetry() },
            // Connection settings leaves through Close, so nothing of this screen starts meanwhile.
            onConnectionSettings = onOpenConnectionSettings?.takeUnless { simpleMode }?.let { openSettings ->
                { playerClose.close(); openSettings() }
            },
            onClose = playerClose::close,
            deviceFaultDetail = playbackState.recordingFailureDetail(recordingFailure),
            statsFailure = (playbackState as? AppPlaybackState.Failed).takeIf { statsLevel.enabled },
        )
        PlayerPanelVisibility(
            value = layers.optionsPage?.let { it to layers.optionsQuickList },
            closesAtOnce = { (_, quick) -> quick },
        ) { (page, _) ->
            val audioAutomatic by session.audioAutomatic.collectAsStateWithLifecycle()
            val subtitlesDefault by session.subtitlesDefault.collectAsStateWithLifecycle()
            PlaybackOptionsSheet(
                page = page,
                player = player,
                audioAutomatic = audioAutomatic,
                onAutomaticAudio = { session.useAutomaticAudio() },
                subtitlesDefault = subtitlesDefault,
                onDefaultSubtitles = { session.useDefaultSubtitles() },
                onSubtitleSelection = { override, off, epoch -> session.selectSubtitles(override, off, epoch) },
                subtitleLanguage = playerSettings.subtitleLanguage,
                tracksResolving =
                    playbackState is AppPlaybackState.Starting ||
                        playbackState is AppPlaybackState.Recovering,
                aspectRatio = aspectRatio,
                statsLevel = statsLevel,
                onPageChange = layers::showOptionsPage,
                quickList = layers.quickList.takeIf { layers.optionsQuickList },
                onQuickListClose = layers::closeQuickList,
                quickListTargetEpoch = videoPresentation.epoch,
                quickListAvailable = playbackAvailable && activeTarget == AppPlaybackTarget.Recording(recordingId),
                isQuickListTargetCurrent = session::isQuickListTargetCurrent,
                onAudioSelection = { override, epoch -> session.selectAudio(override, epoch) },
                recording = true,
                adBreaks = adBreakOption.takeIf { !simpleMode || it.marked },
                simpleMode = simpleMode,
                onAspectRatioChange = targetAspect.select,
                onStatsLevelChange = statsStore::setLevel,
            )
        }
    }
    }
}

@Composable
internal fun RecordingPlaybackRouteRestorationEffect(
    recordingId: DvrEntryId,
    playbackStart: RecordingPlaybackStart,
    generationAuthority: CurrentSessionObservation,
    restorePlayback: suspend () -> Unit,
) {
    val latestRestorePlayback by rememberUpdatedState(restorePlayback)
    LaunchedEffect(recordingId, playbackStart, generationAuthority) {
        latestRestorePlayback()
    }
}

private fun Player.togglePlayPause() {
    if (isPlaying) pause() else play()
}
