package at.bernhardberger.tvhplayer.ui

import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.settings.GuideProgramSelection
import at.bernhardberger.tvhplayer.settings.GuideView
import at.bernhardberger.tvhplayer.settings.ViewingPolicy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import at.bernhardberger.tvhplayer.core.ProgrammeCategory
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.ui.components.ChannelSettingsNotice
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import at.bernhardberger.tvhplayer.profiling.profileLayout
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget
import at.bernhardberger.tvhplayer.core.MainStartupPlaybackOutcome
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvhplayer.playback.RecordingPlayNextPress
import at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection
import at.bernhardberger.tvhplayer.ui.components.ContentContainer
import at.bernhardberger.tvhplayer.ui.player.RecordingPlayerScreen
import at.bernhardberger.tvhplayer.ui.player.TargetAspect
import at.bernhardberger.tvhplayer.ui.player.VideoPlayerScreen
import at.bernhardberger.tvhplayer.ui.screens.ChannelsScreen
import at.bernhardberger.tvhplayer.ui.screens.EpgGridScreen
import at.bernhardberger.tvhplayer.ui.screens.PlayerReturnFocus
import at.bernhardberger.tvhplayer.ui.screens.RecordingsScreen
import at.bernhardberger.tvhplayer.ui.screens.RecordingsScreenState
import at.bernhardberger.tvhplayer.ui.screens.SettingsScreen
import at.bernhardberger.tvhplayer.ui.screens.home.HomeScreen

@Composable
internal fun StartupGatedChannelsContent(
    contentAllowed: Boolean,
    channelsContent: @Composable () -> Unit,
) {
    if (contentAllowed) channelsContent()
}

@Composable
internal fun StartupGatedPlayerContent(
    contentAllowed: Boolean,
    enteringPlayer: Boolean = false,
    playerContent: @Composable () -> Unit,
) {
    if (contentAllowed || enteringPlayer) playerContent()
}

@Composable
internal fun HomeRouteContent(
    lastUpdateTime: Long?,
    homeFocus: androidx.compose.runtime.MutableState<at.bernhardberger.tvhplayer.core.HomeFocusKey?>,
    contentAllowed: Boolean,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    channelsVm: ChannelsViewModel,
    playingChannelId: ChannelId?,
    playingRecordingId: DvrEntryId?,
    onPlay: (ChannelId, String) -> Unit,
    onPlayRecording: (RecordingPlaybackSelection, RecordingPlaybackStart) -> Unit,
    onReturnToRecording: (DvrEntryId, () -> Unit) -> Boolean,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit,
    onGenre: (ProgrammeCategory) -> Unit,
    onRecordings: (at.bernhardberger.tvhplayer.core.DvrLibraryMode, at.bernhardberger.tvheadend.sdk.core.DvrEntryId?) -> Unit,
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState?,
    onRetry: () -> Unit,
    onOpenConnectionSettings: () -> Unit,
    onBrowseChannels: () -> Unit,
    onContentDrawn: () -> Unit = {},
) {
    if (contentAllowed) {
        var recoveryDrawn by remember { mutableStateOf(false) }
        var homeDrawn by remember { mutableStateOf(false) }
        ContentContainer(modifier = Modifier.profileLayout("home")) {
            BrowsingScopeContent(channelsVm, initialFocusEnabled,
                onRecoveryDrawn = { recoveryDrawn = true; onContentDrawn() },
                retainLoadFailure = recoveryDrawn && !homeDrawn) { HomeScreen(
                onContentDrawn = { homeDrawn = true; onContentDrawn() },
                lastUpdateTime = lastUpdateTime,
                focusMemory = homeFocus,
                contentPadding = contentPadding,
                initialFocusEnabled = initialFocusEnabled,
                channelsVm = channelsVm,
                playingChannelId = playingChannelId,
                playingRecordingId = playingRecordingId,
                onPlay = onPlay,
                onPlayRecording = onPlayRecording,
                onReturnToRecording = onReturnToRecording,
                onShowGuide = onShowGuide,
                onGenre = onGenre,
                onRecordings = onRecordings,
                connectionUiState = connectionUiState,
                connectionFailure = connectionFailure,
                onRetry = onRetry,
                onOpenConnectionSettings = onOpenConnectionSettings,
                onBrowseChannels = onBrowseChannels,
            ) }
        }
    }
}

