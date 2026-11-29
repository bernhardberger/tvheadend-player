package at.bernhardberger.tvhplayer.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.CardContainerDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.core.RecordingEndKind
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
import at.bernhardberger.tvhplayer.core.programmeArtwork
import at.bernhardberger.tvhplayer.core.recordingArtwork
import at.bernhardberger.tvhplayer.core.recordingIsRunning
import at.bernhardberger.tvhplayer.images.ArtworkLogoCorner
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridGutter
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import at.bernhardberger.tvhplayer.ui.TvSpacing4
import at.bernhardberger.tvhplayer.ui.TvSpacing8
import at.bernhardberger.tvhplayer.ui.TvSpacing12
import at.bernhardberger.tvhplayer.ui.TvSpacing16
import at.bernhardberger.tvhplayer.ui.TvSpacing24
import at.bernhardberger.tvhplayer.ui.TvSpacing48
import at.bernhardberger.tvhplayer.ui.TvTextColors
import at.bernhardberger.tvhplayer.ui.TvTextSecondaryAlpha
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.common.programmeEpisodeLine
import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds
import at.bernhardberger.tvhplayer.ui.components.*
import java.time.format.DateTimeFormatter
import kotlin.time.Instant
import kotlin.time.toJavaInstant

internal const val EndCountdownMs = 10_000L
// Owner-accepted solo-hero offset from mockup 01.
private val SoloHeroBottomLift = 118.dp

internal data class RecordingEndDisplayOffer(
    val offer: RecordingEndOffer,
    val title: String,
    val channelName: String,
    val channelIcon: ChannelIcon?,
    val artwork: ChannelIcon?,
)

internal fun recordingEndDisplayOffers(offers: List<RecordingEndOffer>, observation: SessionObservation) =
    offers.map { offer ->
        val channel = offer.channelId?.let(observation::channel)
        val artwork = when (offer) {
            is RecordingEndOffer.Recording -> recordingArtwork(offer.entry)
                ?: offer.entry.eventId?.let(observation::event)?.let(::programmeArtwork)
            is RecordingEndOffer.WatchLive -> offer.event?.let(::programmeArtwork)
        }
        val title = when (offer) {
            is RecordingEndOffer.Recording -> offer.entry.title.orEmpty()
            is RecordingEndOffer.WatchLive -> offer.event?.title ?: channel?.name.orEmpty()
        }
        RecordingEndDisplayOffer(offer, title, channel?.name.orEmpty(), channel?.icon, artwork)
    }

