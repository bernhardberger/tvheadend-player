package at.bernhardberger.tvhplayer.ui

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.core.AutorecRuleId
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrCutpoint
import at.bernhardberger.tvheadend.sdk.core.DvrCutpointAction
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestResultFactory
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi
import at.bernhardberger.tvheadend.sdk.media3.PlaybackRecoveryReason
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvhplayer.core.ApplianceEntryDestination
import at.bernhardberger.tvhplayer.core.playbackSeekStepMs
import at.bernhardberger.tvhplayer.core.recordingPlayNextTrigger
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.playback.AppPlaybackFailureReason
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.ServerSettings
import at.bernhardberger.tvhplayer.settings.WarmPlaybackMode
import at.bernhardberger.tvhplayer.testutil.settleFrames
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private val chainStart = 59.minutes

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingPlaybackRouteTest {
    @get:Rule val compose = createComposeRule()
    private val fixture = NavigationJourneyFixture(compose, ServerSettings(host = javaClass.simpleName))
    @After fun after() = fixture.close()
    private val trigger = requireNotNull(recordingPlayNextTrigger(3_600_000L, false))
    private val nearEnd = trigger + 5_000

    @Test fun naturalEndWithoutOffersStopsAndReturnsToRecordings() {
        openRecording()
        fixture.finishRecording()
        compose.mainClock.advanceTimeUntil(2_000) { !fixture.playerVisible }
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun finishedRouteSwapsToThePresentedOffer() {
        openRecording(9)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        compose.playAndPresentOffer(fixture)
    }

    @Test fun anExpiredWatchLiveCardCannotTune() {
        compose.openRecording(fixture, liveWindow = true)
        fixture.finishRecording()
        val card = compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { fixture.offerNow += 4.minutes }
        card.performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        assertEquals(RecordingsKey, fixture.topRoute())
    }

    @Test fun watchLiveReturnsWhenAnOfferedRecordingStopsAiringWithoutANewObservation() {
        val airingEnd = NavigationJourneyFixture.NOW + 5.seconds
        compose.openRecording(fixture, 8, liveWindow = true, currentAiringEnd = airingEnd, onAirOffer = true)
        fixture.finishRecording()
        compose.mainClock.autoAdvance = false
        val liveCard = compose.onNodeWithTag("recording-end-card-1")
        liveCard.assertDoesNotExist()
        compose.runOnIdle { fixture.offerNow = airingEnd }
        compose.settleFrames(1, 5_200)
        liveCard.assertExists()
    }

    @Test fun watchLiveOpensAtPaddedEndAndFollowsFallbackDvrAiringWithoutAnObservation() {
        val now = NavigationJourneyFixture.NOW
        compose.openRecording(fixture, 8, liveWindow = true, recordedFileStopKnown = false,
            recordingPostPadding = 1.minutes, fallbackAiring = (now + 65.seconds) to (now + 70.seconds))
        fixture.finishRecording()
        compose.mainClock.autoAdvance = false
        val liveCard = compose.onNodeWithTag("recording-end-card-1")
        liveCard.assertDoesNotExist()
        compose.runOnIdle { fixture.offerNow = now + 60.seconds }
        compose.settleFrames(1, 60_200)
        liveCard.assertExists()
        compose.runOnIdle { fixture.offerNow = now + 65.seconds }
        compose.settleFrames(1, 5_200)
        liveCard.assertDoesNotExist()
        compose.runOnIdle { fixture.offerNow = now + 70.seconds }
        compose.settleFrames(1, 5_200)
        liveCard.assertExists()
    }

    @Test fun queuedWatchLiveDoesNotTuneTheProgrammeThatReplacesItsCard() {
        val airingEnd = NavigationJourneyFixture.NOW + 5.seconds
        compose.openRecording(fixture, liveWindow = true, currentAiringEnd = airingEnd)
        fixture.finishRecording()
        compose.mainClock.autoAdvance = false
        val card = compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        compose.onNodeWithText("Programme 6", useUnmergedTree = true).assertExists()
        compose.runOnIdle { fixture.crossesAiringAtNextSourceInstall = airingEnd + 1.seconds }
        card.performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        compose.runOnIdle {
            assertNull("The boundary crossed inside SDK installation", fixture.crossesAiringAtNextSourceInstall)
            assertNull(fixture.runtime.activeTarget.value)
            assertNull(fixture.runtime.player.currentMediaItem)
            assertFalse(fixture.runtime.player.playWhenReady)
        }
        assertTrue(fixture.topRoute() is RecordingPlayerKey)
        compose.onNodeWithText("Programme 60", useUnmergedTree = true).assertExists()
        card.performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        compose.runOnIdle { assertEquals(AppPlaybackTarget.Live(ChannelId(6)), fixture.runtime.activeTarget.value) }
    }

    @Test fun anEndCardRefreshesItsBookmarkWithoutResettingItsFocus() {
        openRecording(8, autoContinue = true)
        fixture.finishRecording()
        compose.mainClock.autoAdvance = false
        val card = compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        fixture.updateRecordingBookmark(DvrEntryId(8), 2.minutes)
        fixture.settle()
        card.assertIsFocused()
        val label = ApplicationProvider.getApplicationContext<Application>()
            .getString(R.string.recording_end_resume_at, "2:00")
        compose.onNodeWithText(label, useUnmergedTree = true).assertExists()
    }

    @Test fun aPlayNextCaptionFollowsRemainingFileTime() {
        openRecording(8)
        compose.mainClock.autoAdvance = false
        fun assertRemaining(atMs: Long) {
            val remaining = formatPlaybackDuration(3_600_000L - atMs)
            compose.onNodeWithText(remaining, substring = true, useUnmergedTree = true).assertExists()
        }
        fixture.advanceRecordingTo(trigger)
        assertRemaining(trigger)
        fixture.advanceRecordingTo(nearEnd)
        assertRemaining(nearEnd)
    }

    @Test fun aHeldEndOfferCannotInstallTheSameIdFromAnotherSession() {
        openRecording(8)
        fixture.finishRecording()
        compose.mainClock.autoAdvance = false
        fixture.holdNewPlaybackSettingsReads()
        try {
            compose.onNodeWithTag("recording-end-card-0").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeUntil(2_000) { fixture.playbackSettingsReadHeld }
            fixture.replaceRecordingSession()
        } finally {
            fixture.releasePlaybackSettingsReads()
        }
        fixture.settle()
        compose.runOnIdle { assertEquals(1, fixture.recordingInstalls) }
    }

    @Test fun anExternalGuideRequestRetiresThePendingEndOfferWithoutPoppingGuide() {
        openRecording(8, warmPlaybackMode = WarmPlaybackMode.ON)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-card-0").performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value)
            fixture.launchRequests.request(ApplianceEntryDestination.GUIDE)
        }
        fixture.settle()
        assertEquals(GuideKey, fixture.topRoute())
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun backDismissesPlayNextAndDisarmsTheRecordingEndCountdown() {
        compose.openRecording(fixture, 8, autoContinue = true, adBreak = DvrCutpoint(
            trigger.milliseconds, (nearEnd + 10_000).milliseconds, DvrCutpointAction.COMMERCIAL_BREAK,
        ))
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(trigger - 1)
        fixture.presentFirstFrame()
        fixture.advanceRecordingTo(nearEnd)
        fixture.presentFirstFrame()
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        fixture.key(Key.MediaPause)
        compose.runOnIdle { assertFalse(fixture.runtime.player.playWhenReady) }
        compose.onNodeWithTag("recording-skip-prompt").assertDoesNotExist()
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        fixture.backKeyCycle()
        compose.runOnIdle { assertTrue(fixture.runtime.recordingSkipPrompt.value != null) }
        fixture.resumeRecordingForPrompt()
        compose.onNodeWithTag("recording-skip-prompt").assertIsFocused()
        fixture.backKeyCycle()
        compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()
        fixture.backKeyCycle()
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
        }
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-screen").assertExists()
        compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun seekingIntoAndOutOfTheLastThirtySecondsShowsAndHidesThePill() {
        val guideEnd = 55.minutes.inWholeMilliseconds
        openRecording(8, programmeEndMs = guideEnd)
        compose.mainClock.autoAdvance = false
        val beforeSeeking = trigger - playbackSeekStepMs(1, 0) - playbackSeekStepMs(-1, 0) / 2
        fixture.advanceRecordingTo(beforeSeeking)
        compose.onNodeWithTag("player-stop").assertDoesNotExist()
        val prompt = compose.onNodeWithTag("recording-play-next-prompt")
        prompt.assertDoesNotExist()
        fixture.key(Key.DirectionRight)
        prompt.assertIsFocused()
        fixture.key(Key.DirectionLeft)
        prompt.assertDoesNotExist()
        compose.runOnIdle { fixture.runtime.setSessionPlayWhenReady(false) { true } }
        fixture.settle()
        fixture.key(Key.DirectionRight)
        compose.runOnIdle { assertFalse(fixture.runtime.player.playWhenReady) }
        prompt.assertIsFocused()
    }

    @Test fun playNextHasNoTimeoutAndLeavesTheEndCountdownArmed() {
        openRecording(8, autoContinue = true)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd, settleAfter = false)
        val promptTag = "recording-play-next-prompt"
        compose.mainClock.advanceTimeUntil(2_000) {
            compose.onAllNodes(hasTestTag(promptTag)).fetchSemanticsNodes().isNotEmpty()
        }

        compose.mainClock.advanceTimeBy(11_000)
        compose.onNodeWithTag(promptTag).assertExists()
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
        }
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true).assertExists()
    }

    @Test fun rejectedPlayNextKeepsTheOriginalRecordingAndWithdrawsTheOffer() {
        openRecording(8)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()

        fixture.rejectNextRecording()
        fixture.key(Key.DirectionCenter)
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
            assertTrue(fixture.runtime.player.playWhenReady)
            assertEquals(Notice.RecordingPlaybackStartFailed,
                fixture.playbackNotices.state.value.pending.single().notice)
        }
        fixture.key(Key.DirectionUp)
        compose.onNodeWithTag("player-stop").assertExists()
        compose.onNodeWithTag("recording-play-next").assertDoesNotExist()
        fixture.allowRecording()
        val starts = fixture.recordingInstalls
        fixture.retryRecording()
        compose.runOnIdle {
            assertEquals(starts + 1, fixture.recordingInstalls)
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
        }
    }

    @Test fun rejectedPlayNextIsNotRetriedByTheEndScreenCountdown() {
        openRecording(8, 9, autoContinue = true)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        fixture.rejectNextRecording()
        fixture.key(Key.DirectionCenter)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        compose.onNodeWithText("Other episode 9").assertExists()
        compose.onNodeWithText("Other episode 8").assertDoesNotExist()
    }

    @Test fun failedAutoplayAdvancesWithoutWaitingForAnotherCountdown() {
        assertAutoplayAdvances(removeWhileQueued = false)
    }

    @Test fun removedAutoplayOfferAdvancesWithoutWaitingForAnotherCountdown() {
        assertAutoplayAdvances(removeWhileQueued = true)
    }

    private fun assertAutoplayAdvances(removeWhileQueued: Boolean) {
        openRecording(8, 9, autoContinue = true)
        compose.mainClock.autoAdvance = false
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true).assertExists()
        if (removeWhileQueued) {
            fixture.holdNewPlaybackSettingsReads()
            try {
                compose.mainClock.advanceTimeBy(10_200)
                compose.mainClock.advanceTimeUntil(2_000) { fixture.playbackSettingsReadHeld }
                fixture.publishRecordings(fixture.recordings().filterNot { it.id == DvrEntryId(8) })
            } finally {
                fixture.releasePlaybackSettingsReads()
            }
        } else {
            fixture.endNextRecordingAtInstall = true
            compose.mainClock.advanceTimeBy(10_200)
        }
        fixture.settle()
        compose.runOnIdle {
            assertEquals("installs=${fixture.recordingInstalls}, state=${fixture.runtime.state.value}",
                AppPlaybackTarget.Recording(DvrEntryId(9)), fixture.runtime.activeTarget.value)
            assertEquals(if (removeWhileQueued) 2 else 3, fixture.recordingInstalls)
        }
        fixture.presentFirstFrame()
        assertEquals(9L, (fixture.topRoute() as RecordingPlayerKey).recordingId)
    }

    @Test fun backBeforePlayNextPresentsRetiresOnlyTheReplacement() {
        openRecording(8)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        fixture.key(Key.DirectionCenter)
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value)
            fixture.back.onBackPressed()
        }
        fixture.settle()
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun backBeforePlayNextInstallsStopsTheOriginalWhenWarmPlaybackIsOff() {
        openRecording(8, warmPlaybackMode = WarmPlaybackMode.OFF)
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeUntil(6_000) {
            compose.onAllNodes(hasTestTag("player-banner") or hasTestTag("player-stop"))
                .fetchSemanticsNodes().isEmpty()
        }
        fixture.advanceRecordingTo(nearEnd)
        fixture.holdPlaybackCommandsBeforeAdmission()
        try {
            fixture.key(Key.DirectionCenter)
            compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
            compose.onNodeWithTag("player-banner").assertDoesNotExist()
            compose.onNodeWithTag("player-stop").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
                assertEquals(1, fixture.recordingInstalls)
                fixture.back.onBackPressed()
            }
            fixture.settle()
            assertEquals(RecordingsKey, fixture.topRoute())
        } finally {
            fixture.releasePlaybackCommands()
        }
        fixture.settle()
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        compose.runOnIdle {
            assertNull(fixture.runtime.activeTarget.value)
            assertEquals(1, fixture.recordingInstalls)
        }
    }

    @Test fun steppingPastTheLastChainPartWithdrawsPlayNextWithoutStartingIt() {
        val mark = trigger
        val shortStart = (trigger + 5_000).milliseconds
        openRecording(8, chain = true, shortChain = true, chainFileStart = shortStart)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(mark)
        compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()
        fixture.key(Key.DirectionRight)
        compose.runOnIdle {
            assertTrue(fixture.recordingPosition > (shortStart + 10.seconds).inWholeMilliseconds)
        }
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, fixture.recordingInstalls) }
    }

    @Test fun queuedPlayNextDoesNotSwallowSystemStop() {
        openRecording(8)
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        val installs = fixture.recordingInstalls
        fixture.queuePlayNextAndSystemStopDuringPause()
        compose.runOnIdle {
            assertEquals(installs, fixture.recordingInstalls)
            assertNull(fixture.runtime.activeTarget.value)
        }
    }

    @Test fun aLostPlayNextTargetShowsFailureWithoutReinstallingOnEntry() {
        openRecording(8, chain = true)
        startHeldPlayNext()
        val installs = fixture.recordingInstalls
        fixture.retirePlayback()
        compose.onNodeWithTag("recording-list-entry-7").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(installs, fixture.recordingInstalls)
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)),
                (fixture.runtime.state.value as AppPlaybackState.Failed).target)
        }
        compose.onNodeWithTag("tv-recovery-primary").performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        compose.runOnIdle {
            assertEquals(installs + 1, fixture.recordingInstalls)
            assertEquals(nearEnd.milliseconds - chainStart, fixture.recordingStartOffset)
        }
    }

    @Test fun aHeldPlayNextRetryCannotInstallTheSameIdFromAnotherSession() {
        openRecording(8, chain = true)
        startHeldPlayNext()
        val installs = fixture.recordingInstalls
        fixture.retirePlayback()
        fixture.holdNewPlaybackSettingsReads()
        try {
            compose.onNodeWithTag("tv-recovery-primary").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeUntil(2_000) { fixture.playbackSettingsReadHeld }
            fixture.replaceRecordingSession()
        } finally {
            fixture.releasePlaybackSettingsReads()
        }
        fixture.settle()
        compose.runOnIdle {
            // The screen can restore in the new session, but it must not inherit the old owner's offset.
            assertEquals(installs + 1, fixture.recordingInstalls)
            assertNull(fixture.recordingStartOffset)
        }
    }

    @Test fun playNextWaitsForPresentationThenShowsTheChainAtThePressTime() {
        openRecording(8, chain = true)
        val press = preparePlayNextPress()
        fixture.queuePlayNextDuringPause(press, advanceTo = nearEnd + 5_000)
        compose.runOnIdle { assertEquals(nearEnd.milliseconds - chainStart, fixture.recordingStartOffset) }
        assertEquals(7L, (fixture.topRoute() as RecordingPlayerKey).recordingId)
        fixture.presentFirstFrame()
        assertEquals(8L, (fixture.topRoute() as RecordingPlayerKey).recordingId)
        fixture.key(Key.DirectionUp)
        compose.onNodeWithTag("player-info").performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        compose.onNodeWithText("Other episode 8", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value)
            assertEquals(null, fixture.runtime.finishedRecording.value)
        }
    }

    @Test fun queuedPlayNextDoesNotSubstituteAnotherOfferWhenTheShownEntryIsRemoved() {
        openRecording(8, 9)
        val press = preparePlayNextPress()
        compose.onNodeWithTag("recording-play-next-prompt").assertExists()
        fixture.queuePlayNextDuringPause(press, removeOffer = DvrEntryId(8))
        compose.runOnIdle {
            assertEquals(1, fixture.recordingInstalls)
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
            assertTrue(fixture.playbackNotices.state.value.pending.isEmpty())
        }
        fixture.resumeRecordingForPrompt()
        compose.onNodeWithTag("recording-play-next-prompt").assertExists()
    }

    @Test fun queuedPlayNextDoesNotStartWhenTheSameEntryNowOffersResume() {
        openRecording(8, 9)
        val press = preparePlayNextPress()
        compose.onNodeWithTag("recording-play-next-prompt").assertExists()
        fixture.queuePlayNextDuringPause(press, bookmarkOffer = DvrEntryId(8) to 2.minutes)
        compose.runOnIdle {
            assertEquals(1, fixture.recordingInstalls)
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
            assertTrue(fixture.playbackNotices.state.value.pending.isEmpty())
        }
        fixture.resumeRecordingForPrompt()
        compose.onNodeWithTag("recording-play-next-prompt").assertExists()
    }

    @Test fun playNextDoesNotInstallWhenItsBookmarkIsClearedAfterAcceptance() {
        openRecording(8)
        fixture.updateRecordingBookmark(DvrEntryId(8), 12.minutes)
        val press = preparePlayNextPress()
        fixture.holdNewPlaybackSettingsReads()
        try {
            compose.runOnIdle(press)
            compose.mainClock.advanceTimeUntil(2_000) { fixture.playbackSettingsReadHeld }
            fixture.updateRecordingBookmark(DvrEntryId(8), null)
            fixture.finishRecording()
        } finally {
            fixture.releasePlaybackSettingsReads()
        }
        fixture.settle()
        compose.runOnIdle {
            assertEquals(1, fixture.recordingInstalls)
            assertEquals(AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
            assertTrue(fixture.playbackNotices.state.value.pending.isEmpty())
        }
        compose.onNodeWithTag("recording-end-card-0").assertExists()
        compose.onNodeWithText("Other episode 8", useUnmergedTree = true).assertExists()
    }

    private fun preparePlayNextPress(): () -> Unit {
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        val prompt = compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()
        val press = requireNotNull(prompt.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        return { assertTrue(press()) }
    }

    private fun startHeldPlayNext() {
        compose.mainClock.autoAdvance = false
        fixture.advanceRecordingTo(nearEnd)
        compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()
        fixture.key(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value) }
    }

    @Test fun warmReturnDoesNotOfferTheDismissedCrossingAgain() {
        openRecording(8, autoContinue = true)
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeUntil(6_000) {
            compose.onAllNodes(hasTestTag("player-banner") or hasTestTag("player-stop"))
                .fetchSemanticsNodes().isEmpty()
        }
        fixture.advanceRecordingTo(nearEnd)
        compose.onNodeWithTag("recording-play-next-prompt").assertIsFocused()
        fixture.backKeyCycle()
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        compose.onNodeWithTag("player-banner").assertDoesNotExist()
        compose.onNodeWithTag("player-stop").assertDoesNotExist()
        assertTrue(fixture.topRoute() is RecordingPlayerKey)
        fixture.backKeyCycle()
        assertEquals(RecordingsKey, fixture.topRoute())
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        fixture.focus("recording-list-entry-7")
        fixture.key(Key.DirectionCenter)
        fixture.settle()
        compose.onNodeWithTag("recording-list-entry-7").assertDoesNotExist()
        compose.onNodeWithTag("recording-play-next-prompt").assertDoesNotExist()
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-screen").assertExists()
        compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun aFinishedRouteWithoutAnOwnedSnapshotStillStopsAndCloses() {
        openRecording()
        compose.runOnIdle { fixture.runtime.notePlaybackIntent() }
        fixture.finishRecording()
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun losingTheFinishedSessionsAuthorityStopsAndCloses() {
        openRecording(8)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-screen").assertExists()
        fixture.loseSession()
        compose.onNodeWithTag("recording-list-entry-7").assertExists()
        compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun stopDismissesTheFinishedRouteAndItsOffers() {
        openRecording(8, autoContinue = true)
        // Don't let idle synchronization finish the countdown before the session Stop.
        compose.mainClock.autoAdvance = false
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-screen").assertExists()
        compose.onNodeWithTag("recording-end-countdown", useUnmergedTree = true).assertExists()
        compose.runOnIdle {
            assertEquals(7L, (fixture.runtime.activeTarget.value as? AppPlaybackTarget.Recording)?.recordingId?.value)
        }
        fixture.holdPlaybackCommands()
        try {
            val stop = compose.runOnIdle { fixture.runtime.stopFromSession { true } }
            compose.mainClock.advanceTimeUntil(2_000) { !fixture.playerVisible }
            compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
            compose.mainClock.advanceTimeBy(10_001)
            compose.runOnIdle {
                assertFalse("teardown is still held", stop.isCompleted)
                assertEquals(7L, (fixture.runtime.activeTarget.value as? AppPlaybackTarget.Recording)?.recordingId?.value)
            }
        } finally {
            fixture.releasePlaybackCommands()
        }
        fixture.settle()
        compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
    }

    @Test fun backWithPendingOfferDoesNotStopASelectionFromTheOrigin() {
        openRecording(8, 9)
        fixture.finishRecording()
        fixture.holdPlaybackCommands()
        try {
            compose.onNodeWithTag("recording-end-card-0").performSemanticsAction(SemanticsActions.OnClick)
            fixture.settle()
            compose.runOnIdle { fixture.back.onBackPressed() }
            compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
            fixture.allowRecording()
            compose.playFromRecordings(fixture, 9)
        } finally {
            fixture.releasePlaybackCommands()
        }
        fixture.settle()
        compose.runOnIdle { assertEquals(AppPlaybackTarget.Recording(DvrEntryId(9)), fixture.runtime.activeTarget.value) }
        fixture.presentFirstFrame()
        compose.onNodeWithTag("recording-list-entry-9").assertDoesNotExist()
    }

    @Test fun backDuringEndedOfferTeardownStillClearsPlayback() {
        openRecording(8)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-card-0").performSemanticsAction(SemanticsActions.OnClick)
        fixture.settle()
        fixture.holdPlaybackCommands()
        try {
            fixture.finishRecording()
            compose.mainClock.advanceTimeUntil(2_000) { fixture.playbackCommandHeld }
            compose.runOnIdle {
                assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value)
                fixture.back.onBackPressed()
            }
            compose.onNodeWithTag("recording-list-entry-7").assertExists()
            compose.onNodeWithTag("recording-end-screen").assertDoesNotExist()
        } finally {
            fixture.releasePlaybackCommands()
        }
        fixture.settle()
        compose.runOnIdle {
            assertNull(fixture.runtime.activeTarget.value)
            assertNull(fixture.runtime.finishedRecording.value)
        }
    }

    private fun openRecording(
        vararg offers: Long, autoContinue: Boolean = false, chain: Boolean = false, programmeEndMs: Long? = null,
        shortChain: Boolean = false, warmPlaybackMode: WarmPlaybackMode? = null,
        chainFileStart: Duration = chainStart,
    ) = compose.openRecording(fixture, *offers, autoContinue = autoContinue, chain = chain, programmeEndMs = programmeEndMs,
        shortChain = shortChain, warmPlaybackMode = warmPlaybackMode, chainFileStart = chainFileStart)

    @Test fun warmRecordingRequiresMatchingTargetSelectionAndCurrentSession() {
        val current = requireNotNull(SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(CapabilityAccess.ALLOWED, CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create())).currentSession)
        val other = requireNotNull(SessionObservation.create(
            sessionState = SessionState.Ready(ServerCapabilities.create(CapabilityAccess.ALLOWED, CapabilityAccess.ALLOWED)),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create()),
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
            epgState = EpgRepositoryState.Current(EpgSnapshot.create())).currentSession)
        val id = DvrEntryId(42)
        val target = AppPlaybackTarget.Recording(id)
        val selection = RecordingPlaybackSelection(current, id)
        assertEquals(id, warmRecordingId(target, selection, current))
        assertNull(warmRecordingId(AppPlaybackTarget.Recording(DvrEntryId(43)), selection, current))
        assertNull(warmRecordingId(target, selection, other))
        assertNull(warmRecordingId(null, selection, current))
        assertNull(warmRecordingId(target, null, current))
        assertNull(warmRecordingId(target, selection, null))
    }

    @Test fun browseTreatsATargetAsPlayingOnlyWhileItCanPlay() {
        val target = AppPlaybackTarget.Live(ChannelId(1))
        listOf(AppPlaybackState.Starting, AppPlaybackState.Playing, AppPlaybackState.Buffering,
            AppPlaybackState.Recovering(PlaybackRecoveryReason.LIVE_ENDED, 1_000L)).forEach {
            assertEquals(target, playingTarget(target, it))
        }
        listOf(AppPlaybackState.Finished, AppPlaybackState.Failed(AppPlaybackFailureReason.OTHER)).forEach {
            assertNull(playingTarget(target, it))
        }
        assertNull(playingTarget(null, AppPlaybackState.Playing))
    }

    @Test
    fun keyCarriesOnlyTheStartPolicyWithoutACallerResumePosition() {
        assertEquals(
            RecordingStartMode.RESUME,
            RecordingPlayerKey(recordingId = 42).start,
        )
        assertEquals(
            RecordingStartMode.START_OVER,
            RecordingPlayerKey(recordingId = 42, start = RecordingStartMode.START_OVER).start,
        )
    }

    @Test
    fun playerKeyPreservesTheRequestedPlaybackStart() {
        assertEquals(
            RecordingPlayerKey(recordingId = 42, start = RecordingStartMode.RESUME),
            recordingPlayerKey(DvrEntryId(42), RecordingPlaybackStart.RESUME),
        )
        assertEquals(
            RecordingPlayerKey(recordingId = 42, start = RecordingStartMode.START_OVER),
            recordingPlayerKey(DvrEntryId(42), RecordingPlaybackStart.START_OVER),
        )
    }
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingPlaybackRouteTestOfferFailures(private val failure: Failure) {
    enum class Failure { Rejected, EndedAtInstall, RetiredBeforePresentation }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases() = Failure.entries.map { arrayOf(it) }
    }

    @get:Rule val compose = createComposeRule()
    private val fixture = NavigationJourneyFixture(compose, ServerSettings(host = javaClass.simpleName))
    @After fun after() = fixture.close()

    @Test fun removesFailedOfferAndPlaysTheRemainingOffer() {
        compose.openRecording(fixture, 8, 9)
        fixture.finishRecording()
        compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        when (failure) {
            Failure.Rejected -> fixture.rejectNextRecording()
            Failure.EndedAtInstall -> fixture.endNextRecordingAtInstall = true
            Failure.RetiredBeforePresentation -> Unit
        }
        fixture.key(Key.Enter)
        if (failure == Failure.RetiredBeforePresentation) {
            compose.runOnIdle {
                assertEquals(AppPlaybackTarget.Recording(DvrEntryId(8)), fixture.runtime.activeTarget.value)
            }
            fixture.retirePlayback()
        }
        compose.onNodeWithTag("recording-end-screen").assertExists()
        compose.onNodeWithTag("recording-end-card-0").assertIsFocused()
        compose.onNodeWithText("Other episode 8").assertDoesNotExist()
        compose.onNodeWithText("Other episode 9").assertExists()
        if (failure == Failure.EndedAtInstall) {
            compose.runOnIdle { assertNull(fixture.runtime.activeTarget.value) }
        }
        fixture.allowRecording()
        compose.playAndPresentOffer(fixture)
    }
}

