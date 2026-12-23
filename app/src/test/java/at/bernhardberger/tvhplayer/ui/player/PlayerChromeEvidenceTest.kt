package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvhplayer.ui.components.FocusedInfoSettleMs
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import android.app.Application
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionObservation
import at.bernhardberger.tvheadend.sdk.playback.*
import at.bernhardberger.tvhplayer.core.*
import at.bernhardberger.tvhplayer.playback.*
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.TvSurfaceColors
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import java.io.File
import java.util.Locale
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import at.bernhardberger.tvhplayer.ui.PseudoLocaleEvidence
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.RecordingBadge
import at.bernhardberger.tvhplayer.ui.components.RecordingRule

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerChromeEvidenceTest {
    @get:Rule val images = ImageLoaderRule()
    @get:Rule val compose = createComposeRule()
    private lateinit var loader: ImageLoader
    private lateinit var brightStill: Bitmap
    private val session = FakeSessionObservation(SessionObservation.create(
        sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
        channelState = ChannelRepositoryState.Current(ChannelCatalog.create()),
        epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
        dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
    )).captureCurrentSession()

    @Before fun setup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature("android.software.leanback", true)
        // Every image request terminates here: deterministic art, no server or network access.
        val bitmap = FixtureArt.art("ridge-light")
        val logo = FixtureArt.picon("ridge-earth")
        brightStill = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
        Canvas(brightStill).apply {
            drawColor(android.graphics.Color.rgb(232, 240, 246))
            val paint = Paint().apply { color = android.graphics.Color.rgb(255, 247, 218) }
            drawCircle(800f, 70f, 55f, paint)
            paint.color = android.graphics.Color.rgb(188, 206, 184)
            drawRect(0f, 350f, 960f, 540f, paint)
        }
        loader = ImageLoader.Builder(app).components {
            add(Interceptor { chain ->
                val art = if ((chain.request.data as? AppArtworkSource)?.id == ArtworkId.parse("imagecache/2")) logo else bitmap
                SuccessResult(art.asImage(), chain.request, DataSource.MEMORY)
            })
        }.build()
        images.install(loader)
    }

    @Test fun passiveBarAndSlotHaveMergedSemanticsAndNoFocusActions() {
        var enabled by mutableStateOf(true)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ruleDescription = app.getString(RecordingRule.TIMER.label)
        compose.setContent { TVHeadendPlayerTheme {
            Column {
                val scheduled = DvrEntry.create(DvrEntryId(1), state = DvrEntryState.SCHEDULED,
                    timerecRuleId = TimerecRuleId("timer"), enabled = enabled)
                InfoBar(info(false).copy(nextRecording = scheduled), Modifier.fillMaxWidth().testTag("bar"))
                PlayerStateCellView(PlayerStateCell.PLAYING, Modifier.testTag("chip"))
            }
        } }
        val bar = compose.onNodeWithTag("bar").fetchSemanticsNode()
        val spoken = bar.config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(spoken.contains("Channel 101 Ridge Earth HD"))
        assertTrue(spoken.contains("Now:"))
        assertTrue(spoken.contains(ruleDescription))
        compose.onAllNodes(hasContentDescription(ruleDescription, substring = true), useUnmergedTree = true).assertCountEquals(1)
        assertTrue("the info bar announces the declared scan", spoken.contains("1080i lines"))
        assertTrue(spoken.contains("Audio DD 5.1"))
        assertTrue(spoken.contains("Audio description"))
        assertTrue(bar.children.isEmpty())
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasClickAction(), useUnmergedTree = true).assertCountEquals(0)

        compose.runOnIdle { enabled = false }
        val skipped = app.getString(R.string.autorec_editor_skipped)
        compose.onNodeWithTag("bar").assert(hasContentDescription(skipped, substring = true))
        compose.onAllNodes(hasContentDescription(skipped, substring = true), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(hasContentDescription(ruleDescription, substring = true), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun quickZapPreviewCrossfadeKeepsTheOutgoingProgrammeAndOnlyTheIncomingIsAnnounced() {
        fun snapshot(id: Long, title: String) = QuickZapPreviewSnapshot(ChannelId(id), title, "20:15–21:45", null, null, null)
        var shown by mutableStateOf<QuickZapPreviewSnapshot?>(snapshot(1, "Old"))
        val rendered = mutableMapOf<Long, String>()
        val active = mutableSetOf<Long>()
        compose.setContent { TVHeadendPlayerTheme {
            QuickZapTrayPreviewFrame(shown) { preview ->
                val id = preview.channelId.value
                rendered[id] = preview.title
                DisposableEffect(id) {
                    active += id
                    onDispose { active -= id }
                }
                androidx.tv.material3.Text(preview.title)
            }
        } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            shown = snapshot(2, "Updated")
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(48)
        assertEquals("mid-crossfade both previews are composed", setOf(1L, 2L), active.toSet())
        assertEquals("the outgoing preview keeps its own programme", "Old", rendered[1L])
        assertEquals("Updated", rendered[2L])
        // The accessibility (merged) tree: the leaving preview's semantics are cleared.
        compose.onAllNodesWithText("Old").assertCountEquals(0)
        compose.onAllNodesWithText("Updated").assertCountEquals(1)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(setOf(2L), active.toSet())
    }

    @Test fun quickZapPreviewFollowsEachPressAndWaitsForAHeldKeyToRest() {
        val channels = (1L..5L).map { Channel.create(ChannelId(it), name = "Channel $it", number = it) }
        var active by mutableStateOf(true)
        val selections = mutableListOf<ChannelId?>()
        var focused by mutableStateOf<ChannelId?>(ChannelId(1))
        var held by mutableStateOf(false)
        var shown: ChannelId? = null
        fun set(block: () -> Unit) = compose.runOnIdle {
            block()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.setContent {
            shown = rememberQuickZapPreviewChannel(channels, active, held) {
                focused.also { selections.add(it) }
            }?.id
        }
        compose.waitForIdle()
        assertEquals("the opening card previews at once", ChannelId(1), shown)
        compose.mainClock.autoAdvance = false
        for (id in listOf(2L, 3L, 2L)) {
            set { focused = ChannelId(id) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals("each press swaps at once, however quick", ChannelId(id), shown)
        }
        selections.clear()
        set { held = true; focused = ChannelId(3) }
        compose.mainClock.advanceTimeByFrame()
        assertNull("a held key hides the preview from its first repeat", shown)
        set { focused = ChannelId(4) }
        compose.mainClock.advanceTimeBy(FocusedInfoSettleMs * 2)
        assertNull("and keeps it hidden while held", shown)
        set { held = false }
        compose.mainClock.advanceTimeBy(FocusedInfoSettleMs - 50)
        assertNull("focus rests before the preview returns", shown)
        assertTrue("hidden previews never read intermediate selections", selections.isEmpty())
        compose.mainClock.advanceTimeBy(100)
        assertEquals(ChannelId(4), shown)
        set { focused = ChannelId(5) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals("the next press swaps at once again", ChannelId(5), shown)
        selections.clear()
        set { active = false; focused = ChannelId(1) }
        compose.mainClock.advanceTimeByFrame()
        assertTrue("a departing rail does not resolve a new preview", selections.isEmpty())
        assertNull(shown)
    }

    @Test fun crossfadingToAShorterPreviewKeepsItOnTheCardsFromTheFirstFrame() {
        fun snapshot(id: Long) = QuickZapPreviewSnapshot(ChannelId(id), "p$id", "", null, null, null)
        var shown by mutableStateOf(snapshot(1))
        compose.setContent { TVHeadendPlayerTheme { Box(Modifier.size(400.dp), contentAlignment = Alignment.BottomStart) {
            QuickZapTrayPreviewFrame(shown) {
                Box(Modifier.fillMaxWidth().height(if (it.channelId == ChannelId(1)) 200.dp else 100.dp).testTag(it.title))
            }
        } } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            shown = snapshot(2)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("p1", useUnmergedTree = true).assertExists()
        val bottom = 400.dp
        compose.onNodeWithTag("p2").assertTopPositionInRootIsEqualTo(bottom - 100.dp)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("p1", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("p2").assertTopPositionInRootIsEqualTo(bottom - 100.dp)
    }

    @Test fun tickingSecondsDoNotChangeLiveRegionAnnouncementButStateDoes() {
        var end by mutableStateOf(liveBarEnd(203_000L, "21:45")!!)
        var state by mutableStateOf(PlayerStateCell.PLAYING)
        compose.setContent { TVHeadendPlayerTheme { Column {
            EndLabel(end, remember { mutableStateOf(1f) }, Modifier.testTag("group"))
            PlayerStateCellView(state, Modifier.testTag("state"))
        } } }
        fun announcement(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        val before = announcement("group")
        compose.onNodeWithTag("group", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithTag("state", useUnmergedTree = true).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertEquals(listOf("Behind live"), before)
        compose.runOnIdle { end = liveBarEnd(204_000L, "21:45")!! }
        assertEquals("the ticking distance is never announced", before, announcement("group"))
        compose.runOnIdle { end = liveBarEnd(0L, "21:45")!! }
        assertNotEquals("reaching the edge is", before, announcement("group"))
        assertEquals(listOf("Live"), announcement("group"))
        assertEquals(listOf("Playing"), announcement("state"))
        compose.runOnIdle { state = PlayerStateCell.PAUSED }
        assertEquals(listOf("Paused"), announcement("state"))
        compose.runOnIdle { state = PlayerStateCell.PLAYING }
        assertEquals(listOf("Playing"), announcement("state"))
    }

    @Test fun blankHeroIdentityHasLocalizedNeutralFallback() {
        compose.setContent { TVHeadendPlayerTheme { ProvideArtworkSession(session) { ProgrammeHero(null, ChannelId(101), "", null) } } }
        compose.onNodeWithText("Channel", useUnmergedTree = true).assertExists()
    }

    @Test fun noLogoNowPlayingPlateFollowsNumberVisibility() = assertNoLogoNumberVisibility("now-playing-plate") {
        NowPlayingPlate(null, "101")
    }

    @Test fun noLogoProgrammeHeroFollowsNumberVisibility() = assertNoLogoNumberVisibility("programme-hero") {
        ProgrammeHero(null, ChannelId(101), "101", null, Modifier.size(400.dp, 225.dp))
    }

    private fun assertNoLogoNumberVisibility(name: String, content: @Composable () -> Unit) {
        lateinit var view: View
        try {
            compose.runOnUiThread { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
            compose.setContent { TVHeadendPlayerTheme {
                view = LocalView.current
                Box(Modifier.fillMaxSize().background(TvSurfaceColors.containerLowest).padding(48.dp)) { content() }
            } }
            compose.onNodeWithText("101", useUnmergedTree = true).assertExists()
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = false }
            compose.waitForIdle()
            compose.onNodeWithText("101", useUnmergedTree = true).assertDoesNotExist()
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(bitmap)) }
            CaptureOutput.writePng(File("build/outputs/channel-number-fallbacks", "$name-off.png"), bitmap)
            bitmap.recycle()
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
            compose.onNodeWithText("101", useUnmergedTree = true).assertExists()
        } finally {
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
        }
    }

    @Test fun recordedAndUnnumberedIdentityHaveNoNextOrNowAndUseSpokenWords() {
        compose.setContent { TVHeadendPlayerTheme {
            InfoBar(info(true).copy(channelNumber = ""), Modifier.fillMaxWidth().testTag("bar"))
        } }
        val spoken = compose.onNodeWithTag("bar").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(spoken.startsWith("Ridge Earth HD"))
        assertTrue(spoken.contains("38 minutes left"))
        assertTrue(spoken.contains("20:15 to 21:45"))
        assertFalse(spoken.contains("Now:"))
        assertFalse(spoken.contains("Next"))
        assertFalse(spoken.contains(" • Ridge"))
        compose.onNodeWithTag("player-scheduled-marker", useUnmergedTree = true).assertDoesNotExist()
    }

    /** The info bar with an empty artwork slot, passive as in the Banner. */
    @Composable
    private fun InfoBar(data: PlayerInfoBarData, modifier: Modifier = Modifier) {
        PlayerInfoBar(data, modifier, badges = glanceBadges(1080, "audio/ac3", 6, true, VideoScan.INTERLACED)) {
            Box(it.size(196.dp, 110.dp).background(TvSurfaceColors.containerLow))
        }
    }

    @Test fun streamBadgesFollowFactsWithoutMovingProgrammeLinesOrShrinking() {
        var badges by mutableStateOf(emptyList<GlanceBadge>())
        var metadata by mutableStateOf("Drama")
        compose.setContent { TVHeadendPlayerTheme {
            PlayerInfoBar(info(false).copy(metadata = metadata), Modifier.fillMaxWidth(), badges = badges) {
                Box(it.size(196.dp, 110.dp))
            }
        } }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val lines = listOf("player-info-programme", "player-info-title", "player-info-subtitle", "player-info-last-row")
        val before = lines.associateWith(::bounds)
        compose.onNodeWithTag("player-stream-badges", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { badges = glanceBadges(2160, "audio/eac3", 6, true, VideoScan.PROGRESSIVE) }
        val group = bounds("player-stream-badges")
        lines.forEach { assertEquals("$it keeps its vertical position", before.getValue(it).top, bounds(it).top, 0.5f) }
        val gap = with(compose.density) { 12.dp.toPx() }
        assertEquals("tags follow the facts with the chosen gap", bounds("player-info-programme").right + gap, group.left, 0.5f)
        compose.runOnIdle { metadata = "Very long localized programme metadata ".repeat(30) }
        val longGroup = bounds("player-stream-badges")
        assertEquals("badges never shrink", group.width, longGroup.width, 0.5f)
        assertEquals("the eyebrow yields before the badges", bounds("player-info-programme").right + gap, longGroup.left, 0.5f)
        lines.forEach { assertEquals("$it keeps its vertical position with long facts", before.getValue(it).top, bounds(it).top, 0.5f) }
    }

    @Test fun streamBadgesRespectTheFactsLineDistanceReserveAndKeepTheirPlaceWithoutEpg() {
        var facts by mutableStateOf("Very long localized programme metadata ".repeat(30))
        val reserve = 180.dp
        compose.setContent { TVHeadendPlayerTheme {
            PlayerInfoBar(
                info(false).copy(timeRange = facts, metadata = null, next = null, subtitle = null),
                Modifier.fillMaxWidth(), lastLineEndReserve = reserve,
                badges = glanceBadges(1080, "audio/ac3", 6),
            ) { Box(it.size(196.dp, 110.dp)) }
        } }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val group = bounds("player-stream-badges")
        val columnStart = bounds("player-info-title").left
        assertTrue("the facts-line badges leave the distance room",
            group.right <= bounds("player-info-title").right - with(compose.density) { reserve.toPx() } + 0.5f)
        compose.runOnIdle { facts = "" }
        val noEpg = bounds("player-stream-badges")
        assertEquals("without facts badges start on the title keyline", columnStart, noEpg.left, 0.5f)
        assertEquals("no facts do not change the tags' width", group.width, noEpg.width, 0.5f)
        assertEquals("empty facts retain the eyebrow height", group.top, noEpg.top, 0.5f)
    }

    @Test fun liveNextRowRunsFullWidthOnTheArtworksBottomEdge() {
        compose.setContent { TVHeadendPlayerTheme {
            Box(Modifier.fillMaxSize()) {
                InfoBar(info(false), Modifier.fillMaxWidth().align(Alignment.BottomCenter).testTag("bar"))
            }
        } }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val title = bounds("player-info-title")
        val text = bounds("player-info-last-text")
        val row = bounds("player-info-last-row")
        val bar = bounds("bar")
        assertEquals("Next stands on the artwork's bottom edge", bar.bottom, row.bottom, 1f)
        assertEquals("the row is as tall as its text", text.height, row.height, 1f)
        assertEquals("the row runs to the bar's end: nothing takes room at its end", bar.right, row.right, 1f)
        assertEquals("the row starts where the title starts", title.left, row.left, 1f)
    }

    @Test fun aRecordingHasNoLastRowItsEpisodeIsTheSubtitle() {
        var episode by mutableStateOf<String?>("Episode 4")
        compose.setContent { TVHeadendPlayerTheme {
            Box(Modifier.fillMaxSize()) {
                InfoBar(info(true).copy(subtitle = episode), Modifier.fillMaxWidth().align(Alignment.BottomCenter))
            }
        } }
        compose.onNodeWithTag("player-info-last-row", useUnmergedTree = true).assertDoesNotExist()
        val title = compose.onNodeWithTag("player-info-title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val subtitle = compose.onNodeWithTag("player-info-subtitle", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the episode stands under the title", title.bottom <= subtitle.top + 0.5f)
        compose.runOnIdle { episode = null }
        compose.onNodeWithTag("player-info-subtitle", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("player-info-last-row", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("the title keeps its place", title,
            compose.onNodeWithTag("player-info-title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
    }

    @Test fun scheduledMarkerIsANeutralClockNotTheRedRecGlyph() {
        lateinit var view: View
        compose.setContent { TVHeadendPlayerTheme {
            view = LocalView.current
            InfoBar(info(false), Modifier.fillMaxWidth())
        } }
        val marker = compose.onNodeWithTag("player-scheduled-marker", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithTag("player-info-last-text", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(marker.left >= next.right)
        assertEquals(next.center.y, marker.center.y, 1f)
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(bitmap)) }
        fun red(pixel: Int) = android.graphics.Color.red(pixel) > 120 &&
            android.graphics.Color.red(pixel) > android.graphics.Color.green(pixel) * 1.5
        var drawn = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            assertFalse("red pixel at $x,$y", red(pixel))
            if (marker.contains(androidx.compose.ui.geometry.Offset(x + 0.5f, y + 0.5f)) &&
                android.graphics.Color.green(pixel) > 120) drawn++
        }
        assertTrue(drawn > 10)
        bitmap.recycle()
    }

    @Test fun theEyebrowLeadsTheInfoBarBesideTheArtwork() {
        compose.setContent { TVHeadendPlayerTheme {
            Box(Modifier.fillMaxSize()) {
                InfoBar(info(false), Modifier.fillMaxWidth().align(Alignment.BottomCenter).testTag("bar"))
            }
        } }
        val bar = compose.onNodeWithTag("bar").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag("player-info-title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val eyebrow = compose.onNodeWithTag("player-info-programme", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("player-info-eyebrow", useUnmergedTree = true).assertDoesNotExist()
        assertEquals("the time and metadata lead on the bar's top, no channel line", bar.top, eyebrow.top, 0.5f)
        assertTrue("the title follows them", eyebrow.bottom <= title.top + 0.5f)
        assertEquals("the text starts a grid gutter after the slot", bar.left + with(compose.density) { (196 + 20).dp.toPx() }, title.left, 0.5f)
    }

    /** S3: the name line already carries the number, so a picon-less channel has no chip to repeat it in. */
    @Test fun topIdentityDropsTheLogoSlotWithoutAPiconAndStartsTheNameOnTheKeyline() {
        var withLogo by mutableStateOf(true)
        compose.setContent { TVHeadendPlayerTheme {
            ProvideArtworkSession(session) { PlayerTopIdentity(PlayerChromeContent(0L, info(false), picon = if (withLogo) ChannelIcon.parse("imagecache/2") else null),
                Modifier.fillMaxSize()) }
        } }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val logo = bounds("player-top-identity-logo")
        val withLogoName = bounds("player-top-identity-name")
        val withLogoIdentity = bounds(PlayerTopIdentityTag)
        assertTrue("the name follows the logo", withLogoName.left > logo.right)
        compose.runOnIdle { withLogo = false }
        compose.onNodeWithTag("player-top-identity-logo", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("player-top-identity-number", useUnmergedTree = true).assertDoesNotExist()
        val name = bounds("player-top-identity-name")
        assertEquals("the name starts on the keyline", with(compose.density) { TvGridHorizontalMargin.toPx() }, name.left, 0.5f)
        assertEquals("the identity keeps its height", withLogoIdentity.height, bounds(PlayerTopIdentityTag).height, 0.5f)
    }

    @Test @Config(qualifiers = "de-w960dp-h540dp-land-xhdpi")
    fun germanLabelsDateAndSpokenPluralUseProductionResources() {
        var date = ""; var one = ""; var many = ""
        compose.setContent { TVHeadendPlayerTheme {
            date = playerRecordedDate(LocalDate.of(2026, 9, 12))
            one = playerMinutesLeft(1, spoken = true); many = playerMinutesLeft(38, spoken = true)
        } }
        assertEquals("12. Sept.", date)
        assertEquals("Noch 1 Minute", one)
        assertEquals("Noch 38 Minuten", many)
    }

    @Test fun failedPreviewArtworkCollapsesToTextOnlyAndMetadataPrecedesTitle() {
        val failing = ImageLoader.Builder(ApplicationProvider.getApplicationContext<Application>()).components {
            add(Interceptor { chain -> ErrorResult(null, chain.request, IllegalStateException("fixture image unavailable")) })
        }.build()
        images.install(failing)
        compose.setContent { TVHeadendPlayerTheme { Column(Modifier.width(800.dp)) {
            ProvideArtworkSession(session) { QuickZapPreview("Failed title", "Failed metadata", null, "21:00 Failed next",
                ChannelIcon.ImageCache(ArtworkId(1)), nextRecording = DvrEntry.create(DvrEntryId(1),
                    state = DvrEntryState.SCHEDULED, enabled = false, autorecRuleId = AutorecRuleId("rule"))) }
            ProvideArtworkSession(session) { QuickZapPreview("Absent title", "Absent metadata", null, "21:00 Absent next", null) }
        } } }
        compose.waitForIdle()
        // A scheduled Next carries a clock after its title; another has none.
        val marker = compose.onAllNodesWithTag("player-scheduled-marker", useUnmergedTree = true)
            .assertCountEquals(1).onFirst()
            .fetchSemanticsNode().boundsInRoot
        val scheduledNext = compose.onNodeWithText("Next • 21:00 Failed next", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$marker follows $scheduledNext", marker.left >= scheduledNext.right)
        assertEquals(scheduledNext.center.y, marker.center.y, 1f)
        compose.onNode(hasText("Next • 21:00 Failed next", substring = true) and hasContentDescription(
            ApplicationProvider.getApplicationContext<Application>().getString(R.string.autorec_editor_skipped), substring = true))
            .assertExists()
        val failed = compose.onNodeWithText("Failed title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val absent = compose.onNodeWithText("Absent title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val metadata = compose.onNodeWithText("Failed metadata", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(absent.left, failed.left)
        assertTrue(metadata.bottom <= failed.top)
    }

    @Test fun theBottomScrimStartsAtTheFootersTopAndFollowsItsHeightAndTheTopFadeEndsAt112dp() {
        lateinit var view: View
        var content by mutableStateOf(120.dp)
        compose.setContent { TVHeadendPlayerTheme {
            view = LocalView.current
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)) {
                PlayerPage<Unit>(details = null, player = {
                    PlayerControlsLayer(visible = true, modalVisible = false) {
                        PlayerOverlayChrome(headerContent = { PlayerChromeHeader(0L, it) }) {
                            Spacer(Modifier.height(content))
                        }
                    }
                }, programme = {})
            }
        } }
        // Over white a black scrim of alpha a reads 255 * (1 - a); sampled left of the clock, 2px per dp.
        fun grey(bitmap: Bitmap, y: Int) = android.graphics.Color.red(bitmap.getPixel(200, y)).toDouble()
        listOf(120.dp, 172.dp).forEach { height ->
            content = height
            compose.waitForIdle()
            val footer = compose.onNodeWithTag("player-footer").fetchSemanticsNode().boundsInRoot
            assertEquals("$height: the footer is its 56dp run-out, its content and the bottom padding",
                1080f - (56 + height.value + TvGridVerticalMargin.value) * 2, footer.top, 0.5f)
            val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(bitmap)) }
            val top = footer.top.toInt()
            assertEquals("$height: no scrim above the footer", 255.0, grey(bitmap, top - 2), 1.0)
            assertEquals("$height: 0.60 where the content starts", 102.0, grey(bitmap, top + 112), 4.0)
            assertEquals("$height: 0.80 52dp into the content", 51.0, grey(bitmap, top + 216), 4.0)
            assertEquals("$height: 0.92 at the bottom edge", 20.0, grey(bitmap, 1079), 4.0)
            assertEquals("$height: the top fade is 0.72 at the edge", 71.0, grey(bitmap, 0), 4.0)
            assertEquals("$height: 0.48 at 56dp", 133.0, grey(bitmap, 112), 4.0)
            assertEquals("$height: clear from 112dp", 255.0, grey(bitmap, 226), 1.0)
            bitmap.recycle()
        }
    }

    @Test fun viewportScrimPreservesRailShadingAndClearsWhenNothingIsShown() {
        lateinit var view: View
        var opacity by mutableStateOf(1f)
        val scrim = PlayerPageScrim().apply {
            alpha = { opacity }
            previewTop = { 600f }
            expansion = { 1f }
        }
        compose.setContent { TVHeadendPlayerTheme {
            view = LocalView.current
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White)) {
                Box(Modifier.fillMaxSize().playerScrim(scrim))
            }
        } }
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(bitmap)) }
        // The clock's fade and rail veil are encoded in one gradient, not stacked paint.
        listOf(0 to 0.72f, 112 to 0.5736f, 224 to 0.36f,
            488 to 0.36f, 600 to 0.60f, 1079 to 0.92f).forEach { (y, alpha) ->
            assertEquals("rail alpha at $y", 255.0 * (1f - alpha),
                android.graphics.Color.red(bitmap.getPixel(200, y)).toDouble(), 2.0)
        }
        compose.runOnIdle { opacity = 0f }
        compose.waitForIdle()
        compose.runOnIdle { view.draw(Canvas(bitmap)) }
        listOf(0, 112, 224, 488, 600, 1079).forEach { y ->
            assertEquals("hidden at $y", android.graphics.Color.WHITE, bitmap.getPixel(200, y))
        }
        bitmap.recycle()
    }

    @Category(VisualCapture::class)
    @Test fun english() = captures("en", 1f)
    @Category(VisualCapture::class)
    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_AR_XB_XHDPI)
    fun pseudoArXb() = captures(PseudoLocaleEvidence.AR_XB, 1f)

    private enum class Scene { STATUS, BRIGHT_SCRIM, INFO, INFO_NO_LOGO, RECORDED, HERO_ART, HERO_FALLBACK, HERO_NEUTRAL, PREVIEW_ART, PREVIEW_TEXT }

    private fun captures(locale: String, fontScale: Float) {
        lateinit var view: View
        var scene by mutableStateOf(Scene.STATUS)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(TvSurfaceColors.containerLowest, TvSurfaceColors.containerHigh)))) {
                        if (scene == Scene.BRIGHT_SCRIM) {
                            Image(brightStill.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            PlayerChromeHeader(1_791_146_220L, Modifier.fillMaxSize())
                        }
                    Box(Modifier.fillMaxSize().padding(48.dp)) {
                        when (scene) {
                            Scene.BRIGHT_SCRIM -> Unit
                            Scene.STATUS -> {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    val emphasis = remember { mutableStateOf(1f) }
                                    PlayerStateCell.entries.forEach { PlayerStateCellView(it) }
                                    listOfNotNull(liveBarEnd(0L, "21:45"), liveBarEnd(203_000L, "21:45"), liveBarEnd(203_000L, null))
                                        .forEach { EndLabel(it, emphasis) }
                                    listOfNotNull(recordingBarEnd(600_000L, 4_350_000L, growing = false),
                                        recordingBarEnd(600_000L, 4_350_000L, growing = true))
                                        .forEach { EndLabel(it, emphasis) }
                                    RecordingBadge(DvrEntryState.RECORDING)
                                }
                            }
                            Scene.INFO, Scene.INFO_NO_LOGO, Scene.RECORDED -> InfoBar(info(scene == Scene.RECORDED), Modifier.fillMaxWidth().align(Alignment.BottomCenter))
                            Scene.HERO_ART, Scene.HERO_FALLBACK, Scene.HERO_NEUTRAL -> ProvideArtworkSession(session) { ProgrammeHero(
                                if (scene == Scene.HERO_ART) ChannelIcon.ImageCache(ArtworkId(1)) else null, ChannelId(101), "101",
                                if (scene == Scene.HERO_NEUTRAL) null else ChannelIcon.parse("imagecache/2"),
                            ) }
                            Scene.PREVIEW_ART, Scene.PREVIEW_TEXT -> ProvideArtworkSession(session) { QuickZapPreview(
                                "Die außergewöhnliche Reise durch die österreichischen Alpen", "20:15–21:45 • ${playerMinutesLeft(38)} • Natur",
                                "Eine Reise durch die Bergwelt mit ihren Menschen und Geschichten. Entdecken Sie die Landschaft aus einer neuen Perspektive.",
                                "21:45 Nachrichten", if (scene == Scene.PREVIEW_ART) ChannelIcon.ImageCache(ArtworkId(1)) else null, Modifier.fillMaxWidth(),
                            ) }
                        }
                    }
                    }
                }
            }
        }
        for (next in Scene.entries) {
            compose.runOnIdle { scene = next }
            compose.waitForIdle()
            // Advance deterministic Compose time for artwork/focus, never reach a live service.
            compose.mainClock.advanceTimeBy(256)
            compose.waitForIdle()
            val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(bitmap)) }
            val name = "${next.name.lowercase(Locale.ROOT)}-$locale-font$fontScale.png"
            CaptureOutput.writePng(File("../artifacts/player-chrome", name), bitmap)
            PseudoLocaleEvidence.mirror("player-chrome", name.removeSuffix(".png"), bitmap, view, fontScale, "xhdpi Density(2.0)", "none",
                "Player chrome scene ${next.name}; production player composables; fixture programme text is German fake data")
            bitmap.recycle()
        }
    }

    /**
     * The end and, for a live end, the distance behind live for a complete [end], as the chrome hands
     * them over: the static part and the deferred distance. [modifier] goes to the distance.
     */
    @Composable private fun EndLabel(end: PlayerBarEnd, emphasis: State<Float>, modifier: Modifier = Modifier) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DistanceTextGap),
        ) {
            PlayerBarEndClock(end.withoutDistance(), emphasis)
            if (end.liveEnd) PlayerLiveDistance(end.withoutDistance(), rememberUpdatedState(end.distance),
                modifier.width(rememberTimelineEndpointWidths(TimelineKind.LIVE).distance))
        }
    }

    @Composable private fun info(recorded: Boolean) = PlayerInfoBarData("101", "Ridge Earth HD",
        "Die außergewöhnliche Reise durch die österreichischen Alpen", "20:15–21:45", "Drama • S3 E4",
        "Eine neue Perspektive auf Menschen und ihre Geschichten", 38, if (recorded) null else "21:45 Nachrichten",
        recording = if (recorded) RecordingIdentity(null, playerRecordedDate(LocalDate.of(2026, 9, 12))) else null,
        spokenTimeRange = "20:15 to 21:45",
        nextRecording = if (recorded) null else DvrEntry.create(DvrEntryId(1), state = DvrEntryState.SCHEDULED))

}
