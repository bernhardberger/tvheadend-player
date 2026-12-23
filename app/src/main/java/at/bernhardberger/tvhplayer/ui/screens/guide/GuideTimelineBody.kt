package at.bernhardberger.tvhplayer.ui.screens.guide

import at.bernhardberger.tvhplayer.core.linkedRecordingForEvent

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import at.bernhardberger.tvhplayer.ui.components.ChannelPlaybackIndicator
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingChannel
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingIndicator
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.EpgCoverage
import at.bernhardberger.tvheadend.sdk.core.EpgEvent as EpgEventEntry
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.GuideRows
import at.bernhardberger.tvhplayer.core.ProgrammeCategory
import at.bernhardberger.tvhplayer.core.AppError
import at.bernhardberger.tvhplayer.core.AppErrorAction
import at.bernhardberger.tvhplayer.core.ChannelNavigation
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.EpgFocusTarget
import at.bernhardberger.tvhplayer.core.TimelineEpgEventIndex
import at.bernhardberger.tvhplayer.core.recordingWasRemoved
import at.bernhardberger.tvhplayer.profiling.profileTrace
import at.bernhardberger.tvhplayer.ui.TvBrowseLeadingInset
import at.bernhardberger.tvhplayer.ui.TvSpacing8
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseCullWidthPx
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.TabContent
import at.bernhardberger.tvhplayer.ui.components.TabContentMotion
import at.bernhardberger.tvhplayer.ui.components.UnavailableTagNotice
import at.bernhardberger.tvhplayer.ui.components.rememberTabListState
import at.bernhardberger.tvhplayer.ui.components.rememberTabReader
import at.bernhardberger.tvhplayer.ui.components.tabFocus
import at.bernhardberger.tvhplayer.ui.screens.guideEmptyMessageRes
import at.bernhardberger.tvhplayer.ui.screens.guideTimelineContentPadding
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState

/** One rendered scope visit of the Guide; values inside the tab body come from this frame. */
internal data class GuideTabBody(
    val scope: ChannelScopeState,
    val observation: SessionObservation,
    val connection: ConnectionUiState,
    val index: TimelineEpgEventIndex,
    val ids: List<ChannelId>,
    val numbers: Map<ChannelId, Long?>,
    val windowStart: Long,
    val windowEnd: Long,
    val nowSec: () -> Long,
    val selected: () -> EpgFocusTarget?,
    val tagNotice: Boolean,
    val recovering: Boolean,
    val alert: AppError?,
    val coveragePending: (ChannelId) -> Boolean,
    /** The channel's coverage in the snapshot the rows were indexed from. */
    val coverage: (ChannelId) -> EpgCoverage?,
    val earlierContent: Boolean,
    val laterContent: Boolean,
    val rows: GuideRows,
    val genre: ProgrammeCategory,
    val genreColors: Boolean,
)

/**
 * The Guide's scope body: notices, the empty state, the time ruler and the channel rows.
 * Callbacks that change the screen's state run only for the current visit.
 */
