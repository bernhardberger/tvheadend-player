package at.bernhardberger.tvhplayer.ui.screens
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.core.programmeRecordingRecordKeyActions
import at.bernhardberger.tvhplayer.notices.NoticeCenter

import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout

import at.bernhardberger.tvhplayer.ui.components.ChannelPlaybackIndicator
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingChannel
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingIndicator

import at.bernhardberger.tvhplayer.ui.TvSurfaceColors

import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import kotlin.math.roundToInt

import at.bernhardberger.tvhplayer.BuildConfig
import at.bernhardberger.tvhplayer.profiling.profileTrace
import at.bernhardberger.tvhplayer.profiling.profileLayout

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.ui.components.rememberTabGridState
import at.bernhardberger.tvhplayer.ui.components.CompactZapRowOffscreen
import androidx.compose.material3.CircularProgressIndicator
import androidx.tv.material3.Button
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.ChannelNavigation
import at.bernhardberger.tvhplayer.core.visibleChannelNumber
import at.bernhardberger.tvhplayer.core.activeRecordingChannelIds
import at.bernhardberger.tvhplayer.core.channelNowStatus
import at.bernhardberger.tvhplayer.core.runningRecordingForEvent
import at.bernhardberger.tvhplayer.core.AppErrorAction
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.recordingWasRemoved
import at.bernhardberger.tvhplayer.core.browseAppError
import at.bernhardberger.tvhplayer.core.awaitsGuide
import at.bernhardberger.tvhplayer.core.forEmptyChannelPresentation
import at.bernhardberger.tvhplayer.core.shouldPresentEmptyTag
import at.bernhardberger.tvhplayer.core.shouldRequestEmptyChannelsAction
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.ui.components.ChannelRow
import at.bernhardberger.tvhplayer.ui.BrowseMotionPolicy
import at.bernhardberger.tvhplayer.ui.components.AppErrorAlert
import at.bernhardberger.tvhplayer.ui.components.TabContent
import at.bernhardberger.tvhplayer.ui.components.tabFocus
import at.bernhardberger.tvhplayer.ui.components.rememberTabListState
import at.bernhardberger.tvhplayer.ui.components.rememberTabReader
import at.bernhardberger.tvhplayer.ui.components.rememberTabContentMotion
import at.bernhardberger.tvhplayer.ui.components.ChannelRowEdgeInset
import at.bernhardberger.tvhplayer.ui.components.ListBottomReserve
import at.bernhardberger.tvhplayer.ui.components.listEdgeFades
import at.bernhardberger.tvhplayer.ui.components.rememberListEdgeBringIntoView
import at.bernhardberger.tvhplayer.ui.components.ChannelRowGap
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseDrawerState
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseContentLayering
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseNavigationFocus
import at.bernhardberger.tvhplayer.ui.components.ProgrammePanePictureGap
import at.bernhardberger.tvhplayer.ui.components.ProgrammePaneWidth
import at.bernhardberger.tvhplayer.ui.components.UnavailableTagNotice
import at.bernhardberger.tvhplayer.ui.TvPanelBrowseAlpha
import at.bernhardberger.tvhplayer.ui.TvBrowseHeaderContentGap
import at.bernhardberger.tvhplayer.ui.TvBrowseHeaderHeight
import at.bernhardberger.tvhplayer.ui.TvBrowseLeadingInset
import at.bernhardberger.tvhplayer.ui.TvBrowseTrailingInset
import at.bernhardberger.tvhplayer.ui.components.EndHoldOnInterruption
import at.bernhardberger.tvhplayer.ui.components.directionalHold
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import org.koin.compose.koinInject

internal fun channelsBrowseViewportPadding(
    contentPadding: PaddingValues,
    layoutDirection: LayoutDirection,
): PaddingValues = PaddingValues(
    start = contentPadding.calculateStartPadding(layoutDirection) + TvBrowseLeadingInset - ChannelRowEdgeInset,
    end = 0.dp,
)

/**
 * The details column keeps the trailing and bottom safe insets; the list column beside
 * it deliberately runs to the screen bottom beneath its fade.
 */
internal fun channelsDetailPanePadding(
    contentPadding: PaddingValues,
    layoutDirection: LayoutDirection,
): PaddingValues = PaddingValues(
    end = maxOf(contentPadding.calculateEndPadding(layoutDirection), TvBrowseTrailingInset),
    bottom = contentPadding.calculateBottomPadding(),
)

private const val CHANNEL_EMPTY_GROUP_FOCUS_FRAMES = 4

internal fun channelLazyItemKey(channelId: ChannelId): Long = channelId.value

internal fun channelLazyItemMatches(key: Any?, channelId: ChannelId): Boolean =
    key == channelLazyItemKey(channelId)

/**
 * Browse focus requested by Back from the live player: the channel playing when the
 * player closed, and the channel whose row opened it (the previously focused row).
 */
data class PlayerReturnFocus(
    val playingChannelId: ChannelId,
    val originChannelId: ChannelId,
    val programmeId: at.bernhardberger.tvheadend.sdk.core.EventId? = null,
    val programmeStartSec: Long? = null,
)

internal fun restoredChannelId(
    visibleChannelIds: List<ChannelId>,
    rememberedChannelId: ChannelId?,
    selectedChannelId: ChannelId?,
): ChannelId? = rememberedChannelId?.takeIf(visibleChannelIds::contains)
    ?: selectedChannelId?.takeIf(visibleChannelIds::contains)
    ?: visibleChannelIds.firstOrNull()

@Composable
@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
fun ChannelsScreen(
    contentPadding: PaddingValues = PaddingValues(),
    initialFocusEnabled: Boolean = true,
    channelViewModel: ChannelsViewModel,
    selection: ChannelSelectionStore = koinInject(),
    playingChannelId: ChannelId?,
    playerReturn: PlayerReturnFocus? = null,
    view: ChannelsView = ChannelsView(),
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetryConnection: () -> Unit,
    onOpenConnectionSettings: () -> Unit,
    onPlay: (channelId: ChannelId, channelName: String) -> Unit,
    onPlayRecording: ((at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection) -> Unit)? = null,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit = { _, _ -> },
) {
    at.bernhardberger.tvhplayer.profiling.ProfileCompositionLifetime("channels")
    val channelScopeState = channelViewModel.scope.collectAsStateWithLifecycle().value
    val observation by channelViewModel.observation.collectAsStateWithLifecycle()
    val tagNotice by channelViewModel.unavailableTagNotice.collectAsStateWithLifecycle()
    val selectedId = selection.selectedId.collectAsStateWithLifecycle()
    // What plays comes from the app root, which holds it while a page fades into the player.
    val playbackChannelId = LocalWatchingChannel.current
    val playbackIndicator = if (playbackChannelId != null) LocalWatchingIndicator.current else ChannelPlaybackIndicator.NONE
    // The view is the screen's own, remembered for the whole app rather than per channel group.
    val settingsStore: UiSettingsStore = koinInject()
    val settingsScope = rememberCoroutineScope()
    val recordSession: TvheadendSession = koinInject()
    val recordNotices: NoticeCenter = koinInject()
    val recordMutations = remember(recordSession) { DvrMutationActions(recordSession.dvrRepository) }
    val recordInFlight = remember { mutableStateOf<DvrMutationAction?>(null) }

    ChannelsScreenContent(
        detailsMutationInFlight = recordInFlight,
        onRecordKey = { channelId -> recordMutations.recordChannelProgramme(channelId,
            { recordSession.observation.value }, { System.currentTimeMillis() / 1000L },
            { settingsStore.settings.first().recordingProfileId }, recordNotices, settingsScope, recordInFlight) },
        contentPadding = contentPadding,
        initialFocusEnabled = initialFocusEnabled,
        channelScopeState = channelScopeState,
        observation = observation,
        tagNotice = tagNotice,
        selectedId = { selectedId.value },
        playingChannelId = playingChannelId,
        playerReturn = playerReturn,
        view = view,
        onViewChange = { settingsScope.launch { settingsStore.setChannelsView(it) } },
        playbackChannelId = playbackChannelId,
        playbackIndicator = playbackIndicator,
        connectionUiState = connectionUiState,
        connectionFailure = connectionFailure,
        onSelectChannel = selection::setSelected,
        onSelectTag = channelViewModel::selectTag,
        liveScope = channelViewModel.scope,
        onDismissTagNotice = channelViewModel::dismissUnavailableTagNotice,
        onRetryConnection = onRetryConnection,
        onOpenConnectionSettings = onOpenConnectionSettings,
        onPlay = onPlay,
        onPlayRecording = onPlayRecording,
        onShowGuide = onShowGuide,
    )
}

