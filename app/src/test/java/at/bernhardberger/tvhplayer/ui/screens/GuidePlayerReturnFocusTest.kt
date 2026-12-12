package at.bernhardberger.tvhplayer.ui.screens

import at.bernhardberger.tvhplayer.testutil.holdBack

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.setContentWithBrowsePreparation
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier

import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.NoticeContext

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyPress
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModelStore
import androidx.media3.exoplayer.ExoPlayer
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgCoverage
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionCall
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore
import at.bernhardberger.tvhplayer.settings.GuideProgramSelection
import at.bernhardberger.tvhplayer.settings.GuideView
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.GuidePosition
import at.bernhardberger.tvhplayer.stores.GuidePositionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.testutil.assertLooksAsWhenRefocused
import at.bernhardberger.tvhplayer.testutil.leaveTouchModeBeforeComposing
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone
import kotlin.time.Instant

/**
 * Back from the live player re-enters the guide on the programme airing now on the
 * playing channel, not the pre-playback (possibly historical) browse position.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
class GuidePlayerReturnFocusTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val models = ViewModelStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var zone: TimeZone
    private val hour = System.currentTimeMillis() / 3_600_000 * 3600
    private lateinit var back: OnBackPressedDispatcher
    private lateinit var view: View
    private var playRequests = 0
    private var requestedChannel: ChannelId? = null
    private lateinit var settingsApplication: org.koin.core.KoinApplication

    @Test fun heldBackSurvivesPastWindowReplacementBeforeReturningToNow() {
        // An out-of-scope playing channel restores the saved past-window position.
        guide(PlayerReturnFocus(ChannelId(99), ChannelId(1)))
        focused("Channel 1 hour -2")
        compose.pressKey(Key.DirectionLeft)
        compose.pressKey(Key.DirectionLeft)
        focused("Channel 1 hour -4")
        compose.pressKey(Key.DirectionRight)
        focused("Channel 1 hour -3")
        compose.onRoot().performKeyPress(KeyEvent(android.view.KeyEvent(0, 0,
            android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_BACK, 0)))
        // Moving to the next cached programme replaces the prepared window while Back is held.
        compose.pressKey(Key.DirectionRight)
        focused("Channel 1 hour -2")
        compose.onRoot().performKeyPress(KeyEvent(android.view.KeyEvent(0, 0,
            android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_BACK, 0)))
        focused("Channel 1 hour 0")
    }

    @Test fun backFromFutureWaitsForItsOwnUncanceledReleaseBeforeReturningToNow() {
        guide(PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        repeat(3) { compose.pressKey(Key.DirectionRight) }
        focused("Channel 1 hour 3")
        fun backKey(down: Boolean, repeat: Int = 0, flags: Int = 0) {
            compose.onRoot().performKeyPress(KeyEvent(android.view.KeyEvent(0, 0,
                if (down) android.view.KeyEvent.ACTION_DOWN else android.view.KeyEvent.ACTION_UP,
                android.view.KeyEvent.KEYCODE_BACK, repeat, 0, 0, 0, flags)))
        }
        backKey(false)
        focused("Channel 1 hour 3")
        backKey(true)
        backKey(false, flags = android.view.KeyEvent.FLAG_CANCELED)
        focused("Channel 1 hour 3")
        holdBack(::backKey) { focused("Channel 1 hour 3") }
        focused("Channel 1 hour 0")
        backKey(false)
        focused("Channel 1 hour 0")
        backKey(true)
        focused("Channel 1 hour 0")
        backKey(false)
        // This standalone Guide has no rail requester, so its existing fallback is the header.
        compose.onNodeWithTag("guide-date-button").assertIsFocused()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun programmeCellLooksFocusedWhenAWindowJumpComposesIt() {
        compose.leaveTouchModeBeforeComposing()
        val programme = event(2, 3)
        guide(PlayerReturnFocus(ChannelId(2), ChannelId(2), programme.id, programme.start.epochSeconds))
        focused("Channel 2 hour 3")
        assertCellLooksAsWhenRefocused("Channel 2 hour 3", Key.DirectionUp, Key.DirectionDown)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun programmeCellLooksFocusedWhenStartingAtNow() {
        compose.leaveTouchModeBeforeComposing()
        guide(PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        focused("Channel 1 hour 0")
        assertCellLooksAsWhenRefocused("Channel 1 hour 0", Key.DirectionDown, Key.DirectionUp)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun programmeCellLooksFocusedWhenStepsRightComposeIt() {
        compose.leaveTouchModeBeforeComposing()
        guide(PlayerReturnFocus(ChannelId(1), ChannelId(1)))
        focused("Channel 1 hour 0")
        // Only the last arrival is compared: leaving and returning on the way would move the window.
        repeat(3) { compose.pressKey(Key.DirectionRight) }
        focused("Channel 1 hour 3")
        assertCellLooksAsWhenRefocused("Channel 1 hour 3", Key.DirectionDown, Key.DirectionUp)
    }

    private fun assertCellLooksAsWhenRefocused(title: String, away: Key, back: Key) = compose.onNodeWithText(title)
        .assertLooksAsWhenRefocused(title, { compose.pressKey(away) }, { compose.pressKey(back) })

    @Test fun genreEntryStartsAtNowAndFocusesFirstMatchingChannel() {
        guide(PlayerReturnFocus(ChannelId(1), ChannelId(1)),
            programSelection = GuideProgramSelection.START_WATCHING,
            genreRequest = at.bernhardberger.tvhplayer.core.ProgrammeCategory.SPORT)
        focused("Channel 2 hour 0")
        compose.runOnIdle { assertEquals(0, playRequests) }
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, playRequests)
        assertEquals(ChannelId(2), requestedChannel)
        compose.onNodeWithTag("programme-details-page").assertDoesNotExist()
    }

    @Test fun genreEntryWithoutPlayerReturnWinsOverUnsettledPreferredChannelCoverage() {
        val acquisition = StandardTestDispatcher()
        val session = guide(null, genreRequest = at.bernhardberger.tvhplayer.core.ProgrammeCategory.SPORT,
            settledCoverage = false, coverageContext = acquisition)
        focused("Channel 2 hour 0")
        assertEquals(0, session.calls.count { it == FakeSessionCall.EPG_ACQUIRE_COVERAGE_BATCH })
        acquisition.scheduler.runCurrent()
        compose.waitForIdle()
        assertTrue(session.calls.any { it == FakeSessionCall.EPG_ACQUIRE_COVERAGE_BATCH })
        focused("Channel 2 hour 0")
        compose.runOnIdle { assertEquals(0, playRequests) }
    }

    @Test fun genreEntryMovesToTheEarliestUpcomingMatchOutsideTheNowWindow() {
        guide(null, genreRequest = at.bernhardberger.tvhplayer.core.ProgrammeCategory.SPORT, upcomingSport = true)
        focused("Channel 2 hour 3")
        compose.runOnIdle { assertEquals(0, playRequests) }
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun contextMenuHoldReleaseBackMenuAndWatchRunningProgramme() {
        guide(PlayerReturnFocus(ChannelId(1), ChannelId(1)), programSelection = GuideProgramSelection.START_WATCHING)
        focused("Channel 1 hour 0")
        val row = compose.onNodeWithText("Channel 1 hour 0")
        fun event(action: Int, repeat: Int = 0) = KeyEvent(android.view.KeyEvent(0, 0, action, android.view.KeyEvent.KEYCODE_DPAD_CENTER, repeat))
        row.performKeyPress(event(android.view.KeyEvent.ACTION_DOWN))
        row.performKeyPress(event(android.view.KeyEvent.ACTION_DOWN, 1))
        compose.onNodeWithText("Watch").assertIsFocused()
        compose.onRoot().performKeyPress(event(android.view.KeyEvent.ACTION_UP))
        compose.onNodeWithText("Watch").assertIsFocused()
        assertEquals(0, playRequests)
        val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        compose.runOnIdle { view.draw(Canvas(bitmap)) }
        CaptureOutput.writePng(File("build/outputs/u15-context", "guide.png"), bitmap)
        bitmap.recycle()
        compose.runOnIdle { back.onBackPressed() }
        compose.onNodeWithTag("browse-context-menu").assertDoesNotExist()
        focused("Channel 1 hour 0")
        compose.pressKey(Key.Menu)
        compose.onNodeWithText("Watch").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, playRequests)
    }

    @Before fun before() {
        zone = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        settingsApplication = org.koin.dsl.koinApplication { modules(org.koin.dsl.module {
            single { at.bernhardberger.tvhplayer.settings.UiSettingsStore(preferences()) }
        }) }
    }
    @After fun after() { models.clear(); scope.cancel(); if (::player.isInitialized) player.release(); TimeZone.setDefault(zone); settingsApplication.close() }

    @Test fun timeshiftedEntryReturnsToNowOnChangedPlayingChannel() {
        // Entered from a past programme on channel 1, then zapped to channel 2.
        guide(PlayerReturnFocus(playingChannelId = ChannelId(2), originChannelId = ChannelId(1)))
        focused("Channel 2 hour 0")
    }

    @Test fun programmeRequestFromChannelsLandsOnFutureProgramme() {
        val programme = event(2, 3)
        guide(PlayerReturnFocus(ChannelId(2), ChannelId(2), programme.id, programme.start.epochSeconds),
            programSelection = GuideProgramSelection.START_WATCHING)
        focused("Channel 2 hour 3")
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithTag("programme-details-page").assertExists()
        assertEquals(0, playRequests)
    }

    @Test fun missingProgrammeRequestFallsBackToChannelAtNow() {
        guide(PlayerReturnFocus(ChannelId(2), ChannelId(2), EventId(999), hour + 3 * 3600))
        focused("Channel 2 hour 0")
    }

    @Test fun historicalContextMenuCanWatchTheChannelWithoutRequiringALiveEvent() {
        guide(PlayerReturnFocus(ChannelId(99), ChannelId(1)))
        focused("Channel 1 hour -2")
        compose.pressKey(Key.Menu)
        compose.onNodeWithText("Watch channel").assertIsFocused()
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, playRequests)
    }

    @Test fun timeshiftedEntryOnSameChannelReturnsToNowNotHistoricalProgramme() {
        guide(PlayerReturnFocus(playingChannelId = ChannelId(1), originChannelId = ChannelId(1)))
        focused("Channel 1 hour 0")
    }

    @Test fun playingChannelWithoutEpgUsesNearestNowProgramme() {
        // Guide focus is programme-only; the existing entry search takes the nearest row.
        guide(PlayerReturnFocus(playingChannelId = ChannelId(3), originChannelId = ChannelId(1)))
        focused("Channel 2 hour 0")
    }

    @Test fun secondReturnOnRetainedCompositionIsPositionedAgain() {
        guide(PlayerReturnFocus(playingChannelId = ChannelId(1), originChannelId = ChannelId(1)))
        focused("Channel 1 hour 0")
        compose.pressKey(Key.DirectionDown)
        focused("Channel 2 hour 0")
        // Player on top, then Back again: an equal but distinct return request.
        compose.runOnIdle { focusEnabled = false; playerReturn = null }
        compose.waitForIdle()
        compose.runOnIdle {
            focusEnabled = true
            playerReturn = PlayerReturnFocus(playingChannelId = ChannelId(1), originChannelId = ChannelId(1))
        }
        focused("Channel 1 hour 0")
    }

    @Test fun returnWaitsForChannelsThatArriveAfterComposition() {
        val session = guide(
            PlayerReturnFocus(playingChannelId = ChannelId(2), originChannelId = ChannelId(1)),
            channelsLoaded = false,
        )
        compose.runOnIdle { session.publish(observation(loaded = true)) }
        focused("Channel 2 hour 0")
    }

    @Test fun playingChannelOutsideScopeKeepsBrowsePosition() {
        guide(PlayerReturnFocus(playingChannelId = ChannelId(99), originChannelId = ChannelId(1)),
            programSelection = GuideProgramSelection.START_WATCHING)
        focused("Channel 1 hour -2")
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithTag("programme-details-page").assertExists()
        assertEquals(0, playRequests)
    }

    @Test fun offlineGuideOkOpensDetailsWhoseWatchPlaysTheChannel() {
        guide(PlayerReturnFocus(playingChannelId = ChannelId(1), originChannelId = ChannelId(1)), offline = true)
        focused("Channel 1 hour 0")
        compose.pressKey(Key.DirectionCenter)
        compose.waitUntil(10_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("details-watch") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.pressKey(Key.DirectionCenter)
        assertEquals(1, playRequests)
    }

    private fun focused(title: String) {
        runCatching { compose.mainClock.advanceTimeUntil(timeoutMillis = 1_000) { compose.onAllNodes(hasText(title) and isFocused()).fetchSemanticsNodes().isNotEmpty() } }
            .onFailure {
                val f = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString() }
                val t = compose.onAllNodes(androidx.compose.ui.test.hasText("Channel", substring = true)).fetchSemanticsNodes().map { it.config.toString().take(80) }
                throw AssertionError("focused=$f texts=$t")
            }
        compose.onNodeWithText(title).assertIsDisplayed()
    }

    private fun preferences() = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences) =
            transform(data.value).also { data.value = it }
    }

    private var playerReturn by mutableStateOf<PlayerReturnFocus?>(null)
    private var focusEnabled by mutableStateOf(true)

    private fun event(channel: Long, offset: Int) = EpgEvent.create(EventId(channel * 100 + offset + 10),
        channelId = ChannelId(channel), title = "Channel $channel hour $offset",
        contentGenre = at.bernhardberger.tvheadend.sdk.core.ContentGenre.fromContentType(if (channel == 2L) 0x40 else 0x20),
        start = Instant.fromEpochSeconds(hour + offset * 3600), stop = Instant.fromEpochSeconds(hour + (offset + 1) * 3600))

    private fun observation(loaded: Boolean, offline: Boolean = false, settledCoverage: Boolean = true, upcomingSport: Boolean = false): SessionObservation {
        val channels = if (loaded) (1..3L).map { Channel.create(ChannelId(it), name = "Name $it", number = it) } else emptyList()
        // Channel 3 has no EPG.
        val withEpg = listOf(1L, 2L)
        val catalog = ChannelCatalog.create(channels)
        val epg = EpgSnapshot.create(
                events = withEpg.flatMap { channel -> (0..3).map { offset ->
                    if (upcomingSport && channel == 2L && offset < 3) EpgEvent.create(
                        EventId(channel * 100 + offset + 10), ChannelId(channel),
                        Instant.fromEpochSeconds(hour + offset * 3600), Instant.fromEpochSeconds(hour + (offset + 1) * 3600),
                        title = "Channel $channel hour $offset", contentGenre = at.bernhardberger.tvheadend.sdk.core.ContentGenre.fromContentType(0x20))
                    else event(channel, offset)
                } },
                historicalEvents = withEpg.flatMap { channel -> (-4..-1).map { event(channel, it) } },
                coverages = if (!settledCoverage) emptyList() else channels.map {
                    EpgCoverage.create(channelId = it.id, coveredFrom = Instant.fromEpochSeconds(hour),
                        coveredTo = Instant.fromEpochSeconds(hour + 7 * 86400))
                },
            )
        // Offline: saved metadata before the session is ready.
        return SessionObservation.create(
            sessionState = if (offline) SessionState.Connecting
                else SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = if (offline) ChannelRepositoryState.Stale(catalog) else ChannelRepositoryState.Current(catalog),
            epgState = if (offline) EpgRepositoryState.Stale(epg) else EpgRepositoryState.Current(epg),
            dvrState = if (offline) DvrRepositoryState.Stale(DvrSnapshot.create()) else DvrRepositoryState.Current(DvrSnapshot.create()),
        )
    }

    private fun guide(request: PlayerReturnFocus?, channelsLoaded: Boolean = true, offline: Boolean = false,
        programSelection: GuideProgramSelection = GuideProgramSelection.SHOW_DETAILS,
        genreRequest: at.bernhardberger.tvhplayer.core.ProgrammeCategory? = null,
        settledCoverage: Boolean = true, upcomingSport: Boolean = false,
        coverageContext: CoroutineDispatcher = Dispatchers.Default): FakeTvheadendSession {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val session = FakeTvheadendSession(observation(channelsLoaded, offline, settledCoverage, upcomingSport))
        val settings = PlayerSettingsStore(preferences())
        val profiles = AppProfileOwner(session, FakeServerProfileStore(), settings, Dispatchers.IO,
            readProfileForEditing = { ServerProfileEditReadResult.Missing })
        settingsApplication.modules(module { single { profiles } })
        val model = ChannelsViewModel(session, ChannelTagSettingsStore(preferences()), profiles.liveProfile)
        models.put("channels", model)
        // Usually warm (shared scope already loaded); a reconnect can compose it empty.
        compose.waitUntil(10_000) {
            model.scope.value.settingsLoaded && model.scope.value.scope.visibleChannels.size == if (channelsLoaded) 3 else 0
        }
        player = ExoPlayer.Builder(context).build()
        val runtime = AppPlaybackRuntime(player, session, createTvheadendPlaybackCoordinator(player), settings, profiles, scope,
            at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider(context),
            at.bernhardberger.tvhplayer.playback.PlaybackAudioFocus.None,
            at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy.fromPlayerSettings(),
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) })
        // The guide position saved when the historical programme on channel 1 was opened.
        val position = GuidePositionStore().apply {
            save(GuidePosition(ChannelId(1), event(1, -2).id, hour - 2 * 3600, hour - 2 * 3600, 0))
        }
        playerReturn = request
        val notices = NoticeCenter(android.os.SystemClock::elapsedRealtime) {
            NoticeContext(profiles.configurationGeneration.value, session.observation.value.currentSession?.generationIdentity)
        }
        compose.setContentWithBrowsePreparation {
            CompositionLocalProvider(LocalGuideCoverageAcquisitionContext provides coverageContext) {
            org.koin.compose.KoinIsolatedContext(settingsApplication) {
            TVHeadendPlayerTheme {
                back = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                view = LocalView.current
                Box(Modifier.fillMaxSize().background(androidx.tv.material3.MaterialTheme.colorScheme.background)) {
                EpgGridScreen(
                    initialFocusEnabled = focusEnabled,
                    // Grid focus only: the headline would repeat the focused title.
                    view = GuideView(headline = false),
                    programSelection = programSelection,
                    channelViewModel = model, session = session, playerSession = runtime,
                    selection = ChannelSelectionStore(), guidePositionStore = position,
                    lastPlayedStore = LastPlayedChannelStore(context),
                    playerReturn = playerReturn, onPlay = { id, _ -> requestedChannel = id; playRequests++ },
                    genre = genreRequest ?: at.bernhardberger.tvhplayer.core.ProgrammeCategory.ALL,
                    genreEntryRequest = genreRequest,
                    notices = notices,
                )
                }
            }
        }
        }
        }
        compose.waitForIdle()
        return session
    }
}
