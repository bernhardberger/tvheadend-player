package at.bernhardberger.tvhplayer.ui.screens.home

import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.CardContainerDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.core.runningRecordingForEvent
import at.bernhardberger.tvhplayer.core.activeRecordingChannelIds
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.HomeFocusKey
import at.bernhardberger.tvhplayer.core.CurrentActivityItem
import at.bernhardberger.tvhplayer.core.recordingArtwork
import at.bernhardberger.tvhplayer.core.HomeInput
import at.bernhardberger.tvhplayer.core.HomePlaying
import at.bernhardberger.tvhplayer.core.HomeSection
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.core.OnNowItem
import at.bernhardberger.tvhplayer.core.RecordingItem
import at.bernhardberger.tvhplayer.core.RecordingWatchState
import at.bernhardberger.tvhplayer.core.homeInitialFocus
import at.bernhardberger.tvhplayer.core.homeRestoreFocus
import at.bernhardberger.tvhplayer.core.offeredResumePosition
import at.bernhardberger.tvhplayer.core.recordingIsRunning
import at.bernhardberger.tvhplayer.core.recordingExpiryTimeLeft
import at.bernhardberger.tvhplayer.core.recordingExpiryTime
import at.bernhardberger.tvhplayer.core.recordingLengthSeconds
import at.bernhardberger.tvhplayer.core.recordingTimeLeft
import at.bernhardberger.tvhplayer.core.recordingWatchState
import at.bernhardberger.tvhplayer.core.visibleChannelNumber
import at.bernhardberger.tvhplayer.ui.TvBrowseHeaderHeight
import at.bernhardberger.tvhplayer.ui.TvBrowseLeadingInset
import at.bernhardberger.tvhplayer.ui.TvBrowseTrailingInset
import at.bernhardberger.tvhplayer.ui.TvCardFocusedScale
import at.bernhardberger.tvhplayer.ui.TvGridGutter
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import at.bernhardberger.tvhplayer.ui.TvLogoPlateColor
import at.bernhardberger.tvhplayer.ui.TvTextColors
import at.bernhardberger.tvhplayer.ui.TvTextSecondaryAlpha
import at.bernhardberger.tvhplayer.ui.components.RecordingStatusIndicator
import at.bernhardberger.tvhplayer.ui.TvSurfaceColors
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.common.AppClock
import at.bernhardberger.tvhplayer.ui.common.formatRecordedDuration
import at.bernhardberger.tvhplayer.ui.common.formatRecordingDate
import at.bernhardberger.tvhplayer.ui.common.formatRecordingExpiry
import at.bernhardberger.tvhplayer.ui.common.formatTimeInterval
import at.bernhardberger.tvhplayer.ui.common.programmeEpisodeLine
import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds
import at.bernhardberger.tvhplayer.ui.components.CardGlowReach
import at.bernhardberger.tvhplayer.ui.components.CompactZapRowOffscreen
import at.bernhardberger.tvhplayer.ui.components.EmbeddedProgressCardBorderOutset
import at.bernhardberger.tvhplayer.ui.components.channelTitleText
import at.bernhardberger.tvhplayer.ui.components.rememberBrowseContextMenuTrigger
import at.bernhardberger.tvhplayer.ui.components.HomeActivityCard
import at.bernhardberger.tvhplayer.ui.components.HomeAllRecordingsCard
import at.bernhardberger.tvhplayer.ui.components.HomeCardWidth
import at.bernhardberger.tvhplayer.ui.components.HomeCaptionLineGap
import at.bernhardberger.tvhplayer.ui.components.HomeGenreCard
import at.bernhardberger.tvhplayer.ui.components.HomeGenreCardHeight
import at.bernhardberger.tvhplayer.ui.components.HomeRecentChannelTile
import at.bernhardberger.tvhplayer.ui.components.HomeQuietCaptionColor
import at.bernhardberger.tvhplayer.ui.components.HomeRecentTileSize
import at.bernhardberger.tvhplayer.ui.components.HomeTextCard
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseDrawerState
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseNavigationFocus
import at.bernhardberger.tvhplayer.ui.components.ProgrammeArtwork
import at.bernhardberger.tvhplayer.ui.components.RoundIconButton
import at.bernhardberger.tvhplayer.ui.components.WallClock
import at.bernhardberger.tvhplayer.ui.components.WallClockGap
import at.bernhardberger.tvhplayer.ui.components.WALL_CLOCK_TAG
import at.bernhardberger.tvhplayer.ui.player.wallClockMinute
import at.bernhardberger.tvhplayer.ui.components.RowHeading
import at.bernhardberger.tvhplayer.ui.components.RowChangeMotion
import at.bernhardberger.tvhplayer.ui.components.StandardCardTextGap
import at.bernhardberger.tvhplayer.ui.components.StandardProgrammeCard
import at.bernhardberger.tvhplayer.ui.components.StatusBadge
import at.bernhardberger.tvhplayer.ui.components.StatusBadgeTone
import at.bernhardberger.tvhplayer.ui.components.StartKeylineBringIntoViewSpec
import at.bernhardberger.tvhplayer.ui.screens.ChannelsHeadline
import at.bernhardberger.tvhplayer.ui.screens.ChannelsImmersiveBackground
import at.bernhardberger.tvhplayer.ui.screens.ChannelsRowCard
import at.bernhardberger.tvhplayer.ui.screens.ImmersiveHeroWidth
import at.bernhardberger.tvhplayer.ui.components.browseDrawerUnderlap
import at.bernhardberger.tvhplayer.ui.components.browseUnderlap
import at.bernhardberger.tvhplayer.ui.components.cardGlowRoom
import at.bernhardberger.tvhplayer.ui.components.RowTravelMotion
import at.bernhardberger.tvhplayer.ui.components.focusedInfoSwap
import at.bernhardberger.tvhplayer.ui.components.EndHoldOnInterruption
import at.bernhardberger.tvhplayer.ui.components.horizontalHold
import at.bernhardberger.tvhplayer.ui.components.MutedPastRowStart
import at.bernhardberger.tvhplayer.ui.components.browseScreenBackdrop
import at.bernhardberger.tvhplayer.ui.components.rememberHeldBack
import at.bernhardberger.tvhplayer.ui.components.overflowingRowViewport
import at.bernhardberger.tvhplayer.ui.components.progressColor
import at.bernhardberger.tvhplayer.ui.components.recordingStatusSpoken
import at.bernhardberger.tvhplayer.ui.components.rule
import at.bernhardberger.tvhplayer.ui.components.rowContentEmphasis
import at.bernhardberger.tvhplayer.ui.components.watchingIndicator
import java.time.Instant
import kotlin.time.Instant as KotlinInstant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.roundToInt
import androidx.compose.ui.text.rememberTextMeasurer

internal val HomeEndCardKeys = setOf("all-recordings", "all-channels", "all-scheduled")
private val HomeActivationKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
private val HomeRecordKey = Key(android.view.KeyEvent.KEYCODE_MEDIA_RECORD)

/** An ordinary focused row's heading sits at this offset from the page's top edge. */
private val HomeTopSlot = 76.dp

/** The expanded On now row holds its cards at this offset from the page's top edge. */
internal val HomeImmersiveSlot = 344.dp

/** Room the focus ring and card scale need around a card. */
private val HomeFocusRoom = 12.dp

internal val HomeSectionGap = 24.dp
private val HomeRecentSectionGap = 8.dp
internal val HomeHeadingContentGap = 8.dp
private val HomeOnNowHeadingContentGap = 16.dp
private val HomeHeroGap = 16.dp
private val HomeOnNowSectionGap = 16.dp
internal val HomeRecentGap = 16.dp
private val HomeGenreGap = 16.dp
private val HomeUpcomingCardHeight = 76.dp

private val HomeEmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Interrupted moves start at the currently drawn page position, following live row measurements. */
internal class HomePageMotion(initial: HomeSectionKind? = null, immersiveShift: Float = 0f) {
    val progress = Animatable(1f)
    var from by mutableFloatStateOf(0f)
    var destination by mutableFloatStateOf(0f)
    var to by mutableStateOf(initial)
    val above = Animatable(if (initial == HomeSectionKind.ON_NOW) 0f else 1f)
    val aboveShift = Animatable(if (initial == HomeSectionKind.ON_NOW) -immersiveShift else 0f)
    val block = Animatable(if (initial == HomeSectionKind.ON_NOW) 1f else 0f)
    val blockShift = Animatable(0f)
    val background = Animatable(if (initial == HomeSectionKind.ON_NOW) 1f else 0f)
    val heading = Animatable(if (initial == HomeSectionKind.ON_NOW) 0f else 1f)
    var revealFromBottom by mutableStateOf(true)
}

