package at.bernhardberger.tvhplayer.ui.screens

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.awaitScheduledWork
import at.bernhardberger.tvhplayer.testutil.setContentWithArtworkSampling
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.NoticeContext
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.testutil.CaptureOutput
import org.koin.compose.KoinApplication
import org.koin.dsl.module

import android.app.Application
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import at.bernhardberger.tvhplayer.ui.PseudoLocaleEvidence
import org.junit.experimental.categories.Category
import at.bernhardberger.tvheadend.sdk.core.ArtworkId
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionInRoot
import at.bernhardberger.tvhplayer.ui.player.PlayerMotion
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModelStore
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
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
import at.bernhardberger.tvheadend.sdk.core.DvrRecordingFile
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgCoverage
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.RecordingProgressCapability
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeSessionCall
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.AppArtworkSource
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.images.DetailsArtColors
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.PlaybackAudioFocus
import at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.GuidePositionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.AppDestination
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.TvScreenPadding
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.ui.components.LocalBrowsePreparationContext
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.resolveChannelScopeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule

/**
 * Comparable, offline production-composable evidence, not replacement screen mocks.
 * Native focus is reached by D-pad. Captures prove static composition only, not video,
 * overscan, focus feel or remote-repeat behavior on a physical TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowseCohesionEvidenceTest {
    @get:Rule val images = ImageLoaderRule()
    @get:Rule val compose = createComposeRule()
    private val preparation = StandardTestDispatcher()

    @Test @Config(qualifiers = "en-w960dp-h540dp-land-xhdpi")
    fun offlineChannelsAndNoticeKeepContentAndFocus() {
        val online = observation()
        val catalog = (online.channelState as ChannelRepositoryState.Current).catalog
        val groups = listOf("Favourites", "Entertainment", "News", "Documentaries", "Sport", "Kids", "Movies")
            .mapIndexed { index, name -> ChannelTag.create(ChannelTagId(index + 1L), name = name,
                channelIds = catalog.channels.map { it.id }) }
        val offline = SessionObservation.create(sessionState = SessionState.Connecting,
            channelState = ChannelRepositoryState.Stale(ChannelCatalog.create(catalog.channels, groups)),
            epgState = online.epgState)
        val connected = SessionObservation.create(sessionState = online.sessionState,
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(catalog.channels, groups)),
            epgState = online.epgState)
        var disconnected by mutableStateOf(false)
        var showNotice by mutableStateOf(false)
        compose.setContentWithArtworkSampling {
            CompositionLocalProvider(
                LocalBrowsePreparationContext provides preparation,
                LocalDensity provides Density(2f, 1f),
            ) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    val displayed = if (disconnected) offline else connected
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        SideRail(currentRoute = AppDestination.CHANNELS,
                            connectionDegraded = disconnected, onRootBack = {}, onNavigate = {}) { padding, drawerActive ->
                            ChannelsScreenContent(view = ChannelsView(ChannelsLayout.LIST), contentPadding = padding, initialFocusEnabled = !drawerActive,
                                onRecordKey = { null },
                                channelScopeState = resolveChannelScopeState(displayed.channelState, null),
                                observation = displayed, tagNotice = false, selectedId = { null },
                                playingChannelId = null, connectionUiState = if (disconnected) ConnectionUiState.Connecting else ConnectionUiState.Ready,
                                onSelectChannel = {}, onSelectTag = {}, onDismissTagNotice = {},
                                onRetryConnection = {}, onOpenConnectionSettings = {}, onPlay = { _, _ -> })
                        }
                        if (showNotice) {
                            val notice = at.bernhardberger.tvhplayer.ui.notifications.NoticeFormatter(context()).format(
                                at.bernhardberger.tvhplayer.notices.Notice.Connection(
                                    at.bernhardberger.tvhplayer.notices.ConnectionNoticeKind.LOST, true))
                            at.bernhardberger.tvhplayer.ui.notifications.AppNoticePresentation(notice.headline)
                        }
                    }
                }
            }
        }
        // Channels enters its first row; the group sits behind the header button.
        awaitFocus(hasTestTag("channel-row-1"))
        awaitFocus(hasTestTag("channel-row-1"))
        val connectedBounds = compose.onNodeWithTag("channel-row-1").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { disconnected = true }
        compose.onNodeWithTag("channel-row-1").assertIsFocused()
        assertEquals(connectedBounds, compose.onNodeWithTag("channel-row-1").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("connection-problem-badge", useUnmergedTree = true).assertIsDisplayed()
        fun save(name: String) {
            val bitmap = draw(false)
            assertEquals(1920, bitmap.width)
            assertEquals(1080, bitmap.height)
            CaptureOutput.writePng(File("build/outputs/u15-offline", "$name.png"), bitmap)
            bitmap.recycle()
        }
        val rowBounds = compose.onNodeWithTag("channel-row-1").fetchSemanticsNode().boundsInRoot
        save("channels-offline-collapsed-rail")
        compose.runOnIdle { showNotice = true }
        compose.onNodeWithTag("app-notice").assertIsDisplayed()
        compose.onNodeWithTag("channel-row-1").assertIsFocused()
        assertEquals(rowBounds, compose.onNodeWithTag("channel-row-1").fetchSemanticsNode().boundsInRoot)
        save("notice-connection-lost")
    }

    private val models = ViewModelStore()
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var view: View
    private lateinit var back: androidx.activity.OnBackPressedDispatcher
    private lateinit var session: FakeTvheadendSession
    private lateinit var originalZone: TimeZone
    private lateinit var originalLocale: Locale
    private var fixtureEpochMillis = 0L
    private var initialSdkCalls = 0
    private var playbackRequests = 0
    private var navigationRequests = 0

    @Before
    fun prepare() {
        originalZone = TimeZone.getDefault()
        originalLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        fixtureEpochMillis = System.currentTimeMillis()
        images.install(FixtureArt.imageLoader(context(), mapOf(
            ArtworkId(1) to FixtureArt.picon("ridge-earth"),
            ArtworkId(2) to FixtureArt.picon("harbor-sport"),
            ArtworkId(4) to FixtureArt.picon("kite-kids"),
            ArtworkId(5) to FixtureArt.picon("lantern-hour"),
            ArtworkId(101) to FixtureArt.art("ridge-light"),
            ArtworkId(102) to FixtureArt.art("harbor-kickoff"),
            ArtworkId(103) to FixtureArt.art("still-tide-watch"),
        )).newBuilder().coroutineContext(Dispatchers.Main.immediate).build())
    }

    @After
    fun release() {
        models.clear()
        runtimeScope.cancel()
        if (::player.isInitialized) player.release()
        TimeZone.setDefault(originalZone)
        Locale.setDefault(originalLocale)
    }

    @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_AR_XB)
    fun pseudoArXbRecordings() = pseudoRecordings()

    @Category(VisualCapture::class) @Test @Config(qualifiers = PseudoLocaleEvidence.QUALIFIERS_EN_XA)
    fun pseudoEnXaRecordings() = pseudoRecordings()

    private fun pseudoRecordings() = browseRecordingsFolder(
        "Ein außergewöhnlich langer Sendername für Dokumentationen und Naturfilme aus dem hohen Norden",
    )

    private fun browseRecordingsFolder(channelName: String? = null) {
        showRecordings(1f, firstChannelName = channelName)
        val captureJourney = channelName == null || CaptureOutput.enabled
        val folder = hasTestTag("recordings-folder-Documentaries")
        if (captureJourney)
            capture("recordings-root", 1f, "Archive root; Documentaries folder", folder)
        else awaitFocus(folder)
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithTag("recording-list-entry-1").assertIsFocused().assertIsDisplayed()
        compose.onNodeWithTag("recording-metadata-pane", useUnmergedTree = true).assertIsDisplayed()
        if (captureJourney)
            capture("recordings-folder", 1f, "Archive inside Documentaries; first recording", hasTestTag("recording-list-entry-1"))
        if (channelName != null) {
            val layouts = mutableListOf<TextLayoutResult>()
            val name = compose.onNode(
                hasText(channelName) and hasAnyAncestor(hasTestTag("recording-metadata-eyebrow")),
                useUnmergedTree = true,
            )
            name.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue("The channel name ellipsizes to leave room for its date", layout.isLineEllipsized(0))
            val unclipped = name.getUnclippedBoundsInRoot() // The matched fixtures use mdpi.
            val first = layout.getBoundingBox(0).translate(unclipped.left.value, unclipped.top.value)
            val visible = name.fetchSemanticsNode().boundsInRoot
            assertTrue("The pinned eyebrow clips the first glyph: $first vs $visible",
                first.width > 0f && first.left >= visible.left - .5f && first.right <= visible.right + .5f &&
                    first.top >= visible.top - .5f && first.bottom <= visible.bottom + .5f)
        }
    }

    @Test
    fun channelsPopulatedAndMissingEpgDoNotTune() {
        showChannels(1f)
        // Channels enters its first row; the group sits behind the header button.
        awaitFocus(hasTestTag("channel-row-1"))
        capture("channels-current", 1f, "Channels current programme; first row", hasTestTag("channel-row-1"))
        compose.onNodeWithTag("channels-headline-channel")
            .assertTextContains("Ridge Earth HD", substring = true)
        compose.pressKey(Key.DirectionDown)
        compose.pressKey(Key.DirectionDown)
        awaitFocus(hasTestTag("channel-row-3"))
        compose.onNode(
            hasText("No program information") and hasAnyAncestor(hasTestTag("channel-row-3")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        capture("channels-missing-epg", 1f, "Channels third row with no EPG", hasTestTag("channel-row-3"))
    }

    @Test
    fun channelsLargeTextKeepsLongRowFocusedWithoutTuning() {
        showChannels(1.3f)
        // Channels enters its first row; the group sits behind the header button.
        awaitFocus(hasTestTag("channel-row-1"))
        compose.pressKey(Key.DirectionDown)
        capture("channels-long-font1.3", 1.3f, "Channels long channel and programme text", hasTestTag("channel-row-2"))
    }

    @Test
    fun guideCurrentProgrammeOpensDetailsWithoutPlaybackOrMutation() {
        showGuide(1f)
        compose.pressKey(Key.DirectionDown)
        capture("guide-current", 1f, "Guide first channel current programme", hasText(CURRENT_TITLE))
        // The picture fills the space above the grid and reaches only a little past the headline.
        val art = compose.onNodeWithTag("channels-immersive-art", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val headline = compose.onNodeWithTag("guide-headline", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(0f, art.top.value, .5f)
        assertEquals(116f, (art.bottom - headline.bottom).value, .5f)
        assertEquals(16f / 9f, (art.right - art.left) / (art.bottom - art.top), .01f)
        // The headline sits below the buttons, lowered less than half a row so the bottom row shows it is cut.
        val header = compose.onNodeWithTag("channels-header", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("headline=$headline header=$header", (headline.top - header.bottom).value in 0f..30f)
        assertEquals(header.left.value, headline.left.value, .5f)
        val timing = compose.onNodeWithTag("guide-headline-metadata", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(headline.bottom.value, timing.bottom.value, .5f)
        compose.pressKey(Key.DirectionCenter)
        compose.onNodeWithText("Watch").assertIsDisplayed()
        capture("guide-details", 1f, "Guide current programme details; first action", hasText("Watch"), fullscreenDetails = true)
        compose.onNodeWithText("Close").assertDoesNotExist()
    }

    @Test fun guideDetailsCrossfadeKeepsTheBrowseViewportStationary() {
        showGuide(1f)
        compose.pressKey(Key.DirectionDown)
        val origin = compose.onNodeWithTag("epg-programme-viewport", useUnmergedTree = true).fetchSemanticsNode().layoutInfo.coordinates
        val before = origin.positionInRoot()
        val width = origin.size.width
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        var arrived = false
        repeat((PlayerMotion.MediumMs + 96) / 16) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertEquals(before, origin.positionInRoot())
            assertEquals(width, origin.size.width)
            // The page may arrive a frame after the click; from then on it is the only page and never slides.
            val pages = compose.onAllNodes(hasTestTag("programme-details-page")).fetchSemanticsNodes()
            if (arrived || pages.isNotEmpty()) {
                arrived = true
                assertEquals(1, pages.size)
                assertEquals(0f, pages.single().layoutInfo.coordinates.positionInRoot().x, .1f)
            }
        }
        assertTrue(arrived)
        val page = compose.onNodeWithTag("programme-details-page").fetchSemanticsNode().layoutInfo.coordinates
        compose.runOnIdle { back.onBackPressed() }
        repeat((PlayerMotion.MediumMs + 96) / 16) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertEquals(before, origin.positionInRoot())
            assertEquals(width, origin.size.width)
            if (page.isAttached) assertEquals(0f, page.positionInRoot().x, .1f)
        }
        compose.mainClock.autoAdvance = true
        awaitFocus(hasText(CURRENT_TITLE))
    }

    @Test
    fun guideLargeTextKeepsCurrentLongProgrammeFocused() {
        showGuide(1.3f)
        compose.pressKey(Key.DirectionDown)
        awaitFocus(hasText(CURRENT_TITLE))
        compose.pressKey(Key.DirectionDown)
        capture("guide-long-font1.3", 1.3f, "Guide second channel current long programme", hasText(LONG_TITLE))
    }

    @Test
    fun recordingsRootAndFolderBrowsingDoNotPlayOrMutate() = browseRecordingsFolder()

    @Test
    fun recordingsLargeTextDetailsOfferResumeWithoutDispatch() {
        showRecordings(1.3f)
        awaitFocus(hasTestTag("recordings-folder-Documentaries"))
        compose.pressKey(Key.DirectionCenter)
        awaitFocus(hasTestTag("recording-list-entry-1"))
        compose.pressKey(Key.Menu)
        compose.onNodeWithText("Details").requestFocus().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("programme-details-page").assertIsDisplayed()
        compose.onNodeWithText("Resume").assertIsDisplayed()
        compose.onNodeWithTag("details-resume").assertIsFocused()
        compose.onNodeWithTag("details-start_over").assertIsDisplayed()
    }

    @Test
    fun recordingsEmptyLibraryParksFocusOnTheBrowseTab() {
        showRecordings(1f, empty = true)
        // Library preparation runs off-main; a composed frame alone is not readiness.
        awaitFocus(hasTestTag("recordings-mode-archive"))
        compose.onNodeWithText("No recordings are available").assertIsDisplayed()
        capture("recordings-empty", 1f, "Empty recording library; Browse tab", hasTestTag("recordings-mode-archive"))
    }

    private fun showChannels(scale: Float) {
        val observation = observation()
        session = FakeTvheadendSession(observation)
        sampleArtColours(observation)
        shell(AppDestination.CHANNELS, scale) { padding, drawerActive ->
            var selected by remember { mutableStateOf<ChannelId?>(null) }
            var activeTag by remember { mutableStateOf<ChannelTagId?>(null) }
            ChannelsScreenContent(
                onRecordKey = { null },
                view = ChannelsView(ChannelsLayout.LIST),
                contentPadding = padding,
                initialFocusEnabled = !drawerActive,
                channelScopeState = resolveChannelScopeState(observation.channelState, activeTag),
                observation = observation,
                tagNotice = false,
                selectedId = { selected },
                playingChannelId = null,
                connectionUiState = ConnectionUiState.Ready,
                onSelectChannel = { selected = it },
                onSelectTag = { activeTag = it },
                onDismissTagNotice = {},
                onRetryConnection = { error("Unexpected connection retry") },
                onOpenConnectionSettings = { error("Unexpected connection settings") },
                onPlay = { _, _ -> playbackRequests++ },
            )
        }
    }

    /** Completes the Channels palette on virtual time before the backdrop asks for it. */
    private fun sampleArtColours(observation: SessionObservation) = runTest(preparation) {
        val current = checkNotNull(observation.currentSession)
        val arts = listOf(ArtworkId(101), ArtworkId(102)).map { AppArtworkSource(current, it) }
        arts.forEach { DetailsArtColors.sample(context(), it, coroutineContext) }
        arts.forEach { assertNotNull("fixture art has a colour", DetailsArtColors.stored(it)) }
    }

    private fun showGuide(scale: Float) {
        session = FakeTvheadendSession(observation())
        val settings = PlayerSettingsStore(preferences())
        val profiles = AppProfileOwner(
            session, FakeServerProfileStore(), settings, Dispatchers.IO,
            readProfileForEditing = { ServerProfileEditReadResult.Missing },
        )
        val model = ChannelsViewModel(session, ChannelTagSettingsStore(preferences()), profiles.liveProfile)
        models.put("channels", model)
        player = ExoPlayer.Builder(context()).build()
        val runtime = AppPlaybackRuntime(
            player, session, createTvheadendPlaybackCoordinator(player), settings, profiles,
            runtimeScope, TvheadendAudioOutputProvider(context()), PlaybackAudioFocus.None,
            PlaybackRuntimePolicy.fromPlayerSettings(),
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) },
        )
        val selection = ChannelSelectionStore()
        val position = GuidePositionStore()
        val lastPlayed = LastPlayedChannelStore(context())
        val notices = NoticeCenter(android.os.SystemClock::elapsedRealtime) {
            NoticeContext(profiles.configurationGeneration.value, session.observation.value.currentSession?.generationIdentity)
        }
        val noticeModule = module {
            single { notices }
            single { at.bernhardberger.tvhplayer.settings.UiSettingsStore(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()) }
            single { profiles }
            single<at.bernhardberger.tvheadend.sdk.core.TvheadendSession> { session }
        }
        shell(AppDestination.GUIDE, scale) { padding, drawerActive ->
            KoinApplication(application = { modules(noticeModule) }) {
            EpgGridScreen(
                contentPadding = padding,
                initialFocusEnabled = !drawerActive,
                channelViewModel = model,
                session = session,
                selection = selection,
                playerSession = runtime,
                guidePositionStore = position,
                lastPlayedStore = lastPlayed,
                onPlay = { _, _ -> playbackRequests++ },
                onPlayRecording = { playbackRequests++ },
            )
            }
        }
        awaitFocus(hasTestTag("guide-date-button"))
        compose.runOnIdle { initialSdkCalls = session.calls.size }
    }

    private fun showRecordings(scale: Float, empty: Boolean = false, firstChannelName: String? = null) {
        val observation = observation(emptyRecordings = empty, firstChannelName = firstChannelName)
        session = FakeTvheadendSession(observation)
        val actions = DvrMutationActions(session.dvrRepository)
        val notices = NoticeCenter(android.os.SystemClock::elapsedRealtime) {
            NoticeContext(0L, session.observation.value.currentSession?.generationIdentity)
        }
        shell(AppDestination.RECORDINGS, scale) { padding, drawerActive ->
            RecordingsScreenContent(view = at.bernhardberger.tvhplayer.core.DvrArchiveView(at.bernhardberger.tvhplayer.core.DvrArchiveGrouping.FOLDERS), 
                observation = observation,
                contentPadding = padding,
                initialFocusEnabled = !drawerActive,
                backEnabled = !drawerActive,
                dvrMutationActions = actions,
                notices = notices,
                onRetry = { error("Unexpected recording retry") },
                onPlayRecording = { _, _ -> playbackRequests++ },
            )
        }
    }

    private fun shell(
        destination: AppDestination,
        scale: Float,
        content: @Composable (PaddingValues, Boolean) -> Unit,
    ) {
        compose.setContentWithArtworkSampling {
            CompositionLocalProvider(
                LocalBrowsePreparationContext provides preparation,
                LocalDensity provides Density(1f, scale),
            ) {
                TVHeadendPlayerTheme {
                    view = LocalView.current
                    back = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                    // Deliberate no-video backdrop shared by all three destinations.
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        SideRail(
                            currentRoute = destination,
                            onRootBack = { navigationRequests++ },
                            onNavigate = { navigationRequests++ },
                            content = content,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun observation(emptyRecordings: Boolean = false, firstChannelName: String? = null): SessionObservation {
        val names = listOf(
            "Ridge Earth HD", "Harbor Sport International from Around the World HD", "Northline News",
            "Kite Kids", "Lantern Hour", "River Court", "Little Orbit", "Harbor Lights",
        )
        val channels = names.mapIndexed { index, name ->
            Channel.create(
                id = ChannelId(index + 1L), name = name, number = index + 1L,
                icon = ChannelIcon.ImageCache(ArtworkId(index + 1)).takeIf { index != 2 },
                tagIds = listOf(ChannelTagId(if (index < 3) 1 else 2)),
            )
        }
        val tags = listOf(
            ChannelTag.create(ChannelTagId(1), name = "Favourites", channelIds = channels.take(3).map { it.id }),
            ChannelTag.create(ChannelTagId(2), name = "Entertainment", channelIds = channels.drop(3).map { it.id }),
        )
        val now = fixtureEpochMillis / 1000
        val events = channels.filterNot { it.id == ChannelId(3) }.flatMap { channel ->
            (0..4).map { offset ->
                EpgEvent.create(
                    id = EventId(channel.id.value * 100 + offset), channelId = channel.id,
                    start = Instant.fromEpochSeconds(now - 20 * 60 + offset * 3600),
                    stop = Instant.fromEpochSeconds(now + 40 * 60 + offset * 3600),
                    title = when {
                        offset > 0 -> "${channel.name}: Next Programme $offset"
                        channel.id == ChannelId(1) -> CURRENT_TITLE
                        channel.id == ChannelId(2) -> LONG_TITLE
                        else -> "An Evening on ${channel.name}"
                    },
                    summary = DESCRIPTION,
                    image = if (channel.id == ChannelId(1)) ArtworkId(101) else if (channel.id == ChannelId(2)) ArtworkId(102) else null,
                    genre = "Documentary",
                    nextEventId = if (offset < 4) EventId(channel.id.value * 100 + offset + 1) else null,
                )
            }
        }
        return SessionObservation.create(
            sessionState = SessionState.Ready(
                ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED),
            ),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels, tags)),
            epgState = EpgRepositoryState.Current(
                EpgSnapshot.create(
                    events = events,
                    coverages = channels.map {
                        EpgCoverage.create(
                            channelId = it.id,
                            coveredFrom = Instant.fromEpochSeconds(now - 86400),
                            coveredTo = Instant.fromEpochSeconds(now + 7 * 86400),
                        )
                    },
                ),
            ),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(if (emptyRecordings) emptyList() else recordings(now, firstChannelName))),
            recordingProgressCapability = RecordingProgressCapability.SUPPORTED,
        )
    }

    private fun recordings(now: Long, firstChannelName: String?): List<DvrEntry> = listOf(
        "Documentaries/storm-coast.ts" to "Tide Watch: The Remarkable Journey Along the Storm Coast in Deep Winter",
        "Documentaries/blue-planet.ts" to CURRENT_TITLE,
        "Documentaries/mountain-paths.ts" to "Mountain Paths: The Last Alpine Villages",
        "News/evening-report.ts" to "Evening Report",
        "News/week-in-review.ts" to "The Week in Review",
        "Sport/cup-final.ts" to "The Cup Final",
        "weekend-concert.ts" to "The Weekend Concert",
    ).mapIndexed { index, (path, title) ->
        DvrEntry.create(
            id = DvrEntryId(index + 1L), title = title,
            start = Instant.fromEpochSeconds(now - (index + 1) * 86400L),
            stop = Instant.fromEpochSeconds(now - (index + 1) * 86400L + 90 * 60),
            state = DvrEntryState.COMPLETED,
            folder = path.split('/').filter(String::isNotEmpty).dropLast(1),
            files = listOf(DvrRecordingFile.create(fileId = null, start = null, stop = null, sizeBytes = 2_400_000_000L)),
            playPosition = if (index == 0) 3723.seconds else null,
            channelName = when (index) { 0 -> firstChannelName ?: "Tide Watch"; 1, 2 -> "Ridge Earth HD"; 5 -> "Harbor Sport"; else -> "Northline News" },
            image = when (index) { 0 -> ArtworkId(103); 1 -> ArtworkId(101); 5 -> ArtworkId(102); else -> null },
            subtitle = if (index == 0) "Six weeks with the coastguard as the winter storms arrive" else null,
            description = DESCRIPTION,
        )
    }

    private fun preferences() = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    private fun context(): Application = ApplicationProvider.getApplicationContext()

    private fun awaitFocus(target: SemanticsMatcher) {
        compose.awaitScheduledWork(preparation) {
            compose.onAllNodes(target and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(target and isFocused()).assertIsFocused().assertIsDisplayed()
    }

    private fun capture(
        name: String,
        scale: Float,
        scenario: String,
        focus: SemanticsMatcher,
        dialog: Boolean = false,
        fullscreenDetails: Boolean = false,
    ) {
        awaitFocus(focus)
        compose.runOnIdle {
            assertEquals("Browsing/details must not dispatch playback", 0, playbackRequests)
            assertEquals("Browsing/details must not navigate away", 0, navigationRequests)
            assertEquals("Browsing/details must not issue SDK commands", initialSdkCalls, session.calls.size)
            assertFalse("Guide runtime must not tune", FakeSessionCall.BIND_LIVE_PLAYBACK in session.calls)
            if (::player.isInitialized) {
                assertEquals(null, player.currentMediaItem)
                assertFalse(player.playWhenReady)
            }
        }
        if (fullscreenDetails) compose.onNodeWithTag("global-drawer-surface").assertDoesNotExist()
        else {
            val rail = compose.onNodeWithTag("global-drawer-surface").fetchSemanticsNode().boundsInRoot
            assertEquals("Production closed push rail", 80f, rail.width, 0.01f)
        }
        // The Channels backdrop follows focus after a pause and a fade.
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        val bitmap = draw(dialog)
        assertEquals(960, bitmap.width)
        assertEquals(540, bitmap.height)
        // Preparation and image work have been driven explicitly; a second draw must be stable.
        compose.waitForIdle()
        val settled = draw(dialog)
        assertTrue("$name captured mid-animation", bitmap.sameAs(settled))
        settled.recycle()
        val directory = File("build/outputs/browse-cohesion/implemented")
        CaptureOutput.writePng(File(directory, "$name.png"), bitmap)
        PseudoLocaleEvidence.mirror("browse", name, bitmap, view, scale, "mdpi 1.0", focus.description,
            "$scenario; production SideRail + screen content; fake SDK fixtures, English fake programme titles")
        CaptureOutput.writeText(File(directory, "$name.txt")) {
            """
            baseRevision=f3180df
            captureSource=ux/browse-cohesion implementation worktree
            canvas=960x540 dp; pixels=960x540; density=1.0 (mdpi)
            locale=en-US; resourceQualifier=en; fontScale=$scale; timezone=UTC
            shell=TVHeadendPlayerTheme + SideRail; closedPushRail=${if (fullscreenDetails) "hidden for details" else "80dp"}; no extra insets
            shellContentPadding=start ${TvScreenPadding.calculateLeftPadding(LayoutDirection.Ltr)}, end ${TvScreenPadding.calculateRightPadding(LayoutDirection.Ltr)}, top ${TvScreenPadding.calculateTopPadding()}, bottom ${TvScreenPadding.calculateBottomPadding()}
            scenario=$scenario
            assertedNativeFocus=${focus.description}; D-pad input, no painted focus override
            background=synthetic opaque MaterialTheme.colorScheme.background; no video or playback surface
            artwork=deliberately absent in SDK fixtures; no remote images
            clockBasis=relative-to-run fixtures; screens sample System.currentTimeMillis; not fixed wall-clock
            fixtureEpochMillis=$fixtureEpochMillis; fixtureUtc=${java.time.Instant.ofEpochMilli(fixtureEpochMillis)}
            captureEpochMillis=${System.currentTimeMillis()}
            rendering=Robolectric SDK34 native View.draw(Bitmap); dialogDecorComposited=$dialog; no platform window compositor
            sdkCallsBeforeBrowse=$initialSdkCalls; sdkCallsAtCapture=${session.calls.size}; playbackRequests=$playbackRequests; navigationRequests=$navigationRequests
            sdkCallKindsAtCapture=${session.calls}
            evidenceLimit=static production composition only; not physical-TV focus feel, motion, overscan, remote repeat or SurfaceView proof
            """.trimIndent() + "\n"
        }
        bitmap.recycle()
    }

    private fun draw(dialog: Boolean): Bitmap {
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            view.draw(canvas)
            if (dialog) {
                val decor = checkNotNull(ShadowDialog.getLatestDialog()?.window?.decorView)
                assertEquals(view.width, decor.width)
                assertEquals(view.height, decor.height)
                decor.draw(canvas)
            }
        }
        return bitmap
    }

    private companion object {
        const val CURRENT_TITLE = "Ridge Light"
        const val LONG_TITLE = "Harbor Kickoff: The Remarkable Journey to the Final Across the Northern Coast"
        const val DESCRIPTION = "Follow a small team of naturalists through remote landscapes as they explore " +
            "the changing seasons, meet the people who call these places home and discover the wildlife " +
            "that survives at the edge of the world. This extended programme includes journeys by sea, " +
            "mountain and frozen river, with stories from local communities and the science behind the spectacle."
    }
}
