package at.bernhardberger.tvhplayer.ui.screens

import android.app.Application
import android.os.SystemClock
import android.graphics.Bitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.AppArtworkSource
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.ui.TvBrowseHeaderHeight
import at.bernhardberger.tvhplayer.ui.components.ClosedDrawerWidth
import at.bernhardberger.tvhplayer.ui.components.CompactZapRowOffscreen
import at.bernhardberger.tvhplayer.ui.components.OpenDrawerWidth
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.testutil.settleFrames
import org.junit.Rule
import org.junit.Test
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** D-pad contract of the Channels layouts: entry, header, panels, edges, paging and return focus. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
class ChannelsLayoutFocusTest {
    @get:Rule val images = ImageLoaderRule()
    @get:Rule val compose = createComposeRule()
    private val fixture = ChannelsLayoutFixture(compose, images)

    @Test fun channelTitlesFollowNumberVisibilityWithoutMovingFocus() {
        fixture.show(ChannelsView(ChannelsLayout.LIST))
        fixture.awaitFocus(row(1))
        compose.onNode(row(1) and hasText("1 Ridge Earth")).assertExists()
        try {
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = false }
            compose.onNode(row(1) and hasText("Ridge Earth")).assertExists()
            compose.onAllNodesWithText("1 Ridge Earth", useUnmergedTree = true).assertCountEquals(0)
            fixture.awaitFocus(row(1))
            fixture.key(Key.DirectionDown)
            fixture.awaitFocus(row(2))
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
            compose.onNode(row(1) and hasText("1 Ridge Earth")).assertExists()
            fixture.awaitFocus(row(2))
        } finally {
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
        }
    }

    private val list = ChannelsView(ChannelsLayout.LIST)
    private val grid = ChannelsView(ChannelsLayout.GRID).toggledProgramArt()
    private val immersive = ChannelsView(ChannelsLayout.IMMERSIVE)
    private val tagsButton = hasTestTag("channels-tags-button")
    private val viewButton = hasTestTag("channels-view-button")

    private fun card(id: Int) = hasTestTag("channel-card-$id")
    private fun row(id: Int) = hasTestTag("channel-row-$id")
    private fun group(id: Int?) = hasTestTag("channels-tags-${id ?: "all"}")
    private fun option(key: String) = hasTestTag("channels-view-$key")

    @Test fun initialFocusFollowsTheFirstRowWhenItIsPlacedLate() {
        startWithFirstRowOutOfTheViewport()
        compose.settleFrames(CHANNEL_RESTORE_LAYOUT_FRAMES + 2, frameMillis = 16)
        placeFirstRow()
        compose.onNode(row(1)).assertIsFocused()
    }

    @Test fun pendingInitialFocusSurvivesACatalogRepublish() {
        startWithFirstRowOutOfTheViewport()
        compose.settleFrames(CHANNEL_RESTORE_LAYOUT_FRAMES + 2, frameMillis = 16)
        compose.runOnIdle {
            val catalog = checkNotNull(fixture.shownObservation.channelCatalogForDisplay)
            fixture.publishChannelCatalog(ChannelCatalog.create(
                catalog.channels.filterNot { it.id == ChannelId(18) }, catalog.tags,
            ))
        }
        compose.settleFrames(1, frameMillis = 16)
        placeFirstRow()
        compose.onNode(row(1)).assertIsFocused()
    }

    @Test fun pendingInitialFocusSurvivesAnEmptyCatalogPublication() {
        startWithFirstRowOutOfTheViewport()
        val catalog = checkNotNull(fixture.shownObservation.channelCatalogForDisplay)
        compose.runOnIdle { fixture.publishChannelCatalog(ChannelCatalog.create(), synchronizing = true) }
        compose.settleFrames(2, frameMillis = 16)
        compose.onNodeWithTag("channels-list").assertDoesNotExist()
        compose.runOnIdle { fixture.publishChannelCatalog(catalog) }
        compose.mainClock.autoAdvance = true
        placeFirstRow()
        compose.onNode(row(1)).assertIsFocused()
    }

    @Test fun pendingInitialFocusFollowsAutomaticGroupFallback() {
        val group = ChannelTagId(2)
        startWithFirstRowOutOfTheViewport(initialTag = group)
        compose.runOnIdle {
            val catalog = checkNotNull(fixture.shownObservation.channelCatalogForDisplay)
            fixture.publishChannelCatalog(ChannelCatalog.create(
                catalog.channels.filterNot { it.id == ChannelId(7) }, catalog.tags.filterNot { it.id == group },
            ))
        }
        compose.settleFrames(2, frameMillis = 16)
        placeFirstRow()
        compose.onNodeWithText(fixture.context.getString(R.string.dismiss)).assertExists()
        compose.onNode(row(1)).assertIsFocused()
    }

    @Test fun lateFirstRowDoesNotTakeFocusBackFromTheRail() {
        startWithFirstRowOutOfTheViewport()
        val rail = compose.onNodeWithTag("nav-channels")
        rail.performSemanticsAction(SemanticsActions.RequestFocus)
        rail.assertIsFocused()
        compose.settleFrames(CHANNEL_RESTORE_LAYOUT_FRAMES + 2, frameMillis = 16)
        placeFirstRow()
        compose.onNode(row(1)).assertExists()
        rail.assertIsFocused()

        val catalog = checkNotNull(fixture.shownObservation.channelCatalogForDisplay)
        compose.runOnIdle { fixture.publishChannelCatalog(ChannelCatalog.create(), synchronizing = true) }
        fixture.key(Key.DirectionRight)
        compose.onNode(viewButton).assertIsFocused()
        compose.runOnIdle { fixture.publishChannelCatalog(catalog) }
        placeFirstRow()
        compose.onNode(row(1)).assertExists()
        compose.onNode(viewButton).assertIsFocused()
    }

    @Test fun lateFirstRowDoesNotTakeFocusBackFromTheTagNotice() {
        startWithFirstRowOutOfTheViewport(tagNotice = true)
        val dismiss = compose.onNodeWithText(fixture.context.getString(R.string.dismiss))
        dismiss.performSemanticsAction(SemanticsActions.RequestFocus)
        dismiss.assertIsFocused()
        compose.settleFrames(CHANNEL_RESTORE_LAYOUT_FRAMES + 2, frameMillis = 16)
        placeFirstRow()
        compose.onNode(row(1)).assertExists()
        dismiss.assertIsFocused()
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(2))
    }

    private fun startWithFirstRowOutOfTheViewport(tagNotice: Boolean = false, initialTag: ChannelTagId? = null) {
        compose.mainClock.autoAdvance = false
        fixture.show(list, tagNotice = tagNotice, initialTag = initialTag)
        // A layout/scroll publication can take the row out of view while entry is awaiting focus.
        // Move only the viewport, without selecting or navigating to another focus target.
        compose.onNodeWithTag("channels-list").performScrollToIndex(if (initialTag == null) 17 else 11)
        compose.onNode(row(if (initialTag == null) 1 else 7)).assertDoesNotExist()
    }

    private fun placeFirstRow() {
        compose.onNodeWithTag("channels-list").performScrollToIndex(0)
        compose.mainClock.autoAdvance = true
    }

    private fun awaitRail() = compose.waitUntil(10_000) {
        compose.onAllNodes(isFocused() and hasAnyAncestor(hasTestTag("global-drawer-surface")))
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** The Tags button names the active [tag], "All channels" while none narrows the list, and is read with it. */
    private fun assertTag(tag: String) {
        compose.onNode(tagsButton and hasText(tag) and hasAnyAncestor(hasTestTag("channels-header"))).assertExists()
        compose.onNode(tagsButton).assertContentDescriptionEquals("Tags, $tag")
    }

    /** Opens the picker from the Tags button and moves [steps] rows from the checked group, Up when negative. */
    private fun pickGroup(target: SemanticsMatcher, steps: Int) {
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(hasAnyAncestor(hasTestTag("channels-tags-panel")))
        repeat(kotlin.math.abs(steps)) { fixture.key(if (steps < 0) Key.DirectionUp else Key.DirectionDown) }
        fixture.awaitFocus(target)
        fixture.key(Key.DirectionCenter)
    }

    @Test fun gridEntersOnTheFirstCardAndStaysAtTheLastColumn() {
        fixture.show(grid)
        fixture.awaitFocus(card(1))
        assertTag("All channels")
        repeat(3) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(4))
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(4))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(8))
        assertEquals(ChannelId(8), fixture.selected)
        assertEquals("Focus alone never tunes", 0, fixture.plays)
    }

    @Test fun gridWallScrollsTheHeaderAwayAndRestoresItWithFirstRowReachability() {
        val firstTop = gridWallScrollsTheHeaderAwayAndRestoresItWithFirstRowReachability(1f)
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(option("layout-list"))
        fixture.key(Key.DirectionCenter)
        fixture.key(Key.Back)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(1))
        val listTop = compose.onNode(row(1)).getUnclippedBoundsInRoot().top.value
        assertEquals("List and Grid start on the same line", firstTop, listTop, 1f)
        assertEquals("the List picture starts alongside the first row", listTop,
            compose.onNodeWithTag("channels-list-art").getUnclippedBoundsInRoot().top.value, 1f)
    }

    private fun gridWallScrollsTheHeaderAwayAndRestoresItWithFirstRowReachability(scale: Float): Float {
        fixture.show(grid, scale = scale, channelCount = 30)
        fixture.awaitFocus(card(1))
        val headerTop = compose.onNodeWithTag("channels-header").getUnclippedBoundsInRoot().top
        val firstTop = compose.onNode(card(1)).getUnclippedBoundsInRoot().top.value
        assertEquals("resting first row", 100f, firstTop, 1f)
        if (scale == 1.3f) {
            val headerBottom = compose.onNode(tagsButton).getUnclippedBoundsInRoot().bottom.value
            assertTrue("cards clear the enlarged header: first row $firstTop, controls bottom $headerBottom",
                firstTop > headerBottom)
        }
        val fourth = compose.onNode(card(13)).getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue("fourth row peeks past the bottom: $fourth; screen: $screen", fourth.bottom > screen.bottom)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(5))
        compose.waitForIdle()
        val scrolledHeader = compose.onNodeWithTag("channels-header").getUnclippedBoundsInRoot()
        assertTrue("scrolled header: $scrolledHeader; initial top: $headerTop", scrolledHeader.bottom.value <= 0f)
        val above = compose.onNode(card(1)).getUnclippedBoundsInRoot()
        assertTrue("preceding row is cut by the physical top: $above", above.top < screen.top && above.bottom > screen.top)
        assertEquals("viewport reaches the physical top", 0f,
            compose.onNodeWithTag("channels-grid").getUnclippedBoundsInRoot().top.value, 1f)
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(card(1))
        compose.waitForIdle()
        assertEquals(headerTop.value, compose.onNodeWithTag("channels-header").getUnclippedBoundsInRoot().top.value, 1f)
        assertEquals(firstTop, compose.onNode(card(1)).getUnclippedBoundsInRoot().top.value, 1f)
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionLeft)
        awaitRail()
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(1))
        return firstTop
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun gridWallDoesNotFadeThePrecedingRowAtTheScreenEdge() {
        fixture.show(grid, channelCount = 30)
        fixture.awaitFocus(card(1))
        fun visibleCardBottom(): List<androidx.compose.ui.graphics.Color> {
            compose.mainClock.advanceTimeBy(1_500)
            compose.waitForIdle()
            val bounds = compose.onNode(card(3)).getUnclippedBoundsInRoot()
            val pixels = compose.onRoot().captureToImage().toPixelMap()
            // Card 3 never has focus: compare identical lower-card pixels at rest and at
            // the screen's top, where the headline grid's fade would erase/dim them.
            return (4..12).flatMap { bottom -> (30..60).map { x ->
                pixels[bounds.left.value.toInt() + x, bounds.bottom.value.toInt() - bottom]
            } }
        }
        val resting = visibleCardBottom()
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(5))
        assertEquals("the row's visible tail is neither masked nor faded", resting, visibleCardBottom())
    }

    @Test fun gridWallKeepsItsPeekAndPhysicalFocusLineAtLargerFontScale() {
        gridWallScrollsTheHeaderAwayAndRestoresItWithFirstRowReachability(1.3f)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(5))
        assertEquals(48f, compose.onNode(card(5)).getUnclippedBoundsInRoot().top.value, 1f)
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(card(1))
        assertEquals(100f, compose.onNode(card(1)).getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test fun gridWallKeepsANoticeClearOfTheHeader() {
        fixture.show(grid, tagNotice = true)
        fixture.awaitFocus(card(1))
        val header = compose.onNode(tagsButton).getUnclippedBoundsInRoot()
        val notice = compose.onNodeWithText(fixture.context.getString(R.string.active_tag_unavailable))
            .getUnclippedBoundsInRoot()
        assertTrue("notice: $notice; header: $header", notice.top >= header.bottom)
    }

    @Test fun viewOptionsApplyLiveKeepTheFocusedChannelAndBackReturnsToTheButton() {
        fixture.show(grid)
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(2))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionRight)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-grid"))
        repeat(2) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(option("channel-names"))
        compose.onAllNodes(hasTestTag("channels-view-layout-immersive") or
            hasTestTag("channels-view-layout-list") or hasTestTag("channels-view-layout-grid")).assertCountEquals(3)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).assertCountEquals(2)
        compose.onNode(option("channel-names")).assertIsOff()
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("channel-names"))
        compose.onNode(option("channel-names")).assertIsOn()
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(option("channel-names"))
        compose.onNodeWithTag("channels-immersive-hero").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-background").assertDoesNotExist()
        fixture.key(Key.Back)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(2))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionRight)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(option("layout-list"))
        fixture.key(Key.DirectionCenter)
        compose.onNodeWithTag("channels-list").assertExists()
        compose.onNodeWithTag("channels-view-panel").assertExists()
        fixture.awaitFocus(option("layout-list"))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-immersive"))
        compose.onNodeWithTag("channels-immersive-hero").assertExists()
        fixture.key(Key.DirectionDown)
        fixture.key(Key.DirectionDown)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.Back)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(2))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionCenter)
        fixture.key(Key.DirectionLeft)
        fixture.awaitFocus(viewButton)
        assertEquals(ChannelsLayout.LIST, fixture.channelsView.layout)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(2))
    }

    @Test fun leftFromTheFirstHeaderButtonAndTheFirstColumnReachTheRail() {
        fixture.show(grid)
        fixture.awaitFocus(card(1))
        repeat(2) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(3))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(3))
        repeat(2) { fixture.key(Key.DirectionLeft) }
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionLeft)
        awaitRail()
        // Right from the rail re-enters the content on its remembered card, not the header.
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionLeft)
        awaitRail()
    }

    @Test fun groupPickerAppliesOnOkAndEachGroupKeepsItsCard() {
        fixture.show(grid)
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        pickGroup(group(1), steps = 1)
        compose.onNodeWithTag("channels-tags-panel").assertDoesNotExist()
        fixture.awaitFocus(card(1))
        assertTag("Favorites")
        repeat(2) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(3))
        fixture.key(Key.DirectionUp)
        pickGroup(group(2), steps = 1)
        fixture.awaitFocus(card(7))
        assertTag("Entertainment")
        fixture.key(Key.DirectionUp)
        pickGroup(group(1), steps = -1)
        fixture.awaitFocus(card(3))
        assertEquals("Focus alone never tunes", 0, fixture.plays)
    }

    @Test fun tagsPanelOpensOnTheActiveTagAndBackReturnsToTheNamedButton() {
        fixture.show(list)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(group(null))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(group(1))
        fixture.key(Key.Back)
        compose.onNodeWithTag("channels-tags-panel").assertDoesNotExist()
        fixture.awaitFocus(tagsButton)
        assertTag("All channels")
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        assertTag("All channels")
        pickGroup(group(2), steps = 2)
        fixture.awaitFocus(row(7))
        assertTag("Entertainment")
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(group(2))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(group(2))
        fixture.key(Key.Back)
        compose.onNodeWithTag("channels-tags-panel").assertDoesNotExist()
        fixture.awaitFocus(tagsButton)
        assertTag("Entertainment")
    }

    @Test fun rightFromAListRowReachesTheHeaderAndDownReturnsToTheRow() {
        fixture.show(list)
        fixture.awaitFocus(row(1))
        repeat(3) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(row(4))
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(4))
        // View options lead down to the row too, not to the details beneath them.
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(row(4))
        // Left undoes Right; the rail is the row's own start edge.
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionLeft)
        fixture.awaitFocus(row(4))
        fixture.key(Key.DirectionLeft)
        awaitRail()
        assertEquals("Focus alone never tunes", 0, fixture.plays)
    }

    @Test fun viewOptionsOfferProgramArtForTheCardLayoutsAndEachKeepsItsValue() {
        fixture.show(list)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionUp)
        fixture.key(Key.DirectionRight)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-list"))
        // The list always shows the focused programme's picture, so it has no switch.
        compose.onNode(option("program-art")).assertDoesNotExist()
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(option("layout-immersive"))
        fixture.key(Key.DirectionCenter)
        // Immersive starts with art and without channel names.
        compose.onNode(option("program-art")).assertIsOn()
        compose.onNode(option("channel-names")).assertIsOff()
        repeat(3) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(option("program-art"))
        fixture.key(Key.DirectionCenter)
        compose.onNode(option("program-art")).assertIsOff()
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(option("channel-names"))
        fixture.key(Key.DirectionCenter)
        compose.onNode(option("channel-names")).assertIsOn()
        repeat(2) { fixture.key(Key.DirectionUp) }
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.DirectionCenter)
        // Immersive's switches do not reach the grid, which starts with logos and without names.
        compose.onNode(option("program-art")).assertIsOff()
        compose.onNode(option("channel-names")).assertIsOff()
        repeat(2) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(option("channel-names"))
        fixture.key(Key.DirectionCenter)
        compose.onNode(option("channel-names")).assertIsOn()
        assertEquals(
            ChannelsView(ChannelsLayout.GRID, emptySet(), setOf(ChannelsLayout.IMMERSIVE, ChannelsLayout.GRID)),
            fixture.channelsView,
        )
    }

    @Test fun cardPictureLeadsWithTheProgrammeAndFallsBackToTheLogo() {
        fixture.show(grid, imageLoader = fixture.fixtureArt())
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-grid-1-art", useUnmergedTree = true).assertExists()
        // The picture carries the channel's logo in its corner; the name line below has none.
        compose.onNodeWithTag("channels-grid-1-art-picon", useUnmergedTree = true).assertExists()
        // The Kettle Hour has no programme picture, so its card shows the logo.
        compose.onNodeWithTag("channels-grid-6-picon", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("channels-grid-6-art-picon", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { fixture.channelsView = grid.toggledProgramArt() }
        compose.onNodeWithTag("channels-grid-1-art", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("channels-grid-1-art-picon", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("channels-grid-1-picon", useUnmergedTree = true).assertExists()
    }

    @Test fun gridCardsNameTheirChannelBelowOnlyWithChannelNamesOn() {
        val playing = hasTestTag("channel-playing-indicator")
        fixture.show(grid, imageLoader = fixture.fixtureArt(), playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)),
            warmPlayback = true, playingLive = ChannelId(1))
        fixture.awaitFocus(card(1))
        // The grid starts without names; toggling names must not move the mark out of the picture.
        compose.onNodeWithTag("channels-grid-1-identity", useUnmergedTree = true).assertDoesNotExist()
        assertPlaybackAtPictureStart("channels-grid-1", playing)
        compose.runOnIdle { fixture.channelsView = grid.toggledChannelNames() }
        compose.onNodeWithTag("channels-grid-1-identity", useUnmergedTree = true).assertTextEquals("1 Ridge Earth")
        assertPlaybackAtPictureStart("channels-grid-1", playing)
        // Logo cards name their channel below too once names are on.
        compose.runOnIdle { fixture.channelsView = grid.toggledProgramArt().toggledChannelNames() }
        compose.onNodeWithTag("channels-grid-1-identity", useUnmergedTree = true).assertTextEquals("1 Ridge Earth")
        compose.runOnIdle { fixture.channelsView = grid.toggledProgramArt() }
        compose.onNodeWithTag("channels-grid-1-identity", useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(playing, useUnmergedTree = true).assertExists()
    }

    @Test fun singleGroupHidesTheGroupButtonAndUpReachesViewOptions() {
        fixture.show(list, tags = false)
        fixture.awaitFocus(row(1))
        compose.onNode(tagsButton).assertDoesNotExist()
        compose.onNodeWithTag("channels-list").assertExists()
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(viewButton)
        // On the list the header's start edge leads back to the row, whose own start edge is the rail.
        fixture.key(Key.DirectionLeft)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionLeft)
        awaitRail()
    }

    @Test fun emptyGroupOffersAllChannels() {
        fixture.show(grid, emptyGroup = true)
        fixture.awaitFocus(card(1))
        fixture.key(Key.DirectionUp)
        pickGroup(group(9), steps = 3)
        fixture.awaitFocus(hasTestTag("channels-show-all"))
        compose.onNodeWithTag("channels-empty-group").assertExists()
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(hasTestTag("channels-show-all"))
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(card(1))
        assertTag("All channels")
    }

    @Test fun emptyGroupWithoutAllChannelsLeavesFocusOnTheGroupButton() {
        fixture.show(grid, emptyGroup = true, allChannels = false)
        fixture.awaitFocus(card(1))
        assertTag("Favorites")
        fixture.key(Key.DirectionUp)
        pickGroup(group(9), steps = 2)
        fixture.awaitFocus(tagsButton)
        compose.onNodeWithTag("channels-empty-group").assertExists()
        compose.onNodeWithTag("channels-show-all").assertDoesNotExist()
    }

    @Test fun listHeaderStartEdgeReachesTheRailInAnEmptyGroup() {
        listHeaderStartEdgeSkipsAllChannelsInAnEmptyGroup(allChannels = false)
    }

    @Test fun listHeaderStartEdgeSkipsAllChannelsInAnEmptyGroup() {
        listHeaderStartEdgeSkipsAllChannelsInAnEmptyGroup(allChannels = true)
    }

    private fun listHeaderStartEdgeSkipsAllChannelsInAnEmptyGroup(allChannels: Boolean) {
        fixture.show(list, emptyGroup = true, allChannels = allChannels)
        fixture.awaitFocus(row(1))
        fixture.key(Key.DirectionUp)
        pickGroup(group(9), steps = if (allChannels) 3 else 2)
        if (allChannels) {
            fixture.awaitFocus(hasTestTag("channels-show-all"))
            fixture.key(Key.DirectionUp)
        }
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionLeft)
        awaitRail()
    }

    @Test fun gridReturnsFromThePlayerOnThePlayingCardAndStaysAtTheLastRow() {
        fixture.show(grid, playerReturn = PlayerReturnFocus(ChannelId(17), ChannelId(3)))
        fixture.awaitFocus(card(17))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(17))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(card(13))
    }

    @Test fun gridChannelKeysPageByVisibleRowsAndKeepTheColumn() {
        // The wall fits two whole named rows per page, keeping the focused column.
        fixture.show(grid.toggledChannelNames(), playerReturn = PlayerReturnFocus(ChannelId(2), ChannelId(2)))
        fixture.awaitFocus(card(2))
        fixture.key(Key.ChannelDown)
        assertEquals(ChannelId(10), fixture.selected)
        fixture.awaitFocus(card(10))
        fixture.key(Key.ChannelUp)
        fixture.awaitFocus(card(2))
    }

    @Test fun gridPinsScrolledRowsAtThePhysicalFocusLine() {
        fixture.show(grid, channelCount = 30)
        fixture.awaitFocus(card(1))
        val focusLine = with(compose.density) { ChannelsGridFocusLine.toPx() }
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(5))
        compose.waitForIdle()
        assertEquals("the rows move under the focus", focusLine, compose.onNode(card(5)).fetchSemanticsNode().positionInRoot.y, .5f)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(9))
        compose.waitForIdle()
        assertEquals(focusLine, compose.onNode(card(9)).fetchSemanticsNode().positionInRoot.y, .5f)
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(card(5))
        compose.waitForIdle()
        assertEquals("Up holds the place too", focusLine, compose.onNode(card(5)).fetchSemanticsNode().positionInRoot.y, .5f)
    }

    /** A strip follows the displayed programme, not another entry on the same channel. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun gridStripsOnlyShowTheProgrammesOwnRunningRecordingAsRed() {
        fixture.show(grid, recordingNow = 2, playingLive = ChannelId(3), channelOnlyRecording = 4)
        fixture.awaitFocus(card(1))
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        fun stripColor(id: Int): androidx.compose.ui.graphics.Color {
            val strip = compose.onNodeWithTag("channels-grid-$id-progress", useUnmergedTree = true).getUnclippedBoundsInRoot()
            return pixels[(strip.left.value + (strip.right.value - strip.left.value) * 0.1f).toInt(),
                ((strip.top.value + strip.bottom.value) / 2).toInt()]
        }
        val recording = stripColor(2)
        val watched = stripColor(3)
        val onAir = stripColor(4)
        compose.onNode(hasTestTag("recording-badge") and hasAnyAncestor(card(4)), useUnmergedTree = true)
            .assert(hasContentDescription(fixture.context.getString(R.string.channel_recording_spoken)))
        assertTrue("recording $recording is red", recording.red > recording.blue)
        assertTrue("channel-only recording leaves the displayed programme strip cyan ($onAir)", onAir.blue > onAir.red)
        assertNotEquals(recording, watched)
        assertNotEquals(watched, onAir)
        assertNotEquals(recording, onAir)
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.screens", "at.bernhardberger.tvhplayer.ui.common"])
    fun headlinePutsAnInWindowChannelOnlyRecordingInTheEyebrow() {
        fixture.show(immersive, channelOnlyRecording = 1)
        fixture.awaitFocus(card(1))
        val channelMark = compose.onNode(
            hasTestTag("channel-recording-indicator") and hasAnyAncestor(hasTestTag("channels-headline-channel")),
            useUnmergedTree = true,
        )
        channelMark.assertDoesNotExist()
        val eyebrowBadge = compose.onNode(
            hasTestTag("recording-badge") and hasAnyAncestor(hasTestTag("channels-headline-channel")), useUnmergedTree = true,
        )
        eyebrowBadge.assert(hasContentDescription(fixture.context.getString(R.string.channel_recording_spoken)))
        compose.onNode(hasTestTag("recording-badge") and hasAnyAncestor(hasTestTag("channels-immersive-metadata")),
            useUnmergedTree = true).assertDoesNotExist()

        // The same DVR snapshot still says RECORDING during post-padding.
        val stop = requireNotNull(fixture.shownObservation.dvrSnapshotForDisplay?.entries?.single()?.stop)
        assertTrue(SystemClock.setCurrentTimeMillis(stop.toEpochMilliseconds() + 1_000))
        compose.mainClock.advanceTimeBy(5_000)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        eyebrowBadge.assertDoesNotExist()
    }

    @Test fun headlineBadgesItsOwnRunningRecordingInTheEyebrow() {
        fixture.show(immersive, recordingNow = 1)
        fixture.awaitFocus(card(1))
        compose.onNode(hasTestTag("recording-badge") and hasAnyAncestor(hasTestTag("channels-headline-channel")),
            useUnmergedTree = true).assert(hasContentDescription(fixture.context.getString(R.string.recording_state_recording)))
        compose.onNode(hasTestTag("recording-badge") and hasAnyAncestor(hasTestTag("channels-immersive-metadata")),
            useUnmergedTree = true).assertDoesNotExist()
        compose.onNode(hasTestTag("channel-recording-indicator") and hasAnyAncestor(hasTestTag("channels-headline-channel")),
            useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun gridCardKeepsItsProgrammeRecordingMarkWhileWatched() {
        fixture.show(grid, recordingNow = 3, playingLive = ChannelId(3))
        fixture.awaitFocus(card(1))
        compose.onNode(hasContentDescription(fixture.context.getString(R.string.recording_state_recording)) and
            hasAnyAncestor(card(3)), useUnmergedTree = true).assertExists()
        compose.onNode(hasContentDescription(fixture.context.getString(R.string.channel_recording_spoken)) and
            hasAnyAncestor(card(3)), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun gridWallLastRowKeepsTheFocusedCardAndItsOutlineClearOfTheBottomSafeInset() {
        fixture.show(grid, channelCount = 30)
        fixture.awaitFocus(card(1))
        repeat(7) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(card(29))
        compose.waitForIdle()
        val bounds = compose.onNode(card(29)).getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        // The ring and the focus scale grow past the picture's bounds.
        val growth = (bounds.bottom - bounds.top) * ((at.bernhardberger.tvhplayer.ui.TvCardFocusedScale - 1f) / 2f) +
            at.bernhardberger.tvhplayer.ui.components.EmbeddedProgressCardBorderOutset * at.bernhardberger.tvhplayer.ui.TvCardFocusedScale
        val clearance = screen.bottom - (bounds.bottom + growth)
        assertTrue("focused outline clears the 32dp bottom safe inset: $clearance (card $bounds, screen $screen)",
            clearance.value >= 32f - .5f)
    }

    /** Closing View options on a deep channel after choosing the grid leaves the header button on screen. */
    @Test fun gridHeaderButtonIsOnScreenWhenViewOptionsCloseOverADeepChannel() {
        fixture.show(immersive, channelCount = 30)
        fixture.awaitFocus(card(1))
        repeat(12) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(13))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(viewButton)
        fixture.key(Key.DirectionCenter)
        fixture.awaitFocus(option("layout-immersive"))
        repeat(2) { fixture.key(Key.DirectionDown) }
        fixture.awaitFocus(option("layout-grid"))
        fixture.key(Key.DirectionCenter)
        fixture.key(Key.Back)
        fixture.awaitFocus(viewButton)
        compose.waitForIdle()
        val bounds = compose.onNode(viewButton).getUnclippedBoundsInRoot()
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        assertTrue("the focused header button is on screen: $bounds; screen $screen",
            bounds.top >= screen.top && bounds.bottom <= screen.bottom)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(13))
    }

    @Test fun immersiveDownStaysAndUpReachesTheHeader() {
        fixture.show(immersive)
        fixture.awaitFocus(card(1))
        assertImmersiveHeaderSlot()
        assertTag("All channels")
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(2))
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(2))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionDown)
        fixture.awaitFocus(card(2))
        assertEquals("Focus alone never tunes", 0, fixture.plays)
    }

    private fun assertImmersiveHeaderSlot() {
        val header = compose.onNodeWithTag("channels-header").fetchSemanticsNode()
        // The body starts at the top content padding, where the header sits, instead of below it.
        val body = header.parent!!.children.first { it.id != header.id }
        assertEquals("the immersive body starts at the top padding", header.positionInRoot.y, body.boundsInRoot.top, .5f)
        // The buttons sit in the 40dp slot at the top content padding, as the list's header has them.
        val top = header.positionInRoot.y
        val slot = with(compose.density) { TvBrowseHeaderHeight.toPx() }
        listOf(tagsButton, viewButton).forEach {
            val bounds = compose.onNode(it).fetchSemanticsNode().boundsInRoot
            assertTrue("$it starts in the slot", bounds.top >= top - .5f)
            assertTrue("$it ends in the slot", bounds.bottom <= top + slot + .5f)
        }
    }

    @Test fun headerNamesTheScreenAsItsPaneTitleAndDrawsItOnTheContentEdgeOnlyOverListAndGrid() {
        val title = hasText("Channels") and isHeading() and hasAnyAncestor(hasTestTag("channels-header"))
        fun titleLeft() = compose.onNode(title).getUnclippedBoundsInRoot().left.value
        fixture.show(list)
        fixture.awaitFocus(row(1))
        compose.onNodeWithTag("channels-header").assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Channels"))
        // Focus rests on the header, so the content is at its unscaled size; the title takes none.
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        assertEquals("on the rows' edge", compose.onNode(row(1)).getUnclippedBoundsInRoot().left.value, titleLeft(), .5f)
        compose.runOnIdle { fixture.channelsView = grid }
        compose.onNode(tagsButton).assertIsFocused()
        assertEquals("on the cards' edge", compose.onNode(card(1)).getUnclippedBoundsInRoot().left.value, titleLeft(), .5f)
        compose.runOnIdle { fixture.channelsView = immersive }
        compose.onNode(hasText("Channels") and hasAnyAncestor(hasTestTag("channels-header")), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test fun immersiveRowRunsUnderTheRailAndKeepsItsKeyline() {
        fixture.show(immersive)
        fixture.awaitFocus(card(1))
        val keyline = compose.onNode(card(1)).getUnclippedBoundsInRoot().left
        repeat(2) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(3))
        compose.waitForIdle()
        assertEquals(keyline.value, compose.onNode(card(3)).getUnclippedBoundsInRoot().left.value, 1f)
        // The passed card is not clipped at the content's start: the row reaches under the drawer at
        // its widest, beyond the screen edge while the drawer is closed.
        val row = compose.onNodeWithTag("channels-immersive-cards").getUnclippedBoundsInRoot()
        assertEquals(-(OpenDrawerWidth - ClosedDrawerWidth + CompactZapRowOffscreen).value, row.left.value, 1f)
    }

    @Test fun openingTheDrawerMovesTheRowAndTheLogoWhileTheRowStillReachesTheScreenEdge() {
        fixture.show(immersive.toggledProgramArt())
        fixture.awaitFocus(card(1))
        // The logo comes with its glow, which is baked off the main thread.
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val logo = compose.onNodeWithTag("channels-immersive-picon").getUnclippedBoundsInRoot().left
        repeat(2) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(3))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        fixture.key(Key.DirectionLeft)
        awaitRail()
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val opened = (OpenDrawerWidth - ClosedDrawerWidth).value
        assertEquals(logo.value + opened, compose.onNodeWithTag("channels-immersive-picon").getUnclippedBoundsInRoot().left.value, 1f)
        // Moved by the drawer, the row still begins at the screen edge.
        val row = compose.onNodeWithTag("channels-immersive-cards").getUnclippedBoundsInRoot()
        assertEquals(-CompactZapRowOffscreen.value, row.left.value, 1f)
    }

    @Test fun immersiveLeftAtTheRowStartReachesTheRailAndTheRightEdgeStays() {
        fixture.show(immersive, playerReturn = PlayerReturnFocus(ChannelId(18), ChannelId(3)))
        fixture.awaitFocus(card(18))
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(18))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        pickGroup(group(1), steps = 1)
        fixture.awaitFocus(card(1) and hasAnyAncestor(hasTestTag("channels-immersive-cards")))
        assertTag("Favorites")
        fixture.key(Key.DirectionLeft)
        awaitRail()
        // The header is nearer the rail than the bottom row; Right still returns to the card.
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(1))
    }

    @Test fun immersiveHeroWaitsForAHeldKeyToRest() {
        fixture.show(immersive)
        fixture.awaitFocus(card(1))
        assertHeroWaitsForAHeldKey(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, card(3))
    }

    private fun assertHeroWaitsForAHeldKey(keyCode: Int, reached: SemanticsMatcher) {
        val start = headline()
        press(keyCode)
        val afterPress = headline()
        assertNotEquals("a single press changes the info at once", start, afterPress)
        press(keyCode, repeat = 1)
        fixture.awaitFocus(reached)
        compose.mainClock.advanceTimeBy(600)
        assertEquals("the last info stays while the key is held", afterPress, headline())
        press(keyCode, action = android.view.KeyEvent.ACTION_UP)
        compose.mainClock.advanceTimeBy(600)
        assertNotEquals("it catches up once focus rests", afterPress, headline())
    }

    @Test fun theListsInfoWaitsForAHeldKeyToRest() {
        fixture.show(list)
        fixture.awaitFocus(row(1))
        assertHeroWaitsForAHeldKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN, row(3))
    }

    /** Repeats that run out of the content: the release lands in the header, which only ends it by focus. */
    private fun assertAHoldLeavingTheContentEndsThere(along: Int, reached: SemanticsMatcher) {
        press(along, 0)
        val afterPress = headline()
        press(along, 1)
        fixture.awaitFocus(reached)
        assertEquals(afterPress, headline())
        val up = android.view.KeyEvent.KEYCODE_DPAD_UP
        repeat(4) { press(up, 2 + it) }
        fixture.awaitFocus(hasTestTag("channels-tags-button"))
        press(up, 0, android.view.KeyEvent.ACTION_UP)
        compose.mainClock.advanceTimeBy(600)
        assertNotEquals("the info catches up though the release never reached the content", afterPress, headline())
    }

    private fun press(keyCode: Int, repeat: Int = 0, action: Int = android.view.KeyEvent.ACTION_DOWN) {
        compose.onRoot().performKeyPress(androidx.compose.ui.input.key.KeyEvent(android.view.KeyEvent(
            0L, 0L, action, keyCode, repeat)))
        compose.waitForIdle()
    }

    private fun headline() = compose.onNode(hasTestTag("channels-headline-channel") and hasAnyAncestor(hasTestTag("channels-immersive-hero")))
        .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString()

    @Test fun aHoldThatLeavesTheListEndsThere() {
        fixture.show(list)
        fixture.awaitFocus(row(1))
        assertAHoldLeavingTheContentEndsThere(android.view.KeyEvent.KEYCODE_DPAD_DOWN, row(3))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun aHeldKeyKeepsTheBackdropUntilItRests() {
        fixture.show(ChannelsView(ChannelsLayout.IMMERSIVE, setOf(ChannelsLayout.IMMERSIVE)), fixture.fixtureArt())
        fixture.awaitFocus(card(1))
        val right = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        fun settle() {
            compose.mainClock.advanceTimeBy(2_500)
            compose.waitForIdle()
        }
        // The top end of the screen, clear of the header's middle and of the cards.
        fun picture() = compose.onRoot().captureToImage().toPixelMap().let { pixels ->
            List(40) { x -> List(20) { y -> pixels[pixels.width / 2 + x * pixels.width / 90, pixels.height / 8 + y * pixels.height / 80] } }.flatten()
        }
        press(right)
        press(right, action = android.view.KeyEvent.ACTION_UP)
        settle()
        val rested = picture()
        press(right)
        settle()
        val stepped = picture()
        assertNotEquals("each channel has its own backdrop here", rested, stepped)
        press(right, repeat = 1)
        fixture.awaitFocus(card(4))
        settle()
        assertEquals("the backdrop stays while the key is held", stepped, picture())
        press(right, action = android.view.KeyEvent.ACTION_UP)
        settle()
        assertNotEquals("it changes once the key rests", stepped, picture())
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun theNameBelowACardPastTheKeylineIsMutedWithIt() {
        fixture.show(ChannelsView(ChannelsLayout.IMMERSIVE, channelNames = setOf(ChannelsLayout.IMMERSIVE)))
        fixture.awaitFocus(card(1))
        assertTrue("the focused card's label is brighter", brightest(1) > brightest(2) + 0.2f)
        // Neither has focus when measured.
        val inPlace = brightest(2, luminance = false)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(2))
        assertTrue("the label follows focus", brightest(2) > brightest(1) + 0.2f)
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(3))
        compose.waitForIdle()
        val past = brightest(2, luminance = false)
        // The rail's own icons, in the same band, set the floor of what this can see.
        assertTrue("the name fades with its card: $past vs $inPlace", past < inPlace * 0.6f)
    }

    private fun brightest(id: Int, luminance: Boolean = true): Float {
        val tag = "channels-immersive-$id-identity"
        if (luminance) {
            return compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().toPixelMap().let { pixels ->
                (0 until pixels.width).maxOf { x -> (0 until pixels.height).maxOf { y -> pixels[x, y].luminance() } }
            }
        }
        val bounds = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        var brightest = 0f
        for (x in bounds.left.toInt().coerceAtLeast(0) until bounds.right.toInt().coerceAtMost(pixels.width)) {
            for (y in bounds.top.toInt() until bounds.bottom.toInt().coerceAtMost(pixels.height)) {
                val pixel = pixels[x, y]
                brightest = maxOf(brightest, pixel.red, pixel.green, pixel.blue)
            }
        }
        return brightest
    }

    @Test fun immersiveGroupPickerReturnsToEachGroupsCard() {
        fixture.show(immersive)
        fixture.awaitFocus(card(1))
        repeat(3) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(4))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        pickGroup(group(2), steps = 2)
        fixture.awaitFocus(card(7))
        assertTag("Entertainment")
        repeat(3) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(10))
        fixture.key(Key.DirectionUp)
        fixture.awaitFocus(tagsButton)
        pickGroup(group(null), steps = -2)
        fixture.awaitFocus(card(4))
    }

    @Test fun immersiveChannelKeysPageByTheCardsOnScreen() {
        fixture.show(immersive, playerReturn = PlayerReturnFocus(ChannelId(2), ChannelId(2)))
        fixture.awaitFocus(card(2))
        // Four whole cards span the content width.
        fixture.key(Key.ChannelDown)
        fixture.awaitFocus(card(6))
        fixture.key(Key.ChannelUp)
        fixture.awaitFocus(card(2))
    }

    @Test fun immersiveBackgroundShowsArtThenTheLogoWithoutArt() {
        fixture.show(immersive, imageLoader = fixture.fixtureArt(),
            playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-immersive-art").assertExists()
        compose.onNodeWithTag("channels-immersive-subtitle").assertTextEquals("Winter on the ridge")
        // The picture brings its colour; without one the logo's colour glows instead.
        compose.onNodeWithTag("channels-backdrop").assertExists()
        repeat(7) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(8))
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-art").assertDoesNotExist()
        compose.onNodeWithTag("channels-logo-glow").assertExists()
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.onNodeWithTag("channels-immersive-title").assertTextEquals("No program information")
        // Without programme lines the title still sits on the row instead of leaving a gap.
        val hero = compose.onNodeWithTag("channels-immersive-hero").getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("channels-immersive-title").getUnclippedBoundsInRoot()
        assertEquals(hero.bottom.value, title.bottom.value, 1f)
    }

    // Real text metrics. Compose scales large text less from 1.03 on every API level, so at 1.3
    // the rating box is exactly as tall as the facts line the hero reserves.
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun enlargedRatedProgrammeKeepsItsTwoLineTitleAndEveryLine() {
        // A rated programme with a two-line title keeps every line of the hero.
        fixture.show(immersive, scale = 1.3f, playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)),
            firstTitle = "Ridge Light: A Winter Journey Across the Northern Ridge and Its Forests")
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-immersive-rating", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("channels-immersive-synopsis").assertExists()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("channels-immersive-title").fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals(2, layouts.single().lineCount)
    }

    @Test fun immersiveLogoWithoutArtComesOnlyOnceItHasLoaded() {
        // Keep idle synchronization from draining animations past the backdrop's load timeout.
        compose.mainClock.autoAdvance = false
        val logos = CompletableDeferred<Unit>()
        fixture.show(immersive, playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)),
            imageLoader = ImageLoader.Builder(fixture.context).components {
                add(Interceptor { chain ->
                    // Logos wait; the samples of their colour and the programme pictures load at once.
                    val id = (chain.request.data as? AppArtworkSource)?.id
                    if (id != null && id.value <= 18 && chain.request.memoryCachePolicy.writeEnabled) logos.await()
                    SuccessResult(Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).asImage(), chain.request, DataSource.MEMORY)
                })
            }.build())
        fixture.awaitFocus(card(1))
        repeat(7) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(8))
        compose.mainClock.advanceTimeBy(800)
        compose.mainClock.advanceTimeBy(200)
        // This proves the glow node is mounted and the picon waits for its logo, not that the glow bake finished.
        compose.onNodeWithTag("channels-logo-glow").assertExists()
        compose.onNodeWithTag("channels-immersive-picon").assertDoesNotExist()
        logos.complete(Unit)
        compose.mainClock.advanceTimeUntil(timeoutMillis = 500) {
            compose.onAllNodesWithTag("channels-immersive-picon").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
    }

    @Test fun aGuideStillOnItsWayShowsPlaceholderLinesInsteadOfNoEpg() {
        fixture.show(immersive, guidePending = true)
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-immersive-loading").assertExists()
        compose.onNodeWithTag("channels-immersive-1-loading", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("No program information", useUnmergedTree = true).assertCountEquals(0)
        fixture.channelsView = ChannelsView(ChannelsLayout.LIST)
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("channel-programme-loading", useUnmergedTree = true)
            .fetchSemanticsNodes().isNotEmpty())
        compose.onAllNodesWithText("No program information", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun immersiveBackgroundFollowsFocusAfterAnOrdinaryEntry() {
        fixture.show(immersive, imageLoader = fixture.fixtureArt())
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-immersive-art").assertExists()
        repeat(7) { fixture.key(Key.DirectionRight) }
        fixture.awaitFocus(card(8))
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-art").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.onNodeWithTag("channels-immersive-title").assertTextEquals("No program information")
    }

    @Test fun immersiveBackgroundMatchesLogoCardsWithTheLogo() {
        fixture.show(immersive.toggledProgramArt(), playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        fixture.awaitFocus(card(1))
        // The logo comes with its backdrop, once that has loaded.
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-art").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
    }

    @Test fun onlyImmersiveDrawsABackdrop() {
        fixture.show(grid, playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        fixture.awaitFocus(card(1))
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-background").assertDoesNotExist()
        fixture.channelsView = list
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-background").assertDoesNotExist()
        compose.onNodeWithTag("channels-backdrop").assertDoesNotExist()
        fixture.channelsView = immersive
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.onNodeWithTag("channels-immersive-background").assertExists()
    }

    @Test fun logoCardsMarkThePlayingChannelFocusedOrNot() {
        val playing = hasTestTag("channel-playing-indicator") and hasAnyAncestor(card(1))
        fixture.show(ChannelsView(ChannelsLayout.IMMERSIVE, programArt = emptySet()),
            playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)), warmPlayback = true, playingLive = ChannelId(1))
        fixture.awaitFocus(card(1))
        compose.onNode(playing, useUnmergedTree = true).assertExists()
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(2))
        compose.onNode(playing, useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag("channel-playing-indicator") and hasAnyAncestor(card(2)), useUnmergedTree = true)
            .assertDoesNotExist()
        compose.runOnIdle { fixture.channelsView = ChannelsView(ChannelsLayout.GRID) }
        compose.onNode(playing, useUnmergedTree = true).assertExists()
    }

    @Test fun immersiveChannelNamesAreOptionalAndThePlayingMarkFindsAPlaceWithoutThem() {
        // The name line sits below the card's own surface, so the mark is found by itself: only channel 1 plays.
        val playing = hasTestTag("channel-playing-indicator")
        fixture.show(immersive, imageLoader = fixture.fixtureArt(), playerReturn = PlayerReturnFocus(ChannelId(1), ChannelId(1)),
            warmPlayback = true, playingLive = ChannelId(1))
        fixture.awaitFocus(card(1))
        compose.onNodeWithTag("channels-immersive-background").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-art").assertDoesNotExist()
        // By default the picture card's logo plate names the channel and nothing goes below.
        compose.onNodeWithTag("channels-immersive-1-art-picon", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("channels-immersive-1-identity", useUnmergedTree = true).assertDoesNotExist()
        assertPlaybackAtPictureStart("channels-immersive-1", playing)
        compose.runOnIdle { fixture.channelsView = immersive.toggledChannelNames() }
        compose.onNodeWithTag("channels-immersive-1-identity", useUnmergedTree = true).assertTextEquals("1 Ridge Earth")
        compose.onNode(card(1)).assertIsFocused()
        assertPlaybackAtPictureStart("channels-immersive-1", playing)
        // Logo cards name their channel below too once names are on.
        compose.runOnIdle { fixture.channelsView = immersive.toggledProgramArt().toggledChannelNames() }
        compose.onNodeWithTag("channels-immersive-1-identity", useUnmergedTree = true).assertTextEquals("1 Ridge Earth")
        compose.onNode(playing, useUnmergedTree = true).assertExists()
        fixture.key(Key.DirectionRight)
        fixture.awaitFocus(card(2))
        val secondName = compose.onNodeWithTag("channels-immersive-2-identity", useUnmergedTree = true)
        secondName.assertExists()
        compose.runOnIdle { fixture.channelsView = immersive.toggledProgramArt() }
        secondName.assertDoesNotExist()
        compose.onNode(card(2)).assertIsFocused()
    }

    private fun assertPlaybackAtPictureStart(tag: String, playing: SemanticsMatcher) {
        val mark = compose.onNode(playing, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val picture = compose.onNodeWithTag("$tag-art", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("status is at the picture's top start",
            mark.left >= picture.left && mark.right <= picture.center.x &&
                mark.top >= picture.top && mark.bottom <= picture.center.y)
    }

}