/** The four measured Home transitions, independent of card actions and Channels' own motion. */
@Composable
internal fun rememberHomePageMotion(
    focused: HomeSectionKind?,
    target: (HomeSectionKind?) -> Float,
): HomePageMotion {
    val density = LocalDensity.current
    val motion = remember { HomePageMotion(focused, with(density) { HomeImmersiveSlot.toPx() }) }
    var previous by remember { mutableStateOf(focused) }
    var initialized by remember { mutableStateOf(focused != null) }
    LaunchedEffect(focused) {
        val to = focused
        val from = previous
        if (initialized && to == from) return@LaunchedEffect
        previous = to
        val shift = with(density) { HomeImmersiveSlot.toPx() }
        val blockShift = with(density) { 16.dp.toPx() }
        val expanded = to == HomeSectionKind.ON_NOW
        if (!initialized && to == null) return@LaunchedEffect
        if (!initialized) {
            initialized = true
            motion.to = to
            motion.progress.snapTo(1f)
            motion.background.snapTo(if (expanded) 1f else 0f)
            motion.block.snapTo(if (expanded) 1f else 0f)
            motion.heading.snapTo(if (expanded) 0f else 1f)
            motion.above.snapTo(if (expanded) 0f else 1f)
            motion.aboveShift.snapTo(if (expanded) -shift else 0f)
            motion.blockShift.snapTo(0f)
            return@LaunchedEffect
        }
        motion.from = target(motion.to) + (motion.from - motion.destination) * (1f - motion.progress.value)
        motion.to = to
        motion.destination = target(to)
        motion.progress.snapTo(0f)
        coroutineScope {
            when {
                expanded && (from == null || from.ordinal < HomeSectionKind.ON_NOW.ordinal) -> {
                    motion.revealFromBottom = true
                    motion.blockShift.snapTo(blockShift)
                    launch { motion.progress.animateTo(1f, RowTravelMotion) }
                    launch { motion.above.animateTo(0f, tween(90, easing = LinearEasing)) }
                    launch { motion.aboveShift.animateTo(-shift, tween(90, easing = LinearOutSlowInEasing)) }
                    launch { motion.heading.animateTo(0f, tween(130, easing = LinearEasing)) }
                    launch { motion.background.animateTo(1f, tween(370, 100, LinearEasing)) }
                    launch { motion.block.animateTo(1f, tween(270, 100, LinearEasing)) }
                    launch { motion.blockShift.animateTo(0f, tween(270, 100, HomeEmphasizedEasing)) }
                }
                expanded -> {
                    motion.revealFromBottom = false
                    motion.blockShift.snapTo(-blockShift)
                    motion.above.snapTo(0f)
                    motion.aboveShift.snapTo(-shift)
                    launch { motion.progress.animateTo(1f, tween(370, easing = HomeEmphasizedEasing)) }
                    launch { motion.heading.animateTo(0f, tween(150, 50, LinearEasing)) }
                    launch { motion.background.animateTo(1f, tween(320, 50, LinearEasing)) }
                    launch { motion.block.animateTo(1f, tween(300, 150, LinearEasing)) }
                    launch { motion.blockShift.animateTo(0f, tween(300, 150, HomeEmphasizedEasing)) }
                }
                from == HomeSectionKind.ON_NOW && to != null && to.ordinal > from.ordinal -> {
                    motion.block.snapTo(0f)
                    launch { motion.progress.animateTo(1f, tween(370, easing = LinearOutSlowInEasing)) }
                    launch { motion.background.animateTo(0f, tween(450, easing = FastOutSlowInEasing)) }
                    launch { motion.heading.animateTo(1f, tween(200, 150, LinearEasing)) }
                }
                from == HomeSectionKind.ON_NOW -> {
                    // The compact recent row's caption expands on RowChangeMotion.
                    // Share its clock: otherwise a short page return outlives that
                    // expansion and makes On now reverse in the last frames.
                    launch { motion.progress.animateTo(1f, RowChangeMotion) }
                    launch { motion.block.animateTo(0f, tween(170, easing = LinearEasing)) }
                    launch { motion.blockShift.animateTo(blockShift, tween(170, easing = LinearEasing)) }
                    launch { motion.background.animateTo(0f, tween(270, easing = LinearEasing)) }
                    launch { motion.heading.animateTo(1f, tween(200, 100, LinearEasing)) }
                    launch { motion.above.animateTo(1f, tween(90, 100, LinearEasing)) }
                    launch { motion.aboveShift.animateTo(0f, RowChangeMotion) }
                }
                else -> {
                    launch { motion.progress.animateTo(1f, tween(370, easing = LinearOutSlowInEasing)) }
                    launch { motion.above.animateTo(1f, tween(200, easing = LinearEasing)) }
                    launch { motion.aboveShift.animateTo(0f, tween(200, easing = LinearOutSlowInEasing)) }
                    launch { motion.heading.animateTo(1f, tween(200, easing = LinearEasing)) }
                    launch { motion.background.animateTo(0f, tween(200, easing = LinearEasing)) }
                    launch { motion.block.animateTo(0f, tween(200, easing = LinearEasing)) }
                    launch { motion.blockShift.animateTo(0f, tween(200, easing = LinearOutSlowInEasing)) }
                }
            }
        }
        if (!expanded) {
            motion.above.snapTo(1f)
            motion.aboveShift.snapTo(0f)
            motion.heading.snapTo(1f)
            motion.block.snapTo(0f)
            motion.background.snapTo(0f)
            motion.blockShift.snapTo(0f)
        }
    }
    return motion
}

private fun List<HomeSection>.hasStrictShelfOrder(): Boolean =
    indices.all { it == 0 || this[it - 1].kind < this[it].kind }

private fun stepHomeSections(displayed: List<HomeSection>, target: List<HomeSection>): List<HomeSection> {
    if (!target.hasStrictShelfOrder() || !displayed.hasStrictShelfOrder()) return target
    val index = displayed.indices.firstOrNull { displayed[it] != target.getOrNull(it) } ?: displayed.size
    val old = displayed.getOrNull(index)
    val next = target.getOrNull(index)
    return if (old == null) {
        next?.let { displayed + it } ?: displayed
    } else {
        val stepped = displayed.toMutableList()
        when {
            next == null -> stepped.removeAt(index)
            old.kind == next.kind -> stepped[index] = next
            old.kind > next.kind -> stepped.add(index, next)
            displayed.size > 1 -> stepped.removeAt(index)
            // Attach the successor before removing Home's last row.
            else -> stepped.add(next)
        }
        stepped
    }
}

private class HomeShelfSample(
    val input: HomeInput?,
    val observation: SessionObservation?,
    val nowSec: Long,
    val recordingChannelIds: Set<ChannelId>,
)

/**
 * Home's approved page: the scroll-away header first, then the spec-order sections drawn from the
 * policy's [sections]. Opening cards and loading data remain the caller's responsibility, so card
 * actions are plain callbacks.
 *
 * The header is the page's first item, not a fixed bar. Section headings stay quiet until their row
 * takes focus and only that row shows text below its cards. The page scrolls so the focused row's
 * heading lands in the top slot, or the expanded On now row's cards land in the immersive slot.
 * [initialFocus] decides the deterministic first stop; with no sections the View options button is
 * the page's only stop, which keeps a still-empty Home usable.
 *
 * [observation] and [input] are the caller's current snapshot. Without them the page still renders
 * [sections], but the On now backdrop/headline and the activity/shelf details that need the
 * snapshot are omitted rather than guessed.
 */
