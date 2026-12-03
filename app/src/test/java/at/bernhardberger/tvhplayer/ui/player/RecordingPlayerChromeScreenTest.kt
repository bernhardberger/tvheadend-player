@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.testing.FakePlaybackApi::class)

package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.di.PlayerStatsLevel

import androidx.compose.ui.test.requestFocus
import at.bernhardberger.tvhplayer.testutil.focusedTags
import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.settleFrames
import at.bernhardberger.tvhplayer.testutil.tagExists
import at.bernhardberger.tvhplayer.testutil.holdBack
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import at.bernhardberger.tvhplayer.settings.AudioChoice
import at.bernhardberger.tvhplayer.settings.AudioTrackChoice
import at.bernhardberger.tvhplayer.settings.UserItemChoiceStore

import androidx.datastore.preferences.core.edit
import at.bernhardberger.tvhplayer.settings.setTestUser
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import at.bernhardberger.tvhplayer.playback.RecordingSkipAction
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import at.bernhardberger.tvhplayer.core.RecordingEndKind
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.core.RecordingMark
import at.bernhardberger.tvhplayer.core.RecordingMarkKind
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridGutter
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.common.titleRes
import at.bernhardberger.tvhplayer.core.AppErrorCondition
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.util.concurrent.CountDownLatch
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrCutpoint
import at.bernhardberger.tvheadend.sdk.core.DvrCutpointAction
import at.bernhardberger.tvheadend.sdk.core.DvrCutpointsResult
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestResultFactory
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.notices.NoticeContext
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.PlaybackAudioFocus
import at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy
import at.bernhardberger.tvhplayer.playback.PlaybackTrace
import at.bernhardberger.tvhplayer.playback.currentRecordingPlaybackSelection
import at.bernhardberger.tvhplayer.settings.AspectRatioMode
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingTarget
import at.bernhardberger.tvhplayer.ui.components.LocalRecordingPlaybackSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The production recording screen's chrome follows live's key model: a passive Banner on entry,
 * Center pausing under the Banner, Left/Right stepping inside it and Up/Down opening the controls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
class RecordingPlayerChromeScreenTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var rootView: View
    private lateinit var focusManager: FocusManager
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private lateinit var runtime: AppPlaybackRuntime
    private val trackChoiceData = InMemoryPreferencesDataStore()
    private val trackChoiceProfile = ServerProfileId.generate()
    private val statsStore = at.bernhardberger.tvhplayer.di.PlayerStatsStore()
    private var playerVisible by androidx.compose.runtime.mutableStateOf(true)
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }
    private val playerListeners = mutableListOf<Player.Listener>()
    private val formatListeners = mutableListOf<androidx.media3.exoplayer.analytics.AnalyticsListener>()
    /** The player reports READY and playing, as once the recording's first frame is out. */
    private var forcedReady = false
    private var forcedTracks: Tracks? = null
    private var forcedVideoFormat: Format? = null
    private var forcedAudioFormat: Format? = null
    private var positionMs = 600_000L
    private val loadGate = CountDownLatch(1)

    @After fun after() {
        loadGate.countDown()
        scope.cancel()
        if (::player.isInitialized) player.release()
    }

    @OptIn(TvheadendTestingApi::class)
    @Test fun refusedRecordingShowsUnavailableInsteadOfInterrupted() {
        screen(refusedEntry = DvrEntry.create(
            id = DvrEntryId(7), state = DvrEntryState.RECORDING, title = "Zeit im Bild",
            files = listOf(TvheadendTestResultFactory.recordingFile(fileId = 1, serverPath = "/rec/programme.mkv")),
        ))
        assertTrue(runtime.state.value is AppPlaybackState.Failed)
        assertEquals(null, runtime.activeTarget.value)
        compose.onNodeWithTag("tv-recovery-title")
            .assertTextEquals(context.getString(AppErrorCondition.RECORDING_UNAVAILABLE.titleRes()))
        assertFalse("loading must not cover a terminal failure", loadingShown())
        assertFalse("startup ring must not cover a terminal failure", exists("player-busy-indicator"))
    }

    @Test fun streamBadgesRequireTheRetainedRecordingSessionToBeCurrent() {
        val video = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setHeight(1080).build()
        val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2)
            .setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build()
        forcedVideoFormat = video
        forcedAudioFormat = audio
        forcedTracks = Tracks(listOf(
            Tracks.Group(TrackGroup(video), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
            Tracks.Group(TrackGroup(audio), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))))
        val server = screen()
        playingWithoutFrame()
        compose.runOnIdle {
            val event = androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime(
                0, player.currentTimeline, 0, null, 0, player.currentTimeline, 0, null, 0, 0)
            formatListeners.toList().forEach {
                it.onVideoInputFormatChanged(event, video, null)
                it.onAudioInputFormatChanged(event, audio, null)
            }
        }
        assertTrue(description("player-info-bar").contains("1080 lines"))
        compose.runOnIdle {
            server.replaceGeneration(SessionObservation.create(
                sessionState = server.observation.value.sessionState,
                channelState = server.observation.value.channelState,
                dvrState = server.observation.value.dvrState,
            ))
        }
        settle()
        assertTrue("the installed recording retains its programme facts", exists("player-info-bar"))
        assertFalse("old formats cannot appear under this recording's retained title", exists("player-stream-badges"))
    }

    @Test fun loadingStaysUntilTheFirstFrameAndDoesNotReturnForBuffering() {
        positionMs = 1_000
        val server = screen(settleEntry = false, leadIn = true)
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertTrue("startup uses the loading ring after admission", startingRingShown())
        assertFalse("resolved startup has no loading text or scrim", loadingShown())
        playingWithoutFrame()
        assertTrue("READY alone is not a presented frame", startingRingShown())
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true))))
        settle()
        assertFalse(runtime.videoPresentation.value.visible)
        assertFalse("audio-only presentation dismisses loading without a video frame", startingRingShown())
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        publishTracks(Tracks.EMPTY)
        assertTrue(runtime.state.value is AppPlaybackState.Playing)
        assertFalse("without audio-only evidence or a video frame, the offer leaves", exists("recording-skip-prompt"))
        assertFalse("the starting status stays dismissed", startingRingShown())
        compose.runOnIdle {
            forcedReady = false
            playerListeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_BUFFERING) }
        }
        compose.mainClock.advanceTimeBy(1_200)
        compose.waitForIdle()
        assertFalse("ordinary buffering must not bring startup loading back", startingRingShown())
        compose.onNodeWithTag("player-busy-indicator").assertContentDescriptionEquals(context.getString(R.string.player_buffering))
        val previousEpoch = runtime.videoPresentation.value.epoch
        val reinstall = scope.async {
            runtime.playRecording(requireNotNull(currentRecordingPlaybackSelection(server.observation.value, DvrEntryId(7))),
                RecordingPlaybackStart.START_OVER)
        }
        settle()
        compose.waitUntil(10_000) { reinstall.isCompleted }
        assertTrue("the same recording was reinstalled", reinstall.isCompleted)
        assertTrue(runtime.videoPresentation.value.epoch > previousEpoch)
        assertTrue("a new install needs its own presentation before hiding loading", startingRingShown())
    }

    @Test fun loadingRingKeepsControlsUsableUntilFirstFrame() {
        screen()
        val resumeCaption = context.getString(R.string.main_startup_message_resuming_playback)
        assertTrue(startingRingShown())
        assertFalse(loadingShown())
        assertFalse("a fresh start is not a wake continuation", texts(resumeCaption))
        key(Key.DirectionDown)
        assertTrue(exists("player-actions"))
        compose.onNodeWithTag("player-pause").assertIsFocused()
        assertTrue("startup ring remains over usable controls", startingRingShown())
        assertFalse("controls have no loading text or scrim", loadingShown())
        key(Key.Back)
        assertFalse(exists("player-actions"))
        assertTrue("startup ring stays until presentation", startingRingShown())
        playingWithoutFrame()
        presentFirstFrame()
        settle()
        assertFalse("the first video frame dismisses loading", exists("player-busy-indicator"))

        val previousEpoch = runtime.videoPresentation.value.epoch
        compose.runOnIdle {
            forcedReady = false
            runtime.onAppBackgrounded()
        }
        TestPlayerRunHelper.advance(player).untilPendingCommandsAreFullyHandled()
        compose.runOnIdle {
            assertEquals(null, player.currentMediaItem)
            runtime.onAppForegrounded()
        }
        TestPlayerRunHelper.advance(player).untilPendingCommandsAreFullyHandled()
        compose.settleFrames(2)
        assertTrue("wake reinstalls the recording", runtime.videoPresentation.value.epoch != previousEpoch)
        assertFalse("a fast wake must not flash the caption", texts(resumeCaption))
        compose.mainClock.advanceTimeBy(800)
        compose.onAllNodes(hasText(resumeCaption), useUnmergedTree = true)[0].assertIsDisplayed()
        assertFalse("wake draws only one busy status", exists("player-busy-indicator"))
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-pause").assertIsFocused()
        playingWithoutFrame()
        assertTrue("READY alone does not dismiss wake feedback", texts(resumeCaption))
        presentFirstFrame()
        compose.settleFrames(2)
        assertFalse("first picture dismisses wake feedback", texts(resumeCaption))

        assertTrue(exists("player-actions"))
        compose.runOnIdle {
            forcedReady = false
            playerListeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_BUFFERING) }
        }
        compose.mainClock.advanceTimeBy(1_200)
        compose.waitForIdle()
        assertTrue("buffering feedback stays visible over open controls after presentation", exists("player-busy-indicator"))
        assertFalse("ordinary buffering does not bring the wake caption back", texts(resumeCaption))
    }

    @Test fun loadingYieldsToPauseAndBackStillLeavesBeforeTheFirstFrame() {
        var closed = false
        screen(onClose = { closed = true })
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertTrue(startingRingShown())
        key(Key.DirectionCenter)
        assertFalse(player.playWhenReady)
        assertFalse("paused startup does not show loading", exists("player-busy-indicator"))
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        assertTrue("resuming startup restores loading", startingRingShown())
        key(Key.Back)
        assertFalse("first Back only hides the Banner", closed)
        assertFalse(exists("player-banner"))
        key(Key.Back)
        assertTrue("the passive overlay does not intercept Back", closed)
    }

    private fun loadingShown() = texts(context.getString(R.string.recording_loading))

    private fun startingRingShown() = exists("player-busy-indicator") &&
        description("player-busy-indicator") == context.getString(R.string.recording_loading)

    @Test fun rejectedRecordingReasonExpiresWhenTheServerSessionChanges() {
        val session = screen(refusedEntry = DvrEntry.create(
            id = DvrEntryId(7), state = DvrEntryState.RECORDING, title = "Zeit im Bild",
        ))
        compose.onNodeWithTag("tv-recovery-title")
            .assertTextEquals(context.getString(AppErrorCondition.RECORDING_FILE_MISSING.titleRes()))
        compose.runOnIdle {
            session.replaceGeneration(SessionObservation.create(
                sessionState = session.observation.value.sessionState,
                dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
            ))
        }
        settle()
        compose.onNodeWithTag("tv-recovery-title")
            .assertTextEquals(context.getString(AppErrorCondition.RECORDING_UNAVAILABLE.titleRes()))
    }

    @Test fun recordsRecentPlaybackOnlyAfterTheRecordingPlays() {
        val store = LastPlayedChannelStore(trackChoiceData)
        screen(connectedProfile = trackChoiceProfile)
        val installingPair = checkNotNull(runBlocking { store.currentUserConnection() })
        val selection = checkNotNull(runtime.recordingSelection.value)
        assertEquals(installingPair, runtime.recordingTargetUserConnection(selection))
        assertEquals(emptyList<DvrEntryId>(), runBlocking { store.recentRecordingIds.first() })
        playing()
        settle()
        assertEquals(listOf(DvrEntryId(7)), runBlocking { store.recentRecordingIds.first() })
        // Buffering or a pause must not push the same viewing session a second time.
        runBlocking { store.pushRecentRecordingId(DvrEntryId(8)) }
        key(Key.DirectionCenter)
        key(Key.DirectionCenter)
        settle()
        assertEquals(listOf(DvrEntryId(8), DvrEntryId(7)), runBlocking { store.recentRecordingIds.first() })

        compose.runOnIdle { playerVisible = false }
        settle()
        // A still-installed recording must not be written to a newly selected pair.
        runBlocking { trackChoiceData.edit { it.setTestUser(ServerProfileId.generate()) } }
        compose.runOnIdle {
            playerVisible = true
            player.play()
        }
        playing()
        settle()
        assertEquals(emptyList<DvrEntryId>(), runBlocking { store.recentRecordingIds.first() })
    }

    @Test fun entersWithAPassiveBannerAndDownLandsOnPause() {
        statsStore.setLevel(PlayerStatsLevel.DEBUG)
        screen()
        assertTrue("Banner on entry", exists("player-banner"))
        val underBanner = statsWidth()
        assertFalse("no actions in the Banner", exists("player-actions"))
        assertEquals("nothing in the Banner is focusable", 0,
            compose.onAllNodes(hasAnyAncestor(hasTestTag("player-banner")) and isFocusable()).fetchSemanticsNodes().size)
        val playWhenReady = player.playWhenReady
        key(Key.DirectionDown)
        assertFalse("the controls replace the Banner", exists("player-banner"))
        assertEquals(listOf("player-pause"), focused())
        assertEquals("Down is consumed: the pause was not toggled", playWhenReady, player.playWhenReady)
        assertFalse("recordings have no Record", exists("player-record"))
        assertFalse("recordings have no Go live", exists("player-go-live"))
        assertTrue(exists("player-stop") && exists("player-settings") && exists(PlayerTopIdentityTag))
        assertTrue("the action row exposes Info", exists("player-info"))
        assertEquals("the controls draw the same stream path card as the Banner", underBanner, statsWidth())
        key(Key.Back)
        assertFalse(exists("player-actions") || exists("player-banner"))
        assertTrue("without the lower chrome the debug card is wider", statsWidth() > underBanner)
        assertEquals("the level itself stays", PlayerStatsLevel.DEBUG, statsStore.level.value)
    }

    @Test fun backHidesTheBannerAndASecondBackCloses() {
        var closed = false
        screen(onClose = { closed = true })
        key(Key.Back)
        assertFalse(exists("player-banner"))
        assertFalse("Back hid the Banner only", closed)
        key(Key.Back)
        assertTrue(closed)
    }

    @Test fun backWhileTheRecordingLoadsClosesThePlayerAtOnce() {
        var closed = false
        screen(onClose = { closed = true }, listed = false, settleEntry = false)
        assertTrue("unresolved admission shows loading even without playback intent", loadingShown())
        assertFalse("unresolved admission uses the overlay, not the startup ring", exists("player-busy-indicator"))
        assertFalse("no chrome is drawn while the recording loads", exists("player-banner"))
        assertFalse(exists("player-state"))
        assertFalse(exists("player-end-clock"))
        assertFalse(exists("player-hidden-slot"))
        key(Key.DirectionCenter)
        assertFalse(exists("player-state"))
        assertFalse(exists("player-hidden-slot"))
        key(Key.Back)
        assertTrue("one Back leaves; there is no invisible Banner to hide first", closed)
    }

    @Test fun mediaScrubPreviewsWithoutSeekingAndBackCancelsWhileCenterCommitsAndResumes() {
        screen()
        playing()
        key(Key.DirectionCenter)
        assertFalse(player.playWhenReady)
        val origin = positionMs
        key(Key.MediaFastForward)
        compose.settleFrames(6)
        assertEquals("scrubbing leaves playback untouched", origin, positionMs)
        assertFalse(player.playWhenReady)
        assertTrue(exists("recording-seek-preview"))
        assertTrue(description("recording-seek-preview").contains(context.getString(R.string.player_scrub_forward, 2)))
        assertFalse(exists("player-actions"))
        key(Key.MediaFastForward)
        assertTrue(description("recording-seek-preview").contains(context.getString(R.string.player_scrub_forward, 4)))
        key(Key.Back)
        assertEquals(origin, positionMs)
        assertFalse(player.playWhenReady)
        key(Key.MediaRewind)
        compose.settleFrames(3, frameMillis = 16)
        key(Key.DirectionCenter)
        assertTrue("OK commits behind the original position", positionMs < origin)
        assertTrue("committing a scrub resumes", player.playWhenReady)
        for (commit in listOf(Key.MediaPlay, Key.MediaPause, Key.MediaPlayPause)) {
            key(Key.DirectionCenter)
            assertFalse(player.playWhenReady)
            val before = positionMs
            key(Key.MediaRewind)
            key(commit)
            assertTrue(positionMs < before)
            assertTrue("every media play key commits and resumes", player.playWhenReady)
        }
    }

    @Test fun holdingAMediaSeekKeySwitchesToAcceleratingStepsAndReleaseDoesNotStartAnotherScrub() {
        screen()
        playing()
        key(Key.MediaFastForward)
        val origin = positionMs
        compose.runOnUiThread {
            rootView.dispatchKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
            rootView.dispatchKeyEvent(AndroidKeyEvent(0, 0, AndroidKeyEvent.ACTION_DOWN,
                AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD, 12))
        }
        compose.settleFrames(1)
        assertFalse(description("recording-seek-preview").contains(context.getString(R.string.player_scrub_forward, 2)))
        compose.runOnUiThread {
            rootView.dispatchKeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        }
        compose.settleFrames(6)
        assertTrue("the held repeat debounces a forward step", positionMs > origin)
        val committed = positionMs
        compose.settleFrames(6)
        assertEquals("release never restarts automatic motion", committed, positionMs)
    }

    @Test fun scrubReversesAtFirstSpeedStepsWithDpadAndCommitsAtBothEdges() {
        screen()
        playing()
        key(Key.MediaFastForward)
        key(Key.MediaFastForward)
        key(Key.MediaRewind)
        assertTrue(description("recording-seek-preview").contains(context.getString(R.string.player_scrub_backward, 2)))
        val origin = positionMs
        key(Key.DirectionLeft)
        compose.settleFrames(12)
        assertTrue("Left continues from the scrub target and debounces", positionMs < origin)
        assertFalse("automatic preview stops when D-pad takes over", exists("recording-seek-preview"))
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-seekbar").requestFocus()
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        compose.onNodeWithTag("player-seekbar").assertIsFocused()
        val target = compose.onNodeWithTag("player-seekbar").fetchSemanticsNode()
            .config[SemanticsProperties.ProgressBarRangeInfo].current * 3_600_000L
        compose.pressKey(Key.DirectionLeft, settleFrames = 2, frameMillis = 16)
        compose.settleFrames(12)
        assertEquals("focused seekbar takes over with a symmetric thirty-second step",
            target.toDouble() - 30_000.0, positionMs.toDouble(), 5.0)
        key(Key.Back)
        key(Key.Back)
        positionMs = 1_050L
        settle()
        key(Key.MediaRewind)
        assertEquals("the beginning commits at the first second", 1_000L, positionMs)
        assertTrue(player.playWhenReady)
        key(Key.Back)
        positionMs = 3_599_950L
        settle()
        key(Key.MediaFastForward)
        assertEquals("the end commits at the end", 3_600_000L, positionMs)
        assertTrue(player.playWhenReady)
    }

    @Test fun steppingAgainAccumulatesTheOffsetFromWhereSteppingStartedAndNamesTheTarget() {
        screen()
        playing()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue("the step previews in the Banner", exists("player-banner"))
        assertFalse(exists("player-actions"))
        assertFalse("no focusable seekbar in the Banner", exists("player-seekbar"))
        assertEquals("10 seconds back, target 0:09:50. Total 1:00:00.",
            spokenStep("recording-seek-preview"))
        repeat(8) { settle() }
        assertFalse("the entry Banner timed out", exists("player-banner"))
        positionMs = 600_000L
        settle()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue(texts("+0:30"))
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue("the label reads the offset from the start", texts("+1:00"))
        assertEquals("0:11:00", compose.onNodeWithTag("timeshift-preview-target-position", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { it.text })
        assertTrue(spokenStep("recording-seek-preview").startsWith("1 minute forward, target 0:11:00"))
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue("stepping back reduces the offset by ten seconds", texts("+0:50"))
        // Finish the previous burst before checking a new burst's announcement window.
        repeat(8) { settle() }
        positionMs = 600_000L
        settle()
        repeat(3) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            assertEquals("a held key announces nothing while it steps", "", description("recording-seek-preview"))
        }
        assertTrue("the label still follows every step", texts("+1:30"))
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("1 minute, 30 seconds forward, target 0:11:30. Total 1:00:00.", description("recording-seek-preview"))
    }

    @Test fun aStoppedScreenLeavesNoBannerBehind() {
        statsStore.setLevel(PlayerStatsLevel.STREAM_PATH)
        screen()
        playing()
        assertEquals(3_600_000L, runtime.diagnostics.value.durationMs)
        key(Key.DirectionCenter)
        val origin = positionMs
        key(Key.MediaFastForward)
        assertTrue(exists("player-banner"))
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        settle()
        assertEquals("a stopped recording screen withdraws diagnostics", null, runtime.diagnostics.value.durationMs)
        assertTrue(statsStore.level.value.enabled)
        assertFalse("the Banner does not outlive the stop", exists("player-banner"))
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        repeat(8) { settle() }
        assertEquals("a started recording screen samples again", 3_600_000L, runtime.diagnostics.value.durationMs)
        assertTrue(statsStore.level.value.enabled)
        assertFalse("no stale Banner on return", exists("player-banner"))
        assertEquals("stopping discards the scrub target", origin, positionMs)
        assertFalse("stopping a scrub preserves pause", player.playWhenReady)
        assertFalse(exists("recording-seek-preview"))
    }

    @Test fun centerPausesUnderTheBannerWhichStaysUntilResumed() {
        screen()
        playing()
        key(Key.DirectionCenter)
        assertFalse("pausing shows the Banner, not the controls", exists("player-actions"))
        assertFalse(player.playWhenReady)
        repeat(8) { settle() }
        assertTrue("paused: the Banner stays past its timeout", exists("player-banner"))
        for (mediaKey in listOf(Key.MediaPlay, Key.MediaPause, Key.MediaPlayPause)) {
            val before = player.playWhenReady
            key(mediaKey)
            assertEquals("a hidden media key toggles like OK", !before, player.playWhenReady)
            assertTrue(exists("player-banner"))
            assertFalse(exists("player-actions"))
        }
        key(Key.MediaRecord)
        assertTrue("Record is inert during recording playback", player.playWhenReady)
        key(Key.MediaPause)
        key(Key.DirectionCenter)
        assertTrue(player.playWhenReady)
        repeat(6) { settle() }
        assertFalse("resumed: the Banner hides after a full timeout", exists("player-banner"))
    }

    @Test fun backWhilePausedLeavesOnlyTheChipAtTheBottomStart() {
        screen()
        playing()
        key(Key.DirectionCenter)
        assertFalse(player.playWhenReady)
        assertEquals("the state cell shows the real state", "Paused", description("player-state"))
        assertFalse("no status slot in the info bar", exists("player-status-slot"))
        assertEquals("no header status chip", 0, compose.onAllNodes(hasAnyAncestor(hasTestTag("player-header")) and
            hasText("Paused"), useUnmergedTree = true).fetchSemanticsNodes().size)
        key(Key.Back)
        assertFalse(exists("player-banner"))
        assertFalse(exists("player-header"))
        assertFalse(exists("player-actions"))
        assertTrue("only the chip stays", exists("player-hidden-slot"))
        assertEquals("Paused", description("player-hidden-slot"))
        val chipText = compose.onNodeWithTag("player-hidden-slot-text", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString { it.text }
        assertTrue("the chip reads the remaining time: $chipText", chipText.matches(Regex("−\\d+:\\d{2}(:\\d{2})?")))
        val chip = compose.onNodeWithTag("player-hidden-slot", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("at the bottom start: $chip in $root", chip.left < root.right * 0.1f && chip.top > root.bottom * 0.75f)
    }

    @Test fun theInfoBarSaysWhenPlaybackEndsOrShowsTheRecordingTimeRange() {
        lateinit var finished: PlayerInfoBarData
        lateinit var growing: PlayerInfoBarData
        lateinit var padded: PlayerInfoBarData
        compose.setContent {
            finished = fixtureRecordingInfo(positionMs = 1_800_000, durationMs = 3_600_000, nowSec = 1_700_010_000)
            growing = fixtureRecordingInfo(growing = true, positionMs = 1_800_000, durationMs = 2_000_000, nowSec = 1_700_010_000)
            padded = fixtureRecordingInfo(growing = true, positionMs = 1_800_000, durationMs = 2_000_000, nowSec = 1_700_010_000,
                stopExtra = kotlin.time.Duration.parse("2h"))
        }
        compose.waitForIdle()
        assertEquals(context.getString(R.string.player_ends_in, formatClock(1_700_010_000 + 1_800)), finished.metadata)
        assertEquals(growing.timeRange, growing.metadata)
        assertEquals(padded.timeRange, padded.metadata)
        assertEquals(context.getString(R.string.player_recording_until, formatClock(1_700_003_600 + 7_200)),
            padded.recording?.headline)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun bannerHidesFiveSecondsAfterTheFirstFrame() {
        positionMs = 1_000
        screen(leadIn = true, title = "A very long title that needs all of the available width in the recording player ".repeat(3))
        repeat(8) { settle() }
        assertTrue("loading: the Banner stays", exists("player-banner"))
        playingWithoutFrame()
        repeat(8) { settle() }
        assertTrue("playing without a presented frame: the Banner stays", exists("player-banner"))
        assertFalse(exists("recording-skip-prompt"))
        presentFirstFrame()
        compose.settleFrames(20, frameMillis = 16)
        val offer = compose.onNodeWithTag("recording-skip-prompt")
        offer.assertIsFocused()
        val info = compose.onNodeWithTag("player-info-bar").fetchSemanticsNode().boundsInRoot
        val pill = offer.fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithTag("player-info-title", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("the long title leaves one grid gutter before the focused pill",
            with(compose.density) { TvGridGutter.toPx() }, pill.left - pill.width * .05f - title.right, 1f)
        assertEquals("the focused pill ends at the bottom of the info bar", info.bottom, pill.bottom + pill.height * .05f, 1f)
        compose.mainClock.advanceTimeBy(4_000)
        compose.waitForIdle()
        assertTrue("before 5000 ms after the first frame", exists("player-banner"))
        compose.mainClock.advanceTimeBy(1_100)
        compose.settleFrames(20, frameMillis = 16)
        assertFalse("5000 ms after the first frame the Banner hides", exists("player-banner"))
        assertFalse(exists("player-actions"))
        offer.assertIsFocused()
        assertTrue(offer.fetchSemanticsNode().boundsInRoot.top > info.top)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun theBannerMakesRoomForSkipUntilItLeavesButControlsDoNot() {
        val ad = RecordingMark(RecordingMarkKind.AD_BREAK, 900_000, 910_000)
        val start = RecordingMark(RecordingMarkKind.PROGRAM_START, 120_000, 120_000)
        var offer by mutableStateOf<RecordingMark?>(ad)
        var shown by mutableStateOf(false)
        var mode by mutableStateOf(PlayerChromeMode.BANNER)
        bannerCornerScene({ mode }, { offer != null }) { _, corner, inset, reserve ->
            offer?.let {
                val action = RecordingSkipAction(it, it.endMs)
                RecordingSkipReserve(action, onReserve = reserve)
                RecordingSkipPrompt(action, shown, {}, {}, corner,
                    bannerShown = true, bannerSkipBottomInset = inset)
            }
        }
        val narrow = bannerBounds("player-info-title")
        updateBannerScene { shown = true }
        assertEquals("room is reserved before the offer appears", narrow, bannerBounds("player-info-title"))
        updateBannerScene { offer = start }
        val wide = bannerBounds("player-info-title")
        assertTrue("the wider offer reserves more space", wide.right < narrow.right)
        val pill = bannerBounds("recording-skip-prompt")
        val gap = with(compose.density) { TvGridGutter.toPx() }
        assertTrue("the title ends before the focused offer",
            wide.right <= pill.left - pill.width * SKIP_FOCUS_OVERHANG - gap + 1)
        updateBannerScene { offer = ad }
        assertEquals("the narrower offer cannot take back room", wide, bannerBounds("player-info-title"))
        updateBannerScene { offer = null }
        assertEquals("dismissing the offer must not change the Banner text", wide, bannerBounds("player-info-title"))
        updateBannerScene { mode = PlayerChromeMode.CONTROLS }
        assertTrue(exists("player-actions"))
        assertTrue("controls use the full width", bannerBounds("player-info-title").right > wide.right)
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun thePlayNextPillProtectsItsCornerWithoutChangingBannerText() {
        var shown by mutableStateOf(false)
        var mode by mutableStateOf(PlayerChromeMode.BANNER)
        val offer = RecordingEndOffer.Recording(DvrEntry.create(DvrEntryId(123)),
            RecordingEndKind.NEXT_EPISODE, RecordingEndStart.FromBeginning)
        bannerCornerScene({ mode }, { true }) { title, corner, inset, reserve ->
            RecordingPlayNextReserve(recordingPlayNextLabel(offer), onReserve = reserve)
            RecordingPlayNextPrompt(offer, shown, title, { 25_000 },
                bannerShown = mode == PlayerChromeMode.BANNER, bannerSkipBottomInset = inset,
                onPlay = {}, modifier = corner)
        }
        val title = bannerBounds("player-info-title")
        val withoutPill = compose.onRoot().captureToImage().toPixelMap()
        updateBannerScene { shown = true }
        val node = compose.onNodeWithTag("recording-play-next-prompt")
        node.assertIsFocused()
        assertEquals("room is reserved before the offer appears", title, bannerBounds("player-info-title"))
        val withPill = compose.onRoot().captureToImage().toPixelMap()
        val titlePixelsChanged = (title.top.toInt() until title.bottom.toInt()).sumOf { y ->
            (title.left.toInt() until title.right.toInt()).count { x -> withoutPill[x, y] != withPill[x, y] }
        }
        assertEquals("showing the pill does not change Banner title pixels", 0, titlePixelsChanged)
        val liftedPill = bannerBounds("recording-play-next-prompt")
        val gap = with(compose.density) { TvGridGutter.toPx() }
        assertTrue("the Banner text leaves a gutter before the focused pill",
            title.right <= liftedPill.left - liftedPill.width * SKIP_FOCUS_OVERHANG - gap + 1)
        updateBannerScene { mode = PlayerChromeMode.HIDDEN }
        node.assertIsFocused()
        val restingPill = bannerBounds("recording-play-next-prompt")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val safeRight = root.right - with(compose.density) { TvGridHorizontalMargin.toPx() }
        val safeBottom = root.bottom - with(compose.density) { TvGridVerticalMargin.toPx() }
        assertTrue("the pill returns to the safe bottom-end corner",
            restingPill.top > liftedPill.top && restingPill.right <= safeRight + 1 &&
                restingPill.bottom <= safeBottom + 1)
        val darkened = compose.onRoot().captureToImage().toPixelMap()
        updateBannerScene { shown = false }
        val video = compose.onRoot().captureToImage().toPixelMap()
        val x = ((safeRight + root.right) / 2).toInt()
        val y = ((safeBottom + root.bottom) / 2).toInt()
        assertTrue("the corner scrim darkens the video outside the unlifted pill", darkened[x, y].red < video[x, y].red)
    }

    private fun bannerCornerScene(
        mode: () -> PlayerChromeMode,
        hasOffer: () -> Boolean,
        prompt: @Composable (String, Modifier, () -> Int, (Dp) -> Unit) -> Unit,
    ) {
        val title = "A very long title that needs all of the available width in the recording player ".repeat(3)
        compose.setContent {
            TVHeadendPlayerTheme {
                var inset by remember { mutableStateOf(0) }
                var reserve by remember { mutableStateOf(0.dp) }
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    RecordingChromeFixture(mode = mode(), info = fixtureRecordingInfo(title = title),
                        bannerSkipTextReserve = if (hasOffer()) reserve else 0.dp,
                        onBannerSkipBottomInset = { inset = it })
                    val corner = Modifier.align(Alignment.BottomEnd)
                        .padding(end = TvGridHorizontalMargin, bottom = TvGridVerticalMargin)
                    prompt(title, corner, { inset }) { reserve = it }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        updateBannerScene {}
    }

    private fun bannerBounds(tag: String) =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun updateBannerScene(change: () -> Unit) {
        compose.runOnIdle(change)
        compose.settleFrames(20, frameMillis = 16)
    }

    @Test fun backDismissesTheOfferBeforeTheBanner() {
        positionMs = 1_000
        screen(leadIn = true)
        playingWithoutFrame()
        presentFirstFrame()
        compose.settleFrames(20, frameMillis = 16)
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        compose.pressKey(Key.Back, settleFrames = 14, frameMillis = 16)
        assertFalse(exists("recording-skip-prompt"))
        assertTrue(exists("player-banner"))
        compose.pressKey(Key.Back, settleFrames = 20, frameMillis = 16)
        assertFalse(exists("player-banner"))
    }

    @Test fun openingControlsPassesOnProgramStart() = openingControlsPassesOn(RecordingMarkKind.PROGRAM_START)

    @Test fun openingControlsPassesOnAdBreakWhilePaused() = openingControlsPassesOn(RecordingMarkKind.AD_BREAK, paused = true)

    private fun openingControlsPassesOn(kind: RecordingMarkKind, paused: Boolean = false) {
        positionMs = 1_000
        screen(leadIn = kind == RecordingMarkKind.PROGRAM_START, adBreak = kind == RecordingMarkKind.AD_BREAK)
        playing()
        compose.settleFrames(20, frameMillis = 16)
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        assertEquals(kind, runtime.recordingSkipPrompt.value?.mark?.kind)
        if (paused) {
            compose.pressKey(Key.MediaPause, settleFrames = 20, frameMillis = 16)
            assertFalse(player.playWhenReady)
            assertFalse(exists("recording-skip-prompt"))
            assertEquals(kind, runtime.recordingSkipPrompt.value?.mark?.kind)
        }
        compose.pressKey(if (paused) Key.DirectionDown else Key.DirectionUp, settleFrames = 35, frameMillis = 16)
        assertEquals("opening controls passes on the pending offer", null, runtime.recordingSkipPrompt.value)
        assertTrue(exists("player-actions"))
        assertTrue(exists("recording-skip"))
        assertEquals("opening controls does not toggle playback", !paused, player.playWhenReady)
        assertEquals("opening controls does not skip", 1_000L, positionMs)
        compose.pressKey(Key.Back, settleFrames = 20, frameMillis = 16)
        assertFalse(exists("player-actions"))
        compose.pressKey(Key.DirectionCenter, settleFrames = 20, frameMillis = 16)
        assertEquals("the next OK toggles playback", paused, player.playWhenReady)
        assertFalse("the offer does not return after controls close", exists("recording-skip-prompt"))
    }

    @Test fun resumingWithOkDrainsTheOpeningKeyBeforeTheNextPress() {
        positionMs = 1_000
        val leadIn = 11.minutes + 30.seconds
        screen(leadIn = true, configuredLeadIn = 12.minutes, observedLeadIn = leadIn)
        playing()
        compose.pressKey(Key.MediaPause, settleFrames = 20, frameMillis = 16)
        assertFalse(player.playWhenReady)
        assertFalse(exists("recording-skip-prompt"))
        val surface = compose.onNodeWithContentDescription(context.getString(R.string.player_recording_surface))
        surface.assertIsFocused()
        compose.runOnIdle { focusManager.moveFocus(FocusDirection.Enter) }
        surface.assertIsFocused()
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        compose.settleFrames(20, frameMillis = 16)
        assertTrue(player.playWhenReady)
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        compose.settleFrames(2, frameMillis = 16)
        assertEquals("the opening OK must not skip", 1_000L, positionMs)
        compose.pressKey(Key.DirectionCenter, settleFrames = 20, frameMillis = 16)
        assertEquals("a fresh OK skips to the programme start in the installed file", leadIn.inWholeMilliseconds, positionMs)
        assertFalse(exists("recording-skip-prompt"))
        compose.pressKey(Key.DirectionCenter, settleFrames = 2, frameMillis = 16)
        assertFalse("the next OK pauses playback", player.playWhenReady)
    }

    @Test fun aStepQueuedAndCommittedBetweenTwoCompositionsIsAnnouncedAfresh() {
        var target by mutableStateOf(630_000L)
        var stepId by mutableStateOf(SeekStepId())
        var mode by mutableStateOf(PlayerChromeMode.BANNER_STEP)
        var settled by mutableStateOf(true)
        compose.setContent {
            TVHeadendPlayerTheme {
                RecordingChromeFixture(
                    mode = mode, positionMs = 600_000L, durationMs = 3_600_000L,
                    targetMs = target, originMs = 600_000L, stepSettled = settled, stepId = stepId,
                )
            }
        }
        compose.mainClock.autoAdvance = false
        settle()
        assertEquals("30 seconds forward, target 0:10:30. Total 1:00:00.", description("recording-seek-preview"))
        // The next step is queued and dispatched before a composition sees it pending.
        compose.runOnIdle {
            target = 690_000L
            stepId = SeekStepId()
        }
        settle()
        assertEquals("1 minute, 30 seconds forward, target 0:11:30. Total 1:00:00.", description("recording-seek-preview"))
        compose.runOnIdle {
            mode = PlayerChromeMode.CONTROLS
            target = 630_000L
            stepId = SeekStepId()
        }
        settle()
        fun seekbar() = compose.onNodeWithTag("player-seekbar").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()
        val first = seekbar()
        assertEquals("30 seconds forward, target 0:10:30. Total 1:00:00.", first)
        // The next step of the burst is queued: its own identity, not yet dispatched.
        compose.runOnIdle {
            target = 690_000L
            settled = false
            stepId = SeekStepId()
        }
        settle()
        assertEquals("the older step's words stay until the new one settles", first, seekbar())
        compose.runOnIdle { settled = true }
        settle()
        assertEquals("1 minute, 30 seconds forward, target 0:11:30. Total 1:00:00.", seekbar())
    }

    @Test fun upFromTheSeekbarStaysAtTheTopEdgeAndTheBarRowHasNoStatusSlot() {
        compose.setContent { TVHeadendPlayerTheme { RecordingChromeFixture() } }
        compose.mainClock.autoAdvance = false
        settle()
        assertEquals(listOf("player-pause"), focused())
        key(Key.DirectionUp)
        assertEquals(listOf("player-seekbar"), focused())
        key(Key.DirectionUp)
        assertEquals("the artwork is passive", listOf("player-seekbar"), focused())
        key(Key.DirectionDown)
        assertEquals("Down returns to the action row", listOf("player-pause"), focused())
        assertFalse(exists("player-go-live"))
        assertFalse(exists("player-status-slot"))
        assertFalse("the controls have no state cell", exists("player-state"))
        compose.onNodeWithTag("player-pause").assertContentDescriptionEquals("Pause")
    }

    @Test fun eitherRevealDirectionAfterABannerStepLandsOnPauseNotProgramme() {
        screen()
        playing()
        for (direction in listOf(Key.DirectionUp, Key.DirectionDown)) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            compose.onRoot().performKeyInput { withKeyDown(direction) { advanceEventTime(1_200) } }
            settle()
            assertEquals(listOf("player-pause"), focused())
            key(Key.Back)
        }
    }

    @Test fun theElapsedLabelKeepsThePlaybackPositionWhileAStepIsPending() {
        screen()
        playing()
        key(Key.DirectionDown)
        key(Key.DirectionUp)
        assertEquals(listOf("player-seekbar"), focused())
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue("the target reads out at the target", texts("0:09:30"))
        assertTrue("the elapsed label stays at the playback position", texts("0:10:00"))
        assertEquals("the end keeps the length", "1:00:00", endClock())
        assertFalse("a recording draws no remaining time", exists("player-distance"))
    }

    @Test fun infoAndOptionsReturnFocusToTheirAction() {
        screen()
        playing()
        key(Key.DirectionDown)
        for (action in listOf("player-info", "player-settings")) {
            compose.onNodeWithTag(action).performSemanticsAction(SemanticsActions.RequestFocus)
            settle()
            key(Key.DirectionCenter)
            assertFalse("$action covers the controls", focused() == listOf(action))
            key(Key.Back)
            assertEquals(listOf(action), focused())
        }
    }

    @Test fun theAudioButtonOpensItsListReturnsFocusAndHandsItToInfoWhenItGoes() {
        screen()
        playing()
        key(Key.DirectionDown)
        assertFalse(exists("player-audio"))
        publishTracks(Tracks(listOf(audioTrack("a1", "de", true), audioTrack("a2", "en", false))))
        compose.onNodeWithTag("player-audio").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        key(Key.DirectionCenter)
        assertTrue("the Audio quick list opens", exists("playback-options-track-list"))
        key(Key.Back)
        assertEquals(listOf("player-audio"), focused())
        publishTracks(Tracks(listOf(audioTrack("a1", "de", true))))
        assertFalse(exists("player-audio"))
        assertEquals("its neighbour takes focus", listOf("player-info"), focused())
    }

    @Test fun continueWatchingFromRecordingDetailsKeepsPlaybackAndRestoresInfo() =
        continueWatchingFromDetails(simple = false)

    @Test fun simpleRecordingDetailsKeepPlaybackWithoutManagement() = continueWatchingFromDetails(simple = true)

    @Test
    @org.junit.experimental.categories.Category(at.bernhardberger.tvhplayer.testutil.VisualCapture::class)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun simpleRecordingPlaybackEvidence() = continueWatchingFromDetails(simple = true, capture = true)

    private fun continueWatchingFromDetails(simple: Boolean, capture: Boolean = false) {
        var closed = false
        val recording = if (!simple) null else DvrEntry.create(
            id = DvrEntryId(7), state = DvrEntryState.COMPLETED, title = "Ridge Light",
            channelId = ChannelId(1), channelName = "Documentary",
            start = Instant.parse("2026-09-12T18:00:00Z"), stop = Instant.parse("2026-09-12T19:00:00Z"),
            description = "A journey through hidden valleys as the first light reaches the high ridges.",
            autorecRuleId = at.bernhardberger.tvheadend.sdk.core.AutorecRuleId("ridge-series"),
        )
        screen(onClose = { closed = true }, refusedEntry = recording,
            autorecRule = recording?.autorecRuleId?.let { at.bernhardberger.tvheadend.sdk.core.AutorecRule.create(it) },
            viewingPolicy = at.bernhardberger.tvhplayer.settings.ViewingPolicy(simpleMode = simple, recordings = true))
        playing()
        fun scene(name: String) {
            if (!capture) return
            val bitmap = android.graphics.Bitmap.createBitmap(rootView.width, rootView.height, android.graphics.Bitmap.Config.ARGB_8888)
            val still = at.bernhardberger.tvhplayer.testutil.FixtureArt.art("still-ridge-light")
            compose.runOnIdle {
                android.graphics.Canvas(bitmap).apply {
                    drawBitmap(still, null, android.graphics.Rect(0, 0, width, height), null)
                    rootView.draw(this)
                }
            }
            at.bernhardberger.tvhplayer.testutil.CaptureOutput.writePng(
                java.io.File("../artifacts/player-chrome/simple-recording-$name-en-font1.0.png"), bitmap)
            bitmap.recycle()
        }
        val target = runtime.activeTarget.value
        val mediaItem = player.currentMediaItem
        val position = positionMs
        assertTrue(player.playWhenReady)
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-info").performSemanticsAction(SemanticsActions.RequestFocus)
        if (simple) {
            assertFalse(exists("player-stop"))
            key(Key.MediaStop)
            assertFalse(closed)
        }
        scene("controls")
        key(Key.DirectionCenter)
        assertTrue(exists("programme-details-page"))
        assertEquals(listOf("details-continue_watching"), focused())
        if (simple) {
            compose.onNodeWithTag("details-metadata-row", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("details-synopsis", useUnmergedTree = true).assertExists()
            for (action in listOf("delete", "keep_until", "mark_watched", "mark_unwatched", "show_guide", "edit_rule")) {
                assertFalse(exists("details-$action"))
            }
        }
        scene("details")
        assertTrue("opening details leaves the recording playing", player.playWhenReady)
        key(Key.DirectionCenter)
        assertFalse(exists("programme-details-page"))
        assertEquals(listOf("player-info"), focused())
        assertFalse("Continue closes only details", closed)
        assertTrue("Continue leaves playback running", player.playWhenReady)
        assertEquals(target, runtime.activeTarget.value)
        assertEquals(mediaItem, player.currentMediaItem)
        assertEquals("Continue does not seek", position, positionMs)
    }

    @Test fun menuOpensTheOptionsAndBackStepsFromAPageToTheRootThenToTheGear() {
        screen()
        playing()
        key(Key.Menu)
        assertTrue("Menu opens the options root", exists("playback-options-display"))
        compose.onNodeWithTag("playback-options-display").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        key(Key.DirectionCenter)
        assertFalse("the page replaces the root", exists("playback-options-stats"))
        repeatedLeftCycle {
            assertFalse("Left down and repeats must not leave the detail before release", exists("playback-options-stats"))
        }
        assertTrue("one Left cycle returns exactly one level to the root", exists("playback-options-stats"))
        assertEquals(listOf("playback-options-display"), focused())
        key(Key.Back)
        assertFalse(exists("playback-options-display"))
        assertEquals("closing the options returns focus to their gear", listOf("player-settings"), focused())
    }

    @Test fun choosingInheritedAudioInTheFullPickerPinsItToTheRecording() {
        val inherited = AudioTrackChoice("de", MimeTypes.AUDIO_AAC, 0, 2, Format.NO_VALUE)
        screen(inheritedAudio = inherited)
        playing()
        val tracks = Tracks(listOf(audioTrack("a1", "de", true), audioTrack("a2", "en", false)))
        publishTracks(tracks)
        val inheritedGroup = tracks.groups.first().mediaTrackGroup
        assertEquals(inheritedGroup, player.trackSelectionParameters.overrides.values.single().mediaTrackGroup)
        val recordingChoices = UserItemChoiceStore(
            trackChoiceData, "recording_audio_choices_v1", "recording", "choice", AudioChoice.serializer(), 256,
        )
        val recordingId = (runtime.activeTarget.value as AppPlaybackTarget.Recording).recordingId.value
        val userConnection = runBlocking { requireNotNull(LastPlayedChannelStore(trackChoiceData).currentUserConnection()) }
        assertEquals(null, runBlocking { recordingChoices.read(userConnection, recordingId) })
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-audio").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        compose.onNodeWithTag("playback-options-track-1:${inheritedGroup.id}:a1")
            .performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        assertEquals(inherited, runBlocking { recordingChoices.read(userConnection, recordingId) })
    }

    @Test fun statsStayShownUnderOptionsAndBackClosesWithoutDisablingThem() {
        var closed = false
        screen(onClose = { closed = true })
        playing()
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-stats").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertTrue("Stats level is on", statsStore.level.value.enabled)
        assertEquals("the recording session samples while Stats are on", 3_600_000L, runtime.diagnostics.value.durationMs)
        assertTrue("Stats remain shown under their options page", exists("playback-stats-overlay"))
        key(Key.Back)
        key(Key.Back)
        key(Key.Back)
        assertFalse("only the stats remain", exists("player-settings") || exists("player-banner"))
        assertTrue("the stats are shown", exists("playback-stats-overlay"))
        assertFalse(closed)
        key(Key.Back)
        assertTrue("Back closes without first dismissing Stats", closed)
        assertTrue(statsStore.level.value.enabled)

        compose.runOnIdle { playerVisible = false }
        settle()
        assertEquals("the closed recording screen withdraws diagnostics", null, runtime.diagnostics.value.durationMs)
        assertFalse(exists("playback-stats-overlay"))
        compose.runOnIdle { playerVisible = true }
        settle()
        assertEquals("the new recording screen samples again", 3_600_000L, runtime.diagnostics.value.durationMs)
        assertTrue("Stats survive a new player-screen layer state", exists("playback-stats-overlay"))
    }

    @Test fun leftClosesTheOptionsRootLikeBack() {
        var playerCloses = 0
        screen(onClose = { playerCloses++ })
        playing()
        positionMs = 600_000L
        val position = positionMs
        key(Key.Menu)
        assertTrue(exists("playback-options-display"))
        repeatedLeftCycle {
            assertTrue("Left down and repeats must keep the root until release", exists("playback-options-display"))
            assertEquals(position, positionMs)
            assertFalse(exists("recording-seek-preview"))
        }
        assertFalse(exists("playback-options-display"))
        assertEquals(listOf("player-settings"), focused())
        assertEquals("the whole Left press belongs to the sheet, not a backward seek", position, positionMs)
        assertFalse("closing the sheet must not start a seek preview", exists("recording-seek-preview"))
        assertEquals("one Left cycle closes only the options, not the player", 0, playerCloses)
    }

    @Test fun theAudioKeyOpensItsListOverWhatTheControlsShowAndBackReturnsThere() {
        screen()
        playing()
        publishTracks(Tracks(listOf(audioTrack("a1", "de", true), audioTrack("a2", "en", false))))
        key(Key.Back)
        assertFalse("the player is hidden", exists("player-banner") || exists("player-actions"))
        key(Key.MediaAudioTrack)
        assertTrue("the Audio quick list opens over the hidden player", exists("playback-options-track-list"))
        assertFalse("the controls stay hidden", exists("player-actions"))
        key(Key.Back)
        assertFalse(exists("playback-options-track-list"))
        assertFalse("closing the list leaves the player hidden", exists("player-actions"))
        key(Key.DirectionDown)
        assertEquals(listOf("player-pause"), focused())
        key(Key.MediaAudioTrack)
        assertTrue(exists("playback-options-track-list"))
        key(Key.Back)
        assertEquals("the list returns focus to the control that had it", listOf("player-pause"), focused())
    }

    @Test fun theInfoKeyOpensDetailsAndBackReturnsToTheInfoButton() {
        screen()
        playing()
        key(Key.Back)
        key(Key.Info)
        assertTrue(exists("programme-details-page"))
        key(Key.Back)
        assertFalse(exists("programme-details-page"))
        assertEquals("closing details shows the controls on Info", listOf("player-info"), focused())
    }

    @Test fun aGrowingRecordingShowsItsLengthAndBehindLiveAndMarksOnlyItsIdentity() {
        var inset by mutableStateOf(0)
        compose.setContent {
            TVHeadendPlayerTheme {
                androidx.compose.foundation.layout.Box {
                    RecordingChromeFixture(mode = PlayerChromeMode.BANNER, growing = true,
                        info = fixtureRecordingInfo(growing = true, state = DvrEntryState.SCHEDULED),
                        onBannerSkipBottomInset = { inset = it })
                    val mark = RecordingMark(RecordingMarkKind.AD_BREAK, 900_000, 2_700_000)
                    RecordingSkipPrompt(at.bernhardberger.tvhplayer.playback.RecordingSkipAction(mark, 2_700_000),
                        true, {}, {}, Modifier.align(Alignment.BottomEnd)
                            .padding(end = TvGridHorizontalMargin, bottom = TvGridVerticalMargin),
                        bannerShown = true, bannerSkipBottomInset = { inset })
                }
            }
        }
        compose.waitForIdle()
        assertTrue("the annotation names the distance from the recording head", texts("30:00 behind live"))
        val distance = compose.onNodeWithTag("player-live-state", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val pill = compose.onNodeWithTag("recording-skip-prompt").assertIsFocused().fetchSemanticsNode().boundsInRoot
        assertEquals("the focused pill clears the distance box by 8 dp",
            distance.top - with(compose.density) { 8.dp.toPx() }, pill.bottom + pill.height * .05f, 1f)
        assertEquals("Behind live", description("player-live-state"))
        assertEquals("the length carries no recording dot", "1:00:00", endClock())
        compose.onNodeWithTag("player-info-timing-mark", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("player-identity-recording-mark", useUnmergedTree = true).assertExists()
        assertTrue(description("player-info-bar").contains("Recording now"))
        assertFalse(identitySpeech(compose).contains("Recording now"))
    }

    @Test fun markSymbolsShowOnlyWhileTheSeekbarIsFocused() {
        compose.setContent {
            TVHeadendPlayerTheme { RecordingChromeFixture(marks = chapterMarks(900_000L, 2_700_000L)) }
        }
        compose.mainClock.autoAdvance = false
        settle()
        assertEquals(listOf("player-pause"), focused())
        assertEquals(0, hints())
        key(Key.DirectionUp)
        assertEquals(listOf("player-seekbar"), focused())
        assertEquals(2, hints())
        key(Key.DirectionDown)
        assertEquals(listOf("player-pause"), focused())
        assertEquals(0, hints())
    }

    @Test fun marksReplacedUnderTheOpenRowDropTheSelectionWithoutAPill() {
        var marks by mutableStateOf(chapterMarks(900_000L, 2_700_000L))
        compose.setContent {
            TVHeadendPlayerTheme { RecordingChromeFixture(marks = marks) }
        }
        compose.mainClock.autoAdvance = false
        settle()
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        key(Key.DirectionRight)
        assertEquals(listOf("recording-marker-target"), focused())
        assertTrue(exists("recording-selected-marker"))
        compose.runOnIdle { marks = chapterMarks(900_000L) }
        settle()
        assertFalse(exists("recording-marker-target"))
        assertFalse(exists("recording-selected-marker"))
        assertTrue(exists("recording-marks-track"))
    }

    @Test fun anIntervalsEndIsAStopNamedForItsEnd() {
        val ad = at.bernhardberger.tvhplayer.core.RecordingMark(
            at.bernhardberger.tvhplayer.core.RecordingMarkKind.AD_BREAK, 2_000_000L, 2_600_000L,
        )
        val seeks = mutableListOf<Long>()
        compose.setContent {
            TVHeadendPlayerTheme { RecordingChromeFixture(marks = listOf(ad), onSeekMarker = seeks::add) }
        }
        compose.mainClock.autoAdvance = false
        settle()
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        assertEquals("Ad break, Marker 1 • 33:20", description("recording-marker-target"))
        key(Key.DirectionRight)
        assertEquals("Ads end, Marker 2 • 43:20", description("recording-marker-target"))
        // The end has no symbol of its own; the break's start keeps its symbol beside the pill.
        assertEquals(1, hints())
        key(Key.DirectionCenter)
        assertEquals(listOf(2_600_000L), seeks)
    }

    private fun hints() =
        compose.onAllNodes(hasTestTag("recording-mark-hint"), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun holdBackStopsWithNoLayer() = holdStops { key(Key.Back); assertFalse(exists("player-banner")) }
    @Test fun backDownRenewsQuickListUntilReleaseRestoresSelection() {
        screen()
        playing()
        publishTracks(Tracks(listOf(audioTrack("a1", "de", true), audioTrack("a2", "en", false))))
        val start = player.trackSelectionParameters
        compose.onRoot().performKeyInput { pressKey(Key.MediaAudioTrack) }
        // Drain focus and key-counter effects before advancing across their timer deadlines.
        compose.settleFrames(2, frameMillis = 16)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.settleFrames(2, frameMillis = 16)
        compose.mainClock.advanceTimeBy(PLAYBACK_QUICK_LIST_AUTO_CLOSE_MS - 200)
        compose.waitForIdle()
        assertTrue(player.trackSelectionParameters.overrides.isNotEmpty())
        compose.onRoot().performKeyInput { keyDown(Key.Back) }
        compose.settleFrames(2, frameMillis = 16)
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        assertTrue("Back down renews the list across its previous deadline", exists("playback-options-track-list"))
        compose.onRoot().performKeyInput { keyUp(Key.Back) }
        settle()
        assertFalse(exists("playback-options-track-list"))
        assertEquals(start, player.trackSelectionParameters)
    }
    @Test fun holdBackStopsOverControls() = holdStops { key(Key.DirectionDown); assertTrue(exists("player-actions")) }
    @Test fun holdBackOverInfoClosesOnlyInfo() = holdGoesBack({
        key(Key.Info); assertTrue(exists("programme-details-page"))
    }) { assertFalse(exists("programme-details-page")); assertEquals(listOf("player-info"), focused()) }
    @Test fun holdBackOverOptionsClosesOnlyOptions() = holdGoesBack({
        key(Key.Menu); assertTrue(exists("playback-options-display"))
    }) { assertFalse(exists("playback-options-display")); assertEquals(listOf("player-settings"), focused()) }
    @Test fun holdBackOverOptionsDetailReturnsOnlyToOptionsRoot() = holdGoesBack({
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-display").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        assertFalse(exists("playback-options-display"))
    }) { assertTrue(exists("playback-options-display")); assertFalse(exists("player-actions")) }
    @Test fun holdBackOverQuickListClosesOnlyTheList() = holdGoesBack({
        key(Key.MediaAudioTrack); assertTrue(exists("playback-options-track-list"))
    }) { assertFalse(exists("playback-options-track-list")); assertFalse(exists("player-actions")) }
    @Test fun holdBackStopsOverBanner() = holdStops { assertTrue(exists("player-banner")) }
    @Test fun holdBackStopsOverPausedLabel() = holdStops {
        key(Key.DirectionCenter); assertFalse(player.playWhenReady)
        key(Key.Back)
        assertFalse(exists("player-banner")); assertFalse(exists("player-actions"))
        assertEquals("Paused", description("player-hidden-slot"))
    }
    @Test fun holdBackStopsDuringPendingSeek() = holdStops {
        compose.onRoot().performKeyInput { pressKey(Key.MediaRewind) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue(exists("recording-seek-preview"))
    }
    @Test fun holdBackStopsOverStats() = holdStops {
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-stats").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        key(Key.Back); key(Key.Back); key(Key.Back)
        assertTrue(texts("Stats for nerds"))
    }

    @Test fun marksShortBackAndHoldEachDismissOnlyTheMarkers() {
        var closes = 0
        screen(onClose = { closes++ })
        playing()
        val chapter = androidx.media3.extractor.metadata.Chapter.Builder()
            .setStartTimeMs(900_000L).setEndTimeMs(1_000_000L).build()
        publishTracks(Tracks(listOf(Tracks.Group(TrackGroup(Format.Builder().setId("chapters")
            .setSampleMimeType(MimeTypes.AUDIO_AAC).setMetadata(androidx.media3.common.Metadata(chapter)).build()),
            false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)))))
        key(Key.DirectionDown)
        key(Key.DirectionUp)
        key(Key.DirectionUp)
        assertEquals(listOf("recording-marker-target"), focused())
        val target = runtime.activeTarget.value
        val position = positionMs
        key(Key.Back)
        assertFalse(exists("recording-marker-target"))
        assertEquals(listOf("player-seekbar"), focused())
        assertEquals(0, closes)
        assertEquals(target, runtime.activeTarget.value)
        assertEquals(position, positionMs)
        key(Key.DirectionUp)
        assertEquals(listOf("recording-marker-target"), focused())
        holdBack { assertEquals(listOf("recording-marker-target"), focused()) }
        assertFalse(exists("recording-marker-target"))
        assertEquals(listOf("player-seekbar"), focused())
        assertEquals(0, closes)
        assertEquals(target, runtime.activeTarget.value)
        assertEquals(position, positionMs)
    }

    @Test fun holdBackInNestedInfoConfirmationDoesNotStopPlayback() {
        var closes = 0
        screen(onClose = { closes++ })
        playing()
        key(Key.Info)
        compose.onNodeWithTag("details-delete").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        compose.onNodeWithTag("recording-confirmation-back").assertIsFocused()
        holdBack()
        assertEquals(0, closes)
        assertTrue(runtime.activeTarget.value != null)
        assertEquals(listOf("details-delete"), focused())
    }

    private fun holdStops(prepare: () -> Unit) {
        var closes = 0
        screen(onClose = { closes++ })
        playing()
        prepare()
        assertEquals(0, closes)
        assertTrue(runtime.activeTarget.value != null)
        holdBack()
        assertEquals(1, closes)
        assertEquals(null, runtime.activeTarget.value)
    }

    private fun holdGoesBack(prepare: () -> Unit, after: () -> Unit) {
        var closes = 0
        screen(onClose = { closes++ })
        playing()
        prepare()
        val target = runtime.activeTarget.value
        val before = focused()
        holdBack {
            assertEquals(before, focused())
            assertEquals(0, closes)
            assertEquals(target, runtime.activeTarget.value)
        }
        assertEquals(0, closes)
        assertEquals(target, runtime.activeTarget.value)
        after()
    }

    private fun holdBack(beforeRelease: () -> Unit = {}) {
        holdBack(send = { down, repeat, flags ->
            compose.runOnUiThread {
                rootView.dispatchKeyEvent(AndroidKeyEvent(0, 0,
                    if (down) AndroidKeyEvent.ACTION_DOWN else AndroidKeyEvent.ACTION_UP,
                    AndroidKeyEvent.KEYCODE_BACK, repeat, 0, 0, 0, flags))
            }
        }) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            beforeRelease()
        }
        settle()
    }

    /** The recording plays and its first frame is presented. */
    private fun playing() {
        playingWithoutFrame()
        presentFirstFrame()
    }

    private fun playingWithoutFrame() {
        forcedReady = true
        compose.runOnIdle {
            playerListeners.toList().forEach {
                it.onPlaybackStateChanged(Player.STATE_READY)
                it.onIsPlayingChanged(true)
            }
        }
        compose.waitForIdle()
        assertTrue(runtime.state.value is AppPlaybackState.Playing)
    }

    private fun presentFirstFrame() {
        compose.runOnIdle { playerListeners.toList().forEach { it.onRenderedFirstFrame() } }
        compose.waitForIdle()
        assertTrue(runtime.videoPresentation.value.visible)
    }

    private fun audioTrack(id: String, language: String, selected: Boolean) = Tracks.Group(TrackGroup(Format.Builder()
        .setId(id).setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(language).setChannelCount(2).build()),
        false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))

    private fun publishTracks(tracks: Tracks) {
        forcedTracks = tracks
        compose.runOnIdle { playerListeners.toList().forEach { it.onTracksChanged(tracks) } }
        settle()
    }

    private fun exists(tag: String) = compose.tagExists(tag, useUnmergedTree = false)

    private fun endClock(): String = compose.onNodeWithTag("player-end-clock", useUnmergedTree = true).fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString { it.text }

    private fun texts(text: String) =
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun description(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString()

    /** The spoken description once stepping has rested past the announcement window. */
    private fun spokenStep(tag: String): String {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        return description(tag)
    }

    private fun focused(): List<String> =
        compose.focusedTags()

    private fun key(key: Key) {
        compose.pressKey(key, settleFrames = 20)
    }

    private fun repeatedLeftCycle(beforeRelease: () -> Unit) {
        val downTime = android.os.SystemClock.uptimeMillis()
        repeat(4) { repeatCount ->
            compose.runOnUiThread {
                rootView.dispatchKeyEvent(AndroidKeyEvent(downTime, android.os.SystemClock.uptimeMillis(),
                    AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT, repeatCount))
            }
            settle()
            beforeRelease()
        }
        compose.runOnUiThread {
            rootView.dispatchKeyEvent(AndroidKeyEvent(downTime, android.os.SystemClock.uptimeMillis(),
                AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_LEFT, 0))
        }
        settle()
    }

    private fun statsWidth() = compose.onNodeWithTag("playback-stats-overlay").fetchSemanticsNode().boundsInRoot.width

    private fun settle() {
        compose.settleFrames(20)
    }

    @OptIn(TvheadendTestingApi::class)
    private fun sessionWithAdBreak(session: FakeTvheadendSession): TvheadendSession = object : TvheadendSession by session {
        override fun bindRecordingPlayback(currentSession: CurrentSessionObservation, recordingId: DvrEntryId) =
            TvheadendTestResultFactory.boundCompletedRecordingPlayback(session, currentSession, recordingId, cutpoints = {
                DvrCutpointsResult.Available.create(listOf(DvrCutpoint(0.seconds, 90.seconds, DvrCutpointAction.COMMERCIAL_BREAK)))
            })
    }

    /** [listed] false: the server never lists the recording, so the screen stays in its loading state. */
    @OptIn(TvheadendTestingApi::class)
    private fun screen(onClose: () -> Unit = {}, listed: Boolean = true, refusedEntry: DvrEntry? = null,
        settleEntry: Boolean = true, inheritedAudio: AudioTrackChoice? = null, leadIn: Boolean = false, adBreak: Boolean = false,
        title: String = "Zeit im Bild",
        configuredLeadIn: Duration = 2.minutes,
        observedLeadIn: Duration? = null,
        connectedProfile: ServerProfileId? = trackChoiceProfile.takeIf { inheritedAudio != null },
        viewingPolicy: at.bernhardberger.tvhplayer.settings.ViewingPolicy = at.bernhardberger.tvhplayer.settings.ViewingPolicy(),
        autorecRule: at.bernhardberger.tvheadend.sdk.core.AutorecRule? = null,
    ): FakeTvheadendSession {
        val recording = DvrEntryId(7)
        val programmeStart = Instant.fromEpochSeconds(1_800)
        val session = FakeTvheadendSession(SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(Channel.create(ChannelId(1), name = "Documentary")))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(listOfNotNull(refusedEntry ?: DvrEntry.create(
                id = recording, state = DvrEntryState.COMPLETED, title = title, channelName = "Documentary",
                channelId = ChannelId(1).takeIf { inheritedAudio != null },
                start = programmeStart.takeIf { leadIn },
                startExtraMinutes = configuredLeadIn.takeIf { leadIn },
                files = observedLeadIn?.let { listOf(TvheadendTestResultFactory.recordingFile(
                    fileId = 1, serverPath = "/rec/programme.mkv", start = programmeStart - it,
                )) }.orEmpty(),
            ).takeIf { listed }), autorecRules = listOfNotNull(autorecRule))),
        )).apply { scriptRecordingPlaybackSuccess() }
        val playbackSession = if (adBreak) sessionWithAdBreak(session) else session
        val settings = PlayerSettingsStore(trackChoiceData)
        val profile = connectedProfile?.let {
            ServerProfileReadResult.anonymous(
                it, java.net.InetAddress.getLoopbackAddress().hostAddress, 9982,
            )
        } ?: ServerProfileReadResult.Missing
        val profiles = AppProfileOwner(session, FakeServerProfileStore(profile), settings, Dispatchers.IO,
            readProfileForEditing = { ServerProfileEditReadResult.Missing })
        scope.launch { profiles.run() }
        player = ExoPlayer.Builder(context).build()
        val base = player
        // The fake server has no bytes: the installed item keeps loading instead of failing.
        val coordinator = createTvheadendPlaybackCoordinator(object : ExoPlayer by base {
            override fun setMediaSource(mediaSource: MediaSource) = base.setMediaSource(loading(mediaSource.mediaItem))
            override fun setMediaSource(mediaSource: MediaSource, startPositionMs: Long) =
                base.setMediaSource(loading(mediaSource.mediaItem), startPositionMs)
            override fun setMediaSource(mediaSource: MediaSource, resetPosition: Boolean) =
                base.setMediaSource(loading(mediaSource.mediaItem), resetPosition)
        }).also { it.launchIn(scope) }
        val controlled = object : ExoPlayer by base {
            override fun getPlaybackState(): Int = if (forcedReady) Player.STATE_READY else base.playbackState
            override fun isPlaying(): Boolean = forcedReady && base.playWhenReady
            override fun getDuration(): Long = 3_600_000L
            override fun getCurrentTracks(): Tracks = forcedTracks ?: base.currentTracks
            override fun getVideoFormat(): Format? = forcedVideoFormat ?: base.videoFormat
            override fun getAudioFormat(): Format? = forcedAudioFormat ?: base.audioFormat
            override fun addAnalyticsListener(listener: androidx.media3.exoplayer.analytics.AnalyticsListener) {
                formatListeners += listener
                base.addAnalyticsListener(listener)
            }
            override fun removeAnalyticsListener(listener: androidx.media3.exoplayer.analytics.AnalyticsListener) {
                formatListeners -= listener
                base.removeAnalyticsListener(listener)
            }
            override fun getCurrentPosition(): Long = positionMs
            override fun isCurrentMediaItemSeekable(): Boolean = true
            override fun isCommandAvailable(command: Int): Boolean =
                command == Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM || base.isCommandAvailable(command)
            override fun seekTo(positionMs: Long) { this@RecordingPlayerChromeScreenTest.positionMs = positionMs }
            override fun addListener(listener: Player.Listener) {
                playerListeners += listener
                base.addListener(listener)
            }
            override fun removeListener(listener: Player.Listener) {
                playerListeners -= listener
                base.removeListener(listener)
            }
        }
        runtime = AppPlaybackRuntime(controlled, playbackSession, coordinator, settings, profiles, scope,
            TvheadendAudioOutputProvider(context), PlaybackAudioFocus.None,
            PlaybackRuntimePolicy.fromPlayerSettings(object : PlaybackTrace {}),
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) })
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        // setContent synchronizes the first composition; there is no Compose root to idle yet.
        if (listed) {
            // The recordings screen starts the recording before the player opens.
            val install = scope.async {
                if (connectedProfile != null) profiles.serverProfile.first { it != null }
                if (inheritedAudio != null) {
                    UserItemChoiceStore(
                        trackChoiceData, "explicit_audio_choices_v1", "channel", "choice",
                        AudioTrackChoice.serializer(), 64,
                    ).set(requireNotNull(LastPlayedChannelStore(trackChoiceData).currentUserConnection()), 1, inheritedAudio)
                }
                runtime.playRecording(requireNotNull(currentRecordingPlaybackSelection(session.observation.value, recording)),
                    RecordingPlaybackStart.START_OVER)
            }
            // The coordinator installs the item through the real ExoPlayer playback thread.
            compose.waitUntil(10_000) { install.isCompleted }
            if (refusedEntry == null) assertEquals(AppPlaybackTarget.Recording(recording), runtime.activeTarget.value)
        }
        val noticeModule = module {
            single { LastPlayedChannelStore(trackChoiceData) }
            single { settings }
            single { NoticeCenter({ 0L }) { NoticeContext(0, session.observation.value.currentSession?.generationIdentity) } }
        }
        val dependencies = koinApplication { modules(noticeModule) }
        if (!settleEntry) compose.mainClock.autoAdvance = false
        compose.setContent {
            rootView = LocalView.current
            focusManager = LocalFocusManager.current
            KoinIsolatedContext(dependencies) {
            val target by runtime.activeTarget.collectAsState()
            val selection by runtime.recordingSelection.collectAsState()
            CompositionLocalProvider(LocalLifecycleOwner provides owner,
                LocalWatchingTarget provides target, LocalRecordingPlaybackSelection provides selection) {
                TVHeadendPlayerTheme {
                    if (playerVisible) RecordingPlayerScreen(
                        recordingId = recording,
                        playbackStart = RecordingPlaybackStart.START_OVER,
                        tvheadendSession = session,
                        session = runtime,
                        targetAspect = TargetAspect(AspectRatioMode.FIT) {},
                        connectionState = ConnectionState.Connected,
                        onReconnect = {},
                        onClose = onClose,
                        statsStore = statsStore,
                        viewingPolicy = viewingPolicy,
                    )
                }
            }
            }
        }
        if (listed && refusedEntry == null) assertEquals(AppPlaybackTarget.Recording(recording), runtime.activeTarget.value)
        if (settleEntry) settle()
        compose.mainClock.autoAdvance = false
        if (settleEntry) settle()
        return session
    }

    private fun loading(item: MediaItem): MediaSource = ProgressiveMediaSource.Factory {
        object : BaseDataSource(false) {
            override fun open(dataSpec: DataSpec): Long {
                loadGate.await()
                throw java.io.IOException("closed")
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
            override fun getUri(): Uri? = null
            override fun close() = Unit
        }
    }.createMediaSource(item)

}
