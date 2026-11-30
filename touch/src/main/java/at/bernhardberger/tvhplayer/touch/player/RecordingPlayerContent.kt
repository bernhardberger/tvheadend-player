@file:Suppress("MagicNumber", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.core.RecordingMarkKind
import at.bernhardberger.tvhplayer.core.RecordingMarkStop
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
import at.bernhardberger.tvhplayer.playback.RecordingSkipAction
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.CompactBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.DetailsSynopsis
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import at.bernhardberger.tvhplayer.presentation.R as SharedR

@Composable
internal fun RecordingClock(state: RecordingPlayerState, preview: Long?, modifier: Modifier) {
    ClockText(recordingClockLabel(state, preview), modifier)
}

@Composable
private fun recordingClockLabel(state: RecordingPlayerState, preview: Long?): String =
    recordingPositionLabel(
        preview ?: state.positionMs.value, state.durationMs, state.displayDurationMs, state.growing,
        stringResource(SharedR.string.timeshift_live),
    )

@Composable
internal fun RecordingPositionLine(
    state: RecordingPlayerState,
    preview: Long?,
    layout: PlayerLayout,
    onAction: (PlayerAction) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (state.durationMs > 0) {
            val position = recordingClockLabel(state, preview)
            val length = formatPlaybackDuration(state.displayDurationMs)
            Text(
                stringResource(R.string.player_recording_position, position, length),
                style = MaterialTheme.typography.labelLarge, color = Color.White,
            )
        }
        Spacer(Modifier.weight(1f))
        RecordingAdAction(state, preview != null, onChoice)
        if (layout == PlayerLayout.Phone && preview == null) FullScreenButton(state.offered, onAction)
    }
}

@Composable
internal fun RecordingAdAction(
    state: RecordingPlayerState,
    dragging: Boolean,
    onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val offer = state.controlsSkip ?: return
    Box(modifier) { SkipAdButton(offer, dragging, bare = false, onChoice) }
}

@Composable
internal fun BareAdOffer(
    state: RecordingPlayerState,
    visible: Boolean,
    onChoice: (PlayerChoice) -> Unit,
    modifier: Modifier,
) {
    val offer = state.skipPrompt ?: return
    if (!visible) return
    Row(modifier.testTag("recording-ad-prompt"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PictureOfferButton(SharedR.string.server_keep_watching, null, false, {
            onChoice(RecordingSkipChoice.Dismiss(offer))
        })
        SkipAdButton(offer, false, bare = true, onChoice)
    }
}

@Composable
private fun SkipAdButton(
    offer: RecordingSkipAction, dragging: Boolean, bare: Boolean, onChoice: (PlayerChoice) -> Unit,
) {
    val label = if (offer.mark.kind == RecordingMarkKind.PROGRAM_START) SharedR.string.skip_to_program_start
    else SharedR.string.skip_ad_break
    PictureOfferButton(label, R.drawable.player_skip_ad, dragging, {
        onChoice(RecordingSkipChoice.Accept(offer, fromControls = !bare))
    }, prominent = bare)
}

private enum class MarkerSheetDetent { Expanded, Collapsed }

/** Collapsed-by-default draggable Jump marks sheet for portrait phones, matching Channels. */
@Composable
internal fun PhoneRecordingMarkersSheet(
    state: RecordingPlayerState,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
    minimumPeek: Dp,
    sheetOpen: Boolean = false,
    onHandleHeight: (Int) -> Unit,
    header: @Composable (Modifier) -> Unit,
) {
    val dragState = remember { AnchoredDraggableState(MarkerSheetDetent.Collapsed) }
    val scope = rememberCoroutineScope()
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    var handleHeight by remember { mutableIntStateOf(0) }
    var headingHeight by remember { mutableIntStateOf(0) }
    val handleAlpha = playerMotion(!sheetOpen, MaterialTheme.motionScheme.fastEffectsSpec(), "Markers handle")
    val animateTo = { target: MarkerSheetDetent ->
        scope.launch { dragState.animateTo(target, spatialSpec) }
        Unit
    }
    BackHandler(enabled = dragState.currentValue == MarkerSheetDetent.Expanded) {
        animateTo(MarkerSheetDetent.Collapsed)
    }
    BoxWithConstraints(modifier.clipToBounds()) {
        val density = LocalDensity.current
        val navBottomPx = WindowInsets.navigationBars.getBottom(density)
        val collapsedPeekDp = with(density) {
            if (handleHeight == 0) 70.dp + navBottomPx.toDp() else (handleHeight + headingHeight + navBottomPx).toDp()
        }
        val peekDp = maxOf(collapsedPeekDp, minimumPeek).coerceAtMost(maxHeight)
        val peekOffset = (constraints.maxHeight.toFloat() - with(density) { peekDp.toPx() }).coerceAtLeast(0f)
        val anchors = remember(peekOffset) {
            DraggableAnchors {
                MarkerSheetDetent.Expanded at 0f
                MarkerSheetDetent.Collapsed at peekOffset
            }
        }
        SideEffect { dragState.updateAnchors(anchors, dragState.targetValue) }
        val currentOffset = { dragState.offset.takeIf { !it.isNaN() } ?: peekOffset }
        val openFraction = { ((peekOffset - currentOffset()) / peekOffset.coerceAtLeast(1f)).coerceIn(0f, 1f) }
        val isCollapsed = dragState.currentValue == MarkerSheetDetent.Collapsed &&
            dragState.targetValue == MarkerSheetDetent.Collapsed && currentOffset() >= peekOffset - 1f
        PhoneMarkersBackground(
            peekDp, peekOffset, openFraction,
            state.info?.item?.details?.synopsis?.takeIf { it.isNotBlank() }, header,
            onCollapse = { animateTo(MarkerSheetDetent.Collapsed) },
        )
        PhoneMarkersDrawer(
            state, onSeek, dragState, spatialSpec, handleAlpha.value, peekOffset,
            currentOffset, openFraction, isCollapsed, animateTo,
            onHandleHeight = { h, minTouch -> handleHeight = h; onHandleHeight(maxOf(h, minTouch)) },
            onHeadingHeight = { if (isCollapsed) headingHeight = it },
        )
    }
}

@Composable
private fun PhoneMarkersBackground(
    peekDp: Dp,
    peekOffset: Float,
    openFraction: () -> Float,
    synopsis: String?,
    header: @Composable (Modifier) -> Unit,
    onCollapse: () -> Unit,
) {
    val hasScrim by remember(peekOffset) { derivedStateOf { openFraction() > 0.01f } }
    val scrimInteraction = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxSize().padding(bottom = peekDp)) {
        header(Modifier)
        if (synopsis != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Box(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = CompactBrowseMargin, vertical = 12.dp),
            ) {
                DetailsSynopsis(synopsis, Modifier)
            }
        }
    }
    if (hasScrim) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = openFraction() * 0.55f }.background(Color.Black)
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onCollapse),
        )
    }
}

