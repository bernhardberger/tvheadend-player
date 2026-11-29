@file:Suppress("MagicNumber", "LongParameterList")

package at.bernhardberger.tvhplayer.touch.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.LocalBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.ScrollToStartOnReselect
import at.bernhardberger.tvhplayer.touch.ui.channelLogoSlot
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * The phone's swipeable channel-tabbed magazine: scrollable channel tabs above a
 * [HorizontalPager] showing each channel's chronological schedule for the selected day and jump.
 */
@Composable
internal fun OverviewPages(
    state: GuideState,
    openId: String?,
    onOpen: (String?) -> Unit,
    actions: GuideActions,
    onDetails: (String) -> Unit,
    contentPadding: PaddingValues,
    selectedChannelId: String?,
    onSelectChannel: (String) -> Unit,
) {
    val channels = state.channels
    val channelIds = remember(channels) { channels.map { it.id } }
    val selectedIndex = remember(channels, selectedChannelId) {
        initialChannelIndex(channels, selectedChannelId)
    }
    val pager = rememberGuidePager(channelIds, selectedIndex) { index ->
        channels.getOrNull(index)?.let { onSelectChannel(it.id) }
    }
    val activeTab = pager.tabIndex(selectedIndex)
    val tabListState = rememberLazyListState()
    val channelLists = rememberChannelLists(channelIds)
    CenterActiveTabEffect(tabListState, activeTab)
    ReportPhoneGuideViewportEffect(channels, pager, tabListState, actions.onOverviewViewport)

    Column(Modifier.fillMaxSize()) {
        ChannelTabBar(
            channels = channels,
            selectedIndex = activeTab,
            listState = tabListState,
            margin = LocalBrowseMargin.current,
            onSelect = { index -> channels.getOrNull(index)?.let { onSelectChannel(it.id) } },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { index -> channels.getOrNull(index)?.id ?: index },
        ) { page ->
            val channel = channels.getOrNull(page) ?: return@HorizontalPager
            val listState = channelLists[channel.id] ?: return@HorizontalPager
            ChannelSchedulePage(
                channel = channel,
                dayLoading = state.dayLoading,
                isCurrentPage = page == pager.currentPage,
                openId = openId,
                onOpen = onOpen,
                actions = actions,
                onDetails = onDetails,
                listState = listState,
                contentPadding = contentPadding,
            )
        }
    }
}

private fun initialChannelIndex(channels: List<GuideChannel>, selectedId: String?): Int {
    if (channels.isEmpty()) return 0
    val byId = selectedId?.let { id -> channels.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
    val watching = channels.indexOfFirst { channel -> channel.programs.any { it.watching } }.takeIf { it >= 0 }
    return byId ?: watching ?: 0
}

@Composable
private fun rememberChannelLists(channelIds: List<String>): Map<String, LazyListState> =
    channelIds.associateWith { id -> key(id) { rememberLazyListState() } }

@Composable
private fun CenterActiveTabEffect(tabListState: LazyListState, activeTab: Int) {
    LaunchedEffect(tabListState, activeTab) {
        val info = snapshotFlow { tabListState.layoutInfo }
            .first { it.totalItemsCount > 0 && it.viewportSize.width > 0 }
        if (activeTab !in 0 until info.totalItemsCount) return@LaunchedEffect
        val itemWidth = info.visibleItemsInfo.firstOrNull { it.index == activeTab }?.size
            ?: info.visibleItemsInfo.takeIf { it.isNotEmpty() }?.map { it.size }?.average()?.toInt()
            ?: 0
        val targetStart = ((info.viewportSize.width - itemWidth) / 2 - info.beforeContentPadding).coerceAtLeast(0)
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            tabListState.scrollToItem(activeTab, -targetStart)
        } else {
            tabListState.animateScrollToItem(activeTab, -targetStart)
        }
    }
}

