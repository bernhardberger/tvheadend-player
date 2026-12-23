package at.bernhardberger.tvhplayer.ui

import at.bernhardberger.tvhplayer.di.PlayerStatsLevel

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.pressUntilFocused
import at.bernhardberger.tvhplayer.testutil.LeanbackFeature

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.CacheStatistics
import at.bernhardberger.tvheadend.sdk.core.DvrConfigId
import at.bernhardberger.tvheadend.sdk.core.DvrConfiguration
import at.bernhardberger.tvhplayer.settings.AppLanguage
import at.bernhardberger.tvhplayer.settings.WarmPlaybackMode
import at.bernhardberger.tvhplayer.settings.ClockFormat
import at.bernhardberger.tvhplayer.settings.GuideProgramSelection
import at.bernhardberger.tvhplayer.settings.UiSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.settings.testUserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import at.bernhardberger.tvhplayer.ui.components.depth.*
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.ui.player.PlaybackOptionsSheetContent
import at.bernhardberger.tvhplayer.core.PlaybackOptionsPage
import at.bernhardberger.tvhplayer.settings.AspectRatioMode
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.settings.GuideRows
import at.bernhardberger.tvhplayer.settings.GuideView
import at.bernhardberger.tvhplayer.ui.screens.guide.GuideViewOptionsPanel
import at.bernhardberger.tvhplayer.core.ChannelScopeVisibility
import at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerUiState
import at.bernhardberger.tvheadend.sdk.core.ChannelTag
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult
import at.bernhardberger.tvhplayer.ui.screens.*
import at.bernhardberger.tvhplayer.ui.screens.settings.*
import at.bernhardberger.tvhplayer.viewmodels.CacheClearState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Host-only native-graphics production Compose tests; no device, server or app graph. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class SettingsDepthNavigationTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val leanback = LeanbackFeature()
    private lateinit var captureView: View

    @Test fun nestedHeadingHintUsesTheLogicalStartGutterAndDirectionInRtl() {
        val navigation = DepthNavigationState(DepthStack(listOf(DepthFrame("root"))))
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TVHeadendPlayerTheme {
                    val levels = listOf("root", "child").associateWith { id ->
                        val title = if (id == "child") "عنوان إعدادات طويل يعرض اسم الملف الشخصي لهذه الغرفة" else "عنوان الإعدادات"
                        settingsLevel(id, title, listOf(settingsRow("leaf", "اختيار")))
                    }
                    DepthNavigation(navigation, levels, { error("Unexpected level") },
                        columnWidth = 340.dp, columnGap = 92.dp, contentPadding = PaddingValues(64.dp),
                        initialFocusEnabled = false)
                }
            }
        }
        compose.onNodeWithTag("depth-back-hint").assertDoesNotExist()
        compose.runOnIdle { navigation.update(DepthStack(listOf(DepthFrame("root"), DepthFrame("child")))) }
        compose.waitForIdle()
        val after = compose.onNodeWithTag("settings-level-child").fetchSemanticsNode().boundsInRoot
        val hint = compose.onNodeWithTag("depth-back-hint").fetchSemanticsNode().boundsInRoot
        assertEquals("RTL hint is beyond the logical start", after.right + 8, hint.left, 1f)
        assertEquals("Hint is centered on the first line", capitalCenter("settings-level-child", expectedLineCount = 2), hint.center.y, 1f)
        val pixels = compose.onNodeWithTag("depth-back-hint").captureToImage().toPixelMap()
        fun inkCenter(y: Int): Double = (0 until pixels.width).filter {
            kotlin.math.abs(pixels[it, y].luminance() - pixels[0, 0].luminance()) > 0.01f
        }.average()
        assertTrue("RTL chevron points right",
            inkCenter(pixels.height / 2) > inkCenter(pixels.height / 3))
        compose.onNodeWithTag("depth-back-hint")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused)).assertHasNoClickAction()
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi")
    fun deeperSettingsRemainExposedToAccessibilityThroughPushAndPop() {
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                Box(Modifier.semantics { testTagsAsResourceId = true }) {
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(),
                            settingsPlayerLevel(SettingsPlayerUiState(), {}),
                            settingsWarmPlaybackLevel(WarmPlaybackMode.ON) {}),
                            initialFocusEnabled = !drawerActive, contentPadding = padding)
                    }
                }
            }
        }
        assertAccessibleSettings(SETTINGS_ROOT, "settings-row-PLAYER")
        compose.onNodeWithTag("depth-back-hint").assertDoesNotExist()
        val rootHeading = compose.onNodeWithTag("depth-heading").fetchSemanticsNode().boundsInRoot
        captureBackHint("settings-root", SETTINGS_ROOT)
        press(Key.DirectionCenter)
        assertAccessibleSettings(SettingsSection.PLAYER.name, "settings-row-autoplay")
        val hint = compose.onNodeWithTag("depth-back-hint").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag("settings-level-PLAYER").fetchSemanticsNode().boundsInRoot
        val density = captureView.resources.displayMetrics.density
        assertEquals("Hint ends in the start gutter", title.left - 8 * density, hint.right, 1f)
        assertEquals("Hint is centered on the capitals", capitalCenter("settings-level-PLAYER"), hint.center.y, 1f)
        assertEquals("Hint does not change the headline band", rootHeading,
            compose.onNodeWithTag("depth-heading").fetchSemanticsNode().boundsInRoot)
        captureBackHint("settings-level1", SettingsSection.PLAYER.name)
        compose.pressUntilFocused(hasTestTag("settings-row-$WARM_PLAYBACK_LEVEL"))
        press(Key.DirectionRight)
        assertAccessibleSettings(WARM_PLAYBACK_LEVEL, "settings-row-ON")
        val deeperHint = compose.onNodeWithTag("depth-back-hint").fetchSemanticsNode().boundsInRoot
        val deeperTitle = compose.onNodeWithTag("settings-level-$WARM_PLAYBACK_LEVEL").fetchSemanticsNode().boundsInRoot
        assertEquals(deeperTitle.left - 8 * density, deeperHint.right, 1f)
        assertEquals(capitalCenter("settings-level-$WARM_PLAYBACK_LEVEL"), deeperHint.center.y, 1f)
        captureBackHint("settings-level2", WARM_PLAYBACK_LEVEL)
        press(Key.Back)
        assertAccessibleSettings(SettingsSection.PLAYER.name, "settings-row-$WARM_PLAYBACK_LEVEL")
        press(Key.Back)
        assertAccessibleSettings(SETTINGS_ROOT, "settings-row-PLAYER")
    }

    private fun capitalCenter(tag: String, expectedLineCount: Int = 1): Float {
        val node = compose.onNodeWithTag(tag)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(expectedLineCount, layout.lineCount)
        val metrics = RuntimeEnvironment.getApplication().resources.displayMetrics
        val paint = android.graphics.Paint().apply { textSize = layout.layoutInput.style.fontSize.value * metrics.scaledDensity }
        val capitals = android.graphics.Rect()
        paint.getTextBounds("H", 0, 1, capitals)
        return node.fetchSemanticsNode().boundsInRoot.top + layout.firstBaseline - capitals.height() / 2f
    }

    private fun captureBackHint(name: String, level: String) {
        if (!CaptureOutput.enabled) return
        val heading = compose.onNodeWithTag("depth-heading").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag("settings-level-$level").fetchSemanticsNode().boundsInRoot
        val hint = compose.onAllNodesWithTag("depth-back-hint").fetchSemanticsNodes().singleOrNull()?.boundsInRoot
        compose.runOnIdle {
            val bitmap = Bitmap.createBitmap(captureView.width, captureView.height, Bitmap.Config.ARGB_8888)
            captureView.draw(Canvas(bitmap))
            CaptureOutput.writePng(File("build/outputs/back-hint/$name.png"), bitmap)
            CaptureOutput.writeText(File("build/outputs/back-hint/$name.txt")) {
                "Production SettingsScreenNavigation + SideRail; ${bitmap.width}x${bitmap.height}; " +
                    "English; fontScale=1.0; offline native Robolectric; no video or physical-TV proof\n" +
                    "hint=$hint; headline=$heading; title=$title\n"
            }
            bitmap.recycle()
        }
    }

    private fun assertAccessibleSettings(level: String, focusedRow: String) {
        compose.onNodeWithTag(focusedRow).assertIsFocused()
        compose.runOnIdle {
            val nodes = accessibilityNodes()
            fun tagged(tag: String) = nodes.singleOrNull { it.tag == tag }
            for (tag in listOf("depth-active", "settings-level-$level", focusedRow)) {
                val node = tagged(tag)
                assertNotNull("Accessibility provider omitted $tag", node)
                assertTrue("Accessibility node $tag must be visible", node!!.visibleToUser)
                assertFalse("Accessibility node $tag must have bounds: ${node.bounds}", node.bounds.isEmpty)
            }
            assertTrue(tagged(focusedRow)!!.focused)
            val exposedLevels = nodes.mapNotNull { it.tag }
                .filter { it.startsWith("settings-level-") }
            assertEquals("Inactive headings must stay hidden", listOf("settings-level-$level"), exposedLevels)
            assertFalse("Decorative hint must stay hidden from accessibility",
                nodes.any { it.tag == "depth-back-hint" && it.visibleToUser })
        }
        compose.onNodeWithTag("depth-active").assertIsDisplayed()
        compose.onNodeWithTag(focusedRow).assertIsDisplayed()
    }

    private class AccessibleNode(
        val tag: String?,
        val visibleToUser: Boolean,
        val bounds: android.graphics.Rect,
        val focused: Boolean,
        val checkable: Boolean,
        val checked: Boolean,
        val selected: Boolean,
    )

    /**
     * Walk only child IDs published by the platform provider, not Compose's test semantics tree.
     * Fields are read while real node infos are enabled, so assertions never depend on the shadow.
     */
    private fun accessibilityNodes(): List<AccessibleNode> {
        // The default Robolectric ANI shadow stores synthetic children instead of platform IDs.
        // Use real IDs and ask Compose's provider for each child, without a device connection.
        val property = "robolectric.useRealAni"
        val previous = System.getProperty(property)
        System.setProperty(property, "true")
        try {
            val provider = requireNotNull(captureView.accessibilityNodeProvider)
            val childId = AccessibilityNodeInfo::class.java.getDeclaredMethod("getChildId", Int::class.javaPrimitiveType)
            childId.isAccessible = true
            val nodes = mutableListOf<AccessibleNode>()
            fun visit(id: Int) {
                val node = requireNotNull(provider.createAccessibilityNodeInfo(id))
                val bounds = android.graphics.Rect()
                node.getBoundsInScreen(bounds)
                nodes += AccessibleNode(node.viewIdResourceName, node.isVisibleToUser, bounds, node.isFocused,
                    node.isCheckable, node.isChecked, node.isSelected)
                repeat(node.childCount) { index ->
                    val packedId = childId.invoke(node, index) as Long
                    visit((packedId shr 32).toInt())
                }
            }
            visit(View.NO_ID)
            return nodes
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
        }
    }

    @Test fun autoplayAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("autoplay")

    @Test fun timeshiftAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("timeshift")

    @Test fun continueAutomaticallyAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("continue-automatically")

    @Test fun tunnelingAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("tunneling")

    @Test fun passthroughAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("audio-passthrough", SettingsSection.AUDIO)

    @Test fun audioDescriptionAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("audio-description", SettingsSection.AUDIO)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun channelNumbersAreReachableAccessibleAndPersistAfterReopeningGeneral() {
        val data = at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore(testUserPreferences())
        var store by mutableStateOf(UiSettingsStore(data))
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.GENERAL.name)
                val settings by store.settings.collectAsState(initial = UiSettings())
                val scope = rememberCoroutineScope()
                ApplyUiPresentationSettings(settings)
                Box(Modifier.semantics { testTagsAsResourceId = true }) {
                    SettingsScreenNavigation(navigation, listOf(settingsRootLevel()) + settingsGeneralLevels(
                        settings, AppLanguage.SYSTEM, CacheStatistics.EMPTY, CacheClearState.IDLE,
                        onSelectLanguage = {}, onClearCache = {},
                        onToggleChannelNumbers = { scope.launch { store.setShowChannelNumbers(!settings.showChannelNumbers) } },
                    ))
                }
            }
        }
        try {
            compose.onNodeWithTag("settings-row-GENERAL").assertIsFocused()
            press(Key.DirectionCenter)
            repeat(2) { press(Key.DirectionDown) }
            assertAccessibleSwitch("settings-row-channel-numbers", checked = true)
            compose.onNodeWithText("Turn off if your remote has no number keys").assertExists()
            press(Key.DirectionCenter)
            assertAccessibleSwitch("settings-row-channel-numbers", checked = false)
            assertFalse(runBlocking { UiSettingsStore(data).settings.first().showChannelNumbers })
            compose.runOnIdle { assertFalse(at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown) }
            press(Key.Back)
            compose.onNodeWithTag("settings-row-GENERAL").assertIsFocused()
            compose.runOnIdle { store = UiSettingsStore(data) }
            press(Key.DirectionCenter)
            assertAccessibleSwitch("settings-row-channel-numbers", checked = false)
            press(Key.DirectionCenter)
            assertAccessibleSwitch("settings-row-channel-numbers", checked = true)
            assertTrue(runBlocking { UiSettingsStore(data).settings.first().showChannelNumbers })
        } finally {
            compose.runOnIdle { at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = true }
        }
    }

    @Test fun allChannelsAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("all-channels", SettingsSection.CHANNEL_TAGS)

    @Test fun channelTagAccessibilityCheckedStateTracksCenterAndReentry() =
        switchAccessibilityCheckedStateTracksCenterAndReentry("1", SettingsSection.CHANNEL_TAGS)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun switchAccessibilityCheckedStateTracksCenterAndReentry(
        rowId: String, section: SettingsSection = SettingsSection.PLAYER,
    ) {
        var ui by mutableStateOf(SettingsPlayerUiState(autoStartPlayback = false, timeshiftEnabled = false,
            tunnelingEnabled = false, audioPassthroughEnabled = false, audioDescription = false,
            continueAutomatically = false))
        var visibility by mutableStateOf(ChannelScopeVisibility(configured = true,
            allChannelsVisible = rowId != "all-channels", visibleTagIds = setOf(ChannelTagId(2))))
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, section.name)
                Box(Modifier.semantics { testTagsAsResourceId = true }) {
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(),
                            settingsPlayerLevel(ui,
                                onTimeshiftEnabledChanged = { ui = ui.copy(timeshiftEnabled = it) },
                                onAutoStartPlaybackChanged = { ui = ui.copy(autoStartPlayback = it) },
                                onContinueAutomaticallyChanged = { ui = ui.copy(continueAutomatically = it) },
                                onTunnelingEnabledChanged = {
                                    ui = ui.copy(tunnelingEnabled = it, tunnelingFallbackActive = false)
                                }),
                            settingsAudioLevel(ui,
                                onAudioPassthroughEnabledChanged = { ui = ui.copy(audioPassthroughEnabled = it) },
                                onAudioDescriptionChanged = { ui = ui.copy(audioDescription = it) }),
                            settingsChannelTagsLevel(listOf(
                                ChannelTag.create(ChannelTagId(1), name = "Favorites", channelIds = emptyList()),
                                ChannelTag.create(ChannelTagId(2), name = "Entertainment", channelIds = emptyList())),
                                visibility, loaded = true, failed = false, onRetry = {}, onToggle = { tag ->
                                    visibility = if (tag == null) visibility.copy(allChannelsVisible = !visibility.allChannelsVisible)
                                    else visibility.copy(visibleTagIds = if (tag in visibility.visibleTagIds)
                                        visibility.visibleTagIds - tag else visibility.visibleTagIds + tag)
                                })) + settingsGeneralLevels(UiSettings(), AppLanguage.SYSTEM, CacheStatistics.EMPTY,
                            CacheClearState.IDLE, onSelectLanguage = {}, onClearCache = {}),
                            initialFocusEnabled = !drawerActive, contentPadding = padding)
                    }
                }
            }
        }
        press(Key.DirectionCenter)
        val tag = "settings-row-$rowId"
        compose.pressUntilFocused(hasTestTag(tag))
        assertAccessibleSwitch(tag, checked = false)
        press(Key.DirectionCenter)
        assertAccessibleSwitch(tag, checked = true)
        if (rowId == "tunneling") {
            compose.runOnIdle { ui = ui.copy(tunnelingFallbackActive = true) }
            compose.onNodeWithTag(tag).assert(hasText(RuntimeEnvironment.getApplication()
                .getString(at.bernhardberger.tvhplayer.presentation.R.string.tunneling_setting_fallback)))
            assertAccessibleSwitch(tag, checked = true)
        }
        press(Key.Back)
        compose.onNodeWithTag("settings-row-${section.name}").assertIsFocused()
        press(Key.DirectionCenter)
        assertAccessibleSwitch(tag, checked = true)
        press(Key.DirectionCenter)
        assertAccessibleSwitch(tag, checked = false)
    }

    private fun assertAccessibleSwitch(tag: String, checked: Boolean) {
        val matcher = if (tag == "stats") hasText("Stats for nerds") and isToggleable() else hasTestTag(tag)
        compose.onNode(matcher).assertIsFocused().assertIsDisplayed().let {
            if (checked) it.assertIsOn() else it.assertIsOff()
        }
        compose.runOnIdle {
            val matching = accessibilityNodes().filter {
                // Stats has one toggle and no tag; its label is a published child of the row.
                if (tag == "stats") it.checkable else it.tag == tag
            }
            assertEquals("Exactly one platform node must own $tag; focused=${matching.map { it.focused }}",
                1, matching.size)
            val node = matching.single()
            assertTrue("$tag must own platform input focus", node.focused)
            assertTrue("$tag must be visible", node.visibleToUser)
            assertTrue("$tag must be checkable", node.checkable)
            assertEquals("$tag platform checked state must match its switch", checked, node.checked)
            // Compose maps Selected to checked for non-Tab roles, not to platform isSelected.
            assertFalse("$tag must not expose platform selection in addition to checked", node.selected)
        }
        compose.onNode(matcher).let { if (checked) it.assertIsSelected() else it.assertIsNotSelected() }
    }

    @Test fun statsAccessibilityCheckedStateTracksCenter() {
        showPanelSwitch("stats")
        compose.onNode(hasText("Off") and isSelectable()).assertIsFocused().assertIsSelected()
        press(Key.DirectionDown)
        compose.onNodeWithText("Stream path").assertIsFocused().assertIsNotSelected()
        press(Key.DirectionCenter)
        compose.onNode(hasText("Stream path") and isSelectable()).assertIsSelected()
        press(Key.DirectionDown)
        compose.onNodeWithText("Stream path + debug details").assertIsFocused().assertIsNotSelected()
        press(Key.DirectionCenter)
        compose.onNode(hasText("Stream path + debug details") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("Stream path") and isSelectable()).assertIsNotSelected()
    }
    @Test fun channelArtAccessibilityCheckedStateTracksCenter() = panelSwitchAccessibility("channels-view-program-art")
    @Test fun channelNamesAccessibilityCheckedStateTracksCenter() = panelSwitchAccessibility("channels-view-channel-names")
    @Test fun guideHeadlineAccessibilityCheckedStateTracksCenter() {
        showPanelSwitch("guide-view-headline")
        assertPanelSwitchAccessibility("guide-view-headline")
        press(Key.DirectionDown)
        assertPanelSwitchAccessibility("guide-view-genre-colors")
    }

    private fun panelSwitchAccessibility(tag: String) {
        showPanelSwitch(tag)
        assertPanelSwitchAccessibility(tag)
    }

    private fun assertPanelSwitchAccessibility(tag: String) {
        assertAccessibleSwitch(tag, checked = false)
        press(Key.DirectionCenter)
        assertAccessibleSwitch(tag, checked = true)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        assertAccessibleSwitch(tag, checked = true)
        press(Key.DirectionCenter)
        assertAccessibleSwitch(tag, checked = false)
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun showPanelSwitch(tag: String) {
        var stats by mutableStateOf(PlayerStatsLevel.OFF)
        var channels by mutableStateOf(ChannelsView(layout = ChannelsLayout.GRID, programArt = emptySet()))
        var guide by mutableStateOf(GuideView(rows = GuideRows.REGULAR, headline = false, genreColors = false))
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    when {
                        tag == "stats" -> PlaybackOptionsSheetContent(
                            page = PlaybackOptionsPage.STATS, audioTracks = emptyList(), subtitleTracks = emptyList(),
                            tracksResolving = false, aspectRatio = AspectRatioMode.FIT, statsLevel = stats,
                            onPageChange = {}, onAudioTrackSelected = {}, onSubtitleTrackSelected = {},
                            onAspectRatioChange = {}, onStatsLevelChange = { stats = it })
                        tag.startsWith("channels") -> ChannelsViewOptionsPanel(channels, { channels = it }, {})
                        else -> GuideViewOptionsPanel(guide, { guide = it }, {})
                    }
                }
            }
        }
        compose.waitForIdle()
        val downCount = when (tag) {
            "stats" -> 0
            "channels-view-program-art" -> 1
            "channels-view-channel-names", "guide-view-headline" -> 2
            else -> 3
        }
        if (tag.startsWith("channels")) {
            assertAccessibleChoice("channels-view-layout-grid", selected = true)
            assertAccessibleChoice("channels-view-layout-list", selected = false)
        } else if (tag.startsWith("guide")) {
            assertAccessibleChoice("guide-view-rows-regular", selected = true)
            assertAccessibleChoice("guide-view-rows-dense", selected = false)
        }
        repeat(downCount) { press(Key.DirectionDown) }
    }

    private fun assertAccessibleChoice(tag: String, selected: Boolean) {
        compose.onNodeWithTag(tag).let { if (selected) it.assertIsSelected() else it.assertIsNotSelected() }
        compose.runOnIdle {
            val matching = accessibilityNodes().filter { it.tag == tag }
            assertEquals("Exactly one platform node must own $tag", 1, matching.size)
            val node = matching.single()
            assertTrue(node.visibleToUser)
            assertTrue(node.checkable)
            assertEquals("$tag retains native checked state for its choice", selected, node.checked)
            assertFalse("$tag is a choice, not a platform-selected Tab", node.selected)
        }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun settingsRadioAccessibilitySelectionIsUnchanged() {
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                Box(Modifier.semantics { testTagsAsResourceId = true }) {
                    val navigation = rememberDepthNavigationState(WARM_PLAYBACK_LEVEL)
                    SettingsScreenNavigation(navigation, listOf(settingsWarmPlaybackLevel(WarmPlaybackMode.ON) {}))
                }
            }
        }
        assertAccessibleChoice("settings-row-ON", selected = true)
        assertAccessibleChoice("settings-row-AUDIO_ONLY", selected = false)
        press(Key.DirectionDown)
        compose.onNodeWithTag("settings-row-AUDIO_ONLY").assertIsFocused()
        assertAccessibleChoice("settings-row-ON", selected = true)
        assertAccessibleChoice("settings-row-AUDIO_ONLY", selected = false)
    }

    @Test fun browsingChoiceUsesCurrentSelectionCommitsOnlyOnOkAndRestoresParent() {
        var mode by mutableStateOf(WarmPlaybackMode.ON)
        compose.setContent {
            TVHeadendPlayerTheme {
                val navigation = rememberDepthNavigationState(SettingsSection.PLAYER.name, WARM_PLAYBACK_LEVEL)
                SettingsScreenNavigation(navigation, listOf(
                    settingsPlayerLevel(SettingsPlayerUiState(warmPlaybackMode = mode), {}),
                    settingsWarmPlaybackLevel(mode) { mode = it; navigation.pop() }))
            }
        }
        compose.onNode(isFocused() and hasText("While browsing") and hasText("Show picture")).assertExists()
        press(Key.DirectionRight)
        compose.onNodeWithText("Show picture").assertIsFocused().assertIsSelected()
        press(Key.DirectionDown)
        compose.onNodeWithText("Sound only").assertIsFocused().assertIsNotSelected()
        assertEquals(WarmPlaybackMode.ON, mode)
        press(Key.Back)
        compose.onNode(isFocused() and hasText("While browsing")).assertExists()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Show picture").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("While browsing") and hasText("Sound only")).assertExists()
        assertEquals(WarmPlaybackMode.AUDIO_ONLY, mode)
        press(Key.DirectionCenter)
        compose.onNodeWithText("Sound only").assertIsFocused().assertIsSelected()
        press(Key.DirectionDown)
        compose.onNodeWithText("Stop").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(WarmPlaybackMode.OFF, mode)
        compose.onNode(isFocused() and hasText("While browsing") and hasText("Stop")).assertExists()
    }

    @Test fun recordingMarksChoiceLevelsBackToTheRowThatOpenedThem() {
        leanback.enable()
        compose.setContent {
            TVHeadendPlayerTheme {
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                SettingsScreenNavigation(navigation, listOf(
                    settingsRootLevel(),
                    settingsPlayerLevel(SettingsPlayerUiState(), {}),
                    settingsAdBreaksLevel(at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK) { navigation.pop() },
                    settingsSkipLandingLevel(at.bernhardberger.tvhplayer.settings.SkipLanding.END) { navigation.pop() }))
            }
        }
        press(Key.DirectionCenter)
        for (title in listOf("Ad breaks", "Skip lands")) {
            var downs = 0
            while (compose.onAllNodes(isFocused() and hasText(title)).fetchSemanticsNodes().isEmpty()) {
                check(++downs < 20) { "$title row not reachable" }
                press(Key.DirectionDown)
            }
            val before = compose.onNode(isFocused() and hasText(title) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            if (title == "Ad breaks") {
                val top = compose.onNodeWithTag("depth-heading").fetchSemanticsNode().boundsInRoot.bottom
                val bottom = compose.onNodeWithTag("depth-active").fetchSemanticsNode().boundsInRoot.bottom
                assertEquals("scrolled focus uses the whole viewport", top + .3f * (bottom - top), before.top,
                    with(compose.density) { 2.dp.toPx() })
            }
            press(Key.DirectionCenter)
            press(Key.Back)
            val after = compose.onNode(isFocused() and hasText(title) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertEquals("$title keeps its place in the list", before, after)
        }
        var downs = 0
        while (compose.onAllNodes(isFocused() and hasText("Tunneled playback")).fetchSemanticsNodes().isEmpty()) {
            check(++downs < 30) { "last row not reachable" }
            press(Key.DirectionDown)
        }
        press(Key.Back)
        press(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("Tunneled playback") and hasClickAction()).assertExists()
    }

    @Test fun aMoveInTheFrameBackRestoredFocusIsTheRowOkActsOn() {
        leanback.enable()
        var continueAutomatically by mutableStateOf(SettingsPlayerUiState().continueAutomatically)
        compose.setContent {
            TVHeadendPlayerTheme {
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                SettingsScreenNavigation(navigation, listOf(
                    settingsRootLevel(),
                    settingsPlayerLevel(SettingsPlayerUiState(continueAutomatically = continueAutomatically), {},
                        onContinueAutomaticallyChanged = { continueAutomatically = it }),
                    settingsKeepChannelLevel(20) { navigation.pop() },
                    settingsAdBreaksLevel(at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK) { navigation.pop() }))
            }
        }
        press(Key.DirectionCenter)
        var downs = 0
        while (compose.onAllNodes(isFocused() and hasText("Ad breaks")).fetchSemanticsNodes().isEmpty()) {
            check(++downs < 20) { "Ad breaks row not reachable" }
            press(Key.DirectionDown)
        }
        press(Key.DirectionCenter)
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.Back) }
        var frames = 0
        while (compose.onAllNodes(isFocused() and hasText("Ad breaks") and hasClickAction()).fetchSemanticsNodes().isEmpty()) {
            check(++frames < 60) { "Back never restored the row" }
            compose.mainClock.advanceTimeByFrame()
        }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val restored = compose.onNode(isFocused() and hasTestTag("settings-row-continue-automatically"))
        restored.assertIsOff()
        press(Key.DirectionCenter)
        restored.assertIsOn()
    }

    @Test fun recordingsLevelNeedsAProfileChoiceOrRecordingSpace() {
        val profile = at.bernhardberger.tvheadend.sdk.core.DvrConfiguration(
            at.bernhardberger.tvheadend.sdk.core.DvrConfigId("default"), "", "")
        compose.setContent {
            TVHeadendPlayerTheme {
                assertTrue(settingsRecordingLevels(listOf(profile), null) {}.isEmpty())
                val spaceOnly = settingsRecordingLevels(listOf(profile), null, "412 GB free of 2 TB") {}
                assertTrue(spaceOnly.single().rows.map { it.item.id } == listOf(RECORDING_SPACE_ROW))
                assertFalse(settingsRootLevel(showRecordings = false).rows.any { it.item.id == RECORDINGS_LEVEL })
                assertTrue(settingsRootLevel(showRecordings = true).rows.any { it.item.id == RECORDINGS_LEVEL })
                val sections = listOf(SettingsSection.GENERAL, SettingsSection.PROFILES, SettingsSection.CONNECTION,
                    SettingsSection.CHANNEL_TAGS, SettingsSection.PLAYER, SettingsSection.AUDIO).map { it.name }
                assertEquals(sections + SettingsSection.APPLIANCE.name + ABOUT_LEVEL,
                    settingsRootLevel().rows.map { it.item.id })
            }
        }
    }

    @Test fun aOneProfileServerOpensRecordingsOnTheReadOnlySpaceRow() {
        val profiles = listOf(DvrConfiguration(DvrConfigId("default"), "", ""))
        compose.setContent {
            TVHeadendPlayerTheme {
                SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, RECORDINGS_LEVEL),
                    listOf(settingsRootLevel(showRecordings = true)) +
                        settingsRecordingLevels(profiles, null, "412 GB free of 2 TB") {})
            }
        }
        compose.onNodeWithText("Recordings").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Recording space", substring = true).assertIsFocused()
        compose.onNodeWithText("412 GB free of 2 TB", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("Recording profile").assertCountEquals(0)
        press(Key.DirectionCenter)
        compose.onNodeWithText("Recording space", substring = true).assertIsFocused()
    }

    @Test fun recordingSpaceFollowsTheProfileChoice() {
        val profiles = listOf(DvrConfiguration(DvrConfigId("default"), "", ""),
            DvrConfiguration(DvrConfigId("archive"), "Archive", ""))
        compose.setContent {
            TVHeadendPlayerTheme {
                SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, RECORDINGS_LEVEL),
                    listOf(settingsRootLevel(showRecordings = true)) +
                        settingsRecordingLevels(profiles, null, "412 GB free of 2 TB") {})
            }
        }
        compose.onNodeWithText("Recordings").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Recording profile", substring = true).assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Recording space", substring = true).assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("Recording profile", substring = true).assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Default profile").assertIsFocused()
    }

    @Test fun recordingProfileSelectionPersistsAndRestoresFocus() {
        val default = at.bernhardberger.tvheadend.sdk.core.DvrConfigId("default")
        val archive = at.bernhardberger.tvheadend.sdk.core.DvrConfigId("archive")
        val profiles = listOf(at.bernhardberger.tvheadend.sdk.core.DvrConfiguration(default, "", ""),
            at.bernhardberger.tvheadend.sdk.core.DvrConfiguration(archive, "Archive", ""))
        val store = UiSettingsStore(RuntimeEnvironment.getApplication())
        runBlocking { store.setRecordingProfile(at.bernhardberger.tvheadend.sdk.core.DvrConfigId("removed")) }
        compose.setContent {
            TVHeadendPlayerTheme {
                val settings by store.settings.collectAsState(initial = UiSettings())
                val scope = rememberCoroutineScope()
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, RECORDINGS_LEVEL)
                SettingsScreenNavigation(navigation, listOf(settingsRootLevel(showRecordings = true)) +
                    settingsRecordingLevels(profiles, settings.recordingProfileId) { id ->
                        scope.launch { store.setRecordingProfile(id); navigation.pop() }
                    })
            }
        }
        compose.onNodeWithText("Recordings").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Recording profile").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Default profile").assertIsFocused().assertIsSelected()
        press(Key.DirectionDown)
        compose.onNodeWithText("Archive").assertIsFocused().assertIsNotSelected()
        assertEquals("removed", runBlocking { store.settings.first().recordingProfileId?.value })
        press(Key.DirectionCenter)
        // Real DataStore IO: await the persisted recording profile, not just the picker state.
        compose.waitUntil { runBlocking { store.settings.first().recordingProfileId == archive } }
        // Observed UI after DataStore IO: persistence can precede picker pop and focus restoration.
        compose.waitUntilExactlyOneExists(hasText("Recording profile") and isFocused())
        compose.onNodeWithText("Recording profile").assertIsFocused()
        assertEquals(archive, runBlocking { UiSettingsStore(RuntimeEnvironment.getApplication()).settings.first().recordingProfileId })
        press(Key.DirectionCenter)
        compose.onNodeWithText("Archive").assertIsFocused().assertIsSelected()
        press(Key.Back)
        compose.onNodeWithText("Recording profile").assertIsFocused()
    }

    @Test fun recordingProfileBelowFoldKeepsFocusInListOnRightEntry() =
        recordingProfileBelowFold(Key.DirectionRight, delayedPreference = false)

    @Test fun recordingProfileLoadedAfterEntryFocusesSelectionWithoutDrawerHandoff() =
        recordingProfileBelowFold(Key.DirectionRight, delayedPreference = true)

    @Test fun recordingProfilesLoadedAfterEntryFocusSelectionWithoutDrawerHandoff() =
        recordingProfileBelowFold(Key.DirectionRight, delayedPreference = false, delayedProfiles = true)

    @Test fun recordingProfileLatePreferenceDoesNotOverrideViewerNavigation() {
        val profiles = (0..29).map { index ->
            DvrConfiguration(DvrConfigId("profile-$index"), "Profile $index", "")
        }
        var preferred by mutableStateOf<DvrConfigId?>(null)
        compose.setContent {
            TVHeadendPlayerTheme {
                SettingsScreenNavigation(rememberDepthNavigationState(RECORDING_PROFILE_LEVEL),
                    settingsRecordingLevels(profiles, preferred) {})
            }
        }
        compose.onNodeWithText("Profile 0").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Profile 1").assertIsFocused()
        compose.runOnIdle { preferred = profiles[25].id }
        compose.onNodeWithText("Profile 1").assertIsFocused().assertIsNotSelected()
    }

    private fun recordingProfileBelowFold(entryKey: Key, delayedPreference: Boolean, delayedProfiles: Boolean = false) {
        val allProfiles = (0..29).map { index ->
            DvrConfiguration(DvrConfigId("profile-$index"), "Profile $index", "")
        }
        var profiles by mutableStateOf(if (delayedProfiles) allProfiles.take(2) else allProfiles)
        var preferred by mutableStateOf(if (delayedPreference) null else allProfiles[25].id)
        compose.setContent {
            TVHeadendPlayerTheme {
                val navigation = rememberDepthNavigationState(RECORDINGS_LEVEL)
                SideRail(currentRoute = AppDestination.SETTINGS,
                    onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                    SettingsScreenNavigation(navigation,
                        settingsRecordingLevels(profiles, preferred) { id ->
                            preferred = id
                            navigation.pop()
                        }, initialFocusEnabled = !drawerActive, contentPadding = padding)
                }
            }
        }
        compose.onNodeWithText("Recording profile").assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(entryKey) }
        assertProfileListKeepsFocusEveryFrame()
        if (delayedPreference || delayedProfiles) {
            compose.onNodeWithText("Profile 0").assertIsFocused()
            compose.runOnIdle { preferred = allProfiles[25].id; profiles = allProfiles }
            assertProfileListKeepsFocusEveryFrame()
        }
        compose.onNodeWithText("Profile 25").assertIsFocused().assertIsSelected().assertIsDisplayed()
        // Restoring an off-screen row from the list top places it in the readable band, not under the top fade.
        val row = compose.onNodeWithText("Profile 25").fetchSemanticsNode().boundsInRoot
        val pane = compose.onNodeWithTag("depth-active").fetchSemanticsNode().boundsInRoot
        assertTrue("Profile 25 sits at the list top: $row in $pane", row.top >= pane.top + row.height)
        compose.mainClock.autoAdvance = true
        press(Key.DirectionDown)
        compose.onNodeWithText("Profile 26").assertIsFocused().assertIsNotSelected()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Recording profile").assertIsFocused()
        assertEquals(profiles[26].id, preferred)
        press(if (!delayedPreference && !delayedProfiles) Key.DirectionCenter else entryKey)
        compose.onNodeWithText("Profile 26").assertIsFocused().assertIsSelected()
        press(Key.Back)
        compose.onNodeWithText("Recording profile").assertIsFocused()
        // A cached preview must also track a selection changed while its parent is active.
        compose.runOnIdle { preferred = profiles[2].id }
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(entryKey) }
        assertProfileListKeepsFocusEveryFrame()
        compose.onNodeWithText("Profile 2").assertIsFocused().assertIsSelected()
    }

    private fun assertProfileListKeepsFocusEveryFrame() {
        repeat(75) { frame ->
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            compose.onNodeWithTag("nav-settings").assertIsNotFocused()
            val focused = compose.onAllNodes(isFocused() and hasAnyAncestor(hasTestTag("depth-active")))
                .fetchSemanticsNodes()
            assertEquals("Profile list lost focus at frame $frame", 1, focused.size)
        }
    }

    private val qrDescription = "QR code for the appliance companion setup steps"

    @Test fun missingCompanionLevelPreviewsOpensASetupReaderAndBackKeepsTheLevel() {
        compose.setContent {
            TVHeadendPlayerTheme {
                SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.APPLIANCE.name),
                    listOf(settingsRootLevel(), settingsApplianceLevel(false, {}, false)))
            }
        }
        // Focusing the root row previews the level like every other section.
        compose.onNode(isFocused() and hasText("Appliance")).assertExists()
        val preview = hasAnyAncestor(hasTestTag("depth-preview"))
        compose.onNode(hasText("Appliance companion") and preview, useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Not installed") and preview, useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Appliance setup") and preview, useUnmergedTree = true).assertExists()
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText("Appliance companion") and hasText("Not installed")).assertExists()
        press(Key.DirectionDown)
        compose.onNode(isFocused() and hasText("Appliance setup")).assertExists()
        compose.onNode(isDialog()).assertDoesNotExist()
        press(Key.DirectionCenter)
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithTag("player-info-reading").assertIsFocused()
        val window = compose.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        val qr = compose.onNodeWithContentDescription(qrDescription)
        qr.assertIsDisplayed()
        val qrBounds = qr.fetchSemanticsNode().boundsInRoot
        val text = compose.onNodeWithTag("details-full-description").fetchSemanticsNode().boundsInRoot
        assertTrue("QR $qrBounds fits the window $window",
            qrBounds.left >= window.left && qrBounds.right <= window.right &&
                qrBounds.top >= window.top && qrBounds.bottom <= window.bottom)
        assertTrue("QR $qrBounds sits right of the text $text", qrBounds.left >= text.right)
        pressReader(Key.Back)
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(isFocused() and hasText("Appliance setup")).assertExists()
        compose.onNodeWithText("Not installed").assertExists()
        press(Key.Back)
        compose.onNode(isFocused() and hasText("Appliance")).assertExists()
        // Previewed again, not left open.
        compose.onNode(hasText("Appliance setup") and preview, useUnmergedTree = true).assertExists()
    }

    @Test fun installingCompanionWhileItsReaderIsOpenClosesItAndKeepsTheLevelWorking() =
        installingCompanionKeepsTheLevelWorking(readerOpen = true)

    @Test fun installingCompanionWhileItsLevelIsOpenKeepsFocusOnSetupAndBackWorking() =
        installingCompanionKeepsTheLevelWorking(readerOpen = false)

    private fun installingCompanionKeepsTheLevelWorking(readerOpen: Boolean) {
        var installed by mutableStateOf(false)
        var setups = 0
        compose.setContent {
            TVHeadendPlayerTheme {
                SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.APPLIANCE.name),
                    listOf(settingsRootLevel(), settingsApplianceLevel(false, { setups++ }, installed)))
            }
        }
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        if (readerOpen) {
            press(Key.DirectionCenter)
            compose.onNode(isDialog()).assertExists()
        } else {
            compose.onNode(isFocused() and hasText("Appliance setup")).assertExists()
        }
        compose.runOnIdle { installed = true }
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNode(isFocused() and hasText("Appliance setup")).assertExists()
        compose.onNodeWithText("Not installed").assertDoesNotExist()
        press(Key.DirectionCenter)
        assertEquals(1, setups)
        press(Key.Back)
        compose.onNode(isFocused() and hasText("Appliance")).assertExists()
    }

    /** A Settings link names its section; the root opens with that section's row focused, wherever it sits now. */
    @Test fun everySectionLinkFocusesItsOwnRootRow() {
        var section by mutableStateOf(SettingsSection.GENERAL)
        compose.setContent {
            TVHeadendPlayerTheme {
                key(section) {
                    SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, section.name),
                        listOf(settingsRootLevel()))
                }
            }
        }
        val labels = mapOf(SettingsSection.GENERAL to "General", SettingsSection.PROFILES to "Profiles",
            SettingsSection.CONNECTION to "Connection",
            SettingsSection.CHANNEL_TAGS to "Channel groups", SettingsSection.PLAYER to "Playback",
            SettingsSection.AUDIO to "Audio & subtitles", SettingsSection.APPLIANCE to "Appliance")
        assertEquals(SettingsSection.entries.toSet(), labels.keys)
        for ((linked, label) in labels) {
            compose.runOnIdle { section = linked }
            compose.waitForIdle()
            compose.onNode(isFocused() and hasText(label)).assertExists()
        }
    }

    @Test fun connectionRootRowShowsTheStatusTitle() {
        lateinit var status: ConnectionOverviewStatus
        compose.setContent {
            TVHeadendPlayerTheme {
                status = connectionOverviewStatus(
                    at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult.anonymous(at.bernhardberger.tvheadend.sdk.core.ServerProfileId.generate(), "offline.invalid", 9982),
                    at.bernhardberger.tvhplayer.viewmodels.AppConnectionPresentation(at.bernhardberger.tvhplayer.core.ConnectionUiState.Error(
                        at.bernhardberger.tvhplayer.data.ConnectionFailureKind.UNREACHABLE,
                        at.bernhardberger.tvheadend.sdk.core.SessionRecoveryDisposition.EXPLICIT_RETRY)))
                SettingsScreenNavigation(rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.CONNECTION.name),
                    listOf(settingsRootLevel(connectionStatus = status)))
            }
        }
        assertEquals(ConnectionOverviewState.OFFLINE, status.state)
        compose.onNode(isFocused() and hasText("Connection") and hasText(status.title)).assertExists()
        // No other root row carries a value.
        compose.onNodeWithText("General").assert(hasText("General") and !hasText(status.title))
    }

    @Test fun keepTunedWaitsForTimeshiftAndNeverOpensWhileOff() {
        var ui by mutableStateOf(SettingsPlayerUiState(timeshiftEnabled = false, keepChannelMinutes = 10))
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                SettingsScreenNavigation(navigation, listOf(settingsRootLevel(),
                    settingsPlayerLevel(ui, { ui = ui.copy(timeshiftEnabled = it) }),
                    settingsKeepChannelLevel(ui.keepChannelMinutes) { ui = ui.copy(keepChannelMinutes = it); navigation.pop() }))
            }
        }
        val keep = "Keep paused TV tuned"
        press(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-$KEEP_CHANNEL_LEVEL"))
        compose.onNode(isFocused() and hasText(keep) and hasText("Available when “Timeshift” is on"))
            .assertIsNotEnabled()
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        compose.onNode(isFocused() and hasText(keep)).assertExists()
        assertEquals(SettingsSection.PLAYER.name, navigation.stack.active.levelId)
        compose.pressUntilFocused(hasTestTag("settings-row-timeshift"), Key.DirectionUp)
        press(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-$KEEP_CHANNEL_LEVEL"))
        compose.onNode(isFocused() and hasText(keep) and hasText("10 minutes")).assertIsEnabled()
        press(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("10 minutes")).assertIsSelected()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText(keep) and hasText("20 minutes")).assertExists()
    }

    @Test fun streamProfileRowOpensItsChoicePageOnTheSavedProfile() {
        val observation = at.bernhardberger.tvheadend.sdk.core.SessionObservation.create(
            at.bernhardberger.tvheadend.sdk.core.SessionState.Ready(at.bernhardberger.tvheadend.sdk.core.ServerCapabilities.create(
                streaming = at.bernhardberger.tvheadend.sdk.core.CapabilityAccess.ALLOWED,
                dvrWrite = at.bernhardberger.tvheadend.sdk.core.CapabilityAccess.ALLOWED)),
            at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.ChannelCatalog.create()),
            at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.EpgSnapshot.create()),
            at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.DvrSnapshot.create()))
        val profiles = listOf("htsp", "pass", "webtv-h264").mapIndexed { index, name ->
            at.bernhardberger.tvheadend.sdk.core.StreamProfile(
                at.bernhardberger.tvheadend.sdk.core.StreamProfileId((index + 1).toString().padStart(32, '0')), name, "")
        }
        val available = StreamProfilesResult.Available.create(profiles, requireNotNull(observation.currentSession))
        var ui by mutableStateOf(SettingsPlayerUiState(connected = true, profiles = available, selectedProfileId = profiles[1].id))
        val picks = mutableListOf<at.bernhardberger.tvheadend.sdk.core.StreamProfileId?>()
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                SettingsScreenNavigation(navigation, listOf(settingsRootLevel(), settingsPlayerLevel(ui, {}),
                    settingsStreamProfileLevel(ui) { picks += it; ui = ui.copy(selectedProfileId = it); navigation.pop() }))
            }
        }
        press(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-$STREAM_PROFILE_LEVEL"))
        val row = "Stream profile"
        compose.onNode(isFocused() and hasText(row) and hasText("pass")).assertIsEnabled()
        press(Key.DirectionCenter)
        assertEquals(STREAM_PROFILE_LEVEL, navigation.stack.active.levelId)
        compose.onNode(isFocused() and hasText("pass")).assertIsSelected()
        compose.onNodeWithText("How Tvheadend prepares the stream for this TV").assertIsDisplayed()
        // A page left open across a disconnect shows only why, as a row that offers nothing.
        compose.runOnIdle { ui = ui.copy(profiles = StreamProfilesResult.Failed(TvheadendFailure.NOT_READY), connected = false) }
        compose.onNodeWithText("Not connected").assertIsNotEnabled()
        compose.runOnIdle { ui = ui.copy(profiles = available, connected = true) }
        compose.waitForIdle()
        // Back leaves without choosing.
        press(Key.Back)
        compose.onNode(isFocused() and hasText(row)).assertExists()
        assertEquals(emptyList<Any?>(), picks)
        press(Key.DirectionCenter)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        compose.onNode(isFocused() and hasText("Server default")).assertIsNotSelected()
        press(Key.DirectionCenter)
        assertEquals(listOf(null), picks)
        compose.onNode(isFocused() and hasText(row) and hasText("Server default")).assertExists()

        // Without a server list the row says why and stays closed, even through Right.
        for ((profilesState, connected, why) in listOf(
            Triple(StreamProfilesResult.Failed(TvheadendFailure.NOT_READY), false, "Not connected"),
            Triple(StreamProfilesResult.Failed(TvheadendFailure.ACCESS_DENIED), true, "Stream profiles aren’t available"),
        )) {
            compose.runOnIdle { ui = ui.copy(profiles = profilesState, connected = connected) }
            compose.onNode(isFocused() and hasText(row) and hasText(why)).assertIsNotEnabled()
            press(Key.DirectionCenter)
            press(Key.DirectionRight)
            assertEquals(SettingsSection.PLAYER.name, navigation.stack.active.levelId)
        }
    }

    @Test fun playerAutoplayPersistsAndRestoresFocus() {
        val store = UiSettingsStore(at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore(
            at.bernhardberger.tvhplayer.settings.testUserPreferences(),
        ))
        compose.setContent {
            TVHeadendPlayerTheme {
                val settings by store.settings.collectAsState(initial = UiSettings())
                val scope = rememberCoroutineScope()
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                val player = settingsPlayerLevel(SettingsPlayerUiState(autoStartPlayback = settings.autoStartPlayback),
                    {}, onAutoStartPlaybackChanged = { enabled ->
                        scope.launch { store.setAutoStartPlayback(enabled) }
                    })
                SettingsScreenNavigation(navigation, listOf(settingsRootLevel(), player))
            }
        }
        val autoplay = "Start playback when the app opens"
            press(Key.DirectionCenter)
            compose.onNodeWithText(autoplay).assertIsFocused().assertIsOff()
            assertFalse(runBlocking { store.settings.first().autoStartPlayback })
            press(Key.DirectionCenter)
            // Real DataStore IO: await persisted autoplay enablement.
            compose.waitUntil { runBlocking { store.settings.first().autoStartPlayback } }
            // Observed UI after DataStore IO: the row must collect the independently emitted value.
            compose.waitUntil { compose.onAllNodes(hasText(autoplay) and isOn()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(autoplay).assertIsFocused().assertIsOn()
            press(Key.Back)
            compose.onNode(isFocused() and hasText("Playback") and hasClickAction()).assertExists()
            press(Key.DirectionCenter)
            compose.onNodeWithText(autoplay).assertIsFocused().assertIsOn()
            press(Key.DirectionCenter)
            // Real DataStore IO: await persisted autoplay disablement.
            compose.waitUntil { !runBlocking { store.settings.first().autoStartPlayback } }
            // Observed UI after DataStore IO: the row must collect the independently emitted value.
            compose.waitUntil { compose.onAllNodes(hasText(autoplay) and isOff()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(autoplay).assertIsFocused().assertIsOff()
            press(Key.Back)
    }

    private fun press(key: Key) {
        compose.pressKey(key)
    }

    /** A dialog reader is a second window, so keys go to its focused reading box. */
    private fun pressReader(key: Key) {
        compose.onNodeWithTag("player-info-reading").performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /**
     * OK reaches the focused library row itself: the depth host must not consume
     * DPAD_CENTER in preview, so the row's press state and onClick run. Leaf
     * activation comes from that onClick, exactly once per press.
     */
    @Test fun okIsDeliveredToTheFocusedRowNotConsumedByTheHost() {
        var leafCalls = 0
        var hostSawCenterUp = false
        compose.setContent {
            TVHeadendPlayerTheme {
                Box(Modifier.onKeyEvent { event ->
                    if (event.key == Key.DirectionCenter && event.type == KeyEventType.KeyUp) hostSawCenterUp = true
                    false
                }) {
                    SettingsScreenNavigation(rememberDepthNavigationState("root"), listOf(
                        settingsLevel("root", "Settings", listOf(settingsRow("leaf", "Leaf", onClick = { leafCalls++ }))),
                    ))
                }
            }
        }
        compose.onNodeWithText("Leaf").assertIsFocused()
        compose.onNodeWithText("Leaf").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, leafCalls)
        // Row consumed the click on release; the outer host never had to.
        assertFalse(hostSawCenterUp)
    }

    /**
     * Enter/Back before the fade or before the slide settles must keep focus and
     * activation on the latest visit. Outgoing copies cannot commit.
     */
    @Test fun interruptedPushAndPopFocusLatestAndDropStaleActivation() {
        var activations = 0
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("root")
                SettingsScreenNavigation(navigation, listOf(
                    settingsLevel("root", "Root", listOf(
                        settingsRow("child", "Open child", child = "child"),
                        settingsRow("leaf", "Leaf", onClick = { activations++ }),
                    )),
                    settingsLevel("child", "Child", listOf(
                        settingsRow("inner", "Inner", onClick = { activations++ }),
                    )),
                ))
            }
        }
        compose.onNodeWithText("Open child").assertIsFocused()
        for (delay in listOf(100L, 400L)) {
            compose.mainClock.autoAdvance = false
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.mainClock.advanceTimeBy(delay)
            compose.onRoot().performKeyInput { pressKey(Key.Back) }
            compose.mainClock.advanceTimeBy(delay)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("stale activation after interrupt $delay", 0, activations)
            assertEquals(2, navigation.stack.frames.size)
            compose.onNodeWithText("Inner").assertIsFocused()
            compose.mainClock.autoAdvance = false
            compose.onRoot().performKeyInput { pressKey(Key.Back) }
            compose.mainClock.advanceTimeBy(delay)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("stale inner activation after pop-push $delay", 0, activations)
            assertEquals(2, navigation.stack.frames.size)
            compose.onNodeWithText("Inner").assertIsFocused()
            press(Key.Back)
            compose.onNodeWithText("Open child").assertIsFocused()
        }
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(1, activations)
    }

    /**
     * Path reuse updates the live row callback on recomposition. The activate
     * lambda from the first visit must stay inert after leave + re-enter of the
     * same path — invoking that retained original, not a later outgoing copy.
     */
    @Test fun retainedActivateFromEarlierVisitDoesNotCommitAfterReentry() {
        var activations = 0
        var retainedActivate: (() -> Unit)? = null
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("root")
                SettingsScreenNavigation(navigation, listOf(
                    settingsLevel("root", "Root", listOf(
                        settingsRow("child", "Open child", child = "child"),
                        DepthRow(DepthItem("leaf"), { activations++ }) { modifier, activate ->
                            SideEffect { if (retainedActivate == null) retainedActivate = activate }
                            Button(onClick = activate, modifier = modifier) { Text("Leaf") }
                        },
                    )),
                    settingsLevel("child", "Child", listOf(
                        settingsRow("inner", "Inner"),
                    )),
                ))
            }
        }
        compose.waitForIdle()
        val original = retainedActivate
        assertNotNull("original active callback was never captured", original)
        val firstVisit = navigation.stack.visit
        press(Key.DirectionCenter)
        compose.onNodeWithText("Inner").assertIsFocused()
        assertTrue(navigation.stack.visit > firstVisit)
        press(Key.Back)
        compose.onNodeWithText("Open child").assertIsFocused()
        val returnedVisit = navigation.stack.visit
        assertTrue("re-entry must be a new visit", returnedVisit > firstVisit)
        assertEquals(1, navigation.stack.frames.size)
        original!!.invoke()
        compose.waitForIdle()
        assertEquals("retained first-visit activate committed after re-entry", 0, activations)
        assertEquals(returnedVisit, navigation.stack.visit)
        assertEquals(1, navigation.stack.frames.size)
        compose.onNodeWithText("Open child").assertIsFocused()
    }

    /**
     * isCurrent can drop without a new visit. The first-visit activate lambda must
     * read latest ownership, not the captured active flag.
     */
    @Test fun retainedActivateDoesNotCommitAfterOwnerLosesCurrentWithoutNewVisit() {
        var activations = 0
        var retainedActivate: (() -> Unit)? = null
        var current by mutableStateOf(true)
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("root")
                SettingsScreenNavigation(
                    navigation,
                    listOf(
                        settingsLevel("root", "Root", listOf(
                            settingsRow("child", "Open child", child = "child"),
                            DepthRow(DepthItem("leaf"), { activations++ }) { modifier, activate ->
                                SideEffect { if (retainedActivate == null) retainedActivate = activate }
                                Button(onClick = activate, modifier = modifier) { Text("Leaf") }
                            },
                        )),
                        settingsLevel("child", "Child", listOf(settingsRow("inner", "Inner"))),
                    ),
                    isCurrent = current,
                )
            }
        }
        compose.waitForIdle()
        val original = retainedActivate
        assertNotNull(original)
        compose.onNodeWithText("Open child").assertIsFocused()
        val visit = navigation.stack.visit
        val frames = navigation.stack.frames.size
        compose.runOnIdle { current = false }
        compose.waitForIdle()
        assertEquals(visit, navigation.stack.visit)
        original!!.invoke()
        compose.waitForIdle()
        assertEquals(0, activations)
        assertEquals(visit, navigation.stack.visit)
        assertEquals(frames, navigation.stack.frames.size)
        assertEquals("child", navigation.stack.active.focusedItemId)
    }

    /**
     * Off-screen restore must not request the captured item after a newer focus
     * lands before the suspended restore finishes.
     */
    @Test fun offscreenRestoreDoesNotStealNewerFocus() {
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("root")
                SettingsScreenNavigation(navigation, listOf(
                    settingsLevel("root", "Root", (0..18).map { index ->
                        settingsRow("row-$index", "Item $index", child = "child")
                    }),
                    settingsLevel("child", "Child", listOf(settingsRow("inner", "Inner"))),
                ))
            }
        }
        repeat(12) { press(Key.DirectionDown) }
        compose.onNodeWithText("Item 12").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Inner").assertIsFocused()
        val items = (0..18).map { DepthItem("row-$it", "child") }
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.Back) }
        compose.mainClock.advanceTimeBy(16)
        compose.runOnIdle { navigation.update(navigation.stack.focus("row-11", items)) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("row-11", navigation.stack.active.focusedItemId)
        assertEquals(1, navigation.stack.frames.size)
    }

    @Test fun rootGeneralLanguageChoiceAndSwitchAreExplicitAndRestoreParent() {
        var language by mutableStateOf(AppLanguage.SYSTEM)
        var clockFormat by mutableStateOf(ClockFormat.SYSTEM)
        var guideSelection by mutableStateOf(GuideProgramSelection.SHOW_DETAILS)
        var languageCalls = 0
        var clearCalls = 0
        lateinit var navigation: DepthNavigationState
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.GENERAL.name)
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                    SettingsScreenNavigation(navigation,
                        listOf(settingsRootLevel()) + settingsGeneralLevels(
                            UiSettings(clockFormat = clockFormat, guideProgramSelection = guideSelection), language, CacheStatistics.EMPTY,
                            CacheClearState.IDLE,
                            { languageCalls++; navigation.pop(); language = it }, { clearCalls++ },
                            onSelectClockFormat = { navigation.pop(); clockFormat = it },
                            onSelectGuideProgram = { navigation.pop(); guideSelection = it }),
                        initialFocusEnabled = !drawerActive, contentPadding = padding)
                }
            }
        }
        compose.onNodeWithText("General").assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNodeWithText("App language").assertIsFocused()
        assertEquals(0, languageCalls)
        press(Key.DirectionRight)
        compose.onNodeWithText("Follow system").assertIsFocused()
        // The picker follows the build's list: Čeština, Dansk, then Deutsch (Deutschland).
        repeat(3) { press(Key.DirectionDown) }
        compose.onNodeWithText("Deutsch (Deutschland)").assertIsFocused()
        assertEquals(0, languageCalls)
        press(Key.DirectionCenter)
        compose.onNodeWithText("App language").assertIsFocused()
        compose.onNodeWithText("Deutsch (Deutschland)").assertExists()
        assertEquals(1, languageCalls)
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("App language").assertIsFocused()
        assertEquals(SettingsSection.GENERAL.name, navigation.stack.active.levelId)
        press(Key.DirectionDown)
        compose.onNodeWithText("Clock format").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithText("Follow system").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        compose.onNodeWithText("Clock format").assertIsFocused()
        compose.onNodeWithText("12-hour (8:15 PM)").assertExists()
        assertEquals(ClockFormat.TWELVE_HOUR, clockFormat)
        press(Key.DirectionDown)
        compose.onNodeWithText("Channel numbers").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithTag("settings-row-guide-program-selection").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithTag("settings-row-SHOW_DETAILS").assertIsFocused()
        press(Key.DirectionDown)
        assertEquals(GuideProgramSelection.SHOW_DETAILS, guideSelection)
        press(Key.DirectionCenter)
        assertEquals(GuideProgramSelection.START_WATCHING, guideSelection)
        compose.onNodeWithTag("settings-row-guide-program-selection").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithTag("settings-row-START_WATCHING").assertIsFocused()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        compose.onNodeWithText("Clear cache").assertIsFocused()
        compose.onNodeWithText("0.0 MB in use").assertExists()
        press(Key.DirectionCenter)
        assertEquals(1, clearCalls)
        press(Key.DirectionLeft)
        compose.onNodeWithText("General").assertIsFocused()
        val width = compose.onNodeWithText("General").fetchSemanticsNode().boundsInRoot.width
        press(Key.DirectionLeft)
        compose.onNodeWithTag("nav-settings").assertIsFocused()
        assertEquals(width, compose.onNodeWithText("General").fetchSemanticsNode().boundsInRoot.width)
        press(Key.DirectionRight)
        compose.onNodeWithText("General").assertIsFocused()
        assertEquals(1, navigation.stack.frames.size)
    }

    @Test fun storedLanguageNoLongerShippedSelectsNoRowAndFollowSystemClearsIt() {
        var selected: AppLanguage? = null
        compose.setContent {
            TVHeadendPlayerTheme {
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.GENERAL.name)
                SettingsScreenNavigation(navigation,
                    listOf(settingsRootLevel()) + settingsGeneralLevels(
                        // Arabic has resources but is left out of the 0.3.0 picker.
                        UiSettings(), AppLanguage("ar"), CacheStatistics.EMPTY, CacheClearState.IDLE,
                        { navigation.pop(); selected = it }, {}))
            }
        }
        press(Key.DirectionCenter)
        compose.onNodeWithText("App language").assertIsFocused()
        compose.onNodeWithText(AppLanguage("ar").nativeName()).assertExists()
        press(Key.DirectionRight)
        compose.onNodeWithText("Follow system").assertIsFocused()
        compose.onAllNodes(isSelected()).assertCountEquals(0)
        val deutsch = compose.onNodeWithText("Deutsch (Deutschland)", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()
        assertEquals("de-DE", deutsch.spanStyles.single().item.localeList?.first()?.toLanguageTag())
        press(Key.DirectionCenter)
        assertEquals(AppLanguage.SYSTEM, selected)
    }

    @Test fun fourNestedLevelsConsumeHeldEntryAndPopRestoreScrolledParent() {
        lateinit var navigation: DepthNavigationState
        var leafCalls = 0
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("level-0")
                val levels = (0..3).map { depth -> settingsLevel("level-$depth", "Depth $depth",
                    (0..18).map { index -> settingsRow("row-$index", "Level $depth item $index",
                        child = if (depth < 3) "level-${depth + 1}" else null,
                        onClick = { leafCalls++ }) }) }
                SettingsScreenNavigation(navigation, levels)
            }
        }
        repeat(12) { press(Key.DirectionDown) }
        val parentBounds = compose.onNodeWithText("Level 0 item 12").fetchSemanticsNode().boundsInRoot
        // The focused row's own onClick commits on key release, so the library
        // press state can run; the press itself must not enter.
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, navigation.stack.frames.size)
        compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onNodeWithText("Level 1 item 0").assertIsFocused()
        assertEquals(2, navigation.stack.frames.size)
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        assertEquals(4, navigation.stack.frames.size)
        assertEquals(0, leafCalls)
        press(Key.DirectionRight)
        assertEquals(0, leafCalls)
        press(Key.DirectionCenter)
        assertEquals(1, leafCalls)
        repeat(3) { press(Key.DirectionLeft) }
        compose.onNodeWithText("Level 0 item 12").assertIsFocused()
        assertEquals(parentBounds, compose.onNodeWithText("Level 0 item 12").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun missingAndEmptyRowsRecoverWithoutStaleFocusOrPreview() {
        var rows by mutableStateOf(listOf("one", "two", "three"))
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                navigation = rememberDepthNavigationState("root")
                SettingsScreenNavigation(navigation, listOf(settingsLevel("root", "Root",
                    rows.map { settingsRow(it, it, child = "child-$it") })))
            }
        }
        press(Key.DirectionDown)
        compose.onNodeWithText("two").assertIsFocused()
        compose.runOnIdle { rows = listOf("one", "three") }
        compose.onNodeWithText("three").assertIsFocused()
        assertEquals("child-three", navigation.stack.previewKey(rows.map { DepthItem(it, "child-$it") })?.childLevelId)
        compose.runOnIdle { rows = emptyList() }
        compose.onNode(hasText("Settings unavailable") and hasClickAction()).assertIsFocused()
    }

    @Test fun deferredEntryDynamicChannelRecoveryAndOtherSettingsStayActionOnly() {
        var ready by mutableStateOf(false)
        var loaded by mutableStateOf(false)
        var failed by mutableStateOf(false)
        var retries = 0
        var toggles = 0
        var settingsActions = 0
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                captureView = LocalView.current
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.CHANNEL_TAGS.name)
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(),
                            settingsChannelTagsLevel(emptyList(), ChannelScopeVisibility(), loaded, failed,
                                { retries++ }, { toggles++ }),
                            settingsPlayerLevel(SettingsPlayerUiState(profiles = StreamProfilesResult.Failed(TvheadendFailure.ACCESS_DENIED)),
                                { settingsActions++ }, { settingsActions++ }, { settingsActions++ }),
                            settingsAudioLevel(SettingsPlayerUiState(), { settingsActions++ }, { settingsActions++ }),
                            settingsApplianceLevel(false, { settingsActions++ }, companionInstalled = true),
                        ), initialFocusEnabled = ready && !drawerActive, contentPadding = padding)
                }
            }
        }
        compose.onNodeWithText("Channel groups").assertIsNotFocused()
        compose.runOnIdle { ready = true }
        compose.onNodeWithText("Channel groups").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle { failed = true }
        compose.onNodeWithText("Retry").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(1, retries)
        compose.runOnIdle { loaded = true; failed = false }
        compose.onNodeWithText("All channels").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(0, toggles)
        press(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-PLAYER"))
        press(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-timeshift"))
        assertEquals(0, settingsActions)
        press(Key.DirectionCenter)
        assertEquals(1, settingsActions)
        press(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-AUDIO"))
        press(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-audio-passthrough"))
        assertEquals(1, settingsActions)
        press(Key.DirectionCenter)
        assertEquals(2, settingsActions)
        press(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-APPLIANCE"))
        press(Key.DirectionCenter)
        assertEquals(2, settingsActions)
        press(Key.DirectionCenter)
        assertEquals(3, settingsActions)
    }

}
