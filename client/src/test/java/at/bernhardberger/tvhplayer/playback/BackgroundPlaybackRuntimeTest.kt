@file:androidx.media3.common.util.UnstableApi
@file:OptIn(
    at.bernhardberger.tvheadend.sdk.testing.FakePlaybackApi::class,
    at.bernhardberger.tvheadend.sdk.playback.SubscriptionInfrastructureApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
    at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class,
    at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi::class,
)

package at.bernhardberger.tvhplayer.playback
import at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure

import android.app.Application
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.FakeClock
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvheadend.sdk.media3.*
import at.bernhardberger.tvheadend.sdk.playback.*
import at.bernhardberger.tvheadend.sdk.testing.*
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.InMemoryPreferencesDataStore
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.test.*
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackgroundPlaybackRuntimeTest {
    @Test fun keepAndReturnOrdersCommandsAndReacquiresFocusWithoutRetune() {
        keepAndReturnOrdersCommandsAndReacquiresFocusWithoutRetune(simple = false)
        keepAndReturnOrdersCommandsAndReacquiresFocusWithoutRetune(simple = true)
    }

    private fun keepAndReturnOrdersCommandsAndReacquiresFocusWithoutRetune(simple: Boolean) = exercise {
        simpleMode = simple
        simplePauseAndRewind = simple
        runtime.enterPlayerScreen(livePlayerOwner = this)
        live()
        playerListeners.toList().forEach { it.onRenderedFirstFrame() }
        assertTrue(runtime.videoPresentation.value.visible)
        val commands = connection.calls.size
        runtime.onAppBackgrounded()
        await { connection.priorityChanges == listOf(LiveSubscriptionPriority.YIELD) }
        assertFalse(player.playWhenReady)
        assertTrue(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        assertTrue(focus.abandons > 0)
        assertEquals(listOf(ScriptedSubscriptionCall.SPEED, ScriptedSubscriptionCall.PRIORITY), controlCalls(commands))
        scheduler.advanceTimeBy(60_000)
        val resuming = CompletableDeferred<Unit>()
        val finishResume = CompletableDeferred<Unit>()
        beforePriority = { priority ->
            if (priority == LiveSubscriptionPriority.NORMAL) {
                resuming.complete(Unit)
                finishResume.await()
            }
        }
        runtime.onAppForegrounded()
        await { resuming.isCompleted }
        assertNotNull(runtime.videoPresentation.value.channelStartAtMillis)
        beforePriority = {}
        finishResume.complete(Unit)
        await { player.playWhenReady && connection.speeds == listOf(0, 100) }
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD, LiveSubscriptionPriority.NORMAL), connection.priorityChanges)
        assertEquals(listOf(ScriptedSubscriptionCall.SPEED, ScriptedSubscriptionCall.PRIORITY,
            ScriptedSubscriptionCall.PRIORITY, ScriptedSubscriptionCall.SPEED), controlCalls(commands))
        assertEquals(1, connection.subscribeCount)
        assertEquals(2, focus.requests.size)
        assertNull(runtime.backgroundNotice.value)
        scheduler.advanceTimeBy(1_200_000)
        settle()
        assertNotNull(runtime.activeTarget.value)
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 3 }
        scheduler.advanceTimeBy(60_000)
        runtime.onAppForegrounded()
        await { connection.priorityChanges.size == 4 }
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 5 }
        scheduler.advanceTimeBy(1_140_000)
        settle()
        assertNotNull(runtime.activeTarget.value)
        scheduler.advanceTimeBy(60_000)
        await { runtime.activeTarget.value == null }
    }

    @Test fun recordingsReleaseTheirSourceInBackground() = exercise {
        runtime.enterPlayerScreen(livePlayerOwner = this)
        val selection = requireNotNull(currentRecordingPlaybackSelection(session.observation.value, RECORDING))
        val install = scope.async {
            runtime.playRecording(selection, RecordingPlaybackStart.START_OVER)
        }
        await { install.isCompleted }
        val initial = runtime.videoPresentation.value
        assertFalse(initial.resumesReleasedRecording)
        runtime.onAppBackgrounded()
        settle()
        assertNull("background recording must release its source", player.currentMediaItem)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        runtime.onAppForegrounded()
        await { player.currentMediaItem != null && runtime.videoPresentation.value.epoch != initial.epoch }
        assertEquals(AppPlaybackTarget.Recording(RECORDING), runtime.activeTarget.value)
        assertTrue(player.playWhenReady)
        assertTrue("the new epoch identifies the released recording's playing continuation",
            runtime.videoPresentation.value.resumesReleasedRecording)
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)

        val resumedEpoch = runtime.videoPresentation.value.epoch
        val restart = scope.async { runtime.playRecording(selection, RecordingPlaybackStart.RESUME) }
        await { restart.isCompleted }
        val restarted = runtime.videoPresentation.value
        assertNotEquals(resumedEpoch, restarted.epoch)
        assertFalse("a viewer-chosen Resume is a fresh presentation", restarted.resumesReleasedRecording)
        runtime.pause()
        await { !player.playWhenReady }
        runtime.onAppBackgrounded()
        settle()
        assertNull(player.currentMediaItem)
        runtime.onAppForegrounded()
        await { player.currentMediaItem != null && runtime.videoPresentation.value.epoch != restarted.epoch }
        assertFalse(player.playWhenReady)
        assertFalse("a released recording that was paused does not represent a playing continuation",
            runtime.videoPresentation.value.resumesReleasedRecording)
    }

    @Test fun keepingDoesNotEnableAnotherOwnersAudioDisable() = exercise {
        live()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        runtime.onAppForegrounded()
        await { connection.priorityChanges.size == 2 }
        assertTrue(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        val stop = scope.async { runtime.stop() }
        await { stop.isCompleted }
        assertTrue(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
    }

    @Test fun stoppedOrReplacedBackgroundRecordingNeverReopens() {
        for ((replace, discardContinuation) in listOf(false to false, true to false, false to true)) exercise {
            val install = scope.async {
                runtime.playRecording(requireNotNull(currentRecordingPlaybackSelection(session.observation.value, RECORDING)),
                    RecordingPlaybackStart.START_OVER)
            }
            await { install.isCompleted }
            runtime.onAppBackgrounded()
            settle()
            if (replace) {
                live(timeshift = false)
                returnAndRetune()
                assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            } else {
                val stopped = scope.async { if (discardContinuation) coordinator.stop() else runtime.stop() }
                await { stopped.isCompleted }
                runtime.onAppForegrounded()
                settle()
                assertNull("A stopped or discarded continuation must not reopen its source", player.currentMediaItem)
                assertNull(runtime.activeTarget.value)
            }
        }
    }

    @Test fun serverPausedChannelRemainsPausedOnReturn() = exercise {
        settings.setTunnelingEnabled(true)
        live()
        connection.emit(SubscriptionEvent.Speed(0))
        await { !player.playWhenReady }
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val speeds = connection.speeds.toList()
        runtime.onAppForegrounded()
        await { connection.priorityChanges.size == 2 }
        settle()
        assertEquals(speeds, connection.speeds)
        assertFalse(player.playWhenReady)
        assertEquals(1, focus.requests.size)
        val playTransitions = mutableListOf<Boolean>()
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playTransitions += playWhenReady
            }
        })
        val keptItem = player.currentMediaItem
        afterPause = {
            if (player.currentMediaItem !== keptItem && runtime.activeTarget.value != null) {
                afterPause = {}
                scope.launch {
                    await { connection.subscribeCount == 2 }
                    connection.awaitCollectionRegistered()
                    startSubscription()
                }
            }
        }
        player.failAudioTrackInitialization()
        await { !player.trackSelectionParameters.tunnelingRequested }
        settle()
        assertNotSame("paused kept-live refusal must retune without tunneling", keptItem, player.currentMediaItem)
        await { runtime.livePause.value == LivePauseState(LivePauseAvailability.READY, pending = true) }
        playerReady()
        await { connection.speeds.size > speeds.size }
        settle()
        assertEquals(0, connection.speeds.last())
        assertFalse(player.playWhenReady)
        assertFalse(playTransitions.contains(true))
        assertEquals(1, focus.requests.size)
        assertFalse(player.trackSelectionParameters.tunnelingRequested)
    }

    @Test fun expiryUsesVirtualTimeReleasesThenRetunesExactlyOnceWithNotice() = exercise {
        live(timeshiftStatus = false)
        assertNull((liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferFull)
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        scheduler.advanceTimeBy(1_199_999)
        settle()
        assertNotNull(runtime.activeTarget.value)
        scheduler.advanceTimeBy(1)
        await { runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.LIMIT_EXPIRED, runtime.backgroundNotice.value)
        runtime.consumeBackgroundNotice(BackgroundPlaybackNotice.LIMIT_EXPIRED)
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun fullBufferReleasesBeforeTheKeepLimitAndReturnsLikeExpiry() = exercise {
        runtime.enterPlayerScreen(livePlayerOwner = this)
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        scheduler.advanceTimeBy(1_000)
        connection.emit(SubscriptionEvent.Timeshift(1, 0, 0, 120_000_000, 0))
        settle()
        assertNull("full buffer must release the kept channel before the limit", runtime.activeTarget.value)
        await { connection.unsubscribeCount == 1 }
        assertNull(runtime.backgroundNotice.value)
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.LIMIT_EXPIRED, runtime.backgroundNotice.value)
        assertNotNull(runtime.videoPresentation.value.channelStartAtMillis)
        playerListeners.toList().forEach { it.onRenderedFirstFrame() }
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        scheduler.advanceTimeBy(1_200_000)
        settle()
        assertNotNull(runtime.activeTarget.value)
        assertEquals(2, connection.subscribeCount)
    }

    @Test fun bufferAlreadyFullWhenLeavingReleasesImmediately() = exercise {
        live()
        connection.emit(SubscriptionEvent.Timeshift(1, 0, 0, 120_000_000, 100))
        await { (liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferFull == true }
        assertNotNull(runtime.activeTarget.value) // Full status alone does not stop foreground TV.
        assertTrue(player.playWhenReady)
        assertTrue(connection.priorityChanges.isEmpty())
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        settle()
        assertNull("already full buffer must not keep the channel", runtime.activeTarget.value)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.LIMIT_EXPIRED, runtime.backgroundNotice.value)
    }

    @Test fun unavailableTimeshiftWhileKeptReleasesBeforeTheLimit() {
        for (duringAdmission in listOf(false, true)) exercise {
            live()
            if (duringAdmission) beforePriority = {
                connection.completeStreams()
                await { liveObservation()?.timeshiftState == LiveTimeshiftState.Unavailable }
            }
            runtime.onAppBackgrounded()
            if (duringAdmission) await { runtime.activeTarget.value == null }
            else {
                await { connection.priorityChanges.size == 1 }
                connection.completeStreams()
            }
            settle()
            assertNull("lost timeshift must release the kept channel", runtime.activeTarget.value)
            beforePriority = {}
            returnAndRetune()
            assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
        }
    }

    @Test fun standbyReleasesWithoutNoticeAndNoninteractiveBackgroundNeverYields() = exercise {
        runtime.enterPlayerScreen(livePlayerOwner = this, appInitiated = true)
        live()
        val start = runtime.videoPresentation.value.channelStartAtMillis
        val guardedLoss = scope.async { runtime.stopAfterLoss(unlessChannelStarting = true) }
        await { guardedLoss.isCompleted }
        assertNull(guardedLoss.await())
        assertNotNull(runtime.activeTarget.value)
        assertEquals(start, runtime.videoPresentation.value.channelStartAtMillis)
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        runtime.onDeviceStandby()
        await { runtime.activeTarget.value == null }
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        returnAndRetune()
        assertNotNull(runtime.videoPresentation.value.channelStartAtMillis)
        assertNull(runtime.backgroundNotice.value)
        runtime.onAppBackgrounded(interactive = false)
        await { runtime.activeTarget.value == null }
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
    }

    @Test fun aClosedLiveSurfaceCannotBeRestartedByAQueuedForegroundReturn() = exercise {
        val owner = Any()
        runtime.enterPlayerScreen(owner)
        live()
        runtime.onAppBackgrounded(interactive = false)
        await { runtime.activeTarget.value == null }
        val release = holdCommands()
        runtime.onAppForegrounded()
        runtime.onLivePlayerClosed(owner)
        release.complete(Unit)
        await { connection.subscribeCount == 2 }
        settle()
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
    }

    @Test fun foregroundPlaybackWithoutALiveSurfaceCreatesNoChannelStart() = exercise {
        live()
        runtime.onAppBackgrounded(interactive = false)
        await { runtime.activeTarget.value == null }
        returnAndRetune()
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
    }

    @Test fun closingAnOlderSurfaceCannotWithdrawItsReplacementAndStopEndsTheStart() = exercise {
        val older = Any()
        val current = Any()
        runtime.enterPlayerScreen(older, appInitiated = true)
        runtime.enterPlayerScreen(current, appInitiated = true)
        val start = runtime.videoPresentation.value.channelStartAtMillis
        assertNotNull(start)
        runtime.onLivePlayerClosed(older)
        assertEquals(start, runtime.videoPresentation.value.channelStartAtMillis)
        runtime.onLivePlayerClosed(current)
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        runtime.enterPlayerScreen(current, appInitiated = true)
        val stop = scope.async { runtime.stop() }
        await { stop.isCompleted }
        assertNull(runtime.videoPresentation.value.channelStartAtMillis)
    }

    @Test fun cancelledStartsKeepTheirSurfaceWaitUntilItCloses() {
        for (queueAnother in listOf(false, true)) exercise {
            val owner = Any()
            runtime.enterPlayerScreen(owner, appInitiated = true)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            beforeSettingsRead = { entered.complete(Unit); release.await() }
            val start = scope.async {
                runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(1))))
            }
            await { entered.isCompleted }
            // The second start is cancelled before admission; its cleanup runs after the first's.
            val queued = if (queueAnother) scope.async {
                runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(1))))
            } else null
            scheduler.runCurrent()
            queued?.cancel()
            start.cancel()
            await { start.isCompleted && queued?.isCompleted != false }
            settle()
            assertNull(runtime.activeTarget.value)
            assertNotNull(runtime.videoPresentation.value.channelStartAtMillis)
            runtime.onLivePlayerClosed(owner)
            assertNull(runtime.videoPresentation.value.channelStartAtMillis)
        }
    }

    @Test fun rejectedPauseAndUnsupportedYieldReleaseWithoutNotice() = exercise {
        for (rejectPause in listOf(true, false)) {
            live()
            if (rejectPause) connection.scriptSpeed(SubscriptionOperationResult.Failed(TvheadendFailure.SERVER_REJECTED))
            else {
                connection.scriptSpeed(SubscriptionOperationResult.Ok(Unit))
                connection.scriptPriority(SubscriptionOperationResult.Failed(TvheadendFailure.NOT_SUPPORTED))
            }
            val priorities = connection.priorityChanges.size
            runtime.onAppBackgrounded()
            await { runtime.activeTarget.value == null }
            assertEquals(priorities + if (rejectPause) 0 else 1, connection.priorityChanges.size)
            assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
            returnAndRetune()
            assertNull(runtime.backgroundNotice.value)
        }
    }

    @Test fun offAndNoTimeshiftKeepLegacyStopBehaviour() = exercise {
        for (timeshift in listOf(true, false)) {
            settings.setKeepChannelMinutes(if (timeshift) 0 else 20)
            live(timeshift = timeshift)
            runtime.onAppBackgrounded()
            await { runtime.activeTarget.value == null }
            returnAndRetune()
            assertNull(runtime.backgroundNotice.value)
        }
        assertTrue(connection.priorityChanges.isEmpty())
    }

    @Test fun serverStopReleasesKeptTunerAndDoesNotRecoverInBackground() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.STATUS_REPORTED, SubscriptionIssue.SUBSCRIPTION_OVERRIDDEN))
        await { runtime.activeTarget.value == null }
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        scheduler.advanceTimeBy(120_000)
        settle()
        assertEquals(1, connection.subscribeCount)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
    }

    @Test fun issueLessServerStopReleasesKeptTargetOnceWithInterruptedNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        settle() // The keep is fully admitted; the stop reaches the observation check.
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { runtime.activeTarget.value == null }
        scheduler.advanceTimeBy(1_200_000)
        settle()
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
        runtime.consumeBackgroundNotice(BackgroundPlaybackNotice.INTERRUPTED)
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun serverStopWhileTheKeepYieldsReleasesWithInterruptedNotice() = exercise {
        live()
        val yielding = CompletableDeferred<Unit>()
        val finishYield = CompletableDeferred<Unit>()
        beforePriority = {
            yielding.complete(Unit)
            finishYield.await()
        }
        runtime.onAppBackgrounded()
        await { yielding.isCompleted }
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle()
        beforePriority = {}
        finishYield.complete(Unit)
        await { runtime.activeTarget.value == null }
        settle()
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
    }

    @Test fun serverStopBeforeBackgroundingReleasesSilentlyAndRetunesOnReturn() = exercise {
        live()
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        runtime.onAppBackgrounded()
        // The stopped stream refuses the keep's pause; the viewer already saw the interruption.
        await { runtime.activeTarget.value == null }
        scheduler.advanceTimeBy(1_200_000)
        settle()
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertTrue(connection.priorityChanges.isEmpty())
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun stopThatRestartsBeforeTheQueuedCheckStillReleasesWithInterruptedNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val release = holdCommands()
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle() // The loss check is queued behind the held command.
        startSubscription()
        await { liveObservation()?.let { !it.serverStopped && it.timeshiftState is LiveTimeshiftState.Available } == true }
        connection.emit(SubscriptionEvent.Timeshift(1, 0, 0, 120_000_000, 0))
        await { (liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferFull == true }
        settle() // A later full buffer must not replace the recorded interruption.
        release.complete(Unit)
        // The restart discarded the kept timeshift: the recorded stop still ends the keep.
        await { runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
    }

    @Test fun stopThatRestartsWhileAnEarlierObservationWaitsStillReleasesWithInterruptedNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val release = holdCommands()
        // An observation that arrives during the command waits behind it with its own check.
        connection.emit(SubscriptionEvent.Timeshift(0, 0, 0, 60_000_000, 100))
        await { (liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferedDuration == 1.minutes }
        settle()
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle()
        startSubscription()
        await { liveObservation()?.let { !it.serverStopped && it.timeshiftState is LiveTimeshiftState.Available } == true }
        release.complete(Unit)
        await { runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
    }

    @Test fun restartBeforeTheReplacementPeriodBindsStillReleasesWithInterruptedNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val release = holdCommands()
        // Holding the playback thread keeps the replacement period from binding.
        val playbackHeld = java.util.concurrent.CountDownLatch(1)
        val playbackBlocked = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(player.playbackLooper).post { playbackBlocked.countDown(); playbackHeld.await() }
        try {
            // The real playback thread must be held before the replacement can bind its period.
            driver.await("playback thread held before period bind") { playbackBlocked.count == 0L }
            connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
            driver.awaitCurrent("stopped while playback thread held") {
                liveObservation()?.let { it.serverStopped && it.timeshiftState == LiveTimeshiftState.Unavailable } == true
            }
            scheduler.runCurrent() // The loss check is queued behind the held command; playback is held too.
            startSubscription()
            // Started clears the flag before any period is bound to the restarted stream.
            driver.awaitCurrent("replacement still unbound") {
                liveObservation()?.let { !it.serverStopped && it.timeshiftState == LiveTimeshiftState.Unavailable } == true
            }
        } finally {
            playbackHeld.countDown()
        }
        await { liveObservation()?.let { !it.serverStopped && it.timeshiftState is LiveTimeshiftState.Available } == true }
        release.complete(Unit)
        await { runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
    }

    @Test fun stopWhoseSubscriptionEndsBeforeTheQueuedCheckStillReleasesWithInterruptedNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val release = holdCommands()
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle() // The loss check is queued behind the held command.
        connection.completeStreams()
        // Ending the subscription clears the flag without a restart.
        await { liveObservation()?.let { !it.serverStopped && it.timeshiftState !is LiveTimeshiftState.Available } == true }
        release.complete(Unit)
        await { runtime.activeTarget.value == null }
        scheduler.advanceTimeBy(1_200_000)
        settle()
        assertEquals(1, connection.subscribeCount)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
        returnAndRetune()
        assertEquals(2, connection.subscribeCount)
        assertEquals(BackgroundPlaybackNotice.INTERRUPTED, runtime.backgroundNotice.value)
    }

    @Test fun returnQueuedBeforeTheStopCheckRetunesWithInterruptedNotice() {
        val cases = listOf(
            BackgroundPlaybackNotice.INTERRUPTED to false,
            BackgroundPlaybackNotice.LIMIT_EXPIRED to true,
            BackgroundPlaybackNotice.LIMIT_EXPIRED to false,
            BackgroundPlaybackNotice.TUNER_LOST to false,
        )
        for ((notice, paused) in cases) exercise {
            live()
            if (paused) {
                player.pause()
                settle()
            }
            runtime.onAppBackgrounded()
            await { connection.priorityChanges.size == 1 }
            settle()
            val release = holdCommands()
            runtime.onAppForegrounded()
            settle() // The return queues before the loss check.
            when (notice) {
                BackgroundPlaybackNotice.LIMIT_EXPIRED -> {
                    connection.emit(SubscriptionEvent.Timeshift(1, 0, 0, 120_000_000, 0))
                    await { (liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferFull == true }
                }
                BackgroundPlaybackNotice.TUNER_LOST -> {
                    connection.completeStreams()
                    await { liveObservation()?.timeshiftState == LiveTimeshiftState.Unavailable }
                }
                else -> {
                    connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
                    await { liveObservation()?.serverStopped == true }
                }
            }
            settle()
            release.complete(Unit)
            await { connection.subscribeCount == 2 }
            connection.awaitCollectionRegistered()
            startSubscription()
            await { runtime.activeTarget.value != null && player.playWhenReady }
            settle()
            assertEquals(2, connection.subscribeCount)
            await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
            assertEquals(notice, runtime.backgroundNotice.value)
        }
    }

    @Test fun explicitStopQueuedBeforeTheStopCheckLeavesNoNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        val release = holdCommands()
        val stopped = scope.async { runtime.stop() }
        settle() // The user's Stop queues first.
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle()
        release.complete(Unit)
        await { stopped.isCompleted }
        settle()
        runtime.onAppForegrounded()
        settle()
        assertNull(runtime.activeTarget.value)
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun replacementQueuedBeforeTheStopCheckIsNotReleasedForTheOldTarget() {
        for (bufferFull in listOf(false, true)) exercise {
            live()
            runtime.onAppBackgrounded()
            await { connection.priorityChanges.size == 1 }
            val release = holdCommands()
            connection.scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, 120)))
            val replacement = scope.async {
                runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(2))))
            }
            settle() // The replacement queues first.
            if (bufferFull) {
                connection.emit(SubscriptionEvent.Timeshift(1, 0, 0, 120_000_000, 0))
                await { (liveObservation()?.timeshiftState as? LiveTimeshiftState.Available)?.bufferFull == true }
            } else {
                connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
                await { liveObservation()?.serverStopped == true }
            }
            settle()
            release.complete(Unit)
            // The replacement runs first: it tunes channel 2 and, being in the background, releases it
            // without a keep. The old target's check then finds a new epoch and does nothing.
            await { replacement.isCompleted }
            settle()
            // Whether the SDK opened channel 2's subscription before that release depends on the
            // player's playback thread (4 of 40 probe runs did not); every opened one is closed.
            await { runtime.activeTarget.value == null && connection.subscribeCount == connection.unsubscribeCount }
            assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
            assertNull(runtime.backgroundNotice.value)
            returnAndRetune()
            assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
            assertNull(runtime.backgroundNotice.value)
            runtime.onAppBackgrounded()
            await { connection.priorityChanges.size == 2 }
            scheduler.advanceTimeBy(1_000)
            settle()
            assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        }
    }

    @Test fun detachDuringTheStopCheckReleasesNothing() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        holdCommands()
        connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
        await { liveObservation()?.serverStopped == true }
        settle()
        val detach = scope.async { runtime.detach() }
        await { detach.isCompleted }
        settle()
        assertEquals(0, connection.unsubscribeCount)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun recoveryRequestWhileKeptReleasesInsteadOfRetuning() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
        await { runtime.activeTarget.value == null }
        scheduler.advanceTimeBy(120_000)
        settle()
        assertEquals(1, connection.subscribeCount)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
    }

    @Test fun foregroundQueuedBehindBackgroundRestoresAndOldFocusCannotResumeKeptTarget() = exercise {
        live()
        val oldFocus = focus.requests.last()
        runtime.onAppBackgrounded()
        runtime.onAppForegrounded()
        await { connection.priorityChanges.size == 2 && player.playWhenReady }
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 3 }
        oldFocus(AudioInterruption.GAIN)
        settle()
        assertFalse(player.playWhenReady)
        assertEquals(1, connection.subscribeCount)
    }

    @Test fun deniedForegroundFocusKeepsPausedUntilExplicitResumeIsGranted() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        focus.granted = false
        runtime.onAppForegrounded()
        await { focus.requestCount == 2 }
        settle()
        assertFalse(player.playWhenReady)
        assertFalse(connection.speeds.contains(100))
        assertNull(focus.callback)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD, LiveSubscriptionPriority.NORMAL), connection.priorityChanges)
        assertEquals(1, connection.subscribeCount)
        focus.granted = true
        val resume = scope.async { runtime.resumeTimeshift() }
        await { resume.isCompleted && player.playWhenReady }
        assertEquals(TimeshiftCommandResult.ACCEPTED, resume.await())
        assertEquals(3, focus.requestCount)
        assertEquals(1, connection.speeds.count { it == 100 })
        assertEquals(100, connection.speeds.last())
        assertEquals(1, connection.subscribeCount)
    }

    @Test fun interruptionMuteOnReturnOutlivesTheKeptAudioDisable() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        focus.granted = false
        // Focus denial cannot establish its server hold: video consumes muted instead.
        connection.scriptSpeed(SubscriptionOperationResult.Failed(TvheadendFailure.SERVER_REJECTED))
        runtime.onAppForegrounded()
        await { focus.requestCount == 2 && player.playWhenReady }
        assertTrue(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        focus.granted = true
        val resume = scope.async { runtime.resumeTimeshift() }
        await { resume.isCompleted }
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        assertEquals(1, connection.subscribeCount)
    }

    @Test fun rejectedNormalPriorityRetunesOnceRatherThanResumingYieldedTarget() = exercise {
        runtime.enterPlayerScreen(livePlayerOwner = this)
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        var resumeStart: Long? = null
        beforePriority = { priority ->
            if (priority == LiveSubscriptionPriority.NORMAL) {
                resumeStart = runtime.videoPresentation.value.channelStartAtMillis
            }
        }
        connection.scriptPriority(SubscriptionOperationResult.Failed(TvheadendFailure.NOT_SUPPORTED))
        returnAndRetune()
        assertEquals(resumeStart, runtime.videoPresentation.value.channelStartAtMillis)
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
        assertTrue(player.playWhenReady)
        assertEquals(2, focus.requestCount)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun unavailableReplacementPauseStopsWithoutFocusOrAutoplayDespiteNormalSpeedObservation() {
        for (serverStopped in listOf(false, true)) exercise {
            live()
            connection.emit(SubscriptionEvent.Speed(0))
            await { !player.playWhenReady }
            runtime.onAppBackgrounded()
            await { connection.priorityChanges.size == 1 }
            val playTransitions = mutableListOf<Boolean>()
            player.addListener(object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    playTransitions += playWhenReady
                }
            })
            connection.scriptPriority(SubscriptionOperationResult.Failed(TvheadendFailure.NOT_SUPPORTED))
            // The fresh subscription has no timeshift grant: pause must fail closed, not
            // treat a locally paused player as evidence that the server accepted it.
            connection.scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, 0)))
            // The replacement is paused as soon as it is installed. Answer its subscription in scope,
            // allowing the manager on the test scheduler to run after this pause callback returns.
            val previousMediaItem = player.currentMediaItem
            afterPause = {
                if (player.currentMediaItem !== previousMediaItem && runtime.activeTarget.value != null) {
                    afterPause = {}
                    scope.launch {
                        await { connection.subscribeCount == 2 }
                        connection.awaitCollectionRegistered()
                        startSubscription()
                        connection.emit(SubscriptionEvent.Speed(100))
                        if (serverStopped) connection.emit(SubscriptionEvent.Stopped(SubscriptionCondition.NO_DETAIL, null))
                    }
                }
            }
            runtime.onAppForegrounded()
            // The paused replacement waits for its grant; reaching READY without one decides it.
            await { runtime.livePause.value == LivePauseState(LivePauseAvailability.STARTING, pending = true) }
            assertNull(runtime.backgroundNotice.value)
            playerListeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_READY) }
            val expectedNotice = if (serverStopped) BackgroundPlaybackNotice.INTERRUPTED else BackgroundPlaybackNotice.TUNER_LOST
            await { runtime.backgroundNotice.value == expectedNotice }
            settle()
            assertNull(runtime.activeTarget.value)
            assertFalse(player.playWhenReady)
            assertFalse(playTransitions.contains(true))
            assertEquals(1, focus.requestCount)
            assertEquals(2, connection.subscribeCount)
            runtime.onAppForegrounded()
            settle()
            assertEquals(2, connection.subscribeCount)
        }
    }

    @Test fun acceptedReplacementPauseKeepsRetunedChannelPausedWithoutFocusOrNotice() = exercise {
        live()
        connection.emit(SubscriptionEvent.Speed(0))
        await { !player.playWhenReady }
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        connection.scriptPriority(SubscriptionOperationResult.Failed(TvheadendFailure.NOT_SUPPORTED))
        // Make the real SDK grant available before the replacement pause, rather than
        // exercising the sibling test's Pending/unavailable fail-closed path.
        val previousMediaItem = player.currentMediaItem
        afterPause = {
            if (player.currentMediaItem !== previousMediaItem && runtime.activeTarget.value != null) {
                afterPause = {}
                scope.launch {
                    await { connection.subscribeCount == 2 }
                    connection.awaitCollectionRegistered()
                    startSubscription()
                    await { (runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active)
                        ?.timeshiftState is LiveTimeshiftState.Available }
                }
            }
        }
        val speeds = connection.speeds.size
        runtime.onAppForegrounded()
        // The server pause waits for the replacement's first picture.
        await { runtime.livePause.value == LivePauseState(LivePauseAvailability.READY, pending = true) }
        assertEquals(speeds, connection.speeds.size)
        playerReady()
        await { connection.speeds.size > speeds }
        settle()
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
        assertFalse(player.playWhenReady)
        assertEquals(0, connection.speeds.last())
        assertEquals(2, connection.subscribeCount)
        assertEquals(1, focus.requestCount)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun recoveryQueuedAfterBackgroundBehindLongCommandReleasesKeptTarget() = exercise {
        live()
        val resumeEntered = CompletableDeferred<Unit>()
        val finishResume = CompletableDeferred<Unit>()
        beforeSpeed = { speed ->
            if (speed == 100) {
                resumeEntered.complete(Unit)
                finishResume.await()
            }
        }
        val resume = scope.async { runtime.resumeTimeshift() }
        await { resumeEntered.isCompleted }
        runtime.onAppBackgrounded()
        scheduler.runCurrent() // Background queues for the occupied command lock first.
        runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
        scheduler.runCurrent() // Recovery is queued, but not yet admitted.
        finishResume.complete(Unit)
        await { resume.isCompleted && runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
    }

    @Test fun stoppedAdmittedRecoveryCannotCancelNextTargetsQueuedRecovery() = exercise {
        live()
        runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
        await { connection.subscribeCount == 2 }
        connection.awaitCollectionRegistered()
        startSubscription()
        await { player.playWhenReady }
        runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
        await { (runtime.state.value as? AppPlaybackState.Recovering)?.retryDelayMillis == 2_000L }
        // Retires the admitted recovery while it waits for its backoff.
        val stopped = scope.async { runtime.stop() }
        await { stopped.isCompleted }
        live(channel = 2)
        val subscriptions = connection.subscribeCount
        val resumeEntered = CompletableDeferred<Unit>()
        val finishResume = CompletableDeferred<Unit>()
        beforeSpeed = { speed ->
            if (speed == 100) {
                resumeEntered.complete(Unit)
                finishResume.await()
            }
        }
        val resume = scope.async { runtime.resumeTimeshift() }
        await { resumeEntered.isCompleted }
        runtime.onAppBackgrounded()
        scheduler.runCurrent()
        runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
        scheduler.runCurrent()
        finishResume.complete(Unit)
        await { resume.isCompleted && runtime.activeTarget.value == null }
        assertEquals(subscriptions, connection.subscribeCount)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
        assertEquals(subscriptions + 1, connection.subscribeCount)
    }

    @Test fun rejectedServerResumeRetunesOnceWithTunerLostNotice() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        connection.scriptSpeed(SubscriptionOperationResult.Failed(TvheadendFailure.SERVER_REJECTED))
        returnAndRetune()
        await { runtime.backgroundNotice.value == BackgroundPlaybackNotice.TUNER_LOST }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD, LiveSubscriptionPriority.NORMAL), connection.priorityChanges)
        assertEquals(1, connection.speeds.count { it == 100 })
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
    }

    @Test fun unsupportedServerResumeIsNotMistakenForFocusDenial() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        connection.scriptSpeed(SubscriptionOperationResult.Failed(TvheadendFailure.NOT_SUPPORTED))
        returnAndRetune()
        await { runtime.backgroundNotice.value == BackgroundPlaybackNotice.TUNER_LOST }
        assertTrue(player.playWhenReady)
        runtime.onAppForegrounded()
        settle()
        assertEquals(2, connection.subscribeCount)
        live(channel = 2)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun backgroundReleasesAdmittedRecoveryAndRetunesOnlyOnForeground() =
        exercise {
        for (returnBeforeBackoff in listOf(false, true)) {
            live()
            val initialSubscriptions = connection.subscribeCount
            runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
            await { connection.subscribeCount == initialSubscriptions + 1 }
            connection.awaitCollectionRegistered()
            startSubscription()
            await { player.playWhenReady }
            connection.emit(SubscriptionEvent.Timeshift(0, 0, 0, 120_000_000, 100))
            await { (runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active)?.timeshiftState is LiveTimeshiftState.Available }
            runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
            await { (runtime.state.value as? AppPlaybackState.Recovering)?.retryDelayMillis == 2_000L }
            val priorities = connection.priorityChanges.size
            runtime.onAppBackgrounded()
            await { runtime.activeTarget.value == null }
            assertEquals(priorities, connection.priorityChanges.size)
            if (!returnBeforeBackoff) {
                scheduler.advanceTimeBy(2_001)
                settle()
                assertFalse(player.playWhenReady)
                assertEquals(initialSubscriptions + 1, connection.subscribeCount)
            }
            returnAndRetune()
            assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
            scheduler.advanceTimeBy(2_001)
            settle()
            assertEquals(initialSubscriptions + 2, connection.subscribeCount)
            assertNotNull(runtime.activeTarget.value)
        }
    }

    @Test fun simpleHomeAndStandbyReleaseTheTunerAndRetuneSilently() = exercise {
        simpleMode = true
        for (interactive in listOf(true, false)) {
            live(timeshift = false)
            val initialSubscriptions = connection.subscribeCount
            runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED)
            await { runtime.state.value is AppPlaybackState.Failed }
            val priorities = connection.priorityChanges.size
            runtime.onAppBackgrounded(interactive = interactive)
            settle()
            assertNull(runtime.activeTarget.value)
            assertEquals(priorities, connection.priorityChanges.size)
            scheduler.advanceTimeBy(2_001)
            settle()
            assertEquals(initialSubscriptions, connection.subscribeCount)
            returnAndRetune()
            assertEquals(initialSubscriptions + 1, connection.subscribeCount)
            assertNull(runtime.backgroundNotice.value)
        }

        val requested = requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(2)))
        session.scriptLivePlaybackFailure(PlaybackBindingResult.TargetUnavailable)
        val rejected = scope.async { runtime.playLive(requested) }
        await { rejected.isCompleted }
        runtime.onAppBackgrounded(interactive = false)
        settle()
        allowLiveBinding()
        returnAndRetune()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun recoveryRaisedDuringInstallationIsNotDiscardedByThePublishedEpoch() = exercise {
        live(timeshift = false, beforeStart = { runtime.onRecoveryRequired(PlaybackRecoveryReason.LIVE_ENDED) })
        await { connection.subscribeCount == 2 }
        connection.awaitCollectionRegistered()
        startSubscription()
        await { player.playWhenReady }
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
    }

    @Test fun existingSubscriptionIssueReleasesWithoutWaitingForAnotherObservation() = exercise {
        live()
        connection.emit(SubscriptionEvent.Status(SubscriptionCondition.STATUS_REPORTED, SubscriptionIssue.NO_FREE_ADAPTER))
        await { (runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active)?.subscriptionIssue != null }
        runtime.onAppBackgrounded()
        await { runtime.activeTarget.value == null }
        assertEquals(1, connection.subscribeCount)
        returnAndRetune()
        assertEquals(BackgroundPlaybackNotice.TUNER_LOST, runtime.backgroundNotice.value)
    }

    @Test fun explicitStopCancelsTimerAndPendingRetune() {
        for (expired in listOf(false, true)) exercise {
            live()
            runtime.onAppBackgrounded()
            await { connection.priorityChanges.size == 1 }
            if (expired) {
                scheduler.advanceTimeBy(1_200_000)
                await { runtime.activeTarget.value == null }
                returnAndRetune()
                assertEquals(BackgroundPlaybackNotice.LIMIT_EXPIRED, runtime.backgroundNotice.value)
                runtime.onAppBackgrounded()
                await { connection.priorityChanges.size == 2 }
                runtime.onDeviceStandby()
                await { runtime.activeTarget.value == null }
            }
            val subscriptions = connection.subscribeCount
            val stopped = scope.async { runtime.stop() }
            await { stopped.isCompleted }
            assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
            assertNull(runtime.backgroundNotice.value)
            scheduler.advanceTimeBy(1_200_000)
            runtime.onAppForegrounded()
            settle()
            assertEquals(subscriptions, connection.subscribeCount)
            assertNull(runtime.activeTarget.value)
            assertNull(runtime.backgroundNotice.value)
        }
    }

    @Test fun replacementDropsOldTimerAndDoesNotResumeOldChannel() = exercise {
        live()
        runtime.onAppBackgrounded()
        await { connection.priorityChanges.size == 1 }
        live(channel = 2, timeshift = false)
        assertNull(runtime.activeTarget.value) // New background target uses the legacy release path.
        assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)
        scheduler.advanceTimeBy(1_200_000)
        returnAndRetune()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun simpleWakeRetuneCannotBindAfterANewerChannelChoice() = exercise {
        simpleMode = true
        live(timeshift = false)
        runtime.onAppBackgrounded(interactive = false)
        await { runtime.activeTarget.value == null }
        val readingSettings = CompletableDeferred<Unit>()
        val finishSettings = CompletableDeferred<Unit>()
        beforeSettingsRead = { readingSettings.complete(Unit); finishSettings.await() }
        var wakeBindings = 0
        beforeLiveBinding = { wakeBindings++ }
        runtime.onAppForegrounded()
        await { readingSettings.isCompleted }
        runtime.notePlaybackIntent().also(runtime::noteLiveSelection)
        finishSettings.complete(Unit)
        settle()
        assertEquals(0, wakeBindings)
        assertNull(runtime.activeTarget.value)
        beforeSettingsRead = {}
        live(channel = 2, timeshift = false)
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
    }

    @Test fun zapNotedBeforeBackgroundIsNotPreemptedByRetuningTheStoppedChannel() = exercise {
        settings.setKeepChannelMinutes(0)
        live()
        // CH+ accepted channel 2 (its start still settling) just before Home.
        runtime.notePlaybackIntent()
        runtime.onAppBackgrounded(interactive = true)
        await { runtime.activeTarget.value == null }
        runtime.onAppForegrounded()
        settle()
        assertEquals(1, connection.subscribeCount)
        assertNull(runtime.activeTarget.value)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun zapNotedBeforeBackgroundReleasesTheKeptChannelOnReturn() = exercise {
        live()
        runtime.notePlaybackIntent()
        runtime.onAppBackgrounded(interactive = true)
        await { connection.priorityChanges == listOf(LiveSubscriptionPriority.YIELD) }
        runtime.onAppForegrounded()
        await { runtime.activeTarget.value == null }
        settle()
        assertEquals(1, connection.subscribeCount)
        await("exactly one subscription unsubscribed") { connection.unsubscribeCount == 1 }
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
        assertNull(runtime.backgroundNotice.value)
    }

    @Test fun warmEntryThatAdoptedThePlayingChannelStillResumesIt() {
        for (simple in listOf(false, true)) exercise {
            simpleMode = simple
            settings.setKeepChannelMinutes(0)
            live(timeshift = !simple)
            cancelZapBeforeCommit()
            runtime.notePlaybackIntentServed(runtime.notePlaybackIntent())
            runtime.onAppBackgrounded(interactive = true)
            await { runtime.activeTarget.value == null }
            returnAndRetune()
            assertEquals("Simple mode=$simple", AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            assertEquals(2, connection.subscribeCount)
        }
    }

    @Test fun zapCancelledBeforeItCommitsDoesNotRetuneTheStoppedChannelOnReturn() = exercise {
        settings.setKeepChannelMinutes(0)
        live()
        cancelZapBeforeCommit()
        runtime.onAppBackgrounded(interactive = true)
        await { runtime.activeTarget.value == null }
        runtime.onAppForegrounded()
        settle()
        // Channel 1 does not serve the zap's intent: the screen, not the return, tunes channel 2.
        assertEquals(1, connection.subscribeCount)
        assertNull(runtime.activeTarget.value)
    }

    @Test fun zapCancelledBeforeItCommitsReleasesTheKeptChannelOnReturn() = exercise {
        live()
        cancelZapBeforeCommit()
        runtime.onAppBackgrounded(interactive = true)
        await { connection.priorityChanges == listOf(LiveSubscriptionPriority.YIELD) }
        runtime.onAppForegrounded()
        await { runtime.activeTarget.value == null }
        settle()
        assertEquals(listOf(LiveSubscriptionPriority.YIELD), connection.priorityChanges)
    }

    /** Channel 2's admitted start is cancelled (Home) before its target commits; channel 1 stays. */
    private suspend fun Fixture.cancelZapBeforeCommit() {
        val held = CompletableDeferred<Unit>()
        val admitted = CompletableDeferred<Unit>()
        beforeSettingsRead = { admitted.complete(Unit); held.await() }
        val zap = scope.launch {
            runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(2))),
                runtime.notePlaybackIntent())
        }
        await { admitted.isCompleted }
        zap.cancel()
        await { zap.isCompleted }
        beforeSettingsRead = {}
        held.complete(Unit)
        settle()
        assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
        assertEquals(1, connection.subscribeCount)
    }

    @Test fun backgroundDropsAPauseHeldForAPendingChannelChange() = exercise {
        live()
        runtime.notePlaybackIntent().also(runtime::noteLiveSelection)
        assertNull(runtime.pauseTimeshiftPlayback())
        assertTrue(runtime.livePause.value.pending)

        runtime.onAppBackgrounded()
        await { !runtime.livePause.value.pending }
        // In the background a Pause is no longer held for the channel.
        val pause = scope.async { runtime.pauseTimeshiftPlayback() }
        await { pause.isCompleted }
        assertEquals(TimeshiftCommandResult.UNAVAILABLE, pause.await())
        assertFalse(runtime.livePause.value.pending)
    }

    @Test fun detachDropsAPauseHeldForAPendingChannelChange() = exercise {
        live()
        runtime.notePlaybackIntent().also(runtime::noteLiveSelection)
        assertNull(runtime.pauseTimeshiftPlayback())
        assertTrue(runtime.livePause.value.pending)

        val detach = scope.async { runtime.detach() }
        await { detach.isCompleted }
        assertFalse(runtime.livePause.value.pending)
        assertEquals(TimeshiftCommandResult.SHUT_DOWN, runtime.pauseTimeshiftPlayback())
        assertEquals(emptyList<Int>(), connection.speeds)
    }

    private fun Fixture.liveObservation() = runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active

    /** Holds the command serializer inside a settings apply until the returned gate completes. */
    private suspend fun Fixture.holdCommands(): CompletableDeferred<Unit> {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        beforeSettingsRead = { if (entered.complete(Unit)) release.await() }
        settings.setKeepChannelMinutes(30)
        await { entered.isCompleted }
        return release
    }

    @Test fun theDeclaredFrameDurationIsRequestedAndForgottenForRadioAndStop() = exercise {
        // Media3 never votes on the surface: the app's request is the only one.
        assertEquals(androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF, player.videoChangeFrameRateStrategy)
        live(frameDurationUs = 40_000L)
        await { runtime.frameRate.requested.value.rate == 50f }
        assertEquals(40.milliseconds, runtime.frameRate.declared.value)
        // Frames are measured for the stats only.
        renderFrames(spacingUs = 20_000L)
        assertEquals(50f, runtime.frameRate.requested.value.rate)

        // The same target's known tracks turn out audio-only (radio): nothing to ask for.
        playerListeners.toList().forEach { it.onTracksChanged(audioOnlyTracks()) }
        assertNull(runtime.frameRate.requested.value.rate)
        // Video again under the unchanged declaration: the request returns without a new value.
        playerListeners.toList().forEach { it.onTracksChanged(videoTracks()) }
        assertEquals(50f, runtime.frameRate.requested.value.rate)

        val stopped = scope.async { runtime.stop() }
        await { stopped.isCompleted }
        assertNull(runtime.frameRate.requested.value.rate)
        live(frameDurationUs = 40_000L)
        await { runtime.frameRate.requested.value.rate == 50f }
        val replacement = androidx.media3.common.MediaItem.fromUri("file:///replacement")
        player.setMediaItem(replacement)
        player.play()
        await { runtime.activeTarget.value == null }
        assertEquals(SurfaceFrameRateRequest(), runtime.frameRate.requested.value)
        assertNull(runtime.frameRate.declared.value)
        assertEquals(replacement, player.currentMediaItem)
    }

    @Test fun detachStopsTheDeclarationsAndForgetsTheRequest() {
        for (duringInstall in listOf(false, true)) exercise {
            live(timeshift = false, frameDurationUs = 33_367L)
            await { runtime.frameRate.requested.value.rate == 59.94f }
            val installed = requireNotNull(frameListener)
            val callback = focus.requests.last()
            callback(AudioInterruption.NOISY)
            await { runtime.isInterruptionMuted }
            val abandons = focus.abandons

            if (duringInstall) {
                var detached: kotlinx.coroutines.Job? = null
                beforeLiveBinding = {
                    detached = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { runtime.detach() }
                }
                val replacement = scope.async {
                    runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(2))))
                }
                await { replacement.isCompleted && detached?.isCompleted == true }
                assertEquals(PlaybackTargetResult.SHUT_DOWN, replacement.await())
                assertEquals(AppPlaybackTarget.Live(ChannelId(1)), runtime.activeTarget.value)
            } else {
                val detach = scope.async { runtime.detach() }
                await { detach.isCompleted }
            }
            assertNull(frameListener)
            assertEquals(SurfaceFrameRateRequest(), runtime.frameRate.requested.value)
            assertNull(runtime.frameRate.declared.value)
            assertTrue(playerListeners.isEmpty())
            assertTrue(focus.abandons > abandons)
            assertFalse(runtime.hasAudioInterruption)
            assertFalse(androidx.media3.common.C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)

            // A frame the player still delivers to the old listener changes nothing.
            renderFrames(spacingUs = 20_000L, startUs = 10_000_000L, listener = installed)
            assertNull(runtime.frameRate.measured())
            assertEquals(SurfaceFrameRateRequest(), runtime.frameRate.requested.value)
            callback(AudioInterruption.GAIN)
            player.pause()
            settle()
            assertFalse(player.playWhenReady)
        }
    }

    @Test fun aDeclarationGoneThroughALiveRestartGapKeepsTheRequest() = exercise {
        live(frameDurationUs = 40_000L)
        await { runtime.frameRate.requested.value.rate == 50f }
        // The stream turns over and its new tracks declare nothing yet.
        startSubscription(frameDurationUs = null)
        await { runtime.frameRate.declared.value == null }
        settle()
        assertEquals(50f, runtime.frameRate.requested.value.rate)
        startSubscription(frameDurationUs = 40_000L)
        await { runtime.frameRate.declared.value == 40.milliseconds }
        settle()
        assertEquals(50f, runtime.frameRate.requested.value.rate)
    }

    @Test fun aReplacementThatDeclaresNothingKeepsTheRequestUntilAnotherDeclares() = exercise {
        live(frameDurationUs = 40_000L)
        await { runtime.frameRate.requested.value.rate == 50f }
        // A zap between channels of one rate must not switch the display twice.
        live(channel = 2)
        settle()
        assertEquals(AppPlaybackTarget.Live(ChannelId(2)), runtime.activeTarget.value)
        assertNull(runtime.frameRate.declared.value)
        assertEquals(50f, runtime.frameRate.requested.value.rate)
        live(channel = 1, frameDurationUs = 33_367L)
        await { runtime.frameRate.requested.value.rate == 59.94f }
    }

    @Test fun aRecordingsDeclaredFrameDurationIsRequested() = exercise {
        val install = scope.async {
            runtime.playRecording(requireNotNull(currentRecordingPlaybackSelection(session.observation.value, RECORDING)),
                RecordingPlaybackStart.START_OVER)
        }
        await { install.isCompleted }
        assertTrue(install.await()?.isStarted == true)
        await { runtime.frameRate.requested.value.rate == 50f }
        assertEquals(20.milliseconds, runtime.frameRate.declared.value)
    }

    private fun audioOnlyTracks() = androidx.media3.common.Tracks(listOf(androidx.media3.common.Tracks.Group(
        androidx.media3.common.TrackGroup(
            androidx.media3.common.Format.Builder().setSampleMimeType(androidx.media3.common.MimeTypes.AUDIO_AAC).build(),
        ),
        false,
        intArrayOf(androidx.media3.common.C.FORMAT_HANDLED),
        booleanArrayOf(true),
    )))

    private fun videoTracks() = androidx.media3.common.Tracks(listOf(androidx.media3.common.Tracks.Group(
        androidx.media3.common.TrackGroup(
            androidx.media3.common.Format.Builder().setSampleMimeType(androidx.media3.common.MimeTypes.VIDEO_H264).build(),
        ),
        false,
        intArrayOf(androidx.media3.common.C.FORMAT_HANDLED),
        booleanArrayOf(true),
    )))

    private fun exercise(block: suspend Fixture.() -> Unit) = exercise(PlaybackRuntimePolicy.fromPlayerSettings(), block)

    companion object {
        val RECORDING = DvrEntryId(1)

        /** Shared with [PlaybackRuntimePolicyTest] so host policies run against the same runtime fixture. */
        fun exercise(policy: PlaybackRuntimePolicy, block: suspend Fixture.() -> Unit) = runTest(timeout = 20.seconds) {
            val fixture = Fixture(policy, testScheduler)
            try {
                fixture.driver.exercise(this, settle = fixture::settle) { fixture.block() }
            }
            finally {
                fixture.scope.cancel()
                fixture.scheduler.runCurrent()
                fixture.runtime.detach()
                fixture.player.release()
                fixture.session.shutdown()
            }
        }
    }

    class FakeFocus : PlaybackAudioFocus {
        val requests = mutableListOf<(AudioInterruption) -> Unit>()
        var abandons = 0
        var granted = true
        var requestCount = 0
        var callback: ((AudioInterruption) -> Unit)? = null
        override fun request(onInterruption: (AudioInterruption) -> Unit): Boolean {
            requestCount++
            callback = onInterruption.takeIf { granted }
            if (granted) requests += onInterruption
            return granted
        }
        override fun abandon() { abandons++; callback = null }
    }

    class Fixture(policy: PlaybackRuntimePolicy, val scheduler: TestCoroutineScheduler) {
        private val work = StandardTestDispatcher(scheduler)
        val scope = CoroutineScope(SupervisorJob() + work)
        private val context = ApplicationProvider.getApplicationContext<Application>()
        val focus = FakeFocus()
        val connection = ScriptedSubscriptionConnection()
        var beforeSpeed: suspend (Int) -> Unit = {}
        var beforePriority: suspend (LiveSubscriptionPriority) -> Unit = {}
        /** Holds a subscription before its confirmation, so the timeshift grant stays undecided. */
        var beforeSubscribe: suspend () -> Unit = {}
        private val manager = createSubscriptionManager(object : SubscriptionConnection by connection {
            override suspend fun speed(id: SubscriptionId, speed: Int): SubscriptionOperationResult<Unit> {
                beforeSpeed(speed)
                return connection.speed(id, speed)
            }
            override suspend fun changePriority(
                id: SubscriptionId,
                priority: LiveSubscriptionPriority,
            ): SubscriptionOperationResult<Unit> {
                beforePriority(priority)
                return connection.changePriority(id, priority)
            }
            override suspend fun subscribe(
                id: SubscriptionId,
                channelId: SubscriptionChannelId,
                timeshiftPeriod: kotlin.time.Duration,
            ): SubscriptionOperationResult<SubscriptionConfirmation> {
                beforeSubscribe()
                return connection.subscribe(id, channelId, timeshiftPeriod)
            }
            override suspend fun subscribe(
                id: SubscriptionId,
                channelId: SubscriptionChannelId,
                options: SubscriptionOptions,
            ): SubscriptionOperationResult<SubscriptionConfirmation> {
                beforeSubscribe()
                return connection.subscribe(id, channelId, options)
            }
        }, work).apply { startAdmission() }
        val session = FakeTvheadendSession(currentPlaybackObservation(
            channels = listOf(Channel.create(ChannelId(1)), Channel.create(ChannelId(2))),
            recordings = listOf(recording()),
        )).apply { scriptLivePlaybackSuccess(manager); scriptRecordingPlaybackSuccess() }
        fun allowLiveBinding() = session.scriptLivePlaybackSuccess(manager)
        /** Runs before each settings read; the runtime reads settings after admitting a start. */
        var beforeSettingsRead: suspend () -> Unit = {}
        val settings = PlayerSettingsStore(InMemoryPreferencesDataStore().let { store ->
            object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> by store {
                override val data = kotlinx.coroutines.flow.flow {
                    beforeSettingsRead()
                    emitAll(store.data)
                }
            }
        })
        private val profiles = AppProfileOwner(session, FakeServerProfileStore(), settings, work,
            readProfileForEditing = { ServerProfileEditReadResult.Missing }).also { owner -> scope.launch { owner.run() } }
        // This stalled stream has no playback to advance. Auto advancement also moves Robolectric's
        // system clock, which can expire SDK watchdogs before the real source-opening thread replies.
        val player = ExoPlayer.Builder(context).setClock(FakeClock(false)).build()
        var afterPause: () -> Unit = {}
        val coordinator = createTvheadendPlaybackCoordinator(player, workDispatcher = work,
            onRecoveryRequired = { recover(it) }).also { it.launchIn(scope) }
        /** Currently registered runtime listeners, so tests can drive states the fake stream never reaches. */
        val playerListeners = mutableListOf<Player.Listener>()
        /** An error the runtime reads from the player, for errors the fake stream never raises. */
        var forcedPlayerError: ExoPlaybackException? = null
        /** A video format the runtime reads from the player, for formats the fake stream never reports. */
        var forcedVideoFormat: androidx.media3.common.Format? = null
        /** Actual player evidence can advance while a UI consumer deliberately lags it. */
        var forcedPlaying: Boolean? = null
        var forcedPlaybackState: Int? = null
        var forcedTracks: androidx.media3.common.Tracks? = null
        /** Video decoder counters the runtime reads, for frames the fake stream never renders. */
        var forcedVideoDecoderCounters: androidx.media3.exoplayer.DecoderCounters? = null
        /** Position and queued media the runtime reads, for progress the fake stream never makes. */
        var forcedPosition: (() -> Long)? = null
        var forcedBufferedAhead: Long? = null
        /** The media item the runtime reads, for a source replacement the fake stream never makes. */
        var forcedMediaItem: androidx.media3.common.MediaItem? = null
        /** How often the runtime read the video decoder counters. */
        var videoDecoderCounterReads = 0
        /** Runs as the runtime asks the player to play, before it plays. */
        var beforePlay: () -> Unit = {}
        /** Every volume the runtime (or a test through it) set on the player, in order. */
        val volumeWrites = mutableListOf<Float>()
        /** Runs after the runtime registers a player listener. */
        var onListenerAdded: () -> Unit = {}
        /** The frame metadata listener the runtime installed on the player, if any. */
        var frameListener: androidx.media3.exoplayer.video.VideoFrameMetadataListener? = null

        /** Feeds [frames] rendered frames [spacingUs] apart, enough for a stable rate. */
        fun renderFrames(
            spacingUs: Long,
            startUs: Long = 0L,
            frames: Int = 80,
            listener: androidx.media3.exoplayer.video.VideoFrameMetadataListener = requireNotNull(frameListener),
        ) {
            val format = androidx.media3.common.Format.Builder().build()
            repeat(frames) {
                val presentationTimeUs = startUs + it * spacingUs
                listener.onVideoFrameAboutToBeRendered(presentationTimeUs, presentationTimeUs * 1_000L, format, null)
            }
        }
        /** Runs inside a live target install, before the session binds the channel. */
        var beforeLiveBinding: () -> Unit = {}
        /** Replaces the session's recording binding, for example with one whose file never answers. */
        var recordingBinding: (PlaybackBindingResult<PlaybackBinding.Recording>) -> PlaybackBindingResult<PlaybackBinding.Recording> = { it }
        private val runtimeSession = object : TvheadendSession by session {
            override fun bindLivePlayback(currentSession: CurrentSessionObservation, channelId: ChannelId): PlaybackBindingResult<PlaybackBinding.Live> {
                beforeLiveBinding()
                return session.bindLivePlayback(currentSession, channelId)
            }
            override fun bindRecordingPlayback(currentSession: CurrentSessionObservation, recordingId: DvrEntryId): PlaybackBindingResult<PlaybackBinding.Recording> =
                recordingBinding(session.bindRecordingPlayback(currentSession, recordingId))
        }
        var simpleMode = false
        var simplePauseAndRewind = false
        val runtime = AppPlaybackRuntime(object : ExoPlayer by player {
            override fun getPlayerError(): ExoPlaybackException? = forcedPlayerError ?: player.playerError
            override fun getVideoFormat(): androidx.media3.common.Format? = forcedVideoFormat ?: player.videoFormat
            override fun isPlaying(): Boolean = forcedPlaying ?: player.isPlaying
            override fun getPlaybackState(): Int = forcedPlaybackState ?: player.playbackState
            override fun getCurrentTracks(): androidx.media3.common.Tracks = forcedTracks ?: player.currentTracks
            override fun getCurrentPosition(): Long = forcedPosition?.invoke() ?: player.currentPosition
            override fun getTotalBufferedDuration(): Long = forcedBufferedAhead ?: player.totalBufferedDuration
            override fun getCurrentMediaItem(): androidx.media3.common.MediaItem? = forcedMediaItem ?: player.currentMediaItem
            override fun getVideoDecoderCounters(): androidx.media3.exoplayer.DecoderCounters? {
                videoDecoderCounterReads++
                return forcedVideoDecoderCounters ?: player.videoDecoderCounters
            }
            override fun play() {
                beforePlay()
                player.play()
            }
            override fun setVolume(volume: Float) {
                volumeWrites += volume
                player.volume = volume
            }
            override fun pause() {
                player.pause()
                afterPause()
            }
            override fun addListener(listener: Player.Listener) {
                playerListeners += listener
                player.addListener(listener)
                onListenerAdded()
            }
            override fun removeListener(listener: Player.Listener) {
                playerListeners -= listener
                player.removeListener(listener)
            }
            override fun setVideoFrameMetadataListener(listener: androidx.media3.exoplayer.video.VideoFrameMetadataListener) {
                frameListener = listener
                player.setVideoFrameMetadataListener(listener)
            }
            override fun clearVideoFrameMetadataListener(listener: androidx.media3.exoplayer.video.VideoFrameMetadataListener) {
                if (frameListener === listener) frameListener = null
                player.clearVideoFrameMetadataListener(listener)
            }
        }, runtimeSession, coordinator, settings, profiles, scope,
            audioOutput = TvheadendAudioOutputProvider(context), audioFocus = focus, policy = policy, elapsedRealtime = { scheduler.currentTime },
            noticeCenter = at.bernhardberger.tvhplayer.notices.NoticeCenter({ 0L }) { at.bernhardberger.tvhplayer.notices.NoticeContext(0, null) },
            viewingPolicy = {
                at.bernhardberger.tvhplayer.settings.ViewingPolicy(simpleMode = simpleMode,
                    pauseAndRewind = !simpleMode || simplePauseAndRewind)
            })
        private fun recover(reason: PlaybackRecoveryReason) { runtime.onRecoveryRequired(reason) }

        fun controlCalls(from: Int) = connection.calls.drop(from).filter {
            it == ScriptedSubscriptionCall.SPEED || it == ScriptedSubscriptionCall.PRIORITY
        }

        suspend fun live(
            channel: Int = 1,
            timeshift: Boolean = true,
            frameDurationUs: Long? = null,
            beforeStart: () -> Unit = {},
            timeshiftStatus: Boolean = true,
        ) {
            settings.setTimeshiftEnabled(timeshift)
            connection.scriptSubscribe(SubscriptionOperationResult.Ok(SubscriptionConfirmation(null, null, null, if (timeshift) 120 else 0)))
            val previous = connection.subscribeCount
            val install = scope.async {
                runtime.playLive(requireNotNull(currentLivePlaybackSelection(session.observation.value, ChannelId(channel.toLong()))))
            }
            // A background replacement can be released before ExoPlayer opens its source.
            await { connection.subscribeCount > previous || (install.isCompleted && runtime.activeTarget.value == null) }
            if (connection.subscribeCount > previous) {
                connection.awaitCollectionRegistered()
                beforeStart()
                startSubscription(frameDurationUs)
            }
            await { install.isCompleted }
            assertTrue(install.await()?.isStarted == true)
            if (timeshift) {
                // The source's opened/granted publication must precede its first status update.
                await("initial live timeshift grant") {
                    (runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active)?.timeshiftState is LiveTimeshiftState.Available
                }
                if (timeshiftStatus) {
                    connection.emit(SubscriptionEvent.Timeshift(0, 0, 0, 120_000_000, 100))
                    await { ((runtime.livePlaybackObservation.value as? LivePlaybackObservation.Active)
                        ?.timeshiftState as? LiveTimeshiftState.Available)?.playbackPaused != null }
                }
            }
            playerReady()
        }

        /** The first picture is ready; the fake stream never reaches STATE_READY itself. */
        fun playerReady() {
            playerListeners.toList().forEach { it.onPlaybackStateChanged(Player.STATE_READY) }
        }

        suspend fun returnAndRetune(playWhenReady: Boolean = true) {
            val previous = connection.subscribeCount
            runtime.onAppForegrounded()
            await { connection.subscribeCount > previous }
            connection.awaitCollectionRegistered()
            startSubscription()
            await { runtime.activeTarget.value != null && player.playWhenReady == playWhenReady }
        }

        suspend fun startSubscription(frameDurationUs: Long? = null) {
            connection.emit(SubscriptionEvent.Started(listOf(
                SubscriptionStream(index = StreamIndex(1), type = SubscriptionStreamType.H264,
                    language = null, compositionId = null, ancillaryId = null, width = 320, height = 240,
                    frameDuration = frameDurationUs, aspectNumerator = null, aspectDenominator = null, audioType = null,
                    audioVersion = null, channelCount = null, rate = null, rdsUecp = null),
            ), null))
        }

        /** A completed 720p50 recording: its file declares 20 ms frames. */
        @OptIn(ExperimentalTvheadendApi::class)
        private fun recording() = DvrEntry.create(id = RECORDING, state = DvrEntryState.COMPLETED,
            files = listOf(DvrRecordingFile.create(fileId = 1, streams = listOf(
                DvrRecordingStream(type = SubscriptionStreamType.H264, frameDuration = 20.milliseconds),
            ))), folder = emptyList())

        internal val driver = PlaybackTestDriver(scheduler)

        fun await(label: String = "background playback condition", predicate: () -> Boolean) {
            settle()
            driver.awaitCurrent(label, predicate)
        }

        fun settle() {
            // Media3's pending-command helper can advance the main clock to future stall/cover
            // polls. This fixture drives those timers explicitly, so acknowledge only due work.
            repeat(8) { driver.settle(player) }
        }
    }
}