@Composable
internal fun HomeContent(
    sections: List<HomeSection>,
    contentPadding: PaddingValues,
    initialFocus: HomeFocusKey?,
    onFocused: (HomeFocusKey) -> Unit,
    modifier: Modifier = Modifier,
    focusEnabled: Boolean = true,
    followInitialFocus: Boolean = false,
    observation: SessionObservation? = null,
    input: HomeInput? = null,
    onActivate: (HomeSection, HomeFocusKey) -> Unit = { _, _ -> },
    onContextMenu: (HomeSection, HomeFocusKey) -> Unit = { _, _ -> },
    viewRequester: FocusRequester = remember { FocusRequester() },
    onViewOptions: () -> Unit = {},
    tagsRequester: FocusRequester = remember { FocusRequester() },
    tag: String? = null,
    onTags: () -> Unit = {},
    restoreTags: Boolean = false,
    onHeaderFocused: () -> Unit = {},
    restoreHeader: Boolean = false,
    emptyFocus: FocusRequester? = null,
    emptyContent: @Composable () -> Unit = {},
    updateHintShown: Boolean = false,
    onWhatsNewOpened: () -> Unit = {},
    liveNowSec: Long? = null,
    rememberedFocus: HomeFocusKey? = null,
    onRecordKey: (HomeSection, HomeFocusKey) -> Unit = { _, _ -> },
) {
    var readingWhatsNew by remember { mutableStateOf(false) }
    var hintFocused by remember { mutableStateOf(false) }
    val hintRequester = remember { FocusRequester() }
    val readerScope = rememberCoroutineScope()
    LaunchedEffect(updateHintShown) {
        if (!updateHintShown && hintFocused && !readingWhatsNew) tagsRequester.requestFocus()
    }
    if (readingWhatsNew) {
        at.bernhardberger.tvhplayer.ui.screens.settings.AboutReadingDialog(
            stringResource(R.string.whats_new), "CHANGELOG.md",
        ) {
            readingWhatsNew = false
            readerScope.launch {
                withFrameNanos { }
                tagsRequester.requestFocus()
            }
        }
    }
    val direction = LocalLayoutDirection.current
    val ltr = direction == LayoutDirection.Ltr
    val startPadding = contentPadding.calculateStartPadding(direction)
    val endPadding = contentPadding.calculateEndPadding(direction)
    val keyline = startPadding + TvBrowseLeadingInset
    val endMargin = maxOf(endPadding, TvBrowseTrailingInset)
    val locale = LocalConfiguration.current.locales[0]
    val density = LocalDensity.current
    // Quiet headings reserve less height; their focused drawing overflows upward.
    // Keep that full-size drawing at the ordinary 76dp slot, including at large fonts.
    val headingHeight = rememberTextMeasurer().measure(
        "Ag", style = MaterialTheme.typography.headlineMedium, maxLines = 1).size.height
    val headingGrowth = with(density) { (headingHeight - (headingHeight * (18f / 28f)).roundToInt()).toDp() }
    val ordinarySlot = HomeTopSlot + headingGrowth
    val systemZone = ZoneId.systemDefault()
    val zone = remember { systemZone }
    val clock = rememberCurrentEpochSeconds()
    val nowSec = input?.nowSec ?: clock()
    val labelNowSec = liveNowSec ?: nowSec
    val labelClock = rememberUpdatedState(labelNowSec)
    // The rail target changes on each step; keep shelves skippable and resolve it during focus search.
    val rail = rememberUpdatedState(LocalBrowseNavigationFocus.current ?: FocusRequester.Default)
    val drawerState = LocalBrowseDrawerState.current
    var revealFinished by remember { mutableStateOf(false) }
    val latestTarget by rememberUpdatedState(sections)
    val displayed = remember {
        object {
            var sections = emptyList<HomeSection>()
            var samples = emptyMap<HomeSectionKind, HomeShelfSample>()
            var observation: SessionObservation? = null
            var frame = 0
            var revealFinished = false
        }
    }
    var sectionFrame by remember { mutableIntStateOf(0) }
    LaunchedEffect(revealFinished, sections) {
        if (!revealFinished) return@LaunchedEffect
        while (displayed.sections != latestTarget) {
            withFrameNanos { if (displayed.sections != latestTarget) sectionFrame++ }
        }
    }
    // Frame callbacks precede recomposition. Use the target passed to this composition, not
    // the previously composed target, if a new publication and a frame arrive together.
    val frame = sectionFrame
    val sessionChanged = displayed.observation?.currentSession !== observation?.currentSession
    val pageSections = when {
        !displayed.revealFinished || sessionChanged -> sections
        frame == displayed.frame -> displayed.sections
        else -> stepHomeSections(displayed.sections, sections)
    }
    val activeRecordingIds = remember(input?.dvrEntries, nowSec) {
        activeRecordingChannelIds(input?.dvrEntries.orEmpty(), nowSec)
    }
    val recordingChannelIds = remember(activeRecordingIds) { activeRecordingIds }
    val targetSample = remember(input, observation, nowSec, recordingChannelIds) {
        HomeShelfSample(input, observation, nowSec, recordingChannelIds)
    }
    val targetByKind = remember(sections) { sections.associateBy { it.kind } }
    val samples = pageSections.associate { section ->
        // A queued row still uses the input and admission that produced its displayed cards.
        val oldSample = displayed.samples[section.kind]
        val sample = if (!sessionChanged && section != targetByKind[section.kind]) oldSample else null
        section.kind to (sample ?: targetSample)
    }
    SideEffect {
        displayed.sections = pageSections
        displayed.samples = samples
        displayed.observation = observation
        displayed.frame = frame
        displayed.revealFinished = revealFinished
    }
    val initialKey = remember(pageSections, initialFocus, rememberedFocus, followInitialFocus) {
        initialFocus ?: rememberedFocus?.takeUnless { followInitialFocus }?.let { previous ->
            if (previous.item in HomeEndCardKeys && pageSections.any { it.kind == previous.section }) previous
            else homeRestoreFocus(pageSections, previous)
        } ?: homeInitialFocus(pageSections)
    }
    var focusedSection by remember { mutableStateOf(initialKey?.section.takeUnless { restoreHeader }) }
    var hasHomeFocus by remember { mutableStateOf(false) }
    var revealedSections by remember(observation?.currentSession) { mutableIntStateOf(1) }
    // Keep visited rows' horizontal position, and attach the next Down target as focus moves.
    var visitedThrough by remember(observation?.currentSession) { mutableIntStateOf(-1) }
    val requiredRows = maxOf(
        1 + pageSections.indexOfFirst { it.kind == initialKey?.section },
        1 + pageSections.indexOfLast { it.kind.ordinal <= visitedThrough },
        if (hasHomeFocus) 2 + pageSections.indexOfFirst { it.kind == focusedSection } else 0,
    )
    val renderedSections = if (revealedSections >= pageSections.size) pageSections
        else pageSections.take(maxOf(revealedSections, requiredRows))
    val hasSections = renderedSections.isNotEmpty()
    val latestSections by rememberUpdatedState(renderedSections)
    val onNow = renderedSections.filterIsInstance<HomeSection.OnNow>().firstOrNull()
    val onNowSample = samples[HomeSectionKind.ON_NOW] ?: targetSample
    val onNowObservation = onNowSample.observation
    val onNowSec = onNowSample.nowSec
    val latestOnNowObservation = rememberUpdatedState(onNowObservation)
    val firstSection = renderedSections.firstOrNull()?.kind
    val requesters = remember {
        HomeSectionKind.entries.associateWith { FocusRequester() }
    }
    var focusedPrecedingSections by remember {
        mutableStateOf(renderedSections.takeWhile { it.kind != focusedSection }.map { it.kind })
    }
    var entryFocusApplied by remember { mutableStateOf(false) }
    var previousFocusEnabled by remember { mutableStateOf(false) }
    var emptyHasFocus by remember { mutableStateOf(false) }
    var focusedCard by remember { mutableStateOf<HomeFocusKey?>(null) }
    var focusedOnNow by remember { mutableStateOf<ChannelId?>(null) }
    // On a return the rail can keep focus, so no card reports itself; the remembered one still shows.
    val restoredOnNow = remember(renderedSections, initialKey) {
        val items = renderedSections.filterIsInstance<HomeSection.OnNow>().firstOrNull()?.items.orEmpty()
        initialKey?.takeIf { it.section == HomeSectionKind.ON_NOW }
            ?.let { items.getOrNull(it.position.coerceAtMost(items.lastIndex)) }?.channel?.id
    }
    var onNowHeld by remember { mutableStateOf(false) }
    val tops = remember { mutableStateMapOf<HomeSectionKind, Float>() }
    var onNowRowTop by remember { mutableFloatStateOf(0f) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var contentEnd by remember { mutableFloatStateOf(0f) }
    // The focused row's settled page offset minus its top: what holds its place on screen.
    var focusedRowAnchor by remember { mutableStateOf<Float?>(null) }

    val insertedAboveFocus: (HomeSectionKind?) -> Boolean = { kind ->
        kind != null && kind == focusedSection &&
            renderedSections.takeWhile { it.kind != kind }.any { it.kind !in focusedPrecedingSections }
    }
    val scrollTarget: (HomeSectionKind?) -> Float = { kind ->
        val viewport = viewportHeight.toFloat()
        val topSlot = with(density) { ordinarySlot.toPx() }
        val desired = when (kind) {
            null -> 0f
            HomeSectionKind.ON_NOW ->
                (tops[kind] ?: 0f) + onNowRowTop - with(density) { HomeImmersiveSlot.toPx() }
            firstSection -> 0f
            else -> ((tops[kind] ?: 0f) - topSlot).coerceAtLeast(0f)
        }
        // On a short page, a row inserted above must not push the focused row down, whatever
        // happens below it. Hold the row where it was until the viewer changes rows.
        val heldOffset = if (insertedAboveFocus(kind)) {
            focusedRowAnchor?.let { anchor -> tops[kind]?.plus(anchor) }
        } else {
            null
        }
        // The anchor must not depend on whether the last shelf is mounted: its own
        // visibility depends on this offset. Only a complete page has a known end.
        if (heldOffset != null || renderedSections.size == pageSections.size) {
            minOf(desired, (heldOffset ?: (contentEnd - viewport)).coerceAtLeast(0f))
        } else desired
    }
    val currentScrollTarget by rememberUpdatedState(scrollTarget)
    val currentInsertedAboveFocus by rememberUpdatedState(insertedAboveFocus)
    // Follows captions collapsing and rows revealing; the insertion itself must not move it.
    LaunchedEffect(focusedSection) {
        val kind = focusedSection ?: return@LaunchedEffect
        snapshotFlow {
            if (currentInsertedAboveFocus(kind)) null else tops[kind]?.let { currentScrollTarget(kind) - it }
        }.filterNotNull().collect { focusedRowAnchor = it }
    }
    val motion = rememberHomePageMotion(focusedSection, scrollTarget)
    val scrollPx by remember(motion, scrollTarget) {
        derivedStateOf {
            // Caption collapse changes both row tops and the content-end clamp. Anchor
            // remaining travel to that live target rather than easing its layout drift
            // a second time (which drove rows past their slot and back).
            scrollTarget(motion.to) +
                (motion.from - motion.destination) * (1f - motion.progress.value)
        }
    }

    // Cover both the visible viewport and the scroll destination. Stop at the first
    // fully offscreen row, keeping visited rows and focus targets attached.
    val nextReveal by rememberUpdatedState {
        val mounted = renderedSections.size
        val bottom = viewportHeight + maxOf(scrollPx, scrollTarget(focusedSection))
        val outside = if (mounted > requiredRows && viewportHeight > 0) {
            renderedSections.indexOfFirst { (tops[it.kind] ?: 0f) >= bottom }
        } else -1
        when {
            outside >= 0 -> maxOf(1, requiredRows, outside)
            mounted == pageSections.size || (viewportHeight > 0 && contentEnd >= bottom) -> mounted
            else -> mounted + 1
        }
    }
    LaunchedEffect(hasSections, observation?.currentSession) {
        if (!hasSections) return@LaunchedEffect
        while (true) {
            if (nextReveal() == revealedSections) {
                revealFinished = true
                snapshotFlow { nextReveal() }.first { it != revealedSections }
            }
            withFrameNanos { }
            revealedSections = nextReveal()
        }
    }

    // Metadata ticks and ordinary D-pad moves must not replay entry focus. Request it on entry,
    // after the first rows arrive, or when the destination regains ownership after a dialog.
    val pendingPriority = followInitialFocus && homeInitialFocus(sections) != homeInitialFocus(renderedSections)
    LaunchedEffect(focusEnabled, hasSections, emptyFocus, initialKey, followInitialFocus, pendingPriority) {
        val regainingOwnership = focusEnabled && !previousFocusEnabled
        previousFocusEnabled = focusEnabled
        if (!focusEnabled || pendingPriority) return@LaunchedEffect
        fun keepCurrentFocus(): Boolean {
            val settled = entryFocusApplied && !emptyHasFocus && !restoreHeader && !followInitialFocus
            return settled && (hasHomeFocus || (hasSections && !regainingOwnership))
        }
        // Widget focus changes precede composition's drawerActive feedback: never take focus back
        // from an opening drawer.
        withFrameNanos { }
        if (drawerState?.currentValue == DrawerValue.Open) return@LaunchedEffect
        if (keepCurrentFocus()) return@LaunchedEffect
        val target = if (restoreHeader) (if (restoreTags) tagsRequester else viewRequester) else initialKey?.let { requesters[it.section] } ?: emptyFocus ?: viewRequester
        repeat(60) {
            if (drawerState?.currentValue == DrawerValue.Open) return@LaunchedEffect
            if (keepCurrentFocus()) return@LaunchedEffect
            // A lazy row may still be composing its newly scrolled-to initial card.
            if (runCatching { target.requestFocus() }.getOrDefault(false)) {
                entryFocusApplied = true
                return@LaunchedEffect
            }
            withFrameNanos { }
        }
        // Never strand focus on the invisible action: the header takes over, else the slot goes.
        if (hasSections && emptyHasFocus && !runCatching { viewRequester.requestFocus() }.getOrDefault(false)) {
            emptyHasFocus = false
        }
    }

    LaunchedEffect(pageSections, focusEnabled, revealedSections) {
        if (!focusEnabled || followInitialFocus) return@LaunchedEffect
        val previous = focusedCard ?: return@LaunchedEffect
        if (!focusEnabled || drawerState?.currentValue == DrawerValue.Open) return@LaunchedEffect
        val previousShelfVisible = renderedSections.any { it.kind == previous.section }
        if (previous.item in HomeEndCardKeys && previousShelfVisible) return@LaunchedEffect
        val restored = homeRestoreFocus(pageSections, previous)
        if (restored != null && renderedSections.none { it.kind == restored.section }) return@LaunchedEffect
        if (restored?.section == previous.section && restored.item == previous.item) return@LaunchedEffect
        withFrameNanos { }
        if (!focusEnabled || drawerState?.currentValue == DrawerValue.Open) return@LaunchedEffect
        runCatching { (restored?.let { requesters[it.section] } ?: emptyFocus ?: viewRequester).requestFocus() }
    }

    BoxWithConstraints(
        modifier.fillMaxSize().onGloballyPositioned { viewportHeight = it.size.height }
            .onKeyEvent { it.key == HomeRecordKey }
            .onFocusChanged { hasHomeFocus = it.hasFocus }
            .focusProperties {
                onEnter = {
                    // The rail's Right entry must not spatially select the bottom summary card.
                    val awayFromNavigation = if (direction == LayoutDirection.Ltr) {
                        FocusDirection.Right
                    } else {
                        FocusDirection.Left
                    }
                    if (requestedFocusDirection == awayFromNavigation) {
                        val key = (focusedCard ?: initialKey)?.takeIf { target -> renderedSections.any { it.kind == target.section } }
                        runCatching { (key?.let { requesters[it.section] } ?: emptyFocus ?: viewRequester).requestFocus() }
                    }
                }
            }.focusGroup(),
    ) {
        val halfWidth = ((maxWidth - keyline - endMargin - TvGridGutter) / 2).coerceAtLeast(0.dp)
        val cardWidth = homeRowCardWidth(maxWidth - keyline - endMargin, 4, TvGridGutter)
        val recentWidth = homeRowCardWidth(maxWidth - keyline - endMargin, 6, HomeRecentGap)
        val emptyHeight = (maxHeight - HomeTopSlot).coerceAtLeast(0.dp)
        if (onNowObservation != null && onNow != null) {
            // The backdrop runs under the rail, so the fade's layer has to reach the screen edge too.
            Box(
                Modifier.fillMaxSize().browseScreenBackdrop().testTag("home-immersive-background")
                    .graphicsLayer { alpha = motion.background.value },
            ) {
                ChannelsImmersiveBackground(
                    channels = onNow.items.map { it.channel },
                    order = onNow.items.map { it.channel.id },
                    channelId = { focusedOnNow ?: restoredOnNow },
                    held = { onNowHeld },
                    observation = onNowObservation,
                    nowSec = { onNowSec },
                    logoTop = contentPadding.calculateTopPadding() + TvBrowseHeaderHeight,
                    endInset = endMargin,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        CompositionLocalProvider(LocalContentColor provides TvTextColors.primary) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .graphicsLayer { translationY = -scrollPx }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val index = renderedSections.indexOfFirst { it.kind == focusedSection }
                        when (event.key) {
                            Key.DirectionDown -> {
                                val next = if (focusedSection == null) firstSection else renderedSections.getOrNull(index + 1)?.kind
                                next?.let { runCatching { requesters[it]?.requestFocus() ?: false }.getOrDefault(false) } ?: false
                            }
                            Key.DirectionUp -> if (index == 0) tagsRequester.requestFocus()
                                else renderedSections.getOrNull(index - 1)?.kind?.let {
                                    runCatching { requesters[it]?.requestFocus() ?: false }.getOrDefault(false)
                                } ?: false
                            else -> false
                        }
                    },
            ) {
                HomeHeader(
                    // Keep a focused hint attached until the tag accepts the hand-off.
                    updateHintShown = updateHintShown || (hintFocused && !readingWhatsNew),
                    hintRequester = hintRequester,
                    onHintFocusChanged = { hintFocused = it },
                    onWhatsNew = { hintFocused = false; readingWhatsNew = true; onWhatsNewOpened() },
                    nowSec = wallClockMinute(labelNowSec),
                    endMargin = endMargin,
                    viewRequester = viewRequester,
                    firstSectionRequester = firstSection?.let(requesters::get) ?: emptyFocus,
                    rail = rail,
                    ltr = ltr,
                    onFocused = { focusedSection = null; focusedCard = null; onHeaderFocused() },
                    onViewOptions = onViewOptions,
                    tagsRequester = tagsRequester,
                    tag = tag,
                    onTags = onTags,
                    // A negative page offset makes room for a first/early immersive row; it must
                    // not drag the header down into that row's content block.
                    modifier = Modifier.graphicsLayer {
                        translationY = minOf(scrollPx, 0f) + motion.aboveShift.value
                        alpha = motion.above.value
                    },
                )
                val topSlot = if (renderedSections.firstOrNull()?.headingTitle() != null) ordinarySlot else HomeTopSlot
                Spacer(Modifier.height((topSlot - TvGridVerticalMargin - TvBrowseHeaderHeight).coerceAtLeast(0.dp)))
                // Keep the focused action attached until the first card accepts focus. Removing
                // it first lets non-touch-mode focus search escape to the navigation rail.
                if (!hasSections || emptyHasFocus) {
                    val handingOff = hasSections
                    Box(Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, if (handingOff) 0 else placeable.height) {
                                placeable.place(0, 0)
                            }
                        }
                        .height(emptyHeight)
                        .graphicsLayer { alpha = if (handingOff) 0f else 1f }
                        .onFocusChanged { emptyHasFocus = it.hasFocus }
                        // Invisible during the hand-off, so it can be neither pressed nor announced.
                        .onPreviewKeyEvent { handingOff && it.key in HomeActivationKeys }
                        .then(if (handingOff) Modifier.clearAndSetSemantics { } else Modifier)) { emptyContent() }
                }
                renderedSections.forEach { section -> key(section.kind) {
                    val kind = section.kind
                    val sample = requireNotNull(samples[kind])
                    val shelfClock = rememberUpdatedState(sample.nowSec)
                    val focused = focusedSection == kind
                    val emphasisState = animateFloatAsState(if (focused) 1f else 0f, RowChangeMotion, label = "home-row-emphasis")
                    val emphasis = { emphasisState.value }
                    val lastIndex = (section.itemCount() - 1 +
                        when (section) {
                            is HomeSection.ContinueWatching, is HomeSection.ExpiringSoon,
                            is HomeSection.RecentlyRecorded, is HomeSection.RecentChannels -> 1
                            else -> 0
                        })
                        .coerceAtLeast(0)
                    val entryIndex = initialKey?.takeIf { it.section == kind }?.let {
                        if (it.item in HomeEndCardKeys) lastIndex else it.position.coerceIn(0, lastIndex)
                    } ?: 0
                    val entry = requireNotNull(requesters[kind])
                    val onNowSection = section as? HomeSection.OnNow
                    val onSectionFocus = {
                        visitedThrough = maxOf(visitedThrough, kind.ordinal)
                        if (focusedSection != kind) {
                            focusedPrecedingSections = latestSections.takeWhile { it.kind != kind }.map { it.kind }
                            focusedSection = kind
                            if (kind == HomeSectionKind.ON_NOW) {
                                focusedOnNow = onNowSection?.items?.firstOrNull()?.channel?.id
                            }
                        }
                    }
                    val onCardFocus: (Int, String) -> Unit = { index, key ->
                        onSectionFocus()
                        focusedCard = HomeFocusKey(kind, key, index)
                        if (!pendingPriority) onFocused(HomeFocusKey(kind, key, index))
                    }
                    val activate: (Int, String) -> Unit = { index, key ->
                        latestSections.firstOrNull { it.kind == kind }?.let {
                            onActivate(it, HomeFocusKey(kind, key, index))
                        }
                    }
                    val contextMenu: (Int, String) -> Unit = { index, key ->
                        latestSections.firstOrNull { it.kind == kind }?.let {
                            onContextMenu(it, HomeFocusKey(kind, key, index))
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                if (kind.ordinal < HomeSectionKind.ON_NOW.ordinal) {
                                    alpha = motion.above.value
                                    translationY = motion.aboveShift.value
                                }
                            }
                            .testTag("home-section-${kind.name}")
                            .onGloballyPositioned {
                                // Scroll destinations are layout coordinates, not the departing
                                // row's animated parallax. Feeding that shift back into the page
                                // target made warm Home's Up-out overshoot and reverse.
                                tops[kind] = it.positionInParent().y -
                                    if (kind.ordinal < HomeSectionKind.ON_NOW.ordinal) motion.aboveShift.value else 0f
                            }
                            .onFocusChanged { if (it.hasFocus) onSectionFocus() }
                            .onPreviewKeyEvent { event ->
                                if (event.key != HomeRecordKey) return@onPreviewKeyEvent false
                                // Only a card inside this row can send an event through here.
                                if (focusEnabled && event.type == KeyEventType.KeyDown &&
                                    event.nativeKeyEvent.repeatCount == 0
                                ) {
                                    focusedCard?.takeIf { it.section == kind }?.let { onRecordKey(section, it) }
                                }
                                true
                            },
                    ) {
                        val headingTitle = section.headingTitle()
                        Box(Modifier.fillMaxWidth()) {
                            if (headingTitle != null) {
                                RowHeading(
                                    title = headingTitle,
                                    emphasis = if (kind == HomeSectionKind.ON_NOW) ({ 0f }) else emphasis,
                                    modifier = Modifier.padding(start = keyline)
                                        .testTag("home-heading-${kind.name}"),
                                    quietScale = 18f / 28f,
                                    focusOverflow = section.focusOverflow(halfWidth),
                                    bottomSpace = (if (onNowSection != null) HomeOnNowHeadingContentGap else HomeHeadingContentGap) - HomeFocusRoom +
                                        section.focusOverflow(halfWidth) - 1.dp,
                                )
                            }
                            if (onNowSection != null && onNowObservation != null) {
                                val item = onNowSection.items.firstOrNull { it.channel.id == (focusedOnNow ?: restoredOnNow) }
                                    ?: onNowSection.items.firstOrNull()
                                if (item != null) {
                                    HomeOnNowDetails(
                                        item = item,
                                        held = onNowHeld,
                                        observation = onNowObservation,
                                        recordingChannelIds = sample.recordingChannelIds,
                                        nowSec = onNowSec,
                                        keyline = keyline,
                                        motion = motion,
                                        modifier = Modifier.align(Alignment.BottomStart),
                                    )
                                }
                            }
                        }
                        when (section) {
                            is HomeSection.CurrentActivity -> HomeActivityRow(
                                items = activityCards(section.items, sample.input),
                                width = halfWidth,
                                keyline = keyline,
                                emphasis = emphasis,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                nowSec = sample.nowSec,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                                onContextMenu = contextMenu,
                            )

                            is HomeSection.RecentChannels -> HomeRecentRow(
                                items = section.items,
                                recordingChannelIds = sample.recordingChannelIds,
                                width = recentWidth,
                                keyline = keyline,
                                emphasis = emphasis,
                                textShown = focused,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                                onContextMenu = contextMenu,
                            )

                            is HomeSection.OnNow -> HomeOnNowRow(
                                items = section.items,
                                observation = latestOnNowObservation,
                                width = cardWidth,
                                keyline = keyline,
                                emphasis = emphasis,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                nowSec = onNowSec,
                                recordingChannelIds = sample.recordingChannelIds,
                                onActivate = activate,
                                onContextMenu = contextMenu,
                                onCardFocus = { index, channelId ->
                                    onCardFocus(index, "onnow:${channelId.value}")
                                    focusedOnNow = channelId
                                },
                                onRowTop = { onNowRowTop = it },
                                onHold = { onNowHeld = it },
                            )

                            is HomeSection.Genres -> HomeGenreRow(
                                items = section.items,
                                keyline = keyline,
                                emphasis = emphasis,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                            )

                            is HomeSection.ContinueWatching -> HomeShelfRow(
                                items = recordingShelfCards(section.items, sample.input),
                                width = cardWidth,
                                continueWatching = true,
                                keyline = keyline,
                                emphasis = emphasis,
                                textShown = focused,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                clock = shelfClock,
                                labelClock = labelClock,
                                systemZone = systemZone,
                                locale = locale,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                                onContextMenu = contextMenu,
                            )

                            is HomeSection.ExpiringSoon, is HomeSection.RecentlyRecorded -> HomeShelfRow(
                                items = recordingShelfCards(section.recordingShelfItems(), sample.input),
                                width = cardWidth,
                                continueWatching = false,
                                keyline = keyline,
                                emphasis = emphasis,
                                textShown = focused,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                rail = rail,
                                ltr = ltr,
                                clock = shelfClock,
                                labelClock = labelClock,
                                systemZone = systemZone,
                                locale = locale,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                                onContextMenu = contextMenu,
                            )

                            is HomeSection.Upcoming -> HomeUpcomingRow(
                                items = section.items,
                                keyline = keyline,
                                emphasis = emphasis,
                                entry = entry,
                                entryIndex = entryIndex,
                                followInitialFocus = followInitialFocus && focusEnabled,
                                clock = labelClock,
                                zone = zone,
                                systemZone = systemZone,
                                locale = locale,
                                rail = rail,
                                ltr = ltr,
                                onCardFocus = onCardFocus,
                                onActivate = activate,
                            )
                        }
                    }
                    Spacer(Modifier.height(when {
                        onNowSection != null -> HomeOnNowSectionGap
                        kind == HomeSectionKind.RECENT_CHANNELS -> HomeRecentSectionGap
                        else -> HomeSectionGap
                    }))
                } }
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(0.dp)
                        .onGloballyPositioned { contentEnd = it.positionInParent().y },
                )
            }
        }
        if (focusedSection == HomeSectionKind.ON_NOW) {
            androidx.tv.material3.Icon(painterResource(AppR.drawable.ic_expand_less), null,
                Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(30.dp)
                    .testTag("home-up-hint").semantics { hideFromAccessibility() },
                tint = TvTextColors.secondary.copy(alpha = 0.5f))
        }
        // The expanded On now view has scrolled the header away; its clock stands in the header's
        // place on its own and fades with the view's backdrop.
        val immersiveClock by remember { derivedStateOf { motion.background.value > 0f } }
        if (onNow != null && immersiveClock) {
            WallClock(
                { labelNowSec },
                Modifier.align(Alignment.TopEnd).padding(top = TvGridVerticalMargin, end = endMargin)
                    .graphicsLayer {
                        alpha = motion.background.value
                        // The lines overflow the 40dp band; an offscreen layer would clip them.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .testTag("home-immersive-clock"),
            )
        }
    }
}

