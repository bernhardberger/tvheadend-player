package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.CardContainerDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.core.RecordingEndKind
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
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
import at.bernhardberger.tvhplayer.ui.common.formatDayMonth
import at.bernhardberger.tvhplayer.ui.common.programmeEpisodeLine
import at.bernhardberger.tvhplayer.ui.components.HomeCaptionLineGap
import at.bernhardberger.tvhplayer.ui.components.PiconBox
import at.bernhardberger.tvhplayer.ui.components.ProgrammeArtwork
import at.bernhardberger.tvhplayer.ui.components.RecordingBadge
import at.bernhardberger.tvhplayer.ui.components.StandardCardTextGap
import at.bernhardberger.tvhplayer.ui.components.StandardProgrammeCard
import at.bernhardberger.tvhplayer.ui.components.StatusBadge
import at.bernhardberger.tvhplayer.ui.components.StatusBadgeTone
import at.bernhardberger.tvhplayer.ui.components.recordingStatusSpoken
import at.bernhardberger.tvhplayer.ui.components.rule
import java.time.ZoneId
import kotlin.time.Instant
import kotlin.time.toJavaInstant

// Owner-accepted solo-hero offset from mockup 01.
private val SoloHeroBottomLift = 118.dp

@Composable
internal fun BoxScope.RecordingEndBackdrop(heroDisplay: RecordingEndDisplayOffer) {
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
}

