package at.bernhardberger.tvhplayer.ui.screens

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.ui.PseudoLocaleEvidence
import android.app.Application
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.core.ArtworkId
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.ChannelTag
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvhplayer.core.AppArtworkSource
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.ui.AppDestination
import at.bernhardberger.tvhplayer.ui.ChannelsKey
import at.bernhardberger.tvhplayer.ui.MainStartupComposition
import at.bernhardberger.tvhplayer.ui.MainStartupCompositionState
import at.bernhardberger.tvhplayer.core.MainStartupPresentation
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.ListBottomFadeHeight
import at.bernhardberger.tvhplayer.ui.components.ListBottomReserve
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.ui.components.WallClockGap
import at.bernhardberger.tvhplayer.ui.components.WALL_CLOCK_TAG
import at.bernhardberger.tvhplayer.ui.components.channelTitleText
import at.bernhardberger.tvhplayer.ui.components.ChannelPlaybackIndicator
import at.bernhardberger.tvhplayer.viewmodels.resolveChannelScopeState
import coil3.ImageLoader
import coil3.map.Mapper
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.time.Instant
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.testutil.LeanbackFeature

/**
 * Standard Channels evidence: the production [ChannelsScreenContent] on the real
 * navigation shell, 960x540 logical canvas, with fake channel/EPG/DVR state and a
 * deterministic synthetic backdrop. Captures prove composition only; focus feel,
 * readability over motion and overscan remain physical-TV gates.
 *
 * Capture layout: `app/build/outputs/browse-cohesion/channels/<locale>-font<scale>-<state>-<background>.png`
 * at 960x540 px (density 1.0). Synthetic bright/dark video is behind the production
 * MainStartupComposition, SideRail and Channels, including all real scrim layers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalFoundationApi::class)
class ChannelsListLayoutTest {
    @get:Rule val images = ImageLoaderRule { testImageLoader(ApplicationProvider.getApplicationContext<Application>()) }
    @get:Rule val compose = createComposeRule()
    @get:Rule val leanback = LeanbackFeature()
    private lateinit var view: View
    private var videoColor by mutableStateOf(Color.White)
    private var playbackIndicator by mutableStateOf(ChannelPlaybackIndicator.PLAYING)
    private var defaultZone: TimeZone? = null

    @Before fun pinClock() {
        defaultZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After fun restoreClock() {
        defaultZone?.let(TimeZone::setDefault)
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun playbackMarkerSlotAndRecordingStayStableAcrossPauseAndTune() {
        channelsShell(1f)
        inRow(PLAYING, "channel-playing-indicator").assertExists()
        enterAndFocus(PLAYING)
        val slot = inRow(PLAYING, "channel-playing-indicator").bounds()
        val logo = inRow(PLAYING, "channel-picon").bounds()
        val name = inRow(PLAYING, "channel-title").bounds()
        assertTrue("Playback mark is not on the logo", slot.left >= logo.right)
        assertEquals(name.center.y, slot.center.y, 1f)
        assertEquals(inRow(PLAYING, "channel-progress").bounds().right, slot.right, .5f)
        val action = row(PLAYING).fetchSemanticsNode().config[SemanticsActions.OnClick]
        val returnLabel = ApplicationProvider.getApplicationContext<Application>().getString(R.string.return_to_full_screen)
        assertEquals(returnLabel, action.label)
        assertTrue(action.action != null)
        val recording = inRow(PLAYING, "channel-recording-indicator").bounds()
        assertEquals("The trailing status marks have equal slots", slot.width, recording.width, .5f)
        val title = inRow(PLAYING, "channel-title").bounds()
        compose.runOnIdle { playbackIndicator = ChannelPlaybackIndicator.PAUSED }
        assertEquals(slot, inRow(PLAYING, "channel-paused-indicator").bounds())
        assertEquals(recording, inRow(PLAYING, "channel-recording-indicator").bounds())
        assertEquals(title, inRow(PLAYING, "channel-title").bounds())
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { playbackIndicator = ChannelPlaybackIndicator.TUNING }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(96)
        assertEquals(slot, inRow(PLAYING, "channel-tuning-indicator").bounds())
        assertNotEquals(returnLabel, row(PLAYING).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        assertTrue(inRow(PLAYING, "channel-recording-indicator").bounds().left >
            inRow(PLAYING, "channel-title").bounds().right)
        compose.runOnIdle { playbackIndicator = ChannelPlaybackIndicator.NONE }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(240)
        compose.onAllNodesWithTag("channel-tuning-indicator", useUnmergedTree = true).assertCountEquals(0)
        inRow(PLAYING, "channel-recording-indicator").assertExists()
    }

    // ---- behaviour ----

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun entryLandsOnTheAnchorUpReachesTheHeaderAndAGroupEntersItsPlayingChannel() {
        channelsShell(1f)

        // Nothing selected or remembered yet: the anchor is the first channel in scope.
        row(1).assertIsFocused()
        headlineChannel().assertTextContains(title(1))

        compose.pressKey(Key.DirectionUp)
        tagsButton().assertIsFocused()
        compose.pressKey(Key.DirectionDown)
        row(1).assertIsFocused()

        // A group change enters the playing channel of the new scope.
        pickGroup(steps = 1)
        row(PLAYING).assertIsFocused()
        tagsButton().assertContentDescriptionEquals("Tags, Favourites")
        headlineChannel().assertTextContains(title(PLAYING))

        compose.pressKey(Key.DirectionLeft)
        compose.onNodeWithTag("nav-channels").assertIsFocused()
        compose.pressKey(Key.DirectionRight)
        row(PLAYING).assertIsFocused()
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun groupConfirmEntersAnchorWithoutActivatingItOnTheSamePress() {
        channelsShell(1f)
        row(1).assertIsFocused()
        pickGroup(steps = 0)
        row(1).assertIsFocused()
        assertEquals("relocation key does not tune", 0, playbackRequests)
        compose.pressKey(Key.DirectionCenter)
        assertEquals("next confirm activates the native row", 1, playbackRequests)
        compose.runOnIdle { playbackRequests = 0 }
        repeat(NO_EPG - 1) { compose.pressKey(Key.DirectionDown) }
        row(NO_EPG).assertIsFocused()
        assertEquals("focus only previews", 0, playbackRequests)
        compose.pressKey(Key.DirectionCenter)
        assertEquals("explicit OK retains the current-session activation policy", 1, playbackRequests)
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun standardRowsFollowTheAcceptedGeometryOnTheShellInsets() {
        channelsShell(1f)
        // Focus rests on the header so every asserted row is at its unscaled layout
        // size; the library's focus scale is checked separately at the end.
        compose.pressKey(Key.DirectionUp)
        tagsButton().assertIsFocused()

        // The title starts the header; Tags and View options end on the trailing inset.
        val screenTitle = screenTitle().bounds()
        val header = header().bounds()
        assertEquals("header y", 28f, header.top, .5f)
        val group = tagsButton().bounds()
        val view = compose.onNodeWithTag("channels-view-button").bounds()
        val clock = compose.onNodeWithTag(WALL_CLOCK_TAG).bounds()
        assertEquals("the clock ends on the trailing inset", 902f, clock.right, .5f)
        assertEquals("buttons end the clock's gap before it", WallClockGap.value, clock.left - view.right, .5f)
        assertEquals("the clock shares the header's axis", header.center.y, clock.center.y, 1f)
        assertEquals("kit medium icon button", 40f, view.width, .5f)
        assertEquals("button gap", 20f, view.left - group.right, .5f)
        assertEquals("buttons share the header's axis", header.center.y, view.center.y, 1f)
        assertEquals("Tags shares it too", header.center.y, group.center.y, 1f)
        assertEquals("the title shares it too", header.center.y, screenTitle.center.y, 1f)
        assertTrue("the title ends before the buttons", screenTitle.right <= group.left)
        // The list column spans the focus reserve, starts level with the header beside its buttons,
        // and runs to the screen bottom. Its viewport begins below the header band, so scrolled rows
        // fade out before they reach the title.
        val list = compose.onNodeWithTag("channels-list").bounds()
        assertEquals("list column x", 118f, list.left, .5f)
        assertEquals("list column level with the header", header.top, detail("channels-list-column").bounds().top, .5f)
        assertEquals("list viewport begins below the header band", header.bottom, list.top, .5f)
        assertTrue("rows pass beside the header's buttons, not under them", list.right <= group.left)
        assertEquals("list column width", 364f, list.width, .5f)
        assertEquals("list runs to the screen bottom", 540f, list.bottom, .5f)

        // Rows: 340dp wide at x130, starting alongside the picture, with 4dp gaps.
        // Height is the library's two-line minimum and grows with text scale rather than clipping.
        val first = row(1).bounds()
        val second = row(2).bounds()
        assertEquals("row x", 130f, first.left, .5f)
        assertEquals("the title starts on the rows' edge", first.left, screenTitle.left, .5f)
        assertEquals("the first row starts alongside the picture", detail("channels-list-art").bounds().top, first.top, .5f)
        assertEquals("row width", 340f, first.width, .5f)
        assertTrue("row respects the library standard minimum (${first.height})", first.height >= 64f)
        assertEquals("row stride", first.height + 4f, second.top - first.top, .5f)

        // Library standard anatomy: 16dp content inset, 72x40 logo tile, 8dp slot gap.
        val picon = inRow(1, "channel-picon").bounds()
        assertEquals("picon x", first.left + 16f, picon.left, .5f)
        assertEquals("picon width", 72f, picon.width, .5f)
        assertEquals("picon height", 40f, picon.height, .5f)
        val title = inRow(1, "channel-title").bounds()
        val subtitle = inRow(1, "channel-programme-start").bounds()
        val progress = inRow(1, "channel-progress").bounds()
        assertEquals("title x", first.left + 96f, title.left, .5f)
        assertEquals("native headline type size", 16f, inRow(1, "channel-title").textLayout().layoutInput.style.fontSize.value, .01f)
        assertEquals("library supporting type size", 12f, inRow(1, "channel-programme-title").textLayout().layoutInput.style.fontSize.value, .01f)
        assertEquals("programme line shares the text column", title.left, subtitle.left, .5f)
        assertEquals("progress shares the text column", title.left, progress.left, .5f)
        assertEquals("text column runs to the trailing inset", first.right - 16f, progress.right, .5f)
        assertEquals("progress height", 2f, progress.height, .5f)
        assertEquals("progress 3dp under the programme line", subtitle.bottom + 3f, progress.top, .5f)
        assertTrue("programme line under the title", subtitle.top >= title.bottom - .5f)

        // The recording dot sits beside the title, so the
        // programme line and progress keep one width on every row.
        val playing = inRow(PLAYING, "channel-playing-indicator").bounds()
        val recording = inRow(PLAYING, "channel-recording-indicator").bounds()
        val markedTitle = inRow(PLAYING, "channel-title").bounds()
        assertTrue("the channel recording dot comes before playback", recording.right < playing.left)
        assertEquals("playback and progress share the end keyline", progress.right, playing.right, .5f)
        assertEquals(markedTitle.center.y, recording.center.y, .5f)
        assertTrue("the recording dot follows the name", markedTitle.right <= recording.left + .5f)
        assertEquals(progress.width, inRow(PLAYING, "channel-progress").bounds().width, .5f)

        // The focused row keeps the library's own focus scale, uncancelled, and the
        // list reserves it horizontally instead of clipping.
        compose.pressKey(Key.DirectionDown)
        enterAndFocus(1)
        val focusedPicon = inRow(1, "channel-picon").bounds()
        assertTrue("focused content is scaled (${focusedPicon.width})", focusedPicon.width > 72f)
        val listColumn = compose.onNodeWithTag("channels-list").bounds()
        val scaleOverflow = (focusedPicon.width / 72f - 1f) * first.width / 2f
        assertTrue("focus scale fits the list column", first.left - scaleOverflow >= listColumn.left)
        val focusedTop = first.top - (focusedPicon.width / 72f - 1f) * first.height / 2f
        assertTrue("the focused first row stays inside the 27dp top safe line ($focusedTop)", focusedTop >= 27f)

        // The preview pane runs beside the rows, 92dp after them, and its headline rests on the safe inset.
        val details = compose.onNodeWithTag("channels-details").bounds()
        assertEquals("details x", 562f, details.left, .5f)
        assertEquals("details width", 340f, details.width, .5f)
        assertEquals("visual gap", 92f, details.left - first.right, .5f)
        assertEquals("details bottom inset", 512f, details.bottom, .5f)
        assertEquals("headline on the safe inset", 512f, detail("channels-immersive-hero").bounds().bottom, .5f)
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun theDetailsColumnCrossfadesBetweenChannelsAndSettlesOnOne() {
        channelsShell(1f)
        enterAndFocus(1)
        headlineChannel().assertTextContains(title(1))

        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.mainClock.advanceTimeBy(60L)
        // Both headlines are still composed during the swap, and the outgoing copy
        // keeps the channel it was written for instead of adopting the new row's EPG.
        compose.onAllNodes(hasTestTag("channels-headline-channel") and hasText(title(1))).assertCountEquals(1)
        compose.onAllNodes(hasTestTag("channels-headline-channel") and hasText(title(2))).assertCountEquals(1)

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onAllNodesWithTag("channels-headline-channel").assertCountEquals(1)
        headlineChannel().assertTextContains(title(2))
        row(2).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun longTitlesYieldOnlyTheProgrammeNameAndMissingEpgKeepsTheAnchors() {
        channelsShell(1f)
        enterAndFocus(PLAYING)

        val long = row(LONG_TEXT).bounds()
        val start = inRow(LONG_TEXT, "channel-programme-start").bounds()
        val title = inRow(LONG_TEXT, "channel-programme-title").bounds()
        assertEquals("start time keeps the text origin", long.left + 96f, start.left, .5f)
        assertEquals("title gets all space after start", start.right, title.left, .5f)
        assertEquals("title can use the trailing edge", long.right - 16f, title.right, .5f)
        assertTrue("long programme naturally ellipsizes", inRow(LONG_TEXT, "channel-programme-title").textLayout().isLineEllipsized(0))
        compose.onAllNodesWithTag("channel-programme-left", useUnmergedTree = true).assertCountEquals(0)

        // No EPG: the title line alone, no time segments and no progress, same anchors.
        val missing = row(NO_EPG).bounds()
        compose.onAllNodesWithTag("channel-programme-start", useUnmergedTree = true)
            .fetchSemanticsNodes().none { it.boundsInRoot.top in missing.top..missing.bottom }
            .let { assertTrue("no start time on a channel without EPG", it) }
        compose.onAllNodesWithTag("channel-progress", useUnmergedTree = true)
            .fetchSemanticsNodes().none { it.boundsInRoot.top in missing.top..missing.bottom }
            .let { assertTrue("no progress on a channel without EPG", it) }
        assertTrue("row height without EPG (${missing.height})", missing.height >= 64f)
        assertEquals(
            "title anchor without EPG",
            missing.left + 96f,
            inRow(NO_EPG, "channel-title").bounds().left,
            .5f,
        )
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun focusedRowStaysAboveTheFadeWhileLaterRowsRunOutBeneathIt() {
        leanback.enable()
        channelsShell(1f)
        enterAndFocus(PLAYING)

        // The standard row stride still composes a partial row into the fade band.
        val rows = compose.onAllNodes(hasTestTag("channel-title"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("list draws a partial row beneath the fade", rows.any { it.boundsInRoot.bottom > 540f - ListBottomFadeHeight.value })

        // Walk to the end: focus never enters the fade, and keeps its breathing room.
        repeat(CHANNEL_COUNT) { compose.pressKey(Key.DirectionDown) }
        row(CHANNEL_COUNT).assertIsFocused()
        val last = row(CHANNEL_COUNT).bounds()
        val viewport = detail("channels-list").bounds()
        assertEquals("last row leaves only the existing end padding", ListBottomReserve.value, viewport.bottom - last.bottom, 2f)
        assertEquals("list still runs to the bottom", 540f, viewport.bottom, .5f)
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun topFadeAppearsOnDownScrollClearsUpFocusAndDisappearsAtTheBoundary() = checkTopFadeScroll(1f)

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun enlargedTopFadeAppearsOnDownScrollClearsUpFocusAndDisappearsAtTheBoundary() = checkTopFadeScroll(1.3f)

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun nativeTvPivotSettlesAcrossTheTopFadeBoundaryAndRestoration() = checkNativeTvPivot(1f)

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun enlargedNativeTvPivotSettlesAcrossTheTopFadeBoundaryAndRestoration() = checkNativeTvPivot(1.3f)

    private fun checkNativeTvPivot(fontScale: Float) {
        leanback.enable()
        // Never auto-wait for an animation that the regression could keep alive forever.
        compose.mainClock.autoAdvance = false
        channelsShell(fontScale)
        compose.mainClock.advanceTimeBy(1_000)
        assertScreenTitleFitsBesideTheButtons()
        val originalFirst = row(1).bounds()
        val rowHeight = originalFirst.height
        val footer = headlineBottom()

        fun move(key: Key) {
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.mainClock.advanceTimeBy(1_000)
        }

        fun assertSettled(channel: Int): Rect {
            row(channel).assertIsFocused()
            val position = row(channel).bounds()
            repeat(12) {
                compose.mainClock.advanceTimeBy(48)
                assertEquals("native TV pivot remains settled on row $channel", position, row(channel).bounds())
            }
            return position
        }

        assertSettled(1)
        move(Key.DirectionDown)
        assertSettled(2)
        assertEquals("moving within the boundary hold leaves the first row in place", originalFirst, row(1).bounds())
        move(Key.DirectionDown)
        assertSettled(3)

        move(Key.DirectionDown)
        val scrolledPosition = assertSettled(4)
        assertRowsPeekAtBothEdges()
        val viewport = detail("channels-list").bounds()
        assertEquals("scrolled focus keeps the pivot of a list reaching the screen's top", .3f * viewport.bottom, scrolledPosition.top, 2f)
        assertFocusedShapePixels(4, rowHeight, scrolled = true)
        move(Key.DirectionLeft)
        compose.onNodeWithTag("nav-channels").assertIsFocused()
        move(Key.DirectionRight)
        assertEquals("Left/Right restores the settled pivot", scrolledPosition, assertSettled(4))

        for (channel in 3 downTo 1) {
            move(Key.DirectionUp)
            assertSettled(channel)
        }
        assertEquals("backward return restores the first-row boundary", originalFirst, row(1).bounds())
        assertFocusedShapePixels(1, rowHeight, scrolled = false)

        pickGroup(steps = 1, move = ::move)
        assertSettled(PLAYING) // Explicit restoration can clamp this short scope at the start.
        assertFocusedShapePixels(PLAYING, rowHeight, scrolled = fontScale != 1f)
        assertEquals("headline stays on the safe inset", footer, headlineBottom(), .5f)
        assertEquals("focus and restoration do not tune", 0, playbackRequests)
        capture("en-font$fontScale-native-tv-pivot-restored-bright-video")
    }

    private fun checkTopFadeScroll(fontScale: Float) {
        leanback.enable()
        channelsShell(fontScale)
        val rowHeight = row(1).bounds().height
        val noEpgRowHeight = row(NO_EPG).bounds().height
        val header = header().bounds()
        val details = detail("channels-details").bounds()
        enterAndFocus(1)
        val firstPosition = row(1).bounds()
        val initial = drawShell()
        assertFocusedShapePixels(1, rowHeight, scrolled = false)
        capture("en-font$fontScale-top-fade-initial-bright-video")

        val downTarget = if (fontScale == 1f) 8 else 12
        repeat(downTarget - 1) { compose.pressKey(Key.DirectionDown) }
        row(downTarget).assertIsFocused()
        assertFocusedShapePixels(downTarget, rowHeight, scrolled = true)
        // Earlier rows fade out under the list's top edge below the header band: nothing of them
        // is drawn behind the screen title.
        val headerBand = Rect(detail("channels-list").bounds().left, 0f, detail("channels-list").bounds().right, header.bottom)
        assertSamePixels(initial, drawShell(), headerBand)
        capture("en-font$fontScale-top-fade-down-scrolled-bright-video")

        val fadeTarget = topFadeFocusTarget
        repeat(CHANNEL_COUNT - downTarget) { compose.pressKey(Key.DirectionDown) }
        repeat(CHANNEL_COUNT - fadeTarget) { compose.pressKey(Key.DirectionUp) }
        row(fadeTarget).assertIsFocused()
        assertFocusedShapePixels(fadeTarget, rowHeight, scrolled = true)
        assertTopFadePixels(7, initial)
        capture("en-font$fontScale-top-fade-up-scrolled-bright-video")

        for (channel in fadeTarget - 1 downTo 1) {
            compose.pressKey(Key.DirectionUp)
            row(channel).assertIsFocused()
            assertFocusedShapePixels(channel, if (channel == NO_EPG) noEpgRowHeight else rowHeight, scrolled = channel != 1)
        }
        assertEquals("top return restores the original first-row position", firstPosition, row(1).bounds())
        val returned = drawShell()
        val list = detail("channels-list").bounds()
        val band = Rect(list.left, list.top, list.right, list.top + ListBottomFadeHeight.value)
        assertSamePixels(initial, returned, band)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("the boundary does not oscillate", firstPosition, row(1).bounds())
        assertSamePixels(returned, drawShell(), band)
        assertEquals("header never moves", header, header().bounds())
        assertEquals("details viewport never moves", details, detail("channels-details").bounds())
        capture("en-font$fontScale-top-fade-top-return-bright-video")
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun topFadeKeepsPlayerReturnScopeAndDrawerRestorationClear() = checkTopFadeRestoration(1f)

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun enlargedTopFadeKeepsPlayerReturnScopeAndDrawerRestorationClear() = checkTopFadeRestoration(1.3f)

    private fun checkTopFadeRestoration(fontScale: Float) {
        leanback.enable()
        channelsShell(
            fontScale,
            playerReturn = PlayerReturnFocus(ChannelId(CHANNEL_COUNT.toLong()), ChannelId(1)),
        )
        row(CHANNEL_COUNT).assertIsFocused()
        // A non-focused neighbor gives the native unscaled height after offscreen restoration.
        val rowHeight = row(CHANNEL_COUNT - 1).bounds().height
        assertFocusedShapePixels(CHANNEL_COUNT, rowHeight, scrolled = true)
        val fadeTarget = topFadeFocusTarget
        repeat(CHANNEL_COUNT - fadeTarget) { compose.pressKey(Key.DirectionUp) }
        row(fadeTarget).assertIsFocused()
        assertFocusedShapePixels(fadeTarget, rowHeight, scrolled = true)
        assertTopFadePixels(7)
        val position = row(fadeTarget).bounds()

        compose.pressKey(Key.DirectionLeft)
        compose.onNodeWithTag("nav-channels").assertIsFocused()
        compose.pressKey(Key.DirectionRight)
        row(fadeTarget).assertIsFocused()
        assertEquals("drawer re-entry preserves the scrolled anchor", position, row(fadeTarget).bounds())
        assertFocusedShapePixels(fadeTarget, rowHeight, scrolled = true)

        compose.pressKey(Key.ChannelDown)
        val pageDownChannel = requireNotNull(selected).value.toInt()
        assertTrue("Channel Down still pages forward", pageDownChannel > fadeTarget)
        assertFocusedShapePixels(pageDownChannel, rowHeight, scrolled = true)
        compose.pressKey(Key.ChannelUp)
        val pageUpChannel = requireNotNull(selected).value.toInt()
        assertTrue("Channel Up still pages backward", pageUpChannel < pageDownChannel)
        assertFocusedShapePixels(pageUpChannel, rowHeight, scrolled = pageUpChannel != 1)

        // The group picker publishes the same scope changes; content keeps focus across them.
        compose.runOnIdle { activeTag = ChannelTagId(1) }
        compose.waitForIdle()
        row(PLAYING).assertIsFocused()
        assertFocusedShapePixels(PLAYING, rowHeight, scrolled = true)
        compose.runOnIdle { activeTag = ChannelTagId(2) }
        compose.waitForIdle()
        row(7).assertIsFocused()
        assertFocusedShapePixels(7, rowHeight, scrolled = false)
        assertEquals("new scope's first row starts alongside the picture", detail("channels-list-art").bounds().top, row(7).bounds().top, .5f)
        // A change while the rail has focus only previews the group's anchor.
        compose.pressKey(Key.DirectionLeft)
        compose.onNodeWithTag("nav-channels").assertIsFocused()
        compose.runOnIdle { activeTag = ChannelTagId(1) }
        compose.waitForIdle()
        val previewTop = row(PLAYING).bounds().top
        // A short scope may clamp at its bottom before the anchor reaches the inset.
        assertTrue(
            "scope preview clears the destination's fade even when leaving the top boundary",
            previewTop >= detail("channels-list").bounds().top + with(compose.density) { ListBottomFadeHeight.toPx() },
        )
        compose.pressKey(Key.DirectionRight)
        row(PLAYING).assertIsFocused()
        assertEquals("native focus does not need to repair the preview anchor", previewTop, row(PLAYING).bounds().top, .5f)
        assertFocusedShapePixels(PLAYING, rowHeight, scrolled = true)
    }

    /** Inspect the actual opaque native pill, including its 1.05 overflow, not just semantics. */
    private fun assertFocusedShapePixels(channel: Int, rowHeight: Float, scrolled: Boolean) {
        row(channel).assertIsFocused()
        val bounds = row(channel).bounds()
        val list = detail("channels-list").bounds()
        val bitmap = drawShell()
        val fill = bitmap.getPixel((bounds.left + 4f).toInt(), bounds.center.y.toInt())
        assertTrue("native focus fill is light", android.graphics.Color.red(fill) > 200)
        var left = bitmap.width
        var right = 0
        var top = bitmap.height
        var bottom = 0
        for (y in floor(bounds.top - 6f).toInt().coerceAtLeast(list.top.toInt()) until ceil(bounds.bottom + 6f).toInt().coerceAtMost(list.bottom.toInt())) {
            for (x in list.left.toInt() until list.right.toInt()) {
                if (bitmap.getPixel(x, y) == fill) {
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y)
                }
            }
        }
        assertEquals("complete native 1.05 pill width", 340f * 1.05f, (right - left + 1).toFloat(), 2f)
        assertEquals("complete native 1.05 pill height", rowHeight * 1.05f, (bottom - top + 1).toFloat(), 2f)
        assertTrue("opaque focus top $top must clear the top fade",
            top >= list.top + if (scrolled) ListBottomFadeHeight.value else 0f)
        assertTrue("opaque focus bottom $bottom must clear the bottom fade", bottom < list.bottom - ListBottomFadeHeight.value)
        // The straight upper/lower edges must retain the exact native fill, not a dimmed cap.
        for (y in top..bottom) {
            if (y < top + 8 || y > bottom - 8) {
                assertEquals("unfaded native focus edge at y=$y", fill, bitmap.getPixel(bounds.center.x.toInt(), y))
            }
        }
    }

    /** A scrolled list shows part of a row cut by each edge of its area, under that edge's fade. */
    private fun assertRowsPeekAtBothEdges() {
        val list = detail("channels-list").bounds()
        val rows = (1..CHANNEL_COUNT).mapNotNull { channel ->
            compose.onAllNodesWithTag("channel-row-$channel").fetchSemanticsNodes().firstOrNull()?.let {
                row(channel).getUnclippedBoundsInRoot().let { r -> r.top.value to r.bottom.value }
            }
        }
        val peek = 4f
        assertTrue("a previous row peeks into the top fade: $rows / $list",
            rows.any { (top, bottom) -> top < list.top - peek && bottom > list.top + peek })
        assertTrue("a next row peeks into the bottom fade: $rows / $list",
            rows.any { (top, bottom) -> top < list.bottom - peek && bottom > list.bottom + peek })
    }

    private fun assertScreenTitleFitsBesideTheButtons() {
        val layouts = mutableListOf<TextLayoutResult>()
        screenTitle().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val title = screenTitle().bounds()
        assertFalse("the title is shown whole", layouts.single().isLineEllipsized(0))
        assertTrue("the title ends before the buttons", title.right <= tagsButton().bounds().left)
        assertEquals("the title is centred on the button row", tagsButton().bounds().center.y, title.center.y, 1f)
    }

    // The platform pivot puts row 7's 5:3 logo inside the fade at this focus position.
    private val topFadeFocusTarget = 8

    /**
     * The fixture's 5:3 picon has a uniform bright right-hand stripe through the fade; fitted 4dp
     * inside its 72x40 tile, the logo spans 53x32 in the tile's middle.
     */
    private fun assertTopFadePixels(channel: Int, unfadedBackdrop: Bitmap? = null) {
        val list = detail("channels-list").bounds()
        val picon = inRow(channel, "channel-picon").getUnclippedBoundsInRoot()
        val x = (picon.right.value - 14f).toInt()
        val firstY = ceil(maxOf(list.top + 2f, picon.top.value + 6f)).toInt()
        val lastY = floor(minOf(list.top + ListBottomFadeHeight.value - 2f, picon.bottom.value - 7f)).toInt()
        assertTrue("picon $channel crosses the top fade: $picon / $list", lastY > firstY)
        val bitmap = drawShell()
        val first = android.graphics.Color.red(bitmap.getPixel(x, firstY))
        val last = android.graphics.Color.red(bitmap.getPixel(x, lastY))
        assertTrue("top fade attenuates real picon pixels ($first, $last), not only a flag", last < 228)
        assertTrue("top fade reveals more of the picon downward ($first -> $last)", last > first + (lastY - firstY))
        if (unfadedBackdrop != null) {
            // The band reaches the resting rows, so the uniform backdrop is read in the column's
            // focus reserve beside them.
            val backdrop = android.graphics.Color.red(unfadedBackdrop.getPixel(list.left.toInt() + 1, lastY))
            val alpha = (lastY + .5f - list.top) / ListBottomFadeHeight.value
            // The picon's solid stripe is #E8F1F5. The top uses the bottom's linear fade length.
            assertEquals("top fade has the same length and linear ramp as the bottom fade",
                backdrop + (0xE8 - backdrop) * alpha, last.toFloat(), 4f)
        }
    }

    private fun assertSamePixels(before: Bitmap, after: Bitmap, bounds: Rect) {
        for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
            for (x in bounds.left.toInt() until bounds.right.toInt()) {
                assertEquals("unchanged top-boundary pixel ($x,$y)", before.getPixel(x, y), after.getPixel(x, y))
            }
        }
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun enlargedTextGrowsRowsWithoutOverlap() {
        channelsShell(1.3f)
        val group = tagsButton().bounds()
        val label = compose.onNode(hasText("All channels") and hasAnyAncestor(hasTestTag("channels-tags-button")), useUnmergedTree = true).bounds()
        assertTrue("Tags keeps its whole label", label.left >= group.left && label.right <= group.right)
        assertTrue("Tags stays inside the header", group.top >= header().bounds().top - .5f && group.bottom <= header().bounds().bottom + .5f)
        assertTrue("rows stay beside the enlarged header's buttons", row(1).bounds().right <= group.left)

        val first = row(1).bounds()
        val second = row(2).bounds()
        val title = inRow(1, "channel-title").bounds()
        val subtitle = inRow(1, "channel-programme-start").bounds()
        val progress = inRow(1, "channel-progress").bounds()
        assertTrue("rows grow beyond the standard minimum for large text (${first.height})", first.height > 64f)
        assertTrue("subtitle below title", subtitle.top >= title.bottom - .5f)
        assertTrue("progress below subtitle", progress.top >= subtitle.bottom - .5f)
        assertTrue("progress inside the row", progress.bottom <= first.bottom + .5f)
        assertTrue("rows do not overlap", second.top >= first.bottom + 4f - .5f)
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun enlargedLongProgrammeMakesRoomForNextInsteadOfClippingSynopsis() {
        channelsShell(1.3f)
        enterAndFocus(LONG_TEXT)
        detail("channels-immersive-synopsis").assertDoesNotExist()
        assertTrue("Next stays above the safe bottom", detail("channels-immersive-next").bounds().bottom <= 512.5f)
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun headlineHangsFromThePictureAcrossChannelsWithAndWithoutMetadata() = checkDetailAnchors(1f)

    @Test @Config(qualifiers = "de-w960dp-h540dp-land-mdpi")
    fun enlargedGermanHeadlineHangsFromThePictureAcrossChannelsWithAndWithoutMetadata() = checkDetailAnchors(1.3f)

    private fun checkDetailAnchors(fontScale: Float) {
        channelsShell(fontScale)
        enterAndFocus(1)
        val pictureTop = row(1).bounds().top
        for (channel in 1..NO_EPG) {
            if (channel > 1) compose.pressKey(Key.DirectionDown)
            row(channel).assertIsFocused()
            if (channel == 1 && fontScale == 1f) assertDescriptionFits()
            val picture = detail("channels-list-art").bounds()
            assertEquals("the picture stays on the resting line", pictureTop, picture.top, .5f)
            assertEquals("the kit's four-column card", 268f, picture.width, .5f)
            assertEquals("at 16:9", 150.75f, picture.height, .5f)
            assertEquals("the headline hangs from the picture", picture.bottom + 20f, headlineChannel().bounds().top, .5f)
            if (channel == NO_EPG) {
                detail("channels-immersive-title").assertTextEquals(noEpg)
                detail("channels-immersive-next").assertDoesNotExist()
                detail("channels-immersive-subtitle").assertDoesNotExist()
                detail("channels-immersive-synopsis").assertDoesNotExist()
            } else {
                assertTrue("Next closes the headline above the safe bottom",
                    detail("channels-immersive-next").bounds().bottom <= 512.5f)
            }
        }
    }

    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_AR_XB)
    fun pseudoArXbProgrammeTextFits() = programmeTextFits(PseudoLocaleEvidence.AR_XB)

    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_EN_XA)
    fun pseudoEnXaProgrammeTextFits() = programmeTextFits(PseudoLocaleEvidence.EN_XA)

    private fun programmeTextFits(locale: String) {
        channelsShell(1f, longProgrammeSubtitle = "A winter expedition across the Arctic through remote valleys, " +
            "snow-covered mountains and the frozen sea under the northern lights")
        enterAndFocus(LONG_TEXT)
        PseudoLocaleEvidence.assertGenerated(locale, view)
        if (CaptureOutput.enabled) capture("$locale-font1.0-programme-text")
        val eyebrowName = compose.onNode(
            hasText(title(LONG_TEXT)) and hasAnyAncestor(hasTestTag("channels-headline-channel")),
            useUnmergedTree = true,
        )
        val textFields = listOf(
            "eyebrow channel name" to eyebrowName,
            "focused row channel title" to inRow(LONG_TEXT, "channel-title"),
            "channels-immersive-subtitle" to detail("channels-immersive-subtitle"),
            "channels-immersive-synopsis" to detail("channels-immersive-synopsis"),
        )
        val clipping = mutableListOf<String>()
        for ((label, text) in textFields) {
            val layout = text.textLayout()
            val visible = text.bounds()
            val x = text.getUnclippedBoundsInRoot().left.value // The matched fixtures use mdpi.
            assertTrue("$label exercises end ellipsis", layout.isLineEllipsized(layout.lineCount - 1))
            for (line in 0 until layout.lineCount) {
                val start = layout.getLineStart(line)
                val end = layout.getLineEnd(line, visibleEnd = true)
                for (offset in start until end) {
                    val glyph = layout.getBoundingBox(offset)
                    if (x + glyph.left < visible.left - .5f || x + glyph.right > visible.right + .5f) {
                        clipping += "$label line $line cuts offset $offset: $glyph + x=$x vs $visible"
                        break
                    }
                }
            }
        }
        assertTrue(clipping.joinToString("\n"), clipping.isEmpty())
        val shortTitle = inRow(1, "channel-title").textLayout()
        val startGap = shortTitle.getLineLeft(0)
        val endGap = shortTitle.size.width - shortTitle.getLineRight(0)
        assertTrue("The short label aligns to the layout start, not its paragraph start",
            if (locale == PseudoLocaleEvidence.AR_XB) endGap < startGap else startGap < endGap)
    }

    private fun assertDescriptionFits() {
        val description = detail("channels-immersive-synopsis")
        val subtitle = detail("channels-immersive-subtitle").bounds()
        val time = detail("channels-immersive-metadata").bounds()
        val next = detail("channels-immersive-next").bounds()
        val layout = description.textLayout()
        assertTrue("last line remains inside the measured text",
            layout.getLineBottom(layout.lineCount - 1) <= description.bounds().height + .5f)
        assertTrue("next programme is below the description", next.top >= description.bounds().bottom + 19f)
        assertTrue("description below the programme's time", description.bounds().top >= time.bottom + 19f)
        assertTrue("time below the supplied subtitle", time.top >= subtitle.bottom + 7f)
        listOf("channels-immersive-title", "channels-immersive-subtitle").forEach { tag ->
            val text = detail(tag).textLayout()
            assertTrue("$tag retains its whole final line", text.getLineBottom(text.lineCount - 1) <= detail(tag).bounds().height + .5f)
        }
        assertTrue("the headline stays below the header", headlineChannel().bounds().top >= header().bounds().bottom)
        assertTrue("the picture stays above the headline",
            detail("channels-list-art").bounds().bottom <= headlineChannel().bounds().top + .5f)
        assertTrue("Next stays above the real safe bottom", next.bottom <= 512.5f)
    }

    // ---- captures ----

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun captureEnglishNormal() = captureSet()

    private fun captureSet() {
        leanback.enable()
        channelsShell(1f)
        val prefix = "en-font1.0"
        row(1).assertIsFocused()
        captureBackgrounds("$prefix-entry-first-row-focused")
        compose.pressKey(Key.DirectionUp)
        tagsButton().assertIsFocused()
        captureBackgrounds("$prefix-header-group-button-focused")
        compose.pressKey(Key.DirectionDown)

        enterAndFocus(PLAYING)
        captureBackgrounds("$prefix-row-focused-playing-recording")

        compose.pressKey(Key.DirectionDown)
        row(LONG_TEXT).assertIsFocused()
        assertDescriptionFits()
        captureBackgrounds("$prefix-long-programme")

        compose.pressKey(Key.DirectionDown)
        row(NO_EPG).assertIsFocused()
        captureBackgrounds("$prefix-missing-epg")

        repeat(3) { compose.pressKey(Key.DirectionDown) }
        row(8).assertIsFocused()
        val viewport = detail("channels-list").bounds()
        val focusedTop = row(8).bounds().top
        val previousTitle = inRow(7, "channel-title").bounds()
        assertEquals("scrolled focus keeps the pivot of a list reaching the screen's top", .3f * viewport.bottom, focusedTop, 2f)
        capture("$prefix-scrolled-bright-video",
            "pivotDp: viewportTop=${viewport.top}; viewportHeight=${viewport.height}; focusedTop=$focusedTop; " +
                "previousTitle=${previousTitle.top}..${previousTitle.bottom}; fadeEnd=${viewport.top + ListBottomFadeHeight.value}")

        repeat(CHANNEL_COUNT) { compose.pressKey(Key.DirectionDown) }
        row(CHANNEL_COUNT).assertIsFocused()
        assertEquals("last row leaves only the existing end padding", ListBottomReserve.value,
            viewport.bottom - row(CHANNEL_COUNT).bounds().bottom, 2f)
        captureBackgrounds("$prefix-bottom-row-focused")

        compose.pressKey(Key.DirectionLeft)
        compose.onNodeWithTag("nav-channels").assertIsFocused()
        captureBackgrounds("$prefix-expanded-drawer")
    }

    private fun captureBackgrounds(name: String) {
        compose.runOnIdle { videoColor = Color.White }
        compose.waitForIdle()
        capture("$name-bright-video")
        compose.runOnIdle { videoColor = Color(0xFF182330) }
        compose.waitForIdle()
        capture("$name-dark-video")
        compose.runOnIdle { videoColor = Color.White }
        compose.waitForIdle()
    }

    // ---- fixture ----

    private var selected by mutableStateOf<ChannelId?>(null)
    private var playbackRequests = 0
    /** The production screen samples System.currentTimeMillis itself; align the fixture with it. */
    private val fixtureNow: Long = System.currentTimeMillis() / 1000L
    private var activeTag by mutableStateOf<ChannelTagId?>(null)

    private fun channelsShell(fontScale: Float, playerReturn: PlayerReturnFocus? = null, longProgrammeSubtitle: String? = null) {
        val observation = observation(longProgrammeSubtitle)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                if (leanback.isEnabled) {
                    assertEquals("Foundation's real leanback pivot is active", 15.2f,
                        LocalBringIntoViewSpec.current.calculateScrollDistance(140f, 64f, 416f), .001f)
                }
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    val context = LocalContext.current
                    val scope = remember(activeTag) {
                        resolveChannelScopeState(observation.channelState, activeTag)
                    }
                    MainStartupComposition(
                        state = MainStartupCompositionState(MainStartupPresentation.Inactive, ChannelsKey, true),
                        onBack = {}, onAction = {}, registerActivityKeyContract = { {} },
                        showWarmPlaybackScrim = true,
                        persistentSurface = { Box(Modifier.fillMaxSize().background(videoColor)) },
                        navigation = { _, _ ->
                        SideRail(
                            currentRoute = AppDestination.CHANNELS,
                            onRootBack = {},
                            onNavigate = {},
                        ) { padding, drawerActive ->
                            ChannelsScreenContent(
                                onRecordKey = { null },
                                view = ChannelsView(ChannelsLayout.LIST),
                                contentPadding = padding,
                                initialFocusEnabled = !drawerActive,
                                channelScopeState = scope,
                                observation = observation,
                                tagNotice = false,
                                selectedId = { selected },
                                playingChannelId = ChannelId(PLAYING.toLong()),
                                playerReturn = playerReturn,
                                playbackIndicator = playbackIndicator,
                                connectionUiState = ConnectionUiState.Ready,
                                onSelectChannel = { selected = it },
                                onSelectTag = { activeTag = it },
                                onDismissTagNotice = {},
                                onRetryConnection = {},
                                onOpenConnectionSettings = {},
                                 onPlay = { _, _ -> playbackRequests++ },
                            )
                        }
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun observation(longProgrammeSubtitle: String?): SessionObservation {
        val channels = (1..CHANNEL_COUNT).map { n ->
            Channel.create(
                id = ChannelId(n.toLong()),
                name = name(n),
                number = n.toLong(),
                icon = if (n == NO_EPG) null else ChannelIcon.ImageCache(ArtworkId((n - 1) % 3 + 1)),
                tagIds = buildList {
                    if (n <= 6) add(ChannelTagId(1))
                    if (n in 7..10) add(ChannelTagId(2))
                },
            )
        }
        val tags = listOf(
            ChannelTag.create(ChannelTagId(1), name = "Favourites", channelIds = channels.take(6).map { it.id }),
            ChannelTag.create(ChannelTagId(2), name = "Sport", channelIds = channels.drop(6).take(4).map { it.id }),
        )
        val events = buildList {
            for (n in 1..CHANNEL_COUNT) {
                if (n == NO_EPG) continue
                val start = programmeStart(n)
                val stop = programmeStop(n)
                add(
                    EpgEvent.create(
                        id = EventId(n * 10L),
                        channelId = ChannelId(n.toLong()),
                        start = Instant.fromEpochSeconds(start),
                        stop = Instant.fromEpochSeconds(stop),
                        title = programmeTitle(n),
                        subtitle = if (n == LONG_TEXT) {
                            longProgrammeSubtitle ?: if (isGerman) "Eine Winterexpedition durch die Arktis" else "A winter expedition across the Arctic"
                        } else "Worlds of discovery",
                        image = if (n == 1 || n == LONG_TEXT) ArtworkId(10) else null,
                        summary = ("Follow a small team of naturalists through remote landscapes as they " +
                            "explore the changing seasons and discover the wildlife that survives at the edge of the world. ").repeat(4),
                        genre = "Drama",
                        nextEventId = EventId(n * 10L + 1),
                    ),
                )
                add(
                    EpgEvent.create(
                        id = EventId(n * 10L + 1),
                        channelId = ChannelId(n.toLong()),
                        start = Instant.fromEpochSeconds(stop),
                        stop = Instant.fromEpochSeconds(stop + 45 * 60),
                        title = "Late Evening News and Weather Report for Region $n",
                    ),
                )
            }
        }
        val recordings = listOf(PLAYING, RECORDING_ONLY).map { n ->
            DvrEntry.create(
                id = DvrEntryId(n.toLong()),
                channelId = ChannelId(n.toLong()),
                state = DvrEntryState.RECORDING,
                title = programmeTitle(n),
            )
        }
        return SessionObservation.create(
            sessionState = SessionState.Ready(
                ServerCapabilities.create(
                    streaming = CapabilityAccess.ALLOWED,
                    dvrWrite = CapabilityAccess.ALLOWED,
                ),
            ),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels, tags)),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(events)),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(recordings)),
        )
    }

    /** Staggered current programmes: channel n began (32 - n) minutes before the fixture clock. */
    private fun programmeStart(n: Int): Long = fixtureNow - (32 - n) * 60L
    private fun programmeStop(n: Int): Long = programmeStart(n) + 90 * 60L

    private fun name(n: Int): String = when (n) {
        1 -> "Ridge Earth HD"
        2 -> "Harbor Sport HD"
        3 -> "Northline News"
        LONG_TEXT -> "Ein außergewöhnlich langer Sendername der niemals in eine Zeile passt HD"
        NO_EPG -> "Regional TV"
        6 -> "Glass Drama"
        7 -> "Amber Stage"
        8 -> "Lantern Hour"
        9 -> "Harbor Lights"
        10 -> "Ion Frame"
        11 -> "Little Orbit"
        12 -> "River Court"
        13 -> "Harbor Sport +"
        else -> "Channel $n"
    }

    private val noEpg: String
        get() = ApplicationProvider.getApplicationContext<Application>().getString(R.string.no_epg)

    private val isGerman: Boolean
        get() = ApplicationProvider.getApplicationContext<Application>().resources.configuration.locales[0].language == "de"

    private fun programmeTitle(n: Int): String = when (n) {
        LONG_TEXT -> if (isGerman) "Die außergewöhnlich lange Reise der Polarlichter durch die winterliche Arktis" else
            "The Extraordinarily Long Programme Title That Cannot Possibly Fit In One Row"
        1 -> "Ridge Light"
        2 -> "Harbor Kickoff"
        3 -> "Northline Tonight"
        6 -> "Glass Harbor"
        else -> "Programme on ${name(n)}"
    }

    /**
     * Test-only picon source: the production ImageLoader components stay untouched; here
     * every catalog icon maps to generated PNG bytes with a distinct aspect ratio (5:3,
     * 1:1, 4:1) so ContentScale.Fit is visible in the captures. Coil runs on the main
     * looper so the compose rule's idle also settles the image loads.
     */
    private fun testImageLoader(context: android.content.Context): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(PiconBytesMapper()) }
            .coroutineContext(Dispatchers.Main.immediate)
            .fetcherCoroutineContext(Dispatchers.Main.immediate)
            .decoderCoroutineContext(Dispatchers.Main.immediate)
            .diskCache(null)
            .build()

    private class PiconBytesMapper : Mapper<AppArtworkSource, ByteArray> {
        override fun map(data: AppArtworkSource, options: Options): ByteArray {
            val variant = data.id.value
            if (variant == 10) {
                val bitmap = FixtureArt.art("still-ridge-light")
                return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
            val (width, height, tint) = when (variant) {
                1 -> Triple(120, 72, 0xFFE8F1F5.toInt())
                2 -> Triple(72, 72, 0xFFF6C453.toInt())
                else -> Triple(240, 60, 0xFF8FD3FF.toInt())
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), height / 6f, height / 6f, paint)
            paint.color = 0xFF1D2022.toInt()
            paint.textSize = height * 0.55f
            paint.isFakeBoldText = true
            canvas.drawText("TV$variant", width * 0.12f, height * 0.7f, paint)
            return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }

    // ---- helpers ----

    /** Entry focuses the first-channel anchor; further Downs reach row [n]. */
    private fun enterAndFocus(n: Int) {
        row(1).assertIsFocused()
        repeat(n - 1) { compose.pressKey(Key.DirectionDown) }
        row(n).assertIsFocused()
    }

    private fun header() = compose.onNodeWithTag("channels-header")
    private fun screenTitle() = compose.onNode(hasText("Channels") and isHeading() and hasAnyAncestor(hasTestTag("channels-header")))
    private fun tagsButton() = compose.onNodeWithTag("channels-tags-button")

    /** Up from the first row, OK on the Tags button, [steps] Downs in the picker and OK. */
    private fun pickGroup(steps: Int, move: (Key) -> Unit = compose::pressKey) {
        move(Key.DirectionUp)
        tagsButton().assertIsFocused()
        move(Key.DirectionCenter)
        repeat(steps) { move(Key.DirectionDown) }
        move(Key.DirectionCenter)
    }
    private fun row(n: Int) = compose.onNodeWithTag("channel-row-$n")
    private fun detail(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    /** The headline's channel line, merged with its marks. */
    private fun headlineChannel() = compose.onNodeWithTag("channels-headline-channel")
    private fun headlineBottom() = detail("channels-immersive-hero").bounds().bottom
    private fun title(n: Int) = channelTitleText(n.toLong(), name(n))

    /** Unmerged descendant [tag] of channel row [n]; rows merge their semantics. */
    private fun inRow(n: Int, tag: String): SemanticsNodeInteraction =
        compose.onNode(hasTestTag(tag) and hasAnyAncestor(hasTestTag("channel-row-$n")), useUnmergedTree = true)

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    private fun drawShell(): Bitmap {
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun capture(name: String, pivot: String? = null) {
        val bitmap = drawShell()
        compose.waitForIdle()
        assertTrue("$name was captured mid-animation", bitmap.sameAs(drawShell()))
        val directory = File(CAPTURE_DIRECTORY)
        CaptureOutput.writePng(File(directory, "$name.png"), bitmap)
        val picture = compose.onAllNodesWithTag("channels-list-art", useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
        val next = compose.onAllNodesWithTag("channels-immersive-next", useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()
        val synopsisLines = if (compose.onAllNodesWithTag("channels-immersive-synopsis", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) 0 else
            detail("channels-immersive-synopsis").textLayout().lineCount
        val restingRows = if ("entry-first-row-focused" in name) {
            "row1LayoutTop=${row(1).getUnclippedBoundsInRoot().top.value}; row7VisibleHeight=${row(7).bounds().height}; "
        } else ""
        val sidecar = (
            "canvas=960x540 logical; pixels=${bitmap.width}x${bitmap.height}; density=1.0; " +
                "locale=${name.substringBefore("-font")}; fontScale=${name.substringAfter("-font").substringBefore("-")}; " +
                "focus/scenario=${name.substringAfter("-font").substringAfter("-").removeSuffix("-bright-video").removeSuffix("-dark-video")}; " +
                "background=${if (name.endsWith("bright-video")) "white #FFFFFF" else "dark #182330"}; " +
                "picture=${picture?.boundsInRoot ?: "absent"}; headlineTop=${headlineChannel().bounds().top}; " +
                restingRows +
                "nextBottom=${next?.boundsInRoot?.bottom ?: "absent"}; synopsisLines=$synopsisLines; " +
                "production=MainStartupComposition+SideRail+ChannelsScreenContent; " +
                "synthetic video; static offline composition only\n"
            )
        CaptureOutput.writeText(File(directory, "$name.txt")) { sidecar + (pivot?.let { "$it\n" } ?: "") }
    }

    private companion object {
        const val CAPTURE_DIRECTORY = "build/outputs/browse-cohesion/channels"
        const val CHANNEL_COUNT = 14
        const val PLAYING = 3
        const val LONG_TEXT = 4
        const val NO_EPG = 5
        const val RECORDING_ONLY = 6
    }
}
