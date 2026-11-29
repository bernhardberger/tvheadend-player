package at.bernhardberger.tvhplayer.ui.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionObservation
import at.bernhardberger.tvhplayer.core.RecordingEndKind
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import at.bernhardberger.tvhplayer.testutil.changeState
import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.settleFrames
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.TimeZone
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land")
class RecordingEndScreenTest {
    @get:Rule val compose = createComposeRule()
    private val first = episode(2, "Second episode")
    private val second = episode(3, "Third episode", DvrEntryState.RECORDING_ERROR)
    private val live = RecordingEndOffer.WatchLive(ChannelId(1), null)
    private val offers = mutableStateOf(listOf(first, second, live))
    private val shown = mutableStateOf(true)
    private val played = mutableListOf<RecordingEndOffer>()
    private var closed = 0
    private lateinit var back: OnBackPressedDispatcher
    @Test fun cardsStayVisibleAndMovingFocusCancelsAutoplay() {
        show()
        card(0).assertIsFocused()
        countdown().assertExists()
        countdownRing().assertExists()
        card(1).assertExists()
        card(2).assertExists()
        val recordingStatus = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.recording_state_recording_errors)
        assertTrue(card(1).fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
            .first().contains(recordingStatus))
        val picture = card(1).fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Third episode", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val bottom = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("the caption is below the focusable picture", title.top >= picture.bottom)
        assertTrue("the caption stays inside the TV-safe area",
            title.bottom <= bottom - with(compose.density) { TvGridVerticalMargin.toPx() })
        compose.pressKey(Key.DirectionDown)
        card(1).assertIsFocused()
        countdown().assertDoesNotExist()
        countdownRing().assertDoesNotExist()
        compose.settleFrames(1, END_COUNTDOWN_MS + 200)
        compose.runOnIdle { assertEquals(emptyList<RecordingEndOffer>(), played) }
        compose.changeState { shown.value = false }
        compose.settleFrames(2, 16)
        compose.changeState { shown.value = true }
        compose.settleFrames(2, 16)
        card(1).assertIsFocused()
        countdown().assertDoesNotExist()
        compose.pressKey(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(listOf(second), played) }
    }

    @Test fun countdownUsesOnlyShownTime() {
        compose.mainClock.autoAdvance = false
        show(frameMillis = 16)
        compose.settleFrames(1, 4_000)
        compose.changeState { shown.value = false }
        compose.settleFrames(1, 16)
        compose.settleFrames(1, 10_200)
        compose.changeState { shown.value = true }
        compose.settleFrames(3, 16)
        card(0).assertIsFocused()
        compose.settleFrames(1, 5_800) // 9,800 ms of visible time across both visits.
        compose.runOnIdle { assertEquals(emptyList<RecordingEndOffer>(), played) }
        compose.settleFrames(1, 400) // 10,200 ms of visible time.
        compose.runOnIdle { assertEquals(listOf(first), played) }
    }

    @Test fun expiryWhileCancelHasFocusStartsOnlyTheHeroAndReturnsFocus() {
        show()
        compose.pressKey(Key.DirectionRight)
        compose.onNodeWithTag("recording-end-cancel").assertIsFocused()
        compose.settleFrames(1, 10_200)
        compose.runOnIdle { assertEquals(listOf(first), played) }
        card(0).assertIsFocused()
    }

    @Test fun countdownAnnouncesOnceAndDoesNotMoveCancelAsDigitsChange() {
        offers.value = listOf(first)
        show()
        val cancel = compose.onNodeWithTag("recording-end-cancel")
        val cancelBounds = cancel.fetchSemanticsNode().boundsInRoot
        val hero = card(0).fetchSemanticsNode().config
        assertEquals(LiveRegionMode.Polite, hero[SemanticsProperties.LiveRegion])
        val announcement = ApplicationProvider.getApplicationContext<Application>()
            .resources.getQuantityString(R.plurals.recording_end_autoplay_announcement, 10, 10)
        assertEquals(announcement, hero[SemanticsProperties.StateDescription])
        assertFalse(countdown().fetchSemanticsNode().config.contains(SemanticsProperties.Text))
        compose.settleFrames(1, 1_100)
        assertEquals(hero[SemanticsProperties.StateDescription],
            card(0).fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        assertEquals(cancelBounds, cancel.fetchSemanticsNode().boundsInRoot)
        compose.pressKey(Key.DirectionRight)
        cancel.assertIsFocused()
        compose.changeState { offers.value = listOf(first, live) }
        compose.settleFrames(2, 16)
        card(1).assertExists()
        cancel.assertIsFocused()
        val heroWithRow = card(0).fetchSemanticsNode().boundsInRoot
        val cancelWithRow = cancel.fetchSemanticsNode().boundsInRoot
        compose.changeState { offers.value = listOf(first) }
        compose.settleFrames(2, 16)
        card(1).assertDoesNotExist()
        countdown().assertExists()
        cancel.assertIsFocused()
        assertEquals("Removing a late row leaves the hero in place", heroWithRow, card(0).fetchSemanticsNode().boundsInRoot)
        assertEquals(cancelWithRow, cancel.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun cancelRestoresHeroFocus() {
        show()
        compose.pressKey(Key.DirectionRight)
        compose.onNodeWithTag("recording-end-cancel").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        compose.settleFrames(2)
        card(0).assertIsFocused()
        countdown().assertDoesNotExist()
        countdownRing().assertDoesNotExist()
    }

    @Test fun backLeavesDuringCountdown() {
        show()
        countdown().assertExists()
        compose.runOnIdle { back.onBackPressed() }
        assertEquals(1, closed)
        assertEquals(emptyList<RecordingEndOffer>(), played)
    }

    @Test fun navigationStopsAtEdgesAndUpReturnsToTheHero() {
        show(auto = false)
        countdown().assertDoesNotExist()
        countdownRing().assertDoesNotExist()
        compose.pressKey(Key.DirectionUp)
        compose.pressKey(Key.DirectionRight)
        card(0).assertIsFocused()
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionDown)
        card(1).assertIsFocused()
        compose.pressKey(Key.DirectionLeft)
        card(1).assertIsFocused()
        compose.pressKey(Key.DirectionRight)
        compose.pressKey(Key.DirectionRight)
        card(2).assertIsFocused()
        compose.pressKey(Key.DirectionUp)
        card(0).assertIsFocused()
    }

    @Test fun onlyLiveNeverCountsDownAndEmptyCloses() {
        offers.value = listOf(live)
        show()
        countdown().assertDoesNotExist()
        compose.changeState { offers.value = emptyList() }
        compose.settleFrames(2)
        compose.runOnIdle { assertEquals(1, closed); assertEquals(emptyList<RecordingEndOffer>(), played) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
    fun longHeroTitleKeepsTwoLinesAndTheRowInsideTheSameKeylines() {
        val channel = Channel.create(live.channelId, name = "Ridge Earth", icon = ChannelIcon.ImageCache(ArtworkId(1)))
        val observation = SessionObservation.create(
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels = listOf(channel))),
        )
        val start = Instant.parse("2026-11-27T16:40:00Z")
        fun hero(title: String) = first.copy(
            entry = DvrEntry.create(first.entry.id, title = title, channelId = channel.id,
                start = start, stop = start + 85.minutes),
            start = RecordingEndStart.Resume(12.minutes),
        )
        val longTitle = "Ridge Light: The remarkable journey along the mountain ridge before the first snow"
        offers.value = listOf(hero("Ridge Light"), second, live)
        show(auto = false, observation = observation)
        val root = compose.onNodeWithTag("recording-end-screen").fetchSemanticsNode().boundsInRoot
        val margin = with(compose.density) { TvGridVerticalMargin.roundToPx() }
        val facts = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.recording_end_on_now, channel.name)
        fun assertKeylines(): Float {
            val picon = compose.onNodeWithTag("recording-end-picon", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val rowBottom = compose.onNodeWithText(facts, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
            assertTrue("The picon starts inside the top keyline", picon.top >= root.top + margin)
            assertTrue("The row facts end inside the bottom keyline", rowBottom <= root.bottom - margin)
            return rowBottom
        }
        val shortTitleRowBottom = assertKeylines()
        compose.changeState { offers.value = listOf(hero(longTitle), second, live) }
        compose.settleFrames(2, 16)
        assertEquals("Both title lengths share a bottom keyline", shortTitleRowBottom, assertKeylines())
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(isHeading() and hasText(longTitle))
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals("The gap compresses before the hero title loses a line", 2, layouts.single().lineCount)
    }

    private fun show(
        auto: Boolean = true,
        frameMillis: Long = 100,
        observation: SessionObservation = SessionObservation.create(),
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            TVHeadendPlayerTheme {
                RecordingEndScreen(
                    offers = recordingEndDisplayOffers(offers.value, observation),
                    autoContinue = auto,
                    onPlay = { offer, _ -> played += offer },
                    onClose = { closed++ },
                    nowSec = { 1_700_000_000 },
                    shown = shown.value,
                    suppressUntilUp = {},
                )
            }
        }
        compose.settleFrames(3, frameMillis)
    }

    private fun card(index: Int) = compose.onNodeWithTag("recording-end-card-$index")
    private fun countdown() = compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true)
    private fun countdownRing() = compose.onNodeWithTag("recording-skip-countdown", useUnmergedTree = true)

    private fun episode(id: Long, title: String, state: DvrEntryState = DvrEntryState.COMPLETED) = RecordingEndOffer.Recording(
        DvrEntry.create(DvrEntryId(id), title = title, state = state),
        RecordingEndKind.NEXT_EPISODE, RecordingEndStart.FromBeginning,
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Category(VisualCapture::class)
@OptIn(TvheadendTestingApi::class)
class RecordingEndScreenCaptureTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val images = ImageLoaderRule()
    private lateinit var defaultZone: TimeZone

    @Before fun useUtc() {
        defaultZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After fun restoreZone() {
        TimeZone.setDefault(defaultZone)
    }

    @Test fun oneOffer() = capture("01-end-screen-one-offer", 1)
    @Test fun threeOffers() = capture("02-end-screen-three-offers", 3)
    @Test fun autoplay() = capture("03-end-screen-autoplay-countdown", 3, auto = true)
    @Test fun stress() = capture("04-end-screen-stress-long-titles", 3, stress = true)
    @Test fun playNextPill() = capturePlayNext("pill-without-banner", banner = false)
    @Test fun playNextBannerPill() = capturePlayNext("pill-with-banner", banner = true)
    @Test fun autoplayCardFocus() = capture("03-end-screen-card-1-focused", 3, auto = true, move = Key.DirectionDown)
    @Test fun autoplayCancelFocus() = capture("03-end-screen-cancel-focused", 3, auto = true, move = Key.DirectionRight)

    private fun capture(
        name: String, count: Int, stress: Boolean = false, auto: Boolean = false,
        move: Key? = null,
    ) {
        val view = render(stress) { _, cards, observation, _, now ->
            RecordingEndScreen(recordingEndDisplayOffers(cards.take(count), observation), auto, { _, _ -> }, {},
                nowSec = { now.epochSeconds }, suppressUntilUp = {})
        }
        if (auto) compose.settleFrames(1, 1_800)
        if (move != null) compose.pressKey(move)
        compose.runOnIdle { write(view, name) }
    }

    private fun capturePlayNext(name: String, banner: Boolean) {
        val view = render { ended, cards, _, channel, now ->
            var inset by remember { mutableIntStateOf(0) }
            var reserve by remember { mutableStateOf(0.dp) }
            val offer = cards[if (banner) 1 else 0] as RecordingEndOffer.Recording
            if (banner) PlayerChrome(
                mode = PlayerChromeMode.BANNER,
                content = PlayerChromeContent(now.epochSeconds, recordingInfoBarData(
                    DvrEntry.create(ended.id, title = ended.title,
                        channelId = ended.channelId, start = now - 59.minutes, stop = now + 1.minutes),
                    channel.number, now.epochSeconds, 3_570_000L, 3_600_000L, false),
                    picon = channel.icon, channelId = channel.id),
                timeline = PlayerChromeTimeline.Recording(3_570_000L, 3_600_000L),
                actions = PlayerChromeActions(active = false),
                onTogglePause = {}, onSeek = {}, onStop = {}, onInfo = {}, onOptions = {},
                onInteraction = {}, onBannerSkipBottomInset = { inset = it }, bannerSkipTextReserve = reserve,
            )
            if (banner) RecordingPlayNextReserve(recordingPlayNextLabel(offer)) { reserve = it }
            RecordingPlayNextPrompt(
                offer = offer, shown = true, currentTitle = ended.title.orEmpty(),
                remainingMs = { if (banner) 30_000 else 28_000 }, onPlay = {},
                modifier = Modifier.align(Alignment.BottomEnd).padding(
                    end = TvGridHorizontalMargin, bottom = TvGridVerticalMargin),
                bannerShown = banner, bannerSkipBottomInset = { inset },
            )
        }
        compose.settleFrames(16)
        compose.runOnIdle { write(view, name) }
    }

    private fun render(
        stress: Boolean = false,
        content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.BoxScope.(
            DvrEntry, List<RecordingEndOffer>, SessionObservation, Channel, Instant,
        ) -> Unit,
    ): View {
        val now = Instant.parse("2026-11-27T16:52:00Z")
        val logo = ArtworkId(1)
        val art = ArtworkId(2)
        val channel = Channel.create(ChannelId(1),
            name = if (stress) "Ridge Earth Documentary and Natural History" else "Ridge Earth",
            icon = ChannelIcon.ImageCache(logo))
        val title = if (stress) "Ridge Light: The remarkable journey along the mountain ridge before the first snow" else "Ridge Light"
        val still = FixtureArt.art("still-ridge-light").asImageBitmap()
        images.install(FixtureArt.imageLoader(ApplicationProvider.getApplicationContext(), mapOf(
            logo to FixtureArt.picon("ridge-earth"), art to FixtureArt.art("ridge-light"),
        )))
        val ended = DvrEntry.create(DvrEntryId(1), title = title, channelId = channel.id)
        val part = DvrEntry.create(DvrEntryId(2), title = title,
            subtitle = if (stress) "The first mountain snowfall on the north ridge" else "The first mountain snowfall",
            channelId = channel.id, image = art.takeUnless { stress }, start = now - 12.minutes, stop = now + 73.minutes,
            state = DvrEntryState.RECORDING,
            files = listOf(TvheadendTestResultFactory.recordingFile(
                serverPath = "part.ts", start = now - 12.minutes, stop = now + 7.minutes)))
        val next = DvrEntry.create(DvrEntryId(3), title = title, subtitle = "Through the winter forest",
            channelId = channel.id, image = art, start = now - 1440.minutes, stop = now - 1380.minutes,
            episode = EpgEpisode(null, null, 3, null, 12, null, null, null, null),
            files = listOf(TvheadendTestResultFactory.recordingFile(
                serverPath = "episode.ts", start = now - 1440.minutes, stop = now - 1380.minutes)))
        val other = DvrEntry.create(DvrEntryId(4), title = "Tide Watch", channelId = channel.id,
            start = now - 10080.minutes)
        val cards = listOf(
            RecordingEndOffer.Recording(part, RecordingEndKind.CHAIN_PART, RecordingEndStart.AtTime(now)),
            RecordingEndOffer.Recording(next, RecordingEndKind.NEXT_EPISODE, RecordingEndStart.Resume(760.seconds)),
            RecordingEndOffer.WatchLive(channel.id, null),
        )
        val observation = SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(
                streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels = listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries = listOf(ended, part, next, other))),
        )
        val session = FakeSessionObservation(observation).captureCurrentSession()
        lateinit var view: View
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) {
                TVHeadendPlayerTheme { ProvideArtworkSession(session, observation) {
                    Box(Modifier.fillMaxSize()) {
                        Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        content(ended, cards, observation, channel, now)
                    }
                } }
            }
        }
        compose.settleFrames(10)
        return view
    }

    private fun snapshot(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun write(view: View, name: String) {
        val bitmap = snapshot(view)
        CaptureOutput.writePng(File("build/outputs/recording-end-captures", "$name.png"), bitmap)
        bitmap.recycle()
    }
}
