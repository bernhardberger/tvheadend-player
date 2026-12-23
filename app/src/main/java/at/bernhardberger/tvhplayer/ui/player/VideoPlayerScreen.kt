package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.settings.ViewingPolicy
import at.bernhardberger.tvhplayer.ui.screens.postRecordUnavailable

import at.bernhardberger.tvhplayer.ui.screens.currentDvrConfigurations

import at.bernhardberger.tvhplayer.ui.BrowseMotionPolicy

import at.bernhardberger.tvhplayer.ui.components.channelPlaybackIndicator
import at.bernhardberger.tvhplayer.ui.components.channelTitleText
import at.bernhardberger.tvhplayer.ui.components.rememberPlaybackIntent
import at.bernhardberger.tvhplayer.ui.components.rule

import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionIssue
import at.bernhardberger.tvheadend.sdk.core.EpgEvent as EpgEventEntry
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvhplayer.core.GlanceBadgeKind
import at.bernhardberger.tvhplayer.core.recordingIsRunning
import at.bernhardberger.tvhplayer.core.programmeArtwork
import at.bernhardberger.tvhplayer.core.deviceFaultDetail
import at.bernhardberger.tvhplayer.core.livePauseUnavailable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.tv.material3.Button
import androidx.tv.material3.OutlinedButton
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.MainStartupMessageKind
import at.bernhardberger.tvhplayer.core.MainStartupPresentation
import at.bernhardberger.tvhplayer.core.MainStartupPlaybackOutcome
import at.bernhardberger.tvhplayer.core.mainStartupPlaybackOutcome
import at.bernhardberger.tvhplayer.core.ChannelNavigation
import at.bernhardberger.tvhplayer.core.ChannelNumberEntryReadiness
import at.bernhardberger.tvhplayer.profiling.profileTrace
import at.bernhardberger.tvhplayer.core.visibleChannelNumber
import at.bernhardberger.tvhplayer.core.activeRecordingChannelIds
import at.bernhardberger.tvhplayer.core.runningRecordingForEvent
import at.bernhardberger.tvhplayer.core.ChannelKeyAction
import at.bernhardberger.tvhplayer.core.ChannelPickAction
import at.bernhardberger.tvhplayer.core.browsingFocusChannelId
import at.bernhardberger.tvhplayer.core.MediaPlaybackAction
import at.bernhardberger.tvhplayer.core.PlaybackStatusPresentation
import at.bernhardberger.tvhplayer.core.PlaybackRetryCommand
import at.bernhardberger.tvhplayer.core.PlayerBackAction
import at.bernhardberger.tvhplayer.core.PlayerBackKeyCycle
import at.bernhardberger.tvhplayer.core.playerBackHoldAllowed
import at.bernhardberger.tvhplayer.ui.components.ConfirmationChoice
import at.bernhardberger.tvhplayer.ui.components.ConfirmationDialog
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.core.PlayerAutoHideContext
import at.bernhardberger.tvhplayer.core.PlayerForegroundLayer
import at.bernhardberger.tvhplayer.core.PlayerForegroundContext
import at.bernhardberger.tvhplayer.core.channelPickAction
import at.bernhardberger.tvhplayer.core.mediaPlaybackAction
import at.bernhardberger.tvhplayer.core.liveInterrupted
import at.bernhardberger.tvhplayer.core.liveChannelCondition
import at.bernhardberger.tvhplayer.core.AppErrorCondition
import at.bernhardberger.tvhplayer.core.liveRetryRequestFailure
import at.bernhardberger.tvhplayer.core.livePlayerAlert
import at.bernhardberger.tvhplayer.core.playbackStatusPresentation
import at.bernhardberger.tvhplayer.core.playbackChannelKeyAction
import at.bernhardberger.tvhplayer.core.playerControlsAutoHideEligible
import at.bernhardberger.tvhplayer.core.playerBackAction
import at.bernhardberger.tvhplayer.core.playerChromeLayer
import at.bernhardberger.tvhplayer.core.playerForegroundLayer
import at.bernhardberger.tvhplayer.core.PlayerKeyAction
import at.bernhardberger.tvhplayer.core.PlayerKeyContext
import at.bernhardberger.tvhplayer.core.LiveMediaKeyAction
import at.bernhardberger.tvhplayer.core.liveMediaKeyAction
import at.bernhardberger.tvhplayer.playback.LivePauseAvailability
import at.bernhardberger.tvhplayer.playback.LivePauseState
import at.bernhardberger.tvhplayer.core.livePlayWhenReady
import at.bernhardberger.tvhplayer.core.PlayerStateCell
import at.bernhardberger.tvhplayer.core.PlayerSurface
import at.bernhardberger.tvhplayer.core.playerKeyAction
import at.bernhardberger.tvhplayer.core.playerKeyActionStartsOpeningCycle
import at.bernhardberger.tvhplayer.core.programmeRecordingTarget
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.core.ProgrammeAction
import at.bernhardberger.tvhplayer.core.programmeDetailsActions
import at.bernhardberger.tvhplayer.core.chooseDvrConfig
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.SessionState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import at.bernhardberger.tvhplayer.core.livePauseAccepted
import at.bernhardberger.tvhplayer.core.playbackSeekStepMs
import at.bernhardberger.tvheadend.sdk.media3.PlaybackTargetResult
import at.bernhardberger.tvheadend.sdk.media3.LivePlaybackObservation
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandDisposition
import at.bernhardberger.tvheadend.sdk.media3.TimeshiftCommandResult
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.RetainedMetadataAuthority
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.core.dvrSnapshotAuthority
import at.bernhardberger.tvheadend.sdk.core.dvrSnapshotForDisplay
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.AppTimeshiftState
import at.bernhardberger.tvhplayer.playback.LivePlaybackSelection
import at.bernhardberger.tvhplayer.playback.currentLivePlaybackSelection
import at.bernhardberger.tvhplayer.playback.resolveLivePlaybackSelection
import at.bernhardberger.tvhplayer.playback.toAppPresentation
import at.bernhardberger.tvhplayer.core.projectedTimeshiftState
import at.bernhardberger.tvhplayer.core.recordingWasRemoved
import at.bernhardberger.tvhplayer.core.liveBarEnd
import at.bernhardberger.tvhplayer.core.playerStateCell
import at.bernhardberger.tvhplayer.core.timeshiftPositionPresentation
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.LivePlayerAlert
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.PauseUnavailableReason
import at.bernhardberger.tvhplayer.ui.screens.postDvrFailure
import at.bernhardberger.tvhplayer.ui.screens.nextRecordingForEvent
import at.bernhardberger.tvhplayer.ui.screens.DvrMutationAction
import at.bernhardberger.tvhplayer.ui.screens.DvrMutationActions
import at.bernhardberger.tvhplayer.ui.screens.currentDvrMutation
import at.bernhardberger.tvhplayer.ui.screens.launchMutation
import at.bernhardberger.tvhplayer.ui.screens.guide.ConfirmProgrammeActionDialog
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.ui.screens.settings.activeProfile
import at.bernhardberger.tvhplayer.ui.screens.settings.accountName
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.VideoPlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

// An outgoing player can remain composed during the root's route transition.
internal val LocalSessionChannelStepAllowed = androidx.compose.runtime.compositionLocalOf { true }

private const val CHANNEL_NUMBER_TIMEOUT_MS = 1_500L
private const val COMPLETE_CHANNEL_NUMBER_TIMEOUT_MS = 250L
/** How long "No channel" stays readable after an entry that names no channel. */
private const val NO_CHANNEL_HOLD_MS = 2_000L

/**
 * The quiet time after a held channel key's last repeat before its series tunes the channel
 * reached. Every tune opens and releases a server subscription, so a tuner per press would cost
 * more than it shows.
 */
internal const val CHANNEL_ZAP_SETTLE_MS = 350L

/**
 * A channel key pressed within this time of the series' last press (the first press counts as the
 * series' at-once tune) belongs to the series: it moves the selection only, and the series tunes
 * once it has been quiet this long after a tapped press.
 */
internal const val CHANNEL_ZAP_SERIES_MS = 650L

/** From the first digit, how long an entry waits for its channel to become playable. */
internal const val CHANNEL_NUMBER_READY_BOUND_MS = 5_000L

private const val NO_DIRECT_LIVE_TOKEN = -1L

/**
 * Paces channel keys so a series tunes at most its first and its last channel: a press after a
 * quiet [seriesMs] tunes at once; a later press of the series, and every key repeat, only settles
 * ([seriesMs] after a tapped press, [settleMs] after a repeat), each superseding the one before.
 */
internal class ChannelZapPacer(
    private val settleMs: Long = CHANNEL_ZAP_SETTLE_MS,
    private val seriesMs: Long = CHANNEL_ZAP_SERIES_MS,
) {
    private var lastPressMs: Long? = null

    /** The settle delay for a press at [nowMs]; 0 tunes at once. A [repeat] never tunes at once. */
    fun settleDelayMs(nowMs: Long, repeat: Boolean = false): Long {
        val previous = lastPressMs
        lastPressMs = nowMs
        return when {
            repeat -> settleMs
            previous != null && nowMs - previous in 0 until seriesMs -> seriesMs
            else -> 0L
        }
    }
}

/**
 * Supersedes [pending] and schedules a tune: at once (before returning) for a [settleMs] of 0,
 * after it otherwise; `null` only supersedes. Returns the settling job, `null` when none.
 */
internal fun CoroutineScope.scheduleChannelZap(
    pending: Job?,
    settleMs: Long?,
    start: (settled: Boolean) -> Unit,
): Job? {
    pending?.cancel()
    if (settleMs == null) return null
    if (settleMs <= 0L) {
        start(false)
        return null
    }
    return launch {
        delay(settleMs)
        start(true)
    }
}

/**
 * Commits a typed channel number [entryDelayMs] after its last digit with the readiness
 * current then. An entry not yet playable (list not loaded, session not current) stays
 * pending until it is, at most [readyBoundMs] from the digit, then commits NOT_READY.
 */
internal suspend fun commitChannelNumberEntry(
    entryDelayMs: Long,
    readiness: Flow<ChannelNumberEntryReadiness>,
    readyBoundMs: Long = CHANNEL_NUMBER_READY_BOUND_MS,
    commit: suspend (atTimer: ChannelNumberEntryReadiness, settled: ChannelNumberEntryReadiness) -> Unit,
) {
    delay(entryDelayMs)
    val atTimer = readiness.first()
    val settled = if (atTimer != ChannelNumberEntryReadiness.NOT_READY) {
        atTimer
    } else {
        withTimeoutOrNull((readyBoundMs - entryDelayMs).coerceAtLeast(0L)) {
            readiness.first { it != ChannelNumberEntryReadiness.NOT_READY }
        } ?: ChannelNumberEntryReadiness.NOT_READY
    }
    commit(atTimer, settled)
}

/** Stamps a digit or CH key's down for the zap trace and returns its uptime. */
private fun profileZapKey(event: AndroidKeyEvent): Long {
    profileTrace("P49:zap:key:${event.keyCode}:repeat:${event.repeatCount}:time:${event.eventTime}") { }
    return event.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
}

internal data class TimeshiftCommandCompletion(
    val feedback: String?,
    val applyFeedback: Boolean,
    val rollbackPlayWhenReady: Boolean?,
)

internal fun timeshiftCommandCompletion(
    commandToken: Long,
    currentToken: Long,
    feedbackToken: Long = commandToken,
    currentFeedbackToken: Long = currentToken,
    result: TimeshiftCommandResult?,
    unavailableText: String,
    rollbackPlayWhenReady: Boolean?,
    interruptionOwned: Boolean = false,
): TimeshiftCommandCompletion? {
    if (commandToken != currentToken) return null
    val rejected = result?.disposition == TimeshiftCommandDisposition.NOT_ACCEPTED
    return TimeshiftCommandCompletion(
        feedback = unavailableText.takeIf { rejected },
        applyFeedback = feedbackToken == currentFeedbackToken,
        rollbackPlayWhenReady = rollbackPlayWhenReady.takeIf { rejected && !interruptionOwned },
    )
}

internal fun dispatchTimeshiftPlaybackAction(
    action: MediaPlaybackAction,
    playWhenReady: Boolean,
    dispatch: (resume: Boolean, rollbackPlayWhenReady: Boolean?) -> Unit,
) {
    val resolved = if (action == MediaPlaybackAction.TOGGLE) {
        if (playWhenReady) MediaPlaybackAction.PAUSE else MediaPlaybackAction.PLAY
    } else action
    when (resolved) {
        MediaPlaybackAction.PLAY -> dispatch(true, false)
        MediaPlaybackAction.PAUSE -> dispatch(false, null)
        else -> Unit
    }
}

/**
 * Live Pause availability for the viewer's channel. The runtime state describes its installed target,
 * except while the viewer's latest channel change is pending: then it describes that channel, whose
 * Pause the runtime holds. A requested channel the runtime does not track yet offers nothing.
 */
internal fun liveTransportAvailability(state: LivePauseState, installedIsRequested: Boolean): LivePauseAvailability =
    state.availability.takeIf { state.selectionPending || installedIsRequested } ?: LivePauseAvailability.NONE

internal suspend fun stopPlaybackAndClose(
    stopPlayback: suspend () -> Unit,
    closePlayer: () -> Unit,
) {
    stopPlayback()
    closePlayer()
}

