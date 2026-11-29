package at.bernhardberger.tvhplayer.touch.channels

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.window.core.layout.WindowSizeClass
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.touch.guide.ChannelPage
import at.bernhardberger.tvhplayer.touch.guide.ChannelPageModel
import at.bernhardberger.tvhplayer.touch.guide.GuideActions
import at.bernhardberger.tvhplayer.touch.guide.GuideLayout
import at.bernhardberger.tvhplayer.touch.guide.GuidePageKey
import at.bernhardberger.tvhplayer.touch.guide.ProgramPageHost
import at.bernhardberger.tvhplayer.touch.guide.ProgramPageStack
import at.bernhardberger.tvhplayer.touch.guide.guideLayout
import at.bernhardberger.tvhplayer.touch.guide.programDetailsForPages
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.DvrControls
import at.bernhardberger.tvhplayer.touch.ui.LocalDestinationBackEnabled
import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import kotlinx.coroutines.CoroutineDispatcher

@Composable
internal fun ChannelsPageHost(
    state: ChannelsState,
    scope: ChannelScopeState,
    session: TvheadendSession,
    channels: ChannelsViewModel,
    pages: ProgramPageStack?,
    dvr: DvrControls,
    dispatcher: CoroutineDispatcher,
    playingId: String?,
    lastWatchedId: ChannelId?,
    behindLiveId: String?,
    onWatch: ((String) -> Unit)?,
    onChannelWatch: ((String, BrowseContextAction, String?) -> Unit)?,
    onRetry: () -> Unit,
    onOpenConnections: () -> Unit,
    onSignIn: () -> Unit,
    openChannelModel: ChannelPageModel?,
) {
    val openChannel = pages?.rootChannel
    if (openChannel != null) PruneUnavailableChannel(pages, openChannel, scope)
    val details = if (pages != null) programDetailsForPages(pages, session, playingId, dispatcher) else emptyMap()
    val page: @Composable (String, Modifier, Boolean, Boolean, ChannelPageModel?, () -> Unit) -> Unit =
        { id, modifier, inPane, active, model, back ->
            ChannelPage(
                session, channels, id, back, { if (active) pages?.openDetails(it) },
                dvr::record, dvr::cancel, dvr::stopProgram, modifier,
                inPane = inPane, playingId = playingId, active = active, mappingDispatcher = dispatcher,
                behindLive = behindLiveId == id, onWatch = onChannelWatch, visitModel = model,
            )
        }
    val shownPages = pages ?: remember { ProgramPageStack() }
    val channelsLayout = channelsLayout()
    key(scope.profileId) {
        ProgramPageHost(
            destination = Destination.Channels,
            destinations = Destination.entries,
            layout = guideLayout(),
            pageStack = shownPages,
            details = details,
            actions = GuideActions(
                onWatch = onWatch, onRecord = dvr::record, onRecordOptions = null, onDay = {}, onJump = {}, onTag = {},
                onCancel = dvr::cancel, onStop = dvr::stopProgram, onAiring = { pages?.openDetails(it) },
            ),
            onShowInGuide = null,
            channelPage = { entry, active, back ->
                // Do not attach the same lazy lists to the outgoing full page and its new pane.
                if (channelsLayout != ChannelsLayout.Wide) {
                    val model = remember(entry) { openChannelModel.takeIf { entry == openChannel } }
                    page(entry.channelId, Modifier, false, active, model, back)
                }
            },
            channelInPane = channelsLayout == ChannelsLayout.Wide,
        ) { top, modifier ->
            val active = top && LocalDestinationBackEnabled.current
            CompositionLocalProvider(LocalChannelProgressClock provides rememberCurrentEpochSeconds()) {
                ChannelsScreen(
                    state = state,
                    modifier = modifier,
                    actions = ChannelsActions(
                        onPlay = onWatch,
                        onTag = { id -> channels.selectTag(id?.let { ChannelTagId(it.toLong()) }) },
                        onRetry = onRetry,
                        onOpenConnectionSettings = onOpenConnections,
                        onSignIn = onSignIn,
                        onOpenChannel = channelOpenAction(channelsLayout, active, onWatch, pages),
                    ),
                    lastWatchedId = lastWatchedId?.value?.toString(),
                    openChannelId = openChannel?.channelId,
                    pane = { id, paneModifier ->
                        val model = openChannelModel.takeIf { id == openChannel?.channelId }
                        page(id, paneModifier, true, active, model) {}
                    },
                    layout = channelsLayout,
                )
            }
        }
    }
}

@Composable
private fun PruneUnavailableChannel(
    pages: ProgramPageStack,
    openChannel: GuidePageKey.Channel,
    scope: ChannelScopeState,
) {
    LaunchedEffect(pages, openChannel, scope) {
        val id = openChannel.channelId
        // A retained channel can leave a tag while offline; an unknown catalog cannot prove deletion.
        val canPrune = scope.channelCatalogCurrent || scope.scope.allChannels.any { it.id.value.toString() == id }
        if (canPrune && scope.scope.visibleChannels.none { it.id.value.toString() == id }) {
            pages.removeChannel(openChannel)
        }
    }
}

private fun channelOpenAction(
    layout: ChannelsLayout,
    active: Boolean,
    onWatch: ((String) -> Unit)?,
    pages: ProgramPageStack?,
): ((String) -> Unit)? = if (layout == ChannelsLayout.Phone) {
    onWatch?.let { watch -> { id -> if (active) watch(id) } }
} else {
    { if (active) pages?.selectChannel(it) }
}

@Composable
internal fun channelsLayout(): ChannelsLayout = when (guideLayout()) {
    GuideLayout.Phone -> ChannelsLayout.Phone
    GuideLayout.Upright -> ChannelsLayout.Upright
    GuideLayout.Wide -> {
        val window = currentWindowAdaptiveInfoV2().windowSizeClass
        if (window.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)) ChannelsLayout.Wide
        else ChannelsLayout.Upright
    }
}