internal fun homeRowCardWidth(contentWidth: Dp, columns: Int, gap: Dp): Dp =
    ((contentWidth - gap * (columns - 1)) / columns).coerceAtLeast(0.dp)

private val HomeHeaderSpacing = 16.dp

/** The Tags and View options header ending in the wall clock, the page's first scrolling item. */
@Composable
private fun HomeHeader(
    updateHintShown: Boolean,
    hintRequester: FocusRequester,
    onHintFocusChanged: (Boolean) -> Unit,
    onWhatsNew: () -> Unit,
    nowSec: Long,
    endMargin: Dp,
    viewRequester: FocusRequester,
    firstSectionRequester: FocusRequester?,
    rail: State<FocusRequester>,
    ltr: Boolean,
    onFocused: () -> Unit,
    onViewOptions: () -> Unit,
    tagsRequester: FocusRequester,
    tag: String?,
    onTags: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The clock is measured first, so it always gets its reserved width on the end edge; the
    // buttons share what is left.
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = TvGridVerticalMargin, end = endMargin)
            .height(TvBrowseHeaderHeight)
            .testTag("home-header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(HomeHeaderSpacing, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (updateHintShown) {
                RoundIconButton(
                    icon = painterResource(AppR.drawable.ic_auto_awesome),
                    label = stringResource(R.string.whats_new),
                    value = stringResource(
                        R.string.whats_new_hint,
                        at.bernhardberger.tvhplayer.BuildConfig.VERSION_NAME,
                    ),
                    active = false,
                    onClick = onWhatsNew,
                    focusRequester = hintRequester,
                    onFocused = onFocused,
                    modifier = Modifier.onFocusChanged { onHintFocusChanged(it.isFocused) }.focusProperties {
                        up = FocusRequester.Cancel
                        down = firstSectionRequester ?: FocusRequester.Cancel
                        if (ltr) {
                            left = rail.value
                            right = tagsRequester
                        } else {
                            right = rail.value
                            left = tagsRequester
                        }
                    }.testTag("home-update-hint"),
                )
            }
            RoundIconButton(icon = painterResource(AppR.drawable.ic_sell),
                label = stringResource(R.string.browse_tags), value = tag ?: stringResource(R.string.all_channels),
                active = tag != null, onClick = onTags, focusRequester = tagsRequester, onFocused = onFocused,
                modifier = Modifier.focusProperties {
                    up = FocusRequester.Cancel
                    down = firstSectionRequester ?: FocusRequester.Cancel
                    val leading = if (updateHintShown) hintRequester else rail.value
                    if (ltr) { left = leading; right = viewRequester } else { right = leading; left = viewRequester }
                }.testTag("home-tags-button"))
            RoundIconButton(
                icon = painterResource(AppR.drawable.ic_tune),
                label = stringResource(R.string.channels_view_options),
                onClick = onViewOptions,
                focusRequester = viewRequester,
                onFocused = onFocused,
                modifier = Modifier
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = firstSectionRequester ?: FocusRequester.Cancel
                        if (ltr) {
                            left = tagsRequester
                            right = FocusRequester.Cancel
                        } else {
                            right = tagsRequester
                            left = FocusRequester.Cancel
                        }
                    }
                    .testTag("home-view-button"),
            )
        }
        WallClock({ nowSec }, Modifier.padding(start = WallClockGap).testTag(WALL_CLOCK_TAG))
    }
}