@Composable
internal fun ChannelsRouteContent(
    channelsVm: ChannelsViewModel,
    contentAllowed: Boolean,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    playingChannelId: ChannelId?,
    playerReturn: PlayerReturnFocus?,
    view: ChannelsView,
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetryConnection: () -> Unit,
    onOpenConnectionSettings: () -> Unit,
    onPlay: (ChannelId, String) -> Unit,
    onPlayRecording: (RecordingPlaybackSelection) -> Unit,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit = { _, _ -> },
) {
    StartupGatedChannelsContent(
        contentAllowed = contentAllowed,
    ) {
        ContentContainer(modifier = Modifier.profileLayout("channels")) {
            BrowsingScopeContent(channelsVm, initialFocusEnabled) { ChannelsScreen(
                channelViewModel = channelsVm,
                contentPadding = contentPadding,
                initialFocusEnabled = initialFocusEnabled,
                playingChannelId = playingChannelId,
                playerReturn = playerReturn,
                view = view,
                connectionUiState = connectionUiState,
                connectionFailure = connectionFailure,
                onRetryConnection = onRetryConnection,
                onOpenConnectionSettings = onOpenConnectionSettings,
                onPlay = onPlay,
                onPlayRecording = onPlayRecording,
                onShowGuide = onShowGuide,
            ) }
        }
    }
}

@Composable
internal fun GuideRouteContent(
    simpleMode: Boolean,
    simpleRecordings: Boolean,
    onBackToPlayer: (() -> Unit)?,
    guideActive: Boolean,
    channelsVm: ChannelsViewModel,
    contentAllowed: Boolean,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    playerReturn: PlayerReturnFocus?,
    genreRequest: ProgrammeCategory? = null,
    genre: ProgrammeCategory,
    onGenreChange: (ProgrammeCategory) -> Unit,
    browseReturn: Boolean = false,
    view: GuideView,
    programSelection: GuideProgramSelection,
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetry: () -> Unit,
    onOpenConnectionSettings: (() -> Unit)?,
    onPlayRecording: (RecordingPlaybackSelection) -> Unit,
    onPlay: (ChannelId, String) -> Unit,
) {
    // AppRoot keeps the selection while the player replaces the browse shell.
    LaunchedEffect(genreRequest) { genreRequest?.let(onGenreChange) }
    if (contentAllowed) {
        ContentContainer(modifier = Modifier.profileLayout("guide")) {
            BrowsingScopeContent(channelsVm, initialFocusEnabled) { EpgGridScreen(
                simpleMode = simpleMode,
                simpleRecordings = simpleRecordings,
                onBackToPlayer = onBackToPlayer,
                guideActive = guideActive,
                programSelection = programSelection,
                channelViewModel = channelsVm,
                contentPadding = contentPadding,
                initialFocusEnabled = initialFocusEnabled,
                view = view,
                connectionUiState = connectionUiState,
                connectionFailure = connectionFailure,
                playerReturn = playerReturn,
                genreEntryRequest = genreRequest,
                browseReturn = browseReturn,
                onRetry = onRetry,
                onOpenConnectionSettings = onOpenConnectionSettings,
                genre = genre,
                onGenreChange = onGenreChange,
                onPlayRecording = onPlayRecording,
                onPlay = onPlay,
            ) }
        }
    }
}

