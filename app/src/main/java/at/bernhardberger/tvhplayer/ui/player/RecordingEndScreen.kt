package at.bernhardberger.tvhplayer.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.LocalContentColor
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.programmeArtwork
import at.bernhardberger.tvhplayer.core.recordingArtwork
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds
import at.bernhardberger.tvhplayer.ui.components.WallClock

internal const val END_COUNTDOWN_MS = 10_000L

internal val RecordingEndOffer.channelId
    get() = when (this) {
        is RecordingEndOffer.Recording -> entry.channelId
        is RecordingEndOffer.WatchLive -> channelId
    }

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
    val seconds = remember { mutableIntStateOf((END_COUNTDOWN_MS / 1_000).toInt()) }
    val countdown = autoContinue && !cancelled && !starting && hero is RecordingEndOffer.Recording
    val elapsed = remember { mutableLongStateOf(0L) }
    RecordingEndCountdownEffect(hero, countdown, shown, elapsed, seconds) { current ->
        if (!cancelled) {
            cancelled = true
            onPlay(current, true)
        }
    }
    if (heroDisplay == null || !shown) return
    val focusTargets = cards.map { it.offer.identity }.zip(cardFocus).toMap() +
        mapOf("hero" to heroFocus) + if (countdown) mapOf("cancel" to cancelFocus) else emptyMap()
    RecordingEndFocusEffect(focusTargets, focused, heroFocus)
    fun play(offer: RecordingEndOffer) {
        if (!starting) {
            cancelled = true
            onPlay(offer, false)
        }
    }
    Box(Modifier.fillMaxSize().testTag("recording-end-screen").onPreviewKeyEvent { event ->
        handleRecordingEndDirection(event, starting, suppressUntilUp) { key ->
            val card = cards.indexOfFirst { it.offer.identity == focused }
            key.recordingEndFocusTarget(card, focused, cardFocus, heroFocus, cancelFocus, countdown)
        }
    }) {
        RecordingEndBackdrop(heroDisplay)
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            RecordingEndLayout(Modifier.align(Alignment.BottomStart), { rowHeight }) {
                RecordingEndHero(heroDisplay, countdown, seconds, { elapsed.longValue },
                    heroFocus, cancelFocus, starting, ::play, { focused = it }, { cancelled = true })
                RecordingEndRail(cards, cardFocus, starting, ::play, { rowHeight = it }) {
                    focused = it
                    cancelled = true
                }
            }
        }
        WallClock(nowSec, Modifier.align(Alignment.TopEnd)
            .padding(end = TvGridHorizontalMargin, top = TvGridVerticalMargin))
    }
}

@Composable
private fun RecordingEndCountdownEffect(
    hero: RecordingEndOffer?, countdown: Boolean, shown: Boolean, elapsed: MutableLongState,
    seconds: MutableIntState, onPlay: (RecordingEndOffer.Recording) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    val latestHero by rememberUpdatedState(hero)
    val latestPlay by rememberUpdatedState(onPlay)
    LaunchedEffect(countdown, shown, lifecycleState) {
        if (!countdown || !shown || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val start = withFrameMillis { it } - elapsed.longValue
        while (elapsed.longValue < END_COUNTDOWN_MS) {
            val frame = withFrameMillis { it }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            elapsed.longValue = frame - start
            seconds.intValue = ((END_COUNTDOWN_MS - elapsed.longValue).coerceAtLeast(0) + 999L).div(1_000L).toInt()
        }
        val current = latestHero as? RecordingEndOffer.Recording
        if (current != null) {
            latestPlay(current)
        }
    }
}

@Composable
private fun RecordingEndFocusEffect(
    controls: Map<Any, FocusRequester>, focused: Any?, heroFocus: FocusRequester,
) {
    val latestFocus by rememberUpdatedState(focused)
    var restoring by remember { mutableStateOf(true) }
    LaunchedEffect(controls) {
        if (restoring || latestFocus !in controls) {
            withFrameNanos { }
            when {
                restoring -> (controls[latestFocus] ?: heroFocus).requestFocus()
                latestFocus !in controls -> heroFocus.requestFocus()
            }
            restoring = false
        }
    }
}

private fun handleRecordingEndDirection(
    event: KeyEvent,
    starting: Boolean,
    suppressUntilUp: (Int) -> Unit,
    target: (Key) -> FocusRequester?,
): Boolean {
    val direction = event.key in setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
    if (direction && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
        target(event.key)?.requestFocus()
        suppressUntilUp(event.nativeKeyEvent.keyCode)
    }
    return direction || (starting && event.key in RecordingSkipActivationKeys)
}

private fun Key.recordingEndFocusTarget(
    card: Int, focused: Any?, cardFocus: List<FocusRequester>,
    heroFocus: FocusRequester, cancelFocus: FocusRequester, countdown: Boolean,
): FocusRequester? = when (this) {
    Key.DirectionDown -> if (card < 0) cardFocus.firstOrNull() else null
    Key.DirectionUp -> if (card >= 0) heroFocus else null
    Key.DirectionLeft -> if (focused == "cancel") heroFocus else cardFocus.getOrNull(card - 1)
    Key.DirectionRight -> if (card >= 0) cardFocus.getOrNull(card + 1)
        else cancelFocus.takeIf { countdown && focused == "hero" }
    else -> null
}