internal suspend fun startInitialLivePlayback(
    startPlayback: suspend () -> PlaybackTargetResult?,
    isCurrent: () -> Boolean,
    onRejected: suspend () -> Unit,
    onResolved: (PlaybackTargetResult?) -> Unit,
    withdrawn: () -> Boolean = { false },
) {
    val result = startPlayback()
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    if (!isCurrent()) return
    // The viewer's Stop came after this selection: nothing started and nothing failed.
    if (result?.isStarted != true && withdrawn()) return
    if (result?.isStarted != true) onRejected()
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    if (isCurrent()) onResolved(result)
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
@Composable
fun VideoPlayerScreen(
    videoPlayerViewModel: VideoPlayerViewModel = koinViewModel(),
    selection: ChannelSelectionStore = koinInject(),
    lastPlayedChannelStore: LastPlayedChannelStore = koinInject(),
    targetAspect: TargetAspect,
    channelsVm: ChannelsViewModel,
    session: TvheadendSession = koinInject(),
    channelId: ChannelId,
    channelName: String,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    playbackRuntime: at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime = koinInject(),
    contentAllowed: Boolean = true,
    startupTarget: at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget? = null,
    freshStart: Boolean = false,
    startupChannelStartAtMillis: Long? = null,
    onStartupOutcome: (at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget, at.bernhardberger.tvhplayer.core.MainStartupPlaybackOutcome) -> Boolean = { _, _ -> false },
    notices: NoticeCenter = koinInject(),
    uiSettingsStore: at.bernhardberger.tvhplayer.settings.UiSettingsStore = koinInject(),
    onOpenConnectionSettings: (() -> Unit)? = {},
    onShowGuide: (ChannelId, EpgEventEntry?) -> Unit = { _, _ -> },
    onPlayRecording: ((at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection) -> Unit)? = null,
    connectionUiState: at.bernhardberger.tvhplayer.core.ConnectionUiState? = null,
    statsStore: at.bernhardberger.tvhplayer.di.PlayerStatsStore = koinInject(),
    viewingPolicy: ViewingPolicy = ViewingPolicy(),
    returningFromGuide: Boolean = false,
    onGuideReturnConsumed: () -> Unit = {},
    returningToRecording: at.bernhardberger.tvheadend.sdk.core.DvrEntryId? = null,
    onRecordingReturnConsumed: () -> Unit = {},
    onPlayFromRecordings: (suspend (ChannelId, at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection,
        at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart, () -> Unit) -> Boolean)? = null,
    onLeaveSimpleMode: () -> Unit = {},
    scheduleEntryRequestId: Long? = null,
    onScheduleEntryConsumed: () -> Unit = {},
    onSimpleReconnect: suspend (() -> Boolean) -> Unit = { onReconnect() },
) {
    val simpleMode = viewingPolicy.simpleMode
    val pauseAndRewind by rememberUpdatedState(viewingPolicy.pauseAndRewind)
    val scope = rememberCoroutineScope()
    val statsLevel = statsStore.level.collectAsStateWithLifecycle().value.takeUnless { simpleMode }
        ?: at.bernhardberger.tvhplayer.di.PlayerStatsLevel.OFF
    val layerState = rememberLivePlayerLayerState()
    val livePlayerOwner = remember { Any() }
    val playerClose = rememberPlayerClose {
        playbackRuntime.onLivePlayerClosed(livePlayerOwner)
        onClose()
    }
    // First, before any playback effect: a user stop since the last intent closes the screen.
    val screenEntry = rememberPlayerEntry({
        playbackRuntime.enterPlayerScreen(livePlayerOwner, appInitiated = startupTarget != null,
            returningFromLiveGuide = channelId.takeIf { returningFromGuide })
    }, playerClose)
    val requestState = remember { LivePlayerRequestState(startupTarget, screenEntry) }
    DisposableEffect(playbackRuntime) {
        onDispose { playbackRuntime.onLivePlayerClosed(livePlayerOwner) }
    }
    val stopAndClose: () -> Unit = {
        scope.launch {
            stopPlaybackAndClose(
                stopPlayback = videoPlayerViewModel::stop,
                closePlayer = playerClose::close,
            )
        }
    }
    CloseOnSessionStop(playbackRuntime.sessionStops, playerClose)

    val runtimeState = rememberLivePlayerRuntimeState(videoPlayerViewModel, playbackRuntime)
    val channelScope by channelsVm.scope.collectAsStateWithLifecycle()
    // One source: the rows come from the scope whose observation their saved logos use.
    val channels by remember(channelsVm) {
        derivedStateOf(structuralEqualityPolicy()) { channelScope.scope.visibleChannels }
    }
    val channelScopeTitle by remember(channelsVm) {
        derivedStateOf(structuralEqualityPolicy()) {
            channelScope.scope.let { scope -> scope.tags.firstOrNull { it.id == scope.activeTagId } }
                ?.name?.takeIf { it.isNotBlank() }
        }
    }
    @Composable
    fun channelsTitle() = channelScopeTitle ?: stringResource(R.string.all_channels)
    val observationState = videoPlayerViewModel.observation.collectAsStateWithLifecycle()
    val observation by observationState
    val currentSession = remember(observationState) {
        derivedStateOf(referentialEqualityPolicy()) { observation.currentSession }
    }.value
    // Resolve fresh metadata, but never take action on a different session than the one that drew the UI.
    fun observationForAction() = session.observation.value.takeIf { it.currentSession === currentSession }
    val channelBrowser = remember(currentSession) { PlayerChannelBrowserState() }
    val orderedChannelIds = remember(channels) { channels.map { it.id } }
    val channelNumbers = remember(channels) {
        channels.associate { it.id to it.visibleChannelNumber }
    }
    val channelNumberDigits = remember(orderedChannelIds, channelNumbers) {
        ChannelNavigation.entryMaxDigits(orderedChannelIds, channelNumbers)
    }
    var selectedId by remember { mutableStateOf(selection.selectedId.value) }

    val remoteKeys = remember { LivePlayerRemoteKeyState() }
    val dvrMutationActions = remember(session) { DvrMutationActions(session.dvrRepository) }
    val rootFocus = remember { FocusRequester() }

    var currentChannelId by remember { mutableStateOf(channelId) }
    val programmeActions = remember { mutableStateOf<DvrMutationAction?>(null) }.let { inFlight ->
        remember(currentChannelId) { LiveProgrammeActionState(inFlight) }
    }
    var currentChannelName by remember { mutableStateOf(channelName) }
    val confirmedPlayingChannelId = runtimeState.playingLiveChannelId.takeIf {
        it == currentChannelId && runtimeState.playbackState.presented
    }
    val player = remember { videoPlayerViewModel.getPlayerInstance() }
    val playWhenReady by rememberPlaybackIntent(player)
    val livePauseAvailability = if (pauseAndRewind) {
        liveTransportAvailability(runtimeState.livePauseState, runtimeState.playingLiveChannelId == currentChannelId)
    } else LivePauseAvailability.NONE
    fun channelIndicator() = channelPlaybackIndicator(
        currentChannelId,
        runtimeState.playingLiveChannelId?.let { at.bernhardberger.tvhplayer.playback.AppPlaybackTarget.Live(it) },
        runtimeState.playbackState,
        playWhenReady && !runtimeState.livePauseState.pausedSeekRefresh,
    )
    val timelineState = rememberLiveTimelinePresentationState(player)
    // Requests reset presentation synchronously, before their first frame. This effect only samples;
    // it must not reinstate live start after a Pause already accepted for this request.
    LaunchedEffect(videoPlayerViewModel, requestState.liveRequestToken) {
        val requestToken = requestState.liveRequestToken
        val requestedTarget = at.bernhardberger.tvhplayer.playback.AppPlaybackTarget.Live(currentChannelId)
        while (true) {
            timelineState.sampleTimeshiftPresentation {
                // Admission may leave the old channel installed. Its paused state and coordinates
                // do not belong to this request, including across a suspended sample.
                if (requestToken != requestState.liveRequestToken || playbackRuntime.activeTarget.value != requestedTarget) AppTimeshiftState()
                else videoPlayerViewModel.sampleTimeshiftPresentation().takeIf {
                    requestToken == requestState.liveRequestToken &&
                        playbackRuntime.activeTarget.value == requestedTarget
                } ?: AppTimeshiftState()
            }?.let {
                if (requestToken == requestState.liveRequestToken) {
                    requestState.sampledTimeshiftState = it.copy(
                        displayLiveEdgeMs = timelineState.displayLiveEdgeMs,
                        historyStartTimeline = timelineState.historyStartTimeline,
                    )
                }
            }
            delay(250L)
        }
    }
    val livePaused = !livePlayWhenReady(runtimeState.livePauseState, playWhenReady)
    // The bar's schedule and the info bar's programme both follow it (nowDescribesPlayback).
    val liveStart = runtimeState.liveStartUndisturbed && !livePaused
    val timeshiftConfirmed by rememberUpdatedState(confirmedPlayingChannelId != null)
    fun effectiveTimeshiftState() = if (pauseAndRewind && timeshiftConfirmed) requestState.sampledTimeshiftState
        else AppTimeshiftState()
    val authorizedLiveSelection by remember(observationState, currentChannelId) {
        derivedStateOf(structuralEqualityPolicy()) {
            resolveLivePlaybackSelection(observation, currentChannelId, requestState.requestedLiveSelection)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val timeshiftUnavailableText = stringResource(R.string.timeshift_unavailable)
    val timeshiftReconnectLiveText = stringResource(R.string.timeshift_reconnect_live)
    LaunchedEffect(timelineState) {
        snapshotFlow { effectiveTimeshiftState().timeline }.collect(timelineState::updateTimeline)
    }
    val visibleSeekPreview by remember(timelineState) {
        derivedStateOf(structuralEqualityPolicy()) {
            timelineState.previewForTimeline(effectiveTimeshiftState().timeline)
        }
    }
    val liveClock = remember(timelineState) { { timelineState.nowEpochSec } }

    fun dispatchTimeshiftCommand(
        rollbackPlayWhenReady: Boolean? = null,
        command: suspend () -> TimeshiftCommandResult?,
    ) {
        requestState.timeshiftCommandToken += 1L
        val commandToken = requestState.timeshiftCommandToken
        val feedbackToken = timelineState.beginFeedbackOperation()
        scope.launch {
            val result = command()
            val completion = timeshiftCommandCompletion(
                commandToken = commandToken,
                currentToken = requestState.timeshiftCommandToken,
                feedbackToken = feedbackToken,
                currentFeedbackToken = timelineState.feedbackToken,
                result = result,
                unavailableText = timeshiftUnavailableText,
                rollbackPlayWhenReady = rollbackPlayWhenReady,
                interruptionOwned = videoPlayerViewModel.hasAudioInterruption,
            ) ?: return@launch
            if (completion.applyFeedback) {
                timelineState.applyFeedback(feedbackToken, completion.feedback)
            }
            when (completion.rollbackPlayWhenReady) {
                true -> videoPlayerViewModel.play()
                false -> videoPlayerViewModel.pause()
                null -> Unit
            }
        }
    }

    fun showPauseUnavailable(reason: PauseUnavailableReason =
        if (livePauseAvailability == LivePauseAvailability.OFF) PauseUnavailableReason.SETTINGS_OFF
        else PauseUnavailableReason.CHANNEL_UNAVAILABLE,
    ) {
        if (pauseAndRewind) notices.post(Notice.PauseUnavailable(reason), notices.context())
    }

    @Composable
    fun LivePauseNoticeEffect() {
    val livePauseNotice by playbackRuntime.livePauseNotice.collectAsStateWithLifecycle()
    LaunchedEffect(livePauseNotice) {
        val notice = livePauseNotice ?: return@LaunchedEffect
        // A pause pressed while timeshift was starting was dropped: no grant for this channel.
        showPauseUnavailable(PauseUnavailableReason.CHANNEL_UNAVAILABLE)
        if (viewingPolicy.pauseAndRewind) layerState.core.chrome.peekBanner()
        playbackRuntime.consumeLivePauseNotice(notice)
    }
    }
    LivePauseNoticeEffect()

    fun dispatchPlaybackAction(action: MediaPlaybackAction) {
        dispatchTimeshiftPlaybackAction(
            action = action,
            // A pending channel change toggles the viewer's intent for it, not the installed player.
            playWhenReady = livePlayWhenReady(playbackRuntime.livePause.value, player.playWhenReady),
        ) { resume, rollback ->
            dispatchTimeshiftCommand(rollbackPlayWhenReady = rollback) {
                if (resume) videoPlayerViewModel.resumeTimeshift() else videoPlayerViewModel.pauseTimeshiftPlayback()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    requestState.screenActive = true
                    requestState.screenStarts += 1
                }
                Lifecycle.Event.ON_STOP -> {
                    if (timelineState.scrubSpeed != 0) timelineState.cancelPendingSeek()
                    requestState.screenActive = false
                    // Leaving drops a half-typed number: it never tunes on return.
                    remoteKeys.channelNumberInput = ""
                    // Leaving cancels the settling and the running start now, before any
                    // recomposition: an admitted start never installs behind a stopped screen.
                    // Resume restarts the current request through the effect below.
                    requestState.pendingZap.value?.cancel()
                    requestState.pendingZap.value = null
                    requestState.directStart.value?.cancel()
                    requestState.directLiveToken = NO_DIRECT_LIVE_TOKEN
                    requestState.lastPlayedChannelId = null
                    // Its selection too, even when the start never reached the runtime; the
                    // restart registers it again.
                    requestState.liveIntent?.let(playbackRuntime::abandonLiveSelection)
                    // A Banner never outlives the stop, nor does its timer.
                    layerState.core.chrome.hideBanner()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        // A closed screen cancels its settling and start: nothing starts its selection now.
        onDispose { requestState.liveIntent?.let(playbackRuntime::abandonLiveSelection) }
    }

    suspend fun retireCancelledStartup(selection: LivePlaybackSelection, intent: Long, epoch: Long? = null) {
        // Cleanup must finish after this route/effect is removed; the runtime serializes and fences it.
        withContext(NonCancellable) {
            val installedEpoch = epoch ?: playbackRuntime.installedLiveTargetEpoch(selection, intent)
            if (installedEpoch != null) playbackRuntime.stopAfterLoss(selection, installedEpoch, intent)
        }
    }

    LaunchedEffect(startupTarget) {
        val target = startupTarget ?: return@LaunchedEffect
        try {
            awaitCancellation()
        } finally {
            val selection = requestState.initialPlayback.selection
            val intent = requestState.initialPlayback.intent
            if (requestState.initialStartupTarget == target && !requestState.initialPlaybackAdopted && !requestState.startupOutcomeDelivered &&
                selection != null && intent != null
            ) retireCancelledStartup(selection, intent, requestState.initialPlayback.epoch)
        }
    }

    /** Starts [requestToken]'s selection; a newer request supersedes its outcome. */
    val runLiveStart: suspend (LivePlaybackSelection, Long, Long?) -> Unit = { playbackSelection, requestToken, requestIntent ->
        val startupOwner = startupTarget
        requestState.initialPlayback.failedSelection = null
        if (startupOwner != null) {
            requestState.initialPlayback.selection = playbackSelection
            requestState.initialPlayback.intent = requestIntent
            requestState.initialPlayback.epoch = null
            requestState.initialPlayback.token = requestToken
            requestState.initialStartupTarget = startupOwner
            requestState.initialPlaybackAdopted = false
            requestState.startupOutcomeDelivered = false
        }
        try {
            startInitialLivePlayback(
                startPlayback = {
                    profileTrace("P49:zap:tune-start:token:$requestToken") { }
                    videoPlayerViewModel.playChannel(playbackSelection, requestIntent)
                },
                isCurrent = { requestToken == requestState.liveRequestToken },
                onRejected = {
                    requestState.requestedChannelFailed = true
                    requestState.lastPlayedChannelId = null
                    videoPlayerViewModel.stopAfterLoss()
                },
                onResolved = { result ->
                    requestState.initialPlayback.resolved = true
                    requestState.initialPlayback.failedSelection =
                        playbackSelection.takeUnless { result?.isStarted == true }
                    if (result?.isStarted == true) {
                        requestState.lastPlayedChannelId = currentChannelId
                        requestState.requestedChannelFailed = false
                        requestState.initialPlayback.selection = playbackSelection
                        requestState.initialPlayback.intent = requestIntent
                        requestState.initialPlayback.epoch = requestIntent?.let {
                            playbackRuntime.installedLiveTargetEpoch(playbackSelection, it)
                        }
                        requestState.initialPlayback.token = requestToken
                        requestState.initialStartupTarget = startupOwner
                        requestState.initialPlaybackAdopted = false
                        requestState.adoptedPlaying = false
                        if (startupOwner != null && (requestState.initialPlayback.epoch == null ||
                                playbackRuntime.liveTargetPresentation(playbackSelection, requestIntent) == null)
                        ) requestState.requestedChannelFailed = true
                    }
                    requestState.requestedLiveSelection = null
                },
                withdrawn = { requestIntent != null && playbackRuntime.isPlaybackIntentStopped(requestIntent) },
            )
        } finally {
            // A commit can precede cancellation before onResolved obtains its receipt.
            if (startupOwner != null && requestIntent != null) {
                if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                    retireCancelledStartup(playbackSelection, requestIntent)
                }
            }
        }
    }

    LaunchedEffect(
        requestState.screenActive,
        requestState.screenStarts,
        currentChannelId,
        authorizedLiveSelection,
        requestState.requestedLiveSelection,
        requestState.liveRequestToken,
        requestState.directLiveToken,
        startupTarget,
        // A session arriving without the channel decides an entry that waited for it.
        currentSession,
    ) {
        if (screenEntry == null) return@LaunchedEffect
        // Leaving withdraws an entry still waiting: a session arriving during the exit starts nothing.
        if (playerClose.requested) return@LaunchedEffect
        // ON_STOP cancelled the outstanding start; the next ON_START restarts it here.
        if (!requestState.screenActive) return@LaunchedEffect
        if (startupTarget != null && requestState.admittedStartupTarget != startupTarget) {
            // A new launch can reuse this exact route; its adoption owns fresh viewing intent.
            requestState.liveIntent = playbackRuntime.notePlaybackIntent()
            requestState.admittedStartupTarget = startupTarget
            requestState.startupOutcomeDelivered = false
        }

        // A warm surface can still own the ended session's target. Reuse its fenced recovery
        // before the entry guards adopt it; it is a no-op for this session's current target.
        if (startupTarget == null) {
            val result = playbackRuntime.retuneAfterReconnect()
            if (result != null) {
                requestState.initialPlayback.failedSelection = authorizedLiveSelection.takeUnless { result.isStarted }
                requestState.requestedChannelFailed = !result.isStarted
                return@LaunchedEffect
            }
        }
        val restartingChannelStart = if (requestState.initialPlayback.failedSelection == authorizedLiveSelection) false else
            playbackRuntime.videoPresentation.value.channelStartAtMillis != null &&
                playbackRuntime.activeTarget.value == null && playbackRuntime.state.value !is AppPlaybackState.Starting
        if (!restartingChannelStart && requestState.lastPlayedChannelId == currentChannelId) {
            if (startupTarget == null || requestState.initialStartupTarget == startupTarget) return@LaunchedEffect
        }
        if (requestState.directLiveToken == requestState.liveRequestToken) {
            if (requestState.pendingZap.value != null ||
                requestState.directLiveSelection == authorizedLiveSelection) return@LaunchedEffect
            // The session changed under the key's start: this effect restarts it.
            requestState.directStart.value?.cancel()
            requestState.directLiveToken = NO_DIRECT_LIVE_TOKEN
            return@LaunchedEffect
        }
        val adoptionPresentation = if (startupTarget != null) {
            authorizedLiveSelection?.let(playbackRuntime::liveTargetPresentation)
        } else null
        if (
            if (startupTarget != null) adoptionPresentation != null else
                runtimeState.playingLiveChannelId == currentChannelId &&
                    playbackRuntime.state.value !is AppPlaybackState.Idle &&
                    playbackRuntime.state.value !is AppPlaybackState.Failed
        ) {
            requestState.lastPlayedChannelId = currentChannelId
            requestState.requestedLiveSelection = null
            requestState.initialPlayback.resolved = true
            // A warm entry adopted the playing channel: it serves this screen's intent.
            requestState.liveIntent?.let(playbackRuntime::notePlaybackIntentServed)
            requestState.initialPlayback.selection = authorizedLiveSelection
            requestState.initialPlayback.intent = requestState.liveIntent
            requestState.initialPlayback.epoch = adoptionPresentation?.epoch
            requestState.initialPlayback.token = requestState.liveRequestToken
            requestState.initialStartupTarget = startupTarget
            requestState.initialPlaybackAdopted = true
            if (startupTarget != null) requestState.startupOutcomeDelivered = false
            requestState.adoptedPlaying =
                adoptionPresentation?.let { it.playing && (it.visible || it.audioOnly) } == true
            // A reconnect the browse owner did not reach before this entry left the ended stream.
            if (startupTarget == null) withContext(NonCancellable) { playbackRuntime.retuneAfterReconnect() }
            return@LaunchedEffect
        }

        // A failed recording start belongs to the recording we just left, not this live tune.
        val failureBlocksTune = (runtimeState.playbackState as? AppPlaybackState.Failed)?.let {
            (returningToRecording == null || it.target !is AppPlaybackTarget.Recording) &&
                // Simple shows and retries only this entry's own failure; an earlier one must not hold the tune.
                (!simpleMode ||
                    playbackRuntime.liveRequestFailure(currentChannelId, requestState.liveIntent, it) != null)
        } == true
        if (!restartingChannelStart && failureBlocksTune && requestState.requestedLiveSelection == null) {
            return@LaunchedEffect
        }
        if (!restartingChannelStart && requestState.initialPlayback.resolved &&
            requestState.requestedLiveSelection == null) return@LaunchedEffect
        val playbackSelection = authorizedLiveSelection ?: run {
            // A current session without the channel: it is gone after sync, or never existed.
            if (currentSession != null) requestState.requestedChannelFailed = true
            return@LaunchedEffect
        }
        // This start supersedes a key's running one and is superseded by the next key's.
        val superseded = requestState.directStart.value
        requestState.directStart.value = coroutineContext.job
        superseded?.cancelAndJoin()
        runLiveStart(playbackSelection, requestState.liveRequestToken, requestState.liveIntent)
    }

    LaunchedEffect(confirmedPlayingChannelId, authorizedLiveSelection, runtimeState.videoPresentation.epoch) {
        val channel = confirmedPlayingChannelId ?: return@LaunchedEffect
        val selection = authorizedLiveSelection?.takeIf { it.channelId == channel } ?: return@LaunchedEffect
        val connection = playbackRuntime.liveTargetUserConnection(selection) ?: return@LaunchedEffect
        lastPlayedChannelStore.setChannelId(connection, channel)
    }

    fun openInfo(fromKey: Boolean = false, returnAction: String = "player-info") {
        programmeActions.infoPinnedEventId = null
        remoteKeys.infoInitialAction = null
        remoteKeys.infoRailChannelId = null
        remoteKeys.infoReturnOrigin = returnAction
        remoteKeys.infoReturnAction = null
        layerState.core.restoreInfoFocus = false
        layerState.openInfo(fromKey)
    }

    fun prepareSchedule() {
        if (timelineState.seekPending) timelineState.commitPendingSeek()
        remoteKeys.channelNumberInput = ""
        // A zap can close the schedule past a covered Info; closeInfo() sets the target again on a real return.
        remoteKeys.infoReturnAction = null
    }

    fun dismissRecordingDialog() {
        programmeActions.confirmation = null
        layerState.dismissConfirmation()
        if (layerState.core.chrome.controlsVisible) layerState.core.restoreControl = "player-record"
    }

    fun closeInfo() {
        programmeActions.infoPinnedEventId = null
        layerState.dismissConfirmation()
        val returnToRail = remoteKeys.infoRailChannelId != null
        layerState.closeInfo(returnToRail = returnToRail)
        remoteKeys.infoRailChannelId = null
        remoteKeys.infoReturnAction =
            if (returnToRail || !layerState.core.chrome.controlsVisible) null else remoteKeys.infoReturnOrigin
    }

    /**
     * An options key opened the options: commit a pending seek and drop a number entry.
     */
    fun optionsOpenedFromKey() {
        if (timelineState.seekPending) timelineState.commitPendingSeek()
        remoteKeys.channelNumberInput = ""
    }

    // Confirmed watch history, newest first, restricted to the current channel scope.
    @Composable
    fun rememberRecentChannels(): List<Channel> {
    val recentChannelIds by lastPlayedChannelStore.recentChannelIds.collectAsStateWithLifecycle(emptyList())
    return remember(recentChannelIds, channels, currentChannelId) {
        recentChannelIds.filter { it != currentChannelId }
            .mapNotNull { id -> channels.firstOrNull { it.id == id } }.take(RecentChannelCount)
    }
    }
    val recentChannels = rememberRecentChannels()

    fun openChannelDrawer(fromKey: Boolean = false) {
        // The rail reopens on its remembered card; preview that card from the first frame. A card
        // gone from its row reopens the row on its first card, as the rail itself does.
        val row = channelBrowser.row.takeIf { it == PlayerChannelRow.ON_NOW || recentChannels.isNotEmpty() }
            ?: PlayerChannelRow.ON_NOW
        val rowChannels = if (row == PlayerChannelRow.RECENT) recentChannels else channels
        selectedId = channelBrowser.collection(row).focusedId?.takeIf { id -> rowChannels.any { it.id == id } }
            ?: recentChannels.firstOrNull()?.id?.takeIf { row == PlayerChannelRow.RECENT } ?: browsingFocusChannelId(
            visibleChannels = channels,
            currentFocusId = currentChannelId,
        )
        layerState.openChannelDrawer(fromKey)
    }

    @Composable
    fun timeshiftSeekAction(): (AppTimeshiftState, Long) -> Unit {
        val expiredText = stringResource(R.string.timeshift_target_expired)
        val replacedText = stringResource(R.string.timeshift_target_replaced)
        val uncertainText = stringResource(R.string.timeshift_seek_uncertain)
        return remember(timelineState, videoPlayerViewModel,
            timeshiftUnavailableText, expiredText, replacedText, uncertainText,
        ) {
            { state, deltaMs ->
                timelineState.queueRelativeSeek(
                    state = state,
                    requestedDeltaMs = deltaMs,
                    unavailableText = timeshiftUnavailableText,
                    expiredText = expiredText,
                    replacedText = replacedText,
                    uncertainText = uncertainText,
                    seekContent = videoPlayerViewModel::seekTimeshift,
                )
            }
        }
    }
    val queueScrubSeek = timeshiftSeekAction()
    val queueTimeshiftSeek: (Long) -> Unit = { deltaMs ->
        timelineState.stopScrub()
        queueScrubSeek(effectiveTimeshiftState(), deltaMs)
    }
    fun commitScrub() {
        timelineState.commitPendingSeek { dispatchPlaybackAction(MediaPlaybackAction.PLAY) }
    }
    @Composable
    fun LiveScrubEffect() {
        val latestQueueScrubSeek by rememberUpdatedState(queueScrubSeek)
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
                val continueScrub = timelineState.advanceScrubFrame(
                    effectiveTimeshiftState(), speed, delta, latestQueueScrubSeek,
                ) { dispatchPlaybackAction(MediaPlaybackAction.PLAY) }
                if (!continueScrub) return@LaunchedEffect
            }
        }
    }
    LiveScrubEffect()

    /**
     * Runs a key's start now, before this key's recomposition or controls reveal. It
     * supersedes the running start: that one is cancelled, and this start waits for its
     * cancellation to complete, so [requestState.directStart] alone owns every outstanding start.
     */
    fun launchDirectStart(playbackSelection: LivePlaybackSelection, requestToken: Long, requestIntent: Long?) {
        requestState.directLiveSelection = playbackSelection
        val superseded = requestState.directStart.value
        superseded?.cancel()
        requestState.directStart.value = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            superseded?.join()
            runLiveStart(playbackSelection, requestToken, requestIntent)
        }
    }

    /**
     * A settled CH+/- burst tunes its last channel with the state current when it settles.
     * A request no longer current, a screen that stopped meanwhile or a selection the
     * session no longer authorizes goes back to the entry/resume effect above.
     */
    fun startSettledZap(requestToken: Long) {
        requestState.pendingZap.value = null
        if (requestState.directLiveToken != requestToken) return
        val playbackSelection = authorizedLiveSelection
        if (requestToken != requestState.liveRequestToken || !requestState.screenActive || playbackSelection == null) {
            requestState.directLiveToken = NO_DIRECT_LIVE_TOKEN
            // Unauthorized now: nothing starts it until the effect restarts it (and registers it).
            if (requestToken == requestState.liveRequestToken && playbackSelection == null) {
                requestState.liveIntent?.let(playbackRuntime::abandonLiveSelection)
            }
            return
        }
        launchDirectStart(playbackSelection, requestToken, requestState.liveIntent)
    }
    val latestStartSettledZap by rememberUpdatedState<(Long) -> Unit> { startSettledZap(it) }

    /**
     * Tunes [channel] from the key that chose it: at once, or [settleMs] after a CH+/- repeat
     * so a burst opens no tuner per press. The newest request supersedes every earlier one.
     */
    val tuneChannel = fun(channel: Channel, settleMs: Long): Boolean {
        profileTrace("P49:zap:tune-channel:settle:$settleMs:time:${SystemClock.uptimeMillis()}") { }
        val opening = observationForAction() ?: return true
        val channelId = channel.id
        remoteKeys.channelNumberInput = ""
        selection.setSelected(channelId)
        selectedId = channelId

        val pickAction = channelPickAction(confirmedPlayingChannelId, channelId)
        if (pickAction == ChannelPickAction.CLOSE_DRAWER) {
            layerState.dismissChannelDrawer()
            return true
        }

        val playbackSelection = currentLivePlaybackSelection(opening, channelId)
            ?: return true
        if (programmeActions.confirmation != null) dismissRecordingDialog()
        requestState.timeshiftCommandToken += 1L
        timelineState.invalidateForSourceChange()
        requestState.liveRequestToken += 1L
        requestState.sampledTimeshiftState = AppTimeshiftState()
        // Accepted now, played under this one intent (at once or after the burst settles):
        // a Stop from before loses, a Stop from after withdraws the delayed start.
        requestState.liveIntent = playbackRuntime.notePlaybackIntent()
        val requestIntent = requestState.liveIntent
        // A Pause from now until this channel starts is held for it, not sent to the one playing.
        requestIntent?.let(playbackRuntime::noteLiveSelection)
        requestState.requestedChannelFailed = false
        requestState.lastPlayedChannelId = null
        requestState.requestedLiveSelection = playbackSelection
        currentChannelId = channelId
        currentChannelName = channel.name.orEmpty()

        val requestToken = requestState.liveRequestToken
        // A closing or stopped screen leaves the request to the entry/resume effect.
        val direct = screenEntry != null && requestState.screenActive
        requestState.directLiveToken = if (direct) requestToken else NO_DIRECT_LIVE_TOKEN
        requestState.pendingZap.value = scope.scheduleChannelZap(
            pending = requestState.pendingZap.value,
            settleMs = settleMs.takeIf { direct },
        ) { settled ->
            if (settled) {
                latestStartSettledZap(requestToken)
            } else {
                launchDirectStart(playbackSelection, requestToken, requestIntent)
            }
        }
        timelineState.clearFeedback()

        layerState.onChannelTuneRequested()
        return true
    }

    fun tuneAdjacentChannel(direction: Int, keyTimeMs: Long, repeat: Boolean): Boolean {
        val adjacentId = ChannelNavigation.adjacentId(
            orderedIds = orderedChannelIds,
            currentId = currentChannelId,
            direction = direction,
        ) ?: return false

        val channel = channels.firstOrNull { it.id == adjacentId } ?: return false
        // A series' first press tunes at once; its later presses and every repeat settle, so a
        // series tunes its first and its last channel, not one tuner per key press.
        return tuneChannel(channel, requestState.zapPacer.settleDelayMs(keyTimeMs, repeat))
    }

    val sessionChannelStepEnabled = LocalSessionChannelStepAllowed.current && requestState.screenActive &&
        !playerClose.requested && runtimeState.activeTarget is AppPlaybackTarget.Live
    val latestSessionChannelStep by rememberUpdatedState<(Int) -> Unit> { direction ->
        if (sessionChannelStepEnabled) {
            remoteKeys.channelNumberInput = ""
            tuneAdjacentChannel(direction, SystemClock.uptimeMillis(), repeat = false)
        }
    }
    DisposableEffect(playbackRuntime, sessionChannelStepEnabled) {
        val unregister = if (sessionChannelStepEnabled) {
            playbackRuntime.registerSessionChannelStep { latestSessionChannelStep(it) }
        } else null
        onDispose { unregister?.invoke() }
    }

    fun tuneEnteredChannel(): Boolean {
        if (remoteKeys.channelNumberInput.isEmpty()) return false

        val channelId = ChannelNavigation.idForNumber(
            orderedIds = orderedChannelIds,
            channelNumbers = channelNumbers,
            enteredNumber = remoteKeys.channelNumberInput,
        )
        val channel = channels.firstOrNull { it.id == channelId }
        remoteKeys.channelNumberCommitted = channel != null
        remoteKeys.channelNumberInput = ""

        return channel?.let { tuneChannel(it, 0L) } ?: true
    }

    // The digit timer commits with the list, numbers and session current when it fires,
    // not the ones of the composition that started it.
    @Composable
    fun channelNumberTarget(): ChannelNumberTarget {
        val channelNumberInput = remoteKeys.channelNumberInput
        val channelNumberUnknown = remoteKeys.channelNumberUnknown
        return remember(channelNumberInput, channels, channelNumberDigits, channelNumberUnknown) {
            val channel = ChannelNavigation.idForNumber(orderedChannelIds, channelNumbers, channelNumberInput)
                ?.let { id -> channels.firstOrNull { it.id == id } }
            when {
                channel != null -> ChannelNumberTarget.Channel(channel.visibleChannelNumber?.toString().orEmpty(),
                    channel.name.orEmpty(), channel.icon)
                channelNumberUnknown -> ChannelNumberTarget.None
                orderedChannelIds.isEmpty() || ChannelNavigation.canExtendToNumber(
                    orderedChannelIds, channelNumbers, channelNumberInput, channelNumberDigits,
                ) -> ChannelNumberTarget.Pending
                else -> ChannelNumberTarget.None
            }
        }
    }
    val channelNumberEntryReadiness by remember(observationState, remoteKeys, orderedChannelIds, channelNumbers) {
        derivedStateOf(structuralEqualityPolicy()) {
            ChannelNavigation.entryReadiness(
                orderedIds = orderedChannelIds,
                channelNumbers = channelNumbers,
                enteredNumber = remoteKeys.channelNumberInput,
                playable = { id -> currentLivePlaybackSelection(observation, id) != null },
            )
        }
    }
    @Composable
    fun ChannelNumberEntryEffect() {
    val latestChannelNumberEntryReadiness by rememberUpdatedState(channelNumberEntryReadiness)
    val latestChannelNumberDigits by rememberUpdatedState(channelNumberDigits)
    val latestTuneEnteredChannel by rememberUpdatedState<() -> Unit> { tuneEnteredChannel() }
    SideEffect {
        val keyUptime = remoteKeys.zapKeyUptime
        if (keyUptime != 0L) {
            remoteKeys.zapKeyUptime = 0L
            profileTrace("P49:zap:first-recomposition:age:${SystemClock.uptimeMillis() - keyUptime}") { }
        }
    }
    LaunchedEffect(remoteKeys.channelNumberInput) {
        remoteKeys.channelNumberUnknown = false
        val entered = remoteKeys.channelNumberInput
        if (entered.isEmpty()) return@LaunchedEffect
        val enteredAt = SystemClock.uptimeMillis()
        commitChannelNumberEntry(
            entryDelayMs = if (ChannelNavigation.isCompleteEntry(entered, latestChannelNumberDigits)) {
                COMPLETE_CHANNEL_NUMBER_TIMEOUT_MS
            } else {
                CHANNEL_NUMBER_TIMEOUT_MS
            },
            readiness = snapshotFlow { latestChannelNumberEntryReadiness },
        ) { atTimer, settled ->
            profileTrace(
                "P49:zap:digit-commit:timer:$atTimer:commit:$settled:waited:${SystemClock.uptimeMillis() - enteredAt}",
            ) { }
            if (!requestState.screenActive) {
                // Stopped before this effect was cancelled: leaving dropped the entry.
                remoteKeys.channelNumberInput = ""
            } else if (settled == ChannelNumberEntryReadiness.NOT_READY) {
                // Still not playable at the bound: drop the entry, keep the selection.
                profileTrace("P49:zap:digit-dropped:not-ready") { }
                remoteKeys.channelNumberInput = ""
            } else if (settled == ChannelNumberEntryReadiness.UNKNOWN) {
                // The entry names no channel: say so long enough to read, then drop it. A further
                // digit or Back replaces or clears it meanwhile.
                remoteKeys.channelNumberUnknown = true
                delay(NO_CHANNEL_HOLD_MS)
                remoteKeys.channelNumberInput = ""
            } else {
                latestTuneEnteredChannel()
            }
        }
    }

    }
    ChannelNumberEntryEffect()

    fun programmeWindows(
        source: SessionObservation,
        state: AppTimeshiftState,
    ): Pair<ProgrammeWindow?, ProgrammeWindow?> {
        if (!at.bernhardberger.tvhplayer.BuildConfig.PROGRAMME_WINDOW_B) return null to null
        val committedWindow = programmeWindow(state) { source.eventAt(currentChannelId, it) }
        val preview = visibleSeekPreview
        val displayedWindow = if (preview == null) committedWindow else {
            programmeWindow(state, preview.target, preview.mappingTimeline) {
                source.eventAt(currentChannelId, it)
            }
        }
        return committedWindow to displayedWindow
    }
    @Composable
    fun rememberProgrammeProjections(): LiveProgrammeProjections {
        val nowEvent = remember(observationState, currentChannelId, liveClock) {
            derivedStateOf(structuralEqualityPolicy()) {
                observation.eventAt(currentChannelId, kotlin.time.Instant.fromEpochSeconds(liveClock()))
            }
        }
        val windows = remember(observationState, currentChannelId, timelineState) {
            derivedStateOf(structuralEqualityPolicy()) { programmeWindows(observation, effectiveTimeshiftState()) }
        }
        val infoEvent = remember(observationState, currentChannelId, timelineState, liveClock, liveStart) {
            derivedStateOf(structuralEqualityPolicy()) {
                val (committedWindow, displayedWindow) = windows.value
                displayedProgrammeEvent(visibleSeekPreview != null, displayedWindow,
                    committedWindow, effectiveTimeshiftState(), nowEvent.value, liveStart)
            }
        }
        return remember(nowEvent, windows, infoEvent) { LiveProgrammeProjections(nowEvent, windows, infoEvent) }
    }
    val programme = rememberProgrammeProjections()
    fun currentInfoEvent(source: SessionObservation): EpgEventEntry? {
        val state = effectiveTimeshiftState()
        val (committed, displayed) = programmeWindows(source, state)
        val airing = source.eventAt(currentChannelId, kotlin.time.Instant.fromEpochSeconds(liveClock()))
        return displayedProgrammeEvent(visibleSeekPreview != null, displayed, committed, state, airing, liveStart)
    }

    fun recordActions(
        programme: EpgEventEntry,
        recording: DvrEntry?,
        observation: SessionObservation,
        nowSec: Long,
    ): List<BrowseContextAction> {
        val canModify = observation.dvrState is DvrRepositoryState.Current &&
            (observation.sessionState as? SessionState.Ready)?.capabilities?.dvrWrite == CapabilityAccess.ALLOWED
        return programmeDetailsActions(programme, nowSec, recording,
            recording?.let(observation::recordingPlaybackAdmission), canModify,
            programme.channelId?.let(observation::channel) != null,
            liveProgramme = observation.event(programme.id) != null)
    }

    fun recordingConfirmationIsCurrent(confirmation: LiveRecordConfirmation, current: SessionObservation): Boolean {
        if (confirmation.channelId != currentChannelId ||
            currentDvrMutation(confirmation.mutation, confirmation.opening, current) == null) return false
        val target = when (val mutation = confirmation.mutation) {
            is DvrMutationAction.Stop -> mutation.recordingId to BrowseContextAction.STOP
            is DvrMutationAction.Cancel -> mutation.recordingId to BrowseContextAction.CANCEL
            else -> null
        }
        return target?.let { (recordingId, action) ->
            val programme = current.event(confirmation.programme.id) ?: confirmation.programme
            val recording = current.dvrEntryForEvent(programme)?.takeUnless(::recordingWasRemoved)
            recording?.id == recordingId && action in recordActions(programme, recording, current, liveClock())
        } ?: false
    }

    fun recordProgramme(
        programme: EpgEventEntry?,
        opening: SessionObservation,
        confirmExisting: Boolean = false,
        fromKey: Boolean = false,
    ) {
        if (!viewingPolicy.recordings) return
        if (programmeActions.inFlight.value != null || programmeActions.confirmation != null) return
        val nowSec = liveClock()
        val capability = opening.currentSession
        if (programme == null) {
            notices.postRecordUnavailable(programme, opening, nowSec)
            return
        }
        val recording = opening.dvrEntryForEvent(programme)?.takeUnless(::recordingWasRemoved)
        val actions = recordActions(programme, recording, opening, nowSec)
        if (confirmExisting && recording != null && recording.state in LiveRecordStates) {
            val mutation = when {
                capability == null -> null
                BrowseContextAction.STOP in actions -> DvrMutationAction.Stop(capability, recording.id)
                BrowseContextAction.CANCEL in actions -> DvrMutationAction.Cancel(capability, recording.id)
                else -> null
            }
            if (mutation == null) {
                // Rule-created schedules, for example, offer Skip in Details instead of Cancel.
                if (fromKey) openInfo(fromKey = true) else openInfo(returnAction = "player-record")
                programmeActions.infoPinnedEventId = programme.id.takeIf { opening.event(it) != null }
            } else {
                programmeActions.confirmation = LiveRecordConfirmation(programme, mutation, opening, currentChannelId)
                layerState.showConfirmation()
            }
        } else if (capability == null || BrowseContextAction.RECORD !in actions) {
            notices.postRecordUnavailable(programme, opening, nowSec)
        } else {
            val mutation = DvrMutationAction.CreateProgramme(programme.programmeRecordingTarget(capability), null)
            programmeActions.inFlight.value = mutation
            scope.launch {
                try {
                    val preferred = uiSettingsStore.settings.first().recordingProfileId
                    val current = session.observation.value
                    val request = currentDvrMutation(mutation, opening, current) as? DvrMutationAction.CreateProgramme
                        ?: return@launch
                    if (current.dvrEntryForEvent(programme)?.state in LiveRecordStates) return@launch
                    val configured = request.copy(
                        configId = chooseDvrConfig(current.currentDvrConfigurations(), preferred))
                    val context = notices.context()
                    notices.postDvrFailure(configured, dvrMutationActions.execute(configured), context)
                } finally {
                    programmeActions.inFlight.value = null
                }
            }
        }
    }
    @Composable
    fun currentChannelNumber() = remember(channels, currentChannelId) {
        ChannelNavigation.numberForId(
            orderedChannelIds,
            channelNumbers,
            currentChannelId,
        )
    }
    val actualFailure = if (simpleMode) playbackRuntime.liveRequestFailure(currentChannelId, requestState.liveIntent, runtimeState.playbackState)
        else runtimeState.playbackState as? AppPlaybackState.Failed
    LaunchedEffect(returningFromGuide, actualFailure) {
        if (!returningFromGuide) return@LaunchedEffect
        if (actualFailure != null || !viewingPolicy.guide) onGuideReturnConsumed()
        else {
            layerState.core.restoreControl = "player-guide"
            layerState.showControls()
        }
    }
    val alertPlaybackState = if (simpleMode && runtimeState.playbackState is AppPlaybackState.Failed) {
        actualFailure ?: AppPlaybackState.Idle
    } else runtimeState.playbackState
    val currentSubscriptionFailure = runtimeState.liveSource.subscriptionIssue.takeIf { runtimeState.playingLiveChannelId == currentChannelId }
        ?: actualFailure?.subscriptionIssue
    val currentLiveInterrupted = liveInterrupted(
        serverStopped = runtimeState.liveSource.stopped,
        playingLiveChannelId = runtimeState.playingLiveChannelId,
        shownChannelId = currentChannelId,
    )
    val requestPresented = simpleMode && authorizedLiveSelection?.let {
        playbackRuntime.currentLiveRequestPresentation(it, requestState.liveIntent)
    }?.let { it.visible || it.playing && it.audioOnly } == true &&
        actualFailure == null && currentSubscriptionFailure == null && !currentLiveInterrupted &&
        runtimeState.connState is ConnectionState.Connected
    val channelCondition = liveChannelCondition(currentSubscriptionFailure,
        actualFailure != null || requestState.requestedChannelFailed && !requestPresented, currentLiveInterrupted,
        deviceFault = actualFailure?.deviceFault == true)
    val trackGlance = rememberTrackGlance(player, rememberPlayerTracks(player), confirmedPlayingChannelId != null)
    val bannerFramePresented = at.bernhardberger.tvhplayer.core.bannerFramePresented(
        tuneConfirmed = confirmedPlayingChannelId != null,
        videoFrameVisible = runtimeState.videoPresentation.visible,
        playing = runtimeState.playbackState is AppPlaybackState.Playing,
        audioOnly = trackGlance.audioOnly,
    )
    val currentAlert = livePlayerAlert(runtimeState.connState, alertPlaybackState, channelCondition, simpleMode)
    var latchedSimpleFailure by remember(simpleMode, currentChannelId, requestState.liveRequestToken) {
        mutableStateOf<Pair<LivePlayerAlert.Error, String?>?>(null)
    }
    val simpleLiveFailure = if (!simpleMode || requestPresented) null else {
        val error = (currentAlert as? LivePlayerAlert.Error)?.takeUnless {
            it.error.condition == AppErrorCondition.RECONNECTING
        }
        error?.let { it to alertPlaybackState.deviceFaultDetail() } ?: latchedSimpleFailure
    }
    SideEffect {
        latchedSimpleFailure = simpleLiveFailure
        // The runtime may have started this target outside the screen (e.g. on wake).
        if (requestPresented) requestState.requestedChannelFailed = false
    }
    val statusPresentation = playbackStatusPresentation(
        connectionAvailable = runtimeState.connState is ConnectionState.Connected,
        playbackStarting = runtimeState.playbackState is AppPlaybackState.Starting,
        playbackRecovering = runtimeState.playbackState is AppPlaybackState.Recovering,
        playbackPlaying = runtimeState.playbackState.presented,
        channelCondition = channelCondition,
        simpleMode = simpleMode,
    )
    val channelUnavailable = statusPresentation == PlaybackStatusPresentation.CHANNEL_UNAVAILABLE
    val serverWait = rememberLivePlayerServerWait(
        observationState, currentSession != null, connectionUiState, playerClose, onReconnect, onOpenConnectionSettings,
        channelStartAtMillis = remember(runtimeState.videoPresentation.channelStartAtMillis) {
            runtimeState.videoPresentation.channelStartAtMillis?.let { startupChannelStartAtMillis ?: it }
        },
        playerRecovery = simpleLiveFailure?.first?.retry == PlaybackRetryCommand.RETRY_LIVE ||
            currentSession != null && (channelCondition != null || channelUnavailable ||
                statusPresentation == PlaybackStatusPresentation.FULL_RECOVERY ||
                runtimeState.connState is ConnectionState.Error),
        simpleMode = simpleMode,
    )
    val genuineRecovery = serverWait.presentation is MainStartupPresentation.Actionable ||
        statusPresentation == PlaybackStatusPresentation.FULL_RECOVERY || simpleLiveFailure != null
    val recoveryVisible = requestState.screenActive && genuineRecovery &&
        !(simpleMode && layerState.channelDrawerOpen)
    // The box's states plus a connected live TV alert (208): either way the channel's source is gone.
    val channelFailed = channelCondition != null && runtimeState.connState is ConnectionState.Connected &&
        runtimeState.playbackState !is AppPlaybackState.Recovering
    LaunchedEffect(channelFailed) {
        if (channelFailed) {
            timelineState.invalidateForSourceChange()
            if (!simpleMode || !layerState.scheduleOpen && !layerState.recordingsOpen) {
                layerState.onChannelUnavailable()
            }
        }
    }
    // Read the layer at the effect, key handler, or rendered content that needs it, not
    // at the screen root: controls and the channel rows hand off within the same player.
    val currentPlayerForegroundContext = {
        layerState.foregroundContext(
            numberEntryVisible = remoteKeys.channelNumberInput.isNotEmpty(),
            recoveryVisible = recoveryVisible,
            terminalErrorVisible = false,
            seekPreviewPhase = timelineState.seekPreviewPhase(layerState.core.chrome.controlsVisible),
        )
    }
    fun currentForegroundLayer() = playerForegroundLayer(currentPlayerForegroundContext())
    val confirmationVisible = layerState.confirmationVisible
    val recordConfirmation = programmeActions.confirmation
    val leaveConfirmationVisible = simpleMode && confirmationVisible && recordConfirmation == null
    val validRecordConfirmation by remember(recordConfirmation, observationState, currentChannelId, liveClock) {
        derivedStateOf(structuralEqualityPolicy()) {
            recordConfirmation?.takeIf { recordingConfirmationIsCurrent(it, observation) }
        }
    }
    LaunchedEffect(confirmationVisible, validRecordConfirmation) {
        if (confirmationVisible && !leaveConfirmationVisible && validRecordConfirmation == null) dismissRecordingDialog()
        else if (!confirmationVisible) programmeActions.confirmation = null
    }
    val numberEntryFocus: @Composable () -> Unit = {
        val numberEntryUp = currentForegroundLayer() == PlayerForegroundLayer.NUMBER_ENTRY
        LaunchedEffect(numberEntryUp, layerState.core.chrome.controlsVisible) {
            if (!layerState.core.chrome.controlsVisible) remoteKeys.numberEntryReturnAction = null
            else if (numberEntryUp) remoteKeys.numberEntryReturnAction = remoteKeys.lastChromeControl
        }
    }
    numberEntryFocus()
    val timeshiftPaused by remember {
        derivedStateOf(structuralEqualityPolicy()) { effectiveTimeshiftState().paused }
    }
    val autoHideEligibility: @Composable () -> Unit = {
    val autoHideEligible = playerControlsAutoHideEligible(
        PlayerAutoHideContext(
            controlsVisible = layerState.core.chrome.controlsVisible,
            playbackProgressing = timelineState.playbackProgressing &&
                !timeshiftPaused,
            playbackStable = runtimeState.connState is ConnectionState.Connected &&
                runtimeState.playbackState is AppPlaybackState.Playing &&
                statusPresentation == PlaybackStatusPresentation.NONE,
            seekPending = timelineState.seekPending,
            modalVisible = layerState.core.optionsPage != null ||
                layerState.core.infoOpen ||
                confirmationVisible ||
                currentPlayerForegroundContext().channelDrawerVisible ||
                remoteKeys.channelNumberInput.isNotEmpty(),
            recoveryVisible = recoveryVisible,
            actionableErrorVisible = runtimeState.connState is ConnectionState.Error ||
                runtimeState.playbackState is AppPlaybackState.Failed,
        )
    )
    SideEffect {
        layerState.core.chrome.updateAutoHideEligibility(autoHideEligible)
    }
    }
    autoHideEligibility()
    @Composable
    fun StartupOutcome() {
    val initialPresentation = if (startupTarget == null) null else requestState.initialPlayback.selection?.let {
        playbackRuntime.liveTargetPresentation(it, requestState.liveIntent)
    }
    val startupOutcome = mainStartupPlaybackOutcome(
        expectedEpoch = requestState.initialPlayback.epoch.takeIf {
            requestState.initialPlayback.token == requestState.liveRequestToken &&
                requestState.initialStartupTarget == startupTarget
        },
        presentation = initialPresentation,
        recovery = requestState.requestedChannelFailed || currentSubscriptionFailure != null ||
            (requestState.initialPlayback.selection != null &&
                currentSession !== requestState.initialPlayback.selection?.currentSession) ||
            currentLiveInterrupted || genuineRecovery || channelUnavailable ||
            runtimeState.playbackState is AppPlaybackState.Recovering ||
            runtimeState.playbackState is AppPlaybackState.Failed,
        adoptedPlaying = requestState.adoptedPlaying,
    )
    val latestStartupOutcome by rememberUpdatedState(onStartupOutcome)
    LaunchedEffect(startupTarget, startupOutcome) {
        val target = startupTarget ?: return@LaunchedEffect
        if (target.matchesPlayer(currentChannelId, channelName) && startupOutcome != null) {
            // Only the current owner can hand recovery to this player; a stale callback cannot.
            requestState.startupOutcomeDelivered = latestStartupOutcome(target, startupOutcome)
        }
    }
    }
    StartupOutcome()
    val busyBlocked = channelUnavailable || statusPresentation == PlaybackStatusPresentation.FULL_RECOVERY
    @Composable
    fun rememberBusyStatus(): PlayerBusyStatus? {
    // The Banner stays while tuning and hides after the first frame of this tune; only a
    // service whose tracks are positively audio-only lets its playing state stand in.
    val busyTarget = AppPlaybackTarget.Live(currentChannelId)
    val busyKey = busyTarget to (currentSession to requestState.liveRequestToken)
    var tunePresented by remember(busyKey) { mutableStateOf(false) }
    LaunchedEffect(busyKey, bannerFramePresented) {
        if (bannerFramePresented) tunePresented = true
    }
    val tuningEligible = tuningStatusEligible(
        runtimeState.playbackState, !livePaused, runtimeState.activeTarget, busyTarget,
        requestState.screenActive && currentSession != null, busyBlocked, tunePresented || bannerFramePresented,
    )
    val tuningVisible by rememberBusyVisible(busyKey, tuningEligible, PlayerBusyStatus.TUNING)
    val bufferingEligible = bufferingStatusEligible(
        runtimeState.playbackState, !livePaused, runtimeState.activeTarget, busyTarget,
        requestState.screenActive && currentSession != null && runtimeState.liveSource.active,
        foregroundBlocked = busyBlocked || tuningEligible,
    )
    val bufferingVisible by rememberBusyVisible(busyKey, bufferingEligible, PlayerBusyStatus.BUFFERING)
    val busyStatus = when {
        tuningVisible -> PlayerBusyStatus.TUNING
        bufferingVisible -> PlayerBusyStatus.BUFFERING
        else -> null
    }
    SideEffect {
        layerState.core.chrome.onBannerFramePresented(bannerFramePresented)
        layerState.core.chrome.holdBanner(livePaused)
    }
    return busyStatus
    }
    val busyStatus = rememberBusyStatus()
    val programmeChangeBanner: @Composable () -> Unit = {
    val airingEventId = programme.nowEvent?.id?.value
    val chromeHidden = currentForegroundLayer() == PlayerForegroundLayer.NONE
    var watchedProgramme by remember { mutableStateOf<Pair<ChannelId, Long?>?>(null) }
    LaunchedEffect(currentChannelId, airingEventId) {
        val previous = watchedProgramme
        watchedProgramme = currentChannelId to airingEventId
        if (previous?.first != currentChannelId || confirmedPlayingChannelId == null || !requestState.screenActive) {
            return@LaunchedEffect
        }
        val timeshift = effectiveTimeshiftState()
        val atLiveEdge = !timeshift.available ||
            (timeshift.timingKnown && timeshiftPositionPresentation(timeshift).atLiveEdge)
        if (at.bernhardberger.tvhplayer.core.programmeChangeBannerDue(
                previousEventId = previous.second,
                currentEventId = airingEventId,
                chromeHidden = chromeHidden,
                atLiveEdge = atLiveEdge,
                seekPreview = visibleSeekPreview != null,
            )
        ) layerState.onProgrammeChanged()
    }
    }
    programmeChangeBanner()

    /**
     * Retunes the last live channel. While the session has the channel on screen, its failed
     * request ends here, so the retune is not covered by that failure's message; a channel the
     * session lacks keeps it. A retune that does not start gives the request its failure back
     * while that request is still the current one.
     */
    fun retryLive(
        viewerRetry: Boolean,
        start: ((PlaybackTargetResult?) -> Unit) -> Unit = { onResult ->
            videoPlayerViewModel.retryLiveNow(viewerRetry, onResult)
        },
    ) {
        val retunesRequest = authorizedLiveSelection != null
        val cleared = !simpleMode && requestState.requestedChannelFailed && retunesRequest
        if (cleared) requestState.requestedChannelFailed = false
        val request = requestState.liveRequestToken
        start { result ->
            liveRetryRequestFailure(retunesRequest, cleared, result, request == requestState.liveRequestToken)
                ?.let { requestState.requestedChannelFailed = it }
        }
    }

    fun dispatchRecoveryRetry(command: PlaybackRetryCommand) {
        when (command) {
            PlaybackRetryCommand.RECONNECT -> onReconnect()
            PlaybackRetryCommand.RETRY_LIVE -> retryLive(viewerRetry = !simpleMode)
            PlaybackRetryCommand.RESUME_RECORDING,
            PlaybackRetryCommand.NONE -> Unit
        }
    }

    val liveAlert = simpleLiveFailure?.first ?: currentAlert
    // ON_STOP hands the continuation to the runtime. Only a pause without a stop needs this retry.
    var abandonedWhileStarted by remember(simpleMode, currentChannelId, requestState.liveRequestToken) {
        mutableStateOf<Int?>(null)
    }
    SideEffect { if (requestPresented) abandonedWhileStarted = null }
    val simpleRetry = rememberSimpleRetry(
        owner = Triple(simpleMode, currentChannelId, requestState.liveRequestToken),
        // An open panel covers the message, but the countdown behind it keeps running.
        enabled = simpleMode && requestState.screenActive && genuineRecovery,
        inProgress = (currentSession != null && runtimeState.playbackState is AppPlaybackState.Starting &&
            currentSubscriptionFailure == null) ||
            (connectionUiState == ConnectionUiState.Connecting &&
                observation.sessionState != SessionState.Disconnected) ||
            connectionUiState == ConnectionUiState.SyncingChannels,
        presented = requestPresented,
        resumeAbandoned = abandonedWhileStarted == requestState.screenStarts && requestState.screenActive &&
            !requestPresented,
    ) { viewerRetry, stillOwned ->
        if (layerState.recordingStartInstalling) return@rememberSimpleRetry
        abandonedWhileStarted = null
        val request = requestState.liveRequestToken
        val started = requestState.screenStarts
        when {
            serverWait.presentation is MainStartupPresentation.Actionable ||
                (currentAlert as? LivePlayerAlert.Error)?.retry == PlaybackRetryCommand.RECONNECT ->
                onSimpleReconnect { stillOwned() && !playerClose.requested && !layerState.recordingStartInstalling }
            else -> {
                val result = playbackRuntime.retrySimpleLive(currentChannelId, viewerRetry) {
                    stillOwned() && request == requestState.liveRequestToken && !playerClose.requested &&
                        !layerState.recordingStartInstalling
                }
                val requestCurrent = request == requestState.liveRequestToken && !playerClose.requested
                if (requestCurrent && requestState.screenActive && started == requestState.screenStarts && !stillOwned() && result?.isStarted != true) {
                    abandonedWhileStarted = started
                }
            }
        }
    }

    LaunchedEffect(
        runtimeState.connState, requestState.screenActive, runtimeState.videoPresentation.channelStartAtMillis,
        serverWait.waitingForFirstSession,
    ) {
        // Entry/resume recovery belongs to its start, not the mid-picture loss path.
        if (runtimeState.videoPresentation.channelStartAtMillis != null) {
            requestState.connectionLost = false
            return@LaunchedEffect
        }
        if (serverWait.waitingForFirstSession && playbackRuntime.activeTarget.value == null) return@LaunchedEffect
        if (!requestState.screenActive ||
            screenEntry == null) return@LaunchedEffect

        when (runtimeState.connState) {
            is ConnectionState.Connected -> {
                if (requestState.connectionLost) {
                    requestState.connectionLost = false
                    layerState.showControls()

                    retryLive(viewerRetry = false)
                    if (requestState.restoreToLiveAfterReconnect) {
                        timelineState.showFeedback(timeshiftReconnectLiveText)
                        requestState.restoreToLiveAfterReconnect = false
                    }
                }
            }

            is ConnectionState.Connecting,
            is ConnectionState.Disconnected,
            is ConnectionState.Error -> {
                if (!requestState.connectionLost) {
                    val previousLastPlayedChannelId = requestState.lastPlayedChannelId
                    val previousRestoreToLive = requestState.restoreToLiveAfterReconnect
                    requestState.connectionLost = true
                    val timeshift = effectiveTimeshiftState()
                    requestState.restoreToLiveAfterReconnect = timeshift.available && timeshift.timingKnown &&
                        !timeshiftPositionPresentation(timeshift).atLiveEdge
                    requestState.lastPlayedChannelId = null
                    // Publish loss before suspending, so a Connected re-key still recovers it.
                    if (videoPlayerViewModel.stopAfterLoss(unlessChannelStarting = true) == null) {
                        requestState.connectionLost = false
                        requestState.restoreToLiveAfterReconnect = previousRestoreToLive
                        requestState.lastPlayedChannelId = previousLastPlayedChannelId
                        return@LaunchedEffect
                    }
                    layerState.showControls()
                }
            }
        }
    }

    // No chrome exists under startup until its first picture is delivered.
    // Focus and Back wait for the reveal to end; startup consumes its keys.
    val rootFocusEffect: @Composable () -> Unit = {
        PlayerRootFocusEffect(currentForegroundLayer(), rootFocus)
    }
    if (contentAllowed) rootFocusEffect()

    // The session went away under the wait (connecting or its failure): the panels and number
    // entry drawn above its surface close in the same frame, before another key arrives, so
    // nothing hidden under the wait still owns Back or keys.
    val waitWithoutSession = serverWait.presentation.let {
        it != null &&
            (it as? MainStartupPresentation.Passive)?.messageKind != MainStartupMessageKind.STARTING_TELEVISION
    }
    SideEffect {
        if (!waitWithoutSession) return@SideEffect
        if (layerState.scheduleOpen) layerState.closeSchedule(showControls = false)
        if (layerState.recordingsOpen) layerState.closeRecordings(showControls = false)
        if (layerState.core.infoOpen) layerState.closeInfo()
        if (layerState.core.optionsPage != null) layerState.core.closeOptions()
        if (remoteKeys.channelNumberInput.isNotEmpty()) remoteKeys.channelNumberInput = ""
    }
    val recordingReturnWaits = waitWithoutSession || currentSession == null
    LaunchedEffect(returningToRecording, recordingReturnWaits) {
        if (returningToRecording == null) return@LaunchedEffect
        if (simpleMode && viewingPolicy.recordings) {
            // The wait would close the list again; the return opens it once the channel can show.
            if (recordingReturnWaits) return@LaunchedEffect
            layerState.openRecordings(returningToRecording)
        }
        onRecordingReturnConsumed()
    }
    val scheduleEntry: @Composable () -> Unit = {
        LaunchedEffect(scheduleEntryRequestId) {
            if (scheduleEntryRequestId == null) return@LaunchedEffect
            if (simpleMode && !waitWithoutSession) {
                layerState.toggleSchedule(currentForegroundLayer(), prepare = ::prepareSchedule)
            }
            onScheduleEntryConsumed()
        }
    }
    scheduleEntry()

    val handlePlaybackBack: () -> Unit = handle@{
        if (layerState.recordingStartInstalling) return@handle
        val context = currentPlayerForegroundContext()
        // A panel still open under the connected wait, or its number entry, takes Back first.
        if (serverWait.presentation is MainStartupPresentation.Passive &&
            !layerState.scheduleOpen && !layerState.recordingsOpen && remoteKeys.channelNumberInput.isEmpty()
        ) {
            playerClose.close()
            return@handle
        }
        val action = playerBackAction(
            surface = PlayerSurface.LIVE,
            context = context,
            // The Banner as drawn: a failed tune replaces it with the centre message.
            bannerVisible = layerState.core.chrome.bannerVisible && !channelUnavailable,
        )
        if (!layerState.core.applyBackAction(action)) when (action) {
            PlayerBackAction.DISMISS_CONFIRMATION ->
                if (programmeActions.confirmation != null) dismissRecordingDialog()
                    else layerState.dismissConfirmation()
            PlayerBackAction.CLOSE_INFO ->
                closeInfo()
            PlayerBackAction.CLOSE_SCHEDULE -> layerState.closeSchedule()
            PlayerBackAction.CLOSE_RECORDINGS -> layerState.closeRecordings()
            PlayerBackAction.CLEAR_NUMBER_ENTRY -> remoteKeys.channelNumberInput = ""
            PlayerBackAction.CLOSE_CHANNEL_DRAWER -> layerState.dismissChannelDrawer()
            PlayerBackAction.CLOSE_PLAYER -> playerClose.close()
            PlayerBackAction.CANCEL_PENDING_SEEK -> timelineState.cancelPendingSeek()
            PlayerBackAction.DISMISS_SEEK_FEEDBACK ->
                timelineState.dismissDispatchedFeedback()
            else -> Unit
        }
    }
    if (contentAllowed) PlayerBackHandler(handlePlaybackBack)

    val backCycle = remember { PlayerBackKeyCycle() }
    val activityKeyCycleOwner = at.bernhardberger.tvhplayer.ui.startup.LocalMainStartupKeyCycleOwner.current
    val playerModals = remember { mutableStateListOf<PlayerModalBackOwner>() }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher

    @Composable
    fun playerRootModifier(): Modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val keyCode = event.nativeKeyEvent.keyCode
                if ((layerState.recordingStartInstalling || serverWait.presentation != null) &&
                    at.bernhardberger.tvhplayer.ui.startup.startupSystemKey(keyCode)
                ) return@onPreviewKeyEvent false
                if (layerState.recordingStartInstalling) {
                    if (event.type == KeyEventType.KeyDown) {
                        activityKeyCycleOwner?.consumeUntilUp(keyCode)
                    }
                    return@onPreviewKeyEvent true
                }
                val foregroundContext = currentPlayerForegroundContext()
                val foregroundLayer = playerForegroundLayer(foregroundContext)
                if (event.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN) layerState.core.onKeyDown()
                if (backCycle.intercept(event,
                        holdAllowed = contentAllowed &&
                            playerBackHoldAllowed(
                                foregroundLayer, simpleMode,
                                layerState.core.chrome.bannerVisible && !channelUnavailable,
                            ) && playerModals.isEmpty(),
                        onBack = {
                            val modalBack = playerModals.isNotEmpty() ||
                                layerState.core.infoOpen || layerState.scheduleOpen
                            if (!contentAllowed || modalBack) {
                                backDispatcher?.onBackPressed()
                            }
                            else handlePlaybackBack()
                        }, stopAndClose = stopAndClose,
                        activityKeyCycleOwner = activityKeyCycleOwner,
                        backOwner = playerModals.lastOrNull() ?: (foregroundLayer to when (foregroundLayer) {
                            PlayerForegroundLayer.INFO -> remoteKeys.infoRailChannelId ?: currentChannelId
                            PlayerForegroundLayer.SCHEDULE -> layerState.scheduleDetails?.id ?: currentChannelId
                            PlayerForegroundLayer.OPTIONS_DETAIL, PlayerForegroundLayer.OPTIONS_QUICK_LIST -> layerState.core.optionsPage
                            else -> null
                        }))) return@onPreviewKeyEvent true
                val numberEntryPending = remoteKeys.channelNumberInput.isNotEmpty()
                if (serverWait.consumesKey(event, layerState, numberEntryPending)) return@onPreviewKeyEvent true
                if (simpleMode && keyCode == AndroidKeyEvent.KEYCODE_MEDIA_STOP) return@onPreviewKeyEvent true
                if (simpleMode && viewingPolicy.recordings &&
                    layerState.handleRecordingsKey(event, foregroundLayer, ::prepareSchedule)
                ) return@onPreviewKeyEvent true
                layerState.handleScheduleKey(event, foregroundLayer, ::prepareSchedule, guideOpensSchedule = simpleMode)
                    ?.let { return@onPreviewKeyEvent it }
                if (layerState.core.infoOpen || foregroundContext.confirmationVisible || layerState.recordingsOpen) {
                    if (layerState.core.consumesRevealingKey(event)) return@onPreviewKeyEvent true
                    // Details owns navigation; no playback or options key
                    // (including Left-as-Back in the other panels) reaches the player underneath.
                    return@onPreviewKeyEvent when (event.key) {
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back -> false
                        else -> true
                    }
                }
                if (handlePlayerStopKeyWithoutTarget(
                        event = event,
                        hasActiveTarget = playbackRuntime.activeTarget.value != null,
                        beginKeyCycle = layerState.core::beginOpeningKeyCycle,
                        stopAndClose = stopAndClose,
                    )
                ) {
                    return@onPreviewKeyEvent true
                }
                val timeshiftAvailable = effectiveTimeshiftState().available
                val recordObservation = if (viewingPolicy.recordings && keyCode == AndroidKeyEvent.KEYCODE_MEDIA_RECORD) {
                    observationForAction() ?: return@onPreviewKeyEvent true
                } else null
                val targetProgramme = recordObservation?.let(::currentInfoEvent)
                val recordEntry = targetProgramme?.let { recordObservation?.dvrEntryForEvent(it) }
                val keyContext = PlayerKeyContext(
                    surface = PlayerSurface.LIVE,
                    controlsVisible = layerState.core.chrome.controlsVisible,
                    seekbarFocused = layerState.core.chrome.controlsVisible &&
                        remoteKeys.lastChromeControl == "player-seekbar",
                    timeshiftAvailable = timeshiftAvailable,
                    optionsOpen = layerState.core.optionsPage != null,
                    infoOpen = layerState.core.infoOpen,
                    drawerOpen = foregroundContext.channelDrawerVisible,
                    confirmationOpen = foregroundLayer == PlayerForegroundLayer.CONFIRMATION,
                    livePause = livePauseAvailability,
                    scrubbing = timelineState.scrubSpeed != 0,
                    programmeRecording = recordEntry?.state in LiveRecordStates,
                    recordEnabled = viewingPolicy.recordings,
                )
                val dedicatedAction = playerKeyAction(keyContext, keyCode)
                if (keyCode == AndroidKeyEvent.KEYCODE_MEDIA_RECORD && dedicatedAction == PlayerKeyAction.CONSUME) {
                    return@onPreviewKeyEvent true
                }
                if (dedicatedAction in listOf(PlayerKeyAction.SCRUB_BACK, PlayerKeyAction.SCRUB_FORWARD) ||
                    (dedicatedAction == PlayerKeyAction.PEEK_BANNER && keyCode in listOf(
                        AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, AndroidKeyEvent.KEYCODE_MEDIA_REWIND))) {
                    val direction = if (keyCode == AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 1 else -1
                    if (dedicatedAction == PlayerKeyAction.PEEK_BANNER) {
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                            if (livePauseUnavailable(livePauseAvailability)) showPauseUnavailable()
                            layerState.core.chrome.peekBanner()
                        }
                    } else if (event.type == KeyEventType.KeyDown) {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            remoteKeys.scrubKeyCode = keyCode
                            remoteKeys.scrubKeyHeld = false
                        } else if (remoteKeys.scrubKeyCode == keyCode) {
                            remoteKeys.scrubKeyHeld = true
                            queueTimeshiftSeek(playbackSeekStepMs(direction, event.nativeKeyEvent.repeatCount))
                            layerState.core.chrome.peekBanner()
                        }
                    } else if (event.type == KeyEventType.KeyUp && remoteKeys.scrubKeyCode == keyCode) {
                        remoteKeys.scrubKeyCode = null
                        if (!remoteKeys.scrubKeyHeld && !event.nativeKeyEvent.isCanceled) {
                            timelineState.startScrub(direction)
                            queueScrubSeek(effectiveTimeshiftState(), direction.toLong())
                            layerState.core.chrome.peekBanner()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                val simpleRecoveryNavigation = simpleMode && foregroundLayer == PlayerForegroundLayer.RECOVERY &&
                    (ChannelNavigation.digitForKeyCode(keyCode) != null ||
                        ChannelNavigation.directionForKeyCode(keyCode) != null ||
                        dedicatedAction == PlayerKeyAction.OPEN_CHANNELS ||
                        remoteKeys.channelNumberInput.isNotEmpty())
                if (simpleRecoveryNavigation) {
                    // Past the overlay's guards, a release must not act a second time.
                    if (layerState.core.consumesRevealingKey(event)) return@onPreviewKeyEvent true
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                } else layerState.core.handleOverlayKey(
                    event = event,
                    keyContext = keyContext,
                    foregroundLayer = foregroundLayer,
                    quickListAvailable = runtimeState.playingLiveChannelId == currentChannelId && !channelUnavailable &&
                        playbackRuntime.isQuickListTargetCurrent(runtimeState.videoPresentation.epoch),
                    onBack = handlePlaybackBack,
                    onOptionsOpened = ::optionsOpenedFromKey,
                )?.let { return@onPreviewKeyEvent it }

                val mediaAction = mediaPlaybackAction(
                    keyCode = event.nativeKeyEvent.keyCode,
                    playKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PLAY,
                    pauseKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PAUSE,
                    toggleKeyCode = AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                )
                if (mediaAction != MediaPlaybackAction.NONE) {
                    if (timelineState.scrubSpeed != 0) {
                        layerState.core.beginOpeningKeyCycle(keyCode)
                        commitScrub()
                        return@onPreviewKeyEvent true
                    }
                    if (!layerState.core.chrome.controlsVisible) {
                        layerState.core.beginOpeningKeyCycle(keyCode)
                        if (livePauseAccepted(timeshiftAvailable, livePauseAvailability)) {
                            dispatchPlaybackAction(MediaPlaybackAction.TOGGLE)
                        } else if (livePauseUnavailable(livePauseAvailability)) showPauseUnavailable()
                        layerState.core.chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    when (liveMediaKeyAction(timeshiftAvailable, livePauseAvailability)) {
                        LiveMediaKeyAction.DISPATCH -> {
                            layerState.core.beginOpeningKeyCycle(keyCode)
                            dispatchPlaybackAction(mediaAction)
                            layerState.showControls()
                            return@onPreviewKeyEvent true
                        }
                        LiveMediaKeyAction.REVEAL_WITH_REASON -> {
                            layerState.core.beginOpeningKeyCycle(keyCode)
                            showPauseUnavailable()
                            layerState.showControls()
                            return@onPreviewKeyEvent true
                        }
                        LiveMediaKeyAction.PASS_THROUGH -> Unit
                    }
                }

                ChannelNavigation.digitForKeyCode(event.nativeKeyEvent.keyCode)?.let { digit ->
                    remoteKeys.zapKeyUptime = profileZapKey(event.nativeKeyEvent)
                    if (event.nativeKeyEvent.repeatCount == 0) {
                        remoteKeys.channelNumberCommitted = false
                        remoteKeys.channelNumberInput = ChannelNavigation.appendDigit(
                            remoteKeys.channelNumberInput, digit, channelNumberDigits,
                        )
                    }
                    return@onPreviewKeyEvent true
                }

                ChannelNavigation.directionForKeyCode(event.nativeKeyEvent.keyCode)?.let { direction ->
                    remoteKeys.zapKeyUptime = profileZapKey(event.nativeKeyEvent)
                    remoteKeys.channelNumberInput = ""
                    when (playbackChannelKeyAction(
                        railBrowsesChannelKeys = foregroundLayer == PlayerForegroundLayer.CHANNEL_DRAWER,
                    )) {
                        ChannelKeyAction.TUNE ->
                            return@onPreviewKeyEvent tuneAdjacentChannel(direction, event.nativeKeyEvent.eventTime,
                                repeat = event.nativeKeyEvent.repeatCount > 0)
                        ChannelKeyAction.BROWSE_LIST -> Unit
                    }
                }

                if (remoteKeys.channelNumberInput.isNotEmpty()) {
                    return@onPreviewKeyEvent when (event.key) {
                        Key.Enter,
                        Key.NumPadEnter,
                        Key.DirectionCenter -> {
                            layerState.core.beginOpeningKeyCycle(keyCode)
                            // Not playable yet: the entry stays pending for the digit timer.
                            channelNumberEntryReadiness == ChannelNumberEntryReadiness.NOT_READY ||
                                tuneEnteredChannel()
                        }
                        else -> false
                    }
                }

                if (foregroundContext.channelDrawerVisible) {
                    return@onPreviewKeyEvent false
                }

                val keyAction = playerKeyAction(keyContext, keyCode = keyCode)
                if (playerKeyActionStartsOpeningCycle(keyAction)) {
                    layerState.core.beginOpeningKeyCycle(keyCode)
                }
                when (keyAction) {
                    PlayerKeyAction.COMMIT_SCRUB -> {
                        layerState.core.beginOpeningKeyCycle(keyCode)
                        commitScrub()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.SCHEDULE_PROGRAMME -> {
                        if (timelineState.scrubSpeed != 0) commitScrub()
                        layerState.core.beginOpeningKeyCycle(keyCode)
                        if (recordObservation != null) recordProgramme(targetProgramme, recordObservation)
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.OPEN_RECORDING_INFO -> {
                        val wasScrubbing = timelineState.scrubSpeed != 0
                        if (wasScrubbing) commitScrub()
                        if (simpleMode) {
                            if (recordObservation != null) {
                                recordProgramme(
                                    targetProgramme, recordObservation, confirmExisting = true, fromKey = true)
                            }
                            return@onPreviewKeyEvent true
                        }
                        val initialAction = if (recordEntry?.state == DvrEntryState.SCHEDULED)
                            BrowseContextAction.CANCEL else BrowseContextAction.STOP
                        openInfo(fromKey = true)
                        programmeActions.infoPinnedEventId = targetProgramme?.id.takeIf { wasScrubbing }
                        remoteKeys.infoInitialAction = initialAction
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.SCRUB_BACK,
                    PlayerKeyAction.SCRUB_FORWARD,
                    PlayerKeyAction.CONSUME -> return@onPreviewKeyEvent true
                    PlayerKeyAction.DISMISS_OVERLAY_ONLY -> {
                        when {
                            layerState.core.infoOpen -> {
                                closeInfo()
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent true
                        }
                    }
                    PlayerKeyAction.REVEAL_CONTROLS -> {
                        if (timelineState.seekPending) timelineState.commitPendingSeek()
                        // Either direction peeks controls without activating the newly focused action.
                        layerState.core.restoreInfoFocus = false
                        layerState.showControls()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE -> {
                        dispatchPlaybackAction(MediaPlaybackAction.TOGGLE)
                        // Pausing shows the Banner, not the controls, so Left/Right keep stepping.
                        layerState.core.chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.PEEK_BANNER -> {
                        if (livePauseUnavailable(livePauseAvailability)) showPauseUnavailable()
                        layerState.core.chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.OPEN_CHANNELS -> {
                        openChannelDrawer(fromKey = true)
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.OPEN_INFO -> {
                        openInfo(fromKey = true)
                        return@onPreviewKeyEvent true
                    }
                    // Options keys are decided before the overlays above can claim them.
                    PlayerKeyAction.OPEN_OPTIONS -> Unit
                    PlayerKeyAction.SEEK_BACK -> {
                        queueTimeshiftSeek(playbackSeekStepMs(-1, event.nativeKeyEvent.repeatCount))
                        // A quick step on the hidden player shows its preview in the Banner.
                        layerState.core.chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.SEEK_FORWARD -> {
                        queueTimeshiftSeek(playbackSeekStepMs(1, event.nativeKeyEvent.repeatCount))
                        layerState.core.chrome.peekBanner()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.HIDE_CONTROLS -> {
                        layerState.core.chrome.hideControls()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.CLOSE_PLAYER -> {
                        playerClose.close()
                        return@onPreviewKeyEvent true
                    }
                    PlayerKeyAction.PASS_THROUGH -> Unit
                }
                false
            }
            .focusRequester(rootFocus)
            .livePlayerRoot(stringResource(R.string.player_live_tv_surface), contentAllowed)
    if (!contentAllowed &&
        !(requestState.startupOutcomeDelivered && startupTarget != null &&
            requestState.initialStartupTarget == startupTarget)) {
        return
    }
    /**
     * Identifies the bound tune eligible for chrome warmup. Direct runtime reads (flow values
     * and the stopped-intent lookup) aren't Compose state; cancellation relies on re-reading them.
     */
    val tuneWarmupToken = {
        val target = runtimeState.activeTarget as? AppPlaybackTarget.Live
        val epoch = runtimeState.videoPresentation.epoch
        val intent = requestState.liveIntent
        val pending = requestState.requestedLiveSelection
        val allowed = contentAllowed && requestState.screenActive && screenEntry != null && !playerClose.requested
        // The runtime publishes this target and epoch when the tune binds, before the first frame.
        val bound = target?.channelId == currentChannelId && epoch != 0L &&
            playbackRuntime.activeTarget.value == target && playbackRuntime.videoPresentation.value.epoch == epoch
        val ownsTune = pending == null || (intent != null &&
            playbackRuntime.installedLiveTargetEpoch(pending, intent) == epoch)
        val stopped = intent != null && playbackRuntime.isPlaybackIntentStopped(intent)
        Triple(requestState.liveRequestToken, epoch, requestState.screenStarts)
            .takeIf { allowed && bound && ownsTune && !stopped }
    }
    @Composable
    fun PlayerContent() {
    val rootModifier = playerRootModifier()
    val onPickChannel: (Channel) -> Boolean = { tuneChannel(it, 0L) }
    val onTogglePause = { dispatchPlaybackAction(MediaPlaybackAction.TOGGLE) }
    val onRecoveryRetry: (PlaybackRetryCommand) -> Unit = { dispatchRecoveryRetry(it) }
    // The digits shown in the top identity's place; empty while another layer covers the entry.
    val numberEntry = remoteKeys.channelNumberInput
        .takeIf { it.isNotEmpty() && currentForegroundLayer() == PlayerForegroundLayer.NUMBER_ENTRY }.orEmpty()
    val compactTuning = busyStatus == PlayerBusyStatus.TUNING && statusPresentation == PlaybackStatusPresentation.COMPACT_TUNING
    val recordingChannelIds by remember(observationState, liveClock) {
        derivedStateOf(structuralEqualityPolicy()) { activeRecordingChannelIds(observation.dvrEntries(), liveClock()) }
    }
    val chromeState = playerStateCell(paused = livePaused)
    val currentChannel by remember(observationState, currentChannelId) {
        derivedStateOf(structuralEqualityPolicy()) { observation.channel(currentChannelId) }
    }
    @Composable
    fun chromeContent(
        nowSec: Long,
        timeshift: AppTimeshiftState,
        displayedWindow: ProgrammeWindow?,
        visible: Boolean,
    ): PlayerChromeContent {
    val programmes = remember(observationState, currentChannelId, nowSec, timeshift, displayedWindow, liveStart,
        channelUnavailable, timelineState) {
        derivedStateOf(structuralEqualityPolicy()) {
            val source = observation
            val nextEvent = source.nextEvent(currentChannelId, kotlin.time.Instant.fromEpochSeconds(nowSec))
            // A slot window (no programme at the position) is an axis only: it has no Next line.
            val next = displayedNextEvent(visibleSeekPreview != null, displayedWindow,
                timeshift, nextEvent, liveStart, programme.nowEvent) { source.nextEvent(currentChannelId, it) }
            programme.infoEvent.takeUnless { channelUnavailable } to next.takeUnless { channelUnavailable }
        }
    }
    val (controlsEvent, controlsNext) = if (visible) programmes.value else Snapshot.withoutReadObservation {
        programmes.value
    }
    val nowMark = remember(observationState, controlsEvent) {
        derivedStateOf(PlayerRecordingMarkPolicy) { observation.runningRecordingForEvent(controlsEvent) }
    }
    val nextMark = remember(observationState, controlsNext) {
        derivedStateOf(PlayerRecordingMarkPolicy) { observation.nextRecordingForEvent(controlsNext) }
    }
    val nowRecording = if (visible) nowMark.value else Snapshot.withoutReadObservation { nowMark.value }
    val nextRecording = if (visible) nextMark.value else Snapshot.withoutReadObservation { nextMark.value }
    val channelRecording = if (visible) currentChannelId in recordingChannelIds else Snapshot.withoutReadObservation {
        currentChannelId in recordingChannelIds
    }
    val unavailableTitle = stringResource(R.string.no_epg)
    return PlayerChromeContent(
        clockSec = wallClockMinute(nowSec),
        state = chromeState,
        info = liveInfoBarData(
            resources = androidx.compose.ui.platform.LocalContext.current.resources,
            channelNumber = currentChannelNumber(),
            channelName = currentChannelName,
            event = controlsEvent,
            next = controlsNext,
            nowSec = nowSec,
            unavailableTitle = unavailableTitle,
            nowRecording = nowRecording,
            nextRecording = nextRecording,
        ),
        channelRecording = channelRecording,
        badges = trackGlance.badges,
        picon = currentChannel?.icon,
        // The info bar's artwork tile.
        artwork = controlsEvent?.let(::programmeArtwork),
        channelId = currentChannelId,
    )
    }
    Box(modifier = rootModifier) {
        val foregroundContext = currentPlayerForegroundContext()
        val foregroundLayer = playerForegroundLayer(foregroundContext)
        val chromeLayer = playerChromeLayer(foregroundContext)
        // A quick step's preview plays inside the Banner; the pending or dispatched seek is its own layer.
        val bannerSeekPreview = visibleSeekPreview?.takeIf {
            foregroundLayer == PlayerForegroundLayer.PENDING_SEEK_PREVIEW ||
                foregroundLayer == PlayerForegroundLayer.DISPATCHED_SEEK_PREVIEW
        }
        // A pending or dispatched step holds the Banner up after its own timer ran out.
        val bannerShown = bannerSeekPreview != null ||
            (layerState.core.chrome.bannerVisible && chromeLayer == PlayerForegroundLayer.NONE)
        val channelRailOpen = foregroundLayer == PlayerForegroundLayer.CHANNEL_DRAWER
        // The channel drawer opens with the controls; the page's own Info never holds them here (no details).
        val controlsLayerShown = chromeLayer == PlayerForegroundLayer.CONTROLS || channelRailOpen
        val chromePanelOpen = layerState.core.optionsPage != null || layerState.core.infoOpen ||
            layerState.scheduleOpen || layerState.recordingsOpen || foregroundContext.confirmationVisible
        // The lower chrome's mode, for the chrome itself and for the Stats card under it.
        fun lowerChromeMode(keepControls: Boolean) = playerChromeMode(
            controls = controlsLayerShown || keepControls,
            banner = !channelUnavailable && bannerShown,
            stepPreview = bannerSeekPreview != null,
        )
        // Passive diagnostics sit below all chrome and foreground panels; while the channel is unavailable the
        // channel message carries their text instead, whatever layer is open. The channel drawer's browse surface
        // takes the card's place. While the lower chrome is drawn the debug level draws the stream path card only.
        val diagnostics: @Composable () -> Unit = {
            val visible = statsLevel.enabled && foregroundLayer != PlayerForegroundLayer.RECOVERY &&
                !channelUnavailable && !channelRailOpen
            LivePlayerDiagnostics(
                viewModel = videoPlayerViewModel,
                // PlayerPage keeps the controls only while its details compose; this page has none (details = null).
                level = presentedStatsLevel(statsLevel,
                    lowerChromeMode(keepControls = false) != PlayerChromeMode.HIDDEN && !chromePanelOpen),
                visible = visible,
                accessible = foregroundLayer == PlayerForegroundLayer.NONE,
                targetKey = currentChannelId,
                aspectRatio = targetAspect.mode,
                timeshiftState = if (visible) effectiveTimeshiftState() else Snapshot.withoutReadObservation {
                    effectiveTimeshiftState()
                },
                playbackRuntime = playbackRuntime,
                raster = trackGlance.badges.firstOrNull { it.kind == GlanceBadgeKind.RASTER }?.value,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin, top = 100.dp),
            )
        }
        diagnostics()
        // Trial: Down from the action row opens the channel rows below on the playing channel, so
        // closing returns to the action it came from.
        val openRailFromActions: () -> Unit = {
            layerState.core.beginOpeningKeyCycle(AndroidKeyEvent.KEYCODE_DPAD_DOWN)
            if (currentForegroundLayer() != PlayerForegroundLayer.CHANNEL_DRAWER) openChannelDrawer()
        }
        // The page's strip and the detached rail outlive the controls' exit.
        val quickZap = rememberQuickZapRail(expanded = layerState.channelRailPresented, detached = true)
        val playerControls: @Composable (Boolean) -> Unit = { keepControls ->
        val previewId = visibleSeekPreview?.id
        val onStepAnnounced = remember(timelineState, previewId) {
            { previewId?.let(timelineState::stepAnnounced); Unit }
        }
        // The same availability as the options sheet's quick lists the buttons open.
        val trackButtons = rememberPlayerTrackButtons(
            player, available = !channelFailed && runtimeState.playingLiveChannelId == currentChannelId)
        val controlsShown = controlsLayerShown || keepControls
        val peeks = channels.isNotEmpty()
        val controlsDecoration = remember(quickZap, peeks) {
            @Composable { actionsAlpha: () -> Float, controls: @Composable () -> Unit ->
                // Below the controls, the rail's cards hint at what Down opens.
                QuickZapControls(quickZap, peek = actionsAlpha.takeIf { peeks }, controls = controls)
            }
        }
        val latestRecord by rememberUpdatedState<() -> Unit> {
            observationForAction()?.let { opening ->
                recordProgramme(currentInfoEvent(opening), opening, confirmExisting = true)
            }
        }
        val latestInfo by rememberUpdatedState<() -> Unit> { openInfo() }
        // Retained actions resolve fresh data only for the session that rendered them.
        val onRecord = remember(currentSession) {
            { if (observationForAction() != null) latestRecord() }
        }
        val onInfo = remember(currentSession) {
            { if (observationForAction() != null) latestInfo() }
        }
        val mode = lowerChromeMode(keepControls)
        // Keep the retained layout warm without subscribing to frame data while it is hidden.
        val chromeVisible = mode != PlayerChromeMode.HIDDEN && !chromePanelOpen
        val scheduleSnapshot = remember(observationState) {
            derivedStateOf(referentialEqualityPolicy()) { observation.epgSnapshotForDisplay }
        }
        val nowSec = if (chromeVisible) liveClock() else Snapshot.withoutReadObservation(liveClock)
        val timeshift = if (chromeVisible) effectiveTimeshiftState() else Snapshot.withoutReadObservation {
            effectiveTimeshiftState()
        }
        val (committedWindow, displayedWindow) = if (chromeVisible) programme.windows
            else Snapshot.withoutReadObservation { programme.windows }
        val liveRecordState = remember(observationState, currentChannelId, timelineState, liveStart) {
            derivedStateOf(structuralEqualityPolicy()) {
                programme.infoEvent?.let(observation::dvrEntryForEvent)?.takeUnless(::recordingWasRemoved)
                    ?.state?.takeIf { it in LiveRecordStates }
            }
        }
        PlayerChrome(
            mode = mode,
            content = chromeContent(nowSec, timeshift, displayedWindow, chromeVisible),
            timeline = PlayerChromeTimeline.Live(
                timeshift = visibleSeekPreview?.let {
                    projectedTimeshiftState(timeshift, it.decision.targetMs)
                } ?: timeshift,
                nowSec = nowSec,
                programme = programme.nowEvent.takeUnless { channelUnavailable },
                committedTimeshift = timeshift,
                timeshiftExpected = timeshift.available ||
                    livePauseAvailability == at.bernhardberger.tvhplayer.playback.LivePauseAvailability.STARTING ||
                    livePauseAvailability == at.bernhardberger.tvhplayer.playback.LivePauseAvailability.READY,
                committedWindow = committedWindow,
                programmeWindow = displayedWindow,
                previewing = visibleSeekPreview != null,
                step = bannerSeekPreview?.decision,
                stepDeltaMs = visibleSeekPreview?.decision?.deltaMs,
                stepSettled = visibleSeekPreview?.dispatched == true,
                onStepAnnounced = onStepAnnounced,
                stepId = previewId,
                scrubSpeed = timelineState.scrubSpeed,
                liveStart = liveStart,
                liveAvailable = !channelUnavailable,
                feedback = timelineState.feedback,
                feedbackIsError = timelineState.feedbackIsError,
                motionKey = currentChannelId to requestState.liveRequestToken,
                tuning = compactTuning,
            ),
            actions = PlayerChromeActions(
                // Under number entry the controls stay up, but the root takes the keys.
                active = layerState.core.chrome.controlsVisible && layerState.core.optionsPage == null && !layerState.core.infoOpen &&
                    foregroundLayer != PlayerForegroundLayer.NUMBER_ENTRY && !foregroundContext.confirmationVisible &&
                    !layerState.recordingsOpen,
                paused = !livePlayWhenReady(runtimeState.livePauseState, playWhenReady),
                livePause = livePauseAvailability,
                restoreFocus = when {
                    remoteKeys.infoReturnAction != null && !layerState.core.infoOpen -> remoteKeys.infoReturnAction
                    layerState.core.restoreInfoFocus -> "player-info"
                    layerState.core.restoreOptionsFocus -> "player-settings"
                    remoteKeys.numberEntryReturnAction != null -> remoteKeys.numberEntryReturnAction
                    else -> layerState.core.restoreControl
                },
                tracks = trackButtons,
                showPause = viewingPolicy.pauseAndRewind,
                showStop = !simpleMode,
                onGuide = if (simpleMode && viewingPolicy.guide) {
                    { onShowGuide(currentChannelId, programme.nowEvent) }
                } else null,
                onRecordings = if (simpleMode && viewingPolicy.recordings && onPlayFromRecordings != null) {
                    { layerState.openRecordings() }
                } else null,
            ),
            entry = layerState.core.chrome.controlsEntry,
            panelOpen = chromePanelOpen,
            numberEntryShown = numberEntry.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            onTogglePause = onTogglePause,
            onPauseUnavailable = { showPauseUnavailable() },
            onSeek = queueTimeshiftSeek,
            onCommitSeek = timelineState::commitPendingSeek,
            onStop = stopAndClose,
            onRecord = onRecord.takeIf { viewingPolicy.recordings },
            recordState = if (chromeVisible) liveRecordState.value else Snapshot.withoutReadObservation {
                liveRecordState.value
            },
            onInfo = onInfo,
            onSchedule = {
                prepareSchedule()
                layerState.openSchedule()
            },
            scheduleAvailable = rememberScheduleAvailable(
                if (chromeVisible) scheduleSnapshot.value else Snapshot.withoutReadObservation {
                    scheduleSnapshot.value
                },
                currentChannelId, nowSec,
            ) || simpleMode,
            onOptions = layerState.core::openOptions,
            onAudioList = layerState.core::showAudioPicker,
            onInteraction = layerState.core.chrome::onUserInteraction,
            onActionFocused = {
                layerState.onActionFocused(it)
                if (returningFromGuide && it == "player-guide") onGuideReturnConsumed()
            },
            onControlFocused = { remoteKeys.lastChromeControl = it },
            onFocusRestored = {
                remoteKeys.infoReturnAction = null
                remoteKeys.numberEntryReturnAction = null
                layerState.core.onFocusRestored()
            },
            onDownFromActions = openRailFromActions,
            downHint = stringResource(R.string.nav_channels),
            decorationCoversControls = channelRailOpen,
            controlsDecoration = controlsDecoration,
            tuneWarmupToken = tuneWarmupToken,
        )
        val railPreview = remember(quickZap, liveClock, observationState, channels, channelBrowser) {
            @Composable {
                val previewNowSec = quickZap.clock(liveClock)()
                val active = LocalQuickZapRailActive.current
                val selectedChannel = rememberQuickZapPreviewChannel(
                    channels, active, scrolling = active && channelBrowser.scrolling,
                ) { selectedId }
                val data = rememberLastShown(if (active) {
                    remember(observationState, selectedChannel, previewNowSec) {
                        derivedStateOf(structuralEqualityPolicy()) {
                            val at = kotlin.time.Instant.fromEpochSeconds(previewNowSec)
                            Triple(
                                selectedChannel,
                                selectedChannel?.let { observation.eventAt(it.id, at) },
                                selectedChannel?.let { observation.nextEvent(it.id, at) },
                            )
                        }
                    }.value
                } else null)
                val (previewChannel, previewEvent, previewNext) = data ?: Triple(null, null, null)
                val marks = rememberLastShown(if (active) {
                    val nowRecording = remember(observationState, previewEvent) {
                        derivedStateOf(PlayerRecordingMarkPolicy) {
                            previewEvent?.let { observation.runningRecordingForEvent(it) }
                        }
                    }.value
                    val nextRecording = remember(observationState, previewNext) {
                        derivedStateOf(PlayerRecordingMarkPolicy) {
                            previewNext?.let { observation.nextRecordingForEvent(it) }
                        }
                    }.value
                    nowRecording to nextRecording
                } else null)
                QuickZapTrayPreview(previewChannel,
                    previewEvent,
                    previewNext,
                    previewNowSec,
                    Modifier.padding(horizontal = at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin),
                    nextRecording = marks?.second,
                    nowRecording = marks?.first)
            }
        }
        QuickZapRail(
            quickZap,
            // The rows' saved logos are those of the observation their scope was resolved from.
            channelContent = {
                val watching = LocalQuickZapRailActive.current
                ProvideArtworkSession(currentSession, if (currentSession == null) channelScope.observation else null) {
                // Read in the rail, so the controls' show and hide do not recompose the whole player.
                val railNowSec = quickZap.clock(liveClock)
                PlayerChannelBrowser(
                    state = channelBrowser,
                    channels = channels,
                    recentChannels = recentChannels,
                    playingChannelId = currentChannelId,
                    playbackIndicator = channelIndicator(),
                    recordingChannelIds = if (watching) recordingChannelIds
                        else Snapshot.withoutReadObservation { recordingChannelIds },
                    nowSec = railNowSec,
                    nowEvent = { id ->
                        val at = kotlin.time.Instant.fromEpochSeconds(railNowSec())
                        observation.eventAt(id, at)
                    },
                    currentEventForAction = { id ->
                        observationForAction()?.eventAt(id, kotlin.time.Instant.fromEpochSeconds(liveClock()))
                    },
                    runningRecordingForEvent = { event -> observation.runningRecordingForEvent(event) },
                    onFocusChannel = { selectedId = it },
                    onPickChannel = { onPickChannel(it) },
                    onClose = { keyCode ->
                        if (keyCode != null) layerState.core.beginOpeningKeyCycle(keyCode)
                        layerState.dismissChannelDrawer()
                    },
                    onOpenDetails = { channel, _, keyCode ->
                        keyCode?.let(layerState.core::beginOpeningKeyCycle)
                        remoteKeys.infoRailChannelId = channel.id
                        remoteKeys.infoReturnAction = null
                        layerState.core.restoreInfoFocus = false
                        layerState.openInfo()
                    },
                    active = foregroundLayer == PlayerForegroundLayer.CHANNEL_DRAWER,
                    channelsTitle = channelsTitle(),
                )
            } },
            trayBleeds = recentChannels.isNotEmpty(),
            header = { PlayerChannelBrowserHint(channelBrowser, recentChannels.isNotEmpty(), channelsTitle()) },
            preview = railPreview,
            peeks = peeks,
            visible = controlsShown && !chromePanelOpen,
            tuneWarmupToken = tuneWarmupToken,
        )
        // Full recovery and the unavailable message replace even an exiting ring.
        if (!busyBlocked) PlayerBusyIndicator(
            busyStatus, Modifier.align(Alignment.Center), cover = runtimeState.videoPresentation)
        // With the chrome hidden and no Banner, only the paused chip remains.
        val hiddenStatus: @Composable () -> Unit = {
            val state = hiddenChipState(
                chromeState, hidden = foregroundLayer == PlayerForegroundLayer.NONE && !layerState.core.chrome.bannerVisible,
                available = !channelUnavailable,
            )
            // Keep the exit frame's distance, but don't subscribe while the chip is gone.
            val timeshift = if (state == PlayerStateCell.PAUSED) effectiveTimeshiftState()
                else Snapshot.withoutReadObservation { effectiveTimeshiftState() }
            PlayerHiddenStatusChip(
                state = state,
                end = liveBarEnd(liveBehindMs(timeshift, compactTuning, liveStart), end = null),
                modifier = Modifier.align(Alignment.BottomStart).padding(playerHiddenChipPadding()),
            )
        }
        hiddenStatus()
        }
        PlayerPage(
            rail = quickZap,
            chromeIdentityVisible = lowerChromeMode(keepControls = false) != PlayerChromeMode.HIDDEN &&
                !chromePanelOpen,
            numberEntryShown = numberEntry.isNotEmpty(),
            nowPlaying = {
                val nowSec = liveClock()
                NowPlayingStrip(currentChannelId, currentChannelNumber()?.toString(), currentChannelName, currentChannel?.icon,
                    channelsVm.nowEvent(currentChannelId, nowSec), nowSec,
                    playbackIndicator = channelIndicator(),
                    programmeAt = { at -> channelsVm.nowEvent(currentChannelId, at) })
            },
            details = null as Unit?,
            player = playerControls,
        ) { }
        val playerPanels: @Composable () -> Unit = {
        val aspectRatio = targetAspect.mode
        if (layerState.recordingsOpen && onPlayFromRecordings != null) PlayerRecordings(
            observation, { session.observation.value }, layerState.recordingFocus, liveClock(),
            installing = layerState.recordingStartInstalling,
            onClose = layerState::closeRecordings,
            onCancelStart = layerState::cancelRecordingStart,
            onPlay = { selection, start, onFailure ->
                val origin = currentChannelId
                layerState.startRecordingFromList { onInstalling ->
                    if (!onPlayFromRecordings(origin, selection, start, onInstalling)) onFailure()
                }
            },
        )
        if (layerState.scheduleOpen) PlayerChannelSchedule(
            layerState, currentChannelId, currentChannel, observation, { session.observation.value },
            liveClock(), effectiveTimeshiftState(),
            dvrMutationActions, notices, scope, uiSettingsStore, onReconnect,
            onPlay = { id, _ -> channels.firstOrNull { it.id == id }?.let(onPickChannel) },
            onPlayRecording = onPlayRecording, onShowGuide = onShowGuide,
            connectionUiState = connectionUiState, session = session,
            simpleMode = simpleMode,
            simpleShowGuide = viewingPolicy.guide,
            simpleRecordings = viewingPolicy.recordings,
        )
        if (layerState.core.infoOpen && foregroundLayer == PlayerForegroundLayer.INFO) {
            val nowSec = liveClock()
            val detailsChannelId = remoteKeys.infoRailChannelId ?: currentChannelId
            val detailsChannel = channels.firstOrNull { it.id == detailsChannelId }
            val detailsBaseEvent = if (remoteKeys.infoRailChannelId == null) {
                programmeActions.infoPinnedEventId?.let(observation::event)
                    ?: programme.infoEvent.takeIf { programmeActions.infoPinnedEventId == null }
            } else channelsVm.nowEvent(detailsChannelId, nowSec)
            LivePlayerProgrammeDetails(
                event = detailsBaseEvent, channel = detailsChannel, observation = observation,
                currentObservation = { session.observation.value }, nowSec = nowSec,
                mutations = dvrMutationActions, notices = notices, mutationScope = scope,
                initialAction = remoteKeys.infoInitialAction,
                settingsStore = uiSettingsStore,
                onPlay = { id, _ -> channels.firstOrNull { it.id == id }?.let(onPickChannel) },
                onShowGuide = onShowGuide, onClose = ::closeInfo,
                onPlayRecording = onPlayRecording,
                simpleMode = simpleMode,
                simpleShowGuide = viewingPolicy.guide,
                simpleRecordings = viewingPolicy.recordings,
            )
        }
        val confirmation = validRecordConfirmation
        if (foregroundContext.confirmationVisible && confirmation != null) {
            val (programme, mutation, opening) = confirmation
            ConfirmProgrammeActionDialog(
                action = if (mutation is DvrMutationAction.Stop) {
                    ProgrammeAction.STOP_RECORDING
                } else ProgrammeAction.CANCEL_RECORDING,
                event = programme,
                channel = programme.channelId?.let(observation::channel),
                nowSec = liveClock(),
                currentSession = currentSession,
                observation = observation,
                entries = opening.dvrEntriesForEvent(programme),
                configurations = observation.currentDvrConfigurations(),
                signedInUsername = koinInject<AppProfileOwner>().profiles.collectAsStateWithLifecycle()
                    .value.activeProfile()?.accountName(),
                onDismiss = ::dismissRecordingDialog,
                onConfirm = confirm@{
                    if (programmeActions.confirmation !== confirmation) return@confirm
                    val stillCurrent = recordingConfirmationIsCurrent(
                        confirmation, session.observation.value,
                    )
                    dismissRecordingDialog()
                    if (stillCurrent) dvrMutationActions.launchMutation(
                        mutation, opening, { session.observation.value }, liveClock,
                        { uiSettingsStore.settings.first().recordingProfileId },
                        notices, scope, programmeActions.inFlight,
                    )
                },
            )
        }

        PlayerPanelVisibility(
            value = layerState.core.optionsPage?.let { it to layerState.core.optionsQuickList },
            // A quick list applies its focused row when it leaves; that must not wait.
            closesAtOnce = { (_, quick) -> quick },
        ) { (page, _) ->
            val liveOptions = rememberLivePlaybackOptions(
                currentChannelId, currentSession != null, playbackRuntime,
            ) { id ->
                retryLive(viewerRetry = true) { onResult ->
                    playbackRuntime.selectChannelStreamProfile(currentChannelId, id, onResult)
                }
            }
            val audioAutomatic by playbackRuntime.audioAutomatic.collectAsStateWithLifecycle()
            PlaybackOptionsSheet(
                page = page,
                player = player,
                audioAutomatic = audioAutomatic,
                onAutomaticAudio = { playbackRuntime.useAutomaticAudio() },
                subtitlesDefault = liveOptions.subtitlesDefault,
                onDefaultSubtitles = { playbackRuntime.useDefaultSubtitles() },
                onSubtitleSelection = { override, off, epoch -> playbackRuntime.selectSubtitles(override, off, epoch) },
                subtitleLanguage = liveOptions.subtitleLanguage,
                streamProfile = liveOptions.streamProfile,
                tracksResolving =
                    runtimeState.playbackState is AppPlaybackState.Starting ||
                        runtimeState.playbackState is AppPlaybackState.Recovering,
                aspectRatio = aspectRatio,
                statsLevel = statsLevel,
                onPageChange = layerState.core::showOptionsPage,
                quickList = layerState.core.quickList.takeIf { layerState.core.optionsQuickList },
                onQuickListClose = layerState.core::closeQuickList,
                quickListTargetEpoch = runtimeState.videoPresentation.epoch,
                quickListAvailable = !channelFailed && runtimeState.playingLiveChannelId == currentChannelId,
                isQuickListTargetCurrent = { epoch ->
                    playbackRuntime.isQuickListTargetCurrent(epoch) &&
                        videoPlayerViewModel.playingLiveChannelId.value == currentChannelId
                },
                onAudioSelection = { override, epoch -> playbackRuntime.selectAudio(override, epoch) },
                onAspectRatioChange = targetAspect.select,
                onStatsLevelChange = statsStore::setLevel,
                simpleMode = simpleMode,
                onShowLeaveConfirmation = layerState::showConfirmation.takeIf { simpleMode },
                leaveConfirmationVisible = leaveConfirmationVisible,
            )
        }
        if (leaveConfirmationVisible) {
            ConfirmationDialog(
                question = stringResource(R.string.simple_mode_leave_question),
                subject = null,
                sentence = stringResource(R.string.simple_mode_leave_description),
                safe = ConfirmationChoice(stringResource(R.string.simple_mode_stay),
                    AppR.drawable.ic_check, "simple-mode-stay"),
                action = ConfirmationChoice(stringResource(R.string.simple_mode_leave),
                    AppR.drawable.ic_exit_to_app, "simple-mode-leave-confirm"),
                onDismiss = layerState::dismissConfirmation,
                onConfirm = {
                    layerState.dismissConfirmation()
                    onLeaveSimpleMode()
                },
            )
        }

        }
        // Under the panels and number entry: digits open the entry on the connected wait, and a
        // schedule sheet opened from the controls stays open when a return restarts its channel.
        LivePlayerServerWait(
            serverWait, currentChannel, currentChannelName, rootFocus, announceStatus = startupTarget == null,
            freshStart = freshStart, surfaceLayer = true,
        )
        playerPanels()

        PlayerTopIdentitySlot {
            ChannelNumberOverlay(
                number = numberEntry,
                target = channelNumberTarget(),
                maxDigits = channelNumberDigits,
                settles = remoteKeys.channelNumberCommitted,
            )
        }

        val unavailableShown = channelUnavailable && foregroundLayer in setOf(PlayerForegroundLayer.CONTROLS, PlayerForegroundLayer.NONE, PlayerForegroundLayer.CHANNEL_DRAWER)
        PlayerChannelMessage(
            visible = unavailableShown,
            condition = channelCondition,
            modifier = Modifier.align(Alignment.Center),
            deviceFaultDetail = runtimeState.playbackState.deviceFaultDetail(),
            statsFailure = (runtimeState.playbackState as? AppPlaybackState.Failed)?.takeIf { statsLevel.enabled },
            statsRows = { rememberLiveStatsRows(videoPlayerViewModel, statsLevel, currentChannelId) },
        )
        LivePlayerServerWait(
            serverWait, currentChannel, currentChannelName, rootFocus, announceStatus = startupTarget == null,
            freshStart = freshStart,
            simpleRetry = simpleRetry,
        )
        LivePlayerAlertOverlay(
            visible = foregroundLayer == PlayerForegroundLayer.RECOVERY && serverWait.presentation == null,
            alert = liveAlert,
            onRetry = onRecoveryRetry,
            onConnectionSettings = (serverWait::openConnectionSettings).takeIf { serverWait.canOpenConnectionSettings },
            onClose = playerClose::close,
            statsFailure = (runtimeState.playbackState as? AppPlaybackState.Failed)?.takeIf { statsLevel.enabled },
            deviceFaultDetail =
                (simpleLiveFailure?.second ?: alertPlaybackState.deviceFaultDetail()).takeIf { simpleMode },
            simpleMode = simpleMode,
            simpleRetry = simpleRetry,
        )
    }
    }
    val playerWithArtwork: @Composable () -> Unit = {
        ProvideArtworkSession(currentSession, if (currentSession == null) observation else null) { PlayerContent() }
    }
    CompositionLocalProvider(LocalPlayerModalRegistry provides playerModals, content = playerWithArtwork)
}

private val LiveRecordStates = setOf(DvrEntryState.SCHEDULED, DvrEntryState.RECORDING, DvrEntryState.RECORDING_ERROR)

private class LiveProgrammeProjections(
    nowEvent: State<EpgEventEntry?>,
    windows: State<Pair<ProgrammeWindow?, ProgrammeWindow?>>,
    infoEvent: State<EpgEventEntry?>,
) {
    val nowEvent by nowEvent
    val windows by windows
    val infoEvent by infoEvent
}

// Presentation only: badges don't use file stats or recording identity. Actions resolve the full entry.
internal val PlayerRecordingMarkPolicy = object : SnapshotMutationPolicy<DvrEntry?> {
    override fun equivalent(a: DvrEntry?, b: DvrEntry?): Boolean = when {
        a == null || b == null -> a === b
        else -> a.state == b.state && a.rule == b.rule && a.enabled == b.enabled
    }
}

private class LiveProgrammeActionState(val inFlight: MutableState<DvrMutationAction?>) {
    var infoPinnedEventId by mutableStateOf<EventId?>(null)
    var confirmation by mutableStateOf<LiveRecordConfirmation?>(null)
}

private data class LiveRecordConfirmation(
    val programme: EpgEventEntry,
    val mutation: DvrMutationAction,
    val opening: SessionObservation,
    val channelId: ChannelId,
)

private class LivePlayerRemoteKeyState {
    var channelNumberInput by mutableStateOf("")
    // Whether the entry last cleared was committed to its channel, so it settles into the identity.
    var channelNumberCommitted by mutableStateOf(false)
    // Set while an entry that named no channel is still shown, after its commit.
    var channelNumberUnknown by mutableStateOf(false)
    // Uptime of the last digit or CH key not yet followed by a recomposition (0 when none).
    var zapKeyUptime = 0L
    var infoRailChannelId by mutableStateOf<ChannelId?>(null)
    var infoReturnOrigin = "player-info"
    var infoReturnAction by mutableStateOf<String?>(null)
    // The control focused before number entry took over the controls.
    var numberEntryReturnAction by mutableStateOf<String?>(null)
    var infoInitialAction by mutableStateOf<BrowseContextAction?>(null)
    var lastChromeControl by mutableStateOf<String?>(null)
    var scrubKeyHeld by mutableStateOf(false)
    var scrubKeyCode by mutableStateOf<Int?>(null)
}

/** What this screen has asked the runtime to play, and how far that request got. */
private class LivePlayerRequestState(
    startupTarget: at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget?,
    screenEntry: Long?,
) {
    var connectionLost by mutableStateOf(false)
    var restoreToLiveAfterReconnect by mutableStateOf(false)
    var screenActive by mutableStateOf(false)
    // Counts ON_START: each start runs the entry/resume effect again, even when a
    // stopped window never composed the stop in between (its frame clock is paused).
    var screenStarts by mutableIntStateOf(0)
    var timeshiftCommandToken by mutableLongStateOf(0L)
    var sampledTimeshiftState by mutableStateOf(AppTimeshiftState())
    var liveRequestToken by mutableLongStateOf(0L)
    var requestedLiveSelection by mutableStateOf<LivePlaybackSelection?>(null)
    var requestedChannelFailed by mutableStateOf(false)
    var lastPlayedChannelId by mutableStateOf<ChannelId?>(null)
    // The viewing intent of the selection the next live start plays (entry, then each tune).
    var liveIntent by mutableStateOf(screenEntry)
    var initialStartupTarget by mutableStateOf<at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget?>(null)
    var admittedStartupTarget by mutableStateOf(startupTarget)
    var initialPlaybackAdopted by mutableStateOf(false)
    var startupOutcomeDelivered by mutableStateOf(false)
    var adoptedPlaying by mutableStateOf(false)
    // The request token a key's own tune owns (started at once, or settling after a CH+/-
    // burst); the entry/resume effect starts every other request.
    var directLiveToken by mutableLongStateOf(NO_DIRECT_LIVE_TOKEN)
    // The selection that key's start plays, and its running start.
    var directLiveSelection by mutableStateOf<LivePlaybackSelection?>(null)
    // The one outstanding live start (a key's, or the effect's that a key supersedes).
    val directStart = mutableStateOf<Job?>(null)
    val pendingZap = mutableStateOf<Job?>(null)
    val zapPacer = ChannelZapPacer()
    val initialPlayback = InitialLivePlaybackState()
}

/** The runtime's playback facts this screen follows; reading one subscribes the reader to it alone. */
private class LivePlayerRuntimeState(
    connection: State<ConnectionState>,
    playback: State<AppPlaybackState>,
    target: State<AppPlaybackTarget?>,
    video: State<at.bernhardberger.tvhplayer.playback.AppVideoPresentation>,
    playingLiveChannel: State<ChannelId?>,
    livePause: State<LivePauseState>,
    undisturbed: State<Boolean>,
    observation: State<LivePlaybackObservation>,
) {
    val connState by connection
    val playbackState by playback
    val activeTarget by target
    val videoPresentation by video
    val playingLiveChannelId by playingLiveChannel
    val livePauseState by livePause
    val liveStartUndisturbed by undisturbed
    // Buffer status shares this stream, but isn't part of the screen's source health.
    val liveSource by derivedStateOf(structuralEqualityPolicy()) {
        val active = observation.value as? LivePlaybackObservation.Active
        LiveSourceHealth(active != null, active?.subscriptionIssue, active?.serverStopped == true)
    }
}

@Composable
private fun rememberLivePlayerRuntimeState(
    viewModel: VideoPlayerViewModel,
    runtime: at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime,
): LivePlayerRuntimeState {
    val connection = viewModel.connectionState.collectAsStateWithLifecycle()
    val playback = viewModel.playbackState.collectAsStateWithLifecycle()
    val target = viewModel.activeTarget.collectAsStateWithLifecycle()
    val video = runtime.videoPresentation.collectAsStateWithLifecycle()
    val playingLiveChannel = viewModel.playingLiveChannelId.collectAsStateWithLifecycle()
    val livePause = runtime.livePause.collectAsStateWithLifecycle()
    val undisturbed = runtime.liveStartUndisturbed.collectAsStateWithLifecycle()
    val observation = viewModel.livePlaybackObservation.collectAsStateWithLifecycle()
    // Each State above is one object for as long as this screen is composed.
    return remember {
        LivePlayerRuntimeState(
            connection, playback, target, video, playingLiveChannel, livePause, undisturbed, observation,
        )
    }
}

private data class LiveSourceHealth(
    val active: Boolean,
    val subscriptionIssue: SubscriptionIssue?,
    val stopped: Boolean,
)

private class InitialLivePlaybackState {
    var failedSelection by mutableStateOf<LivePlaybackSelection?>(null)
    var resolved by mutableStateOf(false)
    var selection by mutableStateOf<LivePlaybackSelection?>(null)
    var epoch by mutableStateOf<Long?>(null)
    var intent by mutableStateOf<Long?>(null)
    var token by mutableLongStateOf(-1L)
}

private fun SessionObservation.dvrEntries(): List<DvrEntry> =
    dvrSnapshotForDisplay?.entries.orEmpty().filterNot(::recordingWasRemoved).takeIf {
        dvrSnapshotAuthority == RetainedMetadataAuthority.CURRENT
    }.orEmpty()

/** Trial: how many recent channels the row below the top identity offers. */
private const val RecentChannelCount = 8
