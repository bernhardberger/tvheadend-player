package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import android.view.KeyEvent
import at.bernhardberger.tvhplayer.playback.LivePauseAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackKeyPolicyTest {
    @Test fun scrubKeysRequireSeekableLiveAndCommitBeforeAnyControlCanTogglePause() {
        val live = PlayerKeyContext(PlayerSurface.LIVE, false, false, false)
        for (key in listOf(KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)) {
            assertEquals(PlayerKeyAction.PEEK_BANNER, playerKeyAction(live, key))
        }
        for (surface in PlayerSurface.entries) {
            val seekable = live.copy(surface = surface, timeshiftAvailable = true)
            for (key in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
                assertEquals(PlayerKeyAction.PASS_THROUGH,
                    playerKeyAction(seekable.copy(controlsVisible = true, seekbarFocused = true, scrubbing = true), key))
                assertEquals(PlayerKeyAction.PASS_THROUGH,
                    playerKeyAction(seekable.copy(infoOpen = true, scrubbing = true), key))
            }
            assertEquals(PlayerKeyAction.SEEK_BACK,
                playerKeyAction(seekable.copy(controlsVisible = true, scrubbing = true), KeyEvent.KEYCODE_DPAD_LEFT))
            assertEquals(PlayerKeyAction.SEEK_FORWARD,
                playerKeyAction(seekable.copy(controlsVisible = true, scrubbing = true), KeyEvent.KEYCODE_DPAD_RIGHT))
            assertEquals(PlayerKeyAction.SCRUB_BACK, playerKeyAction(seekable, KeyEvent.KEYCODE_MEDIA_REWIND))
            assertEquals(PlayerKeyAction.SCRUB_FORWARD, playerKeyAction(seekable, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
            for (controls in listOf(false, true)) for (key in listOf(KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
                assertEquals(PlayerKeyAction.COMMIT_SCRUB,
                    playerKeyAction(seekable.copy(controlsVisible = controls, scrubbing = true), key))
            }
        }
        for (direction in listOf(-1, 1)) {
            var speed = 0
            for (expected in listOf(2, 4, 8, 16, 32, 32)) {
                speed = nextPlayerScrubSpeed(speed, direction)
                assertEquals(expected * direction, speed)
            }
            assertEquals(-direction * 2, nextPlayerScrubSpeed(speed, -direction))
        }
    }

    @Test fun recordKeySchedulesOrOpensTheExistingRecordingButIsInertOnRecordingsAndModals() {
        val live = PlayerKeyContext(PlayerSurface.LIVE, false, false, false)
        assertEquals(PlayerKeyAction.SCHEDULE_PROGRAMME, playerKeyAction(live, KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.CONSUME,
            playerKeyAction(live.copy(recordEnabled = false), KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.OPEN_RECORDING_INFO,
            playerKeyAction(live.copy(programmeRecording = true), KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.CONSUME,
            playerKeyAction(live.copy(surface = PlayerSurface.RECORDING), KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.CONSUME,
            playerKeyAction(live.copy(surface = PlayerSurface.RECORDING, optionsOpen = true), KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.CONSUME,
            playerKeyAction(live.copy(infoOpen = true), KeyEvent.KEYCODE_MEDIA_RECORD))
        assertEquals(PlayerKeyAction.CONSUME,
            playerKeyAction(live.copy(confirmationOpen = true), KeyEvent.KEYCODE_MEDIA_RECORD))
        for (modal in listOf(live.copy(optionsOpen = true), live.copy(drawerOpen = true))) {
            assertEquals(PlayerKeyAction.CONSUME, playerKeyAction(modal, KeyEvent.KEYCODE_MEDIA_RECORD))
        }
    }

    @Test
    fun mediaPlaybackActsOnlyOnInitialDownIncludingAfterAReleasedCycle() {
        for (keyCode in listOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            fun action(repeatCount: Int) = mediaPlaybackAction(
                keyCode,
                playKeyCode = KeyEvent.KEYCODE_MEDIA_PLAY,
                pauseKeyCode = KeyEvent.KEYCODE_MEDIA_PAUSE,
                toggleKeyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                repeatCount = repeatCount,
            )
            val initialAction = action(0)
            assertTrue(initialAction != MediaPlaybackAction.NONE)
            assertEquals(MediaPlaybackAction.NONE, action(1))
            assertEquals(MediaPlaybackAction.NONE, action(2))
            assertEquals(MediaPlaybackAction.NONE, action(20))
            // A new deliberate press is not suppressed by repeat history.
            assertEquals(initialAction, action(0))
        }
    }

    @Test
    fun mapsOnlyMediaPlaybackKeys() {
        assertEquals(
            MediaPlaybackAction.TOGGLE,
            mediaPlaybackAction(10, playKeyCode = 11, pauseKeyCode = 12, toggleKeyCode = 10),
        )
        assertEquals(
            MediaPlaybackAction.PLAY,
            mediaPlaybackAction(11, playKeyCode = 11, pauseKeyCode = 12, toggleKeyCode = 10),
        )
        assertEquals(
            MediaPlaybackAction.PAUSE,
            mediaPlaybackAction(12, playKeyCode = 11, pauseKeyCode = 12, toggleKeyCode = 10),
        )
        assertEquals(
            MediaPlaybackAction.NONE,
            mediaPlaybackAction(13, playKeyCode = 11, pauseKeyCode = 12, toggleKeyCode = 10),
        )
    }

    @Test
    fun revealingKeyCycleIsSuppressedUntilItsMatchingKeyUp() {
        assertTrue(
            playbackSuppressesRevealingKey(
                revealingKeyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
            )
        )
        assertFalse(
            playbackSuppressesRevealingKey(
                revealingKeyCode = KeyEvent.KEYCODE_DPAD_CENTER,
                keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
            )
        )
        assertFalse(
            playbackSuppressesRevealingKey(
                revealingKeyCode = null,
                keyCode = KeyEvent.KEYCODE_DPAD_CENTER,
            )
        )
    }

    @Test
    fun everyActionThatCreatesFocusStartsACompleteOpeningKeyCycle() {
        listOf(
            PlayerKeyAction.REVEAL_CONTROLS,
            PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE,
            PlayerKeyAction.OPEN_CHANNELS,
            PlayerKeyAction.OPEN_INFO,
            PlayerKeyAction.OPEN_OPTIONS,
        ).forEach { action ->
            assertTrue(action.name, playerKeyActionStartsOpeningCycle(action))
        }

        listOf(
            PlayerKeyAction.PASS_THROUGH,
            PlayerKeyAction.SEEK_BACK,
            PlayerKeyAction.SEEK_FORWARD,
            PlayerKeyAction.HIDE_CONTROLS,
            PlayerKeyAction.CLOSE_PLAYER,
            PlayerKeyAction.DISMISS_OVERLAY_ONLY,
        ).forEach { action ->
            assertFalse(action.name, playerKeyActionStartsOpeningCycle(action))
        }
    }

    @Test
    fun liveWithoutTimeshiftShowsTheBannerOnCenterRevealsOnVerticalKeysAndIgnoresLeft() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = false,
        )
        assertEquals(
            PlayerKeyAction.PEEK_BANNER,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_CENTER),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_RIGHT),
        )
        assertEquals(
            PlayerKeyAction.REVEAL_CONTROLS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_UP),
        )
        assertEquals(
            PlayerKeyAction.REVEAL_CONTROLS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_DOWN),
        )
        assertEquals(
            PlayerKeyAction.CLOSE_PLAYER,
            playerKeyAction(ctx, KeyEvent.KEYCODE_BACK),
        )
    }

    @Test
    fun liveWithTimeshiftTogglesPauseAndSeeks() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = true,
        )
        assertEquals(
            PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_CENTER),
        )
        assertEquals(
            PlayerKeyAction.SEEK_BACK,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerKeyAction.SEEK_FORWARD,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_RIGHT),
        )
    }

    @Test
    fun hiddenCenterTogglesWhileTimeshiftStartsAndExplainsOverTheBannerWhenPauseIsUnavailable() {
        fun center(livePause: LivePauseAvailability, available: Boolean = false) = playerKeyAction(
            PlayerKeyContext(PlayerSurface.LIVE, controlsVisible = false, seekbarFocused = false,
                timeshiftAvailable = available, livePause = livePause),
            KeyEvent.KEYCODE_DPAD_CENTER,
        )
        assertEquals(PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE, center(LivePauseAvailability.READY, available = true))
        assertEquals(PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE, center(LivePauseAvailability.STARTING))
        assertEquals(PlayerKeyAction.PEEK_BANNER, center(LivePauseAvailability.UNAVAILABLE))
        assertEquals(PlayerKeyAction.PEEK_BANNER, center(LivePauseAvailability.OFF))
        assertEquals(PlayerKeyAction.PEEK_BANNER, center(LivePauseAvailability.NONE))
        assertTrue(playerKeyActionStartsOpeningCycle(PlayerKeyAction.PEEK_BANNER))
        // D-pad first: Up/Down still open the controls where Pause is unavailable.
        for (livePause in listOf(LivePauseAvailability.UNAVAILABLE, LivePauseAvailability.OFF)) {
            val ctx = PlayerKeyContext(PlayerSurface.LIVE, controlsVisible = false, seekbarFocused = false,
                timeshiftAvailable = false, livePause = livePause)
            assertEquals(PlayerKeyAction.REVEAL_CONTROLS, playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_UP))
            assertEquals(PlayerKeyAction.REVEAL_CONTROLS, playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_DOWN))
        }
    }

    @Test
    fun startingTimeshiftKeepsSeekKeysTiedToAvailability() {
        val ctx = PlayerKeyContext(PlayerSurface.LIVE, controlsVisible = false, seekbarFocused = false,
            timeshiftAvailable = false, livePause = LivePauseAvailability.STARTING)
        assertEquals(PlayerKeyAction.PASS_THROUGH, playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(PlayerKeyAction.PASS_THROUGH, playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(PlayerKeyAction.REVEAL_CONTROLS, playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_UP))
    }

    @Test
    fun liveMediaKeysActWhenPauseIsAcceptedAndExplainWhenUnavailable() {
        assertEquals(LiveMediaKeyAction.DISPATCH, liveMediaKeyAction(true, LivePauseAvailability.READY))
        assertEquals(LiveMediaKeyAction.DISPATCH, liveMediaKeyAction(false, LivePauseAvailability.STARTING))
        assertEquals(LiveMediaKeyAction.REVEAL_WITH_REASON, liveMediaKeyAction(false, LivePauseAvailability.UNAVAILABLE))
        assertEquals(LiveMediaKeyAction.REVEAL_WITH_REASON, liveMediaKeyAction(false, LivePauseAvailability.OFF))
        assertEquals(LiveMediaKeyAction.PASS_THROUGH, liveMediaKeyAction(false, LivePauseAvailability.NONE))
    }

    @Test
    fun recordingUsesVerticalDpadToRevealControls() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.RECORDING,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = false,
        )
        assertEquals(
            PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_CENTER),
        )
        for (key in listOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            assertEquals(PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE, playerKeyAction(ctx, key))
        }
        assertEquals(
            PlayerKeyAction.REVEAL_CONTROLS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_UP),
        )
        assertEquals(
            PlayerKeyAction.REVEAL_CONTROLS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_DOWN),
        )
        assertEquals(
            PlayerKeyAction.SEEK_BACK,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerKeyAction.SEEK_FORWARD,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_RIGHT),
        )
    }

    @Test
    fun openInfoLetsItsFocusedButtonHandleCenter() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = true,
            infoOpen = true,
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_CENTER),
        )
    }

    @Test
    fun dedicatedTvRemoteKeysOpenInfoAndChannels() {
        val live = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = true,
        )
        assertEquals(
            PlayerKeyAction.OPEN_INFO,
            playerKeyAction(live, KeyEvent.KEYCODE_INFO),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(live, KeyEvent.KEYCODE_TV_CONTENTS_MENU),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(live, KeyEvent.KEYCODE_TV_NUMBER_ENTRY),
        )
        assertEquals(
            PlayerKeyAction.OPEN_INFO,
            playerKeyAction(live.copy(controlsVisible = true), KeyEvent.KEYCODE_INFO),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(live, KeyEvent.KEYCODE_BOOKMARK),
        )
    }

    @Test
    fun optionKeysOpenOptionsFromEveryNonModalLiveLayer() {
        val hidden = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = true,
        )
        val contexts = listOf(
            hidden,
            hidden.copy(controlsVisible = true),
            hidden.copy(timeshiftAvailable = false),
            hidden.copy(controlsVisible = true, seekbarFocused = true),
            // Info, Stats, the drawer and another options page are replaced, not kept.
            hidden.copy(infoOpen = true),
            hidden.copy(drawerOpen = true),
            hidden.copy(controlsVisible = true, optionsOpen = true),
        )
        for (keyCode in OPTION_KEYS) {
            for (context in contexts) {
                assertEquals(
                    "$keyCode in $context",
                    PlayerKeyAction.OPEN_OPTIONS,
                    playerKeyAction(context, keyCode),
                )
            }
        }
    }

    @Test
    fun optionKeysDoNothingBehindAModalConfirmation() {
        val confirmation = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = true,
            infoOpen = true,
            confirmationOpen = true,
        )
        for (keyCode in OPTION_KEYS) {
            assertEquals(PlayerKeyAction.PASS_THROUGH, playerKeyAction(confirmation, keyCode))
        }
    }

    @Test
    fun menuOpensTheFullRootAndListKeysTheirShortListWithoutARootFallback() {
        for (openList in listOf(null, PlaybackOptionsPage.AUDIO, PlaybackOptionsPage.SUBTITLES)) {
            assertEquals(
                PlaybackOptionsKeyOutcome.OpenMenu,
                playbackOptionsKeyOutcome(KeyEvent.KEYCODE_MENU, quickListPage = openList),
            )
        }
        // No list open (or the full menu open): the key opens its own short list,
        // Subtitles included whether or not the channel has subtitles.
        assertEquals(
            PlaybackOptionsKeyOutcome.OpenQuickList(PlaybackOptionsPage.AUDIO),
            playbackOptionsKeyOutcome(KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, quickListPage = null),
        )
        assertEquals(
            PlaybackOptionsKeyOutcome.OpenQuickList(PlaybackOptionsPage.SUBTITLES),
            playbackOptionsKeyOutcome(KeyEvent.KEYCODE_CAPTIONS, quickListPage = null),
        )
        // The key of the open list moves down; the other key switches lists.
        assertEquals(
            PlaybackOptionsKeyOutcome.MoveDown,
            playbackOptionsKeyOutcome(
                KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
                quickListPage = PlaybackOptionsPage.AUDIO,
            ),
        )
        assertEquals(
            PlaybackOptionsKeyOutcome.MoveDown,
            playbackOptionsKeyOutcome(KeyEvent.KEYCODE_CAPTIONS, quickListPage = PlaybackOptionsPage.SUBTITLES),
        )
        assertEquals(
            PlaybackOptionsKeyOutcome.OpenQuickList(PlaybackOptionsPage.SUBTITLES),
            playbackOptionsKeyOutcome(KeyEvent.KEYCODE_CAPTIONS, quickListPage = PlaybackOptionsPage.AUDIO),
        )
        assertEquals(
            PlaybackOptionsKeyOutcome.OpenQuickList(PlaybackOptionsPage.AUDIO),
            playbackOptionsKeyOutcome(
                KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
                quickListPage = PlaybackOptionsPage.SUBTITLES,
            ),
        )
        assertEquals(null, playbackOptionsKeyOutcome(KeyEvent.KEYCODE_INFO, quickListPage = null))
        assertEquals(null, playbackOptionsKeyRequest(KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun ordinaryLiveBackClosesOnlyAfterChromeIsDismissed() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = false,
        )
        assertEquals(
            PlayerKeyAction.CLOSE_PLAYER,
            playerKeyAction(ctx, KeyEvent.KEYCODE_BACK),
        )
        val withControls = ctx.copy(controlsVisible = true)
        assertEquals(
            PlayerKeyAction.HIDE_CONTROLS,
            playerKeyAction(withControls, KeyEvent.KEYCODE_BACK),
        )
    }

    @Test
    fun nonTimeshiftLiveOpensTheShelfOnlyOnDedicatedListRemoteKeys() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = false,
            seekbarFocused = false,
            timeshiftAvailable = false,
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_TV_CONTENTS_MENU),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_BOOKMARK),
        )
        assertEquals(
            PlayerKeyAction.OPEN_CHANNELS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_TV_NUMBER_ENTRY),
        )
    }

    @Test
    fun controlsVisibleBackHidesControlsAndPassesOtherKeys() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.LIVE,
            controlsVisible = true,
            seekbarFocused = false,
            timeshiftAvailable = true,
        )
        assertEquals(
            PlayerKeyAction.HIDE_CONTROLS,
            playerKeyAction(ctx, KeyEvent.KEYCODE_BACK),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
    }

    @Test
    fun seekbarFocusedScrubsAndLeavesOnUpDown() {
        val ctx = PlayerKeyContext(
            surface = PlayerSurface.RECORDING,
            controlsVisible = true,
            seekbarFocused = true,
            timeshiftAvailable = false,
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_LEFT),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_RIGHT),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_UP),
        )
        assertEquals(
            PlayerKeyAction.PASS_THROUGH,
            playerKeyAction(ctx, KeyEvent.KEYCODE_DPAD_DOWN),
        )
    }

    @Test
    fun pickingCurrentChannelClosesDrawerWithoutRetuning() {
        assertEquals(ChannelPickAction.CLOSE_DRAWER, channelPickAction(ChannelId(33), ChannelId(33)))
        assertEquals(ChannelPickAction.TUNE, channelPickAction(ChannelId(33), ChannelId(34)))
        assertEquals(ChannelPickAction.TUNE, channelPickAction(null, ChannelId(33)))
    }

    @Test
    fun recoveryParentLetsFocusedRetryReceiveNavigationAndCenter() {
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_DPAD_UP))
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_DPAD_LEFT))
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_CHANNEL_UP))
        assertTrue(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_1))
    }

    @Test
    fun stopKeyClosesThePlayerItselfOnlyWithoutAnActiveTarget() {
        // No target (recovery, terminal error, never started): nothing for the session to
        // stop, so the first key down runs the screen's Stop button path.
        assertTrue(playerStopKeyClosesScreen(KeyEvent.KEYCODE_MEDIA_STOP, repeatCount = 0, hasActiveTarget = false))
        // A target plays: the media session handles Stop.
        assertFalse(playerStopKeyClosesScreen(KeyEvent.KEYCODE_MEDIA_STOP, repeatCount = 0, hasActiveTarget = true))
        // Auto-repeats never start a close of their own; the key cycle consumes them.
        assertFalse(playerStopKeyClosesScreen(KeyEvent.KEYCODE_MEDIA_STOP, repeatCount = 1, hasActiveTarget = false))
        assertFalse(playerStopKeyClosesScreen(KeyEvent.KEYCODE_BACK, repeatCount = 0, hasActiveTarget = false))
        assertFalse(playerStopKeyClosesScreen(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, repeatCount = 0, hasActiveTarget = false))
    }

    @Test
    fun stopKeyWithAnActiveTargetPassesThroughEveryPlayerStateToTheMediaSession() {
        assertFalse(playerParentConsumesRecoveryKey(KeyEvent.KEYCODE_MEDIA_STOP))
        for (surface in PlayerSurface.entries) {
            for (controlsVisible in listOf(false, true)) {
                for (overlay in 0..4) {
                    val ctx = PlayerKeyContext(
                        surface, controlsVisible = controlsVisible, seekbarFocused = false,
                        timeshiftAvailable = true,
                        optionsOpen = overlay == 1, infoOpen = overlay == 2,
                        drawerOpen = overlay == 3, confirmationOpen = overlay == 4,
                    )
                    assertEquals(PlayerKeyAction.PASS_THROUGH, playerKeyAction(ctx, KeyEvent.KEYCODE_MEDIA_STOP))
                }
            }
        }
    }

    @Test
    fun channelKeysTuneUnlessTheRailBrowsesWithThem() {
        assertEquals(ChannelKeyAction.BROWSE_LIST, playbackChannelKeyAction(railBrowsesChannelKeys = true))
        assertEquals(ChannelKeyAction.TUNE, playbackChannelKeyAction(railBrowsesChannelKeys = false))
    }

    private companion object {
        val OPTION_KEYS = listOf(
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
            KeyEvent.KEYCODE_CAPTIONS,
        )
    }

    private fun recordingKey(controlsVisible: Boolean, keyCode: Int, seekbarFocused: Boolean = false) = playerKeyAction(
        PlayerKeyContext(PlayerSurface.RECORDING, controlsVisible, seekbarFocused, timeshiftAvailable = false),
        keyCode,
    )

    @Test
    fun hiddenRecordingPlayerStepsPausesAndRevealsLikeLive() {
        assertEquals(PlayerKeyAction.SEEK_BACK, recordingKey(false, KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(PlayerKeyAction.SEEK_FORWARD, recordingKey(false, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(PlayerKeyAction.REVEAL_CONTROLS, recordingKey(false, KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(PlayerKeyAction.REVEAL_CONTROLS, recordingKey(false, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(PlayerKeyAction.REVEAL_AND_TOGGLE_PAUSE, recordingKey(false, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(PlayerKeyAction.HIDE_CONTROLS, recordingKey(true, KeyEvent.KEYCODE_BACK))
        assertEquals(PlayerKeyAction.CLOSE_PLAYER, recordingKey(false, KeyEvent.KEYCODE_BACK))
        // The live channel list keys have nothing to open on a recording.
        assertEquals(PlayerKeyAction.PASS_THROUGH, recordingKey(false, KeyEvent.KEYCODE_TV_CONTENTS_MENU))
    }

    @Test
    fun visibleRecordingControlsKeepDirectionKeysForTheirFocus() {
        listOf(
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
        ).forEach { keyCode ->
            assertEquals(PlayerKeyAction.PASS_THROUGH, recordingKey(true, keyCode))
        }
    }

    @Test
    fun recordingStopKeyIsTheSessionsWithATargetAndClosesTheScreenWithout() {
        for (controlsVisible in listOf(false, true)) {
            assertEquals(PlayerKeyAction.PASS_THROUGH, recordingKey(controlsVisible, KeyEvent.KEYCODE_MEDIA_STOP))
        }
        // Without one the first key down closes the screen and opens a Stop key cycle,
        // which the screen's suppression consumes until the matching key up.
        assertTrue(playerStopKeyClosesScreen(KeyEvent.KEYCODE_MEDIA_STOP, repeatCount = 0, hasActiveTarget = false))
        assertTrue(playbackSuppressesRevealingKey(KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_STOP))
    }

    @Test
    fun recordingOptionKeysOpenOptionsWithControlsHiddenOrVisible() {
        for (keyCode in listOf(
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK,
            KeyEvent.KEYCODE_CAPTIONS,
        )) {
            for (controlsVisible in listOf(false, true)) {
                assertEquals("$keyCode visible=$controlsVisible", PlayerKeyAction.OPEN_OPTIONS, recordingKey(controlsVisible, keyCode))
            }
            assertEquals(PlayerKeyAction.OPEN_OPTIONS, recordingKey(true, keyCode, seekbarFocused = true))
        }
    }
}
