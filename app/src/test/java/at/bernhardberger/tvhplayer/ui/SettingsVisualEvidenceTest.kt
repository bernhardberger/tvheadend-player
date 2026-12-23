package at.bernhardberger.tvhplayer.ui

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.pressUntilFocused
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvhplayer.testutil.LeanbackFeature
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.view.KeyEvent as NativeKey
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import at.bernhardberger.tvheadend.sdk.core.CacheStatistics
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.settings.AppLanguage
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.UiSettings
import at.bernhardberger.tvhplayer.settings.UserProfile
import at.bernhardberger.tvhplayer.settings.UserProfileMode
import at.bernhardberger.tvhplayer.settings.UserProfiles
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.ui.components.ListBottomFadeHeight
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.ui.components.depth.*
import at.bernhardberger.tvhplayer.ui.player.DebugVideoBackdrop
import at.bernhardberger.tvhplayer.ui.notifications.AppNoticePresentation
import at.bernhardberger.tvhplayer.ui.screens.*
import at.bernhardberger.tvhplayer.ui.screens.settings.*
import at.bernhardberger.tvhplayer.viewmodels.CacheClearState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlinx.coroutines.Dispatchers

/** Matched production-composable evidence. Optional approved still stays outside application resources. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsVisualEvidenceTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val leanback = LeanbackFeature()
    private lateinit var view: View

    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_AR_XB)
    fun pseudoArXbSettingsDepthStaysVisible() = settingsDepthStaysVisible(PseudoLocaleEvidence.AR_XB)

    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_EN_XA)
    fun pseudoEnXaSettingsDepthStaysVisible() = settingsDepthStaysVisible(PseudoLocaleEvidence.EN_XA)

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_ZH_HANT)
    fun traditionalChineseSettingsDepth() = settingsDepthStaysVisible(PseudoLocaleEvidence.ZH_HANT)

    @OptIn(ExperimentalTestApi::class)
    private fun settingsDepthStaysVisible(locale: String) {
        compose.setContent {
            TVHeadendPlayerTheme {
                view = LocalView.current
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.GENERAL.name)
                SideRail(currentRoute = AppDestination.SETTINGS, onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                    SettingsScreenNavigation(navigation, listOf(settingsRootLevel()) +
                        settingsGeneralLevels(UiSettings(), AppLanguage.SYSTEM, CacheStatistics.EMPTY, CacheClearState.IDLE, {}, {}) +
                        settingsAboutLevels(SessionState.Disconnected), initialFocusEnabled = !drawerActive, contentPadding = padding)
                }
            }
        }
        if (locale == PseudoLocaleEvidence.ZH_HANT) PseudoLocaleEvidence.assertLocalized(locale, view)
        else PseudoLocaleEvidence.assertGenerated(locale, view)
        val column = compose.onNodeWithTag("depth-active")
        val root = column.fetchSemanticsNode().boundsInRoot
        assertTrue(root.width > 0f)
        fun assertPage(row: String, page: String) {
            val bounds = column.fetchSemanticsNode().boundsInRoot
            assertEquals("$page fills the same visible column as the root", root.width, bounds.width, .5f)
            assertEquals("$page rests on the root's keyline", root.left, bounds.left, .5f)
            compose.onNodeWithTag("settings-row-$row").assertIsFocused().assertIsDisplayed()
            if (CaptureOutput.enabled) capture("$locale-font1.0-depth-$page")
        }
        val towardStart = if (locale == PseudoLocaleEvidence.AR_XB) Key.DirectionRight else Key.DirectionLeft
        val towardEnd = if (locale == PseudoLocaleEvidence.AR_XB) Key.DirectionLeft else Key.DirectionRight
        fun send(key: Key, action: Int, repeat: Int = 0) {
            compose.onRoot().performKeyPress(KeyEvent(NativeKey(0, 0, action, key.nativeKeyCode, repeat)))
            compose.waitForIdle()
        }
        val rail = compose.onNodeWithTag("nav-settings")
        val general = compose.onNodeWithTag("settings-row-${SettingsSection.GENERAL.name}")
        send(towardEnd, NativeKey.ACTION_DOWN)
        rail.assertIsNotFocused()
        send(towardEnd, NativeKey.ACTION_DOWN, repeat = 1)
        send(towardEnd, NativeKey.ACTION_UP)
        rail.assertIsNotFocused()
        assertPage(LANGUAGE_LEVEL, "general")
        compose.pressKey(towardEnd)
        assertPage("system", "language")
        compose.pressKey(towardStart)
        compose.onNodeWithTag("settings-row-$LANGUAGE_LEVEL").assertIsFocused().assertIsDisplayed()
        repeat(3) { compose.pressKey(Key.DirectionDown) }
        assertPage("guide-program-selection", "guide-selection-preview")
        compose.pressKey(towardEnd)
        assertPage("SHOW_DETAILS", "guide-selection")
        compose.pressKey(towardStart)
        compose.pressKey(towardStart)
        general.assertIsFocused().assertIsDisplayed()
        compose.pressUntilFocused(hasTestTag("settings-row-$ABOUT_LEVEL"))
        compose.onNodeWithTag("settings-row-$ABOUT_LEVEL").assertIsFocused()
        compose.pressKey(towardEnd)
        assertPage("version", "about")
        compose.pressKey(towardStart)
        val about = compose.onNodeWithTag("settings-row-$ABOUT_LEVEL")
        send(towardStart, NativeKey.ACTION_DOWN)
        about.assertIsFocused()
        rail.assertIsNotFocused()
        send(towardStart, NativeKey.ACTION_UP)
        rail.assertIsFocused()
    }

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun warmPlaybackChoice() {
        var mode by mutableStateOf(at.bernhardberger.tvhplayer.settings.WarmPlaybackMode.ON)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    val navigation = rememberDepthNavigationState(SettingsSection.PLAYER.name, WARM_PLAYBACK_LEVEL)
                    Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) {
                        SideRail(currentRoute = AppDestination.SETTINGS,
                            onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                            SettingsScreenNavigation(navigation, listOf(
                                settingsPlayerLevel(at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerUiState(warmPlaybackMode = mode), {}),
                                settingsWarmPlaybackLevel(mode) { mode = it; navigation.pop() }),
                                initialFocusEnabled = !drawerActive, contentPadding = padding)
                        }
                    }
                }
            }
        }
        compose.onNode(isFocused() and hasText("While browsing")).assertExists()
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText("Show picture").assertIsFocused().assertIsSelected()
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionCenter)
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText("Sound only").assertIsFocused().assertIsSelected()
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionCenter)
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText("Stop").assertIsFocused().assertIsSelected()
        compose.pressKey(Key.Back)
        compose.onNode(isFocused() and hasText("While browsing") and hasText("Stop")).assertExists()
    }

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun englishNormal() = captureStates("en", 1f, captures = true)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun englishSettingsBehaviour() = captureStates("en", 1f, captures = false)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun englishEnlarged() = captureStates("en", 1.3f, captures = false)

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun applianceCompanionMissing() = captureAppliance(false)

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun applianceCompanionInstalled() = captureAppliance(true)

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun userProfiles() {
        val full = UserProfile("full", "Living room", UserProfileMode.FULL, listOf("shared"), "shared")
        val simple = full.copy(id = "simple", name = "Evening viewer", mode = UserProfileMode.SIMPLE)
        val longName = full.copy(id = "long",
            name = "Family room upstairs next to the window where we watch the evening news together")
        var profiles by mutableStateOf(UserProfiles(listOf(full, simple), simple))
        val owner = AppProfileOwner(FakeTvheadendSession(), FakeServerProfileStore(),
            PlayerSettingsStore(InMemoryPreferencesDataStore()), Dispatchers.Main, { ServerProfileEditReadResult.Missing })
        val still = FixtureArt.art("still-ridge-light").asImageBitmap()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PROFILES.name)
                    Box(Modifier.fillMaxSize()) {
                        Image(still, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        WarmPlaybackScrim()
                        SideRail(currentRoute = AppDestination.SETTINGS, onRootBack = {}, onNavigate = {}) { padding, active ->
                            UserProfileSettings(navigation, profiles, owner, { _, _ -> }) { levels, editor, closeEditor, dialog, closeDialog ->
                                SettingsScreenNavigation(navigation, listOf(settingsRootLevel(activeUserName = simple.name)) + levels,
                                    initialFocusEnabled = !active, contentPadding = padding,
                                    setup = editor, onCloseSetup = closeEditor, dialog = dialog, onCloseDialog = closeDialog)
                            }
                        }
                    }
                }
            }
        }
        fun record(state: String, focus: String) {
            compose.onNodeWithTag(focus).assertIsFocused()
            capture("en-font1.0-profiles-$state", pivotGeometry = "focusedTag=$focus")
        }
        record("root", "settings-row-PROFILES")
        compose.pressKey(Key.DirectionCenter)
        record("level", "settings-row-${userProfileRowId(simple.id)}")
        compose.pressKey(Key.DirectionCenter)
        compose.pressUntilFocused(hasTestTag("settings-row-profile-pause-and-rewind"))
        record("simple-switches", "settings-row-profile-pause-and-rewind")
        compose.onNodeWithTag("settings-row-profile-guide").assertExists()
        compose.onNodeWithTag("settings-row-profile-recordings").assertExists()
        compose.runOnIdle {
            val enabled = simple.copy(pauseAndRewind = true, guide = true, recordings = true)
            profiles = profiles.copy(profiles = listOf(full, enabled), active = enabled)
        }
        record("simple-switches-on", "settings-row-profile-pause-and-rewind")
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-${userProfileRowId(full.id)}"), direction = Key.DirectionUp)
        compose.pressKey(Key.DirectionCenter)
        record("inactive-full", "settings-row-use-profile")
        compose.onNodeWithTag("settings-row-profile-recordings").assertDoesNotExist()
        compose.pressUntilFocused(hasTestTag("settings-row-profile-mode"))
        compose.pressKey(Key.DirectionCenter)
        record("mode", "settings-row-FULL")
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-remove-profile"))
        compose.pressKey(Key.DirectionCenter)
        record("remove-confirmation", "keep-user-profile")
        compose.pressKey(Key.Back)
        compose.onNodeWithTag("settings-row-remove-profile").assertIsFocused()
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-user-profile-add"))
        compose.pressKey(Key.DirectionCenter)
        record("add-editor", "user-profile-name-field")
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-user-profile-start-with"))
        compose.pressKey(Key.DirectionCenter)
        record("startup-choice", "settings-row-last-used")
        compose.pressKey(Key.Back)
        compose.runOnIdle { profiles = profiles.copy(profiles = listOf(full, simple, longName)) }
        compose.pressUntilFocused(hasTestTag("settings-row-${userProfileRowId(longName.id)}"),
            direction = Key.DirectionUp)
        compose.pressKey(Key.DirectionCenter)
        record("long-name", "settings-row-use-profile")
    }

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun profileChooserAtStartup() = captureProfileChooser(fromSideMenu = false)

    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi")
    fun profileChooserFromSideMenu() = captureProfileChooser(fromSideMenu = true)

    private fun captureProfileChooser(fromSideMenu: Boolean) {
        val active = UserProfile("living", "Living room", UserProfileMode.FULL, listOf("shared"), "shared")
        var profiles by mutableStateOf(UserProfiles(listOf(
            active.copy(id = "evening", name = "Evening viewer", mode = UserProfileMode.SIMPLE),
            active,
            active.copy(id = "guest", name = "Guest room"),
        ), active))
        val owner = AppProfileOwner(FakeTvheadendSession(), FakeServerProfileStore(),
            PlayerSettingsStore(InMemoryPreferencesDataStore()), Dispatchers.Main, { ServerProfileEditReadResult.Missing })
        val still = FixtureArt.art("still-ridge-light").asImageBitmap()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    if (fromSideMenu) {
                        Box(Modifier.fillMaxSize()) {
                            Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            WarmPlaybackScrim()
                            SideRail(currentRoute = AppDestination.SWITCH_PROFILE, onRootBack = {}, onNavigate = {},
                                availableDestinations = setOf(AppDestination.HOME, AppDestination.CHANNELS,
                                    AppDestination.GUIDE, AppDestination.RECORDINGS, AppDestination.SWITCH_PROFILE,
                                    AppDestination.SETTINGS)) { padding, activeRail ->
                                ProfileChooserScreen(profiles, owner, { _, _ -> }, {},
                                    atStartup = false, initialFocusEnabled = !activeRail, contentPadding = padding)
                            }
                        }
                    } else {
                        ProfileChooserScreen(profiles, owner, { _, _ -> }, {},
                            atStartup = true, contentPadding = TvFullScreenPadding)
                    }
                }
            }
        }
        val activeTag = "profile-chooser-${active.id}"
        fun record(state: String, focus: String) {
            compose.onNodeWithTag(focus).assertIsFocused()
            capture("en-font1.0-profile-chooser-$state", pivotGeometry = "focusedTag=$focus",
                captureTag = "profile-chooser", production = if (fromSideMenu) "SideRail+ProfileChooserScreen" else "ProfileChooserScreen")
        }
        val resources = RuntimeEnvironment.getApplication().resources
        val status = resources.getString(if (fromSideMenu) at.bernhardberger.tvhplayer.presentation.R.string.settings_profiles_active
            else at.bernhardberger.tvhplayer.presentation.R.string.profile_chooser_last_used)
        val useStatus = hasContentDescription(status, substring = true)
        compose.onNodeWithTag(activeTag).assert(useStatus)
        record(if (fromSideMenu) "side-menu" else "startup", activeTag)
        if (fromSideMenu) {
            compose.pressKey(Key.DirectionLeft) // Previous avatar.
            compose.pressKey(Key.DirectionLeft) // Cross the start gutter into the rail.
            compose.pressUntilFocused(hasTestTag("nav-switch-profile"))
            record("expanded-rail", "nav-switch-profile")
        } else {
            val guestTag = "profile-chooser-guest"
            compose.pressKey(Key.DirectionRight)
            compose.onNodeWithTag(guestTag).assert(!useStatus)
            compose.onNodeWithTag(activeTag).assert(useStatus)
            record("non-active", guestTag)
            compose.pressKey(Key.DirectionDown)
            record("add-focused", "profile-chooser-add")
            compose.pressKey(Key.DirectionUp)
            compose.onNodeWithTag(guestTag).assertIsFocused()
            compose.runOnIdle { profiles = profiles.copy(active = profiles.profiles.last()) }
            val storedOrder = listOf("evening", "living", "guest")
            assertEquals(storedOrder, storedOrder.sortedBy { id ->
                compose.onNodeWithTag("profile-chooser-$id").fetchSemanticsNode().boundsInRoot.left
            })
            compose.runOnIdle { profiles = profiles.copy(active = active) }
            val longName = "The upstairs family room beside the window for evening films"
            compose.runOnIdle {
                profiles = profiles.copy(profiles = profiles.profiles +
                    listOf("Study", "Kitchen", "Cinema", longName, "Loft").mapIndexed { index, name ->
                        active.copy(id = "room-$index", name = name)
                    })
            }
            val longTag = "profile-chooser-room-3"
            compose.pressUntilFocused(hasTestTag(longTag), direction = Key.DirectionRight)
            record("scrolled-long-name", longTag)
            compose.pressKey(Key.DirectionRight)
            record("scrolled-end", "profile-chooser-room-4")
        }
    }

    private fun captureAppliance(installed: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.APPLIANCE.name)
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        DebugVideoBackdrop(true, Modifier.fillMaxSize())
                        WarmPlaybackScrim()
                        SideRail(currentRoute = AppDestination.SETTINGS, onRootBack = {}, onNavigate = {}) { padding, active ->
                            SettingsScreenNavigation(navigation,
                                listOf(settingsRootLevel(), settingsApplianceLevel(false, {}, installed)),
                                initialFocusEnabled = !active, contentPadding = padding)
                        }
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(960, view.width)
            assertEquals(540, view.height)
        }
        val state = if (installed) "installed" else "missing"
        capture("en-font1.0-appliance-$state-root")
        compose.pressKey(Key.DirectionCenter)
        capture("en-font1.0-appliance-$state")
        if (!installed) {
            compose.pressKey(Key.DirectionDown)
            compose.pressKey(Key.DirectionCenter)
            capture("en-font1.0-appliance-missing-reader", reader = true)
        }
    }

    private fun captureStates(locale: String, fontScale: Float, captures: Boolean) {
        var cacheState by mutableStateOf(CacheClearState.IDLE)
        var cacheCalls = 0
        var setupCalls = 0
        lateinit var navigation: DepthNavigationState
        val resources = RuntimeEnvironment.getApplication().resources
        val cacheLabel = resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.clear_cache)
        val setupLabel = resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.appliance_setup)
        val still = File("../artifacts/settings-c-review/approved-comparison-still.png")
            .takeIf { it.isFile }?.let { requireNotNull(BitmapFactory.decodeFile(it.path)).asImageBitmap() }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.CONNECTION.name)
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        if (still == null) DebugVideoBackdrop(true, Modifier.fillMaxSize())
                        else Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        WarmPlaybackScrim() // This evidence set explicitly models warm playback.
                        SideRail(currentRoute = AppDestination.SETTINGS,
                            onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                            SettingsScreenNavigation(navigation,
                                // The status page opens only while a retry can fix the connection.
                                listOf(settingsRootLevel(connectionStatus = fixtureStatus(
                                    resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.error_101_title))),
                                    settingsApplianceLevel(false, { setupCalls++ }, companionInstalled = true)) +
                                    fixtureConnectionLevels(fixtureStatus(
                                        resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.error_101_title)),
                                        showRetry = true) +
                                    settingsGeneralLevels(UiSettings(), AppLanguage.SYSTEM, CacheStatistics.EMPTY, cacheState,
                                        {}, { cacheCalls++; cacheState = CacheClearState.CLEARING }),
                                initialFocusEnabled = !drawerActive, contentPadding = padding)
                        }
                        if (cacheState == CacheClearState.CLEARED || cacheState == CacheClearState.FAILED) {
                            AppNoticePresentation(androidx.compose.ui.res.stringResource(
                                if (cacheState == CacheClearState.CLEARED) at.bernhardberger.tvhplayer.presentation.R.string.cache_notice_cleared
                                else at.bernhardberger.tvhplayer.presentation.R.string.cache_notice_failed))
                        }
                    }
                }
            }
        }
        val prefix = "$locale-font$fontScale"
        compose.runOnIdle {
            navigation.update(DepthStack(listOf(DepthFrame(SETTINGS_ROOT, SettingsSection.CONNECTION.name))))
        }
        capture("$prefix-connection-preview", writeImages = captures)
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithTag("settings-row-${serverProfileRowId(fixtureActiveServer.id)}").assertIsFocused()
        compose.onNodeWithText(resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.connection_try_again)).assertIsDisplayed()
        compose.onNodeWithText(resources.getString(at.bernhardberger.tvhplayer.presentation.R.string.setup_connection),
            useUnmergedTree = true).assertIsDisplayed() // Preview of the focused server's level.
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        capture("$prefix-connection-overview", writeImages = captures)
        compose.pressKey(Key.Back)
        compose.runOnIdle { navigation.update(DepthStack(listOf(DepthFrame(SETTINGS_ROOT, SettingsSection.GENERAL.name)), visit = navigation.stack.visit + 1)) }
        // Accepted Settings C geometry on the 80dp Material for TV drawer shell.
        val activeColumn = compose.onNodeWithTag("depth-active").fetchSemanticsNode().boundsInRoot
        assertEquals(130f, activeColumn.left, .5f)
        assertEquals(28f, activeColumn.top, .5f)
        assertEquals(340f, activeColumn.width, .5f)
        capture("$prefix-root", writeImages = captures)
        compose.pressKey(Key.DirectionDown)
        capture("$prefix-root-middle-focus", middleFocus = true, writeImages = captures)
        compose.pressKey(Key.DirectionUp)
        compose.pressKey(Key.DirectionCenter)
        if (fontScale == 1f) assertRowTops(76f, 144f, 212f, 280f, 348f)
        capture("$prefix-general", writeImages = captures)
        compose.pressKey(Key.DirectionDown)
        capture("$prefix-general-middle-focus", middleFocus = true, writeImages = captures)
        compose.pressKey(Key.DirectionUp)
        compose.pressKey(Key.DirectionRight)
        // Match the accepted board: Follow system is both focused and selected.
        capture("$prefix-language", writeImages = captures)
        compose.pressKey(Key.Back)
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionRight)
        capture("$prefix-clock-format", writeImages = captures)
        compose.pressKey(Key.Back)
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionDown)
        capture("$prefix-guide-selection-preview", writeImages = captures)
        compose.pressKey(Key.DirectionRight)
        capture("$prefix-guide-selection", writeImages = captures)
        compose.pressKey(Key.Back)
        compose.pressKey(Key.DirectionDown)
        val row = compose.onNodeWithText(cacheLabel)
        row.assertIsFocused()
        val bounds = row.fetchSemanticsNode().boundsInRoot
        capture("$prefix-cache-idle", writeImages = captures)
        compose.pressKey(Key.DirectionCenter)
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, cacheCalls)
        for (state in listOf(CacheClearState.CLEARING, CacheClearState.FAILED, CacheClearState.CLEARED)) {
            compose.runOnIdle { cacheState = state }
            row.assertIsFocused()
            assertEquals("Cache state must not grow the row", bounds, row.fetchSemanticsNode().boundsInRoot)
            if (state == CacheClearState.CLEARING) {
                row.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            } else {
                val notice = compose.onNodeWithTag("app-notice")
                notice.assertIsDisplayed()
                val noticeBounds = notice.fetchSemanticsNode().boundsInRoot
                assertEquals(480f, noticeBounds.center.x, .5f) // Odd pixel widths round at placement.
                assertEquals(512f, noticeBounds.bottom)
                assertTrue(noticeBounds.width <= 556f)
            }
            capture("$prefix-cache-${state.name.lowercase()}", writeImages = captures)
            if (state == CacheClearState.FAILED) {
                compose.pressKey(Key.DirectionCenter)
                assertEquals(2, cacheCalls)
            }
        }
        compose.runOnIdle { cacheState = CacheClearState.IDLE }
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasTestTag("settings-row-APPLIANCE"))
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText(setupLabel).assertIsFocused()
        capture("$prefix-appliance-setup", writeImages = captures)
        assertEquals(0, setupCalls)
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, setupCalls) // Opens the companion directly; its screen owns the disclosure.
        compose.pressKey(Key.Back)
        assertEquals(SETTINGS_ROOT, navigation.stack.active.levelId)
    }

    @Category(VisualCapture::class)
    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-mdpi", shadows = [FrameRateSettingsUiTest.SeamlessDisplayPreference::class])
    fun englishPlaybackPages() {
        val ui = connectedPlaybackUi()
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                view = LocalView.current
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    DebugVideoBackdrop(true, Modifier.fillMaxSize())
                    WarmPlaybackScrim() // This evidence set explicitly models warm playback.
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(connectionStatus = fixtureStatus("Connected", ConnectionOverviewState.CONNECTED)),
                            settingsPlayerLevel(ui, {}), settingsKeepChannelLevel(ui.keepChannelMinutes) {},
                            settingsStreamProfileLevel(ui) {},
                            settingsStartupBufferLevel(ui.startupBufferMillis, ui.startupBufferLearnedMillis) {},
                            settingsFrameRateLevel(ui.frameRateSwitching) {}, settingsAudioLevel(ui, {})) +
                            settingsAudioPreferenceLevels(ui, { _, _ -> }, {}, {}),
                            initialFocusEnabled = !drawerActive, contentPadding = padding)
                    }
                }
            }
        }
        compose.pressKey(Key.DirectionCenter)
        capture("en-font1.0-playback")
        compose.pressUntilFocused(hasText("Stream profile"))
        compose.pressKey(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("Direct streaming")).assertIsSelected()
        capture("en-font1.0-stream-profile")
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasText("Start-up buffer"))
        capture("en-font1.0-playback-middle-focus")
        compose.pressUntilFocused(hasText("Match content frame rate"))
        capture("en-font1.0-playback-frame-rate-summary")
        compose.pressKey(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("Follow system")).assertIsSelected()
        capture("en-font1.0-frame-rate")
        compose.pressKey(Key.Back)
        compose.pressKey(Key.Back)
        compose.pressUntilFocused(hasText("Audio & subtitles"))
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText("Audio language").assertIsFocused()
        capture("en-font1.0-audio-subtitles")
    }

    /** Playback with the Recording marks group focused on Ad breaks, then the Ad breaks choice. */
    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-mdpi") fun englishRecordingMarksPages() {
        leanback.enable()
        val ui = connectedPlaybackUi()
        lateinit var navigation: DepthNavigationState
        compose.setContent {
            TVHeadendPlayerTheme {
                view = LocalView.current
                navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    DebugVideoBackdrop(true, Modifier.fillMaxSize())
                    WarmPlaybackScrim()
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(connectionStatus = fixtureStatus("Connected", ConnectionOverviewState.CONNECTED)),
                            settingsPlayerLevel(ui, {}), settingsAdBreaksLevel(ui.adBreakMode) {},
                            settingsSkipLandingLevel(ui.skipLanding) {}),
                            initialFocusEnabled = !drawerActive, contentPadding = padding)
                    }
                }
            }
        }
        compose.pressKey(Key.DirectionCenter)
        compose.pressUntilFocused(hasText("Ad breaks"))
        val focused = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        val top = compose.onNodeWithTag("depth-heading").fetchSemanticsNode().boundsInRoot.bottom
        val height = compose.onNodeWithTag("depth-active").fetchSemanticsNode().boundsInRoot.bottom - top
        val pivot = with(compose.density) {
            "pivotDp: viewportTop=${top.toDp()}; viewportHeight=${height.toDp()}; focusedTop=${focused.top.toDp()}; " +
                "fadeEnd=${top.toDp() + ListBottomFadeHeight}"
        }
        capture("en-font1.0-playback-recording-marks", pivotGeometry = pivot)
        compose.pressKey(Key.DirectionCenter)
        compose.onNode(isFocused() and hasText("Ask")).assertIsSelected()
        capture("en-font1.0-ad-breaks")
    }

    /** README scene: Playback settings over the warm Ridge Light picture, 1920×1080. */
    @Category(VisualCapture::class)
    @Test @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi") fun presentation() {
        val ui = connectedPlaybackUi()
        val still = at.bernhardberger.tvhplayer.testutil.FixtureArt.art("still-ridge-light").asImageBitmap()
        compose.setContent {
            TVHeadendPlayerTheme {
                view = LocalView.current
                val navigation = rememberDepthNavigationState(SETTINGS_ROOT, SettingsSection.PLAYER.name)
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    WarmPlaybackScrim()
                    SideRail(currentRoute = AppDestination.SETTINGS,
                        onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                        SettingsScreenNavigation(navigation, listOf(settingsRootLevel(connectionStatus = fixtureStatus("Connected", ConnectionOverviewState.CONNECTED)),
                            settingsPlayerLevel(ui, {})),
                            initialFocusEnabled = !drawerActive, contentPadding = padding)
                    }
                }
            }
        }
        compose.pressKey(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        assertEquals(1920, bitmap.width)
        assertEquals(1080, bitmap.height)
        val directory = File("build/outputs/presentation").apply { mkdirs() }
        File(directory, "settings.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    /** A connected session offering four stream profiles, the first one chosen. */
    private fun connectedPlaybackUi(): at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerUiState {
        val sdk = at.bernhardberger.tvheadend.sdk.core.SessionObservation.create(
            at.bernhardberger.tvheadend.sdk.core.SessionState.Ready(at.bernhardberger.tvheadend.sdk.core.ServerCapabilities.create(
                streaming = at.bernhardberger.tvheadend.sdk.core.CapabilityAccess.ALLOWED,
                dvrWrite = at.bernhardberger.tvheadend.sdk.core.CapabilityAccess.ALLOWED)),
            at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.ChannelCatalog.create()),
            at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.EpgSnapshot.create()),
            at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState.Current(at.bernhardberger.tvheadend.sdk.core.DvrSnapshot.create()))
        val profiles = listOf("htsp", "pass", "matroska", "webtv-h264-aac-mpegts").mapIndexed { index, name ->
            at.bernhardberger.tvheadend.sdk.core.StreamProfile(
                at.bernhardberger.tvheadend.sdk.core.StreamProfileId((index + 1).toString().padStart(32, '0')), name, "")
        }
        return at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerUiState(connected = true, audioLanguages = listOf("en"),
            profiles = at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult.Available.create(profiles, requireNotNull(sdk.currentSession)),
            selectedProfileId = profiles.first().id)
    }

    private fun activeRows(): List<Rect> = compose.onAllNodes(
            hasAnyAncestor(hasTestTag("depth-active")) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.top }

    private fun assertRowTops(vararg tops: Float) {
        val rows = activeRows()
        assertEquals(tops.size, rows.size)
        tops.zip(rows).forEach { (top, row) -> assertEquals(top, row.top, .5f) }
    }

    private fun capture(name: String, middleFocus: Boolean = false, reader: Boolean = false,
        writeImages: Boolean = true, pivotGeometry: String? = null, captureTag: String = "depth-active",
        production: String = "SideRail+SettingsScreenNavigation; warm playback scrim") {
        val activeColumn = (if (reader) compose.onNodeWithTag("player-info-reading")
            else compose.onNodeWithTag(captureTag, useUnmergedTree = true))
            .fetchSemanticsNode().boundsInRoot
        val rows = if (reader || captureTag != "depth-active") emptyList() else activeRows()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            // A dialog reader owns a separate window; capture the top window, not the Settings view beneath it.
            val windows = Class.forName("android.view.WindowManagerGlobal").let { global ->
                global.getDeclaredField("mViews").apply { isAccessible = true }
                    .get(global.getMethod("getInstance").invoke(null)) as List<*>
            }
            val captureView = if (reader) windows.lastOrNull() as? View ?: view else view
            bitmap = Bitmap.createBitmap(captureView.width, captureView.height, Bitmap.Config.ARGB_8888)
            captureView.draw(Canvas(bitmap))
        }
        val focusEvidence = if (middleFocus) {
            val focused = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
            val x = (activeColumn.left + 8f).toInt()
            val ys = (maxOf(0, focused.top.toInt() - 12)..minOf(bitmap.height - 1, focused.bottom.toInt() + 12))
                .filter { y ->
                    val pixel = bitmap.getPixel(x, y)
                    android.graphics.Color.red(pixel) >= 180 && android.graphics.Color.green(pixel) >= 180 &&
                        android.graphics.Color.blue(pixel) >= 180
                }
            assertTrue("Native middle-row focus is visible", ys.isNotEmpty())
            val native = Rect(focused.left, ys.first().toFloat(), focused.right, (ys.last() + 1).toFloat())
            // The semantics wrapper includes the 4dp bottom gap, outside the native ListItem.
            val contentBottom = focused.bottom - 4f
            assertEquals("Complete native 1.05 focus height", (focused.height - 4f) * 1.05f, native.height, 2f)
            assertTrue("Native focus grows above the row", native.top < focused.top)
            assertTrue("Native focus grows below the row", native.bottom > contentBottom)
            val index = rows.indexOf(focused)
            assertTrue("Focused row has both neighbours", index > 0 && index < rows.lastIndex)
            assertTrue("Focus must not overlap previous row content", native.top >= rows[index - 1].bottom - 4f)
            assertTrue("Focus must not overlap next row", native.bottom <= rows[index + 1].top)
            "middleFocus=$focused; nativeFocusVertical=$native; rows=$rows\n"
        } else ""
        if (writeImages) {
            val directory = File("build/outputs/settings-c-captures").apply { mkdirs() }
            File(directory, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            PseudoLocaleEvidence.mirror("settings", name, bitmap, view, name.substringAfter("-font").substringBefore("-").toFloat(),
                "mdpi 1.0", name.substringAfter("-font").substringAfter("-"),
                "production=$production; native focus; activeColumn=$activeColumn; rows=$rows")
            File(directory, "$name.txt").writeText(
                "canvas=960x540 logical; pixels=${bitmap.width}x${bitmap.height}; density=1.0; " +
                    "locale=${name.substringBefore("-font")}; fontScale=${name.substringAfter("-font").substringBefore("-")}; " +
                    "focus/scenario=${name.substringAfter("-font").substringAfter("-")}; " +
                    "production=$production; " +
                    "activeColumn=$activeColumn; " +
                    "rows=$rows; " +
                    focusEvidence +
                    (pivotGeometry?.let { "\n$it\n" } ?: "") +
                    "static offline composition only\n",
            )
        }
        bitmap.recycle()
    }
}