@Composable
internal fun RecordingEndLayout(modifier: Modifier, rowHeight: () -> Int, content: @Composable () -> Unit) {
    Layout(
        modifier = modifier.padding(horizontal = TvGridHorizontalMargin)
            .padding(vertical = TvGridVerticalMargin).widthIn(max = PlayerChromeTokens.recordingEndColumnWidth),
        content = content,
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        // Measure the rail first so captions stay against the bottom keyline, not the title.
        val row = children.getOrNull(1)?.measure(loose)
        // A late row may move the hero once; keep its space when it disappears.
        val reservedHeight = row?.height ?: rowHeight()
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

@Composable
internal fun RecordingEndHero(
    heroDisplay: RecordingEndDisplayOffer, countdown: Boolean, seconds: IntState, elapsed: () -> Long,
    heroFocus: FocusRequester, cancelFocus: FocusRequester, starting: Boolean,
    play: (RecordingEndOffer) -> Unit, focus: (String) -> Unit, cancel: () -> Unit,
) {
    val hero = heroDisplay.offer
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
        RecordingEndHeroActions(hero, countdown, seconds, elapsed, heroFocus, cancelFocus,
            starting, play, focus, cancel)
    }
}

@Composable
private fun RecordingEndHeroActions(
    hero: RecordingEndOffer, countdown: Boolean, seconds: IntState, elapsed: () -> Long,
    heroFocus: FocusRequester, cancelFocus: FocusRequester, starting: Boolean,
    play: (RecordingEndOffer) -> Unit, focus: (String) -> Unit, cancel: () -> Unit,
) {
    Row(
        modifier = Modifier.padding(top = TvSpacing24),
        horizontalArrangement = Arrangement.spacedBy(TvGridGutter),
    ) {
        val initialSeconds = (END_COUNTDOWN_MS / 1_000).toInt()
        val countdownAnnouncement =
            pluralStringResource(R.plurals.recording_end_autoplay_announcement, initialSeconds, initialSeconds)
        val actionLabel = when {
            hero is RecordingEndOffer.WatchLive -> stringResource(R.string.context_watch_live)
            (hero as? RecordingEndOffer.Recording)?.kind == RecordingEndKind.CHAIN_PART ->
                stringResource(R.string.recording_end_continue)
            else -> stringResource(R.string.recording_end_play)
        }
        Button(onClick = { play(hero) }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.testTag("recording-end-card-0")
            .focusRequester(heroFocus).onFocusChanged { if (it.isFocused) focus("hero") }
            .recordingPromptActivation(hero.activationIdentity, !starting).then(
                if (countdown) Modifier.semantics {
                    contentDescription = actionLabel
                    stateDescription = countdownAnnouncement
                    liveRegion = LiveRegionMode.Polite
                } else Modifier),
        ) {
            if (countdown) SkipCountdown(LocalContentColor.current) { elapsed() / END_COUNTDOWN_MS.toFloat() }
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
            cancel()
            heroFocus.requestFocus()
        }, modifier = Modifier.testTag("recording-end-cancel")
            .focusRequester(cancelFocus).onFocusChanged { if (it.isFocused) focus("cancel") }) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
internal fun RecordingEndRail(
    cards: List<RecordingEndDisplayOffer>, cardFocus: List<FocusRequester>, starting: Boolean,
    play: (RecordingEndOffer) -> Unit, onHeight: (Int) -> Unit, focusCard: (Any) -> Unit,
) {
    if (cards.isNotEmpty()) {
        val channelName = cards.first().channelName.takeIf { name ->
            name.isNotBlank() && cards.all { it.offer.channelId == cards.first().offer.channelId }
        }
        Column(
            modifier = Modifier.onSizeChanged { onHeight(it.height) },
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
                        RecordingEndRailCard(display, index, cardFocus[index], starting, play, focusCard)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingEndRailCard(
    display: RecordingEndDisplayOffer, index: Int, focus: FocusRequester, starting: Boolean,
    play: (RecordingEndOffer) -> Unit, focusCard: (Any) -> Unit,
) {
    val offer = display.offer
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
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) {
                    focusCard(offer.identity)
                }
            }
            .recordingPromptActivation(offer.activationIdentity, !starting)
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
            RecordingEndRailPicture(display, live != null, recording, runningState)
        },
    )
}

@Composable
private fun BoxScope.RecordingEndRailPicture(
    display: RecordingEndDisplayOffer, live: Boolean, recording: DvrEntry?, runningState: DvrEntryState?,
) {
    ProgrammeArtwork(display.artwork, display.channelIcon, progress = null,
        Modifier.fillMaxSize(),
        takenCorners = setOfNotNull(
            ArtworkLogoCorner.TOP_START.takeIf { live },
            ArtworkLogoCorner.TOP_END.takeIf { runningState != null },
        ))
    if (live) StatusBadge(
        stringResource(R.string.recording_end_live_badge), StatusBadgeTone.NEUTRAL,
        Modifier.align(Alignment.TopStart).padding(TvSpacing8), compact = true,
    )
    if (runningState != null) RecordingBadge(
        runningState, Modifier.align(Alignment.TopEnd).padding(TvSpacing8)
            .clearAndSetSemantics {},
        compact = true, rule = recording?.rule,
    )
}

@Composable
private fun RecordingEndButtonLabel(actionLabel: String, countdown: Boolean, seconds: IntState) {
    if (countdown) {
        Box {
            Text(stringResource(R.string.recording_end_continue_in, END_COUNTDOWN_MS / 1_000),
                Modifier.alpha(0f).clearAndSetSemantics {}, maxLines = 1)
            Text(stringResource(R.string.recording_end_continue_in, seconds.intValue),
                Modifier.testTag("recording-end-countdown").clearAndSetSemantics {},
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

internal val RecordingEndOffer.identity: Any
    get() = when (this) {
        is RecordingEndOffer.Recording -> entry.id
        is RecordingEndOffer.WatchLive -> channelId
    }

private val RecordingEndOffer.activationIdentity: Any
    get() = if (this is RecordingEndOffer.WatchLive) channelId to event?.id else identity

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
        val date = formatDayMonth(start.toJavaInstant().atZone(ZoneId.systemDefault()), locale)
        stringResource(R.string.recording_end_recorded, date,
            if (range) item.entry.stop?.let { "${clock(start)}–${clock(it)}" } ?: clock(start) else clock(start))
    }.orEmpty()
}

private fun clock(time: Instant): String = formatClock(time.epochSeconds)
