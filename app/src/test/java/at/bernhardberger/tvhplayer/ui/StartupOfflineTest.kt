@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.testing.FakePlaybackApi::class, at.bernhardberger.tvheadend.sdk.playback.SubscriptionInfrastructureApi::class)

package at.bernhardberger.tvhplayer.ui

import androidx.compose.ui.input.key.nativeKeyCode
import org.junit.Assert.assertFalse
import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.pressUntilFocused
import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.datastore.core.DataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import at.bernhardberger.tvhplayer.settings.setUserProfileMode
import androidx.datastore.preferences.core.emptyPreferences
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRecordingFile
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileWriteResult
import at.bernhardberger.tvheadend.sdk.core.SessionFailure
import at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionCall
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.ApplianceLaunchRequests
import at.bernhardberger.tvhplayer.core.ApplianceLaunchState
import at.bernhardberger.tvhplayer.core.ApplianceEntryDestination
import at.bernhardberger.tvhplayer.core.MainStartupState
import at.bernhardberger.tvhplayer.notices.ConnectionNoticeSource
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.NoticeContext
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.PlaybackAudioFocus
import at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.ServerSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.settings.UserProfile
import at.bernhardberger.tvhplayer.settings.UserProfileMode
import at.bernhardberger.tvhplayer.settings.TEST_USER_ID
import at.bernhardberger.tvhplayer.settings.testUserPreferences
import at.bernhardberger.tvhplayer.settings.userPreference
import at.bernhardberger.tvhplayer.stores.ChannelAccentStore
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.GuidePositionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.testutil.awaitScheduledWork
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.testutil.settleFrames
import at.bernhardberger.tvhplayer.ui.player.LivePlayerServerWaitTag
import at.bernhardberger.tvhplayer.ui.components.LocalBrowsePreparationContext
import at.bernhardberger.tvhplayer.ui.screens.settings.userProfileRowId
import kotlinx.serialization.json.Json
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerViewModel
import at.bernhardberger.tvhplayer.viewmodels.SettingsStorageViewModel
import at.bernhardberger.tvhplayer.viewmodels.VideoPlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.KoinIsolatedContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionOpener
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionChannelId
import kotlinx.coroutines.awaitCancellation
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.seconds

