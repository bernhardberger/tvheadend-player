@file:androidx.media3.common.util.UnstableApi
@file:OptIn(
    at.bernhardberger.tvheadend.sdk.testing.FakePlaybackApi::class,
    at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class,
    at.bernhardberger.tvheadend.sdk.playback.SubscriptionInfrastructureApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package at.bernhardberger.tvhplayer.playback

import android.app.Application
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.wav.WavExtractor
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvheadend.sdk.media3.*
import at.bernhardberger.tvheadend.sdk.playback.*
import at.bernhardberger.tvheadend.sdk.testing.*
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.RecordingEndStart
import at.bernhardberger.tvhplayer.core.recordingErrorCondition
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.useProfile
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.seconds
import androidx.media3.test.utils.FakeClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The viewer's start choice applies to the first open; recovery continues where playback stood.
 * A real player plays a 30-minute recording whose reads can fail and whose seek map can arrive
 * late, as a progressive file's does. Growing-source cases instead use real synthetic TS bytes
 * through the SDK's growing recording source and Media3 extractor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecordingRecoveryPositionTest {
    // The growing source is unseekable; the seekable fixture below proves the eventual landing.
    @Test fun refusedTunneledAudioClaimsTheRealRecordingFailureAndOwesItsPosition() = exerciseGrowing {
        settings.setTunnelingEnabled(true)
        playGrowing()
        appendGrowing()
        advancePlayback(2_000)
        val position = player.currentPosition
        assertTrue("the real source must have played before failing", position >= 1_000)
        assertTrue("tunneling must be requested before the output failure", player.trackSelectionParameters.tunnelingRequested)
        val previous = player.currentMediaItem
        val states = mutableListOf<AppPlaybackState>()
        val failures = mutableListOf<Boolean>()
        val sdkFailures = mutableListOf<Pair<Long, Boolean>>()
        val observing = scope.launch(UnconfinedTestDispatcher(scheduler)) {
            launch { runtime.state.collect { states += it } }
            launch { runtime.recordingPlaybackFailure.collect { failures += it != null } }
            launch { coordinator.recordingPlaybackFailure.collect { sdkFailures += scheduler.currentTime to (it != null) } }
        }
        player.failAudioTrackInitialization()
        advancePlayback(100)
        driver.await("recording fallback or failure") {
            player.currentMediaItem !== previous || runtime.state.value is AppPlaybackState.Failed
        }
        assertNotSame("refused tunneled audio must reinstall the recording", previous, player.currentMediaItem)
        driver.await("real recovered recording loaded") { requireNotNull(realRecording).waitingReads.value > 0 }
        advancePlayback(100)
        awaitMain { player.playbackState == Player.STATE_READY }
        driver.settle(player)
        assertTrue("recovered recording must play", player.isPlaying)
        assertTrue("the SDK must see the prepared source failure: $sdkFailures", sdkFailures.any { it.second })
        assertNull("reinstall clears the SDK failure: $sdkFailures", coordinator.recordingPlaybackFailure.value)
        assertFalse("claimed failure must not reach the recording screen: $sdkFailures", failures.any { it })
        assertFalse(player.trackSelectionParameters.tunnelingRequested)
        assertTrue(settings.playerSettings.first().tunnelingEnabled)
        assertFalse("automatic fallback must not expose Failed", states.any { it is AppPlaybackState.Failed })
        assertFalse(player.isCurrentMediaItemSeekable)
        assertNear(position, requireNotNull(coordinator.pendingRecordingRecoveryPosition.value).inWholeMilliseconds)
        observing.cancelAndJoin()
        val recovered = player.currentMediaItem
        player.failAudioTrackInitialization()
        advancePlayback(100)
        driver.awaitCurrent("untunneled recording failure") { runtime.state.value is AppPlaybackState.Failed }
        assertNotNull(runtime.recordingPlaybackFailure.value)
        assertEquals(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            (runtime.state.value as AppPlaybackState.Failed).playerErrorNumber)
        driver.settle(player)
        assertSame("an untunneled failure must not reinstall the recording", recovered, player.currentMediaItem)
    }

    // This fixture swaps the SDK source; the real-source case above proves failure ownership.
    @Test fun refusedTunneledAudioRecoversTheRecordingWhereItStood() = exercise(bookmark = 5.minutes) {
        settings.setTunnelingEnabled(true)
        play(FIRST, RecordingPlaybackStart.RESUME)
        seekToTwentyMinutes()
        assertEventuallyNear(TWENTY_MINUTES)
        val states = mutableListOf<AppPlaybackState>()
        val observing = scope.launch(UnconfinedTestDispatcher(scheduler)) {
            runtime.state.collect { states += it }
        }
        val previous = player.currentMediaItem
        player.failAudioTrackInitialization()
        advancePlayback(100)
        driver.await("recording fallback or failure") {
            player.currentMediaItem !== previous || runtime.state.value is AppPlaybackState.Failed
        }
        assertNotSame("refused tunneled audio must reinstall the recording", previous, player.currentMediaItem)
        assertEventuallyNear(TWENTY_MINUTES)
        assertTrue(player.isPlaying)
        assertFalse("automatic fallback must not expose Failed", states.any { it is AppPlaybackState.Failed })
        observing.cancelAndJoin()
    }

    @Test fun aDeclinedTunneledRecordingFallbackReleasesItsFailure() {
        for (invalidation in listOf("new intent", "session change", "pause", "detach")) exerciseGrowing {
            settings.setTunnelingEnabled(true)
            playGrowing()
            val previous = player.currentMediaItem
            var detaching: Deferred<Unit>? = null
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    when (invalidation) {
                        "new intent" -> runtime.notePlaybackIntent()
                        "session change" -> session.replaceGeneration(growingObservation())
                        "pause" -> player.pause()
                        "detach" -> detaching = scope.async(start = CoroutineStart.UNDISPATCHED) { runtime.detach() }
                    }
                }
            })
            player.failAudioTrackInitialization()
            advancePlayback(100)
            detaching?.await()
            driver.awaitCurrent("$invalidation exposes the declined failure") {
                runtime.recordingPlaybackFailure.value != null &&
                    (invalidation == "detach" || runtime.state.value is AppPlaybackState.Failed)
            }
            if (invalidation != "detach") {
                assertEquals(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                    (runtime.state.value as AppPlaybackState.Failed).playerErrorNumber)
                assertFalse(player.trackSelectionParameters.tunnelingRequested)
            }
            driver.settle(player)
            assertSame("$invalidation must prevent the automatic restart", previous, player.currentMediaItem)
        }
    }

    @Test fun aGrowingRecordingContinuesPastTheOldEndWhenMoreBytesArrive() = exerciseGrowing {
        playGrowing()
        val oldEnd = player.duration
        assertTrue("the TS extent must be known", oldEnd > 0)
        appendGrowing()

        advancePlayback(oldEnd + 1_000)

        assertTrue("position=${player.currentPosition}, old end=$oldEnd", player.currentPosition > oldEnd)
        assertTrue(player.isPlaying)
        assertNoRecordingFailure()
    }

    @Test fun aGrowingRecordingRecoversFromAnInterruptedReaderWhileTheFileKeepsGrowing() = exerciseGrowing {
        playGrowing()
        val oldEnd = player.duration
        requireNotNull(realRecording).interrupt()
        appendGrowing()

        // Media3 may retry a failed load. Let its retry/backoff run on the controlled clock,
        // then require playback beyond the bytes available before the interruption.
        advancePlayback(oldEnd + 5_000)

        assertNoRecordingFailure()
        assertTrue("position=${player.currentPosition}, old end=$oldEnd", player.currentPosition > oldEnd)
        assertTrue(player.isPlaying)
    }

    @Test fun aGrowingRecordingEndsNormallyAfterTheWriterFinishes() = exerciseGrowing {
        playGrowing()
        appendGrowing()
        requireNotNull(realRecording).finish()
        session.publish(growingObservation(completed = true, rolledOver = true))

        advancePlayback(15_000)
        awaitMain { player.playbackState == Player.STATE_ENDED }
        driver.settle(player)

        assertNoRecordingFailure()
        assertEquals(Player.STATE_ENDED, player.playbackState)
        val end = RECORDING_START + player.currentPosition.milliseconds
        assertEquals(end, runtime.finishedRecording.value?.reachedAt)
        val finishedEpoch = runtime.videoPresentation.value.epoch
        runtime.onAppBackgrounded()
        awaitMain { player.currentMediaItem == null }
        runtime.onAppForegrounded()
        driver.settle(player)
        assertNull("a finished recording must not reopen", player.currentMediaItem)
        assertEquals(finishedEpoch, runtime.videoPresentation.value.epoch)
        assertEquals(AppPlaybackState.Finished, runtime.state.value)
        assertEquals(end, runtime.finishedRecording.value?.reachedAt)
    }

    @Test fun oldRecordingEndCleanupCannotStopANewerTarget() = exercise {
        media.lengthMs = 2_000
        play(FIRST)
        awaitPlayback { player.playbackState == Player.STATE_ENDED }
        driver.settle(player)
        val finished = requireNotNull(runtime.finishedRecording.value)

        play(SECOND)
        val cleanup = scope.async { runtime.stopRecordingEnd(finished) }
        awaitCurrent { cleanup.isCompleted }

        assertFalse(cleanup.await())
        assertEquals(AppPlaybackTarget.Recording(SECOND), runtime.activeTarget.value)
    }

    @Test fun dismissingARejectedWatchLiveOfferClearsTheTargetlessFailure() = exercise {
        media.lengthMs = 2_000
        play(FIRST)
        awaitPlayback { player.playbackState == Player.STATE_ENDED }
        driver.settle(player)
        val finished = requireNotNull(runtime.finishedRecording.value)
        session.scriptLivePlaybackFailure(PlaybackBindingResult.TargetUnavailable)

        val offer = scope.async {
            runtime.playRecordingEndOffer(finished, RecordingEndOffer.WatchLive(ChannelId(1), null)) {
                error("A rejected tune must not present")
            }
        }
        awaitCurrent { offer.isCompleted }
        assertEquals(RecordingEndOutcome.FAILED, offer.await())
        assertNull(runtime.activeTarget.value)
        assertTrue(runtime.state.value is AppPlaybackState.Failed)

        val cleanup = scope.async { runtime.stopRecordingEnd(finished) }
        awaitCurrent { cleanup.isCompleted }
        assertTrue(cleanup.await())
        assertEquals(AppPlaybackState.Idle, runtime.state.value)
    }

    @Test fun aWatchLiveCommitLeavesNoRecordingRecoveryPosition() = exercise {
        play(FIRST)
        failAtTwentyMinutes()
        val originalLength = media.lengthMs
        media.lengthMs = 2_000
        assertTrue(runtime.retryRecording()?.isStarted == true)
        awaitPlayback { player.playbackState == Player.STATE_ENDED }
        driver.settle(player)
        val finished = requireNotNull(runtime.finishedRecording.value)

        media.lengthMs = originalLength
        val offer = scope.async {
            runtime.playRecordingEndOffer(finished, RecordingEndOffer.WatchLive(ChannelId(1), null)) { true }
        }
        awaitMain { runtime.activeTarget.value == AppPlaybackTarget.Live(ChannelId(1)) }
        // This fixture substitutes the live transport. The runtime's commit, not the
        // fake stream's presentation, is the boundary at which recovery must be forgotten.
        offer.cancelAndJoin()

        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertEventuallyNear(0)
    }

    private fun exerciseGrowing(block: suspend Fixture.() -> Unit) = runTest(timeout = 120.seconds) {
        val recording = FakeGrowingRecording(TS.copyOfRange(0, TS_SPLIT))
        val fixture = Fixture(CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            testScheduler, null, true, null, recording)
        try {
            fixture.block()
        } finally {
            recording.finish()
            fixture.scope.cancel()
            testScheduler.runCurrent()
            fixture.runtime.detach()
            fixture.player.release()
            fixture.session.shutdown()
        }
    }

    @OptIn(TvheadendTestingApi::class)
    @Test fun refusedGrowingContainerRetainsItsDeferredReasonOnlyForItsSelection() = exercise(growing = true) {
        val initial = session.observation.value
        val missing = selection(FIRST)
        for (noSession in listOf(false, true)) {
            session.publish(if (noSession) SessionObservation.create() else observation(entries = emptyList()))
            val unavailable = scope.async { runtime.playRecording(missing, RecordingPlaybackStart.START_OVER) }
            awaitCurrent { unavailable.isCompleted }
            val expected = if (noSession) PlaybackTargetResult.NOT_READY else PlaybackTargetResult.TARGET_UNAVAILABLE
            assertEquals(expected, unavailable.await())
            assertTrue(runtime.state.value is AppPlaybackState.Failed)
            val failure = runtime.state.value as AppPlaybackState.Failed
            assertEquals(expected, failure.targetResult)
            assertEquals(AppPlaybackFailureReason.RECORDING_READ_FAILED, failure.reason)
            assertEquals(AppPlaybackTarget.Recording(FIRST), failure.target)
            assertEquals(missing, runtime.recordingSelection.value)
            assertEquals(if (noSession) RecordingPlaybackAdmission.ObservationExpired else RecordingPlaybackAdmission.TargetUnavailable,
                runtime.recordingAdmission.value)
            assertNull(runtime.activeTarget.value)
            runtime.stop()
        }
        session.publish(initial)
        session.publish(recordings(listOf(FIRST), null, DvrEntryState.RECORDING, true,
            files = listOf(TvheadendTestResultFactory.recordingFile(serverPath = "/rec/programme.mp4"))))
        val entry = requireNotNull(session.observation.value.dvrEntry(FIRST))
        val requested = selection(FIRST)
        val install = scope.async { runtime.playRecording(requested, RecordingPlaybackStart.START_OVER) }
        awaitCurrent { install.isCompleted }
        assertFalse(install.await()?.isStarted == true)
        assertNull(runtime.activeTarget.value)
        val retained = runtime.recordingSelection.value
        val failure = runtime.state.value as AppPlaybackState.Failed
        assertEquals(at.bernhardberger.tvhplayer.core.AppErrorCondition.RECORDING_DEFERRED,
            at.bernhardberger.tvhplayer.core.recordingErrorCondition(entry,
                runtime.recordingAdmission.value.takeIf { retained?.recordingId == FIRST }, failure))
        assertEquals(requested, retained)
        session.publish(recordings(listOf(SECOND), null, DvrEntryState.SCHEDULED))
        val nextSelection = selection(SECOND)
        val next = scope.async { runtime.playRecording(nextSelection, RecordingPlaybackStart.START_OVER) }
        awaitCurrent { next.isCompleted }
        assertEquals(nextSelection, runtime.recordingSelection.value)
        assertEquals(at.bernhardberger.tvhplayer.core.AppErrorCondition.RECORDING_NOT_STARTED,
            at.bernhardberger.tvhplayer.core.recordingErrorCondition(session.observation.value.dvrEntry(SECOND),
                runtime.recordingAdmission.value, runtime.state.value as AppPlaybackState.Failed))
        session.publish(recordings(listOf(FIRST), null, DvrEntryState.COMPLETED))
        val replacement = selection(FIRST)
        play(FIRST)
        assertEquals(replacement, runtime.recordingSelection.value)
        assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
        assertTrue(runtime.recordingAdmission.value is RecordingPlaybackAdmission.Completed)
        runtime.stop()
        assertNull(runtime.recordingSelection.value)
        assertNull(runtime.recordingAdmission.value)
    }

    @Test fun runtimeAndSessionSeeksRemainDeliberateWhenCutpointsArriveLater() {
        for (sessionSeek in listOf(false, true)) {
            for ((action, mode) in listOf(
                DvrCutpointAction.CUT to at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK,
                DvrCutpointAction.COMMERCIAL_BREAK to at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK,
                DvrCutpointAction.COMMERCIAL_BREAK to at.bernhardberger.tvhplayer.settings.AdBreakMode.AUTOMATIC,
            )) {
                val response = CompletableDeferred<Unit>()
                val points = listOf(DvrCutpoint(20.minutes, 25.minutes, action))
                exercise(cutpoints = { response.await(); DvrCutpointsResult.Available.create(points) }) {
                    settings.setAdBreakMode(mode)
                    play(FIRST)
                    if (sessionSeek) {
                        val seek = runtime.seekRecordingFromSession(TWENTY_MINUTES) { true }
                        awaitCurrent { seek.isCompleted }
                    } else runtime.seekTo(TWENTY_MINUTES)
                    awaitMain { player.currentPosition >= TWENTY_MINUTES }
                    response.complete(Unit)
                    awaitCurrent { runtime.recordingCutpoints.value == points }
                    settleMain()
                    assertTrue("deliberate destination: ${player.currentPosition}", player.currentPosition < 25 * ONE_MINUTE)
                    assertNull(runtime.recordingSkipPrompt.value)
                    runtime.stop()
                    assertTrue(runtime.recordingCutpoints.value.isEmpty())
                    assertTrue(runtime.recordingMarks.value.isEmpty())
                    assertTrue(runtime.recordingChapters.value.isEmpty())
                    assertNull(runtime.recordingSkipPrompt.value)
                }
            }
        }
    }

    @Test fun sameRecordingRecoveryDoesNotForgetADeliberatelyEnteredCut() {
        for ((action, mode) in listOf(
            DvrCutpointAction.CUT to at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK,
            DvrCutpointAction.COMMERCIAL_BREAK to at.bernhardberger.tvhplayer.settings.AdBreakMode.ASK,
            DvrCutpointAction.COMMERCIAL_BREAK to at.bernhardberger.tvhplayer.settings.AdBreakMode.AUTOMATIC,
        )) {
            val points = listOf(DvrCutpoint(20.minutes, 25.minutes, action))
            exercise(cutpoints = { DvrCutpointsResult.Available.create(points) }) {
                settings.setAdBreakMode(mode)
                play(FIRST)
                awaitCurrent { runtime.recordingCutpoints.value == points }
                failAtTwentyMinutes()
                media.failFromByte = Long.MAX_VALUE
                media.seekable = false
                assertTrue(runtime.retryRecording()?.isStarted == true)
                awaitUnseekablePlayback()
                awaitCurrent { runtime.recordingCutpoints.value == points }
                settleMain()
                assertTrue(player.currentPosition < ONE_MINUTE)
                media.openSeeking()
                awaitMain { player.isCurrentMediaItemSeekable && player.currentPosition >= TWENTY_MINUTES }
                settleMain()
                assertTrue("recovered deliberate destination: ${player.currentPosition}", player.currentPosition < 25 * ONE_MINUTE)
                assertNull(runtime.recordingSkipPrompt.value)
            }
        }
    }

    @Test fun savedPositionResumeInsideACutStillSkips() {
        val points = listOf(DvrCutpoint(20.minutes, 25.minutes, DvrCutpointAction.CUT))
        exercise(bookmark = 20.minutes, cutpoints = { DvrCutpointsResult.Available.create(points) }) {
            play(FIRST, RecordingPlaybackStart.RESUME)
            awaitMain { runtime.recordingCutpoints.value == points && player.currentPosition >= 25 * ONE_MINUTE }
        }
    }

    @Test fun aRecordingsOwnAdBreakChoiceReplacesTheSettingForThatRecordingOnly() {
        val points = listOf(DvrCutpoint(20.minutes, 25.minutes, DvrCutpointAction.COMMERCIAL_BREAK))
        exercise(bookmark = 20.minutes, cutpoints = { DvrCutpointsResult.Available.create(points) }) {
            play(SECOND, RecordingPlaybackStart.RESUME)
            awaitMain { runtime.recordingSkipPrompt.value != null }
            assertTrue("the setting asks: ${player.currentPosition}", player.currentPosition < 25 * ONE_MINUTE)
            // The fixture's profile owner has settled without a server identity by now.
            val profile = at.bernhardberger.tvheadend.sdk.core.ServerProfileId.generate()
            settings.useProfile(profile)
            val automatic = at.bernhardberger.tvhplayer.settings.AdBreakMode.AUTOMATIC
            assertTrue(settings.recordingAdBreaks.set(profile.value, FIRST.value, automatic))
            play(FIRST, RecordingPlaybackStart.RESUME)
            awaitMain { runtime.recordingCutpoints.value == points && player.currentPosition >= 25 * ONE_MINUTE }
            assertNull(runtime.recordingSkipPrompt.value)
            // A choice made while a recording plays applies to it at once.
            play(SECOND, RecordingPlaybackStart.RESUME)
            awaitMain { runtime.recordingSkipPrompt.value != null }
            assertTrue(settings.recordingAdBreaks.set(profile.value, SECOND.value, automatic))
            awaitCurrent { runtime.recordingSkipPrompt.value == null }
        }
    }

    @Test fun retryAfterAReadErrorContinuesWhereTheRecordingStood() = exercise {
        play(FIRST)
        val installed = player.currentMediaItem
        assertNull(restore(FIRST))
        assertSame(installed, player.currentMediaItem)
        failAtTwentyMinutes()
        val failure = runtime.state.value as AppPlaybackState.Failed
        assertEquals(AppPlaybackFailureReason.RECORDING_READ_FAILED, failure.reason)
        assertEquals(AppPlaybackTarget.Recording(FIRST), failure.target)
        media.seekable = false

        assertTrue(runtime.retryRecording()?.isStarted == true)

        // Until the recording can seek, the recovery seek waits instead of being lost.
        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
        assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
    }

    @Test fun retryOfAResumedRecordingContinuesWhereItStoodNotAtTheBookmark() = exercise(bookmark = 5.minutes) {
        play(FIRST, RecordingPlaybackStart.RESUME)
        assertEventuallyNear(FIVE_MINUTES) // the viewer's choice: the server bookmark
        failAtTwentyMinutes()

        assertTrue(runtime.retryRecording()?.isStarted == true)

        assertEventuallyNear(TWENTY_MINUTES)
        settleMain()
        assertNear(TWENTY_MINUTES, player.currentPosition) // no late bookmark seek follows
    }

    @Test fun routeRestorationAfterANewServerSessionContinuesWhereTheRecordingStood() {
        for ((background, returnBeforeReconnect) in listOf(false to false, true to false, true to true)) exercise {
            play(FIRST)
            if (background) {
                seekToTwentyMinutes()
                runtime.onAppBackgrounded()
                awaitCurrent { player.currentMediaItem == null }
            } else failAtTwentyMinutes()
            if (returnBeforeReconnect) {
                // Lose the session after binding, while focus is acquired for continuation.
                focus.beforeRequest = { session.publish(SessionObservation.create()) }
                val abandons = focus.abandons
                runtime.onAppForegrounded()
                awaitCurrent { runtime.state.value is AppPlaybackState.Failed }
                assertEquals(PlaybackTargetResult.NOT_READY,
                    (runtime.state.value as AppPlaybackState.Failed).targetResult)
                assertNull(player.currentMediaItem)
                assertFalse("A failed continuation must leave the empty player paused", player.playWhenReady)
                assertTrue("A failed continuation must release audio focus", focus.abandons > abandons)
                focus.beforeRequest = {}
                runtime.onAppBackgrounded()
                settleMain()
                runtime.onAppForegrounded()
                awaitCurrent { runtime.state.value is AppPlaybackState.Failed }
            }
            session.replaceGeneration(observation())
            settleMain()
            media.seekable = false

            if (background && !returnBeforeReconnect) {
                restore(FIRST)
                assertNull("route restoration must wait for foreground", player.currentMediaItem)
                runtime.onAppForegrounded()
            } else assertTrue(restore(FIRST)?.isStarted == true)

            awaitUnseekablePlayback()
            media.openSeeking()
            assertEventuallyNear(TWENTY_MINUTES)
            assertTrue("A pending continuation must retain the original playing intent", player.playWhenReady)
            assertEquals(selection(FIRST), runtime.recordingSelection.value)
            assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
        }
    }

    @Test fun routeRestorationAfterAnAutomaticStopContinuesWhereTheRecordingStood() = exercise {
        play(FIRST)
        seekToTwentyMinutes()
        runtime.stopAfterLoss()
        assertNull(runtime.activeTarget.value)
        media.seekable = false

        assertTrue(restore(FIRST)?.isStarted == true)

        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
    }

    @Test fun aFailureBeforeTheRecoverySeekKeepsThePosition() = exercise {
        play(FIRST)
        failAtTwentyMinutes()
        media.seekable = false
        media.failFromByte = byteAt(2_000) // the recovered play fails again 2 s in, still unseekable

        assertTrue(runtime.retryRecording()?.isStarted == true)
        awaitReadFailure()
        assertTrue(player.currentPosition < ONE_MINUTE)
        media.failFromByte = Long.MAX_VALUE
        assertTrue(runtime.retryRecording()?.isStarted == true)

        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
    }

    @Test fun aRetryThatCannotInstallKeepsThePosition() = exercise {
        play(FIRST)
        failAtTwentyMinutes()
        session.replaceGeneration(observation(entries = listOf(SECOND)))

        assertEquals(PlaybackTargetResult.TARGET_UNAVAILABLE, runtime.retryRecording())

        session.replaceGeneration(observation())
        media.seekable = false
        assertTrue(runtime.retryRecording()?.isStarted == true)
        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
    }

    @Test fun repeatedRetryKeepsTheOwedPositionWhenTheReplacementDurationChanges() {
        for (unknown in listOf(false, true)) exercise {
            retryWithChangedPendingDuration(unknown)
        }
    }

    @Test fun aNewPlayWhileTheRecoverySeekWaitsStartsPerTheViewersChoice() = exercise {
        play(FIRST)
        failAtTwentyMinutes()
        media.seekable = false
        assertTrue(runtime.retryRecording()?.isStarted == true)

        // The viewer opens the same recording from the start before recovery could seek.
        play(FIRST, awaitSeekable = false)
        awaitUnseekablePlayback()
        media.openSeeking()

        awaitMain { player.isCurrentMediaItemSeekable }
        settleMain()
        assertTrue("after a new play: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
    }

    @Test fun aContinuationUsesTheCurrentLastFileAndNotTheBookmark() = exercise(bookmark = 5.minutes) {
        media.seekable = false
        val start = RecordingEndStart.AtTime(RECORDING_START + 12.minutes)
        suspend fun install(start: RecordingEndStart) {
            val install = scope.async { runtime.playRecording(selection(FIRST), start) }
            awaitCurrent { install.isCompleted }
            assertTrue(install.await()?.isStarted == true)
        }
        val owedPositions = listOf(4.minutes, 13.minutes).map { rollover ->
            val lastStart = RECORDING_START + rollover
            session.publish(recordings(listOf(FIRST), 5.minutes, files = listOf(
                DvrRecordingFile.create(fileId = 1, start = RECORDING_START, stop = lastStart),
                DvrRecordingFile.create(fileId = 2, start = lastStart, stop = lastStart + 30.minutes),
            )))
            install(start)
            coordinator.pendingRecordingRecoveryPosition.value
        }
        assertEquals(listOf(8.minutes, null), owedPositions)
        awaitUnseekablePlayback()

        media.openSeeking()
        install(RecordingEndStart.Resume(5.minutes))
        assertEventuallyNear(5.minutes.inWholeMilliseconds)
        install(RecordingEndStart.FromBeginning)
        assertEventuallyNear(0L)
    }

    @Test fun retryBeforeTheContinuationCanSeekKeepsTheBroadcastTime() = exercise {
        val at = RECORDING_START + 12.minutes
        media.seekable = false
        session.publish(recordings(listOf(FIRST), bookmark = null, files = listOf(
            DvrRecordingFile.create(fileId = 1, start = RECORDING_START, stop = RECORDING_START + 30.minutes),
        )))
        val install = scope.async { runtime.playRecording(selection(FIRST), RecordingEndStart.AtTime(at)) }
        awaitCurrent { install.isCompleted }
        assertTrue(install.await()?.isStarted == true)
        // The first file has not presented the offset. The replacement opens a later file.
        media.failFromByte = byteAt(2_000)
        awaitReadFailure()
        awaitCurrent { runtime.state.value is AppPlaybackState.Failed }
        media.failFromByte = Long.MAX_VALUE
        val laterStart = RECORDING_START + 4.minutes
        session.publish(recordings(listOf(FIRST), bookmark = null, files = listOf(
            DvrRecordingFile.create(fileId = 2, start = laterStart, stop = laterStart + 30.minutes),
        )))
        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertEquals(8.minutes, coordinator.pendingRecordingRecoveryPosition.value)

        session.replaceGeneration(recordings(listOf(FIRST), bookmark = null, files = listOf(
            DvrRecordingFile.create(fileId = 2, start = laterStart, stop = laterStart + 30.minutes),
        )))
        assertTrue(restore(FIRST)?.isStarted == true)
        assertEquals(selection(FIRST), runtime.recordingSelection.value)
        assertNull(coordinator.pendingRecordingRecoveryPosition.value)
    }

    @Test fun retryAfterTheContinuationPresentsResumesWherePlaybackStood() = exercise {
        session.publish(recordings(listOf(FIRST), bookmark = null, files = listOf(
            DvrRecordingFile.create(fileId = 1, start = RECORDING_START, stop = RECORDING_START + 30.minutes),
        )))
        val offset = 12.minutes
        val install = scope.async {
            runtime.playRecording(selection(FIRST), RecordingEndStart.AtTime(RECORDING_START + offset))
        }
        awaitCurrent { install.isCompleted }
        assertTrue(install.await()?.isStarted == true)
        assertEventuallyNear(offset.inWholeMilliseconds)
        assertNull(coordinator.pendingRecordingRecoveryPosition.value)
        failAtTwentyMinutes()
        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertEventuallyNear(TWENTY_MINUTES)
    }

    @Test fun aNewPlayAfterStopStartsPerTheViewersChoice() = exercise {
        play(FIRST)
        failAtTwentyMinutes()
        runtime.stop()
        media.failFromByte = byteAt(2_000) // the new play fails 2 s in

        play(FIRST)
        // The new play's own failure does not resurface the stopped play's position.
        awaitReadFailure()
        assertTrue(player.currentPosition < ONE_MINUTE)
        media.failFromByte = Long.MAX_VALUE
        assertTrue(runtime.retryRecording()?.isStarted == true)
        awaitPlayback { player.isPlaying && coordinator.pendingRecordingRecoveryPosition.value == null }
        assertTrue("after retry: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
    }

    @Test fun anotherRecordingAfterAFailureDoesNotInheritItsPosition() = exercise {
        play(FIRST)
        failAtTwentyMinutes()

        media.failFromByte = byteAt(2_000) // the second recording fails 2 s in
        play(SECOND)
        awaitReadFailure()
        media.failFromByte = Long.MAX_VALUE
        assertTrue(runtime.retryRecording()?.isStarted == true)
        awaitPlayback { player.isPlaying && coordinator.pendingRecordingRecoveryPosition.value == null }
        assertTrue("second after retry: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)

        assertTrue(restore(FIRST)?.isStarted == true)
        awaitPlayback { player.isPlaying && coordinator.pendingRecordingRecoveryPosition.value == null }
        assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
        assertTrue("first restored: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
    }

    @Test fun recoveryNearTheEndContinuesAtTheSpot() = exercise {
        play(FIRST)
        failAt(TWENTY_NINE_MINUTES) // past the orderly-completion fraction of 30 minutes

        assertTrue(runtime.retryRecording()?.isStarted == true)

        assertEventuallyNear(TWENTY_NINE_MINUTES)
    }

    @Test fun backgroundReturnNearTheEndContinuesPlayingOrPaused() {
        for ((playing, granted) in listOf(true to true, false to true, true to false)) exercise {
            if (!playing) settings.setTunnelingEnabled(true)
            play(FIRST)
            runtime.seekTo(TWENTY_NINE_MINUTES)
            awaitPlayback { near(TWENTY_NINE_MINUTES, player.currentPosition) }
            if (!playing) player.pause()
            val position = player.currentPosition
            runtime.onAppBackgrounded()
            awaitCurrent { player.currentMediaItem == null }
            // Retry must not replace the released position or reopen behind another app.
            runtime.retryRecording()
            assertNull("background Retry must leave the source released", player.currentMediaItem)
            focus.granted = granted
            focus.beforeRequest = {
                if (focus.requests.size == 1) {
                    assertNull("Continuation must request focus before installing its source", player.currentMediaItem)
                }
            }
            runtime.onAppForegrounded()
            awaitPlayback {
                near(position, player.currentPosition) && player.playbackState == Player.STATE_READY
            }
            assertEquals(playing && granted, player.playWhenReady)
            assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
            if (playing && granted) {
                assertEventuallyNear(position)
                advancePlayback(player.duration - player.currentPosition)
                awaitPlayback { player.playbackState == Player.STATE_ENDED }
                driver.settle(player)
                assertEquals(selection(FIRST), runtime.finishedRecording.value?.selection)
            } else assertFalse(player.isPlaying)
            if (!granted) assertTrue(runtime.hasAudioInterruption)
            if (!playing) {
                awaitPlayback { coordinator.pendingRecordingRecoveryPosition.value == null }
                assertTrue(player.trackSelectionParameters.tunnelingRequested)
                val continued = player.currentMediaItem
                player.failAudioTrackInitialization()
                advancePlayback(100)
                driver.await("tunneled output rejected") {
                    !player.trackSelectionParameters.tunnelingRequested
                }
                driver.settle(player)
                assertNotSame("paused continuation must recover without tunneling", continued, player.currentMediaItem)
                awaitPlayback {
                    near(position, player.currentPosition) && player.playbackState == Player.STATE_READY
                }
                assertFalse(player.trackSelectionParameters.tunnelingRequested)
                assertFalse("untunneled recovery must preserve Pause", player.playWhenReady)
                assertFalse(player.isPlaying)
            }
        }
    }

    @Test fun backgroundGrowingRecordingWaitsForSeekabilityThenContinuesAtTheSpot() = exercise(growing = true) {
        play(FIRST)
        seekToTwentyMinutes()
        runtime.onAppBackgrounded()
        awaitCurrent { player.currentMediaItem == null }
        media.seekable = false
        runtime.onAppForegrounded()
        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
        assertGrowingTarget()
    }

    @Test fun retryOfAGrowingRecordingWaitsForSeekabilityThenContinuesWhereItStood() = exercise(growing = true) {
        play(FIRST)
        assertGrowingTarget()
        failAtTwentyMinutes()
        media.seekable = false

        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertGrowingTarget()

        awaitUnseekablePlayback()
        media.openSeeking()
        assertEventuallyNear(TWENTY_MINUTES)
        assertEquals(AppPlaybackTarget.Recording(FIRST), runtime.activeTarget.value)
    }

    @Test fun retryOfAGrowingRecordingClampsToThePlayableEndOfItsExtent() = exercise(growing = true) {
        play(FIRST)
        assertGrowingTarget()
        failAtTwentyMinutes()
        media.lengthMs = TEN_MINUTES // the retried recording's probe reports less than was played

        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertGrowingTarget()

        // The SDK's edge margin: three seconds before the extent's end, not at the end itself.
        awaitMain { player.currentPosition >= TEN_MINUTES - 3_000 }
        assertTrue("arrived at ${player.currentPosition}", player.currentPosition < TEN_MINUTES - 2_000)
        assertEventuallyNear(TEN_MINUTES - 3_000)
    }

    @Test fun aGrowingRecordingSeekableOnlyAfterTheSettleBoundKeepsPlayingFromTheStart() = exercise(growing = true) {
        play(FIRST)
        assertGrowingTarget()
        failAtTwentyMinutes()
        media.seekable = false
        assertTrue(runtime.retryRecording()?.isStarted == true)
        assertGrowingTarget()
        awaitUnseekablePlayback()

        awaitRecoveryTimeout()
        media.openSeeking()

        awaitMain { player.isCurrentMediaItemSeekable }
        settleMain()
        assertTrue("after the settle bound: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
    }

    @Test fun aGrowingRecordingThatCompletedBeforeTheRetryIsJudgedByItsMediaNotItsFileTimes() {
        for ((position, span) in listOf(FORTY_NINE_MINUTES to 50, FIFTY_EIGHT_MINUTES to 70)) exercise(growing = true) {
            media.lengthMs = SIXTY_MINUTES
            play(FIRST)
            assertGrowingTarget()
            failAt(position)
            // File wall-clock spans both below and above the 60-minute media are irrelevant.
            session.publish(completedObservation(spanMinutes = span))

            assertTrue(runtime.retryRecording()?.isStarted == true)
            assertTrue(runtime.recordingAdmission.value is RecordingPlaybackAdmission.Completed)

            assertEventuallyNear(position)
        }
    }

    @Test fun aGrowingRecordingThatCompletesWhileItsRecoveryWaitsKeepsTheGrowingClamp() =
        exercise(growing = true) {
            play(FIRST)
            assertGrowingTarget()
            failAt(TWENTY_NINE_MINUTES) // past the orderly-completion fraction of the 30-minute files
            media.seekable = false
            media.lengthMs = TEN_MINUTES // the retried recording's probe reports less than was played
            assertTrue(runtime.retryRecording()?.isStarted == true)
            assertGrowingTarget()
            awaitUnseekablePlayback()

            session.publish(completedObservation(spanMinutes = 30)) // the recording ends while recovery waits
            media.openSeeking()

            awaitMain { player.currentPosition >= TEN_MINUTES - 3_000 }
            assertTrue("arrived at ${player.currentPosition}", player.currentPosition < TEN_MINUTES - 2_000)
            assertEventuallyNear(TEN_MINUTES - 3_000)
        }

    @Test fun aGrowingRecordingThatCompletesWhileItsRecoveryWaitsKeepsTheSettleBound() =
        exercise(growing = true) {
            play(FIRST)
            assertGrowingTarget()
            failAtTwentyMinutes()
            media.seekable = false
            assertTrue(runtime.retryRecording()?.isStarted == true)
            assertGrowingTarget()
            awaitUnseekablePlayback()

            session.publish(completedObservation(spanMinutes = 30)) // the recording ends while recovery waits
            awaitRecoveryTimeout()
            media.openSeeking()

            awaitMain { player.isCurrentMediaItemSeekable }
            settleMain()
            assertTrue("after the settle bound: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
        }

    private fun exercise(
        bookmark: kotlin.time.Duration? = null,
        growing: Boolean = false,
        cutpoints: (suspend () -> DvrCutpointsResult)? = null,
        block: suspend Fixture.() -> Unit,
    ) = runTest(timeout = 120.seconds) {
        val fixture = Fixture(CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob()),
            testScheduler, bookmark, growing, cutpoints)
        try {
            fixture.block()
        }
        finally {
            fixture.scope.cancel()
            testScheduler.runCurrent()
            fixture.runtime.detach()
            fixture.player.release()
            fixture.session.shutdown()
        }
    }

    private class Fixture(
        val scope: CoroutineScope,
        val scheduler: TestCoroutineScheduler,
        private val bookmark: kotlin.time.Duration?,
        private val growing: Boolean,
        cutpoints: (suspend () -> DvrCutpointsResult)?,
        val realRecording: FakeGrowingRecording? = null,
    ) {
        private val context = ApplicationProvider.getApplicationContext<Application>()
        val focus = AudioInterruptionFixture.FakeFocus(granted = true)
        private val connection = ScriptedSubscriptionConnection()
        private val work = StandardTestDispatcher(scheduler)
        private val manager = createSubscriptionManager(connection, work).apply { startAdmission() }
        val session = FakeTvheadendSession(if (realRecording != null) growingObservation() else observation()).apply {
            scriptLivePlaybackSuccess(manager)
            if (realRecording != null) scriptGrowingRecordingPlayback(realRecording) else scriptRecordingPlaybackSuccess()
        }
        val settings = PlayerSettingsStore(InMemoryPreferencesDataStore())
        private val profiles = AppProfileOwner(session, FakeServerProfileStore(), settings,
            work,
            readProfileForEditing = { ServerProfileEditReadResult.Missing }).also { owner -> scope.launch { owner.run() } }
        val media = ControlledRecording()
        val clock = FakeClock(false)
        val player: ExoPlayer = ExoPlayer.Builder(context)
            .setClock(clock)
            .setRenderersFactory { _, _, _, _, _ -> arrayOf<Renderer>(ConsumingAudioSink()) }
            .build().also { playback ->
                playback.addAnalyticsListener(object : AnalyticsListener {
                    override fun onLoadError(
                        eventTime: AnalyticsListener.EventTime,
                        loadEventInfo: LoadEventInfo,
                        mediaLoadData: MediaLoadData,
                        error: IOException,
                        wasCanceled: Boolean,
                    ) {
                        if (error is FileNotFoundException) media.reportLoadFailure(loadEventInfo.dataSpec.uri)
                    }
                })
            }

        // The fake server has no playable file. Substitute its media periods, not the SDK's
        // prepare/release lifecycle: the SDK uses that lifecycle to identify stale player errors.
        val coordinator = createTvheadendPlaybackCoordinator(if (realRecording != null) player else object : ExoPlayer by player {
            private fun testSource(source: MediaSource): MediaSource =
                if (source.mediaItem.localConfiguration != null) media.source(source)
                else object : WrappingMediaSource(SilenceMediaSource(5_000_000)) {
                    // Live uses a transport-backed media item with no URI for a progressive source.
                    override fun getMediaItem() = source.mediaItem
                }

            override fun setMediaSource(mediaSource: MediaSource) {
                player.setMediaSource(testSource(mediaSource))
            }
            override fun setMediaSource(mediaSource: MediaSource, startPositionMs: Long) {
                player.setMediaSource(testSource(mediaSource), startPositionMs)
            }
        }, workDispatcher = work).also { it.launchIn(scope) }

        private val playbackSession = when {
            realRecording != null -> session
            growing -> GrowingRecordingSession(session)
            cutpoints == null -> session
            else -> object : TvheadendSession by session {
                @OptIn(TvheadendTestingApi::class)
                override fun bindRecordingPlayback(currentSession: CurrentSessionObservation, recordingId: DvrEntryId) =
                    TvheadendTestResultFactory.boundCompletedRecordingPlayback(session, currentSession, recordingId, cutpoints = cutpoints)
            }
        }
        val runtime = AppPlaybackRuntime(player, playbackSession,
            coordinator, settings, profiles, scope, TvheadendAudioOutputProvider(context), focus,
            PlaybackRuntimePolicy.fromPlayerSettings(),
            elapsedRealtime = { scheduler.currentTime },
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) })

        private val growingStates = mutableListOf<AppPlaybackState>()

        @OptIn(TvheadendTestingApi::class)
        fun growingObservation(completed: Boolean = false, rolledOver: Boolean = false) = recordings(
            listOf(FIRST), null, if (completed) DvrEntryState.COMPLETED else DvrEntryState.RECORDING,
            progressSupported = true,
            files = listOf(TvheadendTestResultFactory.recordingFile(fileId = 1, serverPath = "synthetic.ts",
                start = RECORDING_START, stop = if (completed) RECORDING_START + 12.seconds else null,
                sizeBytes = requireNotNull(realRecording).sizeBytes)) + if (rolledOver) listOf(
                    TvheadendTestResultFactory.recordingFile(fileId = 2, serverPath = "later.ts",
                        start = RECORDING_START + 12.seconds, stop = RECORDING_START + 13.seconds, sizeBytes = 1),
                ) else emptyList(),
        )

        suspend fun playGrowing() {
            scope.launch(UnconfinedTestDispatcher(scheduler)) { runtime.state.collect { growingStates += it } }
            val install = scope.async { runtime.playRecording(selection(FIRST), RecordingPlaybackStart.START_OVER) }
            driver.await("recording installation") { install.isCompleted }
            val installed = install.await()
            assertTrue("installation: $installed; state: ${runtime.state.value}", installed?.isStarted == true)
            // untilBackgroundThreadCondition rechecks through the player's clock after 1ms,
            // which cannot fire on FakeClock(false). Use the driver's looper signal wait;
            // the real recording loader must catch up without advancing SDK watchdog timers.
            driver.await("growing recording loader caught up") {
                requireNotNull(realRecording).waitingReads.value > 0
            }
            advancePlayback(100)
            awaitMain { player.playbackState == Player.STATE_READY }
            assertGrowingTarget()
            assertTrue(player.isPlaying)
            assertNoRecordingFailure()
        }

        fun appendGrowing() {
            val recording = requireNotNull(realRecording)
            recording.append(TS.copyOfRange(TS_SPLIT, TS.size))
            session.publish(growingObservation())
            driver.settle(player)
        }

        fun assertNoRecordingFailure() {
            val failure = growingStates.filterIsInstance<AppPlaybackState.Failed>().firstOrNull()
            val condition = recordingErrorCondition(session.observation.value.dvrEntry(FIRST),
                runtime.recordingAdmission.value, failure)
            assertNull("growing recording must recover, not fail: $condition; $failure", failure)
            assertNull(player.playerError)
            assertNull(condition)
        }

        fun observation(entries: List<DvrEntryId> = listOf(FIRST, SECOND)) = recordings(
            entries, bookmark, if (growing) DvrEntryState.RECORDING else DvrEntryState.COMPLETED, growing,
        )

        /** The growing recordings as TVHeadend reports them once ended, their files spanning [spanMinutes]. */
        fun completedObservation(spanMinutes: Int) = recordings(
            listOf(FIRST, SECOND), bookmark, DvrEntryState.COMPLETED, growing, files = listOf(
                DvrRecordingFile.create(fileId = 1, start = RECORDING_START,
                    stop = RECORDING_START + spanMinutes.minutes, sizeBytes = null),
            ),
        )

        fun selection(recordingId: DvrEntryId) =
            requireNotNull(currentRecordingPlaybackSelection(session.observation.value, recordingId))

        /** The viewer opens [recordingId]. */
        suspend fun play(
            recordingId: DvrEntryId,
            start: RecordingPlaybackStart = RecordingPlaybackStart.START_OVER,
            awaitSeekable: Boolean = true,
        ) {
            val install = scope.async { runtime.playRecording(selection(recordingId), start) }
            awaitCurrent { install.isCompleted }
            assertTrue(install.await()?.isStarted == true)
            if (awaitSeekable) {
                awaitMain { player.isCurrentMediaItemSeekable }
                if (media.failFromByte != Long.MAX_VALUE) awaitReadFailure()
                else awaitPlayback { player.isPlaying }
            }
        }

        suspend fun restore(recordingId: DvrEntryId): PlaybackTargetResult? {
            val restore = scope.async {
                runtime.restoreRecordingRoute(selection(recordingId), RecordingPlaybackStart.START_OVER)
            }
            awaitCurrent { restore.isCompleted }
            advancePlayback(100)
            return restore.await()
        }

        /** The installed target plays the recording as the growing file TVHeadend still writes. */
        fun assertGrowingTarget() {
            assertTrue("admission: ${runtime.recordingAdmission.value}",
                runtime.recordingAdmission.value is RecordingPlaybackAdmission.Growing)
        }

        /** The recovered play runs from the start while its recording cannot seek yet. */
        suspend fun awaitUnseekablePlayback() {
            awaitPlayback { player.isPlaying }
            assertFalse(player.isCurrentMediaItemSeekable)
            assertTrue("before seekability: ${player.currentPosition}", player.currentPosition < ONE_MINUTE)
        }

        suspend fun seekToTwentyMinutes() {
            runtime.seekTo(TWENTY_MINUTES)
            awaitPlayback { player.isPlaying && player.currentPosition >= TWENTY_MINUTES }
        }

        suspend fun retryWithChangedPendingDuration(unknown: Boolean) {
            play(FIRST)
            failAtTwentyMinutes()
            media.seekable = false
            media.lengthMs = 21 * ONE_MINUTE
            media.unknownDuration = unknown
            assertTrue(runtime.retryRecording()?.isStarted == true)
            awaitUnseekablePlayback()
            assertEquals(if (unknown) C.TIME_UNSET else 21 * ONE_MINUTE, player.duration)
            assertNotNull(coordinator.pendingRecordingRecoveryPosition.value)
            media.unknownDuration = false
            assertTrue(runtime.retryRecording()?.isStarted == true)
            awaitUnseekablePlayback()
            // The owed position survives changed timelines, even near their reported end.
            assertNotNull(coordinator.pendingRecordingRecoveryPosition.value)
            media.openSeeking()
            assertEventuallyNear(TWENTY_MINUTES)
        }

        /** The viewer skips to 20 minutes and the recording's read fails 2 s later. */
        suspend fun failAtTwentyMinutes() = failAt(TWENTY_MINUTES)

        suspend fun failAt(positionMs: Long) {
            media.failFromByte = byteAt(positionMs + 2_000)
            // Nothing at or past the seek target is loaded yet, so the seek restarts the load there
            // and that load must reach the armed byte.
            assertTrue("seek target already loaded: ${failurePlayback()}", media.readPosition < byteAt(positionMs))
            runtime.seekTo(positionMs)
            awaitReadFailure()
            awaitCurrent { runtime.state.value is AppPlaybackState.Failed }
            // A real read error leaves the failed target where it stood.
            assertNear(positionMs, player.currentPosition)
            media.failFromByte = Long.MAX_VALUE
        }

        /** Playback reaches [positionMs], keeps playing from there, and has not failed. */
        suspend fun assertEventuallyNear(positionMs: Long) {
            awaitPlayback {
                near(positionMs, player.currentPosition) && player.isPlaying
            }
            val arrivedMs = player.currentPosition
            advancePlayback(1_000)
            driver.await("resumed playback progressed", diagnostics = {
                "arrived=$arrivedMs ${failurePlayback()}"
            }) { player.currentPosition >= arrivedMs + 1_000 }
            assertNull("player error: ${playback()}", player.playerError)
            assertTrue("not playing: ${playback()}", player.isPlaying)
            assertNear(positionMs, player.currentPosition)
        }

        private fun playback() = "position=${player.currentPosition} playing=${player.isPlaying} " +
            "state=${player.playbackState} error=${player.playerError?.errorCodeName}"

        private fun failurePlayback() = "position=${player.currentPosition} " +
            "buffered=${player.bufferedPosition} state=${player.playbackState} loading=${player.isLoading} " +
            "playing=${player.isPlaying} suppression=${player.playbackSuppressionReason} clock=${clock.elapsedRealtime()} " +
            "uptime=${SystemClock.uptimeMillis()} playWhenReady=${player.playWhenReady} " +
            "readByte=${media.readPosition} armedByte=${media.failFromByte} " +
            "error=${player.playerError?.errorCodeName} runtime=${runtime.state.value}"

        val driver = PlaybackTestDriver(scheduler, waitTimeoutMillis = 10_000)

        fun awaitReadFailure() {
            driver.settle(player)
            // Only the installed recording's fatal read callback can release the clock.
            driver.await("loader reported armed read failure", diagnostics = ::failurePlayback) {
                media.loadFailed(player.currentMediaItem)
            }
            // Analytics posts before the playback thread finishes its loader-error callback.
            driver.settle(player)
            // Keep the existing five-second startup/consumption envelope, but stop as soon
            // as the two-second prefix fails. Acknowledge every step on the playback thread.
            repeat(50) {
                if (player.playerError != null) return
                advancePlayback(100)
            }
            assertNotNull("armed read failure: ${failurePlayback()}", player.playerError)
        }

        fun awaitPlayback(condition: () -> Boolean) {
            // A read offset from a retired source or before a seek is not a playable prefix.
            fun awaitPrefix() = driver.await("extracted playback prefix", diagnostics = ::failurePlayback) {
                val position = player.currentPosition
                media.hasExtracted(player.currentMediaItem, byteAt(position), byteAt(minOf(position + 5_000, media.lengthMs)))
            }
            awaitPrefix()
            advancePlayback(100)
            // Becoming ready can apply the pending resume/cut skip and start another real load.
            if (!condition()) {
                awaitPrefix()
                advancePlayback(100)
            }
            driver.settle(player)
            // The five-second prefix bounds consumption; allow another 500 ms for startup.
            repeat(55) {
                if (condition()) return
                advancePlayback(100)
            }
            assertTrue("recording playback: ${playback()}", condition())
        }

        // Real progressive extraction and playback-thread notifications must reach the main looper.
        fun awaitMain(condition: () -> Boolean) =
            driver.await("recording playback condition", diagnostics = ::failurePlayback, predicate = condition)

        fun awaitCurrent(condition: () -> Boolean) {
            driver.settle(player)
            driver.awaitCurrent("recording runtime condition", condition)
        }

        // The live driver's Media3 command drain can advance Robolectric's Android clock
        // while waiting on a real thread. Leave Android Handler timers alone in these tests.
        fun advancePlayback(millis: Long) {
            driver.settle(player)
            var remaining = millis
            while (remaining > 0) {
                val step = minOf(remaining, 100)
                scheduler.advanceTimeBy(step)
                clock.advanceTime(step)
                driver.settle(player)
                remaining -= step
            }
        }

        fun settleMain() = advancePlayback(1_000)

        suspend fun awaitRecoveryTimeout() {
            assertNotNull(coordinator.pendingRecordingRecoveryPosition.value)
            advancePlayback(20_000)
            // The SDK's growing-resume settle bound is a 20 s Android Handler, not player-clock work.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
            awaitCurrent { coordinator.pendingRecordingRecoveryPosition.value == null }
        }
    }

    /**
     * Binds the recordings TVHeadend still writes as the SDK does: growing, with an admission
     * that follows the recording's state in the observation the binding was made from.
     */
    private class GrowingRecordingSession(private val session: FakeTvheadendSession) : TvheadendSession by session {
        @OptIn(at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi::class)
        override fun bindRecordingPlayback(
            currentSession: CurrentSessionObservation,
            recordingId: DvrEntryId,
        ): PlaybackBindingResult<PlaybackBinding.Recording> {
            if (!session.isCurrent(currentSession)) return PlaybackBindingResult.ObservationExpired
            if (session.observation.value.dvrEntry(recordingId)?.state != DvrEntryState.RECORDING) {
                return session.bindRecordingPlayback(currentSession, recordingId)
            }
            val lease = object : GrowingRecordingFileLease {
                override val isCurrent: Boolean get() = session.isCurrent(currentSession)
                override suspend fun open(position: Long): RecordingFileResult<GrowingRecordingFileReader> =
                    RecordingFileResult.Failed(at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure.NOT_SUPPORTED)
            }
            return GrowingRecordingBindings.bound({
                val observation = session.observation.value
                if (observation.currentSession !== currentSession) {
                    RecordingPlaybackAdmission.ObservationExpired
                } else if (observation.dvrEntry(recordingId)?.let { observation.recordingPlaybackAdmission(it) } == RecordingPlaybackAdmission.GrowingDeferred) {
                    RecordingPlaybackAdmission.GrowingDeferred
                } else when (observation.dvrEntry(recordingId)?.state) {
                    DvrEntryState.RECORDING -> at.bernhardberger.tvheadend.sdk.core.TvheadendTestResultFactory.growingRecordingAdmission(null, RecordingProgressCapability.SUPPORTED)
                    DvrEntryState.COMPLETED -> at.bernhardberger.tvheadend.sdk.core.TvheadendTestResultFactory.completedRecordingAdmission(null, RecordingProgressCapability.SUPPORTED)
                    else -> RecordingPlaybackAdmission.TargetUnavailable
                }
            }, lease)
        }
    }

    /**
     * A 30-minute (or [lengthMs]) mono 8-bit 1 kHz WAV recording: one byte per millisecond. Reads from
     * [failFromByte] on fail as a lost server read does, and no byte past it is served; while
     * [seekable] is false a new extraction announces an unseekable map until [openSeeking], as a
     * progressive file can. The loader asks the player's load control every [LOAD_CHECK_BYTES], so
     * what is loaded stays within the player's buffer ahead of playback instead of Media3's default
     * 1 MiB (17 minutes here) chunk, and a seek minutes ahead always restarts the load.
     */
    private class ControlledRecording {
        @Volatile var failFromByte = Long.MAX_VALUE
        private var current: Load? = null
        val readPosition get() = current?.readPosition ?: 0L
        @Volatile var seekable = true
        @Volatile var unknownDuration = false
        /** The length a new open of the recording serves, as a growing file's probe reports it. */
        @Volatile var lengthMs = RECORDING_MS.toLong()
        private val held = mutableListOf<Pair<ExtractorOutput, SeekMap>>()

        private class Load(val item: MediaItem) {
            @Volatile var readPosition = 0L
            @Volatile var extracted = LongRange.EMPTY
            var failed = false
        }

        fun reportLoadFailure(uri: Uri) {
            current?.takeIf { it.item.localConfiguration?.uri == uri }?.failed = true
        }

        fun loadFailed(item: MediaItem?) = current?.takeIf { it.item === item }?.failed == true

        fun hasExtracted(item: MediaItem?, start: Long, end: Long): Boolean {
            val extracted = current?.takeIf { it.item === item }?.extracted ?: return false
            return start in extracted && end in extracted
        }

        fun source(sdkSource: MediaSource): MediaSource {
            val load = Load(sdkSource.mediaItem).also { current = it }
            val controlled = ProgressiveMediaSource.Factory(DataSource.Factory { ControlledDataSource(load) }, ExtractorsFactory {
                arrayOf<Extractor>(GatedExtractor(load))
            }).setContinueLoadingCheckIntervalBytes(LOAD_CHECK_BYTES).createMediaSource(load.item)
            return object : WrappingMediaSource(controlled) {
                private val lifecycle = MediaSource.MediaSourceCaller { _, _ -> }

                override fun prepareSourceInternal() {
                    load.extracted = LongRange.EMPTY
                    sdkSource.prepareSource(lifecycle, playerId, bandwidthMeter)
                    super.prepareSourceInternal()
                }

                override fun releaseSourceInternal() {
                    sdkSource.releaseSource(lifecycle)
                    super.releaseSourceInternal()
                }
            }
        }

        fun openSeeking() {
            val pending = synchronized(held) {
                seekable = true
                held.toList().also { held.clear() }
            }
            pending.forEach { (output, seekMap) -> output.seekMap(seekMap) }
        }

        private inner class ControlledDataSource(private val load: Load) : BaseDataSource(false) {
            private val bytes = ByteArrayDataSource(if (lengthMs == RECORDING_MS.toLong()) WAV else wav(lengthMs.toInt()))
            private var position = 0L
            override fun open(dataSpec: DataSpec): Long {
                position = dataSpec.position
                return bytes.open(dataSpec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val failFrom = failFromByte
                if (position >= failFrom) throw FileNotFoundException("recording read failed")
                val allowed = minOf(length.toLong(), 1_000L, failFrom - position).toInt()
                return bytes.read(buffer, offset, allowed).also { if (it > 0) position += it; load.readPosition = position }
            }
            override fun getUri(): Uri? = bytes.uri
            override fun close() = bytes.close()
        }

        private inner class GatedExtractor(private val load: Load) : Extractor {
            private val wav = WavExtractor()
            private var start = 0L
            override fun sniff(input: ExtractorInput): Boolean = wav.sniff(input)
            override fun init(output: ExtractorOutput) = wav.init(object : ExtractorOutput by output {
                override fun seekMap(seekMap: SeekMap) {
                    val gated = synchronized(held) {
                        (!seekable).also { if (it) held += output to seekMap }
                    }
                    output.seekMap(if (gated) SeekMap.Unseekable(if (unknownDuration) C.TIME_UNSET else seekMap.durationUs) else seekMap)
                }
            })
            override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
                wav.read(input, seekPosition).also { load.extracted = start..input.position }

            override fun seek(position: Long, timeUs: Long) {
                load.extracted = LongRange.EMPTY
                start = position
                wav.seek(position, timeUs)
            }
            override fun release() = wav.release()
        }
    }

    /** Takes each audio sample once playback reaches it, so a failed read surfaces as it would. */
    private class ConsumingAudioSink : BaseRenderer(C.TRACK_TYPE_AUDIO) {
        private val formatHolder = FormatHolder()
        private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED)
        private var heldTimeUs: Long? = null
        private var ended = false

        override fun getName() = "ConsumingAudioSink"
        override fun supportsFormat(format: Format): Int = RendererCapabilities.create(
            if (MimeTypes.getTrackType(format.sampleMimeType) == C.TRACK_TYPE_AUDIO) {
                C.FORMAT_HANDLED
            } else {
                C.FORMAT_UNSUPPORTED_TYPE
            },
        )
        override fun isReady() = heldTimeUs != null || isSourceReady
        override fun isEnded() = ended
        override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
            heldTimeUs = null
            ended = false
        }
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            while (true) {
                val timeUs = heldTimeUs ?: run {
                    buffer.clear()
                    when (readSource(formatHolder, buffer, SampleStream.FLAG_OMIT_SAMPLE_DATA)) {
                        C.RESULT_FORMAT_READ -> return@run null
                        C.RESULT_BUFFER_READ -> if (buffer.isEndOfStream) { ended = true; return } else buffer.timeUs
                        else -> return
                    }
                } ?: continue
                if (timeUs > positionUs) {
                    heldTimeUs = timeUs
                    return
                }
                heldTimeUs = null
            }
        }
    }

    private companion object {
        val FIRST = DvrEntryId(1)
        val SECOND = DvrEntryId(2)
        const val ONE_MINUTE = 60_000L
        const val FIVE_MINUTES = 5 * 60_000L
        const val TEN_MINUTES = 10 * 60_000L
        const val TWENTY_MINUTES = 20 * 60_000L
        const val TWENTY_NINE_MINUTES = 29 * 60_000L
        const val FORTY_NINE_MINUTES = 49 * 60_000L
        const val FIFTY_EIGHT_MINUTES = 58 * 60_000L
        const val SIXTY_MINUTES = 60 * 60_000L
        const val RECORDING_MS = 30 * 60_000
        const val WAV_HEADER = 44
        const val LOAD_CHECK_BYTES = 10_000 // 10 s of the recording
        val RECORDING_START: Instant = Instant.fromEpochSeconds(1_700_000_000)
        val TS: ByteArray = requireNotNull(RecordingRecoveryPositionTest::class.java
            .getResourceAsStream("/playback/growing-recording.ts")).use { it.readBytes() }
        val TS_SPLIT: Int = (TS.size / 2 / 188) * 188

        fun wav(lengthMs: Int): ByteArray = java.nio.ByteBuffer.allocate(WAV_HEADER + lengthMs)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + lengthMs); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(1_000); putInt(1_000)
                putShort(1); putShort(8)
                put("data".toByteArray()); putInt(lengthMs)
            }.array()

        val WAV: ByteArray = wav(RECORDING_MS)

        fun byteAt(positionMs: Long) = WAV_HEADER + positionMs

        fun near(expectedMs: Long, actualMs: Long) = actualMs in expectedMs..expectedMs + 10_000

        fun assertNear(expectedMs: Long, actualMs: Long) {
            assertTrue("expected about $expectedMs ms but was $actualMs ms", near(expectedMs, actualMs))
        }

        fun recordings(
            entries: List<DvrEntryId>,
            bookmark: kotlin.time.Duration?,
            state: DvrEntryState = DvrEntryState.COMPLETED,
            progressSupported: Boolean = false,
            files: List<DvrRecordingFile>? = null,
        ) = SessionObservation.create(
            sessionState = SessionState.Ready(
                ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED),
            ),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(Channel.create(ChannelId(1), name = "Channel One")))),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries.map { id ->
                DvrEntry.create(id = id, state = state, title = "Recording $id",
                    channelName = "Recorded Channel", playPosition = bookmark, files = files,
                    folder = if (files != null) emptyList() else null)
            })),
            recordingProgressCapability = if (bookmark != null || progressSupported) {
                RecordingProgressCapability.SUPPORTED
            } else {
                RecordingProgressCapability.UNKNOWN
            },
        )
    }
}
