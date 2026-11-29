@file:Suppress("LongParameterList", "MagicNumber", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.channels.ChannelRows
import at.bernhardberger.tvhplayer.touch.channels.ChannelsActions
import at.bernhardberger.tvhplayer.touch.channels.ChannelsLayout
import at.bernhardberger.tvhplayer.touch.channels.ChannelsLoadingLine
import at.bernhardberger.tvhplayer.touch.channels.ChannelsSkeleton
import at.bernhardberger.tvhplayer.touch.channels.ChannelsState
import at.bernhardberger.tvhplayer.touch.channels.TagFilter
import at.bernhardberger.tvhplayer.touch.ui.CompactBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.ListFailure
import at.bernhardberger.tvhplayer.touch.ui.ListMessage
import at.bernhardberger.tvhplayer.touch.ui.MessageKind
import at.bernhardberger.tvhplayer.touch.ui.OfflineBanner
import at.bernhardberger.tvhplayer.touch.ui.OfflineTexts
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val ChannelListShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

private enum class PhoneSheetDetent { Expanded, Mid, Peek }

@Composable
internal fun PhoneChannelSheet(
    state: ChannelsState,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
    minimumPeek: Dp,
    sheetOpen: Boolean = false,
    inDetails: Boolean = false,
    onHandleHeight: (Int) -> Unit,
    header: @Composable (Modifier) -> Unit,
    schedule: @Composable (Modifier) -> Unit,
) {
    val dragState = remember { AnchoredDraggableState(PhoneSheetDetent.Mid) }
    val scope = rememberCoroutineScope()
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    var handleHeight by remember { mutableIntStateOf(0) }
    var headingHeight by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val handleAlpha = playerMotion(!sheetOpen, MaterialTheme.motionScheme.fastEffectsSpec(), "Channel handle")
    BoxWithConstraints(modifier.clipToBounds()) {
        val geometry = rememberPhoneSheetGeometry(
            constraints.maxHeight, maxHeight, minimumPeek, handleHeight, headingHeight, headerHeight,
        )
        SyncPhoneSheetAnchors(dragState, geometry, inDetails, spatialSpec)
        val currentOffset = {
            dragState.offset.takeIf { !it.isNaN() } ?: geometry.defaultOffset
        }
        val listAlpha = {
            ((geometry.peekOffset - currentOffset()) / (geometry.peekOffset - geometry.midOffset).coerceAtLeast(1f))
                .coerceIn(0f, 1f)
        }
        val scrimAlpha = {
            ((geometry.midOffset - currentOffset()) / geometry.midOffset.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }
        val restDetent = if (geometry.canShowSchedule) PhoneSheetDetent.Mid else PhoneSheetDetent.Peek
        BackHandler(enabled = dragState.currentValue == PhoneSheetDetent.Expanded) {
            scope.launch { dragState.animateTo(restDetent, spatialSpec) }
        }
        PhoneSheetBackground(
            geometry, scrimAlpha, currentOffset, { headerHeight = it },
            onScrimClick = { scope.launch { dragState.animateTo(restDetent, spatialSpec) } },
            header = header, schedule = schedule,
        )
        PhoneChannelDrawer(
            state, dragState, geometry, spatialSpec, scope, handleAlpha.value, currentOffset, listAlpha,
            onChoice, onChannel, onRetry,
            onHandleHeight = { h, minTouch -> handleHeight = h; onHandleHeight(maxOf(h, minTouch)) },
            onHeadingHeight = { if (dragState.currentValue == PhoneSheetDetent.Peek) headingHeight = it },
        )
    }
}

private class PhoneSheetGeometry(
    val peekDp: Dp,
    val headerFits: Boolean,
    val canShowSchedule: Boolean,
    val peekOffset: Float,
    val midOffset: Float,
) {
    val defaultOffset: Float get() = if (canShowSchedule) midOffset else peekOffset
}

@Composable
private fun rememberPhoneSheetGeometry(
    containerPx: Int,
    maxHeight: Dp,
    minimumPeek: Dp,
    handleHeight: Int,
    headingHeight: Int,
    headerHeight: Int,
): PhoneSheetGeometry {
    val density = LocalDensity.current
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val collapsedPeekDp = with(density) {
        if (handleHeight == 0) 70.dp + navBottomPx.toDp() else (handleHeight + headingHeight + navBottomPx).toDp()
    }
    val headerDp = with(density) { headerHeight.toDp() }
    val canShowSchedule = headerHeight == 0 || maxHeight - collapsedPeekDp >= headerDp + 96.dp
    val peekDp = (if (canShowSchedule) maxOf(collapsedPeekDp, minimumPeek) else minimumPeek).coerceAtMost(maxHeight)
    val peekHeightPx = with(density) { peekDp.toPx() }
    val peekOffset = (containerPx.toFloat() - peekHeightPx).coerceAtLeast(0f)
    val midFallbackPx = with(density) { 180.dp.toPx() }
    val midOffset = (if (headerHeight > 0) headerHeight.toFloat() else midFallbackPx).coerceIn(0f, peekOffset)
    return PhoneSheetGeometry(peekDp, headerDp <= maxHeight - peekDp, canShowSchedule, peekOffset, midOffset)
}

@Composable
private fun SyncPhoneSheetAnchors(
    dragState: AnchoredDraggableState<PhoneSheetDetent>,
    geometry: PhoneSheetGeometry,
    inDetails: Boolean,
    spatialSpec: FiniteAnimationSpec<Float>,
) {
    val anchors = remember(geometry.canShowSchedule, geometry.midOffset, geometry.peekOffset) {
        DraggableAnchors {
            PhoneSheetDetent.Expanded at 0f
            if (geometry.canShowSchedule) PhoneSheetDetent.Mid at geometry.midOffset
            PhoneSheetDetent.Peek at geometry.peekOffset
        }
    }
    val target = when {
        geometry.canShowSchedule -> dragState.targetValue
        dragState.targetValue == PhoneSheetDetent.Expanded -> PhoneSheetDetent.Expanded
        else -> PhoneSheetDetent.Peek
    }
    SideEffect { dragState.updateAnchors(anchors, target) }
    LaunchedEffect(inDetails, geometry.canShowSchedule) {
        if (inDetails && geometry.canShowSchedule && dragState.targetValue != PhoneSheetDetent.Peek) {
            dragState.animateTo(PhoneSheetDetent.Peek, spatialSpec)
        }
    }
}

@Composable
private fun PhoneChannelDrawer(
    state: ChannelsState,
    dragState: AnchoredDraggableState<PhoneSheetDetent>,
    geometry: PhoneSheetGeometry,
    spatialSpec: FiniteAnimationSpec<Float>,
    scope: CoroutineScope,
    handleAlpha: Float,
    currentOffset: () -> Float,
    listAlpha: () -> Float,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    onRetry: () -> Unit,
    onHandleHeight: (Int, Int) -> Unit,
    onHeadingHeight: (Int) -> Unit,
) {
    val fling = AnchoredDraggableDefaults.flingBehavior(dragState, animationSpec = spatialSpec)
    val isPeek = dragState.currentValue == PhoneSheetDetent.Peek && dragState.targetValue == PhoneSheetDetent.Peek
    val toggleStep = {
        scope.launch {
            dragState.animateTo(nextTapDetent(dragState.currentValue, geometry.canShowSchedule), spatialSpec)
        }
        Unit
    }
    val settleAfterZap: (String) -> Unit = { id ->
        onChannel(id)
        if (dragState.currentValue == PhoneSheetDetent.Expanded) {
            val rest = if (geometry.canShowSchedule) PhoneSheetDetent.Mid else PhoneSheetDetent.Peek
            scope.launch { dragState.animateTo(rest, spatialSpec) }
        }
    }
    val nested = remember(dragState, spatialSpec, geometry.canShowSchedule, geometry.midOffset, geometry.peekOffset) {
        phoneSheetNestedScroll(dragState, spatialSpec, geometry)
    }
    Surface(
        Modifier.fillMaxSize()
            .offset { IntOffset(0, currentOffset().roundToInt()) }
            .nestedScroll(nested)
            .anchoredDraggable(dragState, Orientation.Vertical, flingBehavior = fling),
        shape = ChannelListShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 16.dp,
        tonalElevation = 4.dp,
    ) {
        Column(Modifier.fillMaxSize()) {
            PhoneSheetDragHandle(
                handleAlpha, dragState.currentValue,
                onTap = toggleStep,
                onExpand = { scope.launch { dragState.animateTo(PhoneSheetDetent.Expanded, spatialSpec) } },
                onCollapse = { scope.launch { dragState.animateTo(PhoneSheetDetent.Peek, spatialSpec) } },
                onHeight = onHandleHeight,
            )
            InlineChannelList(
                state, ChannelsLayout.Phone, onChoice, settleAfterZap, onRetry,
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = CompactBrowseMargin),
                showTagFilter = !isPeek, showPeekHint = isPeek, listAlpha = listAlpha,
                onHeadingHeight = onHeadingHeight, onToggle = toggleStep,
            )
        }
    }
}

private fun nextTapDetent(current: PhoneSheetDetent, canShowSchedule: Boolean): PhoneSheetDetent = when (current) {
    PhoneSheetDetent.Peek -> if (canShowSchedule) PhoneSheetDetent.Mid else PhoneSheetDetent.Expanded
    PhoneSheetDetent.Mid -> PhoneSheetDetent.Expanded
    PhoneSheetDetent.Expanded -> if (canShowSchedule) PhoneSheetDetent.Mid else PhoneSheetDetent.Peek
}

private fun phoneSheetNestedScroll(
    dragState: AnchoredDraggableState<PhoneSheetDetent>,
    spatialSpec: FiniteAnimationSpec<Float>,
    geometry: PhoneSheetGeometry,
) = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (available.y < 0f && source == NestedScrollSource.UserInput) {
            Offset(0f, dragState.dispatchRawDelta(available.y))
        } else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput) Offset(0f, dragState.dispatchRawDelta(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        val offset = dragState.offset
        if (available.y < 0f && !offset.isNaN() && offset > 0f) {
            dragState.animateTo(pickFlingDetent(offset, available.y, geometry), spatialSpec)
            return available
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        val offset = dragState.offset
        if (!offset.isNaN()) {
            dragState.animateTo(pickFlingDetent(offset, available.y, geometry), spatialSpec)
        }
        return available
    }
}

private fun pickFlingDetent(offset: Float, velocityY: Float, geometry: PhoneSheetGeometry): PhoneSheetDetent {
    val stops = listOfNotNull(
        PhoneSheetDetent.Expanded to 0f,
        (PhoneSheetDetent.Mid to geometry.midOffset).takeIf { geometry.canShowSchedule },
        PhoneSheetDetent.Peek to geometry.peekOffset,
    )
    return when {
        velocityY < -180f -> stops.lastOrNull { it.second < offset - 1f }?.first ?: PhoneSheetDetent.Expanded
        velocityY > 180f -> stops.firstOrNull { it.second > offset + 1f }?.first ?: PhoneSheetDetent.Peek
        else -> stops.minBy { abs(it.second - offset) }.first
    }
}

@Composable
private fun PhoneSheetBackground(
    geometry: PhoneSheetGeometry,
    scrimAlpha: () -> Float,
    currentOffset: () -> Float,
    onHeaderHeight: (Int) -> Unit,
    onScrimClick: () -> Unit,
    header: @Composable (Modifier) -> Unit,
    schedule: @Composable (Modifier) -> Unit,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val shadowPx = with(density) { 24.dp.toPx() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val hasScrim by remember { derivedStateOf { scrimAlpha() > 0.01f } }
    Box(Modifier.fillMaxSize()) {
        if (geometry.canShowSchedule) {
            Column(Modifier.fillMaxSize().padding(bottom = geometry.peekDp)) {
                header(Modifier.onSizeChanged { onHeaderHeight(it.height) })
                schedule(Modifier.weight(1f).fillMaxWidth())
            }
            Box(
                Modifier.fillMaxWidth().height(24.dp)
                    .offset { IntOffset(0, (currentOffset() - shadowPx).roundToInt()) }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
        } else {
            val scrollable = Modifier.padding(bottom = geometry.peekDp)
                .verticalScroll(scroll, enabled = !geometry.headerFits)
            header(scrollable.onSizeChanged { onHeaderHeight(it.height) })
        }
        if (hasScrim) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = scrimAlpha() * 0.55f }.background(Color.Black)
                    .clickable(interactionSource = scrimInteraction, indication = null, onClick = onScrimClick),
            )
        }
    }
}