/**
 * A Home card row: the same under-the-rail overhang, muted leaving card, glow room and keyline scroll
 * target the Channels rows use. The row is the section's stable [entry] focus destination; it
 * restores its last focused card, falling back to [entryIndex] on initial entry.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> HomeCardRow(
    items: List<T>,
    itemKey: (T) -> Any,
    keyline: Dp,
    gap: Dp,
    emphasis: () -> Float,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    modifier: Modifier = Modifier,
    onHold: (Boolean) -> Unit = {},
    itemContent: @Composable (index: Int, item: T, modifier: Modifier) -> Unit,
) {
    val underlap = browseDrawerUnderlap()
    val start = keyline + underlap
    val density = LocalDensity.current
    val offscreenPx = with(density) { CompactZapRowOffscreen.roundToPx() }
    EndHoldOnInterruption(onHold)
    val gapPx = with(density) { gap.toPx() }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = entryIndex.coerceAtLeast(0))
    var rememberedIndex by remember { mutableIntStateOf(entryIndex) }
    var rememberedKey by remember { mutableStateOf(items.getOrNull(entryIndex)?.let(itemKey)) }
    val initialItemKey = items.getOrNull(entryIndex)?.let(itemKey)
    LaunchedEffect(followInitialFocus, initialItemKey, entryIndex) {
        if (followInitialFocus && initialItemKey != null) {
            // Key anchoring can leave the new first card outside the composed viewport.
            // Scrolling forces its layout before the entry request can succeed.
            state.scrollToItem(entryIndex)
        }
    }
    // Before input, entry follows the current initial card rather than its remembered child.
    val restoredIndex = if (followInitialFocus) entryIndex else
        items.indexOfFirst { itemKey(it) == rememberedKey }.takeIf { it >= 0 }
        ?: rememberedIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides StartKeylineBringIntoViewSpec(
            with(density) { start.toPx() } + offscreenPx.toFloat(),
        ),
    ) {
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(gap),
            contentPadding = PaddingValues(
                start = start + CompactZapRowOffscreen,
                end = keyline + CompactZapRowOffscreen,
                top = CardGlowReach,
                bottom = CardGlowReach,
            ),
            modifier = modifier
                .browseUnderlap(underlap)
                .fillMaxWidth()
                .cardGlowRoom(top = CardGlowReach - HomeFocusRoom)
                .rowContentEmphasis(emphasis)
                .onFocusChanged { if (!it.hasFocus) onHold(false) }
                .onPreviewKeyEvent { event ->
                    event.horizontalHold()?.let(onHold)
                    // The row's end is where Right stops; it must not search its way to the header.
                    event.type == KeyEventType.KeyDown && event.key == (if (ltr) Key.DirectionRight else Key.DirectionLeft) &&
                        items.indexOfFirst { itemKey(it) == rememberedKey } == items.lastIndex
                }
                // LazyRow supplies the focus group. Entry targets its remembered card directly;
                // requesting the group permits geometric search to choose a different child.
                .overflowingRowViewport(offscreenPx),
        ) {
            itemsIndexed(items, key = { _, item -> itemKey(item) }) { index, item ->
                val itemModifier = Modifier
                    .then(if (index == restoredIndex) Modifier.focusRequester(entry) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused) {
                            rememberedKey = itemKey(item)
                            rememberedIndex = index
                        }
                    }
                    .then(
                        if (index == 0) {
                            Modifier.focusProperties {
                                if (ltr) left = rail.value else right = rail.value
                            }
                        } else {
                            Modifier
                        },
                    )
                // The card and any label below it run on under the navigation drawer past the keyline.
                MutedPastRowStart(state, index, gapPx, emphasis, { rememberedKey == itemKey(item) }) {
                    itemContent(index, item, itemModifier)
                }
            }
        }
    }
}

private data class ActivityCard(
    val item: CurrentActivityItem,
    val recording: DvrEntry?,
    val channel: Channel?,
    val event: EpgEvent?,
)

@Composable
private fun activityCards(items: List<CurrentActivityItem>, input: HomeInput?): List<ActivityCard> {
    val cards = remember(items, input?.channels, input?.currentEvents, input?.dvrEntries) {
        items.map { item ->
            val liveId = (item.playing as? HomePlaying.LiveChannel)?.channelId
            val recording = item.recording ?: (item.playing as? HomePlaying.Recording)?.entryId
                ?.let { id -> input?.dvrEntries?.firstOrNull { it.id == id } }
            val channelId = liveId ?: recording?.channelId
            ActivityCard(item, recording, input?.channels?.firstOrNull { it.id == channelId },
                liveId?.let { input?.currentEvents?.get(it) })
        }
    }
    return remember(cards) { cards }
}

@Composable
private fun HomeActivityRow(
    items: List<ActivityCard>,
    width: Dp,
    keyline: Dp,
    emphasis: () -> Float,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    nowSec: Long,
    onCardFocus: (Int, String) -> Unit,
    onActivate: (Int, String) -> Unit,
    onContextMenu: (Int, String) -> Unit,
) {
    HomeCardRow(
        items = items,
        itemKey = { activityKey(it.item) },
        keyline = keyline,
        gap = TvGridGutter,
        emphasis = emphasis,
        entry = entry,
        entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail,
        ltr = ltr,
    ) { index, card, itemModifier ->
        val (item, runningRecording, channel) = card
        val event = card.event
        val playing = item.playing
        val recordingLabel = item.recording?.let { recordingStatusSpoken(it.state, it.rule) }
        val title = event?.title?.takeIf(String::isNotBlank)
            ?: runningRecording?.title?.takeIf(String::isNotBlank)
            ?: stringResource(R.string.no_epg)
        val channelLabel = channel?.let {
            channelTitleText(
                it.visibleChannelNumber,
                it.name.orEmpty(),
            )
        } ?: runningRecording?.channelName.orEmpty()
        val description = listOfNotNull(recordingLabel, title, channelLabel)
            .filter(String::isNotBlank)
            .joinToString(", ")
        HomeActivityCard(
            channel = channel,
            event = event,
            entry = runningRecording,
            playing = playing != null,
            playingRecording = playing is HomePlaying.Recording,
            nowSec = nowSec,
            width = width,
            description = description,
            onClick = { onActivate(index, activityKey(item)) },
            onLongClick = if (playing !is HomePlaying.LiveChannel) ({ onContextMenu(index, activityKey(item)) }) else null,
            modifier = itemModifier
                .testTag("home-activity-$index")
                .onFocusChanged { if (it.isFocused) onCardFocus(index, activityKey(item)) },
        )
    }
}

@Composable
private fun HomeRecentRow(
    items: List<at.bernhardberger.tvhplayer.core.RecentChannelItem>,
    recordingChannelIds: Set<ChannelId>,
    width: Dp,
    keyline: Dp,
    emphasis: () -> Float,
    textShown: Boolean,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    onCardFocus: (Int, String) -> Unit,
    onActivate: (Int, String) -> Unit,
    onContextMenu: (Int, String) -> Unit,
) {
    HomeCardRow(
        items = items + listOf(null),
        itemKey = { it?.channel?.id?.value ?: "all-channels" },
        keyline = keyline,
        gap = HomeRecentGap,
        emphasis = emphasis,
        entry = entry,
        entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail,
        ltr = ltr,
    ) { index, item, itemModifier ->
        if (item == null) {
            HomeAllRecordingsCard(width = width, textShown = textShown, allChannels = true,
                onClick = { onActivate(index, "all-channels") },
                modifier = itemModifier.testTag("home-all-channels").onFocusChanged {
                    if (it.isFocused) onCardFocus(index, "all-channels")
                })
        } else {
            HomeRecentChannelTile(
                channel = item.channel,
                programTitle = item.event?.title,
                width = width,
                nameShown = textShown,
                channelRecording = item.channel.id in recordingChannelIds,
                onClick = { onActivate(index, "channel:${item.channel.id.value}") },
                onLongClick = { onContextMenu(index, "channel:${item.channel.id.value}") },
                modifier = itemModifier
                    .testTag("home-recent-$index")
                    .onFocusChanged {
                        if (it.isFocused) onCardFocus(index, "channel:${item.channel.id.value}")
                    },
            )
        }
    }
}

@Composable
private fun HomeOnNowRow(
    items: List<at.bernhardberger.tvhplayer.core.OnNowItem>,
    observation: State<SessionObservation?>,
    width: Dp,
    keyline: Dp,
    emphasis: () -> Float,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    nowSec: Long,
    recordingChannelIds: Set<ChannelId>,
    onCardFocus: (Int, ChannelId) -> Unit,
    onRowTop: (Float) -> Unit,
    onHold: (Boolean) -> Unit,
    onActivate: (Int, String) -> Unit,
    onContextMenu: (Int, String) -> Unit,
) {
    val density = LocalDensity.current
    HomeCardRow(
        items = items,
        itemKey = { it.channel.id.value },
        keyline = keyline,
        gap = TvGridGutter,
        emphasis = emphasis,
        entry = entry,
        entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail,
        ltr = ltr,
        modifier = Modifier.onGloballyPositioned {
            // cardGlowRoom draws the row this far above its own layout edge; the page's slot
            // positions the pictures.
            onRowTop(it.positionInParent().y + with(density) { HomeFocusRoom.toPx() })
        },
        onHold = onHold,
    ) { index, item, itemModifier ->
        val programmeRecording by remember(item.event, observation) {
            derivedStateOf(structuralEqualityPolicy()) { observation.value?.runningRecordingForEvent(item.event) }
        }
        ChannelsRowCard(
            channel = item.channel,
            event = item.event,
            nowSec = nowSec,
            playbackIndicator = watchingIndicator(item.event, nowSec),
            channelRecording = item.channel.id in recordingChannelIds,
            programmeRecording = programmeRecording,
            onClick = { onActivate(index, "onnow:${item.channel.id.value}") },
            onLongClick = { onContextMenu(index, "onnow:${item.channel.id.value}") },
            programmeLoading = false,
            programmePicture = true,
            modifier = itemModifier
                .semantics(mergeDescendants = true) {
                    contentDescription = listOf(
                        channelTitleText(item.channel.visibleChannelNumber, item.channel.name.orEmpty()),
                        item.event.title.orEmpty(),
                    ).filter { it.isNotBlank() }.joinToString(", ")
                }
                .testTag("home-onnow-$index")
                .onFocusChanged { if (it.isFocused) onCardFocus(index, item.channel.id) },
            channelName = false,
            width = width,
            tagPrefix = "home-onnow",
        )
    }
}

/** Down-in reveals upward; Up-in enters from above. Neither expands the row's footprint. */
@Composable
private fun HomeOnNowDetails(
    item: OnNowItem,
    held: Boolean,
    observation: SessionObservation,
    recordingChannelIds: Set<ChannelId>,
    nowSec: Long,
    keyline: Dp,
    motion: HomePageMotion,
    modifier: Modifier = Modifier,
) {
    Box(modifier.layout { measurable, constraints ->
        // Reserve the safe top edge and the heading/row gap; the shared headline gives
        // surplus synopsis lines up rather than displacing its eyebrow or Next line.
        val block = measurable.measure(constraints.copy(minHeight = 0,
            maxHeight = (HomeImmersiveSlot - HomeHeroGap - 20.dp - HomeOnNowHeadingContentGap - 28.dp - 24.dp).roundToPx()))
        layout(block.width, 0) {
            block.place(0, -block.height - (HomeHeroGap + 20.dp).roundToPx())
        }
    }) {
        AnimatedContent(
            targetState = rememberHeldBack(item, held),
            transitionSpec = { focusedInfoSwap() },
            // A new programme on the same card updates in place.
            contentKey = { it.channel.id },
            contentAlignment = Alignment.BottomStart,
            label = "home-on-now-details",
            modifier = Modifier.testTag("home-on-now-block")
                .layout { measurable, constraints ->
                    val block = measurable.measure(
                        constraints.copy(minHeight = 0),
                    )
                    val revealed = if (motion.revealFromBottom) (block.height * motion.block.value).toInt() else block.height
                    layout(block.width, revealed) {
                        block.place(0, revealed - block.height + motion.blockShift.value.toInt())
                    }
                }
                .graphicsLayer {
                    alpha = minOf(motion.block.value, motion.background.value)
                    clip = true
                }
                .semantics {
                    if (minOf(motion.block.value, motion.background.value) <= 0.05f) hideFromAccessibility()
                },
        ) { shown ->
            val next = observation.nextEvent(shown.channel.id, KotlinInstant.fromEpochSeconds(nowSec))
            HomeOnNowBlock(
                channel = shown.channel,
                current = shown.event,
                next = next,
                channelRecording = shown.channel.id in recordingChannelIds,
                observation = observation,
                nowSec = nowSec,
                keyline = keyline,
                modifier = Modifier.wrapContentHeight(Alignment.Bottom),
            )
        }
    }
}