@Composable
internal fun RecordingEndScreen(
    offers: List<RecordingEndDisplayOffer>,
    autoContinue: Boolean,
    onPlay: (RecordingEndOffer, automatic: Boolean) -> Unit,
    onClose: () -> Unit,
    nowSec: () -> Long = rememberCurrentEpochSeconds(),
    shown: Boolean = true,
    starting: Boolean = false,
    suppressUntilUp: (Int) -> Unit,
) {
    val heroDisplay = offers.firstOrNull()
    val hero = heroDisplay?.offer
    LaunchedEffect(hero == null, starting) { if (hero == null && !starting) onClose() }
    BackHandler(enabled = shown, onBack = onClose)
    val cards = offers.drop(1)
    var rowHeight by remember { mutableIntStateOf(0) }
    val heroFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val cardFocus = remember(cards.map { it.offer.identity }) { List(cards.size) { FocusRequester() } }
    var focused by remember { mutableStateOf<Any?>(null) }
    var cancelled by remember { mutableStateOf(false) }
    val seconds = remember { mutableIntStateOf((EndCountdownMs / 1_000).toInt()) }
    val countdown = autoContinue && !cancelled && !starting && hero is RecordingEndOffer.Recording
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    val latestHero by rememberUpdatedState(hero)
    val latestPlay by rememberUpdatedState(onPlay)
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(countdown, shown, lifecycleState) {
        if (!countdown || !shown || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val start = withFrameMillis { it } - elapsed
        while (elapsed < EndCountdownMs) {
            val frame = withFrameMillis { it }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            elapsed = frame - start
            seconds.intValue = ((EndCountdownMs - elapsed).coerceAtLeast(0) + 999L).div(1_000L).toInt()
        }
        val current = latestHero as? RecordingEndOffer.Recording
        if (!cancelled && current != null) {
            cancelled = true
            latestPlay(current, true)
        }
    }
    if (hero == null || !shown) return
    LaunchedEffect(hero.identity, cardFocus, shown) {
        if (cards.none { it.offer.identity == focused }) {
            withFrameNanos { }
            heroFocus.requestFocus()
        }
    }
    LaunchedEffect(countdown) {
        if (!countdown && focused == "cancel") heroFocus.requestFocus()
    }
    fun play(offer: RecordingEndOffer) {
        if (!starting) {
            cancelled = true
            onPlay(offer, false)
        }
    }

    Box(Modifier.fillMaxSize().testTag("recording-end-screen").onPreviewKeyEvent { event ->
        val card = cards.indexOfFirst { it.offer.identity == focused }
        val direction = event.key in setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
        if (direction && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
            val target = when (event.key) {
                Key.DirectionDown -> if (card < 0) cardFocus.firstOrNull() else null
                Key.DirectionUp -> if (card >= 0) heroFocus else null
                Key.DirectionLeft -> if (focused == "cancel") heroFocus else cardFocus.getOrNull(card - 1)
                Key.DirectionRight -> if (card >= 0) cardFocus.getOrNull(card + 1)
                    else cancelFocus.takeIf { countdown && focused == "hero" }
                else -> null
            }
            target?.requestFocus()
            suppressUntilUp(event.nativeKeyEvent.keyCode)
        }
        direction || (starting && event.key in RecordingSkipActivationKeys)
    }) {
        ProgrammeArtwork(heroDisplay.artwork, null, null, Modifier.fillMaxSize(), backdrop = true)
        Box(Modifier.matchParentSize().drawBehind {
            drawRect(PlayerChromeTokens.recordingEndScrim(size.width, layoutDirection))
            val top = PlayerChromeTokens.topScrimHeight.toPx()
            drawRect(Brush.verticalGradient(*PlayerChromeTokens.topScrimStops, endY = top),
                size = Size(size.width, top))
            val bottom = size.height * .50f
            translate(top = size.height - bottom) {
                drawRect(PlayerChromeTokens.bottomScrim(bottom, this),
                    size = Size(size.width, bottom))
            }
        })
        CompositionLocalProvider(LocalContentColor provides Color.White) {
        Layout(
            modifier = Modifier.align(Alignment.BottomStart)
                .padding(horizontal = TvGridHorizontalMargin)
                .padding(vertical = TvGridVerticalMargin)
                .widthIn(max = PlayerChromeTokens.recordingEndColumnWidth),
            content = {
            Column {
                if (heroDisplay.channelIcon != null) {
                    PiconBox(heroDisplay.channelIcon,
                        Modifier.size(100.dp, 60.dp).testTag("recording-end-picon"),
                        alignment = Alignment.CenterStart)
                    Spacer(Modifier.height(TvSpacing12))
                }
                Text(stringResource(R.string.recording_up_next), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(TvSpacing8))
                Text(heroDisplay.title, modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                hero.support()?.let {
                    Spacer(Modifier.height(TvSpacing4))
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(TvSpacing4))
                Text(heroDisplay.facts(range = true), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TvTextSecondaryAlpha),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    modifier = Modifier.padding(top = TvSpacing24),
                    horizontalArrangement = Arrangement.spacedBy(TvGridGutter),
                ) {
                    val countdownAnnouncement = stringResource(R.string.recording_end_autoplay_announcement,
                        EndCountdownMs / 1_000)
                    val actionLabel = recordingEndButtonLabel(hero)
                    Button(onClick = { play(hero) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        modifier = Modifier.testTag("recording-end-card-0")
                        .focusRequester(heroFocus).onFocusChanged { if (it.isFocused) focused = "hero" }
                        .recordingPromptActivation(hero.identity, !starting).then(
                            if (countdown) Modifier.semantics {
                                contentDescription = actionLabel
                                stateDescription = countdownAnnouncement
                                liveRegion = LiveRegionMode.Polite
                            } else Modifier),
                    ) {
                        if (countdown) SkipCountdown(LocalContentColor.current) { elapsed / EndCountdownMs.toFloat() }
                        else Icon(
                            painterResource(if (hero is RecordingEndOffer.WatchLive) AppR.drawable.ic_live_tv_outlined
                                else AppR.drawable.ic_play_arrow),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        RecordingEndButtonLabel(actionLabel, countdown, seconds)
                    }
                    if (countdown) Button(onClick = {
                        cancelled = true
                        heroFocus.requestFocus()
                    }, modifier = Modifier.testTag("recording-end-cancel")
                        .focusRequester(cancelFocus).onFocusChanged { if (it.isFocused) focused = "cancel" }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
            if (cards.isNotEmpty()) {
                val channelName = cards.first().channelName.takeIf { name ->
                    name.isNotBlank() && cards.all { it.offer.channelId == cards.first().offer.channelId }
                }
                Column(
                    modifier = Modifier.onSizeChanged { rowHeight = it.height },
                    verticalArrangement = Arrangement.spacedBy(PlayerChromeTokens.rowTitleGap),
                ) {
                    Text(
                        if (channelName != null) stringResource(R.string.recording_end_more_on, channelName)
                        else stringResource(R.string.recording_end_more_to_watch),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(TvGridGutter)) {
                        cards.forEachIndexed { index, display ->
                            val offer = display.offer
                            key(offer.identity) {
                                val recording = (offer as? RecordingEndOffer.Recording)?.entry
                                val live = offer as? RecordingEndOffer.WatchLive
                                val runningState = recording?.takeIf(::recordingIsRunning)?.state
                                val recordingStatus = recordingStatusSpoken(runningState, recording?.rule)
                                val facts = display.facts(range = false)
                                StandardProgrammeCard(
                                    width = PlayerChromeTokens.channelCardWidth,
                                    onClick = { play(offer) },
                                    onLongClick = null,
                                    modifier = Modifier
                                        .testTag("recording-end-card-${index + 1}")
                                        .focusRequester(cardFocus[index])
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                focused = offer.identity
                                                cancelled = true
                                            }
                                        }
                                        .recordingPromptActivation(offer.identity, !starting)
                                        .semantics {
                                            contentDescription = listOfNotNull(display.title, facts, recordingStatus)
                                                .filter(String::isNotBlank)
                                                .joinToString(", ")
                                        },
                                    art = display.artwork,
                                    picon = display.channelIcon,
                                    title = {
                                        Text(display.title, Modifier.fillMaxWidth().padding(top = StandardCardTextGap),
                                            style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    },
                                    subtitle = {
                                        Text(facts, Modifier.fillMaxWidth().padding(top = HomeCaptionLineGap),
                                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    },
                                    contentColor = CardContainerDefaults.contentColor(
                                        contentColor = TvTextColors.secondary,
                                        focusedContentColor = TvTextColors.primary,
                                    ),
                                    picture = {
                                        ProgrammeArtwork(display.artwork, display.channelIcon, progress = null,
                                            Modifier.fillMaxSize(),
                                            takenCorners = setOfNotNull(
                                                ArtworkLogoCorner.TOP_START.takeIf { live != null },
                                                ArtworkLogoCorner.TOP_END.takeIf { runningState != null },
                                            ))
                                        if (live != null) StatusBadge(
                                            stringResource(R.string.recording_end_live_badge), StatusBadgeTone.NEUTRAL,
                                            Modifier.align(Alignment.TopStart).padding(TvSpacing8), compact = true,
                                        )
                                        if (runningState != null) RecordingBadge(
                                            runningState, Modifier.align(Alignment.TopEnd).padding(TvSpacing8)
                                                .clearAndSetSemantics {},
                                            compact = true, rule = recording.rule,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
            },
        ) { children, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            // Measure the rail first so captions stay against the bottom keyline, not the title.
            val row = children.getOrNull(1)?.measure(loose)
            // A late row may move the hero once; keep its space when it disappears.
            val reservedHeight = row?.height ?: rowHeight
            val reserveRail = reservedHeight > 0
            val bottom = if (reserveRail) reservedHeight else SoloHeroBottomLift.roundToPx()
            val minGap = if (reserveRail) TvSpacing16.roundToPx() else 0
            val heroHeight = (loose.maxHeight - bottom - minGap).coerceAtLeast(0)
            val heroBody = children.first().measure(loose.copy(maxHeight = heroHeight))
            val gap = if (reserveRail) (loose.maxHeight - bottom - heroBody.height)
                .coerceIn(minGap, TvSpacing48.roundToPx()) else 0
            layout(maxOf(heroBody.width, row?.width ?: 0), heroBody.height + gap + bottom) {
                heroBody.placeRelative(0, 0)
                row?.placeRelative(0, heroBody.height + gap)
            }
        }
        }
        WallClock(nowSec, Modifier.align(Alignment.TopEnd)
            .padding(end = TvGridHorizontalMargin, top = TvGridVerticalMargin))
    }
}

@Composable
private fun recordingEndButtonLabel(hero: RecordingEndOffer): String =
    when {
        hero is RecordingEndOffer.WatchLive -> stringResource(R.string.context_watch_live)
        (hero as? RecordingEndOffer.Recording)?.kind == RecordingEndKind.CHAIN_PART ->
            stringResource(R.string.recording_end_continue)
        else -> stringResource(R.string.recording_end_play)
    }

@Composable
private fun RecordingEndButtonLabel(actionLabel: String, countdown: Boolean, seconds: IntState) {
    if (countdown) {
        Box {
            Text(stringResource(R.string.recording_end_continue_in, EndCountdownMs / 1_000),
                Modifier.alpha(0f).clearAndSetSemantics {}, maxLines = 1)
            Text(stringResource(R.string.recording_end_continue_in, seconds.intValue),
                Modifier.testTag("recording-end-countdown").clearAndSetSemantics {},
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private val RecordingEndOffer.identity: Any
    get() = when (this) {
        is RecordingEndOffer.Recording -> entry.id
        is RecordingEndOffer.WatchLive -> channelId
    }

private val RecordingEndOffer.channelId
    get() = when (this) {
        is RecordingEndOffer.Recording -> entry.channelId
        is RecordingEndOffer.WatchLive -> channelId
    }

@Composable
private fun RecordingEndOffer.support(): String? = when (this) {
    is RecordingEndOffer.WatchLive -> null
    is RecordingEndOffer.Recording -> when {
        displayContinuationTime != null -> stringResource(R.string.recording_end_continue_at,
            formatClock(checkNotNull(displayContinuationTime).epochSeconds))
        start is RecordingEndStart.Resume -> stringResource(R.string.recording_end_resume_at,
            formatPlaybackDuration((start as RecordingEndStart.Resume).position.inWholeMilliseconds))
        kind == RecordingEndKind.NEXT_EPISODE && entry.episode != null ->
            programmeEpisodeLine(entry.episode, null, LocalContext.current.resources).takeIf(String::isNotBlank)
        else -> null
    }
}

@Composable
private fun RecordingEndDisplayOffer.facts(range: Boolean): String = when (val item = offer) {
    is RecordingEndOffer.WatchLive -> stringResource(R.string.recording_end_on_now, channelName)
    is RecordingEndOffer.Recording -> item.entry.start?.let { start ->
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        val date = remember(locale) {
            DateTimeFormatter.ofPattern("MMM d", locale).withZone(java.time.ZoneId.systemDefault())
        }
        stringResource(R.string.recording_end_recorded, date.format(start.toJavaInstant()),
            if (range) item.entry.stop?.let { "${clock(start)}–${clock(it)}" } ?: clock(start) else clock(start))
    }.orEmpty()
}

private fun clock(time: Instant): String = formatClock(time.epochSeconds)
