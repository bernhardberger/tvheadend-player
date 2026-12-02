@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.SubscriptionInfrastructureApi::class,
    at.bernhardberger.tvheadend.sdk.testing.FakePlaybackApi::class)


package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.di.PlayerStatsLevel

import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.settleFrames
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.common.formatRecordingDate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.datastore.preferences.core.edit
import androidx.compose.ui.input.key.Key
import at.bernhardberger.tvhplayer.testutil.assertMainSettled
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrSchedule
import kotlin.time.Instant
import at.bernhardberger.tvhplayer.core.PlayerStateCell
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.PauseUnavailableReason
import at.bernhardberger.tvheadend.sdk.playback.StreamIndex
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionCondition
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionConfirmation
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionEvent
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionIssue
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionSeekTarget
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionOperationResult
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionStream
import at.bernhardberger.tvheadend.sdk.playback.SubscriptionStreamType
import at.bernhardberger.tvheadend.sdk.playback.createSubscriptionManager
import at.bernhardberger.tvheadend.sdk.testing.ScriptedSubscriptionConnection
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.LivePauseAvailability
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.TEST_CONNECTION
import at.bernhardberger.tvhplayer.settings.TEST_USER_ID
import at.bernhardberger.tvhplayer.settings.UserConnection
import at.bernhardberger.tvhplayer.settings.setTestUser
import at.bernhardberger.tvhplayer.settings.testUserPreferences
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
class LivePlayerChromePlaybackTest : LivePlayerChromeFixture() {
    @Test fun liveBannerAnnouncesNextProgrammeRecordingDuringPrePadding() = timeshiftPlaying {
        publishInfoRecording(DvrEntryState.RECORDING, EventId(12))
        assertTrue("Next announces its own running entry before airtime",
            description("player-info-bar").substringAfter("Later", "")
                .contains(context.getString(R.string.recording_state_recording)))
        assertFalse(description(PlayerTopIdentityTag).contains(context.getString(R.string.channel_recording_spoken)))
    }

    @Test fun liveBannerUsesTheProgrammeMarkInsteadOfTheChannelMarkWhenLinked() = timeshiftPlaying {
        val channelRecording = context.getString(R.string.channel_recording_spoken)
        val programmeRecording = context.getString(R.string.recording_state_recording)
        publishInfoRecording(DvrEntryState.RECORDING, linked = false)
        assertTrue(description(PlayerTopIdentityTag).contains(channelRecording))
        assertFalse(description("player-info-bar").contains(programmeRecording))
        assertTrue(exists("player-identity-recording-mark", useUnmergedTree = true))
        assertFalse(exists("player-info-timing-mark", useUnmergedTree = true))

        val now = System.currentTimeMillis() / 1_000
        val untitled = EpgEvent.create(EventId(11), ChannelId(1), Instant.fromEpochSeconds(now - 1_800),
            Instant.fromEpochSeconds(now + 3_600), title = "")
        publishInfoRecording(DvrEntryState.RECORDING, eventOverride = untitled)
        assertTrue(description("player-info-bar").contains(context.getString(R.string.no_epg)))
        val mark = chromeNode("player-info-timing-mark").fetchSemanticsNode().boundsInRoot
        val time = chromeNode("player-info-programme").fetchSemanticsNode().boundsInRoot
        assertTrue("the programme placeholder keeps its own timing badge", mark.right < time.left)
        assertFalse(description(PlayerTopIdentityTag).contains(channelRecording))
        assertTrue(description("player-info-bar").contains(programmeRecording))
        assertFalse(exists("player-identity-recording-mark", useUnmergedTree = true))
    }