@OptIn(TvheadendTestingApi::class)
private fun ComposeContentTestRule.openRecording(
    fixture: NavigationJourneyFixture,
    vararg offers: Long,
    autoContinue: Boolean = false,
    chain: Boolean = false,
    programmeEndMs: Long? = null,
    shortChain: Boolean = false,
    warmPlaybackMode: WarmPlaybackMode? = null,
    liveWindow: Boolean = false,
    chainFileStart: Duration = chainStart,
    adBreak: DvrCutpoint? = null,
    currentAiringEnd: Instant = NavigationJourneyFixture.AIRS_UNTIL,
    onAirOffer: Boolean = false,
    recordedFileStopKnown: Boolean = true,
    recordingPostPadding: Duration? = null,
    fallbackAiring: Pair<Instant, Instant>? = null,
) {
    val origin = NavigationJourneyFixture.NOW - if (liveWindow) 60.minutes else 120.minutes
    val start = origin + if (chain) chainFileStart else 80.minutes
    fixture.app(withRecording = true, driveRecordingEnd = true, autoContinue = autoContinue, programmeEndMs = programmeEndMs,
        recordingStart = origin.takeIf { chain || liveWindow }, warmPlaybackMode = warmPlaybackMode,
        adBreak = adBreak, currentAiringEnd = currentAiringEnd, emptyEpg = fallbackAiring != null,
        recordedFileStopKnown = recordedFileStopKnown, recordingPostPadding = recordingPostPadding,
        scheduled = offers.mapIndexed { index, id ->
            DvrEntry.create(DvrEntryId(id), state = DvrEntryState.COMPLETED, title = "Other episode $id",
                channelId = if (chain || onAirOffer || fallbackAiring != null) ChannelId(6) else null,
                eventId = EventId(6).takeIf { onAirOffer },
                autorecRuleId = if (shortChain) null else AutorecRuleId("journey"),
                start = fallbackAiring?.first ?: if (onAirOffer) NavigationJourneyFixture.NOW - 30.minutes else start + index.minutes,
                stop = fallbackAiring?.second ?: if (onAirOffer) currentAiringEnd else start + (index + if (chain) 60 else 1).minutes,
                files = if (chain) listOf(TvheadendTestResultFactory.recordingFile(
                    serverPath = "part.ts", start = start, stop = start + if (shortChain) 10.seconds else 60.minutes)) else emptyList())
        })
    onNodeWithTag("nav-recordings").performSemanticsAction(SemanticsActions.OnClick)
    playFromRecordings(fixture, 7)
    runOnIdle {
        assertEquals("state=${fixture.runtime.state.value}",
            AppPlaybackTarget.Recording(DvrEntryId(7)), fixture.runtime.activeTarget.value)
        assertTrue("recording player route", fixture.playerVisible)
    }
}

private fun ComposeContentTestRule.playFromRecordings(fixture: NavigationJourneyFixture, id: Long) {
    fixture.focus("recording-list-entry-$id")
    fixture.key(Key.Menu)
    onNodeWithTag("browse-context-action-play").performSemanticsAction(SemanticsActions.OnClick)
    fixture.settle()
    fixture.presentFirstFrame()
}

private fun ComposeContentTestRule.playAndPresentOffer(fixture: NavigationJourneyFixture) {
    onNodeWithTag("recording-end-card-0").performSemanticsAction(SemanticsActions.OnClick)
    fixture.settle()
    runOnIdle {
        assertEquals(AppPlaybackTarget.Recording(DvrEntryId(9)), fixture.runtime.activeTarget.value)
    }
    onNodeWithTag("recording-end-screen").assertExists()
    fixture.presentFirstFrame()
    onNodeWithTag("recording-end-screen").assertDoesNotExist()
    onNodeWithTag("recording-list-entry-7").assertDoesNotExist()
    runOnIdle { assertNull(fixture.runtime.finishedRecording.value) }
}