@Composable
private fun PhoneMarkersDrawer(
    state: RecordingPlayerState,
    onSeek: (Long) -> Unit,
    dragState: AnchoredDraggableState<MarkerSheetDetent>,
    spatialSpec: androidx.compose.animation.core.FiniteAnimationSpec<Float>,
    handleAlpha: Float,
    peekOffset: Float,
    currentOffset: () -> Float,
    openFraction: () -> Float,
    isCollapsed: Boolean,
    onAnimateTo: (MarkerSheetDetent) -> Unit,
    onHandleHeight: (Int, Int) -> Unit,
    onHeadingHeight: (Int) -> Unit,
) {
    val toggle = {
        onAnimateTo(
            if (dragState.currentValue == MarkerSheetDetent.Collapsed) MarkerSheetDetent.Expanded
            else MarkerSheetDetent.Collapsed,
        )
    }
    val nested = remember(dragState, spatialSpec, peekOffset) {
        sheetNestedScroll(dragState, spatialSpec) { offset, velocityY ->
            pickMarkerDetent(offset, velocityY, peekOffset)
        }
    }
    val fling = AnchoredDraggableDefaults.flingBehavior(dragState, animationSpec = spatialSpec)
    Surface(
        Modifier.fillMaxSize().offset { IntOffset(0, currentOffset().roundToInt()) }
            .nestedScroll(nested).anchoredDraggable(dragState, Orientation.Vertical, flingBehavior = fling),
        shape = ChannelListShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 16.dp,
        tonalElevation = 4.dp,
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            PhoneSheetDragHandle(
                handleAlpha,
                canExpand = dragState.currentValue != MarkerSheetDetent.Expanded,
                canCollapse = dragState.currentValue != MarkerSheetDetent.Collapsed,
                onTap = toggle,
                onExpand = { onAnimateTo(MarkerSheetDetent.Expanded) },
                onCollapse = { onAnimateTo(MarkerSheetDetent.Collapsed) },
                onHeight = onHandleHeight,
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (isCollapsed) 44.dp else 50.dp)
                    .onSizeChanged { onHeadingHeight(it.height) }
                    .clickable(onClick = toggle)
                    .padding(horizontal = CompactBrowseMargin)
                    .padding(bottom = if (isCollapsed) 6.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.player_markers),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isCollapsed) PeekExpandChevron()
            }
            if (!isCollapsed) {
                Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = openFraction() }) {
                    RecordingMarkerRows(state, onSeek, Modifier.fillMaxSize(), inline = true)
                }
            }
        }
    }
}