@Composable
private fun PhoneSheetDragHandle(
    alpha: Float,
    current: PhoneSheetDetent,
    onTap: () -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onHeight: (Int, Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val minTouchPx = with(LocalDensity.current) { 48.dp.roundToPx() }
    val semanticsModifier = Modifier.semantics {
        if (current != PhoneSheetDetent.Expanded) expand { onExpand(); true }
        if (current != PhoneSheetDetent.Peek) collapse { onCollapse(); true }
    }
    Box(
        Modifier.fillMaxWidth()
            .drawTopSheetRim(colors.outlineVariant.copy(alpha = 0.85f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap)
            .then(semanticsModifier)
            .padding(top = 12.dp, bottom = 6.dp)
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
            .onSizeChanged { onHeight(it.height, minTouchPx) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 36.dp, height = 4.dp)
                .background(colors.onSurfaceVariant.copy(alpha = 0.55f), CircleShape),
        )
    }
}

private fun Modifier.drawTopSheetRim(color: Color) = drawBehind {
    val stroke = 1.dp.toPx()
    val radius = 24.dp.toPx().coerceAtMost(size.width / 2f)
    val half = stroke / 2f
    val path = Path().apply {
        moveTo(half, radius)
        arcTo(Rect(half, half, radius * 2f - half, radius * 2f - half), 180f, 90f, false)
        lineTo(size.width - radius, half)
        arcTo(Rect(size.width - radius * 2f + half, half, size.width - half, radius * 2f - half), 270f, 90f, false)
    }
    drawPath(path, color = color, style = Stroke(width = stroke))
}

@Composable
internal fun UprightChannelList(
    state: ChannelsState,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), ChannelListShape, colors.surfaceContainerLow, colors.onSurface) {
        InlineChannelList(
            state, ChannelsLayout.Phone, onChoice, onChannel, onRetry,
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            compactBanner = false,
        )
    }
}