@Composable
private fun ReportPhoneGuideViewportEffect(
    channels: List<GuideChannel>,
    pager: PagerState,
    tabListState: LazyListState,
    onViewport: ((List<String>) -> Unit)?,
) {
    val latestChannels = rememberUpdatedState(channels)
    val emit = rememberUpdatedState(onViewport)
    LaunchedEffect(pager, tabListState) {
        snapshotFlow {
            val rows = latestChannels.value
            val page = pager.currentPage
            val start = (page - 1).coerceAtLeast(0)
            val end = (page + 1).coerceAtMost(rows.lastIndex)
            val pageNeighbors = (start..end).mapNotNull { rows.getOrNull(it) }
            val visibleTabs = tabListState.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                rows.getOrNull(item.index)?.takeIf { it.id == item.key }
            }
            val combined = (pageNeighbors + visibleTabs).distinctBy { it.id }
            combined.takeIf { items -> items.any { it.overviewPending || it.hasUnmappedLogo } }?.map { it.id }
        }.distinctUntilChanged().collect { ids -> if (ids != null) emit.value?.invoke(ids) }
    }
}

@Composable
private fun ChannelTabBar(
    channels: List<GuideChannel>,
    selectedIndex: Int,
    listState: LazyListState,
    margin: Dp,
    onSelect: (Int) -> Unit,
) {
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().selectableGroup().testTag("phone-guide-channel-tabs"),
        contentPadding = PaddingValues(horizontal = margin),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(channels, key = { _, channel -> channel.id }) { index, channel ->
            ChannelTab(
                channel = channel,
                selected = index == selectedIndex,
                onClick = { onSelect(index) },
            )
        }
    }
}

@Composable
private fun ChannelTab(channel: GuideChannel, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (selected) scheme.primary else scheme.onSurfaceVariant
    var contentWidth by remember { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .widthIn(min = 116.dp, max = 152.dp)
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .heightIn(min = 45.dp)
                .onSizeChanged { contentWidth = it.width }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val logo = channelLogoSlot(
                channel.logo,
                channel.logoTint,
                Modifier.size(32.dp, 20.dp),
                RoundedCornerShape(4.dp),
                channel.logoModel,
            )
            logo?.invoke()
            Text(
                channel.name,
                color = contentColor,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val indicatorWidth = with(LocalDensity.current) { (contentWidth - 24.dp.roundToPx()).coerceAtLeast(0).toDp() }
        if (selected && indicatorWidth > 0.dp) {
            Box(
                Modifier
                    .width(indicatorWidth)
                    .height(3.dp)
                    .background(scheme.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
            )
        } else {
            Box(Modifier.height(3.dp))
        }
    }
}

@Composable
private fun ChannelSchedulePage(
    channel: GuideChannel,
    dayLoading: Boolean,
    isCurrentPage: Boolean,
    openId: String?,
    onOpen: (String?) -> Unit,
    actions: GuideActions,
    onDetails: (String) -> Unit,
    listState: LazyListState,
    contentPadding: PaddingValues,
) {
    if (isCurrentPage) listState.ScrollToStartOnReselect(Destination.Guide)
    when {
        channel.overviewPending || (dayLoading && channel.programs.isEmpty()) -> {
            Column(
                Modifier.fillMaxSize().padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                repeat(3) { OverviewRowSkeleton(compact = false) }
            }
        }
        channel.programs.isEmpty() && channel.gap == null -> {
            NoSchedule(onWatch = actions.onWatch?.let { watch -> { watch(channel.id) } })
        }
        else -> {
            val totalCount = channel.programs.size + if (channel.gap != null) 1 else 0
            LazyColumn(
                modifier = Modifier.fillMaxSize().testTag("phone-guide-page-${channel.id}"),
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(channel.programs, key = { _, program -> program.id }) { index, program ->
                    ColumnItem(
                        program = program,
                        lead = index == 0,
                        open = program.id == openId,
                        shape = segmentShape(index, totalCount),
                        actions = actions,
                        onOpen = onOpen,
                        onDetails = onDetails,
                        phone = true,
                    )
                }
                channel.gap?.let { gap ->
                    item(key = "gap:${gap.start}:${gap.until}") {
                        GapItem(gap, segmentShape(channel.programs.size, totalCount))
                    }
                }
            }
        }
    }
}