/**
 * The expanded On now row's content block: the Channels page's own headline for the focused
 * channel, so Home and Channels cannot drift apart.
 */
@Composable
private fun HomeOnNowBlock(
    channel: Channel,
    current: EpgEvent?,
    next: EpgEvent?,
    channelRecording: Boolean,
    observation: SessionObservation,
    nowSec: Long,
    keyline: Dp,
    modifier: Modifier = Modifier,
) {
    ChannelsHeadline(
        channel = channel,
        current = current,
        next = next,
        channelRecording = channelRecording,
        now = nowSec,
        synopsisLines = 2,
        fitSynopsis = true,
        loading = false,
        modifier = modifier
            .padding(start = keyline)
            .widthIn(max = ImmersiveHeroWidth),
        showNext = true,
        titleStyle = MaterialTheme.typography.headlineLarge.copy(lineHeight = 36.sp),
        observation = observation,
    )
}

@Composable
private fun HomeGenreRow(
    items: List<at.bernhardberger.tvhplayer.core.GenreItem>,
    keyline: Dp,
    emphasis: () -> Float,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    onCardFocus: (Int, String) -> Unit,
    onActivate: (Int, String) -> Unit,
) {
    HomeCardRow(
        items = items,
        itemKey = { it.category.name },
        keyline = keyline,
        gap = HomeGenreGap,
        emphasis = emphasis,
        entry = entry,
        entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail,
        ltr = ltr,
    ) { index, item, itemModifier ->
        HomeGenreCard(
            category = item.category,
            onClick = { onActivate(index, "genre:${item.category.name}") },
            modifier = itemModifier
                .testTag("home-genre-$index")
                .onFocusChanged {
                    if (it.isFocused) onCardFocus(index, "genre:${item.category.name}")
                },
        )
    }
}