@Composable
private fun InlineChannelList(
    state: ChannelsState,
    layout: ChannelsLayout,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier,
    showTagFilter: Boolean = true,
    showPeekHint: Boolean = false,
    compactBanner: Boolean = !layout.tablet,
    listAlpha: () -> Float = { 1f },
    onHeadingHeight: ((Int) -> Unit)? = null,
    onToggle: (() -> Unit)? = null,
) {
    val count = state.displayedList?.rows?.size ?: 0
    Column(modifier.fillMaxWidth().testTag("player-channel-list").windowInsetsPadding(WindowInsets.navigationBars)) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = if (showPeekHint) 44.dp else 50.dp)
                .then(onHeadingHeight?.let { Modifier.onSizeChanged { s -> it(s.height) } } ?: Modifier)
                .then(onToggle?.let { Modifier.clickable(onClick = it) } ?: Modifier)
                .padding(bottom = if (showPeekHint) 6.dp else 0.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val tagList = state.displayedList?.takeIf { showTagFilter && it.tags.isNotEmpty() }
            val trailing: (@Composable () -> Unit)? = when {
                tagList != null -> ({ TagFilter(tagList, { onChoice(PlayerChoice.ChannelTag(it)) }) })
                showPeekHint -> ({ PeekExpandChevron() })
                else -> null
            }
            InlineChannelHeading(
                title = { ChannelHeadingTitle(showPeekHint, count) },
                tag = trailing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(Modifier.fillMaxWidth().graphicsLayer { alpha = listAlpha() }) {
            PlayerChannelsContent(
                state, layout, onChannel, { onChoice(PlayerChoice.ChannelTag(it)) }, onRetry, compactBanner,
            )
        }
    }
}

