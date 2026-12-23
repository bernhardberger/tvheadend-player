package at.bernhardberger.tvhplayer.ui.screens.home
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import at.bernhardberger.tvhplayer.settings.setUserPreference
import at.bernhardberger.tvhplayer.settings.testUserPreferences
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.ui.BrowseMotionPolicy
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvhplayer.core.*
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.*
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Instant
import kotlin.time.Duration.Companion.seconds
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionCall
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.NoticeContext
import org.koin.dsl.module
import kotlinx.coroutines.flow.first
import at.bernhardberger.tvhplayer.testutil.awaitScheduledWork
import at.bernhardberger.tvhplayer.testutil.setContentWithBrowsePreparation
import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.settleFrames
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.ui.LocalWarmPlayback
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActionsTest {
    @get:Rule val compose = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    @get:Rule val images = ImageLoaderRule()
    private val now = 1_800_000_000L
    private val channel = Channel.create(ChannelId(1), name = "Test channel")
    private lateinit var back: androidx.activity.OnBackPressedDispatcher

    @Test fun recentChannelsEndCardOpensChannelsWithoutTuning() {
        var opened = false
        val recordTargets = mutableListOf<ChannelId>()
        val input = homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input,
                onRecordKey = { recordTargets += it; null },
                onPlay = { _, _ -> fail("end card tuned") },
                onBrowseChannels = { opened = true })
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        compose.pressKey(Key(android.view.KeyEvent.KEYCODE_MEDIA_RECORD))
        compose.runOnIdle { assertEquals(listOf(channel.id), recordTargets) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.pressKey(Key(android.view.KeyEvent.KEYCODE_MEDIA_RECORD))
        compose.runOnIdle { assertEquals(listOf(channel.id), recordTargets) }
        compose.onNodeWithTag("home-all-channels").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun recentChannelsEndCardCaptionMatchesTheTileNames() {
        val second = Channel.create(ChannelId(2), name = "Second")
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 60), title = "The coast road")
        var input by mutableStateOf(homeInput(listOf(channel, second), now,
            currentEvents = mapOf(channel.id to event), recentChannelIds = listOf(channel.id, second.id),
            hiddenSections = setOf(HomeSectionKind.ON_NOW)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        val tile = compose.onNodeWithTag("home-recent-0").assertIsFocused()
        val row = compose.onNodeWithTag("home-section-RECENT_CHANNELS")
        fun caption(text: String) =
            compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("home-section-RECENT_CHANNELS")),
                useUnmergedTree = true)
        fun leadingEdge(node: SemanticsNodeInteraction): Float {
            val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult]
                .action?.invoke(results)
            assertFalse(results.single().hasVisualOverflow)
            return results.single().getLineLeft(0)
        }
        val title = caption("Test channel")
        caption("The coast road").assertIsDisplayed()
        assertEquals(listOf("Test channel, The coast road"),
            tile.fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        val end = caption("All channels")
        assertEquals(0f, leadingEdge(title), 0.5f)
        assertEquals(0f, leadingEdge(end), 0.5f)
        assertEquals(title.getUnclippedBoundsInRoot().top, end.getUnclippedBoundsInRoot().top)
        val height = row.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        compose.runOnIdle { input = input.copy(nowSec = now + 60) }
        caption("The coast road").assertDoesNotExist()
        tile.assertIsFocused()
        assertEquals(listOf("Test channel"), tile.fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        assertEquals(height, row.getUnclippedBoundsInRoot().let { it.bottom - it.top })
    }

    @Test fun rowReentryRestoresItemIdentityAfterAnEarlierItemLeaves() = recentRowRefresh(false)

    @Test fun rowReentryUsesClampedPreviousIndexWhenItsItemLeaves() = recentRowRefresh(true)

    @Test fun lateRunningRecordingPreservesLandedFocusBeforeAnyHomeKey() = lateRunningRecording(false)

    @Test fun lateRunningRecordingDoesNotReplaceTheViewersChosenCard() = lateRunningRecording(true)

    @Test fun earlierOnNowItemPreservesLandedFocusBeforeAnyHomeKey() = earlierOnNowItem(false)

    @Test fun earlierOnNowItemDoesNotReplaceTheViewersChosenCard() = earlierOnNowItem(true)

    @Test fun drawerEntryKeyUpEndsInitialFocusFollowing() = lateRecordingAfterOwnershipBoundary(true)

    @Test fun ownershipLossEndsInitialFocusFollowingWithoutAHomeKey() = lateRecordingAfterOwnershipBoundary(false)

    private fun lateRecordingAfterOwnershipBoundary(drawerFirst: Boolean) {
        var enabled by mutableStateOf(!drawerFirst)
        var input by mutableStateOf(homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id)))
        val drawerFocus = androidx.compose.ui.focus.FocusRequester()
        compose.setContent { TVHeadendPlayerTheme {
            androidx.compose.foundation.layout.Box {
                homeScreen(input, enabled = enabled)
                if (drawerFirst) androidx.tv.material3.Button(onClick = {}, modifier = androidx.compose.ui.Modifier
                    .focusRequester(drawerFocus).testTag("test-drawer")
                    .onPreviewKeyEvent {
                        if (it.key == Key.DirectionRight && it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                            enabled = true
                            true
                        } else false
                    }) { androidx.tv.material3.Text("Drawer") }
            }
        } }
        if (drawerFirst) {
            compose.runOnIdle { drawerFocus.requestFocus() }
            compose.onNodeWithTag("test-drawer").assertIsFocused()
                .performKeyInput { keyDown(Key.DirectionRight) }
            compose.onNodeWithTag("home-recent-0").assertIsFocused()
                .performKeyInput { keyUp(Key.DirectionRight) }
        } else {
            compose.onNodeWithTag("home-recent-0").assertIsFocused()
            compose.runOnIdle { enabled = false }
            compose.runOnIdle { enabled = true }
            compose.onNodeWithTag("home-recent-0").assertIsFocused()
        }
        compose.runOnIdle {
            input = input.copy(dvrEntries = listOf(DvrEntry.create(DvrEntryId(7), channelId = channel.id,
                title = "Running recording", state = DvrEntryState.RECORDING,
                start = Instant.fromEpochSeconds(now - 300), stop = Instant.fromEpochSeconds(now + 900))))
        }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
    }

    private fun earlierOnNowItem(viewerMoved: Boolean) {
        val channels = (1L..14L).map { Channel.create(ChannelId(it), name = "Channel $it", number = it) }
        val events = channels.associate { it.id to EpgEvent.create(EventId(it.id.value), it.id,
            Instant.fromEpochSeconds(now - 600), Instant.fromEpochSeconds(now + 600),
            title = "Programme ${it.id.value}") }
        var input by mutableStateOf(homeInput(channels, now, currentEvents = events.filterKeys { it.value >= 12 }))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
        if (viewerMoved) {
            compose.onNodeWithTag("home-onnow-0").performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithTag("home-onnow-1").assertIsFocused()
        }
        compose.runOnIdle { input = input.copy(currentEvents = events) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag(if (viewerMoved) "home-onnow-12" else "home-onnow-11").assertIsFocused()
    }

    private fun lateRunningRecording(viewerMoved: Boolean) {
        val second = Channel.create(ChannelId(2), name = "Second")
        var input by mutableStateOf(homeInput(listOf(channel, second), now, recentChannelIds = listOf(channel.id, second.id)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        leaveTouchMode()
        if (viewerMoved) {
            compose.onNodeWithTag("home-recent-0").performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithTag("home-recent-1").assertIsFocused()
        }
        val tag = if (viewerMoved) "home-recent-1" else "home-recent-0"
        val top = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value
        compose.runOnIdle {
            input = input.copy(dvrEntries = listOf(DvrEntry.create(DvrEntryId(7), channelId = channel.id,
                title = "Running recording", state = DvrEntryState.RECORDING,
                start = Instant.fromEpochSeconds(now - 300), stop = Instant.fromEpochSeconds(now + 900))))
        }
        compose.mainClock.autoAdvance = false
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag(tag).assertIsFocused()
            assertEquals("Inserted activity must not move the focused card", top,
                compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().top.value, 1f)
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun restoredMotionStartsAtItsDestinationInComposition() {
        var first = true
        var destination: HomeSectionKind? = null
        compose.setContent {
            val motion = rememberHomePageMotion(HomeSectionKind.UPCOMING) { 300f }
            if (first) { destination = motion.to; first = false }
        }
        compose.runOnIdle { assertEquals(HomeSectionKind.UPCOMING, destination) }
    }

    private fun leaveTouchMode() {
        compose.runOnUiThread {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod<Boolean>(
                compose.activity.window.decorView.parent, "ensureTouchModeLocally",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        }
    }

    @Test fun firstSectionsReplaceFocusedEmptyActionWithoutOpeningDrawer() = emptyToSections(null)

    @Test fun firstSectionsDoNotTakeFocusFromTheHeader() = emptyToSections("home-view-button")

    @Test fun firstSectionsDoNotTakeFocusFromTheRail() = emptyToSections("test-rail")

    private fun emptyToSections(viewerTarget: String?) {
        leaveTouchMode()
        var sections by mutableStateOf(emptyList<HomeSection>())
        val empty = androidx.compose.ui.focus.FocusRequester()
        val rail = androidx.compose.ui.focus.FocusRequester()
        val header = androidx.compose.ui.focus.FocusRequester()
        lateinit var drawer: androidx.tv.material3.DrawerState
        compose.setContent { TVHeadendPlayerTheme {
            drawer = androidx.tv.material3.rememberDrawerState(androidx.tv.material3.DrawerValue.Closed)
            CompositionLocalProvider(LocalBrowseDrawerState provides drawer, LocalBrowseNavigationFocus provides rail) {
                androidx.compose.foundation.layout.Box {
                    HomeContent(sections, PaddingValues(), homeInitialFocus(sections), {}, emptyFocus = empty,
                        viewRequester = header,
                        emptyContent = {
                            androidx.tv.material3.Button({}, modifier = androidx.compose.ui.Modifier
                                .focusRequester(empty).testTag("empty-action")) { androidx.tv.material3.Text("Browse channels") }
                        })
                    androidx.tv.material3.Button({}, modifier = androidx.compose.ui.Modifier.focusRequester(rail)
                        .onFocusChanged { if (it.isFocused) drawer.setValue(androidx.tv.material3.DrawerValue.Open) }
                        .testTag("test-rail")) { androidx.tv.material3.Text("Home") }
                }
            }
        } }
        compose.onNodeWithTag("empty-action").assertIsFocused()
        if (viewerTarget != null) compose.runOnIdle {
            (if (viewerTarget == "test-rail") rail else header).requestFocus()
        }
        if (viewerTarget != null) compose.onNodeWithTag(viewerTarget).assertIsFocused()
        compose.runOnIdle { sections = listOf(HomeSection.OnNow(listOf(OnNowItem(channel,
            EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
                Instant.fromEpochSeconds(now + 600), title = "Programme"))))) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag(viewerTarget ?: "home-onnow-0").assertIsFocused()
        compose.runOnIdle { assertEquals(if (viewerTarget == "test-rail") androidx.tv.material3.DrawerValue.Open
            else androidx.tv.material3.DrawerValue.Closed, drawer.currentValue) }
    }

    private fun onNowSections() = listOf(HomeSection.OnNow(listOf(OnNowItem(channel,
        EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "Programme")))))

    @Test fun drawerPreviewMountsThroughThePartialRowAndResumesWithTheLatestShelves() {
        leaveTouchMode()
        val rail = FocusRequester()
        var recent by mutableStateOf(HomeSection.RecentChannels(listOf(RecentChannelItem(channel))))
        var height by mutableStateOf(380.dp)
        var loaded by mutableStateOf(true)
        val sport = GenreItem(ProgrammeCategory.SPORT)
        var genres by mutableStateOf(HomeSection.Genres(listOf(GenreItem(ProgrammeCategory.ALL))))
        compose.setContent { TVHeadendPlayerTheme {
            val drawer = androidx.tv.material3.rememberDrawerState(androidx.tv.material3.DrawerValue.Open)
            CompositionLocalProvider(LocalBrowseDrawerState provides drawer, LocalBrowseNavigationFocus provides rail) {
                Box(Modifier.height(height)) {
                    val sections = if (loaded) listOf(recent) + onNowSections() + genres else listOf(recent)
                    HomeContent(sections, PaddingValues(start = 160.dp), homeInitialFocus(sections), {},
                        focusEnabled = drawer.currentValue == androidx.tv.material3.DrawerValue.Closed)
                    androidx.tv.material3.Button({}, modifier = Modifier.align(Alignment.CenterStart)
                        .focusRequester(rail).testTag("test-rail").onFocusChanged {
                            if (it.isFocused) drawer.setValue(androidx.tv.material3.DrawerValue.Open)
                        }.onPreviewKeyEvent {
                            if (it.key == Key.DirectionRight) drawer.setValue(androidx.tv.material3.DrawerValue.Closed)
                            false
                        }) { androidx.tv.material3.Text("Home") }
                }
            }
        } }
        compose.runOnIdle { rail.requestFocus() }
        compose.onNodeWithTag("home-onnow-0").assertIsDisplayed()
        val deferred = compose.onNodeWithTag("home-section-GENRES")
        deferred.assertDoesNotExist()
        compose.runOnIdle { height = 540.dp }
        deferred.assertExists()
        compose.runOnIdle { loaded = false }
        deferred.assertDoesNotExist()
        compose.runOnIdle { height = 380.dp }
        compose.runOnIdle {
            recent = HomeSection.RecentChannels(recent.items + RecentChannelItem(Channel.create(ChannelId(2), name = "Two")))
            loaded = true
        }
        compose.onNodeWithTag("home-onnow-0").assertIsDisplayed()
        deferred.assertDoesNotExist()
        compose.runOnIdle { genres = HomeSection.Genres(genres.items + sport) }
        deferred.assertDoesNotExist()
        compose.onNodeWithTag("test-rail").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        deferred.assertDoesNotExist()
        compose.runOnIdle { height = 540.dp }
        deferred.assertExists()
        compose.runOnIdle { height = 380.dp }
        deferred.assertDoesNotExist()
        compose.pressKey(Key.DirectionDown)
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
        deferred.assertExists()
        compose.pressKey(Key.DirectionDown)
        compose.onNodeWithTag("home-genre-0").assertIsFocused()
        compose.onNodeWithTag("home-genre-1").assertIsDisplayed()
        compose.pressKey(Key.DirectionRight)
        repeat(2) { compose.pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        compose.pressKey(Key.DirectionLeft)
        compose.onNodeWithTag("test-rail").assertIsFocused()
        compose.pressKey(Key.DirectionRight)
        repeat(2) { compose.pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("home-genre-1").assertIsFocused()
    }

    @Test fun restoredDrawerPreviewHoldsItsRowWhenShelvesArriveAboveAndBelow() {
        val recent = HomeSection.RecentChannels(listOf(RecentChannelItem(channel)))
        val genres = HomeSection.Genres(listOf(GenreItem(ProgrammeCategory.ALL)))
        val upcoming = HomeSection.Upcoming(listOf(UpcomingItem(DvrEntry.create(DvrEntryId(1),
            title = "Scheduled", state = DvrEntryState.SCHEDULED, start = Instant.fromEpochSeconds(now + 600)))))
        var sections by mutableStateOf(listOf<HomeSection>(recent, genres))
        compose.mainClock.autoAdvance = false
        compose.setContent { TVHeadendPlayerTheme {
            val drawer = androidx.tv.material3.rememberDrawerState(androidx.tv.material3.DrawerValue.Open)
            CompositionLocalProvider(LocalBrowseDrawerState provides drawer) {
                Box(Modifier.height(270.dp)) {
                    HomeContent(sections, PaddingValues(), homeInitialFocus(listOf(genres)), {}, focusEnabled = false)
                }
            }
        } }
        compose.settleFrames(5, 16)
        val row = compose.onNodeWithTag("home-genre-0").assertIsDisplayed()
        val before = row.getUnclippedBoundsInRoot()
        compose.runOnIdle { sections = listOf(recent) + onNowSections() + genres + upcoming }
        compose.settleFrames(8, 16)
        repeat(6) {
            compose.settleFrames(1, 16)
            assertEquals(before, row.getUnclippedBoundsInRoot())
            compose.onNodeWithTag("home-section-UPCOMING").assertDoesNotExist()
        }
    }

    @Test fun updateHintKeepsInitialFocusAndDirectionalPaths() = updateHintPaths(false)

    @Test fun updateHintMirrorsDirectionalPathsInRtl() = updateHintPaths(true)

    private fun updateHintPaths(rtl: Boolean) {
        leaveTouchMode()
        var shown by mutableStateOf(true)
        val firstRail = FocusRequester()
        val nextRail = FocusRequester()
        var rail by mutableStateOf<FocusRequester?>(firstRail)
        val sections = onNowSections()
        val leading = if (rtl) Key.DirectionRight else Key.DirectionLeft
        val trailing = if (rtl) Key.DirectionLeft else Key.DirectionRight
        compose.setContent { TVHeadendPlayerTheme {
            CompositionLocalProvider(LocalBrowseNavigationFocus provides rail,
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Box {
                    HomeContent(sections, PaddingValues(start = 160.dp), homeInitialFocus(sections), {},
                        updateHintShown = shown)
                    // Only this button is geometrically ahead of the leading edge.
                    androidx.tv.material3.Button({}, modifier = Modifier.align(Alignment.CenterStart)
                        .fillMaxHeight().testTag("fallback")) { androidx.tv.material3.Text("Fallback") }
                    Column(Modifier.align(Alignment.CenterEnd)) {
                        androidx.tv.material3.Button({}, modifier = Modifier.focusRequester(firstRail)
                            .testTag("test-rail")) { androidx.tv.material3.Text("Home") }
                        androidx.tv.material3.Button({}, modifier = Modifier.focusRequester(nextRail)
                            .testTag("next-rail")) { androidx.tv.material3.Text("Guide") }
                    }
                }
            }
        } }
        fun press(tag: String, key: Key) = compose.onNodeWithTag(tag).assertIsFocused().performKeyInput { pressKey(key) }
        press("home-onnow-0", Key.DirectionUp)
        press("home-tags-button", leading)
        press("home-update-hint", Key.DirectionUp)
        press("home-update-hint", trailing)
        press("home-tags-button", leading)
        press("home-update-hint", Key.DirectionDown)
        press("home-onnow-0", Key.DirectionUp)
        press("home-tags-button", leading)
        press("home-update-hint", leading)
        compose.onNodeWithTag("test-rail").assertIsFocused()
        compose.runOnIdle {
            shown = false
            rail = nextRail
        }
        compose.onNodeWithTag("home-update-hint").assertDoesNotExist()
        fun assertLeadingExitLandsOn(target: String) {
            for (source in listOf("home-onnow-0", "home-tags-button")) {
                compose.onNodeWithTag(source).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
                press(source, leading)
                compose.onNodeWithTag(target).assertIsFocused()
            }
        }
        assertLeadingExitLandsOn("next-rail")
        compose.runOnIdle { rail = null }
        assertLeadingExitLandsOn("fallback")
    }

    @Test fun openingUpdateHintMarksSeenAndBackRestoresTags() {
        leaveTouchMode()
        var shown by mutableStateOf(true)
        var opened = 0
        compose.setContent { TVHeadendPlayerTheme {
            HomeContent(onNowSections(), PaddingValues(), homeInitialFocus(onNowSections()), {},
                updateHintShown = shown, onWhatsNewOpened = { opened++ })
        } }
        compose.onNodeWithTag("home-onnow-0").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-tags-button").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("home-update-hint").assertIsFocused()
            .assertContentDescriptionEquals("What's new, What's new in ${at.bernhardberger.tvhplayer.BuildConfig.VERSION_NAME}")
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("player-info-reading").assertIsDisplayed()
        // DataStore emits the seen version after the reader has opened, not in its click callback.
        compose.runOnIdle { assertEquals(1, opened); shown = false }
        compose.onNodeWithTag("home-update-hint").assertDoesNotExist()
        compose.onNodeWithTag("player-info-reading").performKeyInput { pressKey(Key.Back) }
        compose.onNodeWithTag("player-info-reading").assertDoesNotExist()
        compose.onNodeWithTag("home-update-hint").assertDoesNotExist()
        compose.onNodeWithTag("home-tags-button").assertIsFocused()
    }

    @Test fun focusedUpdateHintExpiryRestoresTags() {
        leaveTouchMode()
        var shown by mutableStateOf(true)
        compose.setContent { TVHeadendPlayerTheme {
            HomeContent(onNowSections(), PaddingValues(), homeInitialFocus(onNowSections()), {}, updateHintShown = shown)
        } }
        compose.onNodeWithTag("home-onnow-0").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-tags-button").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("home-update-hint").assertIsFocused()
        compose.runOnIdle { shown = false }
        compose.onNodeWithTag("home-update-hint").assertDoesNotExist()
        compose.onNodeWithTag("home-tags-button").assertIsFocused()
    }

    @Test fun aHandOffThatNeverLandsCannotBePressedAndMovesFocusToTheHeader() {
        leaveTouchMode()
        var sections by mutableStateOf(emptyList<HomeSection>())
        var pressed = 0
        val empty = androidx.compose.ui.focus.FocusRequester()
        compose.setContent { TVHeadendPlayerTheme {
            // A section that is not on the page can never take the entry focus.
            HomeContent(sections, PaddingValues(),
                HomeFocusKey(HomeSectionKind.UPCOMING, "missing", 0).takeIf { sections.isNotEmpty() }, {}, emptyFocus = empty,
                emptyContent = {
                    androidx.tv.material3.Button({ pressed++ }, modifier = androidx.compose.ui.Modifier
                        .focusRequester(empty).testTag("empty-action")) { androidx.tv.material3.Text("Browse channels") }
                })
        } }
        compose.onNodeWithTag("empty-action").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals("The visible action must work", 1, pressed) }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { sections = onNowSections() }
        repeat(5) { compose.waitForIdle(); compose.mainClock.advanceTimeByFrame() }
        // Hidden: gone from the semantics tree, still holding focus.
        compose.onNodeWithTag("empty-action").assertDoesNotExist()
        compose.onAllNodes(isFocused()).assertCountEquals(0)
        compose.onRoot().performKeyInput { keyDown(Key.Enter) }
        repeat(3) { compose.waitForIdle(); compose.mainClock.advanceTimeByFrame() }
        compose.onRoot().performKeyInput { keyUp(Key.Enter) }
        repeat(3) { compose.waitForIdle(); compose.mainClock.advanceTimeByFrame() }
        compose.runOnIdle { assertEquals("The hidden action must not", 1, pressed) }
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(2_000)
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.onNodeWithTag("empty-action").assertDoesNotExist()
    }

    @Test fun firstSectionsReplacingAFocusedErrorDoNotOpenTheDrawer() {
        leaveTouchMode()
        var input by mutableStateOf(homeInput(emptyList(), now))
        val rail = androidx.compose.ui.focus.FocusRequester()
        lateinit var drawer: androidx.tv.material3.DrawerState
        compose.setContent { TVHeadendPlayerTheme {
            drawer = androidx.tv.material3.rememberDrawerState(androidx.tv.material3.DrawerValue.Closed)
            CompositionLocalProvider(LocalBrowseDrawerState provides drawer, LocalBrowseNavigationFocus provides rail) {
                androidx.compose.foundation.layout.Box {
                    homeScreen(input, catalogCurrent = true)
                    androidx.tv.material3.Button({}, modifier = androidx.compose.ui.Modifier.focusRequester(rail)
                        .onFocusChanged { if (it.isFocused) drawer.setValue(androidx.tv.material3.DrawerValue.Open) }
                        .testTag("test-rail")) { androidx.tv.material3.Text("Home") }
                }
            }
        } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("test-rail").assertIsNotFocused()
        compose.onAllNodes(isFocused()).assertCountEquals(1)
        compose.runOnIdle { input = input.copy(channels = listOf(channel), recentChannelIds = listOf(channel.id)) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        compose.runOnIdle { assertEquals(androidx.tv.material3.DrawerValue.Closed, drawer.currentValue) }
    }

    @Test fun aRecordingReplacingTheRowBelowKeepsTheFocusedRowInPlace() {
        val second = Channel.create(ChannelId(2), name = "Second")
        val scheduled = DvrEntry.create(DvrEntryId(7), channelId = channel.id, title = "Soon",
            state = DvrEntryState.SCHEDULED, start = Instant.fromEpochSeconds(now + 600), stop = Instant.fromEpochSeconds(now + 1800))
        var input by mutableStateOf(homeInput(listOf(channel, second), now, recentChannelIds = listOf(channel.id, second.id), dvrEntries = listOf(scheduled)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        val top = compose.onNodeWithTag("home-recent-0").getUnclippedBoundsInRoot().top.value
        compose.runOnIdle {
            input = input.copy(dvrEntries = listOf(DvrEntry.create(DvrEntryId(7), channelId = channel.id, title = "Soon",
                state = DvrEntryState.RECORDING, start = Instant.fromEpochSeconds(now - 300), stop = Instant.fromEpochSeconds(now + 900))))
        }
        compose.mainClock.autoAdvance = false
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("home-recent-0").assertIsFocused()
            assertEquals("The row must hold its place", top,
                compose.onNodeWithTag("home-recent-0").getUnclippedBoundsInRoot().top.value, 1f)
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("home-upcoming-0").assertDoesNotExist()
        compose.onNodeWithTag("home-activity-0").assertExists()
    }

    @Test fun aRowInsertedAfterTheCaptionCollapsedKeepsTheFocusedRowInPlace() {
        val second = Channel.create(ChannelId(2), name = "Second")
        val scheduled = DvrEntry.create(DvrEntryId(7), channelId = channel.id, title = "Soon",
            state = DvrEntryState.SCHEDULED, start = Instant.fromEpochSeconds(now + 600), stop = Instant.fromEpochSeconds(now + 1800))
        var input by mutableStateOf(homeInput(listOf(channel, second), now, recentChannelIds = listOf(channel.id, second.id), dvrEntries = listOf(scheduled)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
        val top = compose.onNodeWithTag("home-upcoming-0").getUnclippedBoundsInRoot().top.value
        compose.runOnIdle {
            input = input.copy(dvrEntries = listOf(scheduled, DvrEntry.create(DvrEntryId(8), channelId = second.id, title = "Running",
                state = DvrEntryState.RECORDING, start = Instant.fromEpochSeconds(now - 300), stop = Instant.fromEpochSeconds(now + 900))))
        }
        compose.mainClock.autoAdvance = false
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
            assertEquals("The row must hold its place", top,
                compose.onNodeWithTag("home-upcoming-0").getUnclippedBoundsInRoot().top.value, 1f)
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("home-activity-0").assertExists()
    }

    @Test fun dataArrivingBeforeEntryLandsStillReachesThePriorityCard() {
        var input by mutableStateOf(homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id)))
        compose.mainClock.autoAdvance = false
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.runOnIdle {
            input = input.copy(dvrEntries = listOf(DvrEntry.create(DvrEntryId(7), channelId = channel.id,
                title = "Running recording", state = DvrEntryState.RECORDING,
                start = Instant.fromEpochSeconds(now - 300), stop = Instant.fromEpochSeconds(now + 900))))
        }
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-activity-0").assertIsFocused()
    }

    private fun recentRowRefresh(removeFocused: Boolean) {
        val channels = (1L..3L).map { Channel.create(ChannelId(it), name = "Channel $it") }
        val recents = mutableStateOf(channels.map { it.id })
        val scheduled = DvrEntry.create(DvrEntryId(1), title = "Upcoming", state = DvrEntryState.SCHEDULED,
            start = Instant.fromEpochSeconds(now + 600), stop = Instant.fromEpochSeconds(now + 1800))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(homeInput(channels, now, recentChannelIds = recents.value, dvrEntries = listOf(scheduled)))
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-recent-1").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
        compose.runOnIdle { recents.value = recents.value.filter { it != ChannelId(if (removeFocused) 2 else 1) } }
        compose.onNodeWithTag("home-upcoming-0").performKeyInput { pressKey(Key.DirectionUp) }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag(if (removeFocused) "home-recent-1" else "home-recent-0").assertIsFocused()
    }

    @Test fun finishedRecordingPlaybackOffersBackToRecordingWithoutABadgeAndShowsViewerProgress() {
        showRecordingPlayback(DvrEntryState.COMPLETED)
        compose.onNodeWithTag("channel-recording-indicator", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Back to recording", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Recording", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("30m left", useUnmergedTree = true).assertExists()
        compose.onAllNodes(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
            androidx.compose.ui.semantics.ProgressBarRangeInfo(0.25f, 0f..1f)), useUnmergedTree = true).assertCountEquals(1)
    }

    @Test fun recordingPlaybackWhileStillRecordingKeepsRecordingIndicator() {
        showRecordingPlayback(DvrEntryState.RECORDING)
        compose.onNodeWithTag("channel-recording-indicator", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithTag("recording-badge", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithTag("channel-playing-indicator", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Back to recording", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Recording", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("30m left", useUnmergedTree = true).assertExists()
    }

    private fun showRecordingPlayback(state: DvrEntryState) {
        val entry = DvrEntry.create(DvrEntryId(1), channelId = channel.id, title = "Recorded programme",
            state = state, start = Instant.fromEpochSeconds(now - 2400), stop = Instant.fromEpochSeconds(now))
        val position = mutableStateOf<RecordingViewerPosition?>(RecordingViewerPosition(entry.id, 600_000, 2_400_000))
        compose.setContent { TVHeadendPlayerTheme {
            CompositionLocalProvider(LocalWatchingTarget provides AppPlaybackTarget.Recording(entry.id),
                LocalWatchingIndicator provides ChannelPlaybackIndicator.PLAYING, LocalRecordingPosition provides position) {
                HomeActivityCard(channel, null, entry, true, now, androidx.compose.ui.unit.Dp(400f), "Playing recording", {},
                    playingRecording = true)
            }
        } }
    }

    @Test fun recordingOnlyPrePaddingUsesEntryTitleAndStartInsteadOfLiveProgramme() {
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 600),
            Instant.fromEpochSeconds(now + 600), title = "Live programme")
        val entry = DvrEntry.create(DvrEntryId(1), channelId = channel.id, title = "Recorded programme",
            state = DvrEntryState.RECORDING, start = Instant.fromEpochSeconds(now + 300),
            stop = Instant.fromEpochSeconds(now + 3900))
        compose.setContent { TVHeadendPlayerTheme {
            at.bernhardberger.tvhplayer.ui.components.HomeActivityCard(channel, event, entry, false, now,
                androidx.compose.ui.unit.Dp(400f), "Recording", {})
        } }
        compose.onNodeWithText("Recorded programme", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Live programme", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Starts at ${at.bernhardberger.tvhplayer.ui.common.formatHm(now + 300)}",
            useUnmergedTree = true).assertExists()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo),
            useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("Watch", useUnmergedTree = true).assertExists()
    }

    @Test fun playingAndRecordingKeepsTheLiveProgramme() {
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 600),
            Instant.fromEpochSeconds(now + 600), title = "Live programme")
        val entry = DvrEntry.create(DvrEntryId(1), channelId = channel.id, eventId = event.id, title = "Recorded programme",
            state = DvrEntryState.RECORDING_ERROR, start = Instant.fromEpochSeconds(now - 300),
            stop = Instant.fromEpochSeconds(now + 3900))
        val input = homeInput(listOf(channel), now, currentEvents = mapOf(channel.id to event),
            dvrEntries = listOf(entry), playing = HomePlaying.LiveChannel(channel.id))
        val observation = SessionObservation.create(dvrState = DvrRepositoryState.Current(DvrSnapshot.create(listOf(entry))))
        compose.setContent { TVHeadendPlayerTheme {
            CompositionLocalProvider(LocalWatchingChannel provides channel.id,
                LocalWatchingIndicator provides ChannelPlaybackIndicator.PLAYING) {
                homeScreen(input, observation)
            }
        } }
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val card = hasTestTag("home-activity-0")
        val insideCard = hasAnyAncestor(card)
        compose.onNode(card).assert(
            androidx.compose.ui.test.hasContentDescription(
                context.getString(at.bernhardberger.tvhplayer.presentation.R.string.recording_state_recording_errors), substring = true),
        )
        compose.onNodeWithTag("home-activity-1").assertDoesNotExist()
        compose.onNode(hasTestTag("channel-playing-indicator") and insideCard, useUnmergedTree = true).assertExists()
        compose.onNode(card).assert(
            !androidx.compose.ui.test.hasContentDescription(
                context.getString(at.bernhardberger.tvhplayer.presentation.R.string.player_on_now), substring = true),
        )
        compose.onNode(hasText("Live programme") and insideCard, useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Recorded programme") and insideCard, useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasText("Back to live TV") and insideCard, useUnmergedTree = true).assertExists()
        val halfway = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
            androidx.compose.ui.semantics.ProgressBarRangeInfo(0.5f, 0f..1f))
        compose.onNode(halfway and insideCard, useUnmergedTree = true).assertExists()
    }

    @Test fun activityCardIconFollowsThePlaybackStateAndNeverClaimsPlayingByItself() {
        val indicator = mutableStateOf(ChannelPlaybackIndicator.PAUSED)
        val input = homeInput(listOf(channel), now, playing = HomePlaying.LiveChannel(channel.id))
        compose.setContent { TVHeadendPlayerTheme {
            CompositionLocalProvider(LocalWatchingChannel provides channel.id, LocalWatchingIndicator provides indicator.value) {
                homeScreen(input)
            }
        } }
        val card = hasTestTag("home-activity-0")
        fun marks() = ChannelPlaybackIndicator.entries.filter {
            val marker = hasTestTag("channel-${it.name.lowercase()}-indicator")
            compose.onAllNodes(marker and hasAnyAncestor(card), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        fun assertPlaybackDescription(expected: Int) {
            val description = compose.onNode(card).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                .flatMap { it.split(", ") }
            val playbackLabels = listOf(at.bernhardberger.tvhplayer.presentation.R.string.player_paused,
                at.bernhardberger.tvhplayer.presentation.R.string.loading, at.bernhardberger.tvhplayer.presentation.R.string.home_activity_watching_live)
                .map(context::getString)
            assertEquals(listOf(context.getString(expected)), description.filter { it in playbackLabels })
        }
        assertEquals(listOf(ChannelPlaybackIndicator.PAUSED), marks())
        assertPlaybackDescription(at.bernhardberger.tvhplayer.presentation.R.string.player_paused)
        for (shown in listOf(ChannelPlaybackIndicator.TUNING, ChannelPlaybackIndicator.PLAYING, ChannelPlaybackIndicator.NONE)) {
            compose.runOnIdle { indicator.value = shown }
            compose.waitForIdle()
            assertEquals(if (shown == ChannelPlaybackIndicator.NONE) emptyList() else listOf(shown), marks())
            if (shown == ChannelPlaybackIndicator.TUNING) assertPlaybackDescription(at.bernhardberger.tvhplayer.presentation.R.string.loading)
        }
    }

    @Test fun continueWatchingMarksOnlyRunningRecordings() {
        val episode = "The coast road"
        leaveTouchMode()
        recordingHome(running = true, onWatch = {}, onPlay = {}, alsoFinished = true, subtitle = episode)
        compose.onNodeWithTag("home-shelf-rec-1", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-shelf-rec-2", useUnmergedTree = true).assertDoesNotExist()
        compose.pressKey(Key.DirectionDown)
        val first = compose.onNodeWithTag("home-shelf-0").assertIsFocused()
        val second = compose.onNodeWithTag("home-shelf-1")
        compose.onNodeWithText(episode, useUnmergedTree = true).assertIsDisplayed()
        val firstCaption = first.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first().split(", ", limit = 3)
        val secondCaption = second.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        assertEquals(listOf("Test recording", episode), firstCaption.take(2))
        assertFalse(secondCaption.startsWith("Finished recording, Finished recording"))
        compose.onAllNodesWithText("Finished recording", useUnmergedTree = true).assertCountEquals(1)
        val nextLine = compose.onNodeWithText(secondCaption.substringAfter(", "), useUnmergedTree = true)
        assertEquals(compose.onNodeWithText(episode, useUnmergedTree = true).getUnclippedBoundsInRoot().top,
            nextLine.getUnclippedBoundsInRoot().top)
        val row = compose.onNodeWithTag("home-section-CONTINUE_WATCHING")
        val height = row.getUnclippedBoundsInRoot().let { it.bottom - it.top }
        repeat(7) { compose.pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-shelf-7").assertIsFocused()
        first.assertDoesNotExist()
        assertEquals(height, row.getUnclippedBoundsInRoot().let { it.bottom - it.top })
    }

    @Test fun groupButtonSelectsSharedScopeAndViewOptionsContainsOnlySections() {
        val memory = mutableStateOf<HomeFocusKey?>(null)
        val input = homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id))
        var selected: ChannelTagId? = null
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input,
                onPlay = { _, _ -> fail("scope selection tuned") },
                groups = listOf(at.bernhardberger.tvhplayer.ui.screens.ChannelsGroup(null, null, listOf(channel)),
                    at.bernhardberger.tvhplayer.ui.screens.ChannelsGroup(ChannelTagId(8), "Favorites", listOf(channel))),
                activeTagId = ChannelTagId(8),
                onSelectTag = { selected = it }, focusMemory = memory)
        } }
        compose.onNodeWithTag("home-loading").assertDoesNotExist()
        compose.onNodeWithTag("home-recent-0").performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionRight); pressKey(Key.Enter) }
        compose.onNodeWithTag("home-view-CURRENT_ACTIVITY").assertIsFocused()
        compose.onNodeWithText("Right now").assertExists()
        compose.onNodeWithTag("home-tag-8").assertDoesNotExist()
        fun closeAndCheck(panel: String, opener: String, key: Key) {
            compose.runOnIdle { memory.value = null }
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag(panel).performKeyInput { pressKey(key) }
            repeat(5) {
                compose.mainClock.advanceTimeByFrame()
                compose.onNodeWithTag(opener).assertIsFocused()
                compose.runOnIdle { assertNull("Closing a panel must not report card focus", memory.value) }
            }
            compose.mainClock.autoAdvance = true
        }
        closeAndCheck("home-view-CURRENT_ACTIVITY", "home-view-button", Key.Back)
        compose.onNodeWithTag("home-view-button").performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.Enter) }
        closeAndCheck("channels-tags-8", "home-tags-button", Key.Back)
        compose.onNodeWithTag("home-tags-button").performKeyInput { pressKey(Key.Enter) }
        closeAndCheck("channels-tags-8", "home-tags-button", Key.Enter)
        compose.runOnIdle { assertEquals(ChannelTagId(8), selected) }
    }

    @OptIn(TvheadendTestingApi::class, at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
    @Test fun entryAndLateUpdatesShowOneSectionChangePerFrameAndRetargetInPlace() {
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "Programme")
        var sections by mutableStateOf(listOf<HomeSection>(
            HomeSection.RecentChannels(listOf(RecentChannelItem(channel))),
            HomeSection.OnNow(listOf(OnNowItem(channel, event))),
            HomeSection.Upcoming(listOf(UpcomingItem(DvrEntry.create(DvrEntryId(1), title = "Scheduled",
                state = DvrEntryState.SCHEDULED, start = Instant.fromEpochSeconds(now + 600),
                stop = Instant.fromEpochSeconds(now + 1200)))))))
        var renderingInput by mutableStateOf<HomeInput?>(null)
        compose.mainClock.autoAdvance = false
        compose.setContent { TVHeadendPlayerTheme {
            HomeContent(sections, PaddingValues(), homeInitialFocus(sections), {}, input = renderingInput,
                emptyContent = { androidx.tv.material3.Text("Empty Home", Modifier.testTag("empty-action")) })
        } }
        compose.onNodeWithTag("home-section-RECENT_CHANNELS").assertExists()
        compose.onNodeWithTag("home-section-ON_NOW").assertDoesNotExist()
        compose.onNodeWithTag("home-section-UPCOMING").assertDoesNotExist()
        // The first clock frame starts the effect; its frame callback invalidates the next composition.
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("home-section-ON_NOW").assertExists()
        compose.onNodeWithTag("home-section-UPCOMING").assertDoesNotExist()
        compose.onNodeWithTag("home-recent-0").performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("home-section-UPCOMING").assertExists()
        compose.mainClock.advanceTimeBy(600)
        compose.onAllNodes(isFocused() and hasAnyAncestor(hasTestTag("home-section-RECENT_CHANNELS") or
            hasTestTag("home-section-ON_NOW") or hasTestTag("home-section-UPCOMING"))).assertCountEquals(1)
        repeat(2) { compose.pressKey(Key.DirectionUp) }
        val recent = compose.onNodeWithTag("home-recent-0").assertIsFocused()
        val onNow = compose.onNodeWithTag("home-section-ON_NOW")
        val genres = compose.onNodeWithTag("home-section-GENRES")
        val upcoming = compose.onNodeWithTag("home-section-UPCOMING")
        val second = Channel.create(ChannelId(2), name = "Another channel")
        val newRecent = HomeSection.RecentChannels(listOf(RecentChannelItem(channel), RecentChannelItem(second)))
        val oldGenres = HomeSection.Genres(listOf(GenreItem(ProgrammeCategory.ALL)))
        val newGenres = HomeSection.Genres(listOf(GenreItem(ProgrammeCategory.ALL), GenreItem(ProgrammeCategory.SPORT)))
        val sport = compose.onNodeWithTag("home-genre-1")
        val addedRecent = compose.onNodeWithTag("home-recent-1")
        val oldUpcoming = sections.last()
        fun advanceTo(condition: () -> Boolean) {
            repeat(3) {
                compose.settleFrames(1, 16)
                if (condition()) return
            }
            fail("Home did not reach the expected state within three frames")
        }
        fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        fun assertRetargetedShelves() {
            compose.onAllNodes(SemanticsMatcher("Home shelf") {
                SemanticsProperties.TestTag in it.config &&
                    it.config[SemanticsProperties.TestTag].startsWith("home-section-")
            }).assertCountEquals(3)
            addedRecent.assertExists()
            genres.assertExists()
            sport.assertExists()
            upcoming.assertExists()
            recent.assertIsFocused()
        }
        compose.runOnIdle { sections = listOf(newRecent, oldGenres) }
        advanceTo { exists("home-recent-1") }
        recent.assertIsFocused()
        onNow.assertExists()
        genres.assertDoesNotExist()
        upcoming.assertExists()

        // Retarget both work still queued: Genres gets the new item and Upcoming stays mounted.
        compose.runOnIdle { sections = listOf(newRecent, newGenres, oldUpcoming) }
        advanceTo { !exists("home-section-ON_NOW") }
        genres.assertDoesNotExist()
        upcoming.assertExists()
        advanceTo { exists("home-genre-1") }
        assertRetargetedShelves()
        compose.settleFrames(1, 16)
        assertRetargetedShelves()

        val start = Instant.fromEpochSeconds(now - 1800)
        val stop = Instant.fromEpochSeconds(now)
        fun recording(title: String) = DvrEntry.create(
            DvrEntryId(2), channelId = channel.id, title = title, state = DvrEntryState.COMPLETED,
            start = start, stop = stop, playPosition = 120.seconds,
            files = listOf(TvheadendTestResultFactory.recordingFile(serverPath = "recording.ts", start = start, stop = stop)),
        )
        val previous = recording("First recording")
        val updated = recording("Updated recording")

        // A one-row Home must not mount its recovery UI while replacing that last row.
        compose.runOnIdle {
            val playing = HomePlaying.LiveChannel(channel.id)
            renderingInput = homeInput(listOf(channel), now, playing = playing)
            sections = listOf(HomeSection.CurrentActivity(listOf(CurrentActivityItem(playing, null))))
        }
        compose.settleFrames(5, 16)
        val activity = compose.onNodeWithTag("home-section-CURRENT_ACTIVITY").assertExists()
        val empty = compose.onNodeWithTag("empty-action")
        empty.assertDoesNotExist()
        compose.runOnIdle { sections = listOf(HomeSection.RecentlyRecorded(listOf(RecordingItem(updated)))) }
        advanceTo {
            empty.assertDoesNotExist()
            !exists("home-section-CURRENT_ACTIVITY")
        }
        activity.assertDoesNotExist()
        compose.onNodeWithTag("home-section-RECENTLY_RECORDED").assertExists()

        fun sample(entry: DvrEntry): HomeInput {
            val recordingObservation = SessionObservation.create(
                sessionState = SessionState.Ready(ServerCapabilities.create(
                    streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED,
                )),
                dvrState = DvrRepositoryState.Current(DvrSnapshot.create(listOf(entry))),
                recordingProgressCapability = RecordingProgressCapability.SUPPORTED,
            )
            return homeInput(listOf(channel), now, dvrEntries = listOf(entry),
                admission = { if (it == entry) recordingObservation.recordingPlaybackAdmission(it) else null })
        }
        fun watching(entry: DvrEntry) = HomeSection.ContinueWatching(listOf(RecordingItem(entry)))
        compose.runOnIdle {
            renderingInput = sample(previous)
            sections = listOf(newRecent, watching(previous))
        }
        compose.settleFrames(5, 16)
        val shelf = compose.onNodeWithTag("home-shelf-0")
        val caption = shelf.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(caption, caption.contains("left"))
        compose.runOnIdle {
            renderingInput = sample(updated)
            sections = listOf(newRecent, newGenres, watching(updated))
        }
        advanceTo { exists("home-genre-1") }
        shelf.assert(hasContentDescription(caption))
        compose.settleFrames(1, 16)
        shelf.assert(hasContentDescription("Updated recording", substring = true))

    }

    @Test fun upcomingDayLabelRollsOverOnTheFirstFrameAfterANewClockSample() {
        val midnight = java.time.LocalDate.of(2027, 2, 8).atStartOfDay(java.time.ZoneId.systemDefault())
        val entry = DvrEntry.create(DvrEntryId(1), title = "Scheduled", state = DvrEntryState.SCHEDULED,
            start = Instant.fromEpochSeconds(midnight.plusHours(1).toEpochSecond()))
        val resources = compose.activity.resources
        val today = resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.today)
        val tomorrow = resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.tomorrow)
        var sample by mutableLongStateOf(midnight.toEpochSecond() - 1)
        compose.mainClock.autoAdvance = false
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(homeInput(listOf(channel), sample, dvrEntries = listOf(entry)))
        } }
        val card = compose.onNodeWithTag("home-upcoming-0")
        card.assertIsDisplayed().assert(hasText(tomorrow, substring = true))
        compose.runOnIdle { sample = midnight.toEpochSecond() }
        card.assert(hasText(tomorrow, substring = true))
        compose.mainClock.advanceTimeByFrame()
        card.assert(hasText(today, substring = true))
    }

    @Test fun restoredShortLastRowHasNoEntryClampJump() {
        leaveTouchMode()
        val episode = "The long climb"
        val blankSubtitle = " "
        val sections = listOf<HomeSection>(HomeSection.RecentChannels(listOf(RecentChannelItem(channel))),
            HomeSection.OnNow(listOf(OnNowItem(channel, EpgEvent.create(EventId(1), channel.id,
                Instant.fromEpochSeconds(now - 60), Instant.fromEpochSeconds(now + 600), title = "Programme")))),
            HomeSection.Genres(listOf(GenreItem(ProgrammeCategory.ALL))),
            HomeSection.Upcoming(listOf(
                UpcomingItem(DvrEntry.create(DvrEntryId(1), title = "Scheduled", subtitle = episode,
                    channelName = channel.name, state = DvrEntryState.SCHEDULED,
                    start = Instant.fromEpochSeconds(now + 600), stop = Instant.fromEpochSeconds(now + 1200))),
                UpcomingItem(DvrEntry.create(DvrEntryId(2), title = "Later", subtitle = blankSubtitle,
                    state = DvrEntryState.SCHEDULED, start = Instant.fromEpochSeconds(now + 1500),
                    stop = Instant.fromEpochSeconds(now + 2100))),
            )))
        compose.mainClock.autoAdvance = false
        compose.setContent { TVHeadendPlayerTheme {
            HomeContent(sections, PaddingValues(), HomeFocusKey(HomeSectionKind.UPCOMING, "recording:1", 0), {})
        } }
        sections.forEach { compose.onNodeWithTag("home-section-${it.kind.name}").assertExists() }
        // First layout/focus frames, before the reveal counter has finished. Do not settle first.
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
        val first = compose.onNodeWithTag("home-section-UPCOMING").getUnclippedBoundsInRoot()
        repeat(40) { frame ->
            compose.mainClock.advanceTimeByFrame()
            assertEquals("Last-row bounds must stay stable after initial layout, frame $frame", first,
                compose.onNodeWithTag("home-section-UPCOMING").getUnclippedBoundsInRoot())
        }
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
        val before = compose.onNodeWithTag("home-upcoming-0").getUnclippedBoundsInRoot()
        repeat(5) {
            compose.onNodeWithTag("home-upcoming-0").performKeyInput { pressKey(Key.DirectionDown) }
            compose.mainClock.advanceTimeByFrame()
        }
        compose.onNodeWithTag("home-upcoming-0").assertIsFocused()
        assertEquals(before, compose.onNodeWithTag("home-upcoming-0").getUnclippedBoundsInRoot())
        compose.onNodeWithText(episode, useUnmergedTree = true).assertIsDisplayed()
        val caption = compose.onNodeWithTag("home-upcoming-0").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].first()
        assertTrue(caption.startsWith("Scheduled, $episode, "))
        assertTrue(caption.endsWith(" • ${channel.name}"))
        compose.onNodeWithText(blankSubtitle, useUnmergedTree = true).assertDoesNotExist()
        val later = compose.onNodeWithTag("home-upcoming-1").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].first()
        assertTrue(later.startsWith("Later, ") && !later.startsWith("Later, $blankSubtitle, "))
    }

    @Test fun optionsToggleAllSectionsAndBackReturnsToHeaderWithoutTuning() {
        var enabled by mutableStateOf(true)
        var input by mutableStateOf(homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, enabled = enabled,
                onPlay = { _, _ -> fail("options tuned") },
                onSectionVisibleChange = { section, visible -> input = input.copy(hiddenSections =
                    if (visible) input.hiddenSections - section else input.hiddenSections + section) })
        } }
        compose.onNodeWithTag("home-recent-0").performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionRight); pressKey(Key.Enter) }
        compose.onNodeWithTag("home-view-CURRENT_ACTIVITY").assertIsFocused()
        repeat(HomeSectionKind.entries.size) { index ->
            compose.onNodeWithTag("home-view-${HomeSectionKind.entries[index].name}")
                .performKeyInput { pressKey(Key.Enter); if (index < HomeSectionKind.entries.lastIndex) pressKey(Key.DirectionDown) }
        }
        compose.runOnIdle { assertEquals(HomeSectionKind.entries.toSet(), input.hiddenSections) }
        compose.onNodeWithTag("home-view-UPCOMING").performKeyInput { pressKey(Key.Back) }
        compose.onNodeWithTag("home-view-button").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("home-recovery").assertIsFocused()
        compose.runOnIdle { enabled = false }
        compose.runOnIdle { enabled = true }
        compose.onNodeWithTag("home-recovery").assertIsFocused()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common"])
    fun rapidOptionsChangesSurviveDelayedStoreWritesWithoutRenderedPreferencesCatchingUp() {
        val dispatcher = kotlinx.coroutines.test.StandardTestDispatcher()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        var writesStarted = 0
        val store = at.bernhardberger.tvhplayer.settings.UiSettingsStore(
            InMemoryPreferencesDataStore(testUserPreferences(), beforeUpdate = { writesStarted++; release.await() }))
        assertTrue(android.os.SystemClock.setCurrentTimeMillis(now * 1000))
        val event = homeProgramme(1, now - 60, now + 60, "On now")
        val session = FakeTvheadendSession(homeObservation(listOf(event)))
        var hold = false
        val held = ArrayDeque<Runnable>()
        val preparation = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                if (hold) held.addLast(block) else dispatcher.dispatch(context, block)
            }
        }
        setContentWithPreparedHome(session, preparation, settings = store)
        val shelf = compose.onNodeWithTag("home-onnow-0")
        compose.awaitScheduledWork(dispatcher) { compose.onAllNodesWithTag("home-onnow-0").fetchSemanticsNodes().isNotEmpty() }
        shelf.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionRight); pressKey(Key.Enter) }
        compose.onNodeWithTag("home-view-CURRENT_ACTIVITY").assertIsFocused()
            .performKeyInput { pressKey(Key.Enter); pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("home-view-RECENT_CHANNELS").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.awaitScheduledWork(dispatcher) { writesStarted == 1 }
        compose.runOnIdle {
            assertTrue(kotlinx.coroutines.runBlocking { store.settings.first().hiddenHomeSections.isEmpty() })
            release.complete(Unit)
        }
        compose.awaitScheduledWork(dispatcher) {
            kotlinx.coroutines.runBlocking { store.settings.first().hiddenHomeSections.size == 2 }
        }
        compose.runOnIdle {
            assertEquals(setOf(HomeSectionKind.CURRENT_ACTIVITY, HomeSectionKind.RECENT_CHANNELS),
                kotlinx.coroutines.runBlocking { store.settings.first().hiddenHomeSections })
        }
        compose.onNodeWithTag("home-view-RECENT_CHANNELS").performKeyInput { pressKey(Key.Back) }
        fun showShelf(visible: Boolean) = compose.runOnIdle {
            kotlinx.coroutines.runBlocking { store.setHomeSectionVisible(HomeSectionKind.ON_NOW, visible) }
        }
        showShelf(false)
        compose.awaitScheduledWork(dispatcher) { compose.onAllNodesWithTag("home-onnow-0").fetchSemanticsNodes().isEmpty() }

        compose.mainClock.autoAdvance = false
        // Drain a possible duplicate wakeup from the hide before queuing the reversal.
        compose.runOnIdle { dispatcher.scheduler.runCurrent() }
        compose.settleFrames(2, frameMillis = 16)
        compose.runOnIdle { hold = true }
        showShelf(true)
        compose.settleFrames(2, frameMillis = 16)
        showShelf(false)
        compose.settleFrames(2, frameMillis = 16)
        // Release the visible result, but hold its replacement and inspect the intervening frame.
        compose.runOnIdle {
            dispatcher.dispatch(kotlin.coroutines.EmptyCoroutineContext, held.removeFirst())
            dispatcher.scheduler.runCurrent()
        }
        repeat(2) {
            compose.settleFrames(1, frameMillis = 16)
            shelf.assertDoesNotExist()
        }
        compose.runOnIdle {
            hold = false
            while (held.isNotEmpty()) dispatcher.dispatch(kotlin.coroutines.EmptyCoroutineContext, held.removeFirst())
            dispatcher.scheduler.runCurrent()
        }
        compose.settleFrames(2, frameMillis = 16)
        shelf.assertDoesNotExist()
    }

    @Test fun channelsWithoutHistoryRecordingsOrEpgAreNotReportedAsNoChannels() {
        val input = homeInput(listOf(channel), now)
        val observation = SessionObservation.create(
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(emptyList())),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(emptyList())),
        )
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, observation)
        } }
        compose.onNodeWithText("Start watching").assertExists()
        compose.onNodeWithText("Channels you watch and recordings will appear here").assertExists()
        compose.onNodeWithText("Connection settings").assertDoesNotExist()
        compose.onNodeWithText("Browse channels").assertIsFocused()
        compose.onNodeWithTag("home-view-button").assertExists()
    }

    private fun channelsAwaitingRows(input: () -> HomeInput, observation: () -> SessionObservation) {
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input(), observation())
        } }
    }

    @Test fun savedChannelsWaitingForTheGuideShowLoadingThenItsRowsWithoutAnEmptyHome() {
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "Programme")
        val catalog = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel)))
        var restored by mutableStateOf(false)
        channelsAwaitingRows(
            input = { homeInput(listOf(channel), now, currentEvents = if (restored) mapOf(channel.id to event) else emptyMap()) },
            observation = { SessionObservation.create(channelState = catalog,
                epgState = if (restored) EpgRepositoryState.Current(EpgSnapshot.create(listOf(event))) else EpgRepositoryState.Empty,
                dvrState = if (restored) DvrRepositoryState.Current(DvrSnapshot.create(emptyList())) else DvrRepositoryState.Empty) },
        )
        // A usual cold start ends here, without anything to see.
        compose.onNodeWithTag("home-loading").assertDoesNotExist()
        compose.onNodeWithText("Loading…").assertDoesNotExist()
        compose.onNodeWithText("Start watching").assertDoesNotExist()
        compose.onNodeWithTag("home-recovery").assertDoesNotExist()
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.mainClock.advanceTimeBy(1_700)
        compose.onNodeWithTag("home-loading").assertExists()
        compose.onNodeWithText("Loading…").assertExists()
        compose.onNodeWithTag("home-recovery").assertDoesNotExist()
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.runOnIdle { restored = true }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("home-loading").assertDoesNotExist()
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
    }

    @Test fun rowsThatNeverArriveEndInTheEmptyHomeInsteadOfLoadingForever() {
        val input = homeInput(listOf(channel), now)
        val observation = SessionObservation.create(channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))))
        channelsAwaitingRows({ input }, { observation })
        compose.mainClock.advanceTimeBy(9_000)
        compose.onNodeWithTag("home-loading").assertExists()
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithTag("home-loading").assertDoesNotExist()
        compose.onNodeWithText("Start watching").assertExists()
        compose.onNodeWithText("Still connecting…").assertDoesNotExist()
        compose.onNodeWithText("Connection settings").assertDoesNotExist()
        compose.onNodeWithText("Browse channels").assertExists()
        compose.onNodeWithTag("home-view-button").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Browse channels").assertIsFocused()
    }

    @Test fun delayedEntryRestoreDoesNotTakeFocusFromAnOpeningDrawer() {
        var enabled by mutableStateOf(false)
        lateinit var drawer: androidx.tv.material3.DrawerState
        val drawerFocus = androidx.compose.ui.focus.FocusRequester()
        val input = homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id))
        compose.setContent {
            drawer = androidx.tv.material3.rememberDrawerState(androidx.tv.material3.DrawerValue.Closed)
            CompositionLocalProvider(at.bernhardberger.tvhplayer.ui.components.LocalBrowseDrawerState provides drawer) {
                TVHeadendPlayerTheme {
                    androidx.compose.foundation.layout.Box {
                        homeScreen(input, enabled = enabled)
                        androidx.tv.material3.Button(onClick = {}, modifier = androidx.compose.ui.Modifier
                            .then(androidx.compose.ui.Modifier.focusRequester(drawerFocus)).testTag("test-drawer")) {
                            androidx.tv.material3.Text("Drawer")
                        }
                    }
                }
            }
        }
        compose.runOnIdle { drawerFocus.requestFocus() }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { enabled = true }
        compose.runOnIdle {
            drawer.setValue(androidx.tv.material3.DrawerValue.Open)
        }
        compose.mainClock.advanceTimeBy(1_200)
        compose.onNodeWithTag("test-drawer").assertIsFocused()
    }

    @Test fun loadingOffersSettingsAfterTenSecondsWithoutTakingHeaderFocus() {
        var current by mutableStateOf(false)
        val input = homeInput(emptyList(), now)
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input.copy(channels = if (current) listOf(channel) else emptyList()), catalogCurrent = current)
        } }
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.mainClock.advanceTimeBy(1_700)
        compose.onNodeWithText("Loading channels…").assertExists()
        compose.onNodeWithTag("home-recovery").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(7_300)
        compose.onNodeWithTag("home-recovery").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithText("Still connecting…").assertExists()
        compose.onNodeWithText("Connection settings").assertExists()
        compose.onNodeWithTag("home-view-button").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("home-recovery").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.runOnIdle { current = true }
        compose.onNodeWithText("Still connecting…").assertDoesNotExist()
        compose.onNodeWithText("Connection settings").assertDoesNotExist()
    }

    @Test fun delayedSettingsTakesFocusOnlyWhenHomeHasNoFocusedControl() {
        lateinit var focus: androidx.compose.ui.focus.FocusManager
        var opened = false
        val input = homeInput(emptyList(), now)
        compose.setContent { TVHeadendPlayerTheme {
            focus = androidx.compose.ui.platform.LocalFocusManager.current
            homeScreen(input, catalogCurrent = false,
                onOpenConnectionSettings = { opened = true })
        } }
        compose.onNodeWithTag("home-view-button").assertIsFocused()
        compose.runOnIdle { focus.clearFocus(force = true) }
        compose.mainClock.advanceTimeBy(10_100)
        compose.onNodeWithTag("home-recovery").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertTrue(opened) }
    }

    @Test fun firstHomeFrameAfterANewSessionWithEqualChannelsDrawsOnNow() {
        val dispatcher = StandardTestDispatcher()
        val now = kotlin.time.Clock.System.now().epochSeconds
        val artId = ArtworkId(1)
        fun observation(title: String) = SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(listOf(EpgEvent.create(EventId(1), channel.id,
                Instant.fromEpochSeconds(now - 60), Instant.fromEpochSeconds(now + 600), title = title, image = artId)))),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create()))
        val session = FakeTvheadendSession(observation("Old programme"))
        val previous = session.captureCurrentSession()
        val releaseScope = CompletableDeferred<Unit>()
        var scopeSubscribed = false
        // The ViewModel subscribes first. Hold only its scope collector, not Home's observation collector.
        val staggeredSession = object : TvheadendSession by session {
            override val observation = object : StateFlow<SessionObservation> by session.observation {
                override suspend fun collect(collector: FlowCollector<SessionObservation>): Nothing {
                    val isScope = !scopeSubscribed
                    scopeSubscribed = true
                    return session.observation.collect(object : FlowCollector<SessionObservation> {
                        override suspend fun emit(value: SessionObservation) {
                            if (isScope && value.currentSession !== previous) releaseScope.await()
                            collector.emit(value)
                        }
                    })
                }
            }
        }
        val preferences = InMemoryPreferencesDataStore()
        val profiles = FakeServerProfileStore()
        val endpoint = compose.activity.packageName
        val nextProfile = kotlinx.coroutines.runBlocking {
            profiles.addAnonymous(endpoint, 1, null, activate = true)
            (profiles.addAnonymous(endpoint, 2, null, activate = false) as ServerProfileWriteResult.Applied).id
        }
        val owner = AppProfileOwner(session, profiles, PlayerSettingsStore(preferences), dispatcher,
            readProfileForEditing = { ServerProfileEditReadResult.Missing })
        val requests = java.util.concurrent.ConcurrentLinkedQueue<at.bernhardberger.tvhplayer.core.AppArtworkSource>()
        images.install(FixtureArt.imageLoader(compose.activity, mapOf(artId to FixtureArt.art("ridge-light"))) {
            requests.add(it)
        })
        val switchEntered = CompletableDeferred<Unit>()
        val switchRequested = CompletableDeferred<Unit>()
        val allowConnect = CompletableDeferred<Unit>()
        setContentWithPreparedHome(staggeredSession, dispatcher, preferences, owner, setup = {
            LaunchedEffect(Unit) { owner.run() }
            LaunchedEffect(Unit) {
                switchRequested.await()
                owner.switchActive(nextProfile, beforeConnect = {
                    switchEntered.complete(Unit)
                    allowConnect.await()
                })
            }
        })
        fun shows(title: String) = compose.onAllNodes(
            hasTestTag("home-onnow-0") and hasContentDescription(title, substring = true),
        ).fetchSemanticsNodes().isNotEmpty()
        compose.awaitScheduledWork(dispatcher) { shows("Old programme") }
        compose.onNodeWithTag("home-header").assertExists()
        compose.onNodeWithTag("home-onnow-0").assertIsDisplayed()
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("Old programme", substring = true))
        assertTrue(requests.any { it.id == artId && it.currentSession === previous })

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { session.replaceGeneration(observation("New programme")) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("Old programme", substring = true))
        val replacement = session.captureCurrentSession()
        assertNotSame(previous, replacement)
        assertFalse(requests.any { it.id == artId && it.currentSession === replacement })

        compose.runOnIdle { releaseScope.complete(Unit) }
        compose.awaitScheduledWork(dispatcher) { shows("New programme") }
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("New programme", substring = true))
        assertTrue(requests.any { it.id == artId && it.currentSession === replacement })

        // Queue a result with the same card and artwork IDs, then revoke the
        // profile before the preparation dispatcher is allowed to complete it.
        val late = observation("Late programme")
        compose.runOnIdle { session.replaceGeneration(late) }
        compose.mainClock.advanceTimeByFrame()
        val retired = session.captureCurrentSession()
        compose.runOnIdle { switchRequested.complete(Unit) }
        assertTrue(switchEntered.isCompleted)
        dispatcher.scheduler.runCurrent()
        compose.awaitScheduledWork(dispatcher) { !shows("New programme") || shows("Late programme") }
        compose.onNodeWithTag("home-onnow-0").assertDoesNotExist()
        assertFalse(requests.any { it.id == artId && it.currentSession === retired })

        val connects = session.calls.count { it == FakeSessionCall.CONNECT }
        compose.runOnIdle { allowConnect.complete(Unit) }
        compose.awaitScheduledWork(dispatcher) { session.calls.count { it == FakeSessionCall.CONNECT } > connects }
        compose.runOnIdle { session.replaceGeneration(observation("Next profile programme")) }
        val next = session.captureCurrentSession()
        compose.awaitScheduledWork(dispatcher) {
            shows("Next profile programme") && requests.any { it.id == artId && it.currentSession === next }
        }
        assertEquals(nextProfile, owner.liveProfile.value)
        assertFalse(requests.any { it.id == artId && it.currentSession === retired })
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common"])
    fun pendingHomeDrawSurvivesEquivalentObservationReplacement() {
        val dispatcher = StandardTestDispatcher()
        assertTrue(android.os.SystemClock.setCurrentTimeMillis(now * 1000))
        val event = homeProgramme(1, now - 60, now + 60, "Latest programme")
        val initial = homeObservation(listOf(event))
        val session = FakeTvheadendSession(initial)
        val alternate = Channel.create(ChannelId(2), name = "Interim channel")
        val interim = homeObservation(emptyList(), channelForCatalog = alternate)
        val staggeredSession = object : TvheadendSession by session {
            override val observation = object : StateFlow<SessionObservation> by session.observation {
                override suspend fun collect(collector: FlowCollector<SessionObservation>): Nothing {
                    val alreadySubscribed = session.observation.value.channelState != interim.channelState
                    return session.observation.collect(object : FlowCollector<SessionObservation> {
                        override suspend fun emit(value: SessionObservation) {
                            // Existing collectors can conflate away B; raw .value still sees it.
                            if (!alreadySubscribed || value.channelState != interim.channelState) collector.emit(value)
                        }
                    })
                }
            }
        }
        var drawn = false
        compose.mainClock.autoAdvance = false
        setContentWithPreparedHome(staggeredSession, dispatcher) { drawn = true }
        compose.settleFrames(3, frameMillis = 16)
        val captured = session.observation.value
        compose.runOnIdle { session.publish(interim) }
        dispatcher.scheduler.runCurrent()
        compose.settleFrames(2, frameMillis = 16)
        assertFalse(drawn)
        compose.runOnIdle {
            session.publish(homeObservation(listOf(event)))
            assertEquals(captured, session.observation.value)
            assertNotSame(captured, session.observation.value)
        }
        compose.awaitScheduledWork(dispatcher) { drawn }
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("Latest programme", substring = true))
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common"])
    fun heldHomeFrameKeepsItsProgrammeAndSuccessorAtTheClockBoundary() {
        val dispatcher = StandardTestDispatcher()
        assertTrue(android.os.SystemClock.setCurrentTimeMillis(now * 1000))
        val sample = now
        val boundary = sample + 60
        val session = FakeTvheadendSession(homeObservation(listOf(
            homeProgramme(1, sample - 60, boundary, "First programme"),
            homeProgramme(2, boundary, boundary + 60, "Successor programme"),
            homeProgramme(3, boundary + 60, boundary + 120, "Later programme"),
        )))
        var drawn = false
        compose.mainClock.autoAdvance = false
        setContentWithPreparedHome(session, dispatcher) { drawn = true }
        fun shows(title: String) = onNowInfo(title).fetchSemanticsNodes().isNotEmpty()
        compose.awaitScheduledWork(dispatcher) { drawn }
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
        onNowInfo("Successor programme").assertCountEquals(1)
        compose.runOnIdle {
            assertTrue(android.os.SystemClock.setCurrentTimeMillis(boundary * 1000))
        }
        compose.mainClock.advanceTimeBy(5_100)
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("First programme", substring = true))
        assertTrue("The held programme must keep its successor", shows("Successor programme"))
        assertFalse(shows("Later programme"))
        compose.awaitScheduledWork(dispatcher) { shows("Later programme") }
        compose.onNodeWithTag("home-onnow-0").assert(hasContentDescription("Successor programme", substring = true))
    }

    private fun homeProgramme(id: Long, start: Long, stop: Long, title: String) =
        EpgEvent.create(EventId(id), channel.id, Instant.fromEpochSeconds(start), Instant.fromEpochSeconds(stop), title = title)

    private fun homeObservation(events: List<EpgEvent>, channelForCatalog: Channel = channel) = SessionObservation.create(
        sessionState = SessionState.Ready(ServerCapabilities.create(
            streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED,
        )),
        channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channelForCatalog))),
        epgState = EpgRepositoryState.Current(EpgSnapshot.create(events)),
        dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
    )

    private fun setContentWithPreparedHome(
        session: TvheadendSession,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        preferences: InMemoryPreferencesDataStore = InMemoryPreferencesDataStore(),
        owner: AppProfileOwner = AppProfileOwner(session, FakeServerProfileStore(), PlayerSettingsStore(preferences),
            dispatcher, readProfileForEditing = { ServerProfileEditReadResult.Missing }),
        settings: at.bernhardberger.tvhplayer.settings.UiSettingsStore =
            at.bernhardberger.tvhplayer.settings.UiSettingsStore(InMemoryPreferencesDataStore()),
        setup: @Composable () -> Unit = {},
        onDrawn: () -> Unit = {},
    ) {
        val vm = at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel(session,
            at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore(preferences), owner.liveProfile)
        val viewModels = androidx.lifecycle.ViewModelStore().apply { put("channels", vm) }
        val dependencies = org.koin.dsl.koinApplication { modules(module {
            single<TvheadendSession> { session }
            single { owner }
            single { NoticeCenter({ 0L }) { NoticeContext(0, session.observation.value.currentSession?.generationIdentity) } }
            single { settings }
        }) }
        compose.setContentWithBrowsePreparation(dispatcher) { org.koin.compose.KoinIsolatedContext(dependencies) {
            setup()
            DisposableEffect(Unit) { onDispose { viewModels.clear(); dependencies.close() } }
            TVHeadendPlayerTheme { ProvideAppArtwork(session) {
                HomeScreen(null, PaddingValues(), true, vm, null, null,
                    onPlay = { _, _ -> }, onPlayRecording = { _, _ -> }, onReturnToRecording = { _, _ -> false },
                    onShowGuide = { _, _ -> }, onGenre = {}, onRecordings = { _, _ -> },
                    lastPlayedStore = at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore(preferences),
                    onContentDrawn = onDrawn)
            } }
        } }
    }

    @Test fun savedHiddenSectionsNeverRenderOrEnterRootFocusMemoryWhileSettingsLoad() {
        val now = kotlin.time.Clock.System.now().epochSeconds
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val saved = testUserPreferences().toMutablePreferences().apply {
            setUserPreference(androidx.datastore.preferences.core.booleanPreferencesKey("homeSectionCURRENT_ACTIVITY"), false)
        }
        val preferences = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
            override val data = kotlinx.coroutines.flow.flow { release.await(); emit(saved) }
            override suspend fun updateData(transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences) = transform(saved)
        }
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "On now")
        val session = FakeTvheadendSession(SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(listOf(event)))))
        val vm = at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel(session,
            at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore(at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore()), kotlinx.coroutines.flow.MutableStateFlow<at.bernhardberger.tvheadend.sdk.core.ServerProfileId?>(null))
        val viewModels = androidx.lifecycle.ViewModelStore().apply { put("channels", vm) }
        val memory = mutableStateOf<HomeFocusKey?>(null)
        val dependencies = org.koin.dsl.koinApplication { modules(module {
            single<TvheadendSession> { session }
            single { NoticeCenter({ 0L }) { NoticeContext(0, session.observation.value.currentSession?.generationIdentity) } }
            single { at.bernhardberger.tvhplayer.settings.UiSettingsStore(preferences) }
            single { AppProfileOwner(session, FakeServerProfileStore(), PlayerSettingsStore(InMemoryPreferencesDataStore()),
                StandardTestDispatcher(), readProfileForEditing = { ServerProfileEditReadResult.Missing }) }
        }) }
        compose.setContentWithBrowsePreparation { org.koin.compose.KoinIsolatedContext(dependencies) {
            DisposableEffect(Unit) { onDispose { viewModels.clear(); dependencies.close() } }
            TVHeadendPlayerTheme {
                HomeScreen(null, PaddingValues(), true, vm, channel.id, null,
                    onPlay = { _, _ -> }, onPlayRecording = { _, _ -> }, onReturnToRecording = { _, _ -> false },
                    onShowGuide = { _, _ -> }, onGenre = {}, onRecordings = { _, _ -> }, focusMemory = memory,
                    lastPlayedStore = at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore(
                        androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()))
            }
        } }
        compose.onNodeWithTag("home-view-button").assertDoesNotExist()
        compose.onNodeWithTag("home-activity-0").assertDoesNotExist()
        compose.runOnIdle { assertNull(memory.value); release.complete(Unit) }
        compose.mainClock.advanceTimeUntil(1_000) {
            compose.onAllNodes(hasTestTag("home-onnow-0") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("home-activity-0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(HomeSectionKind.ON_NOW, memory.value?.section) }
    }

    @Test fun retryLeftReachesTheRailAndUpReachesViewOptions() {
        val rail = androidx.compose.ui.focus.FocusRequester()
        val input = homeInput(emptyList(), now)
        compose.setContent { TVHeadendPlayerTheme {
            CompositionLocalProvider(at.bernhardberger.tvhplayer.ui.components.LocalBrowseNavigationFocus provides rail) {
                androidx.compose.foundation.layout.Row {
                    androidx.tv.material3.Button(onClick = {}, modifier = androidx.compose.ui.Modifier
                        .focusRequester(rail).testTag("test-rail")) { androidx.tv.material3.Text("Home") }
                    homeScreen(input,
                        connectionUiState = ConnectionUiState.Error(at.bernhardberger.tvhplayer.data.ConnectionFailureKind.UNREACHABLE,
                            SessionRecoveryDisposition.EXPLICIT_RETRY))
                }
            }
        } }
        compose.onNodeWithText("Retry").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-view-button").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Retry").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("test-rail").assertIsFocused()
    }

    @Test fun recordingsOlderThanSevenDaysDoNotClaimTheLibraryIsEmpty() {
        emptyHomeWithHiddenSections(setOf(HomeSectionKind.RECENT_CHANNELS, HomeSectionKind.ON_NOW),
            listOf(DvrEntry.create(DvrEntryId(1), state = DvrEntryState.COMPLETED,
                start = Instant.fromEpochSeconds(now - 8 * 24 * 3600))))
        compose.onNodeWithText("No recordings yet.").assertDoesNotExist()
        compose.onNodeWithText("Channels you watch and recordings will appear here").assertExists()
    }

    @Test fun hiddenExplainingSectionsStillShowTheViewOptionsFallback() {
        emptyHomeWithHiddenSections(HomeSectionKind.entries.toSet())
        compose.onNodeWithText("Sections are hidden. Use View options to show them.").assertExists()
        compose.onNodeWithTag("home-recovery").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithTag("home-view-CURRENT_ACTIVITY").assertIsFocused()
    }

    private fun emptyHomeWithHiddenSections(hidden: Set<HomeSectionKind>, entries: List<DvrEntry> = emptyList()) {
        val input = homeInput(listOf(channel), now, dvrEntries = entries, hiddenSections = hidden)
        val observation = SessionObservation.create(
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, observation)
        } }
    }

    @Test fun staleHomeOwnerRejectsOkAndMenuBeforeRecomposition() {
        var current = true
        val owner = at.bernhardberger.tvhplayer.ui.components.TabOwner { current }
        val input = homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id))
        compose.setContent { CompositionLocalProvider(at.bernhardberger.tvhplayer.ui.components.LocalTabOwner provides owner) {
            TVHeadendPlayerTheme {
                homeScreen(input,
                    onPlay = { _, _ -> fail("stale frame tuned") }, onPlayRecording = { _, _ -> fail("stale frame played") },
                    onShowGuide = { _, _ -> fail("stale frame navigated") },
                    onGenre = { fail("stale frame navigated") }, onRecordings = { _, _ -> fail("stale frame navigated") })
            }
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
        compose.runOnIdle { current = false }
        compose.onNodeWithTag("home-recent-0").performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.Menu) }
        compose.onNodeWithTag("browse-context-menu").assertDoesNotExist()
    }

    @Test fun removingEarlierCardKeepsTheFocusedChannelIdentity() {
        val second = Channel.create(ChannelId(2), name = "Second")
        val third = Channel.create(ChannelId(3), name = "Third")
        var input by mutableStateOf(homeInput(listOf(channel, second, third), now, recentChannelIds = listOf(channel.id, second.id, third.id)))
        val tuned = mutableListOf<ChannelId>()
        val recorded = mutableListOf<ChannelId>()
        fun observation(vararg channels: Channel) = SessionObservation.create(
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels.toList())),
        )
        var latest = observation(channel, second, third)
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, onPlay = { id, _ -> tuned += id },
                onRecordKey = { recorded += it; null }, latestObservation = { latest })
        } }
        compose.onNodeWithTag("home-recent-0").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-recent-1").assertIsFocused()
        compose.runOnIdle { assertTrue(tuned.isEmpty()) }
        compose.runOnIdle { input = input.copy(recentChannelIds = listOf(second.id, third.id)) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(second.id), tuned) }
        compose.runOnIdle { latest = observation(channel, third) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionCenter)
            pressKey(Key.Menu)
            pressKey(Key(android.view.KeyEvent.KEYCODE_MEDIA_RECORD))
        }
        compose.onNodeWithTag("browse-context-menu").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(second.id), tuned)
            assertTrue(recorded.isEmpty())
        }
    }

    @Test fun removingFocusedSectionRestoresTheFirstRemainingCard() {
        var input by mutableStateOf(homeInput(listOf(channel), now, recentChannelIds = listOf(channel.id), playing = HomePlaying.LiveChannel(channel.id)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-activity-0").assertIsFocused()
        compose.runOnIdle { input = input.copy(playing = null) }
        compose.onNodeWithTag("home-recent-0").assertIsFocused()
    }

    @Test fun removingLastVisitedCardDoesNotStealHeaderFocus() {
        val second = Channel.create(ChannelId(2), name = "Second")
        var input by mutableStateOf(homeInput(listOf(channel, second), now, recentChannelIds = listOf(channel.id, second.id)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input)
        } }
        compose.onNodeWithTag("home-recent-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("home-tags-button").assertIsFocused()
        compose.runOnIdle { input = input.copy(recentChannelIds = listOf(second.id)) }
        compose.onNodeWithTag("home-tags-button").assertIsFocused()
    }

    @Test fun outOfScopeContinueWatchingOpensFromOkAndMenu() = continueWatching(true)

    @Test fun outOfScopeActivityRecordingFallsBackFromOkAndOpensMenu() = activityRecordingFallback(false)

    private fun activityRecordingFallback(running: Boolean) {
        recordingHome(running, { fail("must not tune") }, { }, playing = true, outsideScope = !running)
        compose.onNodeWithTag("home-activity-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("recording-resume").assertIsFocused().performKeyInput { pressKey(Key.Back) }
        compose.onNodeWithTag("home-activity-0").assertIsFocused().performKeyInput { pressKey(Key.Menu) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("browse-context-menu").assertIsDisplayed()
    }

    @Test fun missingWarmRecordingFallsBackToItsCurrentEntry() = activityRecordingFallback(true)

    @OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
    @Test fun onNowMenuOpensWithoutTuningAndBackRestoresFocus() {
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "Now")
        recordingHome(running = false, onWatch = { fail("menu tuned") }, onPlay = { fail("menu played") }, event = event)
        compose.onNodeWithTag("home-onnow-0").assertIsFocused().performKeyInput { pressKey(Key.Menu) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("browse-context-menu").assertIsDisplayed()
        compose.runOnIdle { back.onBackPressed() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
    }

    @Test fun warmProgrammeDetailsHideHome() = detailsHideHome(programme = true)

    @Test fun warmRecordingDetailsHideHome() = detailsHideHome(programme = false)

    @After fun resetInspector() { isDebugInspectorInfoEnabled = false }

    private fun detailsHideHome(programme: Boolean) {
        isDebugInspectorInfoEnabled = true
        val event = EpgEvent.create(EventId(1), channel.id, Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 600), title = "Now").takeIf { programme }
        recordingHome(false, { fail("must not tune") }, { fail("must not play") }, event = event,
            warm = true, layering = BrowseContentLayering())
        val card = if (programme) "home-onnow-0" else "home-shelf-0"
        compose.settleFrames(3)
        compose.onNodeWithTag(card).assertIsFocused()
        assertFalse("Home draws before opening details", drawingHidden(card))
        compose.pressKey(Key.Menu, settleFrames = 3)
        compose.onNodeWithTag("browse-context-menu").assertIsDisplayed()
        assertFalse("The context menu itself remains drawn", drawingHidden("browse-context-menu"))
        compose.pressKey(Key.DirectionDown)
        if (!programme) compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionCenter, settleFrames = 3)
        compose.onNodeWithTag("programme-details-page").assertIsDisplayed()
        assertTrue("Home content must not draw behind warm details", drawingHidden(card))
        assertFalse("Details must remain outside Home's faded content", drawingHidden("details-title"))
        compose.runOnIdle { back.onBackPressed() }
        compose.settleFrames(3)
        compose.onNodeWithTag(card).assertIsFocused()
        assertFalse("Back restores Home's drawing", drawingHidden(card))
    }

    /** Inspect the real ancestor drawing layers: displayed semantics alone ignore opacity. */
    @Suppress("UNCHECKED_CAST")
    private fun drawingHidden(tag: String): Boolean = compose.runOnIdle {
        generateSequence(compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo) { it.parentInfo }
            .flatMap { it.getModifierInfo().asSequence() }
            .mapNotNull { it.modifier as? InspectableValue }
            .flatMap { it.inspectableElements }
            .filter { it.name == "block" }
            .map { it.value as GraphicsLayerScope.() -> Unit }
            .any { GraphicsLayerScope().apply(it).alpha <= 0f }
    }

    @Test fun currentLiveOkUsesExistingLiveEntryPath() {
        val tuned = mutableListOf<ChannelId>()
        val observation = SessionObservation.create(channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))))
        val input = homeInput(listOf(channel), now, playing = HomePlaying.LiveChannel(channel.id))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, observation,
                onPlay = { id, _ -> tuned += id }, onPlayRecording = { _, _ -> fail("must not restart") })
        } }
        compose.onNodeWithTag("home-activity-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(channel.id), tuned) }
    }

    @Test fun activeRecordingOkOffersChoiceAndWatchLiveTunes() = activeRecording(false)

    @Test fun outOfScopeRunningRecordingWatchLiveTunesThroughTheRecordingPath() = activeRecording(true)

    private fun activeRecording(outsideScope: Boolean) {
        val tuned = mutableListOf<ChannelId>()
        recordingHome(running = true, onWatch = { if (outsideScope) fail("must not use the scoped channel path") else tuned += it },
            onPlay = { fail("must not start recording") }, outsideScope = outsideScope,
            onWatchRecording = if (outsideScope) { { tuned += it } } else null)
        compose.onNodeWithTag("home-activity-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("recording-resume").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("recording-start-over").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("recording-watch-live").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(channel.id), tuned) }
    }

    @Test fun continueWatchingOkOffersResumeAndBackRestoresCard() = continueWatching(false)

    private fun continueWatching(outsideScope: Boolean) {
        val starts = mutableListOf<RecordingPlaybackStart>()
        recordingHome(running = false, onWatch = { fail("must not tune") }, onPlay = { starts += it }, outsideScope = outsideScope)
        compose.onNodeWithTag("home-shelf-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("recording-resume").assertIsFocused().performKeyInput { pressKey(Key.Back) }
        compose.onNodeWithTag("home-shelf-0").assertIsFocused().performKeyInput { pressKey(Key.Menu) }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("browse-context-menu").assertIsDisplayed()
        compose.runOnIdle { assertTrue(starts.isEmpty()); back.onBackPressed() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("home-shelf-0").assertIsFocused()
        compose.onNodeWithTag("home-shelf-0").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("recording-resume").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(RecordingPlaybackStart.RESUME), starts) }
    }

    @Test fun outOfScopeRunningRecordingMenuWatchesThroughTheRecordingPath() {
        val tuned = mutableListOf<ChannelId>()
        recordingHome(running = true, onWatch = { fail("must not use scoped channel path") },
            onPlay = { fail("must not play recording") }, outsideScope = true, onWatchRecording = { tuned += it })
        compose.onNodeWithTag("home-activity-0").performKeyInput { pressKey(Key.Menu) }
        compose.onNode(hasText("Watch") and hasAnyAncestor(hasTestTag("browse-context-menu"))).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionDown); pressKey(Key.DirectionDown)
        }
        compose.onNodeWithTag("browse-context-action-watch_live").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(channel.id), tuned) }
    }

    @OptIn(TvheadendTestingApi::class, at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
    private fun recordingHome(running: Boolean, onWatch: (ChannelId) -> Unit, onPlay: (RecordingPlaybackStart) -> Unit, playing: Boolean = false, outsideScope: Boolean = false,
        onWatchRecording: ((ChannelId) -> Unit)? = null, scheduled: Boolean = false, event: EpgEvent? = null, alsoFinished: Boolean = false,
        warm: Boolean = false, layering: BrowseContentLayering? = null, subtitle: String? = null) {
        val entry = DvrEntry.create(DvrEntryId(1), channelId = channel.id, title = "Test recording", subtitle = subtitle,
            state = if (scheduled) DvrEntryState.SCHEDULED else if (running) DvrEntryState.RECORDING else DvrEntryState.COMPLETED,
            start = Instant.fromEpochSeconds(if (scheduled) now + 600 else now - 1800), stop = Instant.fromEpochSeconds(if (running || scheduled) now + 1800 else now),
            playPosition = 120.seconds,
            files = listOf(TvheadendTestResultFactory.recordingFile(serverPath = "test.ts",
                start = Instant.fromEpochSeconds(now - 1800), stop = Instant.fromEpochSeconds(now))))
        val entries = listOf(entry) + if (!alsoFinished) emptyList() else List(7) { index ->
            val title = if (index == 0) "Finished recording" else "Finished recording ${index + 1}"
            val start = Instant.fromEpochSeconds(now - 7200 - index * 60)
            val stop = Instant.fromEpochSeconds(now - 3600)
            DvrEntry.create(DvrEntryId(2L + index), channelId = channel.id, title = title, subtitle = title,
                state = DvrEntryState.COMPLETED, start = start, stop = stop, playPosition = 120.seconds,
                files = listOf(TvheadendTestResultFactory.recordingFile(serverPath = "done.ts", start = start, stop = stop)))
        }
        val initialObservation = SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(channel))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(events = listOfNotNull(event))),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(if (event == null) entries else emptyList())),
            recordingProgressCapability = RecordingProgressCapability.SUPPORTED)
        val session = FakeTvheadendSession(initialObservation)
        val observation = session.observation.value
        val notices = NoticeCenter({ 0L }) { NoticeContext(0, observation.currentSession?.generationIdentity) }
        val dependencies = module {
            single<TvheadendSession> { session }; single { notices }
            single { AppProfileOwner(session, FakeServerProfileStore(),
                PlayerSettingsStore(InMemoryPreferencesDataStore()), StandardTestDispatcher(),
                readProfileForEditing = { ServerProfileEditReadResult.Missing }) }
            if (event != null) single {
                at.bernhardberger.tvhplayer.settings.UiSettingsStore(at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore())
            }
        }
        val application = org.koin.dsl.koinApplication { modules(dependencies) }
        val input = homeInput(if (outsideScope) emptyList() else listOf(channel), now,
            currentEvents = if (event == null) emptyMap() else mapOf(channel.id to event), upcomingEvents = listOfNotNull(event),
            dvrEntries = if (event == null) entries else emptyList(), admission = observation::recordingPlaybackAdmission,
            playing = if (playing) HomePlaying.Recording(entry.id) else null)
        compose.setContent { org.koin.compose.KoinIsolatedContext(application) {
            back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            androidx.compose.runtime.DisposableEffect(application) { onDispose { application.close() } }
            TVHeadendPlayerTheme {
            CompositionLocalProvider(LocalWarmPlayback provides warm, LocalBrowseContentLayering provides layering) {
            homeScreen(input, observation,
                onPlay = { id, _ -> onWatch(id) }, onPlayRecording = { _, start -> onPlay(start) },
                onWatchRecordingChannel = { id, _ -> (onWatchRecording ?: onWatch)(id) })
            }
        } } }
    }

    @Test fun currentRecordingOkReturnsToWarmSession() {
        val returns = mutableListOf<DvrEntryId>()
        val input = homeInput(emptyList(), now, playing = HomePlaying.Recording(DvrEntryId(9)))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input,
                onPlay = { _, _ -> fail("must not tune") }, onPlayRecording = { _, _ -> fail("must not restart") },
                onReturnToRecording = { id, _ -> returns += id; true })
        } }
        compose.onNodeWithTag("home-activity-0").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(DvrEntryId(9)), returns) }
    }

    @OptIn(TvheadendTestingApi::class, at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
    @Test fun completedRecordingStartsAndEndCardOpensArchive() {
        val starts = mutableListOf<at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart>()
        val modes = mutableListOf<DvrLibraryMode>()
        val entry = DvrEntry.create(DvrEntryId(1), title = "Yesterday", state = DvrEntryState.COMPLETED,
            start = Instant.fromEpochSeconds(now - 3600), stop = Instant.fromEpochSeconds(now - 1800),
            files = listOf(TvheadendTestResultFactory.recordingFile(serverPath = "test.ts",
                start = Instant.fromEpochSeconds(now - 3600), stop = Instant.fromEpochSeconds(now - 1800))))
        val observation = SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create()),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries = listOf(entry))))
        val input = homeInput(emptyList(), now, dvrEntries = listOf(entry), admission = observation::recordingPlaybackAdmission)
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, observation, onPlayRecording = { _, start -> starts += start }, onRecordings = { mode, _ -> modes += mode })
        } }
        compose.onNodeWithTag("home-shelf-0").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("home-shelf-0").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-all-recordings").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle {
            assertEquals(listOf(at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart.START_OVER), starts)
            assertEquals(listOf(DvrLibraryMode.ARCHIVE), modes)
        }
    }

    @Test fun onNowOkAndGenreOkDispatchTheirCallbacks() {
        val tuned = mutableListOf<ChannelId>()
        val genres = mutableListOf<ProgrammeCategory>()
        val event = EpgEvent.create(EventId(1), channelId = channel.id,
            start = Instant.fromEpochSeconds(now - 600), stop = Instant.fromEpochSeconds(now + 600), title = "Test programme",
            contentGenre = ContentGenre.fromContentType(0x40))
        val input = homeInput(listOf(channel), now, currentEvents = mapOf(channel.id to event), upcomingEvents = listOf(event))
        compose.setContent { TVHeadendPlayerTheme {
            homeScreen(input, onPlay = { id, _ -> tuned += id }, onGenre = { genres += it })
        } }
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter); pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("home-genre-0").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(channel.id), tuned); assertEquals(listOf(ProgrammeCategory.SPORT), genres) }
    }

    private fun onNowRow(
        count: Int,
        observation: SessionObservation = SessionObservation.create(),
        window: androidx.compose.ui.platform.WindowInfo? = null,
    ): MutableState<HomeInput> {
        val channels = (1L..count).map { Channel.create(ChannelId(it), name = "Channel $it", number = it) }
        val events = channels.associate { it.id to EpgEvent.create(EventId(it.id.value), it.id,
            Instant.fromEpochSeconds(now - 600), Instant.fromEpochSeconds(now + 600),
            title = "Programme ${it.id.value}") }
        val input = mutableStateOf(homeInput(channels, now, currentEvents = events))
        compose.setContent { TVHeadendPlayerTheme {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalWindowInfo provides (window ?: androidx.compose.ui.platform.LocalWindowInfo.current),
            ) {
                homeScreen(input.value, observation)
            }
        } }
        compose.onNodeWithTag("home-onnow-0").assertIsFocused()
        return input
    }

    private fun onNowInfo(text: String) =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("home-on-now-block")) and hasText(text, substring = true), useUnmergedTree = true)

    private fun horizontalKey(action: Int, repeat: Int = 0) {
        compose.onRoot().performKeyPress(androidx.compose.ui.input.key.KeyEvent(android.view.KeyEvent(
            0L, 0L, action, android.view.KeyEvent.KEYCODE_DPAD_RIGHT, repeat)))
        compose.waitForIdle()
    }

    @Test fun rightAtTheLastCardStaysOnIt() {
        onNowRow(2)
        compose.onNodeWithTag("home-onnow-0").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-onnow-1").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("home-onnow-1").assertIsFocused()
    }

    @Test fun onNowInfoFollowsEachPressAndWaitsForAHeldKeyToRest() {
        onNowRow(6)
        onNowInfo("Programme 1").assertCountEquals(1)
        horizontalKey(android.view.KeyEvent.ACTION_DOWN)
        horizontalKey(android.view.KeyEvent.ACTION_UP)
        compose.onNodeWithTag("home-onnow-1").assertIsFocused()
        onNowInfo("Programme 2").assertCountEquals(1)
        horizontalKey(android.view.KeyEvent.ACTION_DOWN)
        horizontalKey(android.view.KeyEvent.ACTION_DOWN, repeat = 1)
        compose.onNodeWithTag("home-onnow-3").assertIsFocused()
        compose.mainClock.advanceTimeBy(BrowseMotionPolicy.backdropSettleMs * 2)
        onNowInfo("Programme 3").assertCountEquals(1)
        onNowInfo("Programme 4").assertCountEquals(0)
        compose.mainClock.autoAdvance = false
        horizontalKey(android.view.KeyEvent.ACTION_UP)
        compose.mainClock.advanceTimeBy(BrowseMotionPolicy.backdropSettleMs - 50)
        onNowInfo("Programme 3").assertCountEquals(1)
        onNowInfo("Programme 4").assertCountEquals(0)
        compose.mainClock.advanceTimeBy(100)
        onNowInfo("Programme 4").assertCountEquals(1)
        compose.mainClock.autoAdvance = true
    }

    @Test fun aReturnWithFocusStillOnTheRailShowsTheRememberedCardsInfo() {
        val items = (1L..6).map { id ->
            val item = Channel.create(ChannelId(id), name = "Channel $id", number = id)
            OnNowItem(item, EpgEvent.create(EventId(id), item.id, Instant.fromEpochSeconds(now - 600),
                Instant.fromEpochSeconds(now + 600), title = "Programme $id"))
        }
        compose.setContent { TVHeadendPlayerTheme {
            HomeContent(listOf(HomeSection.OnNow(items)), PaddingValues(),
                HomeFocusKey(HomeSectionKind.ON_NOW, "onnow:4", 3), {},
                focusEnabled = false, observation = SessionObservation.create())
        } }
        compose.waitForIdle()
        onNowInfo("Programme 4").assertCountEquals(1)
        onNowInfo("Programme 1").assertCountEquals(0)
    }

    @Test fun aHoldWhoseReleaseGotLostInAnotherWindowEndsWhenThatWindowTakesOver() {
        val focused = mutableStateOf(true)
        onNowRow(6, window = object : androidx.compose.ui.platform.WindowInfo {
            override val isWindowFocused get() = focused.value
        })
        horizontalKey(android.view.KeyEvent.ACTION_DOWN)
        horizontalKey(android.view.KeyEvent.ACTION_DOWN, repeat = 1)
        val card = "home-onnow-2"
        compose.onNodeWithTag(card).assertIsFocused()
        compose.mainClock.advanceTimeBy(BrowseMotionPolicy.backdropSettleMs * 2)
        onNowInfo("Programme 3").assertCountEquals(0)
        compose.runOnIdle { focused.value = false }
        compose.waitForIdle()
        compose.runOnIdle { focused.value = true }
        compose.mainClock.advanceTimeBy(BrowseMotionPolicy.backdropSettleMs * 2)
        compose.onNodeWithTag(card).assertIsFocused()
        onNowInfo("Programme 3").assertCountEquals(1)
    }

    @Test fun aNewProgrammeOnTheFocusedCardUpdatesInPlace() {
        val input = onNowRow(2)
        onNowInfo("Programme 1").assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            input.value = input.value.copy(currentEvents = input.value.currentEvents + (ChannelId(1) to EpgEvent.create(
                EventId(99), ChannelId(1), Instant.fromEpochSeconds(now), Instant.fromEpochSeconds(now + 600),
                title = "Following programme")))
        }
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val shown = listOf("Programme 1", "Following programme").sumOf { onNowInfo(it).fetchSemanticsNodes().size }
            assertEquals("the old and new programme are never both on screen", 1, shown)
        }
        onNowInfo("Following programme").assertCountEquals(1)
        compose.mainClock.autoAdvance = true
    }

    @Test fun onNowNextLineAnnouncesTheSchedulingRule() {
        val next = EpgEvent.create(EventId(50), ChannelId(1),
            Instant.fromEpochSeconds(now + 600), Instant.fromEpochSeconds(now + 1200), title = "Later")
        onNowRow(1, SessionObservation.create(
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(events = listOf(next))),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries = listOf(
                DvrEntry.create(id = DvrEntryId(9), eventId = next.id, state = DvrEntryState.SCHEDULED,
                    autorecRuleId = AutorecRuleId("automatic-recording"))))),
        ))
        onNowInfo("Later").assertCountEquals(1)
        compose.onNode(hasAnyAncestor(hasTestTag("home-on-now-block")) and hasTestTag("channels-next-scheduled"), useUnmergedTree = true)
            .assert(hasContentDescription(compose.activity.getString(RecordingRule.AUTOMATIC.label)))
    }
}