private fun pickMarkerDetent(offset: Float, velocityY: Float, peekOffset: Float): MarkerSheetDetent = when {
    velocityY < -180f -> MarkerSheetDetent.Expanded
    velocityY > 180f -> MarkerSheetDetent.Collapsed
    abs(offset) < abs(peekOffset - offset) -> MarkerSheetDetent.Expanded
    else -> MarkerSheetDetent.Collapsed
}

@Composable
internal fun InlineRecordingMarkers(state: RecordingPlayerState, onSeek: (Long) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            Text(
                stringResource(R.string.player_markers),
                Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            RecordingMarkerRows(state, onSeek, Modifier.weight(1f), inline = true)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RecordingMarkerRows(
    state: RecordingPlayerState,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
    inline: Boolean = false,
) {
    val stops = state.stops
    val passed by remember(stops, state.positionMs) {
        derivedStateOf { stops.indexOfLast { it.positionMs <= state.positionMs.value } }
    }
    // Keep a little context above playback on upright; a sheet initially shows the beginning.
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = if (inline) (passed - 3).coerceAtLeast(0) else 0)
    val itemColors = playerSegmentedItemColors()
    LazyColumn(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("recording-markers"),
        state = scroll,
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        itemsIndexed(stops, key = { _, stop -> stop.positionMs }) { index, stop ->
            val name = recordingMarkName(stop) ?: stringResource(R.string.player_marker_number, index)
            val time = formatPlaybackDuration(stop.positionMs)
            ListItem(
                selected = passed == index,
                onClick = { onSeek(stop.positionMs) },
                enabled = state.seekable && PlayerControl.Timeshift in state.offered,
                modifier = Modifier.testTag("recording-marker-${stop.positionMs}"),
                leadingContent = {
                    Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                        stop.mark?.let { RecordingSymbol(it.kind) }
                    }
                },
                trailingContent = { Text(time, style = MaterialTheme.typography.bodyMedium) },
                shapes = ListItemDefaults.segmentedShapes(index, stops.size),
                colors = itemColors,
            ) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
internal fun recordedDate(state: RecordingPlayerState): String = state.endsAt?.let {
    stringResource(SharedR.string.player_recording_until, it)
} ?: stringResource(SharedR.string.player_recorded_on, state.recordedOn)

@Composable
internal fun recordingMarkName(stop: RecordingMarkStop): String? = when (stop.mark?.kind) {
    RecordingMarkKind.AD_BREAK -> stringResource(
        if (stop.atEnd) SharedR.string.recording_mark_ads_end else SharedR.string.recording_mark_ad_break,
    )
    RecordingMarkKind.CUT ->
        stringResource(if (stop.atEnd) SharedR.string.recording_mark_cut_ends else SharedR.string.recording_mark_cut)
    RecordingMarkKind.PROGRAM_START -> stringResource(SharedR.string.recording_mark_program_starts)
    RecordingMarkKind.PROGRAM_END -> stringResource(SharedR.string.recording_mark_program_ends)
    RecordingMarkKind.CHAPTER -> stop.mark?.name?.takeIf { it.isNotBlank() }
    null -> if (stop.positionMs == 0L) stringResource(SharedR.string.recording_marker_start) else null
}

/** TV symbols: on video these convey kind, not a count or button. */
@Composable
internal fun RecordingSymbol(kind: RecordingMarkKind, tint: Color = LocalContentColor.current) {
    when (kind) {
        RecordingMarkKind.CHAPTER -> Spacer(Modifier.size(5.dp).background(tint, CircleShape))
        RecordingMarkKind.AD_BREAK -> Surface(
            color = Color.Transparent, contentColor = tint, border = BorderStroke(1.dp, tint),
            shape = RoundedCornerShape(3.dp),
        ) {
            Text(
                stringResource(SharedR.string.recording_mark_ad_badge), Modifier.padding(horizontal = 3.dp),
                style = MaterialTheme.typography.labelSmall, maxLines = 1,
            )
        }
        else -> {
            val icon = when (kind) {
                RecordingMarkKind.CUT -> R.drawable.player_marker_cut
                RecordingMarkKind.PROGRAM_START -> R.drawable.player_marker_start
                else -> R.drawable.player_marker_end
            }
            Icon(painterResource(icon), null, Modifier.size(16.dp), tint)
        }
    }
}