@Composable
internal fun RecordingsRouteContent(
    contentAllowed: Boolean,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    backEnabled: Boolean,
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetry: () -> Unit,
    onOpenConnectionSettings: () -> Unit,
    onPlayRecording: (RecordingPlaybackSelection, RecordingPlaybackStart) -> Unit,
    onWatchChannel: (ChannelId, String) -> Unit,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit,
    state: RecordingsScreenState,
    playingRecordingId: at.bernhardberger.tvheadend.sdk.core.DvrEntryId? = null,
    onReturnToRecording: (at.bernhardberger.tvheadend.sdk.core.DvrEntryId, () -> Unit) -> Boolean = { _, _ -> false },
    view: at.bernhardberger.tvhplayer.core.DvrArchiveView = at.bernhardberger.tvhplayer.core.DvrArchiveView(),
    onViewChange: (at.bernhardberger.tvhplayer.core.DvrArchiveView) -> Unit = {},
) {
    if (contentAllowed) {
        ContentContainer(modifier = Modifier.profileLayout("recordings")) {
            RecordingsScreen(
                contentPadding = contentPadding,
                initialFocusEnabled = initialFocusEnabled,
                backEnabled = backEnabled,
                connectionUiState = connectionUiState,
                connectionFailure = connectionFailure,
                onRetry = onRetry,
                onOpenConnectionSettings = onOpenConnectionSettings,
                onPlayRecording = onPlayRecording,
                onWatchChannel = onWatchChannel,
                onShowGuide = onShowGuide,
                state = state,
                playingRecordingId = playingRecordingId,
                onReturnToRecording = onReturnToRecording,
                view = view,
                onViewChange = onViewChange,
            )
        }
    }
}

@Composable
internal fun SettingsRouteContent(
    channelsVm: ChannelsViewModel,
    connectionPresentation: at.bernhardberger.tvhplayer.viewmodels.AppConnectionPresentation,
    onRetry: () -> Unit,
    contentAllowed: Boolean,
    section: SettingsSection,
    initialFocusEnabled: Boolean,
    contentPadding: PaddingValues,
    backEnabled: Boolean,
    isCurrent: Boolean,
    onGoHome: () -> Unit,
    onUseUserProfile: suspend (String, () -> Boolean) -> Unit,
    openConnectionSetup: Boolean,
) {
    if (contentAllowed) {
        ContentContainer {
            SettingsScreen(
                channelsVm = channelsVm,
                connectionPresentation = connectionPresentation,
                onRetry = onRetry,
                section = section,
                initialFocusEnabled = initialFocusEnabled,
                contentPadding = contentPadding,
                backEnabled = backEnabled,
                isCurrent = isCurrent,
                onGoHome = onGoHome,
                onUseUserProfile = onUseUserProfile,
                openConnectionSetup = openConnectionSetup,
            )
        }
    }
}

@Composable
internal fun LivePlayerRouteContent(
    channelsVm: ChannelsViewModel,
    targetAspect: TargetAspect,
    contentAllowed: Boolean,
    channelId: ChannelId,
    channelName: String,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    onPlayRecording: (RecordingPlaybackSelection) -> Unit,
    onOpenConnectionSettings: (() -> Unit)? = {},
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit = { _, _ -> },
    connectionUiState: ConnectionUiState? = null,
    startupTarget: ApplianceLaunchTarget? = null,
    startupChannelStartAtMillis: Long? = null,
    freshStart: Boolean = false,
    onStartupOutcome: (ApplianceLaunchTarget, MainStartupPlaybackOutcome) -> Boolean = { _, _ -> false },
    scheduleEntryRequestId: Long? = null,
    onScheduleEntryConsumed: () -> Unit = {},
    viewingPolicy: ViewingPolicy = ViewingPolicy(),
    returningFromGuide: Boolean = false,
    onGuideReturnConsumed: () -> Unit = {},
    returningToRecording: DvrEntryId? = null,
    onRecordingReturnConsumed: () -> Unit = {},
    onPlayFromRecordings:
        (suspend (ChannelId, RecordingPlaybackSelection, RecordingPlaybackStart, () -> Unit) -> Boolean)? = null,
    onLeaveSimpleMode: () -> Unit = {},
    onSimpleReconnect: suspend (() -> Boolean) -> Unit,
) {
    StartupGatedPlayerContent(
        contentAllowed = contentAllowed,
        enteringPlayer = startupTarget?.matchesPlayer(channelId, channelName) == true,
    ) {
        VideoPlayerScreen(
            channelsVm = channelsVm,
            targetAspect = targetAspect,
            channelId = channelId,
            channelName = channelName,
            onReconnect = onReconnect,
            onSimpleReconnect = onSimpleReconnect,
            onClose = onClose,
            onOpenConnectionSettings = onOpenConnectionSettings,
            connectionUiState = connectionUiState,
            contentAllowed = contentAllowed,
            startupTarget = startupTarget,
            startupChannelStartAtMillis = startupChannelStartAtMillis,
            freshStart = freshStart,
            onStartupOutcome = onStartupOutcome,
            onShowGuide = onShowGuide,
            onPlayRecording = onPlayRecording,
            scheduleEntryRequestId = scheduleEntryRequestId,
            onScheduleEntryConsumed = onScheduleEntryConsumed,
            viewingPolicy = viewingPolicy,
            returningFromGuide = returningFromGuide,
            onGuideReturnConsumed = onGuideReturnConsumed,
            returningToRecording = returningToRecording,
            onRecordingReturnConsumed = onRecordingReturnConsumed,
            onPlayFromRecordings = onPlayFromRecordings,
            onLeaveSimpleMode = onLeaveSimpleMode,
        )
    }
}