@OptIn(ExperimentalFoundationApi::class, at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
@Composable
internal fun GuideTimelineBody(
    motion: TabContentMotion,
    selectedKey: ChannelTagId?,
    state: () -> GuideTabBody,
    modifier: Modifier,
    channelListState: LazyListState,
    contentPadding: PaddingValues,
    layoutDirection: LayoutDirection,
    density: Density,
    startPadding: Dp,
    endPadding: Dp,
    timelineWidthPx: Float,
    guideBringIntoView: BringIntoViewSpec,
    gridFocus: FocusRequester,
    guideRetryFocus: FocusRequester,
    navigationFocus: FocusRequester?,
    eventFocusRequesters: MutableMap<EventId, FocusRequester>,
    onDismissTagNotice: () -> Unit,
    onRetry: () -> Unit,
    onOpenConnectionSettings: (() -> Unit)?,
    onViewportKey: (KeyEvent) -> Boolean,
    onProgrammeFocused: (
        scope: ChannelScopeState,
        channelIndex: Int,
        channelId: ChannelId,
        event: EpgEventEntry,
        listState: LazyListState,
    ) -> Unit,
    onSelectProgramme: (
        scope: ChannelScopeState,
        channelIndex: Int,
        event: EpgEventEntry,
        observation: SessionObservation,
    ) -> Unit,
    onOpenProgrammeContextMenu: (channelIndex: Int, event: EpgEventEntry, observation: SessionObservation) -> Unit,
) {
    // Keep row callbacks stable when the viewport changes. Actions still use the
    // latest handlers, with the scope and observation of the row that fired them.
    val focusProgramme = rememberUpdatedState(onProgrammeFocused)
    val selectProgramme = rememberUpdatedState(onSelectProgramme)
    val openContextMenu = rememberUpdatedState(onOpenProgrammeContextMenu)
    TabContent(
        motion = motion,
        selectedKey = selectedKey,
        state = state,
        modifier = modifier,
    ) { frame, owner ->
    val channelScopeState = frame.scope
    val channelScope = channelScopeState.scope
    val channels = channelScope.visibleChannels
    val observation = frame.observation
    val currentSession = observation.currentSession
    val connectionUiState = frame.connection
    val timelineEventIndex = frame.index
    val eventsByChannel = timelineEventIndex.visibleEventsByChannel
    val orderedChannelIds = frame.ids
    val channelNumbers = frame.numbers
    val renderedWindowStartSec = frame.windowStart
    val windowEndSec = frame.windowEnd
    val nowSecProvider = rememberTabReader(frame.nowSec)
    val rows = frame.rows
    val genre = frame.genre
    val genreColors = frame.genreColors
    val tagNotice = frame.tagNotice
    val guideRecovering = frame.recovering
    val channelListState = rememberTabListState(channelListState)
    val terminalReserve = guideTerminalViewportReserve(
        frame.earlierContent, frame.laterContent, layoutDirection == LayoutDirection.Rtl,
    )
    val focusInsets = guideFocusInsets(frame.earlierContent, frame.laterContent, layoutDirection == LayoutDirection.Rtl)
    val timelineContentPadding = guideTimelineContentPadding(contentPadding, layoutDirection, terminalReserve)
    // Match layout's rounded padding so the continuous Now line and ruler coincide.
    val terminalReservePx = with(density) { terminalReserve.roundToPx().toFloat() }
    val trackWidthPx = timelineWidthPx - terminalReservePx
    UnavailableTagNotice(
        visible = tagNotice,
        onDismiss = { if (owner.isCurrent) onDismissTagNotice() },
        modifier = Modifier.padding(start = startPadding, end = endPadding),
    )
    if (tagNotice) Spacer(Modifier.height(8.dp))

    if (channels.isNotEmpty() && guideRecovering) {
        GuidePassiveNotice(
            text = stringResource(R.string.epg_stale),
            modifier = Modifier.padding(start = startPadding, end = endPadding),
        )
        Spacer(Modifier.height(TvSpacing8))
    }

    val isEmptyTag = channelScope.activeTagId != null
    if (channels.isEmpty() && frame.alert == null && guideEmptyMessageRes(
            isEmptyTag, connectionUiState, channelScopeState.channelCatalogCurrent,
        ) == R.string.epg_loading
    ) {
        // Plain loading shows the grid's shape rather than a message.
        GuideSkeletonGrid(
            windowStartSec = renderedWindowStartSec,
            windowEndSec = windowEndSec,
            nowSecProvider = nowSecProvider,
            contentPadding = timelineContentPadding,
            rows = rows,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    } else if (channels.isEmpty()) {
        GuideEmptyState(
            alert = frame.alert?.let { alert ->
                if (onOpenConnectionSettings != null) alert
                else alert.copy(actions = alert.actions.map {
                    if (it == AppErrorAction.CONNECTION_SETTINGS) AppErrorAction.RETRY else it
                }.distinct())
            },
            isEmptyTag = isEmptyTag,
            connectionUiState = connectionUiState,
            channelCatalogCurrent = channelScopeState.channelCatalogCurrent,
            onAction = { action ->
                if (owner.isCurrent) {
                    when (action) {
                        AppErrorAction.RETRY -> onRetry()
                        AppErrorAction.CONNECTION_SETTINGS -> onOpenConnectionSettings?.invoke()
                        AppErrorAction.CLOSE -> Unit
                    }
                }
            },
            actionFocus = if (owner.isCurrent) guideRetryFocus else remember { FocusRequester() },
            leadingExit = navigationFocus ?: FocusRequester.Default,
            upExit = FocusRequester.Default,
        )
    } else {
        TimelineTimeRuler(
            windowStartSec = renderedWindowStartSec,
            windowEndSec = windowEndSec,
            nowSecProvider = nowSecProvider,
            earlierContent = frame.earlierContent,
            laterContent = frame.laterContent,
            modifier = Modifier.padding(
                start = timelineContentPadding.calculateStartPadding(layoutDirection),
                end = timelineContentPadding.calculateEndPadding(layoutDirection),
            ),
        )
        val trackLeftPx = if (layoutDirection == LayoutDirection.Ltr) {
            val lead = startPadding + TvBrowseLeadingInset + LocalGuideChannelWidth.current + GuideChannelGap
            with(density) { lead.toPx() }
        } else terminalReservePx
        val watchedChannel = LocalWatchingChannel.current
        val playback = if (watchedChannel != null) LocalWatchingIndicator.current else ChannelPlaybackIndicator.NONE
        // Now draws outside the faded layer, so it stays solid under the top and inner fades.
        Box(Modifier.weight(1f).fillMaxWidth()
            .guideNowLine(renderedWindowStartSec, windowEndSec, nowSecProvider, trackLeftPx, trackWidthPx,
                MaterialTheme.colorScheme.primary)
            .guideViewportFades(trackLeftPx, trackWidthPx,
                guideInnerContinuation(frame.earlierContent, frame.laterContent, layoutDirection == LayoutDirection.Rtl),
                layoutDirection == LayoutDirection.Rtl,
                above = { channelListState.canScrollBackward })
            .testTag("epg-timeline-content")) {
        // A frame shows its pictures with the session of the observation it was built from, and
        // its rows' saved logos with the observation their scope was resolved from.
        ProvideArtworkSession(currentSession, channelScopeState.observation) { CompositionLocalProvider(LocalBringIntoViewSpec provides guideBringIntoView) {
        LazyColumn(
            state = channelListState,
            userScrollEnabled = owner.isCurrent,
            contentPadding = timelineContentPadding,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxSize()
                .then(if (owner.isCurrent) Modifier.focusRequester(gridFocus) else Modifier)
                .tabFocus()
                .onPreviewKeyEvent { event ->
                    if (!owner.isCurrent) return@onPreviewKeyEvent true
                    onViewportKey(event)
                }
                .focusable()
                .testTag("epg-programme-viewport"),
        ) {
            itemsIndexed(channels, key = { _, channel -> channel.id.value }) {
                    channelIndex, channel ->
                val selection = rememberTabReader(frame.selected)
                val selectedEventId = remember(selection, channelIndex) {
                    derivedStateOf { selection()?.takeIf { it.channelIndex == channelIndex }?.eventId }
                }.value
                val coveragePending = rememberTabReader { frame.coveragePending(channel.id) }()
                val coverage = rememberTabReader { frame.coverage(channel.id) }()
                TimelineChannelRow(
                    channel = channel,
                    channelIndex = channelIndex,
                    number = ChannelNavigation.numberForId(
                        orderedChannelIds, channelNumbers, channel.id,
                    ),
                    selectedEventId = selectedEventId,
                    channelPlayback = if (channel.id == watchedChannel) playback else ChannelPlaybackIndicator.NONE,
                    eventFocusRequesters = eventFocusRequesters,
                    windowStartSec = renderedWindowStartSec,
                    windowEndSec = windowEndSec,
                    nowSecProvider = nowSecProvider,
                    events = eventsByChannel[channel.id].orEmpty(),
                    hasCachedEvents = channel.id in timelineEventIndex.channelsWithEvents,
                    connectionUiState = connectionUiState,
                    coveragePending = coveragePending,
                    coverage = coverage,
                    onFocused = { event ->
                        if (!owner.isCurrent) return@TimelineChannelRow
                        focusProgramme.value(channelScopeState, channelIndex, channel.id, event, channelListState)
                    },
                    recordingForEvent = { event ->
                        profileTrace("P48:guideRecordingLookup") {
                            observation.linkedRecordingForEvent(event)?.takeUnless(::recordingWasRemoved)
                        }
                    },
                    onSelectProgramme = {
                        if (!owner.isCurrent) return@TimelineChannelRow
                        selectProgramme.value(channelScopeState, channelIndex, it, observation)
                    },
                    onOpenContextMenu = {
                        if (!owner.isCurrent) return@TimelineChannelRow
                        openContextMenu.value(channelIndex, it, observation)
                    },
                    visibleRowWidthPx = LocalBrowseCullWidthPx.current?.minus(
                        with(LocalDensity.current) {
                            timelineContentPadding.calculateStartPadding(layoutDirection).roundToPx()
                        },
                    ),
                    focusStartInset = focusInsets.first,
                    focusEndInset = focusInsets.second,
                    rows = rows,
                    genre = genre,
                    genreColors = genreColors,
                )
            }
        }
        } }
        }
    }
    }
}