@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class,
)
@Composable
internal fun ChannelsScreenContent(
    onRecordKey: (ChannelId) -> BrowseContextAction?,
    detailsMutationInFlight: MutableState<DvrMutationAction?> = remember { mutableStateOf(null) },
    contentPadding: PaddingValues = PaddingValues(),
    initialFocusEnabled: Boolean = true,
    channelScopeState: ChannelScopeState,
    liveScope: StateFlow<ChannelScopeState>? = null,
    observation: SessionObservation,
    tagNotice: Boolean,
    selectedId: () -> ChannelId?,
    playingChannelId: ChannelId?,
    playerReturn: PlayerReturnFocus? = null,
    view: ChannelsView = ChannelsView(),
    onViewChange: (ChannelsView) -> Unit = {},
    playbackChannelId: ChannelId? = playingChannelId,
    playbackIndicator: ChannelPlaybackIndicator = if (playingChannelId != null) ChannelPlaybackIndicator.PLAYING else ChannelPlaybackIndicator.NONE,
    connectionUiState: ConnectionUiState,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onSelectChannel: (ChannelId) -> Unit,
    onSelectTag: (ChannelTagId?) -> Unit,
    onDismissTagNotice: () -> Unit,
    onRetryConnection: () -> Unit,
    onOpenConnectionSettings: () -> Unit,
    onPlay: (channelId: ChannelId, channelName: String) -> Unit,
    onPlayRecording: ((at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection) -> Unit)? = null,
    onShowGuide: (ChannelId, at.bernhardberger.tvheadend.sdk.core.EpgEvent?) -> Unit = { _, _ -> },
) = profileTrace("P1:compose:channels") {
    val layoutDirection = LocalLayoutDirection.current
    val startPadding = contentPadding.calculateStartPadding(layoutDirection)
    val endPadding = contentPadding.calculateEndPadding(layoutDirection)
    val browseViewportPadding = channelsBrowseViewportPadding(
        contentPadding = contentPadding,
        layoutDirection = layoutDirection,
    )
    val detailPanePadding = channelsDetailPanePadding(
        contentPadding = contentPadding,
        layoutDirection = layoutDirection,
    )
    val layout = view.layout
    val channelScope = channelScopeState.scope
    val scopeMotion = rememberTabContentMotion(channelScope.activeTagId) {
        (liveScope?.value ?: channelScopeState).scope.activeTagId
    }
    val groups = remember(channelScope) { channelsGroups(channelScope) }
    val header = remember { ChannelsHeaderFocus() }
    val headerEntryFocus = header.entry(hasTagChoice = groups.size > 1)
    var openPanel by remember { mutableStateOf<ChannelsPanel?>(null) }
    val dvrEntries = observation.dvrSnapshotForDisplay?.entries.orEmpty().filterNot(::recordingWasRemoved)
    val channels = channelScope.visibleChannels
    val orderedChannelIds = remember(channels) { channels.map { it.id } }
    val rowFocusRequesters = remember(orderedChannelIds) {
        orderedChannelIds.associateWith { FocusRequester() }
    }
    val channelNumbers = remember(channels) {
        channels.associate { it.id to it.visibleChannelNumber }
    }
    // Entry intent belongs to the visit, not to one catalog, viewport, or focus requester.
    var initialEntryRequested by remember { mutableStateOf(true) }
    var initialEntryTarget by remember { mutableStateOf<ChannelId?>(null) }
    // An alert replaced by channels while focused hands focus to them, whatever took it meanwhile:
    // its exit can outlast the first restore, which the fallback focus then cancels.
    var restoreAfterAlert by remember { mutableStateOf(false) }
    var alertsGoneWithFocus by remember { mutableIntStateOf(0) }
    // One-shot per player return; AppRoot clears the request when the destination changes.
    var playerReturnPending by remember(playerReturn) { mutableStateOf(playerReturn != null) }
    var focusedChannelId by remember { mutableStateOf<ChannelId?>(null) }
    // A direction held on the immersive row or list: info and backdrop wait for it to rest.
    var browseHeld by remember { mutableStateOf(false) }
    var contextChannelId by remember { mutableStateOf<ChannelId?>(null) }
    var showProgrammeDetails by remember { mutableStateOf(false) }
    var recordInitialAction by remember { mutableStateOf<BrowseContextAction?>(null) }
    var contentFocusOwned by remember { mutableStateOf(false) }
    var scopeEntryRequested by remember { mutableStateOf(false) }
    val rememberedChannelIds = remember {
        mutableStateMapOf<ChannelTagId?, ChannelId>()
    }
    var positionedTagId by remember { mutableStateOf(channelScope.activeTagId) }
    var awaitingTagChannels by remember { mutableStateOf(false) }
    var tagResetGeneration by remember { mutableIntStateOf(0) }
    var restorationGeneration by remember { mutableIntStateOf(0) }
    var restorationJob by remember { mutableStateOf<Job?>(null) }
    var pendingFocusId by remember { mutableStateOf<ChannelId?>(null) }
    var pendingFocusTagId by remember { mutableStateOf<ChannelTagId?>(null) }
    var isRestoring by remember { mutableStateOf(false) }

    val nowSec = rememberCurrentEpochSeconds()
    val recordingChannelIds by remember(dvrEntries, nowSec) {
        derivedStateOf { activeRecordingChannelIds(dvrEntries, nowSec()) }
    }

    val listState = rememberLazyListState()
    // Preview restoration uses the same pivot as native focus scrolling.
    // Without a notice above it the list's viewport begins below the header band, so scrolled
    // rows fade out under its top edge before they reach the screen title. Their scrolled pivot
    // still counts from the screen's top, so rows rest where they did and peek at both ends.
    val listTopInset = if (tagNotice) 0.dp else TvBrowseHeaderHeight
    // The resting Grid line leaves room above the first focused List row's native scale.
    val headerContentLine = TvBrowseHeaderHeight + TvBrowseHeaderContentGap
    val listTopReserve = if (tagNotice) ChannelsListTopReserve else TvBrowseHeaderContentGap
    val bringIntoViewSpec = rememberListEdgeBringIntoView(
        listState, listTopReserve,
        scrolledTopOverflow = if (tagNotice) 0.dp else contentPadding.calculateTopPadding() + listTopInset,
    )
    val density = LocalDensity.current
    val gridState = rememberLazyGridState()
    val rowState = rememberLazyListState()
    val rowOffscreenPx = with(density) { CompactZapRowOffscreen.roundToPx() }
    val coroutineScope = rememberCoroutineScope()

    fun cancelRestoration() {
        restorationGeneration++
        restorationJob?.cancel()
        restorationJob = null
        pendingFocusId = null
        pendingFocusTagId = null
        isRestoring = false
    }

    fun finishInitialEntry() {
        initialEntryRequested = false
        initialEntryTarget = null
        restoreAfterAlert = false
    }

    val contentEntryEnabled by rememberUpdatedState(initialFocusEnabled)
    val latestRenderedScope by rememberUpdatedState(channelScopeState)
    fun currentScope() = liveScope?.value ?: latestRenderedScope

    fun matchesRequestedRows(state: ChannelScopeState): Boolean =
        state.settingsLoaded && state.scope.activeTagId == channelScope.activeTagId &&
            state.scope.visibleChannels.map { it.id } == orderedChannelIds
    val drawerState = LocalBrowseDrawerState.current
    val navigationFocus = LocalBrowseNavigationFocus.current
    val detailsLayering = LocalBrowseContentLayering.current

    fun entryHasNoCompetingOwner(): Boolean =
        contentEntryEnabled && drawerState?.currentValue != DrawerValue.Open &&
            contextChannelId == null && openPanel == null &&
            detailsLayering?.modalScrims.isNullOrEmpty() && detailsLayering?.details.isNullOrEmpty()

    LaunchedEffect(initialFocusEnabled) {
        if (initialFocusEnabled) {
            // Observe ownership even when there are no rows or the rendered scope is catching up.
            snapshotFlow { entryHasNoCompetingOwner() }.collect { available ->
                if (!available) finishInitialEntry()
            }
        }
    }

    fun scopeEntryChannelId(): ChannelId? = restoredChannelId(
        visibleChannelIds = orderedChannelIds,
        rememberedChannelId = rememberedChannelIds[channelScope.activeTagId]
            .takeIf { positionedTagId == channelScope.activeTagId && !awaitingTagChannels },
        selectedChannelId = if (positionedTagId != channelScope.activeTagId || awaitingTagChannels) {
            playingChannelId
        } else selectedId(),
    )

    fun channelFocusScrollOffset(index: Int): Int {
        val layout = listState.layoutInfo
        return bringIntoViewSpec.calculateScrollDistance(
            offset = layout.beforeContentPadding.toFloat(),
            size = (layout.visibleItemsInfo.firstOrNull()?.size ?: 0).coerceAtLeast(0).toFloat(),
            containerSize = layout.viewportSize.height.toFloat(),
            scrollBackAvailablePx = if (index == 0) 0f else Float.POSITIVE_INFINITY,
        ).roundToInt()
    }

    val viewport = remember(layout, listState, gridState, rowState, bringIntoViewSpec, rowOffscreenPx) {
        when (layout) {
            ChannelsLayout.LIST -> ChannelsListViewport(listState, ::channelFocusScrollOffset)
            ChannelsLayout.GRID -> ChannelsGridViewport(gridState, ChannelsGridColumns)
            ChannelsLayout.IMMERSIVE -> ChannelsRowViewport(rowState) { rowOffscreenPx }
        }
    }
    val currentViewport by rememberUpdatedState(viewport)
    val positionedViewport = remember { mutableStateOf<ChannelsLayoutViewport?>(null) }

    fun requestChannelFocus(
        channelId: ChannelId,
        preserveVisiblePosition: Boolean = false,
        animatePage: Boolean = false,
    ): Boolean {
        if (contextChannelId != null || openPanel != null) return false
        val index = orderedChannelIds.indexOf(channelId)
        val requester = rowFocusRequesters[channelId]
        if (index < 0 || requester == null) {
            cancelRestoration()
            return false
        }

        val tagId = channelScope.activeTagId
        val generation = ++restorationGeneration
        restorationJob?.cancel()
        pendingFocusId = channelId
        pendingFocusTagId = tagId
        isRestoring = true
        restorationJob = coroutineScope.launch {
            try {
                if (drawerState?.currentValue == DrawerValue.Open) return@launch
                // Re-entry must not snap an already visible row to the top before
                // focus's bring-into-view restores it. Explicit paging keeps its policy.
                if (!preserveVisiblePosition || !currentViewport.isVisible(channelId)) {
                    // Finish at the same position focus will request, rather than animating
                    // to the top and then visibly scrolling backward to the TV focus pivot.
                    currentViewport.scrollToChannel(index, animate = animatePage)
                }
                if (!currentViewport.awaitVisibleChannel(channelId)) return@launch
                withFrameNanos { }
                if (drawerState?.currentValue == DrawerValue.Open ||
                    contextChannelId != null || openPanel != null ||
                    !contentEntryEnabled || !matchesRequestedRows(currentScope()) ||
                    !matchesRequestedRows(latestRenderedScope) ||
                    restorationGeneration != generation
                ) return@launch
                if (runCatching(requester::requestFocus).getOrDefault(false)) {
                    focusedChannelId = channelId
                    rememberedChannelIds[tagId] = channelId
                    onSelectChannel(channelId)
                }
            } finally {
                if (restorationGeneration == generation) {
                    restorationJob = null
                    pendingFocusId = null
                    pendingFocusTagId = null
                    isRestoring = false
                }
            }
        }
        return true
    }

    fun relinquishContentFocus(clearFocusedChannel: Boolean = false) {
        finishInitialEntry()
        scopeEntryRequested = false
        contentFocusOwned = false
        if (clearFocusedChannel) focusedChannelId = null
        cancelRestoration()
    }

    /** The rail re-enters the channel focus was left on, as Down from the header does. */
    fun FocusEnterExitScope.enterFromNavigation() {
        val awayFromNavigation = if (layoutDirection == LayoutDirection.Ltr) FocusDirection.Right else FocusDirection.Left
        if (requestedFocusDirection != awayFromNavigation) return
        val requester = scopeEntryChannelId()?.let(rowFocusRequesters::get) ?: return
        runCatching { requester.requestFocus() }
    }

    fun focusHeader(): Boolean {
        relinquishContentFocus()
        return runCatching { headerEntryFocus.requestFocus() }.getOrDefault(false)
    }

    /** An empty group offers All channels when it is visible, otherwise the Tags button. */
    fun focusEmptyGroup(): Boolean {
        coroutineScope.launch {
            // The empty message arrives with the group's content, a few layout passes later.
            repeat(CHANNEL_EMPTY_GROUP_FOCUS_FRAMES) {
                withFrameNanos { }
                if (contextChannelId != null || openPanel != null) return@launch
                if (runCatching { header.showAll.requestFocus() }.getOrDefault(false)) return@launch
            }
            focusHeader()
        }
        return true
    }

    fun focusBrowseContent(): Boolean {
        finishInitialEntry() // Explicit Down/OK supersedes cold-start tag entry.
        scopeEntryRequested = true
        if (!matchesRequestedRows(currentScope())) return true
        scopeEntryRequested = false
        val id = scopeEntryChannelId() ?: return focusEmptyGroup()
        contentFocusOwned = true
        return requestChannelFocus(id, preserveVisiblePosition = true)
    }

    /**
     * Shows [tagId]'s channels. The group picker enters its remembered channel; otherwise content
     * focus is kept, so the scope publication moves it to the group's remembered channel.
     */
    fun selectGroup(tagId: ChannelTagId?, enterContent: Boolean) {
        finishInitialEntry()
        scopeMotion.select(tagId, groups.map { it.tagId })
        if (tagId != channelScope.activeTagId) {
            // Keep a reset even if A -> B -> A coalesces before composition.
            awaitingTagChannels = true
            tagResetGeneration++
        }
        if (enterContent) relinquishContentFocus(clearFocusedChannel = true) else cancelRestoration()
        onSelectTag(tagId)
        // Entered once the group's channels are published, not against the scope still showing.
        if (enterContent) {
            scopeEntryRequested = true
        }
    }

    fun showPanel(panel: ChannelsPanel) {
        relinquishContentFocus()
        openPanel = panel
    }

    /** Back and OK leave a panel with focus on the button that opened it. */
    fun closePanel() {
        val opener = if (openPanel == ChannelsPanel.TAGS) header.tags else header.view
        runCatching { opener.requestFocus() }
        openPanel = null
    }

    /** Every layout's channel item reports native focus here. */
    fun onChannelFocused(channelId: ChannelId, tagId: ChannelTagId?) = profileTrace("P44:focus:channel") {
        if (BuildConfig.PROFILE_TRACE) {
            profileTrace("P48:focus:channel") { }
        }
        focusedChannelId = channelId
        rememberedChannelIds[tagId] = channelId
        contentFocusOwned = true
        finishInitialEntry()
        if (isRestoring && channelId != pendingFocusId) {
            cancelRestoration()
        }
        if (!isRestoring) {
            onSelectChannel(channelId)
        }
    }

    fun openChannelContextMenu(channelId: ChannelId) {
        finishInitialEntry()
        cancelRestoration()
        contextChannelId = channelId
    }

    fun pageChannels(direction: Int): Boolean {
        val currentId = pendingFocusId
            ?.takeIf { pendingFocusTagId == channelScope.activeTagId }
            ?: initialEntryTarget?.takeIf(orderedChannelIds::contains)
            ?: focusedChannelId?.takeIf(orderedChannelIds::contains)
            ?: selectedId()
        val currentIndex = orderedChannelIds.indexOf(currentId)
        val targetIndex = ChannelNavigation.pageTargetIndex(
            itemCount = channels.size,
            currentIndex = currentIndex,
            visibleItemCount = viewport.pageSize() + 1,
            direction = direction,
        ) ?: return true
        if (targetIndex == currentIndex) return true

        val targetId = channels[targetIndex].id
        finishInitialEntry()
        contentFocusOwned = true
        requestChannelFocus(targetId, animatePage = true)
        return true
    }

    LaunchedEffect(
        channelScope.activeTagId, orderedChannelIds, channelScopeState.settingsLoaded,
        initialFocusEnabled, tagResetGeneration, viewport, alertsGoneWithFocus,
    ) {
        if (!initialFocusEnabled) {
            // Opening the rail prepares Back. A header focused on Right can still cancel entry.
            initialEntryRequested = true
            initialEntryTarget = null
        }
        val transferringAlertFocus = initialFocusEnabled && restoreAfterAlert && orderedChannelIds.isNotEmpty()
        if (transferringAlertFocus) {
            // Once transferred, a competing owner cancels the entry without leaving a second request.
            restoreAfterAlert = false
            initialEntryRequested = true
        }
        val scopeUpdates = liveScope ?: snapshotFlow { latestRenderedScope }
        val scopeChanged = positionedTagId != channelScope.activeTagId || awaitingTagChannels
        if (scopeChanged && !matchesRequestedRows(currentScope())) {
            if (!initialEntryRequested) return@LaunchedEffect
            // The live scope can move ahead and back without changing any rendered effect key.
            snapshotFlow { !initialEntryRequested }.combine(scopeUpdates) { cancelled, scope ->
                cancelled || matchesRequestedRows(scope)
            }.first { ready -> ready && (!initialEntryRequested || matchesRequestedRows(currentScope())) }
            if (!initialEntryRequested && !matchesRequestedRows(currentScope())) return@LaunchedEffect
        }
        val pendingId = pendingFocusId?.takeIf {
            pendingFocusTagId == channelScope.activeTagId && it in orderedChannelIds
        }
        cancelRestoration()
        if (scopeChanged) {
            positionedTagId = channelScope.activeTagId
            awaitingTagChannels = true
            focusedChannelId = null
        }
        if (awaitingTagChannels) {
            // Each group keeps the channel it was left on.
            val entryId = restoredChannelId(orderedChannelIds, rememberedChannelIds[channelScope.activeTagId], playingChannelId)
            if (entryId != null) {
                rememberedChannelIds[channelScope.activeTagId] = entryId
                awaitingTagChannels = false
            }
            // Override LazyColumn's retained first-item key on a scope change. Merely
            // changing its items preserves an overlapping channel's old viewport anchor.
            // Preview the same target/pivot Down will use, without requesting row focus.
            val entryIndex = orderedChannelIds.indexOf(entryId).coerceAtLeast(0)
            viewport.requestScrollToChannel(entryIndex)
        }
        if (positionedViewport.value !== viewport) {
            positionedViewport.value = viewport
            // A changed view shows the channel focus was left on, behind the panel that changed it.
            scopeEntryChannelId()?.let { viewport.requestScrollToChannel(orderedChannelIds.indexOf(it)) }
        }
        if (!initialFocusEnabled && restoreAfterAlert && orderedChannelIds.isNotEmpty()) {
            // Focus fell from the replaced alert to the rail; the header takes it back, the rail
            // closes and the channels take it from there.
            runCatching { headerEntryFocus.requestFocus() }
            // This park is part of the handoff, not a competing header focus change.
            restoreAfterAlert = true
        }
        if (!initialFocusEnabled) {
            scopeEntryRequested = false
            contentFocusOwned = false
            return@LaunchedEffect
        }
        if (orderedChannelIds.isEmpty()) {
            focusedChannelId = null
            return@LaunchedEffect
        }

        if (initialEntryRequested) {
            fun ownsEntry() = initialEntryRequested && entryHasNoCompetingOwner()
            fun rowsReady() = matchesRequestedRows(currentScope()) && matchesRequestedRows(latestRenderedScope)
            val readyOrCancelled = snapshotFlow { ownsEntry() to matchesRequestedRows(latestRenderedScope) }
                .combine(scopeUpdates) { (owned, renderedReady), scope ->
                    !owned || renderedReady && matchesRequestedRows(scope)
                }
            readyOrCancelled.first { it }
            if (!ownsEntry()) {
                finishInitialEntry()
                return@LaunchedEffect
            }
            // Player Back re-enters the channel that played; first entry the remembered one.
            val playerReturnId = playerReturn?.takeIf { playerReturnPending || transferringAlertFocus }?.let {
                restoredChannelId(orderedChannelIds, it.playingChannelId, it.originChannelId)
            }
            playerReturnPending = false
            // A retained destination can receive a newer shared selection from Guide.
            // Re-enter that identity instead of a stale pre-visit Channels focus.
            val id = initialEntryTarget?.takeIf(orderedChannelIds::contains) ?: playerReturnId ?:
                selectedId()?.takeIf { it in orderedChannelIds } ?: restoredChannelId(
                    visibleChannelIds = orderedChannelIds,
                    rememberedChannelId = rememberedChannelIds[channelScope.activeTagId],
                    selectedChannelId = selectedId(),
                ) ?: return@LaunchedEffect
            val requester = rowFocusRequesters.getValue(id)
            initialEntryTarget = id
            if (!viewport.isVisible(id)) viewport.scrollToChannel(orderedChannelIds.indexOf(id), animate = false)
            // The row callback finishes entry. A failed request only retries after a layout
            // publication, or after the live and rendered scopes agree again.
            snapshotFlow {
                val owned = ownsEntry()
                owned to if (owned && matchesRequestedRows(latestRenderedScope)) viewport.visibleLayout(id) else null
            }.combine(scopeUpdates) { (owned, placement), scope ->
                owned to placement.takeIf { matchesRequestedRows(scope) }
            }.distinctUntilChanged().takeWhile { (owned, _) -> owned }.collect { (_, placement) ->
                if (placement != null) {
                    withFrameNanos { }
                    readyOrCancelled.first { it }
                    if (ownsEntry() && rowsReady() && viewport.isVisible(id)) {
                        runCatching { requester.requestFocus() }
                    }
                }
            }
            return@LaunchedEffect
        }

        if (pendingId != null) {
            requestChannelFocus(pendingId, preserveVisiblePosition = scopeChanged)
            return@LaunchedEffect
        }

        if (contentFocusOwned && focusedChannelId !in orderedChannelIds) {
            val id = restoredChannelId(
                visibleChannelIds = orderedChannelIds,
                rememberedChannelId = rememberedChannelIds[channelScope.activeTagId],
                selectedChannelId = selectedId(),
            ) ?: return@LaunchedEffect
            requestChannelFocus(id)
        }
    }

    LaunchedEffect(scopeEntryRequested, channelScopeState, initialFocusEnabled) {
        if (scopeEntryRequested && initialFocusEnabled) focusBrowseContent()
    }

    @Composable
    fun ChannelBrowseContent() {
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { key ->
                if (key.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_MEDIA_RECORD) false
                else {
                    val initialPress = key.type == KeyEventType.KeyDown && key.nativeKeyEvent.repeatCount == 0
                    val contentOwnsRecord = initialFocusEnabled && contentFocusOwned
                    val panelOpen = contextChannelId != null || openPanel != null
                    if (initialPress && contentOwnsRecord && !panelOpen) {
                        val action = focusedChannelId?.let(onRecordKey)
                        if (action in programmeRecordingRecordKeyActions) {
                            recordInitialAction = action
                            showProgrammeDetails = true
                            contextChannelId = focusedChannelId
                        }
                    }
                    true
                }
            }
            .graphicsLayer { alpha = 1f - (detailsLayering?.detailsAlpha() ?: if (showProgrammeDetails) 1f else 0f) },
    ) {
        // Behind the header from the screen's top: it follows focus across groups, while the
        // group's content fades on its own. The list sits on the plain page background.
        if (channels.isNotEmpty() && layout == ChannelsLayout.IMMERSIVE) {
            ProvideArtworkSession(observation.currentSession, channelScopeState.observation) {
                ChannelsImmersiveBackground(
                    programArt = view.showsProgramArt,
                    // The shown channel follows focus after a delay; it may still be the previous group's.
                    channels = channelScope.allChannels,
                    order = orderedChannelIds,
                    channelId = { focusedChannelId?.takeIf(orderedChannelIds::contains) ?: scopeEntryChannelId() },
                    held = { browseHeld },
                    observation = observation,
                    nowSec = nowSec,
                    logoTop = contentPadding.calculateTopPadding() + TvBrowseHeaderHeight,
                    endInset = detailPanePadding.calculateEndPadding(layoutDirection),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        @Composable
        fun BrowseColumn() {
        Column(
            Modifier
                .fillMaxSize()
                .semantics { if (contextChannelId != null || openPanel != null) hideFromAccessibility() }
                // The list column runs to the screen bottom beneath its fade; the details
                // column re-applies the bottom inset itself.
                .padding(top = contentPadding.calculateTopPadding())
                // The immersive row sits farther from the rail than the header buttons, so the
                // rail's Right is redirected here too, before it lands on the header.
                .focusProperties { onEnter = { enterFromNavigation() } }
                .focusGroup()
        ) {
            @Composable
            fun Header() {
            ChannelsHeader(
                // The destination is the header's pane title, drawn over List and Grid but not over
                // Immersive's backdrop; the Tags button shows the active group.
                title = stringResource(R.string.nav_channels),
                showTitle = layout != ChannelsLayout.IMMERSIVE,
                nowSec = nowSec,
                tag = channelScope.activeTagId?.let { id -> groups.firstOrNull { it.tagId == id }?.name },
                focus = header,
                showTags = groups.size > 1,
                navigationFocus = navigationFocus,
                onFocused = {
                    relinquishContentFocus()
                    // The wall's header scrolls away with the rows: focus on it brings it back, while the
                    // remembered channel stays for Down.
                    if (layout == ChannelsLayout.GRID) coroutineScope.launch { gridState.scrollToItem(0) }
                },
                onOpen = ::showPanel,
                onMoveToContent = ::focusBrowseContent,
                // The list's rows lead to the header with the end edge, so the start edge leads back
                // to a row; an empty group has none and leaves it to the rail.
                onReturnToContent = if (layout == ChannelsLayout.LIST) {
                    { scopeEntryChannelId() != null && focusBrowseContent() }
                } else null,
                // The header takes no row: it overlays the body from the top. The list's buttons sit
                // above the details, and the list column starts level with them.
                modifier = Modifier.zIndex(1f).layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, 0) {
                        // Like Home, the header leaves with the cards rather than covering them.
                        // Use its measured height, including enlarged/localized controls.
                        val travel = if (layout == ChannelsLayout.GRID && !tagNotice && channels.isNotEmpty()) {
                            val band = placeable.height + contentPadding.calculateTopPadding().roundToPx()
                            if (gridState.firstVisibleItemIndex > 0) band
                            else gridState.firstVisibleItemScrollOffset.coerceAtMost(band)
                        } else 0
                        placeable.place(0, -travel)
                    }
                }.padding(
                    start = startPadding + TvBrowseLeadingInset,
                    end = maxOf(endPadding, TvBrowseTrailingInset),
                ),
            )
            }
            Header()
            // What the list layout shows below the header instead of beside it keeps the header's band.
            val listHeaderBand = if (layout == ChannelsLayout.LIST) TvBrowseHeaderHeight + ChannelsHeaderGap else 0.dp
            Box(Modifier.weight(1f).fillMaxWidth()) {
            TabContent(
                motion = scopeMotion,
                selectedKey = channelScope.activeTagId,
                state = {
                    ChannelsTabBody(
                        channelScopeState, observation, connectionUiState, connectionFailure, orderedChannelIds,
                        channelNumbers, playingChannelId, recordingChannelIds, tagNotice,
                        { focusedChannelId }, ::scopeEntryChannelId, nowSec, initialFocusEnabled,
                        playbackChannelId, playbackIndicator,
                    )
                },
                transform = BrowseMotionPolicy::fadeThroughTransform,
                modifier = Modifier.fillMaxSize(),
            ) body@{ frame, owner ->
            val channelScopeState = frame.scope
            val channelScope = channelScopeState.scope
            val channels = channelScope.visibleChannels
            val observation = frame.observation
            val currentSession = observation.currentSession
            val connectionUiState = frame.connection
            val orderedChannelIds = frame.ids
            val channelNumbers = frame.numbers
            val playingChannelId = frame.playingId
            val recordingChannelIds = frame.recordingIds
            val tagNotice = frame.tagNotice
            val nowSecProvider = rememberTabReader(frame.nowSec)
            val listState = rememberTabListState(listState)
            if (channels.isEmpty()) {
                if (
                    shouldPresentEmptyTag(
                        channelCatalogCurrent = channelScopeState.channelCatalogCurrent,
                        connectionState = connectionUiState,
                        hasChannelsOutsideActiveTag = channelScope.allChannels.isNotEmpty(),
                        activeTagSelected = channelScope.activeTagId != null,
                    )
                ) {
                    EmptyTagState(
                        onShowAll = {
                            if (owner.isCurrent) {
                                // The action leaves with the empty group: hold focus in the header meanwhile.
                                runCatching { headerEntryFocus.requestFocus() }
                                selectGroup(null, enterContent = true)
                            }
                        }.takeIf { channelScope.allChannelsVisible },
                        actionFocus = header.showAll,
                        headerFocus = headerEntryFocus,
                        onFocused = ::finishInitialEntry,
                        modifier = Modifier
                            .padding(browseViewportPadding)
                            .padding(detailPanePadding)
                            .padding(top = listHeaderBand)
                            .fillMaxSize(),
                    )
                } else {
                    EmptyChannelsState(
                        connectionFailure = frame.failure,
                        state = connectionUiState.forEmptyChannelPresentation(
                            channelCatalogCurrent = channelScopeState.channelCatalogCurrent,
                        ),
                        initialFocusEnabled = owner.isCurrent && frame.initialFocusEnabled,
                        onAction = { action ->
                            if (owner.isCurrent) {
                                when (action) {
                                    AppErrorAction.RETRY -> onRetryConnection()
                                    AppErrorAction.CONNECTION_SETTINGS -> onOpenConnectionSettings()
                                    AppErrorAction.CLOSE -> Unit
                                }
                            }
                        },
                        onAlertLeftWithFocus = {
                            if (owner.isCurrent) {
                                // Focus waits in the header while the connection works; the
                                // channels then take it as on first entry.
                                runCatching { headerEntryFocus.requestFocus() }
                                initialEntryRequested = true
                            }
                        },
                        onAlertGoneWithFocus = {
                            if (owner.isCurrent) {
                                restoreAfterAlert = true
                                alertsGoneWithFocus++
                            }
                        },
                        onAlertFocused = { if (owner.isCurrent) finishInitialEntry() },
                        modifier = Modifier
                            .padding(browseViewportPadding)
                            .padding(detailPanePadding)
                            .padding(top = listHeaderBand)
                            .fillMaxSize(),
                    )
                }
                return@body
            }
            // A leaving group's content never takes focus.
            val contentEntry = Modifier.focusProperties {
                onEnter = { if (!owner.isCurrent) cancelFocusChange() else enterFromNavigation() }
            }
            val noticeFocus = Modifier.onFocusChanged {
                if (owner.isCurrent && it.hasFocus) finishInitialEntry()
            }.focusGroup()

            // A frame shows its pictures with the session of the observation it was built from, and
            // its cards' saved logos with the observation their scope was resolved from.
            ProvideArtworkSession(currentSession, channelScopeState.observation) {
            if (layout == ChannelsLayout.IMMERSIVE) {
                Column(Modifier.fillMaxSize()) {
                    UnavailableTagNotice(
                        visible = tagNotice,
                        onDismiss = { if (owner.isCurrent) onDismissTagNotice() },
                        // The header overlays the body's top, so the notice starts below it.
                        modifier = noticeFocus.padding(
                            start = startPadding + TvBrowseLeadingInset,
                            top = TvBrowseHeaderHeight + ChannelsHeaderGap,
                            end = detailPanePadding.calculateEndPadding(layoutDirection),
                        ),
                    )
                    ChannelsImmersiveBody(
                        channels = channels,
                        cards = ChannelsImmersiveCards(
                            frame = frame,
                            nowSec = nowSecProvider,
                            keyline = startPadding + TvBrowseLeadingInset,
                            programmePicture = view.showsProgramArt,
                            channelNames = view.showsChannelNames,
                            focusRequesters = rowFocusRequesters,
                            navigationFocus = navigationFocus,
                            headerFocus = headerEntryFocus,
                            onFocusChannel = { if (owner.isCurrent) onChannelFocused(it, channelScope.activeTagId) },
                            onPlay = { if (owner.isCurrent) onPlay(it.id, it.name.orEmpty()) },
                            onOpenContextMenu = { if (owner.isCurrent) openChannelContextMenu(it) },
                            onExitTowardNavigation = { relinquishContentFocus() },
                            onPage = ::pageChannels,
                        ),
                        state = rememberTabListState(rowState),
                        current = owner.isCurrent,
                        bottomInset = contentPadding.calculateBottomPadding(),
                        held = browseHeld,
                        onHold = { browseHeld = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        rowModifier = contentEntry,
                    )
                }
            } else if (layout == ChannelsLayout.GRID) {
                // Cards keep the list's leading keyline; the grid's edge inset is focus reserve.
                Column(
                    Modifier
                        .padding(
                            start = startPadding + TvBrowseLeadingInset - ChannelsGridEdgeInset,
                            end = detailPanePadding.calculateEndPadding(layoutDirection) - ChannelsGridEdgeInset,
                        )
                        .fillMaxSize(),
                ) {
                    // The header scrolls with the rows, but stays clear of a notice.
                    val headerScrolls = !tagNotice
                    val topOverflow = if (headerScrolls) contentPadding.calculateTopPadding() else 0.dp
                    if (!headerScrolls) Spacer(Modifier.height(TvBrowseHeaderHeight + ChannelsHeaderGap))
                    UnavailableTagNotice(
                        visible = tagNotice,
                        onDismiss = { if (owner.isCurrent) onDismissTagNotice() },
                        modifier = noticeFocus.zIndex(1f).padding(horizontal = ChannelsGridEdgeInset),
                    )
                    if (tagNotice) Spacer(Modifier.height(8.dp))
                    ChannelsGrid(
                        channels = channels,
                        frame = frame,
                        nowSec = nowSecProvider,
                        state = rememberTabGridState(gridState),
                        programmePicture = view.showsProgramArt,
                        channelNames = view.showsChannelNames,
                        // The grid's own edge inset completes the shared rest line. Once scrolled,
                        // Grid uses its own focus line from the physical top.
                        scrollingHeaderHeight = if (headerScrolls) {
                            topOverflow + headerContentLine - ChannelsGridEdgeInset
                        } else 0.dp,
                        isCurrent = owner.isCurrent,
                        focusRequesters = rowFocusRequesters,
                        navigationFocus = navigationFocus,
                        headerFocus = headerEntryFocus,
                        onFocusChannel = { if (owner.isCurrent) onChannelFocused(it, channelScope.activeTagId) },
                        onPlay = { if (owner.isCurrent) onPlay(it.id, it.name.orEmpty()) },
                        onOpenContextMenu = { if (owner.isCurrent) openChannelContextMenu(it) },
                        onExitTowardNavigation = { relinquishContentFocus() },
                        onPage = ::pageChannels,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .overflowTop(topOverflow)
                            .then(contentEntry),
                    )
                }
            } else Row(
                    Modifier
                        .padding(browseViewportPadding)
                        .fillMaxSize(),
                ) {
                    // Standard list column: 12dp focus-scale reserve, 340dp rows, run-out to the
                    // screen bottom under its fade; after scrolling, rows fade out under the top fade
                    // below the header band.
                    // Focus stays between the fades; scrolled-out rows may pass beneath them.
                    Column(
                        Modifier
                            .width(ChannelsListColumnWidth)
                            .fillMaxHeight()
                            .testTag("channels-list-column"),
                    ) {
                        UnavailableTagNotice(
                            visible = tagNotice,
                            onDismiss = { if (owner.isCurrent) onDismissTagNotice() },
                            modifier = noticeFocus.padding(horizontal = ChannelRowEdgeInset),
                        )
                        if (tagNotice) Spacer(Modifier.height(8.dp))
                        EndHoldOnInterruption { browseHeld = it }

                        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
                            LazyColumn(
                                state = listState,
                                userScrollEnabled = owner.isCurrent,
                                verticalArrangement = Arrangement.spacedBy(ChannelRowGap),
                                contentPadding = PaddingValues(
                                    start = ChannelRowEdgeInset,
                                    end = ChannelRowEdgeInset,
                                    top = listTopReserve,
                                    bottom = ListBottomReserve,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = listTopInset)
                                    .listEdgeFades(listState)
                                    .testTag("channels-list")
                                    .then(contentEntry)
                                    // A hold that runs out into the header ends with its release there.
                                    .onFocusChanged { if (!it.hasFocus) browseHeld = false }
                                    .focusGroup()
                                    .focusRestorer()
                                    .onPreviewKeyEvent { event ->
                                        event.directionalHold()?.let { browseHeld = it }
                                        if (!owner.isCurrent) return@onPreviewKeyEvent true
                                        if (event.type != KeyEventType.KeyDown) {
                                            return@onPreviewKeyEvent false
                                        }
                                        val exitsTowardNavigation = when (layoutDirection) {
                                            LayoutDirection.Ltr -> event.key == Key.DirectionLeft
                                            LayoutDirection.Rtl -> event.key == Key.DirectionRight
                                        }
                                        if (exitsTowardNavigation) relinquishContentFocus()
                                        ChannelNavigation.pageDirectionForKeyCode(
                                            event.nativeKeyEvent.keyCode
                                        )?.let(::pageChannels) ?: false
                                    }
                            ) {
                                items(channels, key = { ch -> channelLazyItemKey(ch.id) }) { ch ->
                                    val channelId = ch.id
                                    // A focused lazy item can stay pinned for the publication that removes it.
                                    if (owner.isCurrent && channelId !in rowFocusRequesters) return@items
                                    val nowSec = nowSecProvider()
                                    val now =
                                        remember(channelId, observation, nowSec) {
                                            profileTrace("P44:channelProgramme") {
                                                observation.eventAt(
                                                    channelId,
                                                    kotlin.time.Instant.fromEpochSeconds(nowSec),
                                                )
                                            }
                                        }
                                    val status = channelNowStatus(
                                        channelId = channelId,
                                        playingChannelId = playingChannelId,
                                        recordingChannelIds = recordingChannelIds,
                                    )

                                    ChannelRow(
                                        modifier = Modifier
                                            .then(if (owner.isCurrent) Modifier.focusRequester(rowFocusRequesters.getValue(channelId)) else Modifier)
                                            .tabFocus()
                                            .focusProperties {
                                                // The passive details hold no target, so the end edge leads to the header buttons.
                                                if (layoutDirection == LayoutDirection.Ltr) {
                                                    left = navigationFocus ?: FocusRequester.Default
                                                    right = headerEntryFocus
                                                } else {
                                                    right = navigationFocus ?: FocusRequester.Default
                                                    left = headerEntryFocus
                                                }
                                                if (channelId == orderedChannelIds.firstOrNull()) up = headerEntryFocus
                                            }
                                            .testTag("channel-row-${channelId.value}"),
                                        number = ChannelNavigation.numberForId(
                                            orderedChannelIds,
                                            channelNumbers,
                                            channelId,
                                        ),
                                        name = ch.name.orEmpty(),
                                        programTitle = now?.title ?: stringResource(R.string.no_epg),
                                        programmeLoading = now == null && frame.guideLoading,
                                        programme = now,
                                        nowSec = nowSec,
                                        piconPath = ch.icon,
                                        programStartSec = now?.start?.epochSeconds,
                                        channelRecording = status.channelRecording,
                                        programmeRecording = frame.observation.runningRecordingForEvent(now),
                                        playingNow = status.playingNow,
                                        playbackIndicator = frame.playbackIndicator.takeIf {
                                            channelId == frame.playbackChannelId
                                        } ?: ChannelPlaybackIndicator.NONE,
                                        onFocus = {
                                            if (owner.isCurrent) onChannelFocused(channelId, channelScope.activeTagId)
                                        },
                                        onConfirm = {
                                            if (!owner.isCurrent) return@ChannelRow
                                            // Saved rows play too: the player waits for the session.
                                            onPlay(channelId, ch.name.orEmpty())
                                        },
                                        onOpenContextMenu = {
                                            if (owner.isCurrent) openChannelContextMenu(channelId)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(ChannelsListToDetailsGap))

                    // Passive preview: the focused channel's picture, the same in every state, and the
                    // immersive headline hanging from it. Right from a row leads to the header.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .profileLayout("channels:details")
                            .padding(detailPanePadding)
                            .padding(top = if (tagNotice) listHeaderBand else headerContentLine)
                            .fillMaxHeight()
                            .testTag("channels-details"),
                    ) {
                        ChannelsListArt(channels, frame, nowSecProvider, view.showsProgramArt,
                            Modifier.padding(top = if (tagNotice) listTopReserve else 0.dp), held = browseHeld)
                        ChannelsImmersiveHero(channels, frame, nowSecProvider,
                            Modifier.padding(top = ProgrammePanePictureGap).weight(1f).widthIn(max = ProgrammePaneWidth), besideList = true, held = browseHeld)
                    }
                }
            }
            }
            }
        }
    }
    BrowseColumn()
    }
    }
    ChannelBrowseContent()

    contextChannelId?.let { channelId ->
        ChannelContextMenu(
            mutationScope = coroutineScope,
            mutationInFlight = detailsMutationInFlight,
            onPlayRecording = onPlayRecording,
            returnFocusRequester = rowFocusRequesters[channelId],
            showDetails = showProgrammeDetails,
            initialAction = recordInitialAction,
            onShowDetails = { showProgrammeDetails = true },
            channelId = channelId,
            observation = observation,
            onPlay = onPlay,
            onShowGuide = onShowGuide,
            onClose = {
                showProgrammeDetails = false
                recordInitialAction = null
                contextChannelId = null
                if (!requestChannelFocus(channelId, preserveVisiblePosition = true)) {
                    // The menu's channel left the catalog; land where a removed focused row would.
                    val fallbackId = restoredChannelId(
                        visibleChannelIds = orderedChannelIds,
                        rememberedChannelId = rememberedChannelIds[channelScope.activeTagId],
                        selectedChannelId = selectedId(),
                    )
                    if (fallbackId == null || !requestChannelFocus(fallbackId)) focusHeader()
                }
            },
        )
    }
    when (openPanel) {
        ChannelsPanel.TAGS -> ChannelsTagsPanel(
            groups = groups,
            currentTagId = channelScope.activeTagId,
            onSelect = { tagId ->
                closePanel()
                selectGroup(tagId, enterContent = true)
            },
            onClose = ::closePanel,
        )
        ChannelsPanel.VIEW_OPTIONS -> ChannelsViewOptionsPanel(view, onViewChange, onClose = ::closePanel)
        ChannelsPanel.FILTER, null -> Unit
    }
}

internal data class ChannelsTabBody(
    val scope: ChannelScopeState,
    val observation: SessionObservation,
    val connection: ConnectionUiState,
    val failure: ConnectionUiState?,
    val ids: List<ChannelId>,
    val numbers: Map<ChannelId, Long?>,
    val playingId: ChannelId?,
    val recordingIds: Set<ChannelId>,
    val tagNotice: Boolean,
    val focusedId: () -> ChannelId?,
    val entryId: () -> ChannelId?,
    val nowSec: () -> Long,
    val initialFocusEnabled: Boolean,
    val playbackChannelId: ChannelId?,
    val playbackIndicator: ChannelPlaybackIndicator,
) {
    /** A missing programme is still on its way rather than absent. */
    val guideLoading: Boolean get() = connection.awaitsGuide(observation.epgState)
}

/** An empty group says so; with All channels visible it offers to show them instead. */
@Composable
private fun EmptyTagState(
    onShowAll: (() -> Unit)?,
    actionFocus: FocusRequester,
    headerFocus: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        colors = SurfaceDefaults.colors(
            containerColor = TvSurfaceColors.container.copy(alpha = TvPanelBrowseAlpha),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp).testTag("channels-empty-group"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.channels_empty_group),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.widthIn(max = 680.dp),
            )
            if (onShowAll != null) Button(
                onClick = onShowAll,
                modifier = Modifier
                    .padding(top = 24.dp)
                    .focusRequester(actionFocus)
                    .onFocusChanged { if (it.isFocused) onFocused() }
                    .focusProperties { up = headerFocus }
                    .tabFocus()
                    .testTag("channels-show-all"),
            ) {
                Text(stringResource(R.string.channels_show_all))
            }
        }
    }
}

/**
 * Channels with none to show: the passive connecting text while the connection works, else the
 * connection's alert inside the content area, 108 when a Ready session's catalog is empty. Its
 * first button takes focus as the content would; Left leads to the rail. An alert leaving with focus
 * calls [onAlertLeftWithFocus] while its buttons still hold it, before the passive text replaces it;
 * one replaced by arriving channels while focused calls [onAlertGoneWithFocus] as it leaves.
 */
@Composable
private fun EmptyChannelsState(
    state: ConnectionUiState,
    connectionFailure: ConnectionUiState?,
    initialFocusEnabled: Boolean,
    onAction: (AppErrorAction) -> Unit,
    onAlertLeftWithFocus: () -> Unit,
    onAlertGoneWithFocus: () -> Unit,
    onAlertFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val error = connectionFailure?.browseAppError() ?:
        state.browseAppError(noChannels = true).takeIf { state == ConnectionUiState.Ready }
    val actionFocus = remember { FocusRequester() }
    val drawerState = LocalBrowseDrawerState.current
    val contentEntryEnabled by rememberUpdatedState(initialFocusEnabled)
    var alertFocused by remember { mutableStateOf(false) }

    LaunchedEffect(error, initialFocusEnabled) {
        if (error != null && shouldRequestEmptyChannelsAction(initialFocusEnabled, hasPrimaryAction = true)) {
            withFrameNanos { }
            if (contentEntryEnabled && drawerState?.currentValue != DrawerValue.Open) {
                runCatching { actionFocus.requestFocus() }
            }
        }
    }
    // The alert's exit keeps its buttons a moment; focus leaves them before they go.
    LaunchedEffect(error == null) {
        if (error == null && alertFocused) onAlertLeftWithFocus()
    }
    // Channels arriving straight away replace the alert while it holds focus.
    val latestAlertGone by rememberUpdatedState(onAlertGoneWithFocus)
    val latestAlertFocused by rememberUpdatedState(alertFocused)
    DisposableEffect(Unit) {
        onDispose { if (latestAlertFocused) latestAlertGone() }
    }
    Box(modifier) {
        if (error == null) ConnectingChannelsState(state, Modifier.fillMaxSize())
        AppErrorAlert(
            error = error,
            onAction = onAction,
            modifier = Modifier.fillMaxSize().onFocusChanged {
                alertFocused = it.hasFocus
                if (it.hasFocus) onAlertFocused()
            },
            actionFocus = actionFocus,
            leadingExit = LocalBrowseNavigationFocus.current ?: FocusRequester.Default,
            upExit = FocusRequester.Default,
        )
    }
}

@Composable
private fun ConnectingChannelsState(state: ConnectionUiState, modifier: Modifier) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        colors = SurfaceDefaults.colors(
            containerColor = TvSurfaceColors.container.copy(alpha = TvPanelBrowseAlpha),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            DelayedConnectionProgress(visible = true, modifier = Modifier.size(40.dp))
            Text(
                text = connectingMessage(state),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(top = 20.dp)
                    .widthIn(max = 680.dp),
            )
        }
    }
}

@Composable
private fun DelayedConnectionProgress(
    visible: Boolean,
    modifier: Modifier,
) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        show = false
        if (visible) {
            delay(400L)
            show = true
        }
    }
    if (show) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            modifier = modifier,
        )
    }
}

/** The passive text while [state] connects, loads or reconnects; failures are alerts. */
@Composable
private fun connectingMessage(state: ConnectionUiState): String = stringResource(
    when (state) {
        ConnectionUiState.SyncingChannels -> R.string.connection_loading_channels
        ConnectionUiState.Reconnecting -> R.string.status_disconnected_reconnecting
        else -> R.string.connection_connecting
    }
)

/** Between the header and the content below it. */
private val ChannelsHeaderGap = 8.dp