@Composable
private fun ChannelHeadingTitle(showCount: Boolean, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.player_channels), Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium,
        )
        if (showCount && count > 0) {
            Text(
                pluralStringResource(R.plurals.channels_count, count, count),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, maxLines = 1,
            )
        }
    }
}

@Composable
private fun PeekExpandChevron() {
    Box(
        Modifier.size(32.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.guide_expand_less), null,
            Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun InlineChannelHeading(
    title: @Composable () -> Unit,
    tag: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Layout(
        content = {
            title()
            tag?.invoke()
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val titlePlaceable = measurables[0].measure(loose)
        val tagPlaceable = measurables.getOrNull(1)?.measure(loose)
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val wraps = tagPlaceable != null && titlePlaceable.width + gap + tagPlaceable.width > width
        val height = when {
            tagPlaceable == null -> maxOf(titlePlaceable.height, constraints.minHeight)
            wraps -> maxOf(titlePlaceable.height + tagPlaceable.height, constraints.minHeight)
            else -> maxOf(titlePlaceable.height, tagPlaceable.height, constraints.minHeight)
        }
        layout(width, height) {
            if (tagPlaceable == null || !wraps) {
                titlePlaceable.placeRelative(0, Alignment.CenterVertically.align(titlePlaceable.height, height))
                tagPlaceable?.let {
                    it.placeRelative(width - it.width, Alignment.CenterVertically.align(it.height, height))
                }
            } else {
                titlePlaceable.placeRelative(0, 0)
                tagPlaceable.placeRelative(width - tagPlaceable.width, titlePlaceable.height)
            }
        }
    }
}

/** The same browse states under the picture and inside the side sheet, with no settings route. */
@Composable
internal fun PlayerChannelsContent(
    state: ChannelsState,
    layout: ChannelsLayout,
    onChannel: (String) -> Unit,
    onTag: (String?) -> Unit,
    onRetry: () -> Unit,
    compactBanner: Boolean = !layout.tablet,
) {
    val rows = ChannelsActions(onPlay = onChannel, onTag = onTag, onRetry = onRetry, onOpenConnectionSettings = {})
    when (state) {
        ChannelsState.Loading -> Column {
            ChannelsLoadingLine(layout)
            ChannelsSkeleton(layout)
        }
        ChannelsState.Unreachable -> ListMessage(MessageKind.Unreachable, onSettings = null, onRetry = onRetry)
        ChannelsState.SignInFailed -> ListMessage(MessageKind.SignInFailed, onSettings = null)
        ChannelsState.SignInNeeded -> ListMessage(MessageKind.SignInNeeded, onSettings = null)
        is ChannelsState.Failed -> ListFailure(state.error, onRetry, onSettings = null)
        is ChannelsState.Offline -> Column {
            OfflineBanner(compactBanner, PlayerChannelsOfflineTexts, onSettings = null, retryIn = state.retryIn)
            ChannelRows(
                state.list, layout, rows, offline = true, showColumnLabels = false,
                itemContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
        is ChannelsState.Ready -> if (state.list.rows.isEmpty()) {
            val kind = if (state.list.selectedTagId == null) MessageKind.Empty else MessageKind.EmptyTag
            ListMessage(kind, onSettings = null, onShowAll = { onTag(null) })
        } else {
            ChannelRows(
                state.list, layout, rows, showColumnLabels = false,
                itemContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
    }
}

private val PlayerChannelsOfflineTexts = OfflineTexts(R.string.channels_offline, R.string.channels_saved)