/**
 * Startup and play before the session is ready. OK on a saved channel row opens the player for
 * that channel at once; it waits without an action, tunes that channel on Ready, offers the catalog's
 * recovery when connecting fails, and Back returns to the row without tuning anything later.
 * Without saved channels a cold start shows the startup screen, readable, until channels arrive.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
class StartupOfflineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val images = ImageLoaderRule()
    private lateinit var fixtureContent: @Composable () -> Unit
    private val startupKeys = MainStartupActivityKeyDispatcher(
        at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyCycleOwner())
    private var startupKeyContract = MainStartupActivityKeyContract(
        at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyMode.Inactive)
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val profileDispatcher = StandardTestDispatcher()
    private val catalog = ChannelCatalog.create((1..3L).map { Channel.create(ChannelId(it), name = "Name $it", number = it) })
    private lateinit var player: ExoPlayer
    private var rejectRecordingInstalls = false
    private lateinit var session: FakeTvheadendSession
    private lateinit var runtime: AppPlaybackRuntime
    private var unconsumedKeys = 0
    private lateinit var profileOwner: AppProfileOwner
    private lateinit var playerData: InMemoryData
    private lateinit var uiData: InMemoryData
    private lateinit var uiStore: UiSettingsStore
    private lateinit var launchRequests: ApplianceLaunchRequests
    private val activeSubscriptions = java.util.concurrent.ConcurrentHashMap.newKeySet<SubscriptionChannelId>()
    private val subscriptionPeriods = java.util.concurrent.CopyOnWriteArrayList<kotlin.time.Duration>()

    @After fun after() {
        scope.cancel()
        if (::player.isInitialized) player.release()
    }

    @Test fun okBeforeReadyTunesThatChannelWithoutAnAppStartupSurface() {
        app(holdLive = true)
        confirmRow(1)
        // The saved row opens its channel wait, not the app's startup screen.
        compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
        assertEquals(listOf("1 Name 1"), compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        assertEquals(0, compose.onAllNodes(hasClickAction() and isFocused(), useUnmergedTree = false).fetchSemanticsNodes().size)
        // Confirm is consumed by the wait rather than reaching an action behind it.
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
        assertEquals(0, binds())

        // The first session installs the requested channel once; in-app entry has no Starting phase.
        session.publish(ready(catalog))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
        settle()
        assertEquals(1, binds())
        compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun failedConnectingThatRetriesByItselfOffersConnectionSettingsFocusedAndNoRetry() {
        app()
        confirmRow(1)
        session.publish(SessionObservation.create(
            sessionState = SessionState.Unavailable(SessionFailure.TRANSPORT_UNAVAILABLE),
            channelState = ChannelRepositoryState.Stale(catalog),
        ))
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("tv-recovery-primary") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Connection settings", substring = true)).assertIsFocused()
        assertEquals(0, compose.onAllNodes(hasText("Retry", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
        session.publish(connecting(catalog))
        settle()
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        assertEquals(0, compose.onAllNodes(hasTestTag(LivePlayerServerWaitTag), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun connectionSettingsFromTheFailedWaitLeavesThePlayerForConnectionSettings() {
        app()
        confirmRow(1)
        session.publish(SessionObservation.create(
            sessionState = SessionState.Unavailable(SessionFailure.synchronizationFailed(TvheadendFailure.MALFORMED_RESPONSE)),
            channelState = ChannelRepositoryState.Stale(catalog),
        ))
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("tv-recovery-primary") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.pressKey(Key.DirectionRight)
        compose.onNode(hasTestTag("tv-recovery-secondary") and hasText("Connection settings", substring = true)).assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        settle()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Add connection"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, compose.onAllNodes(hasTestTag("tv-recovery-overlay")).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(hasTestTag(LivePlayerServerWaitTag), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, binds())
    }

    @Test fun backLeavesTheWaitToItsRowAndCancelsItsTune() {
        app()
        confirmRow(2)
        compose.pressKey(Key.Back)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("channel-row-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("channel-row-2").assertIsFocused()
        session.publish(ready(catalog))
        settle()
        assertEquals(0, binds())
        assertEquals(null, runtime.activeTarget.value)
    }

    @Test fun aReplacedPendingTargetTunesOnlyTheSecondChannel() {
        app()
        confirmRow(1)
        compose.pressKey(Key.Back)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("channel-row-1") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        confirmRow(3)
        session.publish(ready(catalog))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(3)) }
        settle()
        assertEquals(1, binds())
    }

    @Test fun aChannelGoneAfterSyncShowsTheUnavailableState() {
        app()
        confirmRow(3)
        session.publish(ready(ChannelCatalog.create(catalog.channels.take(2))))
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("player-channel-unavailable")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, binds())
    }

    @Test fun savedChannelsShowTheShellWithoutTheStartupScreen() {
        app()
        assertEquals(0, compose.onAllNodes(hasTestTag("main-startup-root")).fetchSemanticsNodes().size)
    }

    @Test fun cachedColdLandingDrawsHomeBeforeReleasingStartupWithoutTuning() {
        coldApp(connecting(catalog))
        advance(1_000)
        compose.onNodeWithTag("home-header").fetchSemanticsNode()
        assertEquals(0, startupScreens())
        assertEquals(0, binds())
        assertEquals(0, compose.onAllNodes(hasTestTag("channel-row-1")).fetchSemanticsNodes().size)
    }

    @Test fun cachedColdLandingHoldsStartupAndHidesHomeAndRailUntilSettingsArrive() {
        val gate = CompletableDeferred<Unit>()
        val tags = InMemoryData().apply { readGate = gate }
        app(ready(catalog), awaitRows = false, tagData = tags)
        advance(1_000)
        assertEquals(1, startupScreens())
        val landingOrRail = SemanticsMatcher("Home or navigation rail") { node ->
            val tag = node.config.getOrElse(SemanticsProperties.TestTag) { "" }
            tag.startsWith("home-") || tag.startsWith("nav-")
        }
        // clearAndSetSemantics hides the landing tree from accessibility's merged view.
        assertEquals(0, compose.onAllNodes(landingOrRail, useUnmergedTree = false).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().size)

        gate.complete(Unit)
        advance(1_000)
        assertEquals(0, startupScreens())
        compose.onNodeWithTag("home-header").fetchSemanticsNode()
        compose.onNodeWithTag("home-recovery").assertIsFocused()
        assertEquals(0, binds())
    }

    @Test fun failedChannelSettingsReleaseColdStartupToRetryThenHome() {
        val tags = InMemoryData().apply { failNextRead = true }
        app(ready(catalog), awaitRows = false, tagData = tags)
        advance(1_000)
        assertEquals(0, startupScreens())
        compose.onNode(hasText("Retry") and isFocused()).assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        advance(1_000)
        compose.onNodeWithTag("home-header").fetchSemanticsNode()
        compose.onNodeWithTag("home-recovery").assertIsFocused()
        assertEquals(0, startupScreens())
        assertEquals(0, binds())
    }

    @Test fun withoutSavedChannelsTheStaticBrandShowsAtOnceAndStaysReadable() {
        coldApp(SessionObservation.create(sessionState = SessionState.Connecting))
        advance(200)
        // The one grace: the screen is laid out with its brand still transparent, no stage text yet.
        assertEquals(1, startupScreens())
        assertEquals(0, statusTexts())
        compose.onNodeWithTag("main-startup-mark", useUnmergedTree = true).fetchSemanticsNode()
        compose.onNode(hasText("Tvheadend Player"), useUnmergedTree = true).fetchSemanticsNode()
        // From the stage text on, readiness keeps the shown screen readable before it leaves.
        // (Its 500ms minimum is checked in ColdStartPresentationTest: the glow's frames also
        // move Robolectric's Handler clock, so a fixed wait here would measure the harness.)
        repeat(20) { if (statusTexts() == 0) advance(50) }
        assertEquals(1, statusTexts())
        session.publish(ready(catalog))
        advance(50)
        assertEquals("shown screens stay readable", 1, startupScreens())
        compose.mainClock.advanceTimeBy(300)
        assertEquals("the settled stage has one status", 1, statusTexts())
        advance(600)
        assertEquals(0, startupScreens())
        openChannels()
        advance(300)
        compose.onNodeWithTag("channel-row-1").fetchSemanticsNode()
    }

    @Test fun savedChannelsWithinTheGraceLeadStraightToTheShell() {
        coldApp(SessionObservation.create(sessionState = SessionState.Connecting))
        advance(200)
        assertEquals(0, statusTexts())
        session.publish(connecting(catalog))
        // Home's prepared frame and its draw hand-off do not move the Handler grace deadline.
        compose.mainClock.advanceTimeBy(100)
        assertEquals(0, statusTexts())
        repeat(2) {
            compose.settleFrames(1, frameMillis = 16)
            assertEquals(0, statusTexts())
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        compose.waitForIdle()
        assertEquals(0, statusTexts())
        assertEquals(0, startupScreens())
        compose.onNodeWithTag("home-header").fetchSemanticsNode()
        openChannels()
        advance(300)
        compose.onNodeWithTag("channel-row-1").fetchSemanticsNode()
        advance(1_000)
        assertEquals(0, startupScreens() + statusTexts())
    }

    @Test fun aFailedColdStartKeepsConnectionSettingsFocusedThroughAutomaticAttempts() {
        coldApp(SessionObservation.create(sessionState = SessionState.Unavailable(SessionFailure.TRANSPORT_UNAVAILABLE)))
        advance(1_000)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("tv-recovery-primary") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        // 110: the session retries by itself, so the startup alert offers Connection settings and no Retry.
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Connection settings", substring = true)).assertIsFocused()
        assertEquals(0, compose.onAllNodes(hasTestTag("tv-recovery-secondary")).fetchSemanticsNodes().size)
        assertEquals(1, startupScreens())
        session.publish(SessionObservation.create(sessionState = SessionState.Connecting))
        advance(500)
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Connection settings", substring = true)).assertIsFocused()
    }

    @Test fun simpleStartupOffersImmediateRetryDuringAutomaticRecovery() {
        app(SessionObservation.create(sessionState = SessionState.Unavailable(SessionFailure.TRANSPORT_UNAVAILABLE)),
            awaitRows = false, simpleMode = true)
        advance(1_000)
        advance(15_000)
        assertEquals(1, startupScreens())
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        compose.onNodeWithTag("tv-recovery-secondary").assertDoesNotExist()
        fun retryCalls() = session.calls.count { it == FakeSessionCall.RETRY }
        val beforeOk = retryCalls()
        compose.pressKey(Key.DirectionCenter)
        settle()
        assertEquals(beforeOk + 1, retryCalls())
        session.publish(connecting(ChannelCatalog.create(emptyList())))
        advance(500)
        compose.pressKey(Key.DirectionCenter)
        settle()
        assertEquals(beforeOk + 1, retryCalls())

        session.publish(ready(ChannelCatalog.create(emptyList())))
        advance(500)
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Retry")).assertIsFocused()
        compose.onNodeWithTag("tv-recovery-secondary").assertDoesNotExist()
        val before = session.calls.count { it == FakeSessionCall.CONNECT }
        compose.pressKey(Key.DirectionCenter)
        settle()
        assertEquals(before + 1, session.calls.count { it == FakeSessionCall.CONNECT })
        session.publish(connecting(ChannelCatalog.create(emptyList())))
        advance(500)
        compose.onNodeWithText(context.getString(at.bernhardberger.tvhplayer.presentation.R.string.error_108_title))
            .assertExists()
        compose.pressKey(Key.DirectionCenter)
        settle()
        assertEquals(before + 1, session.calls.count { it == FakeSessionCall.CONNECT })
        session.publish(ready(ChannelCatalog.create(emptyList())))
        advance(8_000)
        assertEquals(before + 1, session.calls.count { it == FakeSessionCall.CONNECT })
    }

    @Test fun simpleStartupRetriesPermanentFailureUntilBackExits() {
        var exits = 0
        app(SessionObservation.create(sessionState = SessionState.Unavailable(SessionFailure.AUTHENTICATION_REJECTED)),
            awaitRows = false, simpleMode = true, onRequestExit = { exits++ })
        advance(1_000)
        compose.onNodeWithText(context.getString(at.bernhardberger.tvhplayer.presentation.R.string.error_103_title))
            .assertExists()
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        compose.onNodeWithTag("tv-recovery-secondary").assertDoesNotExist()
        fun connections() = session.calls.count { it == FakeSessionCall.CONNECT }
        val initialConnections = connections()
        advance(6_000)
        assertEquals(initialConnections + 1, connections())
        advance(11_000)
        assertEquals(initialConnections + 2, connections())
        compose.pressKey(Key.DirectionCenter)
        advance(200)
        assertEquals(initialConnections + 3, connections())
        assertEquals(0, exits)
        @Suppress("UNCHECKED_CAST")
        val activityRule = compose as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, androidx.activity.ComponentActivity>
        compose.runOnIdle { activityRule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(1, exits)
    }

    @Test fun unavailableProfileOffersConnectionSettingsInsteadOfConnecting() =
        profileRecovery(ServerProfileReadResult.Unavailable)

    @Test fun missingProfileOffersConnectionSettingsInsteadOfConnecting() =
        profileRecovery(ServerProfileReadResult.Missing)

    @Test fun simpleStartupDoesNotOpenSettingsWhenTheStoredProfileIsUnreadable() {
        val store = FakeServerProfileStore(ServerProfileReadResult.Unavailable)
        val connectionId = at.bernhardberger.tvheadend.sdk.core.ServerProfileId.generate()
        app(awaitRows = false, holdLive = true, simpleMode = true, serverInUse = false, serversStored = false, profileStore = store,
            savedUser = testUserPreferences(connectionId), bootstrapHandle = androidx.lifecycle.SavedStateHandle())
        advance(1_000)
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Retry")).assertIsFocused()
        compose.onNodeWithTag("tv-recovery-secondary").assertDoesNotExist()
        compose.onNodeWithText(context.getString(at.bernhardberger.tvhplayer.presentation.R.string.error_106_reason), substring = true)
            .assertExists()
        val before = session.calls.count { it == FakeSessionCall.CONNECT }
        store.scriptProfile(ServerProfileReadResult.anonymous(
            connectionId,
            java.net.InetAddress.getLoopbackAddress().hostAddress, 9982,
        ))
        advance(6_000)
        assertEquals(before + 1, session.calls.count { it == FakeSessionCall.CONNECT })
        // The bootstrap retires the first request when the connection becomes readable; live still starts.
        session.publish(ready(catalog))
        compose.awaitScheduledWork(profileDispatcher) { activeSubscriptions.isNotEmpty() }
    }

    @Test fun simpleStartupWithdrawsCountdownWhenSwitchingToFullMode() {
        app(SessionObservation.create(sessionState = SessionState.Unavailable(SessionFailure.AUTHENTICATION_REJECTED)),
            awaitRows = false, simpleMode = true)
        advance(1_000)
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Retry")).assertIsFocused()
        val before = session.calls.count { it == FakeSessionCall.CONNECT }
        setFixtureMode(at.bernhardberger.tvhplayer.settings.UserProfileMode.FULL)
        advance(6_000)
        assertEquals(before, session.calls.count { it == FakeSessionCall.CONNECT })
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Connection settings")).assertIsFocused()
    }

    private fun profileRecovery(profile: ServerProfileReadResult) {
        app(profile = profile, savedUser = testUserPreferences())
        confirmRow(1, awaitWait = false)
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("tv-recovery-primary") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasTestTag("tv-recovery-primary") and hasText("Connection settings", substring = true)).assertIsFocused()
        assertEquals(0, compose.onAllNodes(hasTestTag(LivePlayerServerWaitTag), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun okWithAReadySessionStartsThatChannelAndBackLeavesItPlaying() {
        app(ready(catalog), holdLive = true)
        confirmRow(2, awaitWait = false)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        assertEquals(1, binds())
        assertEquals("a viewer selection uses the player's opening state", 0,
            compose.onAllNodes(hasTestTag(LivePlayerServerWaitTag), useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.pressKey(Key.Back) // Ordinary player chrome handles the first Back.
        settle()
        compose.pressKey(Key.Back)
        advance(300)
        compose.awaitScheduledWork(profileDispatcher) {
            compose.onAllNodes(hasTestTag("channel-row-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("playback stays warm behind browse", AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
    }

    @Test fun enablingSimpleWithAPendingLiveEntryReplacesTheWarmTimeshiftSubscription() =
        enablingSimpleReplacesWarmSubscription(ApplianceEntryDestination.LIVE)

    @Test fun enablingSimpleWithAPendingGuideEntryReplacesTheWarmTimeshiftSubscription() =
        enablingSimpleReplacesWarmSubscription(ApplianceEntryDestination.GUIDE)

    @Test fun enablingSimpleAfterLiveEntryAdoptsWarmPlaybackReplacesTheSubscription() =
        enablingSimpleReplacesWarmSubscription(ApplianceEntryDestination.LIVE, WarmEntryStage.VISIBLE)

    @Test fun enablingSimpleDuringLiveEntryRevealsTheReplacementAfterItsFirstFrame() =
        enablingSimpleReplacesWarmSubscription(ApplianceEntryDestination.LIVE, WarmEntryStage.ENTERING)

    private enum class WarmEntryStage { PENDING, ENTERING, VISIBLE }

    private fun enablingSimpleReplacesWarmSubscription(
        entry: ApplianceEntryDestination,
        stage: WarmEntryStage = WarmEntryStage.PENDING,
    ) {
        app(ready(catalog), holdLive = true, persistedChannel = ChannelId(2))
        runBlocking { PlayerSettingsStore(playerData).setTimeshiftEnabled(true) }
        confirmRow(2, awaitWait = false)
        compose.awaitScheduledWork(profileDispatcher) { subscriptionPeriods.isNotEmpty() }
        assertTrue(subscriptionPeriods.single() > kotlin.time.Duration.ZERO)
        compose.pressKey(Key.Back)
        compose.pressKey(Key.Back)
        settle()
        compose.onNodeWithTag("channel-row-2").assertIsFocused()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)

        if (stage != WarmEntryStage.PENDING) {
            compose.runOnIdle { launchRequests.requestEntry(entry, false) }
            compose.awaitScheduledWork(profileDispatcher) { launchRequests.state.value is ApplianceLaunchState.Entering }
            if (stage == WarmEntryStage.VISIBLE) {
                presentFirstFrame(SubscriptionChannelId(2))
                assertEquals(0, startupScreens())
                compose.onNodeWithTag("channel-row-2").assertDoesNotExist()
            } else {
                assertEquals(1, startupScreens())
            }
            assertEquals("Full Live adopted the warm subscription", 1, binds())
        }
        compose.runOnIdle {
            setFixtureMode(at.bernhardberger.tvhplayer.settings.UserProfileMode.SIMPLE)
            if (stage == WarmEntryStage.PENDING) launchRequests.requestEntry(entry, false)
        }
        settle()
        assertEquals("Simple must replace the warm subscription on the same channel", 2, binds())
        compose.awaitScheduledWork(profileDispatcher) { subscriptionPeriods.size == 2 }
        assertEquals(kotlin.time.Duration.ZERO, subscriptionPeriods.last())
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertEquals(true, playerData.state.value.userPreference(booleanPreferencesKey("timeshiftEnabled")))
        if (stage == WarmEntryStage.ENTERING) {
            assertEquals("the replacement has not presented a frame yet", 1, startupScreens())
            presentFirstFrame(SubscriptionChannelId(2))
            assertEquals("the replacement frame clears the startup cover", 0, startupScreens())
        }
    }

    @Test fun autoplayKeepsStartupPendingUntilItsFirstFrame() {
        var reportsReady = false
        val disconnectStarted = CompletableDeferred<Unit>()
        val allowDisconnect = CompletableDeferred<Unit>()
        var holdDisconnect = false
        val loopback = java.net.InetAddress.getLoopbackAddress().hostAddress
        val profile = ServerProfileReadResult.anonymous(ServerProfileId.generate(), loopback, 9982)
        val profiles = FakeServerProfileStore(profile)
        val nextId = runBlocking {
            (profiles.addAnonymous(loopback, 9983, activate = false) as ServerProfileWriteResult.Applied).id
        }
        app(ready(catalog), awaitRows = false, holdLive = true, autoplay = true, profileStore = profiles,
            reportsReady = { reportsReady }, beforeDisconnect = {
                if (holdDisconnect) {
                    disconnectStarted.complete(Unit)
                    allowDisconnect.await()
                }
            })
        val recents = LastPlayedChannelStore(playerData)
        val installingPair = checkNotNull(runBlocking { recents.currentUserConnection() })
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value != null }
        advance(500)
        assertEquals("passive Starting is not a recovery outcome", 1, startupScreens())
        assertEquals(emptyList<ChannelId>(), runBlocking { recents.recentChannelIds.first() })
        holdDisconnect = true
        val switching = scope.launch { profileOwner.setActive(nextId) }
        try {
            compose.awaitScheduledWork(profileDispatcher) { disconnectStarted.isCompleted }
            // The owner has withdrawn playback authority, but the SDK has not torn the target down.
            assertEquals(null, profileOwner.audioProfileId)
            assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            assertEquals(installingPair, runBlocking { recents.currentUserConnection() })
            compose.runOnIdle { reportsReady = true }
            presentFirstFrame(SubscriptionChannelId(1))
            assertEquals("the presented target completes startup", 0, startupScreens())
            assertEquals(listOf(ChannelId(1)), runBlocking { recents.recentChannelIds.first() })
        } finally {
            allowDisconnect.complete(Unit)
            profileDispatcher.scheduler.runCurrent()
        }
        compose.awaitScheduledWork(profileDispatcher) { switching.isCompleted }
        assertEquals(nextId, runBlocking { recents.currentUserConnection()?.connectionId })
        assertEquals(emptyList<ChannelId>(), runBlocking { recents.recentChannelIds.first() })
    }

    @Test fun simpleAutoplayUsesSavedChannelAndBackRequestsExitInsteadOfHome() {
        var exits = 0
        app(ready(catalog), awaitRows = false, holdLive = true, simpleMode = true,
            persistedChannel = ChannelId(2), onRequestExit = { exits++ })
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value != null }
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        compose.onNodeWithTag("home-header").assertDoesNotExist()

        @Suppress("UNCHECKED_CAST")
        val activityRule = compose as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, androidx.activity.ComponentActivity>
        compose.runOnIdle { activityRule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(1, exits)
        compose.onNodeWithTag("home-header").assertDoesNotExist()
    }

    @Test fun companionGuideTogglesTheScheduleInTheSimplePlayer() {
        app(ready(catalog), awaitRows = false, holdLive = true, simpleMode = true, persistedChannel = ChannelId(2))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value != null }
        presentFirstFrame(SubscriptionChannelId(2))
        for (open in listOf(true, false)) {
            compose.runOnIdle { launchRequests.requestEntry(ApplianceEntryDestination.GUIDE, isPlayerVisible = true) }
            settle()
            assertEquals(if (open) 1 else 0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag("channel-schedule-panel"))
                .fetchSemanticsNodes().size)
            compose.onNodeWithTag("epg-screen").assertDoesNotExist()
            assertEquals(ApplianceLaunchState.Idle, launchRequests.state.value)
        }
        assertEquals("the picture never restarts", 1, binds())
    }

    @Test
    fun simpleGuideOpensTheGridAndBackOrWatchReturnsToLive() {
        var exits = 0
        startSimpleGuide(onRequestExit = { exits++ })
        compose.pressKey(Key.MediaStop)
        assertGuideChannel(1)
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
        assertEquals(1, binds())
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        compose.onNodeWithTag("details-watch").assertIsFocused()
        compose.onNodeWithTag("details-record-choice").assertDoesNotExist()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        advance(400)
        assertGuideChannel(1)
        closeSimpleGuide()
        compose.onNodeWithTag("player-guide").assertIsFocused()
        assertEquals(1, binds())
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        assertGuideChannel(1)
        compose.pressKey(Key.DirectionDown)
        assertGuideChannel(2)
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        compose.onNodeWithTag("details-watch").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        compose.awaitScheduledWork(profileDispatcher) { activeSubscriptions == setOf(SubscriptionChannelId(2)) }
        advance(400)
        compose.onNodeWithTag("epg-screen").assertDoesNotExist()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertEquals(2, binds())
        presentFirstFrame(SubscriptionChannelId(2))
        val recents = LastPlayedChannelStore(playerData)
        assertEquals(listOf(ChannelId(2), ChannelId(1)), runBlocking { recents.recentChannelIds.first() })

        compose.pressKey(Key.DirectionDown)
        settle()
        compose.onNodeWithTag("player-info").assertIsFocused()
        compose.pressKey(Key.Back)
        advance(400)
        compose.onNodeWithTag("player-actions").assertDoesNotExist()
        assertEquals(0, exits)
        compose.pressKey(Key.Back)
        settle()
        assertEquals(1, exits)
        compose.onNodeWithTag("epg-screen").assertDoesNotExist()
        assertEquals(2, binds())
    }

    @Test
    @org.junit.experimental.categories.Category(at.bernhardberger.tvhplayer.testutil.VisualCapture::class)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun simpleGuideEvidence() {
        startSimpleGuide()
        captureSimpleGuide("grid")
        closeSimpleGuide()
        compose.onNodeWithTag("player-guide").assertIsFocused()
        captureSimpleGuide("back-focus")
    }

    @Test
    fun simpleRecordingsReturnsToTheZappedChannelAndRestoresFocus() =
        simpleRecordingsJourney(capture = false, comparePanels = true)

    @Test
    @org.junit.experimental.categories.Category(at.bernhardberger.tvhplayer.testutil.VisualCapture::class)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun simpleRecordingsEvidence() = simpleRecordingsJourney(capture = true)

    @Test
    @org.junit.experimental.categories.Category(at.bernhardberger.tvhplayer.testutil.VisualCapture::class)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun fullScheduleEvidence() = simpleRecordingsJourney(capture = true, fullSchedule = true)

    @Test
    fun watchingFromRecordingGuideReplacesTheRecordingJourney() = simpleRecordingsJourney(capture = false, watchFromGuide = true)

    @Test
    fun playingTheNextRecordingReturnsFocusToIt() = simpleRecordingsJourney(capture = false, playNext = true)

    @Test
    fun recordingEndWithProgrammeOffersStaysInSimple() =
        simpleRecordingsJourney(capture = false, playNext = true, programmeOffers = true)

    @Test
    fun closingRecordingsCancelsAnUncommittedStart() =
        simpleRecordingsJourney(capture = false, cancelStart = CancelStart.LIST)

    @Test
    fun closingRecordingsAfterPlaybackAcceptsKeepsTheRecordingRoute() =
        simpleRecordingsJourney(capture = false, cancelStart = CancelStart.AFTER_ACCEPT)

    @Test
    fun backingOutOfResumeCancelsThePendingStart() =
        simpleRecordingsJourney(capture = false, cancelStart = CancelStart.RESUME)

    @Test
    fun anotherRecordingCanStartAfterBackingOutOfResume() =
        simpleRecordingsJourney(capture = false, cancelStart = CancelStart.OTHER_RECORDING)

    @Test
    fun losingTheConnectionClosesTheRecordingsListAndSchedule() = simpleRecordingsJourney(capture = false, connectWait = true)

    @Test
    fun noKeyTunesOrOpensThePlayerScheduleDuringASimpleConnectWait() =
        simpleRecordingsJourney(capture = false, connectWait = true, checkWaitKeys = true)

    @Test
    fun noKeyTunesUnderAFullConnectWaitThatClosedThePlayerSchedule() =
        simpleRecordingsJourney(capture = false, connectWait = true, checkWaitKeys = true, fullSchedule = true)

    private enum class CancelStart { LIST, AFTER_ACCEPT, RESUME, OTHER_RECORDING }

    private fun simpleRecordingsJourney(
        capture: Boolean, watchFromGuide: Boolean = false, playNext: Boolean = false,
        cancelStart: CancelStart? = null, connectWait: Boolean = false, checkWaitKeys: Boolean = false,
        fullSchedule: Boolean = false, programmeOffers: Boolean = false, comparePanels: Boolean = false,
    ) {
        val installGate = PlaybackCommandGate().takeIf { cancelStart == CancelStart.AFTER_ACCEPT }
        var exits = 0
        var ended = false
        val now = kotlin.time.Clock.System.now()
        val logo = at.bernhardberger.tvheadend.sdk.core.ArtworkId(101)
        val channels = ChannelCatalog.create(listOf(
            Channel.create(ChannelId(1), name = "Harbor Sport", number = 1),
            Channel.create(ChannelId(2), name = "Ridge Earth", number = 2,
                icon = at.bernhardberger.tvheadend.sdk.core.ChannelIcon.ImageCache(logo)),
        ))
        if (capture) images.install(FixtureArt.imageLoader(context, mapOf(logo to FixtureArt.picon("ridge-earth"))))
        val ruleId = at.bernhardberger.tvheadend.sdk.core.AutorecRuleId("ridge-series")
        val rule = at.bernhardberger.tvheadend.sdk.core.AutorecRule.create(ruleId)
        fun entry(id: Long, title: String, state: DvrEntryState, offset: Int, resume: Int? = null) =
            DvrEntry.create(DvrEntryId(id), title = title, channelId = ChannelId(2), state = state,
                start = now + offset.seconds,
                stop = if (programmeOffers && id == 11L) now - 30.seconds else now + (offset + 3_600).seconds,
                playPosition = resume?.seconds,
                autorecRuleId = ruleId.takeIf { id == 11L || id == 15L || (id == 12L && watchFromGuide) },
                files = when {
                    programmeOffers && id == 11L ->
                        listOf(DvrRecordingFile.create(start = now + offset.seconds, stop = now - 30.seconds))
                    state == DvrEntryState.RECORDING -> listOf(DvrRecordingFile.create(start = now + offset.seconds))
                    else -> null
                })
        val rows = listOf(
            entry(11, "Ridge Light: In Search of the Valleys Hidden Beyond the Old Northern Pass", DvrEntryState.COMPLETED, -6_000, 900),
            entry(12, "Over the Ridge", if (watchFromGuide) DvrEntryState.COMPLETED else DvrEntryState.RECORDING, -1_000),
            entry(13, "Not started", DvrEntryState.SCHEDULED, 4_000),
            entry(14, "Failed", DvrEntryState.MISSED, -500),
        ) + listOf(entry(15, "The next ridge", DvrEntryState.COMPLETED, -4_000))
            .takeIf { playNext || cancelStart == CancelStart.OTHER_RECORDING }.orEmpty()
        val programmes = channels.channels.filter { watchFromGuide || connectWait || programmeOffers || capture }.map {
            EpgEvent.create(EventId(it.id.value), it.id, now - 1_000.seconds, now + 2_600.seconds,
                title = when {
                    capture -> "Ridge Light"
                    programmeOffers -> "On air now"
                    else -> "In the Guide ${it.number}"
                })
        }
        fun observation(entries: List<DvrEntry>) = SessionObservation.create(
            sessionState = ready(channels).sessionState, channelState = ChannelRepositoryState.Current(channels),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(events = programmes)),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries, autorecRules = listOf(rule))),
            recordingProgressCapability = at.bernhardberger.tvheadend.sdk.core.RecordingProgressCapability.SUPPORTED,
        )
        fun scene(name: String) {
            if (!capture) return
            captureSimpleScene("4c-after-recordings-$name")
        }
        app(observation(rows), awaitRows = false, holdLive = true, simpleMode = !fullSchedule, autoplay = fullSchedule,
            simpleRecordings = true, simpleGuide = watchFromGuide, reportsReady = { true }, persistedChannel = ChannelId(1),
            onRequestExit = { exits++ }, reportsEnded = { ended }, continueAutomatically = false,
            captureBackdrop = if (capture) FixtureArt.art("still-ridge-light").asImageBitmap() else null,
            playbackCommandGate = installGate)
        presentFirstFrame(SubscriptionChannelId(1))
        compose.pressKey(Key.ChannelUp)
        presentFirstFrame(SubscriptionChannelId(2))
        fun scheduleBounds() = compose.onNodeWithTag("channel-schedule-panel").fetchSemanticsNode().boundsInRoot
        val simpleScheduleBounds = if (comparePanels) {
            compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
            scheduleBounds().also { compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400) }
        } else null
        fun openScheduleFromControls() {
            compose.pressKey(Key.DirectionDown)
            compose.pressUntilFocused(hasTestTag("player-schedule"), direction = Key.DirectionRight)
            compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
        }
        if (capture) {
            if (fullSchedule) {
                openScheduleFromControls()
                captureSimpleScene("4c-schedule-full")
                return
            }
            compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
            captureSimpleScene("4c-schedule")
            compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
            compose.pressKey(Key.DirectionDown)
            compose.pressUntilFocused(hasTestTag("player-settings"), direction = Key.DirectionRight)
            compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
            compose.pressUntilFocused(hasTestTag("playback-options-leave"), direction = Key.DirectionDown)
            captureSimpleScene("4c-options")
            compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
        }
        if (!checkWaitKeys) {
            if (capture) {
                compose.onNodeWithTag("player-settings").assertIsFocused()
                compose.pressUntilFocused(hasTestTag("player-recordings"), direction = Key.DirectionLeft)
            } else {
                compose.pressKey(Key.DirectionDown)
                compose.pressUntilFocused(hasTestTag("player-recordings"), direction = Key.DirectionRight)
            }
            compose.onNodeWithTag("player-record").assertExists()
            if (capture) {
                compose.settleFrames(1, frameMillis = 320)
                compose.onNodeWithTag("player-recordings").assertIsFocused()
            }
            scene("controls")
            compose.pressKey(Key.DirectionCenter)
            advance(400)
            compose.onNodeWithTag("recording-list-entry-12").assertIsFocused()
            compose.onNodeWithTag("recording-list-entry-13").assertDoesNotExist()
            compose.onNodeWithTag("recording-list-entry-14").assertDoesNotExist()
            assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
            assertEquals(setOf(SubscriptionChannelId(2)), activeSubscriptions)
            scene("list")
        }
        if (connectWait) {
            fun interrupt() {
                compose.runOnIdle { runtime.onAppBackgrounded(interactive = false) }
                compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == null }
                compose.runOnIdle {
                    session.publish(connecting(channels))
                    runtime.onAppForegrounded()
                }
                compose.awaitScheduledWork(profileDispatcher) { runtime.videoPresentation.value.channelStartAtMillis != null }
                compose.settleFrames(2)
            }
            fun restore() {
                compose.runOnIdle { session.publish(observation(rows)) }
                presentFirstFrame(SubscriptionChannelId(2))
                compose.settleFrames(2)
            }
            // The wait covers the player: nothing hidden under it may keep Back or keys.
            if (!checkWaitKeys) {
                interrupt()
                compose.onNodeWithTag("player-recordings-panel").assertDoesNotExist()
                compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
                restore()
            }
            if (fullSchedule) openScheduleFromControls() else compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
            compose.onNodeWithTag("channel-schedule-panel").assertExists()
            interrupt()
            compose.onNodeWithTag("channel-schedule-panel").assertDoesNotExist()
            compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
            if (checkWaitKeys) {
                val before = binds()
                compose.pressKey(Key.One)
                compose.pressKey(Key.ChannelUp)
                if (!fullSchedule) {
                    compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
                    compose.onNodeWithTag("channel-schedule-panel").assertDoesNotExist()
                }
                restore()
                assertEquals(before + 1, binds())
                assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
                if (!fullSchedule) {
                    compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
                    compose.onNodeWithTag("channel-schedule-panel").assertExists()
                    compose.pressKey(Key.Guide, settleFrames = 1, frameMillis = 400)
                    compose.onNodeWithTag("channel-schedule-panel").assertDoesNotExist()
                }
                openScheduleFromControls()
                compose.onNodeWithTag("channel-schedule-panel").assertExists()
                compose.pressKey(Key.DirectionUp)
                compose.onNode(hasText(context.getString(R.string.channel_schedule_today)) and isFocused()).assertExists()
                val schedule = compose.onNodeWithTag("channel-schedule-panel").fetchSemanticsNode().boundsInRoot
                compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
                compose.pressKey(Key.Menu, settleFrames = 1, frameMillis = 400)
                val options = compose.onNodeWithTag("playback-options-overlay").fetchSemanticsNode().boundsInRoot
                assertEquals("Schedule uses the same vertical frame as Options", options.top to options.bottom,
                    schedule.top to schedule.bottom)
                return
            }
            compose.runOnIdle {
                session.publish(SessionObservation.create(
                    sessionState = SessionState.Unavailable(SessionFailure.AUTHENTICATION_REJECTED),
                    channelState = ChannelRepositoryState.Stale(channels),
                ))
            }
            compose.settleFrames(1, frameMillis = 15_100)
            compose.settleFrames(1, frameMillis = 400)
            compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
            assertEquals(0, exits)
            return
        }
        if (watchFromGuide) {
            for (target in listOf(2, 1)) {
                compose.runOnIdle { session.publish(observation(rows)) }
                compose.pressKey(Key.DirectionCenter)
                compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Recording(DvrEntryId(12)) }
                compose.runOnIdle {
                    session.publish(observation(rows.map {
                        if (it.id == DvrEntryId(12)) entry(12, "Over the Ridge", DvrEntryState.RECORDING, -1_000) else it
                    }))
                }
                compose.settleFrames(1, frameMillis = 400)
                compose.pressKey(Key.Info)
                compose.onNodeWithTag("details-edit_rule").assertDoesNotExist()
                compose.onNodeWithTag("details-more").assertDoesNotExist()
                compose.pressUntilFocused(hasTestTag("details-show_guide"), direction = Key.DirectionRight)
                compose.pressKey(Key.DirectionCenter)
                compose.settleFrames(1, frameMillis = 400)
                assertGuideChannel(2)
                if (target == 2) {
                    compose.pressKey(Key.Back)
                    compose.settleFrames(1, frameMillis = 400)
                    compose.onNodeWithTag("epg-screen").assertDoesNotExist()
                    assertEquals(AppPlaybackTarget.Recording(DvrEntryId(12)), runtime.activeTarget.value)
                    compose.pressKey(Key.Info)
                    compose.pressUntilFocused(hasTestTag("details-show_guide"), direction = Key.DirectionRight)
                    compose.pressKey(Key.DirectionCenter)
                    compose.settleFrames(1, frameMillis = 400)
                    assertGuideChannel(2)
                }
                if (target == 1) compose.pressKey(Key.DirectionUp)
                assertGuideChannel(target)
                compose.pressKey(Key.DirectionCenter)
                compose.settleFrames(1, frameMillis = 400)
                compose.onNodeWithTag("details-watch").assertIsFocused()
                compose.pressKey(Key.DirectionCenter)
                presentFirstFrame(SubscriptionChannelId(target.toLong()))
                compose.onNodeWithTag("player-recordings-panel").assertDoesNotExist()
                if (target == 2) {
                    compose.pressKey(Key.DirectionDown)
                    compose.pressUntilFocused(hasTestTag("player-recordings"), direction = Key.DirectionRight)
                    compose.pressKey(Key.DirectionCenter)
                    compose.settleFrames(1, frameMillis = 400)
                    compose.onNodeWithTag("recording-list-entry-12").assertIsFocused()
                }
            }
            compose.onNodeWithTag("player-banner").assertExists()
            compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
            compose.onNodeWithTag("player-banner").assertDoesNotExist()
            compose.pressKey(Key.Back)
            compose.settleFrames(2)
            assertEquals(1, exits)
            return
        }
        compose.pressKey(Key.Back)
        advance(400)
        compose.onNodeWithTag("player-recordings").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        repeat(if (playNext || cancelStart == CancelStart.OTHER_RECORDING) 2 else 1) { compose.pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("recording-list-entry-11").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        compose.onNodeWithTag("recording-resume").assertIsFocused()
        if (installGate != null) {
            compose.runOnIdle {
                session.scriptRecordingPlaybackFailure(at.bernhardberger.tvheadend.sdk.core.PlaybackBindingResult.TargetUnavailable)
            }
            compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
            compose.onNodeWithTag("player-recordings-panel").assertExists()
            compose.onNodeWithTag("recording-list-entry-11").assertIsFocused()
            assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
            compose.runOnIdle { session.scriptRecordingPlaybackSuccess() }
            compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
            compose.onNodeWithTag("recording-resume").assertIsFocused()
            compose.runOnIdle { rejectRecordingInstalls = true }
            compose.pressKey(Key.DirectionCenter)
            compose.awaitScheduledWork(profileDispatcher) {
                (runtime.state.value as? at.bernhardberger.tvhplayer.playback.AppPlaybackState.Failed)?.target ==
                    AppPlaybackTarget.Recording(DvrEntryId(11))
            }
            assertNull(runtime.activeTarget.value)
            assertEquals(11L, (compose.runOnIdle { navState.topAppRoute() } as? RecordingPlayerKey)?.recordingId)
            compose.settleFrames(2)
            compose.onNodeWithTag("tv-recovery-overlay").assertExists()
            compose.runOnIdle { rejectRecordingInstalls = false }
            compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
            assertEquals(2L, (compose.runOnIdle { navState.topAppRoute() } as? LivePlayerKey)?.channelId)
            presentFirstFrame(SubscriptionChannelId(2))
            compose.onNodeWithTag("recording-list-entry-11").assertIsFocused()
            compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
            compose.onNodeWithTag("recording-resume").assertIsFocused()
            val bindsBeforeInstall = session.calls.count { it == FakeSessionCall.BIND_RECORDING_PLAYBACK }
            compose.runOnIdle { installGate.hold() }
            try {
                compose.pressKey(Key.DirectionCenter)
                // Binding happens before the install marker; the SDK stop command waits after it.
                compose.awaitScheduledWork(profileDispatcher) {
                    installGate.waiting && session.calls.count { it == FakeSessionCall.BIND_RECORDING_PLAYBACK } > bindsBeforeInstall
                }
                val beforeVolume = unconsumedKeys
                compose.pressKey(Key.VolumeUp)
                assertTrue("Volume Up passes through the install guard", unconsumedKeys > beforeVolume)
                compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
                compose.pressKey(Key.ChannelUp)
                compose.pressKey(Key.Guide)
                compose.pressKey(Key.DirectionDown)
                compose.onNodeWithTag("recording-resume").assertIsFocused()
            } finally {
                compose.runOnIdle { installGate.release() }
            }
            compose.awaitScheduledWork(profileDispatcher) {
                runtime.activeTarget.value == AppPlaybackTarget.Recording(DvrEntryId(11))
            }
            val routes = compose.runOnIdle { navState.appRoutes() }
            assertEquals(11L, (routes.last() as? RecordingPlayerKey)?.recordingId)
            assertEquals(1, routes.count { it is RecordingPlayerKey })
            assertFalse(GuideKey in routes)
            compose.onNodeWithTag("epg-screen").assertDoesNotExist()
            return
        }
        if (cancelStart != null) {
            val gated = CompletableDeferred<Unit>()
            val arrived = CompletableDeferred<Unit>()
            compose.runOnIdle {
                playerData.readGate = gated
                playerData.readArrived = arrived
            }
            compose.pressKey(Key.DirectionCenter)
            compose.awaitScheduledWork(profileDispatcher) { arrived.isCompleted }
            compose.pressKey(Key.Back)
            compose.settleFrames(1, frameMillis = 400)
            compose.onNodeWithTag("recording-resume").assertDoesNotExist()
            if (cancelStart == CancelStart.LIST) {
                compose.pressKey(Key.Back, settleFrames = 2)
                compose.onNodeWithTag("player-recordings-panel").assertDoesNotExist()
            }
            if (cancelStart == CancelStart.OTHER_RECORDING) {
                compose.runOnIdle { playerData.readGate = null }
                compose.pressUntilFocused(hasTestTag("recording-list-entry-15"), direction = Key.DirectionUp)
                compose.pressKey(Key.DirectionCenter)
                compose.awaitScheduledWork(profileDispatcher) {
                    runtime.activeTarget.value == AppPlaybackTarget.Recording(DvrEntryId(15))
                }
                gated.complete(Unit)
                return
            }
            compose.runOnIdle {
                playerData.readGate = null
                gated.complete(Unit)
            }
            settle()
            assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
            compose.onNodeWithTag(if (cancelStart == CancelStart.LIST) "player-recordings"
                else "recording-list-entry-11").assertIsFocused()
            return
        }
        var installedStart: Long? = null
        val resumeListener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) installedStart = newPosition.positionMs
            }
        }
        val checkBookmark = !playNext && !capture
        if (checkBookmark) compose.runOnIdle { player.addListener(resumeListener) }
        compose.pressKey(Key.DirectionCenter)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Recording(DvrEntryId(11)) }
        if (checkBookmark) {
            compose.settleFrames(2)
            compose.runOnIdle {
                player.removeListener(resumeListener)
                assertEquals(900_000L, installedStart)
            }
        }
        if (playNext) {
            compose.runOnIdle {
                ended = true
                playerListeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_ENDED) }
            }
            compose.settleFrames(1, frameMillis = 400)
            compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
            compose.onNodeWithText(context.getString(R.string.recording_end_play), useUnmergedTree = true).assertExists()
            if (programmeOffers) {
                compose.onNodeWithText("On air now", useUnmergedTree = true).assertExists()
                compose.onNodeWithTag("recording-end-card-1").assertExists()
            }
            compose.onNodeWithTag("nav-rail").assertDoesNotExist()
            for (resource in listOf(R.string.context_delete, R.string.recordings_grouping_folders,
                R.string.recordings_schedule, R.string.context_edit_series)) {
                compose.onNodeWithText(context.getString(resource), useUnmergedTree = true).assertDoesNotExist()
            }
            for (tag in listOf("nav-home", "nav-guide", "nav-recordings", "nav-settings", "details-edit_rule")) {
                compose.onNodeWithTag(tag).assertDoesNotExist()
            }
            ended = false
            compose.pressKey(Key.DirectionCenter)
            compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Recording(DvrEntryId(15)) }
        }
        compose.settleFrames(1, frameMillis = 400)
        compose.onNodeWithTag("player-banner").assertExists()
        compose.pressKey(Key.Back)
        compose.settleFrames(2)
        compose.onNodeWithTag("player-banner").assertDoesNotExist()
        compose.pressKey(Key.Back)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        presentFirstFrame(SubscriptionChannelId(2))
        compose.onNodeWithTag("recording-list-entry-${if (playNext) 15 else 11}").assertIsFocused()
        val listPanel = compose.onNodeWithTag("player-recordings-panel")
        val populatedBounds = listPanel.fetchSemanticsNode().boundsInRoot
        if (simpleScheduleBounds != null) assertEquals(simpleScheduleBounds, populatedBounds)
        scene("return")
        compose.runOnIdle { session.publish(observation(emptyList())) }
        advance(400)
        compose.onNodeWithText(context.getString(R.string.recordings_empty)).assertExists()
        compose.onNodeWithText(context.getString(R.string.close)).assertIsFocused()
        assertEquals("The panel keeps its frame when the list is empty",
            populatedBounds, listPanel.fetchSemanticsNode().boundsInRoot)
        scene("empty")
        compose.pressKey(Key.Back)
        advance(400)
        compose.onNodeWithTag("player-recordings").assertIsFocused()
        if (simpleScheduleBounds != null) {
            setFixtureMode(UserProfileMode.FULL)
            settle()
            assertEquals(UserProfileMode.FULL, runBlocking { profileOwner.userProfiles.first().active?.mode })
            openScheduleFromControls()
            assertEquals(simpleScheduleBounds, scheduleBounds())
        }
    }

    @Test
    fun simpleGuideLiveFailureReturnsToPlayerRetry() {
        startSimpleGuide()
        compose.runOnIdle {
            player.play()
            runtime.onRecoveryRequired(at.bernhardberger.tvheadend.sdk.media3.PlaybackRecoveryReason.LIVE_ENDED)
        }
        compose.awaitScheduledWork(profileDispatcher) { runtime.state.value is at.bernhardberger.tvhplayer.playback.AppPlaybackState.Failed }
        advance(500)
        compose.onNodeWithTag("epg-screen").assertDoesNotExist()
        compose.onNodeWithTag("tv-recovery-status").assertExists()
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        assertEquals(1, binds())
        compose.mainClock.advanceTimeBy(5_000)
        compose.awaitScheduledWork(profileDispatcher) { binds() == 2 }
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
    }

    @Test
    fun simpleGuideBackAfterPausedReconnectRebinds() {
        val guide = startSimpleGuide(pauseAndRewind = true)
        // The fixture's source is held rather than playing a real frame; pause the installed
        // target explicitly and replace the session proof while the Guide owns focus.
        compose.runOnIdle { runtime.pause() }
        advance(100)
        compose.runOnIdle { session.replaceGeneration(guide) }
        // Let the Guide settle after the generation change before dispatching its Back key.
        advance(300)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == null }
        assertGuideChannel(1)
        assertEquals(null, runtime.activeTarget.value)
        assertEquals(1, binds())
        closeSimpleGuide()
        compose.awaitScheduledWork(profileDispatcher) { binds() == 2 }
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
        compose.onNodeWithTag("player-guide").assertIsFocused()
    }

    @Test
    fun simpleGuideBackAfterSessionStopRebinds() {
        startSimpleGuide()
        compose.runOnIdle { runtime.stopFromSession { true } }
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == null }
        closeSimpleGuide()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
        assertEquals(2, binds())
    }

    private fun startSimpleGuide(pauseAndRewind: Boolean = false, onRequestExit: () -> Unit = {}): SessionObservation {
        val now = kotlin.time.Instant.fromEpochMilliseconds(System.currentTimeMillis())
        val programmes = catalog.channels.map { channel ->
            EpgEvent.create(EventId(channel.id.value), channel.id,
                kotlin.time.Instant.fromEpochSeconds(now.epochSeconds - 600),
                kotlin.time.Instant.fromEpochSeconds(now.epochSeconds + 1_800),
                title = "In the Guide ${channel.number}")
        }
        val initial = SessionObservation.create(
            sessionState = ready(catalog).sessionState,
            channelState = ChannelRepositoryState.Current(catalog),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create(events = programmes)),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
        )
        app(initial, awaitRows = false, holdLive = true, simpleMode = true,
            simpleGuide = true, simplePauseAndRewind = pauseAndRewind, reportsReady = { true }, onRequestExit = onRequestExit)
        presentFirstFrame(SubscriptionChannelId(1))
        compose.pressKey(Key.DirectionDown)
        settle()
        compose.onNodeWithTag(if (pauseAndRewind) "player-pause" else "player-info").assertIsFocused()
        compose.pressUntilFocused(hasTestTag("player-guide"), direction = Key.DirectionRight)
        compose.pressKey(Key.DirectionCenter)
        advance(400)
        assertGuideChannel(1)
        return initial
    }

    private fun assertGuideChannel(channel: Int) {
        compose.onNodeWithTag("epg-screen").assertExists()
        compose.onNode(hasText("In the Guide $channel") and isFocused()).assertExists()
    }

    private fun closeSimpleGuide() {
        compose.pressKey(Key.Back)
        advance(400)
        compose.onNodeWithTag("epg-screen").assertDoesNotExist()
    }

    private fun captureSimpleGuide(scene: String) = captureSimpleScene("guide-$scene")

    private fun captureSimpleScene(scene: String) {
        val view = compose.activity.window.decorView
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        compose.runOnIdle {
            view.draw(android.graphics.Canvas(bitmap))
        }
        CaptureOutput.writePng(java.io.File("../artifacts/player-chrome/simple-$scene-en-font1.0.png"), bitmap)
        bitmap.recycle()
    }

    @Test fun confirmingSimpleLeaveWithTheRemoteReturnsToTheLastFullProfile() = confirmingSimpleLeave(true)

    @Test fun backFromAPendingProfileSwitchPreventsLateSignInFromChangingTheViewer() {
        backFromAPendingProfileSwitch(connectionless = false)
    }

    @Test fun backDuringDisconnectPreventsAConnectionlessSimpleProfileFromTakingOver() {
        backFromAPendingProfileSwitch(connectionless = true)
    }

    private fun backFromAPendingProfileSwitch(connectionless: Boolean) {
        val first = ServerProfileId.generate()
        val source = ServerProfileReadResult.anonymous(first, "192.0.2.1", 9982)
        val store = FakeServerProfileStore(source)
        val next = if (connectionless) null else runBlocking {
            (store.addAnonymous(java.net.InetAddress.getLoopbackAddress().hostAddress, port = 9983) as ServerProfileWriteResult.Applied).id
        }
        val other = UserProfile("viewer", "Other viewer",
            if (connectionless) UserProfileMode.SIMPLE else UserProfileMode.FULL, listOfNotNull(next?.value), next?.value)
        val disconnectStarted = CompletableDeferred<Unit>()
        val allowDisconnect = CompletableDeferred<Unit>()
        var holdDisconnect = false
        app(ready(catalog), awaitRows = false, profile = source, profileStore = store,
            savedUser = twoProfilePreferences(first, other), beforeDisconnect = {
                if (holdDisconnect) {
                    holdDisconnect = false
                    disconnectStarted.complete(Unit)
                    allowDisconnect.await()
                }
            })
        openProfilePage(other.id)
        holdDisconnect = connectionless
        val autoAdvance = compose.mainClock.autoAdvance
        try {
            compose.pressKey(Key.DirectionCenter)
            compose.awaitScheduledWork(profileDispatcher) {
                if (connectionless) disconnectStarted.isCompleted else profileOwner.switchInProgress.value
            }
            if (connectionless) {
                compose.mainClock.autoAdvance = false
                val frameTime = compose.mainClock.currentTime
                compose.runOnUiThread {
                    // Send the whole native Back press and release the disconnect in one main-thread turn.
                    val activity = compose.activity
                    val back = android.view.KeyEvent.KEYCODE_BACK
                    activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, back))
                    activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, back))
                    allowDisconnect.complete(Unit)
                }
                profileDispatcher.scheduler.runCurrent()
                compose.waitForIdle()
                assertEquals("Disconnect resumes before Compose advances a frame", frameTime, compose.mainClock.currentTime)
            } else {
                compose.pressKey(Key.Back)
                settle()
                compose.onNodeWithTag("settings-row-${userProfileRowId(other.id)}").assertIsFocused()
                session.publish(ready(catalog))
            }
        } finally {
            allowDisconnect.complete(Unit)
            compose.mainClock.autoAdvance = autoAdvance
        }
        settle()
        assertEquals(TEST_USER_ID, runBlocking { profileOwner.userProfiles.first().active?.id })
        assertEquals(first, runBlocking { (store.profiles() as ServerProfileListResult.Available).activeId })
        assertEquals(first, profileOwner.liveProfile.value)
        compose.onNodeWithTag("setup-host").assertDoesNotExist()
        compose.onNodeWithTag("settings-row-${userProfileRowId(other.id)}").assertIsFocused()
    }

    @Test fun simpleProfileWithNoConnectionOpensSetupOnColdStart() {
        val prefs = testUserPreferences().toMutablePreferences()
            .apply { setUserProfileMode(TEST_USER_ID, UserProfileMode.SIMPLE) }
        app(awaitRows = false, simpleMode = true, serverInUse = false, savedUser = prefs,
            profileStore = FakeServerProfileStore())
        assertDisconnectedProfileHasSetup()
    }

    @Test fun turningAConnectionlessActiveProfileSimpleOpensSetup() {
        app(awaitRows = false, serverInUse = false, savedUser = testUserPreferences(),
            profileStore = FakeServerProfileStore())
        settle()
        setFixtureMode(UserProfileMode.SIMPLE)
        assertDisconnectedProfileHasSetup()
    }

    @Test fun usingAConnectedProfileFromSettingsOpensHome() = useProfileFromSettings(connected = true)

    @Test fun usingAConnectionlessProfileFromSettingsOpensConnectionSetup() = useProfileFromSettings(connected = false)

    @Test fun usingAProfileOnAnotherConnectionFromSettingsWaitsForSignInThenOpensHome() =
        useProfileFromSettings(connected = true, anotherConnection = true)

    private fun useProfileFromSettings(connected: Boolean, anotherConnection: Boolean = false) {
        val source = ServerProfileId.generate()
        val server = ServerProfileReadResult.anonymous(source, "192.0.2.1", 9982)
        val store = FakeServerProfileStore(server)
        val targetConnection = when {
            anotherConnection -> runBlocking {
                (store.addAnonymous("192.0.2.2") as ServerProfileWriteResult.Applied).id
            }
            connected -> source
            else -> null
        }
        val target = UserProfile("other", "Another viewer", UserProfileMode.FULL,
            listOfNotNull(targetConnection?.value), targetConnection?.value)
        app(ready(catalog), awaitRows = false, profile = server, profileStore = store,
            savedUser = twoProfilePreferences(source, target))
        openProfilePage(target.id)
        val connects = session.calls.count { it == FakeSessionCall.CONNECT }
        compose.pressKey(Key.DirectionCenter)
        if (anotherConnection) {
            compose.awaitScheduledWork(profileDispatcher) { session.calls.count { it == FakeSessionCall.CONNECT } > connects }
            assertEquals(TEST_USER_ID, runBlocking { profileOwner.userProfiles.first().active?.id })
            assertEquals(source, runBlocking { (store.profiles() as ServerProfileListResult.Available).activeId })
            // The fake does not necessarily move away from the previous Ready observation.
            // Publish the trial's Connecting state before delivering the new sign-in.
            session.publish(connecting(catalog))
            compose.waitForIdle()
            session.publish(ready(catalog))
            compose.awaitScheduledWork(profileDispatcher) { profileOwner.liveProfile.value == targetConnection }
        }
        if (connected) {
            settle()
            compose.onNodeWithTag("home-header").assertExists()
            assertEquals(targetConnection, profileOwner.liveProfile.value)
        } else {
            assertDisconnectedProfileHasSetup()
        }
        assertEquals(target.id, runBlocking { profileOwner.userProfiles.first().active?.id })
    }

    @Test fun askingAtStartupTakesFocusBeforeAutoplayAndBackKeepsTheLastViewer() {
        val id = ServerProfileId.generate()
        val source = ServerProfileReadResult.anonymous(id, "offline.invalid", 9982)
        val other = UserProfile("other", "Other viewer", UserProfileMode.SIMPLE, listOf(id.value), id.value)
        val prefs = twoProfilePreferences(id, other).toMutablePreferences().apply {
            this[androidx.datastore.preferences.core.booleanPreferencesKey("askForUserProfileAtStartup")] = true
        }
        app(ready(catalog), awaitRows = false, holdLive = true, profile = source, savedUser = prefs,
            bootstrapHandle = androidx.lifecycle.SavedStateHandle(), bootstrapAutoplay = true)
        settle()
        compose.onNodeWithTag("profile-chooser-$TEST_USER_ID").assertIsFocused()
        compose.onNodeWithTag("home-header").assertDoesNotExist()
        compose.onNodeWithTag("nav-settings").assertDoesNotExist()
        assertEquals(0, binds())
        for (shortcut in listOf(Key.Guide, Key(android.view.KeyEvent.KEYCODE_DVR), Key(android.view.KeyEvent.KEYCODE_TV))) {
            compose.pressKey(shortcut)
            settle()
            compose.onNodeWithTag("profile-chooser-$TEST_USER_ID").assertIsFocused()
            assertEquals(at.bernhardberger.tvhplayer.core.ApplianceLaunchState.Idle,
                bootstrapOwner.applianceLaunchRequests.state.value)
            assertEquals(0, binds())
        }
        compose.pressKey(Key.Back)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
        assertEquals(TEST_USER_ID, runBlocking { profileOwner.userProfiles.first().active?.id })
        compose.onNodeWithTag("profile-chooser").assertDoesNotExist()
    }

    @Test fun startupChooserKeepsTheGuideEntryWhenSwitchingFromSimpleToFull() =
        startupChooserBrowseEntry(ApplianceEntryDestination.GUIDE, "epg-screen", recreateAroundHandoff = true)

    @Test fun startupChooserKeepsTheRecordingsEntryWhenSwitchingFromSimpleToFull() =
        startupChooserBrowseEntry(ApplianceEntryDestination.RECORDINGS, "recordings-header")

    @Test fun startupChooserStartsLiveInsteadOfTheRequestedGuideWhenKeepingSimple() =
        startupChooserBrowseEntry(ApplianceEntryDestination.GUIDE, "epg-screen", chooseFull = false)

    @Test fun startupChooserStartsLiveWhenLiveWasRequestedAfterTheGuide() {
        val id = ServerProfileId.generate()
        val full = UserProfile("full", "Full viewer", UserProfileMode.FULL, listOf(id.value), id.value)
        app(ready(catalog), awaitRows = false, holdLive = true, simpleMode = true,
            profile = ServerProfileReadResult.anonymous(id, "192.0.2.1", 9982),
            savedUser = twoProfilePreferences(id, full).toMutablePreferences().apply {
                this[androidx.datastore.preferences.core.booleanPreferencesKey("askForUserProfileAtStartup")] = true
            },
            bootstrapHandle = androidx.lifecycle.SavedStateHandle(), earlyBootstrapEntry = ApplianceEntryDestination.GUIDE)
        settle()
        compose.runOnIdle {
            bootstrapOwner.applianceLaunchRequests.requestEntry(ApplianceEntryDestination.LIVE, isPlayerVisible = false)
        }
        compose.pressKey(Key.DirectionRight)
        compose.onNodeWithTag("profile-chooser-${full.id}").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        compose.awaitScheduledWork(profileDispatcher) { activeSubscriptions.isNotEmpty() }
        compose.onNodeWithTag("epg-screen").assertDoesNotExist()
    }

    @Test fun pagesSavedOnAnotherProfileAreDroppedForTheStartupProfilesOwnStart() =
        pagesSavedOnAnotherProfile(UserProfileMode.SIMPLE)

    @Test fun pagesSavedOnAnotherProfileAreDroppedForAFullProfilesAutoplay() =
        pagesSavedOnAnotherProfile(UserProfileMode.FULL)

    private fun pagesSavedOnAnotherProfile(mode: UserProfileMode) {
        val id = ServerProfileId.generate()
        val full = UserProfile("full", "Full viewer", UserProfileMode.FULL, listOf(id.value), id.value)
        app(ready(catalog), holdLive = true, profile = ServerProfileReadResult.anonymous(id, "192.0.2.1", 9982),
            savedUser = twoProfilePreferences(id, full))
        assertTrue(compose.runOnIdle { navState.appRoutes() }.none { it is LivePlayerKey })
        compose.activityRule.scenario.recreate()
        // As after process death: another profile is the one to start with.
        scope.launch {
            profileOwner.useUserProfile(full.id) {}
            profileOwner.setUserProfileMode(full.id, mode)
            uiStore.setAutoStartPlayback(mode == UserProfileMode.FULL)
        }
        compose.awaitScheduledWork(profileDispatcher) {
            runBlocking { profileOwner.userProfiles.first().active }?.let { it.id == full.id && it.mode == mode } == true &&
                runBlocking { uiStore.settings.first().autoStartPlayback } == (mode == UserProfileMode.FULL)
        }
        launchRequests = ApplianceLaunchRequests(onLaunchRequested = runtime::notePlaybackIntent)
        compose.activityRule.scenario.onActivity {
            it.setContent(content = fixtureContent)
        }
        compose.awaitScheduledWork(profileDispatcher) { activeSubscriptions.isNotEmpty() }
        assertEquals(1, compose.runOnIdle { navState.appRoutes() }.size)
        assertTrue(compose.runOnIdle { navState.topAppRoute() } is LivePlayerKey)
    }

    private fun startupChooserBrowseEntry(
        entry: ApplianceEntryDestination,
        screen: String,
        chooseFull: Boolean = true,
        recreateAroundHandoff: Boolean = false,
    ) {
        val id = ServerProfileId.generate()
        val source = ServerProfileReadResult.anonymous(id, "192.0.2.1", 9982)
        val full = UserProfile("full", "Full viewer", UserProfileMode.FULL, listOf(id.value), id.value)
        val prefs = twoProfilePreferences(id.takeUnless { chooseFull }, full).toMutablePreferences().apply {
            this[androidx.datastore.preferences.core.booleanPreferencesKey("askForUserProfileAtStartup")] = true
        }
        app(if (chooseFull) connecting(catalog) else ready(catalog),
            awaitRows = false, holdLive = true, simpleMode = true, profile = source,
            savedUser = prefs, bootstrapHandle = androidx.lifecycle.SavedStateHandle(), earlyBootstrapEntry = entry)
        settle()
        if (chooseFull) compose.pressKey(Key.DirectionRight)
        compose.onNodeWithTag("profile-chooser-${if (chooseFull) full.id else TEST_USER_ID}").assertIsFocused()
        compose.onNodeWithTag(screen).assertDoesNotExist()
        if (chooseFull) {
            val releaseUi = CompletableDeferred<Unit>()
            val releaseHandoff = CompletableDeferred<Unit>()
            val releasePending = CompletableDeferred<Unit>()
            val retainedOwner = bootstrapOwner
            val launch = retainedOwner.applianceLaunchRequests.state
            val originalRequest = (launch.value as ApplianceLaunchState.Pending).request
            compose.runOnIdle {
                playerData.updateGate = releaseUi
                uiData.updateGate = releaseUi
                if (recreateAroundHandoff) uiData.readGate = releaseHandoff
            }
            fun recreate() {
                compose.activityRule.scenario.recreate()
                compose.activityRule.scenario.onActivity { it.setContent(content = fixtureContent) }
            }
            try {
                assertEquals(null, runBlocking { profileOwner.userProfiles.first().active?.currentConnectionId })
                val connects = session.calls.count { it == FakeSessionCall.CONNECT }
                compose.pressKey(Key.DirectionCenter)
                compose.awaitScheduledWork(profileDispatcher) { session.calls.count { it == FakeSessionCall.CONNECT } > connects }
                session.publish(ready(catalog))
                compose.awaitScheduledWork(profileDispatcher) {
                    if (recreateAroundHandoff) {
                        profileOwner.liveProfile.value == id && launch.value == ApplianceLaunchState.Idle
                    } else {
                        val pending = launch.value as? ApplianceLaunchState.Pending
                        pending?.request?.let { it.id != originalRequest.id && it.destination == entry } == true
                    }
                }
                assertEquals(full.id, runBlocking { profileOwner.userProfiles.first().active?.id })
                if (recreateAroundHandoff) {
                    // Sign-in committed and retired the original request, but the chooser cannot
                    // reissue it until the selected profile's settings read completes.
                    compose.onNodeWithTag("profile-chooser").assertExists()
                    assertEquals(ApplianceLaunchState.Idle, launch.value)
                    compose.runOnIdle { playerData.readGate = releaseHandoff }
                    recreate()
                    settle()
                    org.junit.Assert.assertSame(retainedOwner, bootstrapOwner)
                    // Already-Ready startup renders the chooser without waiting for a fresh read.
                    compose.onNodeWithTag("profile-chooser").assertExists()
                    compose.runOnIdle { releaseHandoff.complete(Unit) }
                    // Drain the handoff without advancing a frame that could consume the request.
                    assertEquals(entry, (launch.value as? ApplianceLaunchState.Pending)?.request?.destination)
                    val reissued = launch.value as ApplianceLaunchState.Pending
                    assertTrue(reissued.request.id != originalRequest.id)
                    // A recreated Activity cannot consume the pending entry until its routing
                    // guard confirms the committed profile. Keep that read held across recreation.
                    compose.runOnIdle { playerData.readGate = releasePending }
                    recreate()
                    assertEquals(reissued, launch.value)
                    settle()
                    assertEquals(reissued, launch.value)
                    compose.onNodeWithTag("profile-chooser").assertDoesNotExist()
                    releasePending.complete(Unit)
                }
                settle()
                compose.onNodeWithTag("profile-chooser").assertDoesNotExist()
                compose.onNodeWithTag("setup-host").assertDoesNotExist()
                compose.onNodeWithTag(screen).assertExists()
                if (!recreateAroundHandoff) {
                    // Keep the before-recreation assertion above with both original observers held.
                    compose.runOnIdle { uiData.readGate = releaseUi }
                    recreate()
                    settle()
                }
                org.junit.Assert.assertSame(retainedOwner, bootstrapOwner)
                compose.onNodeWithTag(screen).assertExists()
                assertEquals(0, binds())
            } finally {
                releaseHandoff.complete(Unit)
                releasePending.complete(Unit)
                releaseUi.complete(Unit)
            }
            settle()
            compose.onNodeWithTag(screen).assertExists()
            assertEquals(0, binds())
        } else {
            compose.pressKey(Key.DirectionCenter)
            compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
            compose.onNodeWithTag(screen).assertDoesNotExist()
            assertEquals(TEST_USER_ID, runBlocking { profileOwner.userProfiles.first().active?.id })
        }
    }

    @Test fun sideMenuChooserBackReturnsToTheOriginAndSelectingUsesTheProfile() {
        val id = ServerProfileId.generate()
        val source = ServerProfileReadResult.anonymous(id, "offline.invalid", 9982)
        val other = UserProfile("other", "Other viewer", UserProfileMode.SIMPLE, listOf(id.value), id.value)
        app(ready(catalog), awaitRows = false, holdLive = true, profile = source,
            savedUser = twoProfilePreferences(id, other))
        fun open() {
            compose.onNodeWithTag("nav-switch-profile").performSemanticsAction(SemanticsActions.OnClick)
            settle()
            compose.onNodeWithTag("profile-chooser-$TEST_USER_ID").assertIsFocused()
        }
        settle()
        compose.onNodeWithTag("nav-channels").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        open()
        compose.pressKey(Key.Back)
        settle()
        compose.onNodeWithTag("profile-chooser").assertDoesNotExist()
        compose.onNodeWithTag("nav-channels").assertIsSelected()
        open()
        compose.pressKey(Key.DirectionRight)
        compose.onNodeWithTag("profile-chooser-${other.id}").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
        assertEquals(other.id, runBlocking { profileOwner.userProfiles.first().active?.id })
    }

    private fun assertDisconnectedProfileHasSetup() {
        settle()
        compose.onNodeWithTag("setup-host").assertExists()
        compose.onNodeWithTag("nav-settings", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-header").assertDoesNotExist()
    }

    private fun openProfilePage(id: String) {
        settle()
        compose.onNodeWithTag("nav-settings").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        val step: (Key) -> Unit = { compose.pressKey(it); advance(180) }
        compose.pressUntilFocused(hasTestTag("settings-row-PROFILES"), press = step)
        compose.pressKey(Key.DirectionCenter)
        settle()
        compose.pressUntilFocused(hasTestTag("settings-row-${userProfileRowId(id)}"), press = step)
        compose.pressKey(Key.DirectionCenter)
        settle()
        compose.onNodeWithTag("settings-row-use-profile").assertIsFocused()
    }

    private fun twoProfilePreferences(connection: ServerProfileId?, vararg others: UserProfile): Preferences =
        testUserPreferences(connection).toMutablePreferences().apply {
            this[androidx.datastore.preferences.core.stringPreferencesKey("userProfiles")] =
                Json.encodeToString(listOf(UserProfile(TEST_USER_ID, "Test", UserProfileMode.FULL,
                    listOfNotNull(connection?.value), connection?.value)) + others)
        }

    @Test fun confirmingSimpleLeaveAutoplaysTheLastFullProfilesOwnChannel() =
        confirmingSimpleLeave(true, fullChannel = ChannelId(2))

    @Test fun confirmingSimpleLeaveWithoutAFullProfileOpensProfilesWithoutChangingMode() = confirmingSimpleLeave(false)

    private fun confirmingSimpleLeave(hasFullProfile: Boolean, fullChannel: ChannelId? = null) {
        var exits = 0
        app(ready(catalog), awaitRows = false, holdLive = true, simpleMode = true, onRequestExit = { exits++ },
            keepFullProfile = hasFullProfile, fullProfileAutoplayChannel = fullChannel)
        settle()
        presentFirstFrame(SubscriptionChannelId(1))
        assertEquals(0, startupScreens())
        compose.pressKey(Key.DirectionDown)
        advance(100)
        compose.onNodeWithTag("player-info").assertIsFocused()
        listOf("player-pause", "player-stop", "player-record").forEach { compose.onNodeWithTag(it).assertDoesNotExist() }
        compose.pressUntilFocused(hasTestTag("player-settings"), direction = Key.DirectionRight) {
            compose.pressKey(it)
            advance(50)
        }
        compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
        compose.onNodeWithTag("playback-options-leave").assertExists()
        compose.pressUntilFocused(hasTestTag("playback-options-leave"), direction = Key.DirectionDown)
        compose.pressKey(Key.DirectionCenter)
        advance(300)
        compose.onNodeWithTag("simple-mode-stay").assertIsFocused()
        assertTrue(runBlocking { uiStore.settings.first().simpleMode })
        compose.pressKey(Key.Back)
        advance(300)
        compose.onNodeWithTag("playback-options-leave").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        advance(300)
        compose.onNodeWithTag("simple-mode-stay").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        advance(300)
        compose.onNodeWithTag("playback-options-leave").assertIsFocused()
        compose.pressKey(Key.Back, settleFrames = 1, frameMillis = 400)
        compose.onNodeWithTag("playback-options-overlay").assertDoesNotExist()
        compose.onNodeWithTag("player-settings").assertIsFocused()
        compose.pressKey(Key.DirectionCenter, settleFrames = 1, frameMillis = 400)
        compose.pressUntilFocused(hasTestTag("playback-options-leave"), direction = Key.DirectionDown)
        compose.pressKey(Key.DirectionCenter)
        advance(300)
        compose.onNodeWithTag("simple-mode-stay").assertIsFocused()
        compose.pressKey(Key.DirectionRight)
        compose.pressKey(Key.DirectionCenter)
        advance(800)
        val expected = fullChannel?.let { AppPlaybackTarget.Live(it) }
        compose.awaitScheduledWork(profileDispatcher) {
            runtime.activeTarget.value == expected &&
                activeSubscriptions == fullChannel?.let { setOf(SubscriptionChannelId(it.value)) }.orEmpty()
        }
        val selected = runBlocking { profileOwner.userProfiles.first().active!! }
        assertEquals(!hasFullProfile, runBlocking { uiStore.settings.first().simpleMode })
        if (hasFullProfile) {
            if (fullChannel == null) compose.onNodeWithTag("home-header").assertExists()
            assertEquals("Default", selected.name)
        } else {
            compose.onNodeWithTag("settings-row-${at.bernhardberger.tvhplayer.ui.screens.settings.userProfileRowId(selected.id)}")
                .assertIsFocused()
        }
        assertEquals(0, exits)
    }

    private fun setFixtureMode(mode: at.bernhardberger.tvhplayer.settings.UserProfileMode) = runBlocking {
        val active = profileOwner.userProfiles.first().active!!
        playerData.edit { it.setUserProfileMode(active.id, mode) }
    }

    private fun presentFirstFrame(channelId: SubscriptionChannelId) {
        compose.awaitScheduledWork(profileDispatcher) { channelId in activeSubscriptions }
        compose.runOnIdle {
            player.pause()
            playerListeners.toList().forEach { it.onPlaybackStateChanged(androidx.media3.common.Player.STATE_READY) }
            playerListeners.toList().forEach { it.onRenderedFirstFrame() }
        }
        advance(800)
    }

    @Test fun freshAutoplayKeepsBrandUntilItsSavedChannelCanTune() {
        startAutoplay(connecting(catalog), ChannelId(2))
        compose.onNodeWithText("1 Name 1", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("2 Name 2", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("main-startup-wordmark", useUnmergedTree = true).assertExists()
        assertEquals("Connecting", compose.onNodeWithTag("main-startup-status", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text].single().text)
        assertEquals("the saved choice must not tune", 0, binds())
        assertTrue("cold autoplay retains the branded background",
            compose.onAllNodes(hasTestTag("startup-background-pending") or hasTestTag("startup-background-prepared"),
                useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.pressKey(Key.ChannelUp)
        settle()
        assertEquals("Connecting consumes a zap without tuning", 0, binds())
        session.publish(ready(catalog))
        settle()
        compose.onNodeWithText("2 Name 2", substring = true, useUnmergedTree = true).assertExists()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
    }

    @Test fun autoplayFallsBackWhenTheSavedChannelIsMissing() {
        startAutoplay(connecting(catalog), ChannelId(2))
        assertEquals(0, binds())
        val replacement = Channel.create(ChannelId(3), name = "Replacement", number = 3)
        session.publish(ready(ChannelCatalog.create(listOf(replacement))))
        settle()
        compose.onNodeWithText("3 Replacement", substring = true, useUnmergedTree = true).assertExists()
        assertEquals(AppPlaybackTarget.Live(replacement.id), runtime.activeTarget.value)
        assertEquals(1, binds())
    }

    @Test fun autoplayWithoutSavedDataKeepsBrandUntilReady() {
        startAutoplay(SessionObservation.create(sessionState = SessionState.Connecting), null)
        assertEquals(0, binds())
        session.publish(ready(catalog))
        settle()
        compose.onNodeWithText("1 Name 1", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("main-startup-wordmark", useUnmergedTree = true).assertExists()
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
    }

    @Test fun readyWaitsForTheInitialSavedChoice() {
        val gate = CompletableDeferred<Unit>()
        startAutoplay(connecting(catalog), ChannelId(2), gate)
        session.publish(ready(catalog))
        settle()
        compose.onNodeWithTag("main-startup-wordmark", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("1 Name 1", substring = true, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(0, binds())
        playerData.readGate = null
        gate.complete(Unit)
        settle()
        compose.onNodeWithText("2 Name 2", substring = true, useUnmergedTree = true).assertExists()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
    }

    private lateinit var bootstrapOwner: at.bernhardberger.tvhplayer.viewmodels.MainStartupViewModel
    private var bootstrapGeneration by androidx.compose.runtime.mutableStateOf(0)

    @Test fun stoppedBootstrapRestoresDarkWithoutWithdrawingAutoplay() {
        val gate = CompletableDeferred<Unit>()
        val saved = androidx.lifecycle.SavedStateHandle()
        app(awaitRows = false, bootstrapHandle = saved, bootstrapReadGate = gate, bootstrapAutoplay = true)
        settle()
        compose.runOnIdle {
            bootstrapOwner.finishFreshStart()
            assertTrue(saved.get<Boolean>("startup.requestCreationHandled") != true)
            assertEquals(at.bernhardberger.tvhplayer.core.ApplianceLaunchState.Idle,
                bootstrapOwner.applianceLaunchRequests.state.value)
            // Cancel the old owner's held bootstrap before creating its replacement from the same saved state.
            bootstrapOwner.viewModelScope.cancel()
            bootstrapGeneration++
        }
        settle()
        advance(1_500)
        assertEquals(MainStartupState.ResolvingLocal, bootstrapOwner.state.value)
        assertTrue("recreated Preparing must remember the completed freshness", startupBackgroundCount() == 0)
        gate.complete(Unit)
        settle()
        advance(500)
        assertTrue(bootstrapOwner.state.value is MainStartupState.Ready)
        assertTrue(bootstrapOwner.applianceLaunchRequests.state.value is
            at.bernhardberger.tvhplayer.core.ApplianceLaunchState.Pending)
        assertTrue("restored Ready remains dark while autoplay waits", startupBackgroundCount() == 0)
        assertEquals(0, binds())
    }

    @Test fun coldInitialLiveIntentKeepsGlowWhenBootstrapCoalesces() {
        val gate = CompletableDeferred<Unit>()
        app(awaitRows = false, bootstrapHandle = androidx.lifecycle.SavedStateHandle(),
            bootstrapReadGate = gate, earlyBootstrapEntry = ApplianceEntryDestination.LIVE, bootstrapAutoplay = true)
        settle()
        assertEquals("the read gate keeps bootstrap unfinished when LIVE arrives",
            MainStartupState.ResolvingLocal, bootstrapOwner.state.value)
        val earlyRequest = bootstrapOwner.applianceLaunchRequests.state.value
        assertTrue("LIVE is pending before bootstrap finishes",
            earlyRequest is at.bernhardberger.tvhplayer.core.ApplianceLaunchState.Pending)
        gate.complete(Unit)
        settle()
        assertTrue(bootstrapOwner.state.value is MainStartupState.Ready)
        assertEquals("bootstrap autoplay coalesces with the earlier LIVE request",
            earlyRequest, bootstrapOwner.applianceLaunchRequests.state.value)
        advance(500)
        assertTrue("a cold initial LIVE intent keeps glow after bootstrap", startupBackgroundCount() > 0)
        assertEquals(0, binds())
    }

    @Test fun leavingEndsGlowEvenWhileTheColdRequestRemainsPending() {
        val gate = CompletableDeferred<Unit>()
        app(initial = SessionObservation.create(sessionState = SessionState.Connecting), awaitRows = false,
            bootstrapHandle = androidx.lifecycle.SavedStateHandle(), bootstrapReadGate = gate, bootstrapAutoplay = true)
        settle()
        gate.complete(Unit)
        settle()
        advance(500)
        assertTrue(startupBackgroundCount() > 0)
        val pending = bootstrapOwner.applianceLaunchRequests.state.value
        compose.runOnIdle {
            bootstrapOwner.finishFreshStart()
            bootstrapOwner.applianceLaunchRequests.requestEntry(
                at.bernhardberger.tvhplayer.core.ApplianceEntryDestination.LIVE, false)
        }
        settle()
        assertTrue("a return to the same pending request is dark", startupBackgroundCount() == 0)
        assertEquals(pending, bootstrapOwner.applianceLaunchRequests.state.value)
        assertEquals(0, binds())
    }

    @Test fun restoredBootstrapStaysDarkBeforeAndAfterLocalSettingsArrive() {
        val gate = CompletableDeferred<Unit>()
        app(awaitRows = false, holdLive = true,
            bootstrapHandle = androidx.lifecycle.SavedStateHandle(mapOf(
                "startup.requestCreationHandled" to true, "startup.retainedRequestId" to 7L)),
            bootstrapReadGate = gate)
        settle()
        advance(1_500)
        compose.onNodeWithTag("main-startup-status", useUnmergedTree = true).assertExists()
        assertTrue("restored Preparing must not flash the brand", startupBackgroundCount() == 0)
        gate.complete(Unit)
        settle()
        advance(500)
        compose.onNodeWithText("Connecting", useUnmergedTree = true).assertExists()
        assertTrue("restored Ready remains dark", startupBackgroundCount() == 0)
        compose.onNodeWithTag("main-startup-wordmark", useUnmergedTree = true).assertExists()
        assertEquals(0, binds())
    }

    @Test fun coldBootstrapKeepsTheBrandedPreparingScreen() {
        val gate = CompletableDeferred<Unit>()
        app(awaitRows = false, bootstrapHandle = androidx.lifecycle.SavedStateHandle(), bootstrapReadGate = gate)
        settle()
        advance(1_500)
        assertTrue("cold Preparing retains its brand", startupBackgroundCount() > 0)
        gate.complete(Unit)
        settle()
        assertTrue("cold Ready retains its brand", startupBackgroundCount() > 0)
    }

    private fun startupBackgroundCount() =
        compose.onAllNodes(hasTestTag("startup-background-pending") or hasTestTag("startup-background-prepared"),
            useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun savedPendingLiveUsesTheChannelStartGrace() = pendingLiveGrace(connecting(catalog))

    @Test fun unsavedPendingLiveUsesTheSameChannelStartGrace() =
        pendingLiveGrace(SessionObservation.create(sessionState = SessionState.Connecting))

    @Test fun sessionLostBeforeThePictureKeepsTheOriginalGraceThroughRecoveryHandoff() {
        app(connecting(catalog), awaitRows = false, holdLive = true, autoplay = true)
        settle()
        advance(5_000)
        session.publish(ready(catalog))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value != null }
        session.publish(SessionObservation.create(
            sessionState = SessionState.Unavailable(SessionFailure.TRANSPORT_UNAVAILABLE),
            channelState = ChannelRepositoryState.Stale(catalog),
        ))
        // This crosses T0 + 15 s, but not the later runtime start's own deadline.
        advance(10_000)
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        assertEquals("RECOVERY releases the startup owner", at.bernhardberger.tvhplayer.core.ApplianceLaunchState.Idle,
            launchRequests.state.value)
        compose.settleFrames(4)
        compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
        compose.onNodeWithText("Connecting", useUnmergedTree = true).assertDoesNotExist()
    }

    private fun pendingLiveGrace(initial: SessionObservation) {
        app(initial, awaitRows = false, holdLive = true, autoplay = true)
        settle()
        session.publish(SessionObservation.create(
            sessionState = SessionState.Unavailable(SessionFailure.TRANSPORT_UNAVAILABLE),
            channelState = initial.channelState,
        ))
        advance(1_000)
        compose.onNodeWithTag("tv-recovery-primary").assertDoesNotExist()
        assertEquals(0, binds())
        advance(15_000)
        compose.onNodeWithTag("tv-recovery-primary").assertExists()
        compose.onNodeWithTag("tv-recovery-secondary").assertDoesNotExist()
        assertEquals(0, binds())
    }

    private fun startAutoplay(
        initial: SessionObservation, persisted: ChannelId?, gate: CompletableDeferred<Unit>? = null,
    ) {
        app(initial, awaitRows = false, holdLive = true, autoplay = true,
            persistedChannel = persisted, initialReadGate = gate)
        settle()
        advance(500)
        compose.onNodeWithTag("main-startup-wordmark", useUnmergedTree = true).assertExists()
    }

    @Test fun startupKeysLeaveTheOwnerAndItsTargetUntilBack() {
        app(ready(catalog), awaitRows = false, holdLive = true, autoplay = true)
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value != null }
        val target = runtime.activeTarget.value
        val count = binds()
        val playing = player.playWhenReady
        for (key in listOf(Key.DirectionCenter, Key.Info, Key.Menu, Key.ChannelUp, Key.Two, Key.MediaPlayPause)) {
            for ((action, repeat) in listOf(0 to 0, 0 to 1, 1 to 0)) {
                assertTrue("$key is consumed by the Activity contract",
                    startupKeys.dispatch(startupKeyContract, key.nativeKeyCode, action, repeat))
            }
            assertEquals("$key keeps startup", 1, startupScreens())
            assertEquals("$key retains the target", target, runtime.activeTarget.value)
            assertEquals("$key starts no subscription", count, binds())
            assertEquals("$key does not control playback", playing, player.playWhenReady)
            compose.onNodeWithTag("playback-options-title").assertDoesNotExist()
            compose.onNodeWithTag("player-actions").assertDoesNotExist()
        }
        assertFalse(startupKeys.dispatch(startupKeyContract, android.view.KeyEvent.KEYCODE_BACK, 0))
        // Android dispatches unclaimed Back to this owner, not to an invisible player root.
        @Suppress("UNCHECKED_CAST")
        val activityRule = compose as androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, androidx.activity.ComponentActivity>
        compose.runOnIdle { activityRule.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        assertEquals(0, startupScreens())
        compose.onNodeWithTag("home-header").assertExists()
    }

    @Test fun aServerRestartWhileBrowsingRetunesTheWarmChannelOnce() {
        app(ready(catalog), holdLive = true)
        confirmRow(2, awaitWait = false)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        // A player that is not failed shows its banner: the first Back hides it, the second leaves.
        compose.pressKey(Key.Back)
        compose.pressKey(Key.Back)
        settle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("channel-row-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        session.publish(connecting(catalog))
        settle()
        session.publish(ready(catalog))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { binds() == 2 && runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        // Returning to the player adopts the retuned channel.
        compose.pressKey(Key.DirectionCenter)
        settle()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("channel-row-2")).fetchSemanticsNodes().isEmpty() }
        settle()
        assertEquals(2, binds())
    }

    @Test fun reopeningThePlayerAsTheServerReturnsStillRetunesTheWarmChannelOnce() {
        app(ready(catalog), holdLive = true)
        confirmRow(2, awaitWait = false)
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        // A player that is not failed shows its banner: the first Back hides it, the second leaves.
        compose.pressKey(Key.Back)
        compose.pressKey(Key.Back)
        settle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("channel-row-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        session.publish(connecting(catalog))
        settle()
        // The retune waits for its settings while OK opens the player: browse leaves before it is done.
        val gate = CompletableDeferred<Unit>().also { playerData.readGate = it }
        session.publish(ready(catalog))
        settle()
        assertEquals(1, binds())
        compose.pressKey(Key.DirectionCenter)
        settle()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("channel-row-2")).fetchSemanticsNodes().isEmpty() }
        playerData.readGate = null
        gate.complete(Unit)
        settle()
        compose.awaitScheduledWork(profileDispatcher) { binds() == 2 && runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertEquals(2, binds())
    }

    @Test fun twoOksInOneBurstOpenOnlyTheSecondChannel() {
        app()
        // Both confirms run before either request's coroutine pushes its player.
        val confirms = listOf(1L, 2L).map { id ->
            requireNotNull(compose.onNodeWithTag("channel-row-$id").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        }
        compose.runOnUiThread { confirms.forEach { it() } }
        settle()
        compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
        assertEquals(listOf("2 Name 2"), compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        session.publish(ready(catalog))
        settle()
        compose.awaitScheduledWork(profileDispatcher) { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2)) }
        settle()
        assertEquals(1, binds())
        // Ordinary player chrome handles the first Back; the second leaves the one player.
        compose.pressKey(Key.Back)
        settle()
        compose.pressKey(Key.Back)
        settle()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("channel-row-2") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun startupScreens() = compose.onAllNodes(hasTestTag("main-startup-root")).fetchSemanticsNodes().size

    private fun statusTexts() =
        compose.onAllNodes(hasTestTag("main-startup-status"), useUnmergedTree = true).fetchSemanticsNodes().size

    /** Both clocks: frames, and the Handler clock startup's deadlines use. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun advance(millis: Long) {
        repeat((millis / 50).toInt()) {
            profileDispatcher.scheduler.runCurrent()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            compose.mainClock.advanceTimeBy(50)
        }
        compose.waitForIdle()
    }

    /** A cold start without saved channels. */
    private fun coldApp(initial: SessionObservation) {
        app(initial, awaitRows = false)
    }

    /** Home is the landing destination; these journeys browse the channel rows. */
    private fun openChannels() {
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasTestTag("nav-channels")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("nav-channels")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun confirmRow(id: Long, awaitWait: Boolean = true, confirm: Boolean = true) {
        repeat(10) {
            val focusedRow = (1..3L).firstOrNull { row ->
                compose.onAllNodes(hasTestTag("channel-row-$row") and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            when {
                focusedRow == id -> return@repeat
                focusedRow != null && focusedRow > id -> compose.pressKey(Key.DirectionUp)
                else -> compose.pressKey(Key.DirectionDown)
            }
        }
        compose.onNodeWithTag("channel-row-$id").assertIsFocused()
        if (!confirm) return
        compose.pressKey(Key.DirectionCenter)
        settle()
        if (!awaitWait) return
        compose.onNodeWithTag(LivePlayerServerWaitTag, useUnmergedTree = true).assertExists()
        settle()
    }

    private fun binds() = session.calls.count { it == FakeSessionCall.BIND_LIVE_PLAYBACK }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun settle() {
        repeat(10) {
            profileDispatcher.scheduler.runCurrent()
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
        }
    }

    private fun connecting(channels: ChannelCatalog) = SessionObservation.create(
        sessionState = SessionState.Connecting,
        channelState = ChannelRepositoryState.Stale(channels),
    )


    private fun ready(channels: ChannelCatalog) = SessionObservation.create(
        sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
        channelState = ChannelRepositoryState.Current(channels),
        epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
        dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
    )

    /** By default saved channels before the session is ready: the warm start of D26. */
    private lateinit var navState: SaveableStateRegistry

    private fun app(
        initial: SessionObservation = connecting(catalog),
        awaitRows: Boolean = true,
        profile: ServerProfileReadResult = ServerProfileReadResult.anonymous(at.bernhardberger.tvheadend.sdk.core.ServerProfileId.generate(), "offline.invalid", 9982),
        tagData: InMemoryData? = null,
        holdLive: Boolean = false,
        autoplay: Boolean = false,
        persistedChannel: ChannelId? = null,
        initialReadGate: CompletableDeferred<Unit>? = null,
        bootstrapHandle: androidx.lifecycle.SavedStateHandle? = null,
        bootstrapReadGate: CompletableDeferred<Unit>? = null,
        earlyBootstrapEntry: ApplianceEntryDestination? = null,
        bootstrapAutoplay: Boolean = false,
        simpleMode: Boolean = false,
        simpleGuide: Boolean = false,
        simplePauseAndRewind: Boolean = false,
        simpleRecordings: Boolean = false,
        keepFullProfile: Boolean = false,
        fullProfileAutoplayChannel: ChannelId? = null,
        onRequestExit: () -> Unit = {},
        serverInUse: Boolean = true,
        serversStored: Boolean = !serverInUse,
        profileStore: FakeServerProfileStore = FakeServerProfileStore(profile),
        savedUser: Preferences = emptyPreferences(),
        reportsReady: () -> Boolean = { false },
        reportsEnded: () -> Boolean = { false },
        continueAutomatically: Boolean? = null,
        captureBackdrop: androidx.compose.ui.graphics.ImageBitmap? = null,
        beforeDisconnect: (suspend () -> Unit)? = null,
        playbackCommandGate: PlaybackCommandGate? = null,
    ) {
        session = FakeTvheadendSession(initial).apply {
            // The fake's stream otherwise fails at once, and a failed player is not a warm channel.
            if (holdLive) scriptLivePlaybackSuccess(SubscriptionOpener { channel, _, period ->
                subscriptionPeriods.add(period)
                activeSubscriptions.add(channel)
                try {
                    awaitCancellation()
                } finally {
                    activeSubscriptions.remove(channel)
                }
            })
            else scriptLivePlaybackSuccess()
            if (simpleRecordings) scriptRecordingPlaybackSuccess()
        }
        val data = InMemoryData(MutableStateFlow(savedUser)).also { playerData = it }
        val settings = PlayerSettingsStore(data)
        if (continueAutomatically != null) runBlocking { settings.setContinueAutomatically(continueAutomatically) }
        val profileSession = if (beforeDisconnect == null) session else object : TvheadendSession by session {
            override suspend fun disconnect() {
                beforeDisconnect()
                session.disconnect()
            }
        }
        val profiles = AppProfileOwner(profileSession, profileStore,
            settings, profileDispatcher, readProfileForEditing = { ServerProfileEditReadResult.Missing })
        profileOwner = profiles
        scope.launch { profiles.run() }
        // Establish the active profile before setChannelId; without it the store does not write.
        profileDispatcher.scheduler.runCurrent()
        if (keepFullProfile) {
            if (fullProfileAutoplayChannel != null) runBlocking {
                UiSettingsStore(data).setAutoStartPlayback(true)
                LastPlayedChannelStore(data).setChannelId(fullProfileAutoplayChannel)
            }
            scope.launch {
                val simple = checkNotNull(profiles.addUserProfile("Viewer"))
                profiles.setUserProfileMode(simple.id, at.bernhardberger.tvhplayer.settings.UserProfileMode.SIMPLE)
                profiles.useUserProfile(simple.id) {}
            }
            profileDispatcher.scheduler.runCurrent()
        } else if (simpleMode) {
            setFixtureMode(at.bernhardberger.tvhplayer.settings.UserProfileMode.SIMPLE)
            if (simpleGuide || simplePauseAndRewind || simpleRecordings) runBlocking {
                profiles.setSimpleSwitches(checkNotNull(profiles.userProfiles.first().active).id,
                    pauseAndRewind = simplePauseAndRewind, guide = simpleGuide, recordings = simpleRecordings)
            }
        }
        // Fault-injected tag reads have their own gate, not a separate profile.
        tagData?.state?.value = data.state.value
        val lastPlayed = LastPlayedChannelStore(data)
        if (persistedChannel != null) runBlocking { lastPlayed.setChannelId(persistedChannel) }
        data.readGate = initialReadGate
        player = ExoPlayer.Builder(context).build()
        val mediaPlayer = if (!simpleRecordings) player else object : ExoPlayer by player {
            private fun isRecording(item: androidx.media3.common.MediaItem?) =
                item?.localConfiguration?.uri?.scheme == "tvheadend-recording"
            private fun offline(source: androidx.media3.exoplayer.source.MediaSource): androidx.media3.exoplayer.source.MediaSource {
                if (!isRecording(source.mediaItem)) return source
                check(!rejectRecordingInstalls) { "Recording source install failed" }
                return offlineRecordingMediaSource(source)
            }
            // Signal the deterministic fake recording timeline, not the playback thread.
            override fun getDuration(): Long = if (isRecording(player.currentMediaItem)) 3_600_000L else player.duration
            override fun isCurrentMediaItemSeekable(): Boolean =
                isRecording(player.currentMediaItem) || player.isCurrentMediaItemSeekable
            override fun setMediaSource(source: androidx.media3.exoplayer.source.MediaSource) =
                player.setMediaSource(offline(source))
            override fun setMediaSource(source: androidx.media3.exoplayer.source.MediaSource, resetPosition: Boolean) =
                player.setMediaSource(offline(source), resetPosition)
            override fun setMediaSource(source: androidx.media3.exoplayer.source.MediaSource, startPositionMs: Long) =
                player.setMediaSource(offline(source), startPositionMs)
        }
        val coordinatorScope = playbackCommandGate?.let { CoroutineScope(scope.coroutineContext + it) } ?: scope
        val coordinator = createTvheadendPlaybackCoordinator(mediaPlayer, workDispatcher = profileDispatcher).also { it.launchIn(coordinatorScope) }
        val controlled = at.bernhardberger.tvhplayer.testutil.observePlayerListeners(object : ExoPlayer by player {
            override fun getPlaybackState(): Int =
                when {
                    reportsEnded() -> Player.STATE_ENDED
                    reportsReady() -> Player.STATE_READY
                    else -> player.playbackState
                }
        }, playerListeners)
        runtime = AppPlaybackRuntime(controlled, session, coordinator, settings, profiles, scope,
            TvheadendAudioOutputProvider(context), PlaybackAudioFocus.None,
            PlaybackRuntimePolicy.fromPlayerSettings(),
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) })
        val notices = NoticeCenter(android.os.SystemClock::elapsedRealtime) {
            NoticeContext(profiles.configurationGeneration.value, session.observation.value.currentSession?.generationIdentity)
        }
        uiData = InMemoryData(data.state)
        uiStore = UiSettingsStore(uiData).apply {
            runBlocking { setChannelsView(ChannelsView(ChannelsLayout.LIST)) }
            runBlocking { setAutoStartPlayback(bootstrapAutoplay) }
        }
        uiData.readGate = bootstrapReadGate
        val dependencies = module {
            includes(at.bernhardberger.tvhplayer.testutil.playerStatsTestModule())
            single<CoroutineScope>(qualifier = org.koin.core.qualifier.named("application")) { scope }
            single<TvheadendSession> { session }
            single { runtime }
            single { profiles }
            single { settings }
            single { ChannelTagSettingsStore(tagData ?: data) }
            // These journeys walk the list's rows.
            single { uiStore }
            viewModel {
                at.bernhardberger.tvhplayer.viewmodels.MainStartupViewModel(
                    get(), get(), bootstrapHandle ?: androidx.lifecycle.SavedStateHandle(), runtime::notePlaybackIntent)
            }
            single { lastPlayed }
            single { ChannelSelectionStore() }
            single { GuidePositionStore() }
            single { notices }
            single { ConnectionNoticeSource(session.observation, profiles.configurationGeneration, notices) }
            viewModel { AppConnectionViewModel(get(), get(), get()) }
            viewModel { ChannelsViewModel(get(), get(), get<AppProfileOwner>().liveProfile) }
            viewModel { VideoPlayerViewModel(get(), get()) }
            viewModel { SettingsStorageViewModel(session.cache, get(), ChannelAccentStore()) {} }
            viewModel { SettingsPlayerViewModel(get(), get(), get(), get(), get()) }
        }
        val server = if (serverInUse) ServerSettings(host = "offline.invalid") else ServerSettings()
        launchRequests = ApplianceLaunchRequests(onLaunchRequested = runtime::notePlaybackIntent).apply {
            requestStartup(autoplay || simpleMode)
        }
        val fixtureFreshStart = androidx.compose.runtime.mutableStateOf(true)
        // Startup timing is checked against the frame and Handler clocks.
        if (!awaitRows) compose.mainClock.autoAdvance = false
        val fixture: @Composable () -> Unit = {
            navState = requireNotNull(LocalSaveableStateRegistry.current)
            KoinIsolatedContext(koinApplication { modules(dependencies) }) {
                TVHeadendPlayerTheme {
                    val bootstrap = if (bootstrapHandle != null)
                        org.koin.androidx.compose.koinViewModel<at.bernhardberger.tvhplayer.viewmodels.MainStartupViewModel>(
                            key = "bootstrap-$bootstrapGeneration")
                        else null
                    androidx.compose.runtime.LaunchedEffect(bootstrap) {
                        if (bootstrap != null) {
                            if (!::bootstrapOwner.isInitialized) {
                                earlyBootstrapEntry?.let { bootstrap.applianceLaunchRequests.requestEntry(it, false) }
                            }
                            bootstrapOwner = bootstrap
                        }
                    }
                    val root: @Composable () -> Unit = { AppRoot(
                        registerActivityKeyContract = { registered ->
                            startupKeyContract = registered
                            { startupKeyContract = MainStartupActivityKeyContract(
                                at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyMode.Inactive) }
                        },
                        startupState = bootstrap?.state?.collectAsStateWithLifecycle()?.value
                            ?: MainStartupState.Ready(server, autoStartPlayback = autoplay || simpleMode, simpleMode = simpleMode),
                        runtimeServerSettings = server,
                        applianceLaunchRequests = bootstrap?.applianceLaunchRequests ?: launchRequests,
                        freshStart = bootstrap?.freshStart?.collectAsStateWithLifecycle()?.value
                            ?: fixtureFreshStart.value,
                        onStartupFinished = {
                            if (bootstrap != null) bootstrap.finishFreshStart()
                            else fixtureFreshStart.value = false
                        },
                        onPlayerVisibilityChanged = {},
                        onRequestExit = onRequestExit,
                        serversStored = serversStored,
                    ) }
                    if (captureBackdrop == null) root() else Box(Modifier.fillMaxSize()) {
                        // Fixture stand-in for the SurfaceView picture, which View.draw cannot draw.
                        Image(captureBackdrop, contentDescription = null, modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop)
                        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = Color.Transparent),
                            content = root)
                    }
                }
            }
        }
        fixtureContent = {
            CompositionLocalProvider(LocalBrowsePreparationContext provides EmptyCoroutineContext) {
                if (playbackCommandGate == null) fixture()
                else Box(Modifier.onKeyEvent { unconsumedKeys++; false }, content = { fixture() })
            }
        }
        compose.setContent(fixtureContent)
        if (!awaitRows) return
        openChannels()
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasTestTag("channel-row-1")).fetchSemanticsNodes().isNotEmpty()
        }
        settle()
        // These journeys exercise channel selection, not Home's initial focus or rail traversal.
        compose.onNodeWithTag("channel-row-1")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitUntil(10_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        if (compose.onAllNodes(hasTestTag("nav-channels") and isFocused()).fetchSemanticsNodes().isNotEmpty()) {
            compose.pressKey(Key.DirectionRight)
        }
    }
    private val playerListeners = mutableListOf<androidx.media3.common.Player.Listener>()

    private class InMemoryData(val state: MutableStateFlow<Preferences> = MutableStateFlow(emptyPreferences())) :
        DataStore<Preferences> {
        /** Holds every read that starts while set, as a slow store would. */
        var readGate: CompletableDeferred<Unit>? = null
        var readArrived: CompletableDeferred<Unit>? = null
        /** Existing observers lag, but a fresh snapshot read still sees the committed value. */
        var updateGate: CompletableDeferred<Unit>? = null
        var failNextRead = false
        override val data: Flow<Preferences> get() = flow {
            readGate?.let {
                readArrived?.complete(Unit)
                it.await()
            }
            if (failNextRead) {
                failNextRead = false
                throw IOException("Settings read failed")
            }
            var first = true
            state.collect { preferences ->
                if (!first) updateGate?.await()
                first = false
                emit(preferences)
            }
        }
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences) =
            transform(state.value).also { state.value = it }
    }
}