private fun HomeSection.recordingShelfItems(): List<RecordingItem> = when (this) {
    is HomeSection.ExpiringSoon -> items
    is HomeSection.RecentlyRecorded -> items
    else -> emptyList()
}

private data class RecordingShelfCard(
    val entry: DvrEntry,
    val picon: ChannelIcon?,
    val admission: RecordingPlaybackAdmission?,
)

@Composable
private fun recordingShelfCards(items: List<RecordingItem>, input: HomeInput?): List<RecordingShelfCard> {
    val cards = remember(items, input?.channels, input?.admission) {
        items.map { (entry) ->
            val picon = entry.channelId?.let { id -> input?.channels?.firstOrNull { it.id == id }?.icon }
            RecordingShelfCard(entry, picon, input?.admission?.invoke(entry))
        }
    }
    return remember(cards) { cards }
}

@Composable
private fun HomeShelfRow(
    items: List<RecordingShelfCard>,
    width: Dp,
    continueWatching: Boolean,
    keyline: Dp,
    emphasis: () -> Float,
    textShown: Boolean,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    rail: State<FocusRequester>,
    ltr: Boolean,
    clock: State<Long>,
    labelClock: State<Long>,
    systemZone: ZoneId,
    locale: Locale,
    onCardFocus: (Int, String) -> Unit,
    onActivate: (Int, String) -> Unit,
    onContextMenu: (Int, String) -> Unit,
) {
    // The All recordings end card is part of the row: a null item marks it.
    val rowItems = remember(items) { items + listOf(null) }
    val resources = LocalContext.current.resources
    val untitled = stringResource(R.string.no_epg)
    val configuration = LocalConfiguration.current
    val captions = remember(items, untitled, resources, configuration) {
        items.map { item ->
            val title = item.entry.title?.takeIf(String::isNotBlank) ?: untitled
            title to item.entry.homeEpisodeLine(title, resources)
        }
    }
    val reserveEpisodeLine = captions.any { (_, episodeLine) -> episodeLine != null }
    HomeCardRow(
        items = rowItems,
        itemKey = { it?.entry?.id?.value ?: "all-recordings" },
        keyline = keyline,
        gap = TvGridGutter,
        emphasis = emphasis,
        entry = entry,
        entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail,
        ltr = ltr,
    ) { index, item, itemModifier ->
        if (item == null) {
            HomeAllRecordingsCard(
                width = width,
                onClick = { onActivate(index, "all-recordings") },
                textShown = textShown,
                modifier = itemModifier
                    .testTag("home-all-recordings")
                    .onFocusChanged {
                        if (it.isFocused) onCardFocus(index, "all-recordings")
                    },
            )
        } else {
            val (recording, picon, admission) = item
            val expiry by remember(recording, labelClock) {
                derivedStateOf(structuralEqualityPolicy()) {
                    val nowSec = labelClock.value
                    recordingExpiryTimeLeft(recordingExpiryTime(recording, nowSec), nowSec)
                }
            }
            val expiryDescription = expiry?.let {
                resources.getString(R.string.recording_expires_in, formatRecordingExpiry(it, resources))
            }
            val resume = offeredResumePosition(admission)
            val progress by remember(recording, resume, clock) {
                derivedStateOf(structuralEqualityPolicy()) {
                    (recordingWatchState(recording, resume, clock.value) as? RecordingWatchState.PartlyWatched)
                        ?.fraction?.toFloat()
                }
            }
            val (title, episodeLine) = captions[index]
            val contextMenu = rememberBrowseContextMenuTrigger(
                onOpen = { onContextMenu(index, "recording:${recording.id.value}") },
            )
            val subtitle = if (continueWatching) {
                continueSubtitle(recording, admission, labelClock, systemZone, locale)
            } else {
                recordedSubtitle(recording, clock, labelClock, systemZone, locale)
            }
            StandardProgrammeCard(
                width = width,
                onClick = { onActivate(index, "recording:${recording.id.value}") },
                onLongClick = contextMenu.onLongClick,
                modifier = itemModifier.then(contextMenu.modifier)
                    .semantics(mergeDescendants = true) {
                        contentDescription = listOfNotNull(title, episodeLine, subtitle)
                            .filter(String::isNotBlank)
                            .joinToString(", ")
                    }
                    .testTag("home-shelf-$index")
                    .onFocusChanged {
                        if (it.isFocused) {
                            onCardFocus(index, "recording:${recording.id.value}")
                        }
                    },
                art = recordingArtwork(recording),
                picon = picon,
                title = {
                    AnimatedVisibility(
                        visible = textShown,
                        enter = at.bernhardberger.tvhplayer.ui.components.RowTextEnter,
                        exit = at.bernhardberger.tvhplayer.ui.components.RowTextExit,
                    ) {
                        // The TV Material subtitle slot applies its own 60% layer alpha.
                        Column {
                            Text(
                                title,
                                Modifier.fillMaxWidth().padding(top = StandardCardTextGap),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val lineModifier = Modifier.fillMaxWidth().padding(top = HomeCaptionLineGap)
                            val lineStyle = MaterialTheme.typography.bodySmall
                            if (episodeLine != null) {
                                Text(
                                    episodeLine, lineModifier, style = lineStyle,
                                    color = LocalContentColor.current.copy(alpha = TvTextSecondaryAlpha),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                subtitle, lineModifier, style = lineStyle,
                                color = HomeQuietCaptionColor,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (reserveEpisodeLine && episodeLine == null) {
                                // Reserve a font-scaled line below the date, not a gap above it.
                                Text("", lineModifier.clearAndSetSemantics {}, style = lineStyle, maxLines = 1)
                            }
                        }
                    }
                },
                subtitle = {},
                contentColor = CardContainerDefaults.contentColor(
                    contentColor = TvTextColors.secondary,
                    focusedContentColor = TvTextColors.primary,
                ),
                picture = {
                    // Only a recording that is still running carries the red mark; a finished one has none.
                    val runningState = recording.state?.takeIf { recordingIsRunning(recording) }
                    ProgrammeArtwork(
                        image = recordingArtwork(recording),
                        channelIcon = picon,
                        progress = progress,
                        modifier = Modifier.fillMaxSize(),
                        progressColor = progressColor(watching = true),
                        // The corners this card's own marks stand in right now.
                        takenCorners = setOfNotNull(
                            at.bernhardberger.tvhplayer.images.ArtworkLogoCorner.TOP_END
                                .takeIf { runningState != null },
                            at.bernhardberger.tvhplayer.images.ArtworkLogoCorner.BOTTOM_END.takeIf { expiry != null },
                        ),
                    )
                    expiry?.let {
                        StatusBadge(
                            text = formatRecordingExpiry(it, resources, compact = true),
                            tone = StatusBadgeTone.NEUTRAL,
                            icon = AppR.drawable.ic_hourglass_bottom,
                            contentDescription = expiryDescription,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        )
                    }
                    if (runningState != null) Box(
                        Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .background(TvLogoPlateColor, MaterialTheme.shapes.extraSmall)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("home-shelf-rec-${recording.id.value}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides TvTextColors.primary) {
                            RecordingStatusIndicator(runningState)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun HomeUpcomingRow(
    items: List<at.bernhardberger.tvhplayer.core.UpcomingItem>,
    keyline: Dp,
    emphasis: () -> Float,
    entry: FocusRequester,
    entryIndex: Int,
    followInitialFocus: Boolean,
    clock: State<Long>,
    zone: ZoneId,
    systemZone: ZoneId,
    locale: Locale,
    rail: State<FocusRequester>,
    ltr: Boolean,
    onCardFocus: (Int, String) -> Unit,
    onActivate: (Int, String) -> Unit,
) {
    HomeCardRow(items = items + listOf(null), itemKey = { it?.entry?.id?.value ?: "all-scheduled" }, keyline = keyline,
        gap = HomeGenreGap, emphasis = emphasis, entry = entry, entryIndex = entryIndex,
        followInitialFocus = followInitialFocus,
        rail = rail, ltr = ltr,
    ) { index, item, modifier ->
        if (item == null) HomeTextCard(stringResource(R.string.home_all_scheduled),
            height = HomeUpcomingCardHeight,
            containerColor = TvSurfaceColors.containerHigh,
            leading = {
                androidx.tv.material3.Icon(
                    painterResource(AppR.drawable.ic_event), null, Modifier.size(36.dp), tint = TvTextColors.secondary,
                )
            },
            onClick = { onActivate(items.size, "all-scheduled") },
            modifier = modifier.testTag("home-all-scheduled").onFocusChanged {
                if (it.isFocused) onCardFocus(items.size, "all-scheduled")
            }) else {
            val next = item.entry
            val title = next.title?.takeIf(String::isNotBlank) ?: stringResource(R.string.no_epg)
            val whenText = next.start?.let {
                relativeDayTime(it.epochSeconds, clock, zone, systemZone, locale)
            }.orEmpty()
            HomeTextCard(title, onClick = { onActivate(index, "recording:${next.id.value}") },
                height = HomeUpcomingCardHeight,
                containerColor = TvSurfaceColors.containerHigh,
                middleLine = next.homeEpisodeLine(title, LocalContext.current.resources),
                subtitle = listOf(whenText, next.channelName.orEmpty()).filter(String::isNotBlank).joinToString(" • "),
                subtitleStyle = MaterialTheme.typography.bodySmall,
                subtitleColor = TvTextColors.tertiary,
                lineSpacing = 2.dp,
                modifier = modifier.width(220.dp).testTag("home-upcoming-$index").onFocusChanged {
                    if (it.isFocused) onCardFocus(index, "recording:${next.id.value}")
                })
        }
    }
}

private fun DvrEntry.homeEpisodeLine(title: String, resources: Resources): String? =
    programmeEpisodeLine(episode, subtitle, resources).takeIf { it.isNotBlank() && it != title }

/** The activity card's key in the same form the policy saves focus with. */
private fun activityKey(item: at.bernhardberger.tvhplayer.core.CurrentActivityItem): String =
    when (val playing = item.playing) {
        is HomePlaying.LiveChannel -> "live:${playing.channelId.value}"
        is HomePlaying.Recording -> "recording:${playing.entryId.value}"
        null -> "recording:${item.recording?.id?.value}"
    }

private fun HomeSection.itemCount(): Int = when (this) {
    is HomeSection.CurrentActivity -> items.size
    is HomeSection.RecentChannels -> items.size
    is HomeSection.OnNow -> items.size
    is HomeSection.Genres -> items.size
    is HomeSection.ContinueWatching -> items.size
    is HomeSection.ExpiringSoon -> items.size
    is HomeSection.RecentlyRecorded -> items.size
    is HomeSection.Upcoming -> items.size + 1
}

@Composable
private fun HomeSection.headingTitle(): String? = when (this) {
    is HomeSection.CurrentActivity -> stringResource(R.string.home_now_playing)
    is HomeSection.RecentChannels -> stringResource(R.string.home_recent_channels)
    is HomeSection.OnNow -> stringResource(R.string.home_on_now)
    is HomeSection.Genres -> stringResource(R.string.home_browse_by_genre)
    is HomeSection.ContinueWatching -> stringResource(R.string.home_continue_watching)
    is HomeSection.ExpiringSoon -> stringResource(R.string.home_expiring_soon)
    is HomeSection.RecentlyRecorded -> stringResource(R.string.home_recently_recorded)
    is HomeSection.Upcoming -> stringResource(R.string.home_upcoming_recordings)
}

/** The picture height the heading's focus overflow has to cover for this section's row. */
private fun HomeSection.focusOverflow(halfActivityWidth: Dp): Dp {
    val pictureHeight = when (this) {
        is HomeSection.CurrentActivity -> halfActivityWidth * 9f / 16f
        is HomeSection.RecentChannels -> HomeRecentTileSize
        is HomeSection.Genres -> HomeGenreCardHeight
        is HomeSection.Upcoming -> HomeUpcomingCardHeight
        else -> HomeCardWidth * 9f / 16f
    }
    return pictureHeight * ((TvCardFocusedScale - 1f) / 2f) +
        EmbeddedProgressCardBorderOutset * TvCardFocusedScale
}

@Composable
private fun continueSubtitle(
    entry: DvrEntry,
    admission: RecordingPlaybackAdmission?,
    clock: State<Long>,
    systemZone: ZoneId,
    locale: Locale,
): String {
    val resources = LocalContext.current.resources
    val date = entry.start?.let { shelfRecordingDate(it.epochSeconds, clock, systemZone, locale) }
    val left = recordingTimeLeft(entry, admission)?.inWholeSeconds?.let {
        stringResource(R.string.player_minutes_left, formatRecordedDuration(it, resources))
    }
    return listOfNotNull(date, left).joinToString(" • ")
}

@Composable
private fun recordedSubtitle(
    entry: DvrEntry, clock: State<Long>, labelClock: State<Long>, systemZone: ZoneId, locale: Locale,
): String {
    val resources = LocalContext.current.resources
    val whenText = entry.start?.let { relativeDayTime(it.epochSeconds, labelClock, systemZone, systemZone, locale) }
    val lengthSec by remember(entry, clock) {
        derivedStateOf(structuralEqualityPolicy()) { recordingLengthSeconds(entry, clock.value) }
    }
    val length = lengthSec?.let {
        formatRecordedDuration(it, resources)
    }
    return listOfNotNull(whenText, length).joinToString(" • ")
}

@Composable
private fun shelfRecordingDate(startSec: Long, clock: State<Long>, systemZone: ZoneId, locale: Locale): String {
    val yearStart by remember(clock, systemZone) {
        derivedStateOf(structuralEqualityPolicy()) {
            Instant.ofEpochSecond(clock.value).atZone(systemZone).toLocalDate().withDayOfYear(1)
                .atStartOfDay(systemZone).toEpochSecond()
        }
    }
    // The common date-only formatter looks at now only to decide whether to include the year.
    return remember(startSec, systemZone, yearStart, locale) {
        formatRecordingDate(startSec, dateOnly = true, locale = locale, nowSec = yearStart, uses24Hour = false)
    }
}

/** "Today 18:00" / "Tomorrow 09:30", otherwise the calendar date and the clock. */
@Composable
private fun relativeDayTime(
    startSec: Long,
    clock: State<Long>,
    zone: ZoneId,
    systemZone: ZoneId,
    locale: Locale,
): String {
    val day by remember(clock, zone) {
        derivedStateOf(structuralEqualityPolicy()) {
            Instant.ofEpochSecond(clock.value).atZone(zone).toLocalDate()
        }
    }
    val start = remember(startSec, zone) { Instant.ofEpochSecond(startSec).atZone(zone) }
    val prefix = when (start.toLocalDate()) {
        day -> stringResource(R.string.today)
        day.plusDays(1) -> stringResource(R.string.tomorrow)
        else -> null
    }
    val uses24Hour = AppClock.uses24Hour
    val clockText = remember(start, locale, uses24Hour) { formatClock(start, locale, uses24Hour) }
    return "${prefix ?: shelfRecordingDate(startSec, clock, systemZone, locale)} $clockText"
}