@Composable
internal fun BrowsingScopeContent(
    channelsVm: ChannelsViewModel,
    initialFocusEnabled: Boolean,
    onRecoveryDrawn: () -> Unit = {},
    retainLoadFailure: Boolean = false,
    content: @Composable () -> Unit,
) {
    val state by channelsVm.scope.collectAsStateWithLifecycle()
    val failed by channelsVm.settingsFailure.collectAsStateWithLifecycle()
    val loadFailed = !state.settingsLoaded && failed
    var recoveryLaidOut by remember(loadFailed) { mutableStateOf(false) }
    val latestOnRecoveryDrawn by rememberUpdatedState(onRecoveryDrawn)
    LaunchedEffect(recoveryLaidOut) {
        if (recoveryLaidOut) {
            // Like Home's content, the recovery must draw before startup releases it.
            withFrameNanos { }
            latestOnRecoveryDrawn()
        }
    }
    Column(Modifier.fillMaxSize()) {
        ChannelSettingsNotice(
            // Keep Retry attached until Home can take focus; removing it while Home is
            // still preparing would let the drawer claim focus and open itself.
            loaded = state.settingsLoaded && !retainLoadFailure,
            failed = failed || retainLoadFailure,
            onRetry = channelsVm::retrySettings,
            initialFocusEnabled = initialFocusEnabled,
            modifier = Modifier.onGloballyPositioned { if (loadFailed) recoveryLaidOut = true },
        )
        if (state.settingsLoaded) Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
internal fun RecordingPlayerRouteContent(
    targetAspect: TargetAspect,
    contentAllowed: Boolean,
    recordingId: DvrEntryId,
    playbackStart: RecordingPlaybackStart,
    connectionState: ConnectionState,
    onReconnect: () -> Unit,
    onClose: () -> Unit,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit,
    onOpenConnectionSettings: (() -> Unit)?,
    playNextPending: Boolean,
    onPlayNext: (RecordingPlayNextPress, () -> Unit) -> Unit,
    viewingPolicy: ViewingPolicy = ViewingPolicy(),
) {
    if (contentAllowed) {
        RecordingPlayerScreen(
            playNextPending = playNextPending,
            onPlayNext = onPlayNext,
            onShowGuide = onShowGuide,
            targetAspect = targetAspect,
            recordingId = recordingId,
            playbackStart = playbackStart,
            connectionState = connectionState,
            onReconnect = onReconnect,
            onClose = onClose,
            onOpenConnectionSettings = onOpenConnectionSettings,
            viewingPolicy = viewingPolicy,
        )
    }
}