    @Test fun liveScrubTicksAndCommitsAtLiveEdge() = timeshiftPlaying(mapPosition = true) { pauses ->
        fun descriptionOrNull(tag: String) = if (exists(tag)) description(tag) else null
        key(Key.MediaPause)
        assertFalse(pauses.last())
        key(Key.MediaFastForward)
        assertTrue("reaching the live edge commits and resumes", pauses.last())
        assertFalse(descriptionOrNull("timeshift-seek-preview").orEmpty().contains(
            context.getString(R.string.player_scrub_forward, 2)))
        key(Key.MediaPause)
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        repeat(2) { compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16) }
        assertTrue(description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 8)))
        val first = chromeNode("player-timeline-fill").fetchSemanticsNode().boundsInRoot.width
        compose.settleFrames(40, frameMillis = 16)
        assertTrue("the automatic target moves backward while playback stays paused",
            chromeNode("player-timeline-fill").fetchSemanticsNode().boundsInRoot.width < first)
        assertFalse(pauses.last())
        compose.pressKey(Key.DirectionDown, settleFrames = 2, frameMillis = 16)
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        assertTrue(description("player-seekbar").contains(context.getString(R.string.player_scrub_backward, 2)))
        compose.pressKey(Key.DirectionLeft, settleFrames = 2, frameMillis = 16)
        assertFalse("Left stops a scrub even with controls open",
            descriptionOrNull("player-seekbar").orEmpty().contains(context.getString(R.string.player_scrub_backward, 2)))
        key(Key.Back)
        key(Key.Back)
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        assertTrue(description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 2)))
        key(Key.DirectionCenter)
        assertFalse("OK commits instead of leaving the ticker running",
            descriptionOrNull("timeshift-seek-preview").orEmpty().contains(context.getString(R.string.player_scrub_backward, 2)))
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        assertTrue(description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 2)))
        key(Key.MediaPlay)
        assertFalse("Play commits instead of leaving the ticker running",
            descriptionOrNull("timeshift-seek-preview").orEmpty().contains(context.getString(R.string.player_scrub_backward, 2)))
    }

    @Test fun liveScrubRequestsTheBufferStart() = timeshiftPlaying(mapPosition = true) { pauses ->
        key(Key.MediaPause)
        assertFalse(pauses.last())
        val startTarget = sampleTimeshift().bufferStartMs + 1_000L
        repeat(5) { compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16) }
        assertTrue(description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 32)))
        compose.settleFrames(125, frameMillis = 16)
        settleFrames()
        assertFalse("reaching the buffer start stops automatic motion",
            exists("timeshift-seek-preview") && description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 32)))
        val committed = timeshiftConnection.seekTargets.last() as SubscriptionSeekTarget.Absolute
        assertEquals("the first buffered second is requested", startTarget, committed.position.inWholeMilliseconds)
    }

    @Test fun liveScrubRecordCommitsThePreviewProgrammeAndPinsInfo() = recordFromScrub(scheduled = true)

    @Test fun liveScrubRecordSchedulesThePreviewProgramme() = recordFromScrub(scheduled = false)

    private fun recordFromScrub(scheduled: Boolean) = timeshiftPlaying(mapPosition = true) {
        val now = System.currentTimeMillis() / 1_000L
        val previewProgramme = EpgEvent.create(EventId(21), ChannelId(1), Instant.fromEpochSeconds(now - 1800),
            Instant.fromEpochSeconds(now + 5), title = "Preview programme B")
        val playbackProgramme = EpgEvent.create(EventId(22), ChannelId(1), Instant.fromEpochSeconds(now + 5),
            Instant.fromEpochSeconds(now + 3600), title = "Playback programme A")
        session.publish(observation(now, listOf(previewProgramme, playbackProgramme), recordings = if (scheduled) listOf(
            DvrEntry.create(DvrEntryId(7), eventId = previewProgramme.id, state = DvrEntryState.SCHEDULED)) else emptyList()))
        runTest(subscriptionDispatcher) {
            timeshiftConnection.emit(SubscriptionEvent.Timeshift(61_000_000L, 0L, 0L, 61_000_000L,
                null, Instant.fromEpochSeconds(now + 11)))
        }
        compose.settleFrames(20, frameMillis = 16)
        settleFrames()
        assertTrue("playback starts in A: ${description("player-info-bar")}", description("player-info-bar").contains(requireNotNull(playbackProgramme.title)))
        key(Key.MediaPause)
        repeat(5) { compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16) }
        compose.settleFrames(16, frameMillis = 16)
        assertTrue("the scrub banner shows B: ${description("player-info-bar")}", description("player-info-bar").contains(requireNotNull(previewProgramme.title)))
        val requests = timeshiftConnection.seekTargets.size
        key(Key.MediaRecord)
        settleFrames()
        assertTrue("Record commits the scrub", timeshiftConnection.seekTargets.size > requests)
        val committed = timeshiftConnection.seekTargets.last() as SubscriptionSeekTarget.Absolute
        assertTrue("Record seeks into B", committed.position.inWholeMilliseconds in 1_000L..55_000L)
        if (scheduled) {
            assertEquals(requireNotNull(previewProgramme.title), texts("details-title"))
            compose.onNodeWithTag("details-cancel").assertIsFocused()
            key(Key.DirectionCenter)
            compose.onNode(hasContentDescription(requireNotNull(previewProgramme.title), substring = true)).assertExists()
            compose.onNode(hasContentDescription(requireNotNull(playbackProgramme.title), substring = true)).assertDoesNotExist()
            key(Key.Back)
            key(Key.Back)
            settleFrames()
            val currentProgramme = EpgEvent.create(EventId(23), ChannelId(1), Instant.fromEpochSeconds(now - 3600),
                Instant.fromEpochSeconds(now + 3600), title = "Current programme C")
            session.publish(observation(now, listOf(currentProgramme)))
            settleFrames()
            key(Key.Info)
            assertEquals("reopening Info does not retain the scrub's pin",
                requireNotNull(currentProgramme.title), texts("details-title"))
        } else {
            assertEquals("Record schedules the preview programme", DvrSchedule.Programme(previewProgramme.id), scheduleRequests.single().schedule)
            assertFalse(exists("details-title"))
        }
    }

    @Test fun focusedLiveSeekbarTakesOverTheScrubWithThirtySecondSteps() = timeshiftPlaying(mapPosition = true) {
        val now = System.currentTimeMillis() / 1_000L
        val programme = EpgEvent.create(EventId(21), ChannelId(1), Instant.fromEpochSeconds(now - 60),
            Instant.fromEpochSeconds(now + 40), title = "Buffered programme")
        session.publish(observation(now, listOf(programme)))
        runTest(subscriptionDispatcher) {
            timeshiftConnection.emit(SubscriptionEvent.Timeshift(61_000_000L, 0L, 0L, 61_000_000L,
                null, Instant.fromEpochSeconds(now + 1)))
        }
        compose.settleFrames(20, frameMillis = 16)
        settleFrames()
        key(Key.MediaPause)
        compose.pressKey(Key.DirectionDown, settleFrames = 2, frameMillis = 16)
        compose.onNodeWithTag("player-seekbar").requestFocus()
        compose.onNodeWithTag("player-seekbar").assertIsFocused()
        compose.pressKey(Key.MediaRewind, settleFrames = 2, frameMillis = 16)
        compose.onNodeWithTag("player-seekbar").assertIsFocused()
        val target = compose.onNodeWithTag("player-seekbar").fetchSemanticsNode().config[
            SemanticsProperties.ProgressBarRangeInfo].current * 100_000L
        compose.pressKey(Key.DirectionLeft, settleFrames = 2, frameMillis = 16)
        compose.settleFrames(12, frameMillis = 16)
        assertFalse("the automatic scrub ends", description("player-seekbar").contains(
            context.getString(R.string.player_scrub_backward, 2)))
        compose.settleFrames(14, frameMillis = 16)
        settleFrames()
        val stepped = (timeshiftConnection.seekTargets.last() as SubscriptionSeekTarget.Absolute).position.inWholeMilliseconds
        // The bar animates behind the automatic target; distinguish its 30 s step from the hidden 10 s step.
        assertEquals("the focused live bar uses a symmetric thirty-second step",
            (target - 30_000L).toDouble(), stepped.toDouble(), 2_000.0)
    }

    @Test fun mediaPauseUsesOnlyTheBannerAndScrubLeavesPlaybackUntilBackCancels() = timeshiftPlaying(mapPosition = true) { pauses ->
        key(Key.MediaPlay)
        assertFalse("a hidden Play key toggles like OK", pauses.last())
        assertTrue(exists("player-banner"))
        assertFalse(exists("player-actions"))
        repeat(2) { compose.pressKey(Key.DirectionLeft, settleFrames = 1, frameMillis = 16) }
        assertTrue("hidden back presses accumulate ten seconds each",
            compose.onAllNodesWithText("−0:20", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        key(Key.Back)
        key(Key.MediaRewind)
        settleFrames()
        assertTrue(description("timeshift-seek-preview").contains(context.getString(R.string.player_scrub_backward, 2)))
        assertFalse("previewing does not resume paused playback", pauses.last())
        key(Key.Back)
        assertFalse(pauses.last())
        assertFalse(exists("timeshift-seek-preview"))
    }

    // Instrumented, the player's System.currentTimeMillis reads the Robolectric clock pinned below.
    @OptIn(InternalComposeTracingApi::class)
    @Test @org.robolectric.annotation.Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.player.LiveTimelinePresentationState"])
    fun playerEntersWithAPassiveBannerAndDownLandsOnTheControls() {
        // Pinned inside a minute, the clock shows that minute.
        assertTrue(android.os.SystemClock.setCurrentTimeMillis((PlayerChromeClockSec + 5) * 1_000L))
        screen()
        assertTrue("Banner on entry", exists("player-banner"))
        assertTrue(exists("player-info-bar"))
        assertTrue(exists("player-top-cluster"))
        assertFalse("no actions in the Banner", exists("player-actions"))
        assertEquals("nothing in the Banner is focusable", 0,
            compose.onAllNodes(hasAnyAncestor(hasTestTag("player-banner")) and isFocusable()).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodes(hasTestTag("player-banner") and isFocusable()).fetchSemanticsNodes().size)

        val playWhenReady = player.playWhenReady
        key(Key.DirectionDown)
        assertFalse("the controls replace the Banner", exists("player-banner"))
        assertTrue(exists("player-actions"))
        assertTrue("controls keep the player slots", exists("player-info-bar"))
        assertTrue(exists("player-top-cluster"))
        assertEquals("the controls open on Play/Pause", listOf("player-pause"), focused())
        assertEquals("Down is consumed: the pause was not toggled", playWhenReady, player.playWhenReady)
        assertEquals("the programme artwork is passive", emptyList<String?>(),
            (compose.onAllNodes(hasAnyAncestor(hasTestTag("player-info-bar")) and isFocusable()).fetchSemanticsNodes() +
                compose.onAllNodes(hasTestTag("player-info-bar") and isFocusable()).fetchSemanticsNodes())
                .map { it.config.getOrNull(SemanticsProperties.TestTag) })
        assertEquals("the top identity is passive", 0,
            compose.onAllNodes(hasTestTag(PlayerTopIdentityTag) and isFocusable()).fetchSemanticsNodes().size)
        assertTrue("the action row exposes Info", exists("player-info"))
        assertEquals("the header clock is never focusable", 0,
            compose.onAllNodes(hasAnyAncestor(hasTestTag("player-top-cluster")) and isFocusable()).fetchSemanticsNodes().size)
        assertEquals("the header keeps only the clock, no status chip: ${texts("player-header")}", 0,
            compose.onAllNodes((hasTestTag("player-header") or hasAnyAncestor(hasTestTag("player-header"))) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and !hasAnyAncestor(hasTestTag("player-top-cluster")),
                useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals("the clock reads its time and date as one statement",
            "${formatClock(PlayerChromeClockSec)}, " +
                formatRecordingDate(PlayerChromeClockSec, dateOnly = true, nowSec = PlayerChromeClockSec),
            description("player-top-cluster"))
        assertEquals("the time and date are not accessible on their own", 0,
            compose.onAllNodes(hasAnyAncestor(hasTestTag("player-top-cluster")) or
                (hasTestTag("player-top-cluster") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)))
                .fetchSemanticsNodes().size)

        val programmeEnd = Instant.fromEpochSeconds(PlayerChromeClockSec + 3_600L)
        val current = EpgEvent.create(EventId(11L), ChannelId(1L),
            Instant.fromEpochSeconds(PlayerChromeClockSec - 1_800L), programmeEnd, title = "Original programme")
        val events = listOf(current, EpgEvent.create(EventId(12L), current.channelId, programmeEnd,
            Instant.fromEpochSeconds(PlayerChromeClockSec + 7_200L), title = "Later"))
        val running = DvrEntry.create(DvrEntryId(7), eventId = current.id, channelId = current.channelId,
            state = DvrEntryState.RECORDING, start = current.start, stop = current.stop, dataSizeBytes = 1L)
        session.publish(observation(PlayerChromeClockSec, events, listOf(running)))
        settleFrames()
        val recordingLabel = context.getString(R.string.recording_state_recording)
        assertTrue("the original programme is recording: ${description("player-info-bar")}",
            description("player-info-bar").contains(recordingLabel))
        val recordAction = compose.onNodeWithTag("player-record")
        assertEquals(recordingLabel,
            recordAction.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        key(Key.Back)
        assertFalse(exists("player-top-cluster"))
        val recomposed = mutableSetOf<String>()
        val observed = setOf("VideoPlayerScreen", "PlayerContent", "PlayerChrome", "PlayerChromeControls",
            "QuickZapRail", "PlayerChannelBrowser", "ChannelDrawer", "CompactZapCard", "rememberScheduleAvailable")
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventEnd() = Unit
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                val name = info.substringBefore(" (").substringAfterLast('.')
                if (name in observed) recomposed += name
            }
        })
        try {
            val progressed = DvrEntry.create(running.id, eventId = running.eventId, channelId = running.channelId,
                state = running.state, start = running.start, stop = running.stop, dataSizeBytes = 2L)
            session.publish(observation(PlayerChromeClockSec, events, listOf(progressed)))
            settleFrames()
            assertTrue("recording progress recomposed $recomposed", recomposed.isEmpty())
            session.publish(observation(PlayerChromeClockSec, events, listOf(progressed),
                metadataUpdatedAt = Instant.fromEpochSeconds(PlayerChromeClockSec + 1)))
            settleFrames()
            assertTrue("refresh/query timestamps recomposed $recomposed", recomposed.isEmpty())
            val future = EpgEvent.create(EventId(31L), ChannelId(3L),
                Instant.fromEpochSeconds(PlayerChromeClockSec + 86_400L),
                Instant.fromEpochSeconds(PlayerChromeClockSec + 90_000L), title = "Future programme")
            session.publish(observation(PlayerChromeClockSec, events + future, listOf(progressed)))
            settleFrames()
            assertTrue("an unrelated EPG change recomposed $recomposed", recomposed.isEmpty())

            assertTrue(android.os.SystemClock.setCurrentTimeMillis((PlayerChromeClockSec + 65) * 1_000L))
            compose.settleFrames(1, frameMillis = 1_032)
            assertTrue("a hidden clock tick recomposed $recomposed", recomposed.isEmpty())
            assertTrue("hidden Play/Pause stays mounted", exists("player-pause", useUnmergedTree = true))

            val replacement = EpgEvent.create(
                current.id, current.channelId, current.start, current.stop, title = "Updated programme",
            )
            val railRecording = DvrEntry.create(DvrEntryId(8), channelId = ChannelId(2L),
                state = DvrEntryState.RECORDING,
                start = Instant.fromEpochSeconds(PlayerChromeClockSec),
                stop = Instant.fromEpochSeconds(PlayerChromeClockSec + 3_600L))
            val railCard = "player-channel-card-2"
            val badge = compose.onNode(hasTestTag("recording-badge") and hasAnyAncestor(hasTestTag(railCard)),
                useUnmergedTree = true)
            assertTrue("the hidden rail card stays mounted", exists(railCard, useUnmergedTree = true))
            badge.assertDoesNotExist()
            val updatedEvents = listOf(replacement, events.last(), future)
            session.publish(observation(PlayerChromeClockSec, updatedEvents, listOf(railRecording)))
            settleFrames()
            press(Key.DirectionUp)
            badge.assertExists()
            val revealedInfo = description("player-info-bar")
            assertTrue(revealedInfo.contains(requireNotNull(replacement.title)))
            assertFalse("the revealed programme is no longer recording", revealedInfo.contains(recordingLabel))
            assertNull(recordAction.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
            assertTrue(description("player-top-cluster").startsWith(formatClock(PlayerChromeClockSec + 60)))
            recomposed.clear()
            assertTrue(android.os.SystemClock.setCurrentTimeMillis((PlayerChromeClockSec + 125) * 1_000L))
            compose.settleFrames(1, frameMillis = 1_032)
            assertTrue("the tracer detects a visible clock tick: $recomposed", "PlayerChrome" in recomposed)
            assertTrue(description("player-top-cluster").startsWith(formatClock(PlayerChromeClockSec + 120)))
            val snapshot = (session.observation.value.epgState as EpgRepositoryState.Current).snapshot
            recomposed.clear()
            session.publish(observation(PlayerChromeClockSec, updatedEvents, listOf(railRecording),
                metadataUpdatedAt = Instant.fromEpochSeconds(PlayerChromeClockSec + 126), epgSnapshot = snapshot))
            settleFrames()
            assertTrue("visible refresh timestamps recomposed $recomposed", recomposed.isEmpty())
        } finally {
            Composer.setTracer(null)
        }
    }

    @Test fun theAudioButtonStandsBesideInfoOnlyWithAChoiceAndReturnsFocusFromItsList() = timeshiftPlaying {
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true), subtitleTrack("s1", "de"))))
        key(Key.DirectionDown)
        assertTrue(exists("player-info"))
        assertFalse("one audio track offers no choice", exists("player-audio"))
        assertFalse(exists("player-subtitles"))
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true), audioTrack("a2", "de", false), subtitleTrack("s1", "de"))))
        assertTrue(exists("player-audio"))
        assertFalse(exists("player-subtitles"))
        val button = compose.onNodeWithTag("player-audio").fetchSemanticsNode()
        assertEquals(listOf("Audio"), button.config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue("it announces the current choice: ${button.config}",
            button.config.getOrNull(SemanticsProperties.StateDescription).orEmpty().isNotEmpty())
        val audioBounds = button.boundsInRoot
        val info = compose.onNodeWithTag("player-info").fetchSemanticsNode().boundsInRoot
        assertTrue("Audio stands before Info at the end: $audioBounds vs $info", audioBounds.right <= info.left)
        // Left from Info reaches it; it then opens the Audio list, and Back returns to it.
        compose.onNodeWithTag("player-info").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        key(Key.DirectionLeft)
        assertEquals(listOf("player-audio"), focused())
        key(Key.DirectionCenter)
        assertTrue("the Audio quick list opens", exists("playback-options-track-list"))
        assertFalse("focus moved into the quick list", focused() == listOf("player-audio"))
        key(Key.Back)
        assertEquals(listOf("player-audio"), focused())
        // OK on the checked row keeps it, closes the list and returns to the button.
        key(Key.DirectionCenter)
        assertTrue("the Audio list opens again", exists("playback-options-track-list"))
        key(Key.DirectionCenter)
        assertFalse("OK closed the list", exists("playback-options-track-list"))
        assertEquals(listOf("player-audio"), focused())
        assertTrue(exists("player-stop"))
        compose.onNodeWithTag("player-stop").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        assertEquals(listOf("player-stop"), focused())
        key(Key.MediaAudioTrack)
        assertFalse("focus moved into the quick list: ${focused()}", focused() == listOf("player-stop"))
        key(Key.Back)
        assertEquals(listOf("player-stop"), focused())
    }

    @Test fun theSubtitlesKeyOnTheAudioPickerReturnsFocusToTheAudioButton() = timeshiftPlaying {
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true), audioTrack("a2", "de", false), subtitleTrack("s1", "de"))))
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-audio").performSemanticsAction(SemanticsActions.RequestFocus)
        settleFrames()
        assertEquals(listOf("player-audio"), focused())
        key(Key.DirectionCenter)
        assertTrue("the Audio picker opens", exists("playback-options-track-list"))
        key(Key.Captions)
        assertTrue("the Subtitles list replaced it", exists("playback-options-track-list"))
        key(Key.Back)
        assertFalse(exists("playback-options-track-list"))
        assertEquals(listOf("player-audio"), focused())
    }

    @Test fun aFocusedAudioButtonThatGoesHandsFocusToInfo() = timeshiftPlaying {
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true), audioTrack("a2", "de", false))))
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-audio").performSemanticsAction(SemanticsActions.RequestFocus)
        settleFrames()
        assertEquals(listOf("player-audio"), focused())
        // The choice shrinks to one audio track.
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true))))
        assertFalse(exists("player-audio"))
        assertEquals("Audio's neighbour takes focus", listOf("player-info"), focused())
    }

    @Test fun backFromTheRailReturnsToTheAudioOrInfoButtonItWasEnteredFrom() = timeshiftPlaying {
        publishTracks(Tracks(listOf(audioTrack("a1", "en", true), audioTrack("a2", "de", false))))
        key(Key.DirectionDown)
        for (button in listOf("player-audio", "player-info")) {
            compose.onNodeWithTag(button).performSemanticsAction(SemanticsActions.RequestFocus)
            settleFrames()
            key(Key.DirectionDown)
            assertTrue("Down from $button opens the rail", railOpen())
            key(Key.Back)
            assertFalse(railOpen())
            assertEquals(listOf(button), focused())
        }
    }

    @Test fun numberEntryKeepsTheControlsUpWithoutFocusAndReturnsToTheSeekbar() = timeshiftPlaying { pauses ->
        key(Key.DirectionDown)
        key(Key.DirectionUp)
        assertEquals(listOf("player-seekbar"), focused())
        val controls = setOf("player-seekbar", "player-pause", "player-stop", "player-info", "player-settings")
        // Back cancels the entry; an unknown number's hold times out. Both clear it the same way.
        for (cancel in listOf(true, false)) {
            // Channels 1 to 3: one digit is a complete number, and 9 names none.
            press(Key.Nine)
            assertEquals("the digit tuned nothing", AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            for (direction in listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)) {
                press(direction)
                assertTrue("$direction moved focus into the controls: ${focused()}", focused().none { it in controls })
                assertTrue("the controls stay up under the entry", exists("player-actions", useUnmergedTree = true))
                assertFalse("$direction opened the channel rail", exists("player-now-playing"))
            }
            // Nor can an accessibility service move focus into them.
            for (tag in controls) {
                compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().forEach {
                    it.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
                }
                settleFrames()
                assertTrue("$tag took focus under the entry: ${focused()}", focused().none { it in controls })
            }
            assertEquals("an accessibility service finds nothing to act on", emptyList<String>(), actionable())
            assertTrue("the entry is still up", compose.onAllNodesWithText("9").fetchSemanticsNodes().isNotEmpty())
            assertEquals("no control acted", emptyList<Boolean>(), pauses)
            assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            if (cancel) key(Key.Back) else repeat(2) { settle() }
            assertTrue("the entry left", compose.onAllNodesWithText("9").fetchSemanticsNodes().isEmpty())
            assertEquals("focus returned to the timeline (cancel=$cancel)", listOf("player-seekbar"), focused())
            assertTrue("the actions are back: ${actionable()}", actionable().containsAll(controls - "player-seekbar"))
        }
    }

    @Test fun playerBannerStaysWhileTheChannelIsTuning() {
        screen(presentOnEntry = false)
        // Well past the Banner's 5 s: no frame was presented, so it stays while tuning.
        repeat(8) { settle() }
        assertTrue(exists("player-banner"))
        assertEquals("tuning never replaces the playback glyph", "Playing", description("player-state"))
        assertEquals("Tuning", description("player-busy-indicator"))
        assertEquals("a tune lands at live: the state is announced", "Live", liveState())
        assertFalse("and no distance is drawn at the live edge", exists("player-distance"))
        assertFalse(exists("player-hidden-slot"))
        assertFalse("the bar shows no animation while tuning", exists("player-timeline-sweep"))
        assertTrue("the bar shows the new channel's schedule at now while tuning", exists("player-timeline-fill"))
        val ring = compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot.center, ring.boundsInRoot.center)
        key(Key.DirectionDown)
        assertFalse(exists("player-pause-busy"))
        assertEquals(ring.id, compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode().id)
        key(Key.Back)
        assertFalse(exists("player-hidden-slot"))
        assertEquals(ring.boundsInRoot, compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
    }

    @Test fun aPresentedTunesStallUsesBufferingAndResumingRemovesTheOverlay() = timeshiftPlaying {
        settle()
        assertFalse("a presented tune is not busy", exists("player-busy-indicator"))
        forcedReady = false
        compose.runOnIdle {
            playerListeners.toList().forEach {
                it.onPlaybackStateChanged(Player.STATE_BUFFERING)
                it.onIsPlayingChanged(false)
            }
        }
        assertMainSettled("the driven player reports Buffering") { runtime.state.value is AppPlaybackState.Buffering }
        settle()
        assertEquals("a stall after a presented tune is not another tune", "Buffering", description("player-busy-indicator"))
        val ring = compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode()
        key(Key.DirectionDown)
        assertTrue(exists("player-actions"))
        assertFalse(exists("player-pause-busy"))
        assertEquals(ring.id, compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode().id)
        key(Key.Back)
        assertFalse(exists("player-hidden-slot"))
        assertEquals(ring.boundsInRoot, compose.onNodeWithTag("player-busy-indicator", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
        playerReady()
        assertMainSettled("the driven player reports Playing") { runtime.state.value is AppPlaybackState.Playing }
        settle()
        assertFalse("resuming removes the ring", exists("player-busy-indicator"))
    }

    @Test fun backWhilePausedLeavesOnlyTheChipAtTheBottomStart() {
        var closes = 0
        timeshiftPlaying(onClose = { closes++ }) { pauses ->
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            assertSubscriptionSettled("the pause command reaches the player") { false in pauses }
            settle()
            assertEquals("the state cell shows the real state", "Paused", description("player-state"))
            assertFalse("no status slot in the info bar", exists("player-status-slot"))
            key(Key.Back)
            assertFalse(exists("player-banner"))
            assertFalse(exists("player-actions"))
            assertFalse("no header either", exists("player-header"))
            assertTrue("only the chip stays", exists("player-hidden-slot"))
            assertFalse("intentional pause is never busy", exists("player-busy-indicator"))
            assertEquals("Paused", description("player-hidden-slot"))
            val chip = compose.onNodeWithTag("player-hidden-slot", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            assertTrue("at the bottom start: $chip in $root", chip.left < root.right * 0.1f && chip.top > root.bottom * 0.75f)
            assertEquals("nothing hidden is focusable", 0,
                compose.onAllNodes(hasAnyAncestor(hasTestTag("player-hidden-slot")) and isFocusable()).fetchSemanticsNodes().size)
            holdBack()
            assertEquals(1, closes)
            assertEquals(null, runtime.activeTarget.value)
        }
    }

    @Test fun atTheLiveEdgeTheBarRowIsPassiveAndUpStaysOnTheTimeline() {
        var behindLiveMs by mutableStateOf(0L)
        var state by mutableStateOf(PlayerStateCell.PLAYING)
        liveChrome(behindLiveMs = { behindLiveMs }, state = { state })
        for ((distance, playback) in listOf(0L to PlayerStateCell.PLAYING,
            203_000L to PlayerStateCell.PLAYING, 0L to PlayerStateCell.PAUSED)) {
            compose.runOnIdle { behindLiveMs = distance; state = playback }
            settle()
            assertEquals(listOf("player-pause"), focused())
            key(Key.DirectionUp)
            assertEquals(listOf("player-seekbar"), focused())
            key(Key.DirectionUp)
            assertEquals("artwork is passive", listOf("player-seekbar"), focused())
            key(Key.DirectionDown)
            assertEquals("Down returns to the action row", listOf("player-pause"), focused())
            assertFalse(exists("player-go-live"))
            assertFalse(exists("player-status-slot"))
            assertFalse("the controls have no state cell; the Pause button speaks for playback", exists("player-state"))
            assertFalse(exists("player-go-live-label"))
            if (distance == 0L) {
                assertEquals("Live", description("player-live-state"))
                assertFalse("nothing is drawn at the live edge", exists("player-distance"))
            } else {
                assertEquals("Behind live", description("player-live-state"))
                assertEquals("3:23 behind live", texts("player-distance"))
            }
            if (playback == PlayerStateCell.PAUSED) {
                compose.onNodeWithTag("player-pause").assertContentDescriptionEquals("Play")
            }
            assertEquals(0, compose.onAllNodes(hasTestTag("player-live-state") and isFocusable(), useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }

    @Test fun numberEntryLeavesTheCoveredControlsNoAccessibilityActions() {
        var entry by mutableStateOf(false)
        liveChrome(behindLiveMs = { 60_000L }, state = { PlayerStateCell.PAUSED }, numberEntryShown = { entry })
        val seekActions = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasTestTag("player-seekbar")
        assertTrue("seekable: the timeline offers its seek actions", compose.onAllNodes(seekActions).fetchSemanticsNodes().isNotEmpty())
        val offered = actionable()
        compose.runOnIdle { entry = true }
        settle()
        assertEquals("covered, the controls offer nothing to act on", emptyList<String>(), actionable())
        assertFalse("nor can their seek actions be reached", exists("player-seekbar") &&
            compose.onAllNodes(seekActions).fetchSemanticsNodes().isNotEmpty())
        compose.runOnIdle { entry = false }
        settle()
        assertEquals("the same actions return", offered, actionable())
    }

    @Test fun pauseWithTimeshiftOffPostsOneNoticeWithoutTimelineFeedback() {
        val data = InMemoryPreferencesDataStore(testUserPreferences())
        runTest { PlayerSettingsStore(data).setTimeshiftEnabled(false) }
        screen(settingsData = data)
        assertMainSettled("in-memory settings disable pause") { runtime.livePause.value.availability == LivePauseAvailability.OFF }
        val playing = player.playWhenReady
        for (mediaKey in listOf(Key.MediaPlay, Key.MediaPause, Key.MediaPlayPause, Key.MediaFastForward, Key.MediaRewind)) {
            compose.pressKey(mediaKey, settleFrames = 3, frameMillis = 16)
            assertTrue(exists("player-banner"))
            assertFalse(exists("player-actions"))
            assertEquals(playing, player.playWhenReady)
        }
        key(Key.DirectionDown)
        compose.onNodeWithTag("player-pause").assertIsFocused()
        repeat(3) { key(Key.DirectionCenter) }
        key(Key.MediaPause)
        assertEquals(Notice.PauseUnavailable(PauseUnavailableReason.SETTINGS_OFF),
            notices.state.value.pending.single().notice)
        assertFalse(exists("player-window-title"))
        assertFalse(exists("player-seek-feedback"))
        compose.onNodeWithTag("player-pause").assertIsFocused()
    }

    @Test fun pauseOnAnUnpausableChannelPostsTheChannelNoticeWithoutTimelineFeedback() {
        val connection = ScriptedSubscriptionConnection().apply {
            scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, 0L)))
        }
        val manager = createSubscriptionManager(connection, subscriptionDispatcher).apply { startAdmission() }
        try {
            screen(opener = manager)
            startLiveSubscription(connection, height = 1080L, signal = 53739L)
            playerReady()
            compose.runOnIdle { playerListeners.toList().forEach { it.onRenderedFirstFrame() } }
            settleFrames()
            // Media3's ExoPlayer playback thread binds the grant after collection registration.
            awaitLiveSignal("the timeshift refusal is bound") { runtime.livePause.value.availability == LivePauseAvailability.UNAVAILABLE }
            key(Key.DirectionDown)
            compose.onNodeWithTag("player-pause").assertIsFocused()
            key(Key.DirectionCenter)
            key(Key.MediaPause)
            assertEquals(Notice.PauseUnavailable(PauseUnavailableReason.CHANNEL_UNAVAILABLE),
                notices.state.value.pending.single().notice)
            assertFalse(exists("player-window-title"))
            assertFalse(exists("player-seek-feedback"))
        } finally {
            runTest(subscriptionDispatcher) { manager.closeAndJoin() }
        }
    }

    @Test fun playerBannerHidesFiveSecondsAfterThisTunesFirstFrame() {
        statsStore.setLevel(PlayerStatsLevel.DEBUG)
        screen(presentOnEntry = false)
        playerReady()
        assertMainSettled("the driven player reports Playing") { runtime.state.value is AppPlaybackState.Playing }
        // Playing without a picture: no video diagnostics does not prove audio-only.
        repeat(4) { settle() }
        assertTrue("no frame of this tune yet: the Banner stays", exists("player-banner"))
        assertEquals("Playing without a frame is still tuning", "Tuning", description("player-busy-indicator"))

        playerListeners.toList().forEach { it.onRenderedFirstFrame() }
        assertMainSettled("the driven frame is presented") { runtime.videoPresentation.value.visible }
        compose.mainClock.advanceTimeBy(4_800)
        compose.waitForIdle()
        assertTrue("before 5000 ms after the first frame", exists("player-banner"))
        assertFalse("the first frame removes tuning", exists("player-busy-indicator"))
        val underBanner = statsWidth()
        settle()
        assertFalse("5000 ms after the first frame the Banner hides", exists("player-banner"))
        assertFalse(exists("player-actions"))
        val debugCard = statsWidth()
        assertTrue("without the lower chrome the debug card is wider than under the Banner", debugCard > underBanner)
        key(Key.DirectionDown)
        assertTrue(exists("player-actions"))
        assertEquals("the controls draw the same stream path card as the Banner", underBanner, statsWidth())
        key(Key.Back)
        assertFalse(exists("player-actions"))
        assertEquals("the debug card returns after the controls close", debugCard, statsWidth())
        key(Key(android.view.KeyEvent.KEYCODE_TV_CONTENTS_MENU))
        assertTrue(railOpen())
        assertFalse("the channel drawer draws no Stats card", exists("playback-stats-overlay"))
        key(Key.Back)
        assertFalse(railOpen() || exists("player-actions"))
        assertEquals("the debug card returns after the drawer closes", debugCard, statsWidth())
    }

    private fun statsWidth() = compose.onNodeWithTag("playback-stats-overlay").fetchSemanticsNode().boundsInRoot.width

    @Test fun playerAudioOnlyServiceStartsTheBannerTimerWhenPlaying() {
        screen(presentOnEntry = false)
        val audioOnly = Tracks(listOf(Tracks.Group(
            TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()),
            false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true),
        )))
        assertTrue(tracksAudioOnly(audioOnly))
        forcedTracks = audioOnly
        playerListeners.toList().forEach { it.onTracksChanged(audioOnly) }
        playerReady()
        assertMainSettled("the driven player reports Playing") { runtime.state.value is AppPlaybackState.Playing }
        compose.mainClock.advanceTimeBy(4_000)
        compose.waitForIdle()
        assertTrue(exists("player-banner"))
        repeat(2) { settle() }
        assertFalse("audio-only: playing starts the Banner's 5 s", exists("player-banner"))
        assertFalse("audio-only presentation removes tuning", exists("player-busy-indicator"))
    }

    @Test fun aStoppedAndRestartedScreenShowsNoStaleBanner() = timeshiftPlaying(mapPosition = true) { pauses ->
        forcedVideoFormat = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264)
            .setWidth(1920).setHeight(1080).build()
        compose.runOnIdle { statsStore.setLevel(PlayerStatsLevel.STREAM_PATH) }
        settle()
        assertEquals(1920, runtime.diagnostics.value.video?.width)
        key(Key.MediaPause)
        key(Key.MediaRewind)
        assertTrue(exists("player-banner"))
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        settle()
        assertEquals("a stopped live screen withdraws diagnostics", null, runtime.diagnostics.value.video)
        assertTrue(statsStore.level.value.enabled)
        assertFalse("the Banner does not outlive the stop", exists("player-banner"))
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        repeat(8) { settle() }
        assertEquals("a started live screen samples again", 1920, runtime.diagnostics.value.video?.width)
        assertTrue(statsStore.level.value.enabled)
        assertFalse("no stale Banner on return", exists("player-banner"))
        assertFalse(exists("player-actions"))
        assertFalse("stopping preserves pause", pauses.last())
        assertFalse("no pending scrub on return", exists("timeshift-seek-preview"))
    }

    @Test fun confirmedLiveBadgesFollowDecodedFormatsWithoutStartingDiagnostics() {
        val connection = ScriptedSubscriptionConnection().apply {
            scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, null)))
        }
        val manager = createSubscriptionManager(connection, subscriptionDispatcher).apply { startAdmission() }
        try {
            var closes = 0
            screen(opener = manager, onClose = { closes++; screenVisible.value = false })
            val tracks = Tracks(listOf(
                Tracks.Group(TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264)
                    .setWidth(1920).setHeight(1080).build()), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                Tracks.Group(TrackGroup(
                    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(2).build(),
                    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6)
                        .setRoleFlags(C.ROLE_FLAG_DESCRIBES_VIDEO).build()),
                    false, intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED), booleanArrayOf(true, false)),
            ))
            forcedTracks = tracks
            compose.runOnIdle { playerListeners.toList().forEach { it.onTracksChanged(tracks) } }
            fun formats(height: Int, channels: Int) {
                compose.runOnIdle {
                    val video = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setHeight(height).build()
                    val audio = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(channels).build()
                    forcedVideoFormat = video
                    forcedAudioFormat = audio
                    val event = androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime(
                        0, player.currentTimeline, 0, null, 0, player.currentTimeline, 0, null, 0, 0)
                    formatListeners.toList().forEach {
                        it.onVideoInputFormatChanged(event, video, null)
                        it.onAudioInputFormatChanged(event, audio, null)
                    }
                }
                settleFrames()
            }
            // Media3's real ExoPlayer playback thread registers the media period's collection.
            val registered = scope.async(start = CoroutineStart.UNDISPATCHED) { connection.awaitCollectionRegistered() }
            awaitLiveSignal("the media period registers its collection") { registered.isCompleted }
            runTest(subscriptionDispatcher) {
                connection.emit(SubscriptionEvent.Started(listOf(
                    SubscriptionStream(index = StreamIndex(1), type = SubscriptionStreamType.H264,
                        language = null, compositionId = null, ancillaryId = null, width = 1920, height = 1080,
                        frameDuration = null, aspectNumerator = null, aspectDenominator = null, audioType = null,
                        audioVersion = null, channelCount = null, rate = null, rdsUecp = null),
                ), null))
                // 53739 of 65535: 82 %.
                connection.emit(SubscriptionEvent.Signal(53739, 12300, null, null, 0, 0, false))
            }
            val diagnostics = runtime.diagnostics.value
            assertTrue("Stats is closed: no format or frontend diagnostics",
                diagnostics.video == null && diagnostics.audio == null && diagnostics.live == null)
            // Enter the installed channel before READY, with formats reported while the UI was away.
            compose.runOnIdle { screenVisible.value = false }
            settleFrames()
            compose.runOnIdle {
                forcedVideoFormat = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setHeight(1080).build()
                forcedAudioFormat = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(2).build()
                screenVisible.value = true
            }
            settleFrames()
            assertFalse("warm-entry facts wait for channel confirmation", exists("player-stream-badges"))
            playerReady()
            assertMainSettled("the driven player reports Playing") { runtime.state.value is AppPlaybackState.Playing }
            settle()
            compose.runOnIdle { playerListeners.toList().forEach { it.onRenderedFirstFrame() } }
            settleFrames()
            assertTrue(exists("player-banner"))
            assertTrue("warm adoption uses the existing decoded raster without another callback",
                description("player-info-bar").contains("1080 lines"))
            assertFalse("UNKNOWN scan is not inferred", description("player-info-bar").contains("1080i"))
            assertTrue("warm adoption uses the existing decoded audio without another callback",
                description("player-info-bar").contains("Audio DD+ 2.0"))
            assertFalse("an unselected AD track is not the playing track",
                description("player-info-bar").contains(context.getString(R.string.audio_description)))
            formats(720, 6)
            assertTrue("unchanged Tracks must not freeze the raster", description("player-info-bar").contains("720 lines"))
            assertFalse(description("player-info-bar").contains("1080"))
            assertTrue("the decoded layout can change in-band", description("player-info-bar").contains("Audio DD+ 5.1"))
            val selectedAd = Tracks(listOf(tracks.groups[0], Tracks.Group(tracks.groups[1].mediaTrackGroup,
                false, intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED), booleanArrayOf(false, true))))
            publishTracks(selectedAd)
            assertTrue("only the selected audio role supplies AD",
                description("player-info-bar").contains(context.getString(R.string.audio_description)))
            assertTrue("passive badges do not start diagnostics",
                runtime.diagnostics.value.let { it.video == null && it.audio == null && it.live == null })

            // Without live Pause, Center posts a notice; Down opens the controls.
            key(Key.DirectionCenter)
            assertFalse(exists("player-actions"))
            assertTrue(exists("player-banner"))
            key(Key.DirectionDown)
            assertTrue(exists("player-actions"))
            assertTrue(description("player-info-bar").contains("720 lines"))
            assertTrue(description("player-info-bar").contains("Audio DD+ 5.1"))
            compose.runOnIdle {
                val event = androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime(
                    0, player.currentTimeline, 0, null, 0, player.currentTimeline, 0, null, 0, 0)
                formatListeners.toList().forEach {
                    it.onMediaItemTransition(event, player.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                }
            }
            settleFrames()
            assertFalse("a new media item clears the previous raster", description("player-info-bar").contains("lines"))
            assertFalse("a new media item clears the previous audio format", description("player-info-bar").contains("Audio DD+"))
            formats(720, 6)

            // Programme Info never starts full diagnostics. Stats for nerds still owns them.
            key(Key.Info)
            assertTrue(exists("programme-details-page"))
            assertTrue(runtime.diagnostics.value.let { it.video == null && it.audio == null && it.live == null })
            key(Key.Back)
            compose.onNodeWithTag("player-settings").performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionCenter)
            compose.onNodeWithTag("playback-options-stats").performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionCenter)
            key(Key.DirectionDown)
            key(Key.DirectionCenter)
            // Media3's ExoPlayer playback thread publishes the bound subscription's diagnostics.
            awaitLiveSignal("the bound subscription publishes diagnostics") { runtime.diagnostics.value.live != null }
            key(Key.Back)
            key(Key.Back)
            assertTrue(exists("player-actions"))
            key(Key.Back)
            assertTrue(exists("playback-stats-overlay"))
            assertTrue("Stats keep sampling with the chrome hidden", runtime.diagnostics.value.live != null)
            key(Key.Back)
            assertEquals(1, closes)
            assertTrue("leaving the player keeps the process switch on", statsStore.level.value.enabled)
            assertSubscriptionSettled("closing the player clears live diagnostics") { runtime.diagnostics.value.live == null }
            assertFalse(exists("playback-stats-overlay"))
        } finally {
            runTest(subscriptionDispatcher) { manager.closeAndJoin() }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aScreenZapKeepsTheNewProgrammeFromSelectionThroughKnownTiming() = screenZap()

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aScreenPauseDuringTuneKeepsTheBarAndTagWhenConfirmedWithoutTiming() = screenZap(pauseDuringTune = true)

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aScreenReturnToTheSameChannelStartsANewLiveRequest() = screenZap(returnToSameChannel = true)

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aZapFromAServerPausedChannelKeepsTheNewProgrammesLiveStart() = screenZap(pauseBeforeZap = true)

    @Test fun firstEntryKeepsTheLiveProgrammeOnEveryFrameUntilTimingIsKnown() = liveStartFrames(zap = false)

    @Test fun aZapKeepsTheNewLiveProgrammeOnEveryFrameUntilTimingIsKnown() = liveStartFrames(zap = true)

    @Test fun aZapFromPauseKeepsTheNewLiveProgrammeOnEveryFrameUntilTimingIsKnown() =
        liveStartFrames(zap = true, pauseBeforeZap = true)

    @Test fun okOnTheBannerPausesAndKeepsTheBannerWithoutTheControlsUntilResumed() = timeshiftPlaying { pauses ->
        // Android TV playback guidance (TV-PC): Center pauses and resumes; it shows progress, not the actions.
        assertTrue(exists("player-banner"))

        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        assertSubscriptionSettled("the pause command reaches the player") { false in pauses }
        settle()
        assertTrue("pausing keeps the Banner", exists("player-banner"))
        assertFalse("pausing opens no actions", exists("player-actions"))
        // Well past the Banner's timeout: paused, it stays until Back or resume.
        repeat(3) { settle(); compose.mainClock.advanceTimeBy(4_000); compose.waitForIdle() }
        assertTrue("paused: the Banner stays", exists("player-banner"))

        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        assertSubscriptionSettled("the resume command reaches the player") { pauses.lastOrNull() == true }
        assertFalse("resuming opens no actions either", exists("player-actions"))
    }

    @Test fun playerUnavailableClaimsNeitherPlayingNorLiveInTheControlsNorTheChip() {
        val settingsData = InMemoryPreferencesDataStore()
        screen(failing = true, streamProfiles = listOf(at.bernhardberger.tvheadend.sdk.core.StreamProfile(
            at.bernhardberger.tvheadend.sdk.core.StreamProfileId("11111111111111111111111111111111"), "htsp", "")),
            settingsData = settingsData)
        val profile = TEST_CONNECTION
        runTest { settingsData.edit { it.setTestUser(profile) } }
        compose.runOnIdle {
            at.bernhardberger.tvhplayer.settings.AppProfileOwner::class.java.getDeclaredField("playbackUserConnection")
                .apply { isAccessible = true; set(profiles, UserConnection(TEST_USER_ID, profile)) }
        }
        compose.runOnIdle { statsStore.setLevel(PlayerStatsLevel.STREAM_PATH) }
        // The undecodable stream fails on the player's next timed work.
        awaitLiveSignal("centre message") { exists("player-channel-unavailable") }
        settle()
        assertFalse("the message carries the stats instead of the card", exists("playback-stats-overlay"))
        assertFalse("unavailable replaces busy", exists("player-busy-indicator"))
        assertFalse("the Banner gives way to the centre message", exists("player-banner"))
        assertFalse(exists("player-hidden-slot"))
        assertFalse(exists("player-status-slot"))
        key(Key.DirectionDown)
        assertTrue("the controls open over the message", exists("player-actions"))
        assertFalse(exists("playback-stats-overlay"))
        assertFalse(exists("player-state"))
        assertFalse(exists("player-live-state"))
        key(Key.Back)
        assertFalse(exists("player-hidden-slot"))
        assertFalse(exists("player-state"))
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-stream-profile").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        // A successful profile retry starts a new channel; options cannot take keys until its picture.
        playerReady()
        compose.runOnIdle { playerListeners.toList().forEach { it.onRenderedFirstFrame() } }
        settle()
        compose.onNodeWithTag("playback-options-stream-profile-default").assertIsFocused()
        key(Key.DirectionCenter)
        compose.onNodeWithTag("playback-options-stream-profile-default").assertIsFocused()
        key(Key.Back)
        assertTrue("Back returns to options without leaving the failed channel", exists("playback-options-stream-profile"))
        key(Key.Back)

        // A rejected zap also leaves a screen-owned failed-request presentation.
        session.scriptLivePlaybackFailure(at.bernhardberger.tvheadend.sdk.core.PlaybackBindingResult.TargetUnavailable)
        key(Key.ChannelUp)
        awaitLiveSignal("the rejected channel is shown as unavailable") {
            runtime.activeTarget.value == null && exists("player-channel-unavailable")
        }
        key(Key.Menu)
        compose.onNodeWithTag("playback-options-stream-profile").performSemanticsAction(SemanticsActions.RequestFocus)
        key(Key.DirectionCenter)
        key(Key.DirectionCenter)
        key(Key.Back)
        key(Key.Back)
        assertTrue("a failed profile retry restores the unavailable presentation", exists("player-channel-unavailable"))
        val connection = ScriptedSubscriptionConnection().apply {
            scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, null)))
        }
        val manager = createSubscriptionManager(connection, subscriptionDispatcher).apply { startAdmission() }
        try {
            session.scriptLivePlaybackSuccess(manager)
            key(Key.Menu)
            compose.onNodeWithTag("playback-options-stream-profile").performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionCenter)
            key(Key.DirectionCenter)
            awaitLiveSignal("the profile retry installs the requested channel") {
                runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(2))
            }
            compose.runOnIdle { forcedReady = true; playerListeners.toList().forEach {
                it.onPlaybackStateChanged(Player.STATE_READY)
                it.onIsPlayingChanged(true)
            } }
            settleFrames()
            key(Key.Back)
            key(Key.Back)
            assertFalse("a successful profile retry ends the screen's failed request", exists("player-channel-unavailable"))
            assertEquals(AppPlaybackState.Playing, runtime.state.value)
        } finally {
            runTest(subscriptionDispatcher) { manager.closeAndJoin() }
        }
    }

    /** A server-reported issue is not a failure: the message borrows the card's live rows instead. */
    @Test fun aSubscriptionIssueMovesTheStatsIntoTheChannelMessageWhateverLayerIsOpen() {
        val connection = ScriptedSubscriptionConnection().apply {
            scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, null)))
        }
        val manager = createSubscriptionManager(connection, subscriptionDispatcher).apply { startAdmission() }
        fun detail() = compose.onAllNodesWithTag(PlayerChannelMessageDetailTag, useUnmergedTree = true)
            .fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("")
        try {
            screen(opener = manager)
            compose.runOnIdle { statsStore.setLevel(PlayerStatsLevel.STREAM_PATH) }
            // 49152 of 65535: 75 %.
            startLiveSubscription(connection, 1080, 49_152)
            runTest(subscriptionDispatcher) {
                connection.emit(SubscriptionEvent.Queue(1_500, 2_000_000, 250_000, 0, 0, 0))
                connection.emit(SubscriptionEvent.Status(SubscriptionCondition.ERROR_REPORTED, SubscriptionIssue.BAD_SIGNAL))
            }
            repeat(4) { settle() }
            assertTrue("centre message", exists("player-channel-unavailable"))
            assertFalse("no card while the channel is unavailable", exists("playback-stats-overlay"))
            assertEquals("Tuner: 75% SNR\nTvheadend: 250 ms queue", detail())
            key(Key.Menu)
            assertTrue(exists("playback-options-display"))
            assertFalse("the options sheet does not bring the card back", exists("playback-stats-overlay"))
            key(Key.Back)
            compose.runOnIdle { statsStore.setLevel(PlayerStatsLevel.DEBUG) }
            settle()
            assertFalse(exists("playback-stats-overlay"))
            assertEquals(listOf("Tuner", "Tvheadend", "Frontend", "SNR", "BER / uncorrected", "Queue", "Server drops", "Client drops"),
                detail()?.lines()?.map { it.substringBefore(":") })
            compose.runOnIdle { statsStore.setLevel(PlayerStatsLevel.OFF) }
            settle()
            assertTrue(exists("player-channel-unavailable"))
            assertNull("Off leaves the message as it was", detail())
        } finally {
            runTest(subscriptionDispatcher) { manager.closeAndJoin() }
        }
    }
}
