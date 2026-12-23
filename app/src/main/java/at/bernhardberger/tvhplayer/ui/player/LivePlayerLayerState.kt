package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.profiling.profileTrace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import at.bernhardberger.tvhplayer.core.PlayerForegroundLayer
import at.bernhardberger.tvhplayer.core.PlayerForegroundContext
import at.bernhardberger.tvhplayer.core.PlayerSeekPreviewPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val LIVE_PLAYER_AUTO_HIDE_MS = 5_000L

/** Actions Back from the rail returns to: every action-row button the rail can be entered from. */
private val RailReturnActions = setOf(
    "player-pause", "player-stop", "player-record", "player-audio", "player-info", "player-schedule", "player-guide",
    "player-settings", "player-recordings",
)

/**
 * The live player's layers: the shared [core] plus the channel drawer, the schedule and
 * the recording confirmation only live TV has.
 */
@Stable
internal class LivePlayerLayerState(
    private val scope: CoroutineScope,
    autoHideTimeoutMillis: Long,
    bannerTimeoutMillis: Long = PLAYER_BANNER_MS,
) {
    var channelDrawerOpen by mutableStateOf(false)
        private set

    var scheduleOpen by mutableStateOf(false)
        private set
    var scheduleDetails by mutableStateOf<at.bernhardberger.tvheadend.sdk.core.EpgEvent?>(null)
        private set

    var confirmationVisible by mutableStateOf(false)
        private set
    var recordingsOpen by mutableStateOf(false)
        private set
    var recordingFocus by mutableStateOf<at.bernhardberger.tvheadend.sdk.core.DvrEntryId?>(null)
        private set
    private var recordingStart: Job? = null
    var recordingStartInstalling by mutableStateOf(false)
        private set

    /** Info, the options and the chrome; the drawer and the schedule cover the chrome too. */
    val core = PlayerLayerState(
        scope = scope,
        autoHideTimeoutMillis = autoHideTimeoutMillis,
        bannerTimeoutMillis = bannerTimeoutMillis,
        // Over the full menu, focus returns to the gear the menu belongs to.
        quickListOverMenuReturn = "player-settings",
        screenLayerOpen = { channelDrawerOpen || scheduleOpen || recordingsOpen || confirmationVisible },
        closeScreenLayers = {
            channelDrawerOpen = false
            confirmationVisible = false
            dismissRecordings()
        },
    )

    fun openRecordings(focus: at.bernhardberger.tvheadend.sdk.core.DvrEntryId? = null) {
        core.yieldToScreenLayer()
        recordingFocus = focus
        recordingsOpen = true
    }

    fun closeRecordings(showControls: Boolean = true) {
        if (recordingStartInstalling) return
        dismissRecordings()
        if (!showControls) {
            core.restoreControl = null
            core.chrome.hideControls()
            return
        }
        core.restoreControl = "player-recordings"
        showControls()
    }

    private fun dismissRecordings() {
        recordingsOpen = false
        cancelRecordingStart()
    }

    fun cancelRecordingStart(): Boolean {
        if (recordingStartInstalling) return false
        recordingStart?.cancel()
        return true
    }

    fun startRecordingFromList(play: suspend (onInstalling: () -> Unit) -> Unit) {
        if (!recordingsOpen || recordingStart?.isActive == true) return
        val previous = recordingStart
        recordingStart = scope.launch {
            previous?.join()
            try {
                play { recordingStartInstalling = true }
            } finally {
                recordingStartInstalling = false
            }
        }
    }

    fun showScheduleDetails(event: at.bernhardberger.tvheadend.sdk.core.EpgEvent?) {
        scheduleDetails = event
    }

    private var scheduleReturnControls = true
    private var scheduleReturnLayer = PlayerForegroundLayer.CONTROLS
    private var scheduleReturnAction = "player-schedule"
    private var infoReturnControls = true
    private var railReturnControls = true

    fun openSchedule(fromKey: Boolean = false) {
        scheduleReturnControls = !fromKey || core.chrome.controlsVisible
        scheduleReturnLayer = if (fromKey) at.bernhardberger.tvhplayer.core.playerForegroundLayer(foregroundContext())
            else PlayerForegroundLayer.CONTROLS
        scheduleReturnAction = if (fromKey && core.chrome.controlsVisible) lastFocusedAction ?: "player-pause"
            else "player-schedule"
        confirmationVisible = false
        scheduleDetails = null
        channelDrawerOpen = false
        core.yieldToScreenLayer()
        scheduleOpen = true
    }

    fun closeSchedule(showControls: Boolean? = null) {
        scheduleOpen = false
        scheduleDetails = null
        if (showControls == null) when (scheduleReturnLayer) {
            PlayerForegroundLayer.INFO -> { core.reopenInfo(); return }
            PlayerForegroundLayer.CHANNEL_DRAWER -> { channelDrawerOpen = true; return }
            else -> Unit
        }
        if (showControls ?: scheduleReturnControls) {
            core.restoreControl = scheduleReturnAction
            this.showControls()
        } else { core.restoreControl = null; core.chrome.hideControls() }
    }

    /** Simple mode's GUIDE, from the remote key and from a companion entry on the visible live player. */
    fun toggleSchedule(
        foregroundLayer: PlayerForegroundLayer = at.bernhardberger.tvhplayer.core.playerForegroundLayer(foregroundContext()),
        openingKeyCode: Int? = null,
        prepare: () -> Unit = {},
    ) {
        // Options own a preview/undo session; do not dispose it to cover it with Schedule.
        if (core.optionsPage != null) return
        if (foregroundLayer in setOf(PlayerForegroundLayer.RECOVERY, PlayerForegroundLayer.TERMINAL_ERROR,
                PlayerForegroundLayer.CONFIRMATION, PlayerForegroundLayer.RECORDINGS)) return
        openingKeyCode?.let(core::beginOpeningKeyCycle)
        if (scheduleOpen) closeSchedule() else {
            prepare()
            openSchedule(fromKey = true)
        }
    }

    /** Simple mode's DVR key toggles the recordings list and, like GUIDE, owns its whole cycle. */
    fun handleRecordingsKey(event: KeyEvent, foregroundLayer: PlayerForegroundLayer, prepare: () -> Unit): Boolean {
        val code = event.nativeKeyEvent.keyCode
        if (code != AndroidKeyEvent.KEYCODE_DVR) return false
        if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) return true
        when (foregroundLayer) {
            PlayerForegroundLayer.RECORDINGS -> closeRecordings()
            // These own their answer, retry or preview until they are done.
            PlayerForegroundLayer.CONFIRMATION, PlayerForegroundLayer.RECOVERY, PlayerForegroundLayer.TERMINAL_ERROR,
            PlayerForegroundLayer.OPTIONS_ROOT, PlayerForegroundLayer.OPTIONS_DETAIL,
            PlayerForegroundLayer.OPTIONS_QUICK_LIST -> Unit
            else -> {
                prepare()
                if (scheduleOpen) closeSchedule(showControls = false)
                channelDrawerOpen = false
                openRecordings()
            }
        }
        return true
    }

    /**
     * In Simple mode GUIDE toggles the schedule and owns its whole cycle; navigation in the sheet must not become a
     * player seek/reveal.
     */
    fun handleScheduleKey(
        event: KeyEvent,
        foregroundLayer: PlayerForegroundLayer = at.bernhardberger.tvhplayer.core.playerForegroundLayer(foregroundContext()),
        prepare: () -> Unit = {},
        guideOpensSchedule: Boolean = false,
    ): Boolean? {
        val code = event.nativeKeyEvent.keyCode
        if (scheduleOpen && core.consumesRevealingKey(event)) return true
        if (guideOpensSchedule && code == AndroidKeyEvent.KEYCODE_GUIDE) {
            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                toggleSchedule(foregroundLayer, code, prepare)
            }
            if (event.type == KeyEventType.KeyUp) core.endOpeningKeyCycle(code)
            return true
        }
        if (!scheduleOpen) return null
        if (at.bernhardberger.tvhplayer.core.ChannelNavigation.digitForKeyCode(code) != null ||
            at.bernhardberger.tvhplayer.core.ChannelNavigation.directionForKeyCode(code) != null) {
            if (event.type == KeyEventType.KeyDown) closeSchedule(showControls = false)
            return null
        }
        // The sheet owns Back through its rows, tabs and details, plus ordinary navigation.
        // Like Info, it suppresses playback/options shortcuts.
        return when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN,
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER, AndroidKeyEvent.KEYCODE_BACK,
            AndroidKeyEvent.KEYCODE_MENU -> false
            else -> true
        }
    }

    var infoFromRail by mutableStateOf(false)
        private set
    /** The rail stays expanded while its page steps down to the schedule and back. */
    val channelRailPresented: Boolean get() = channelDrawerOpen || (core.infoOpen && infoFromRail)

    private var lastFocusedAction: String? = null
    private var channelDrawerReturnAction: String? = null

    fun onActionFocused(action: String) = profileTrace("P44:focus:control") {
        lastFocusedAction = action.takeIf { it in RailReturnActions } ?: lastFocusedAction
        core.onActionFocused(action)
    }

    fun dismissChannelDrawer() {
        channelDrawerOpen = false
        if (railReturnControls) {
            core.restoreControl = channelDrawerReturnAction ?: "player-pause"
            showControls()
        } else core.chrome.hideControls()
    }

    fun onChannelTuneRequested() {
        if (scheduleOpen) closeSchedule(showControls = false)
        if (core.chrome.hidden) {
            core.chrome.peekBanner()
            return
        }
        // Quick-zap owns focus until explicitly dismissed, including a failed tune.
        if (!channelDrawerOpen) core.chrome.showControls(PlayerControlsEntry.FADE)
    }

    /** A failed tune: with hidden chrome the centre message replaces the Banner. */
    fun onChannelUnavailable() {
        if (core.chrome.hidden) core.chrome.hideBanner() else onChannelTuneRequested()
    }

    /** A programme boundary on the watched channel at the live edge; the caller checks the policy. */
    fun onProgrammeChanged() {
        core.chrome.peekBanner()
    }

    /** Reveals the controls in place of the channel drawer. */
    fun showControls() {
        channelDrawerOpen = false
        core.chrome.showControls()
    }

    fun openInfo(fromKey: Boolean = false) {
        infoReturnControls = !fromKey || core.chrome.controlsVisible
        infoFromRail = channelDrawerOpen
        core.openInfo()
    }

    fun closeInfo(returnToRail: Boolean = false) {
        confirmationVisible = false
        if (returnToRail) {
            core.closeInfo(controls = null)
            // Resume the same rail visit, including its original controls focus target.
            channelDrawerOpen = true
            core.chrome.yieldToLayer(controls = false)
        } else core.closeInfo(controls = infoReturnControls)
    }

    fun showConfirmation() {
        confirmationVisible = true
        core.chrome.yieldToLayer()
    }

    fun dismissConfirmation() {
        confirmationVisible = false
    }

    fun openChannelDrawer(fromKey: Boolean = false) {
        railReturnControls = !fromKey || core.chrome.controlsVisible
        channelDrawerReturnAction = lastFocusedAction.takeIf { core.chrome.controlsVisible }
        core.restoreControl = null
        confirmationVisible = false
        core.yieldToScreenLayer()
        channelDrawerOpen = true
    }

    fun closeChannelDrawer() {
        channelDrawerOpen = false
    }

    fun foregroundContext(
        numberEntryVisible: Boolean = false,
        recoveryVisible: Boolean = false,
        terminalErrorVisible: Boolean = false,
        seekPreviewPhase: PlayerSeekPreviewPhase = PlayerSeekPreviewPhase.NONE,
    ) = PlayerForegroundContext(
        confirmationVisible = confirmationVisible,
        infoVisible = core.infoOpen && !confirmationVisible,
        optionsPage = core.optionsPage,
        optionsQuickList = core.optionsQuickList && core.optionsPage != null,
        numberEntryVisible = numberEntryVisible,
        channelDrawerVisible = channelDrawerOpen && !core.chrome.controlsVisible && !core.infoOpen,
        recoveryVisible = recoveryVisible,
        terminalErrorVisible = terminalErrorVisible,
        seekPreviewPhase = seekPreviewPhase,
        controlsVisible = core.chrome.controlsVisible,
        scheduleVisible = scheduleOpen,
        recordingsVisible = recordingsOpen,
    )

    fun dispose() {
        core.dispose()
    }
}

@Composable
internal fun rememberLivePlayerLayerState(
    autoHideTimeoutMillis: Long = LIVE_PLAYER_AUTO_HIDE_MS,
): LivePlayerLayerState {
    val scope = rememberCoroutineScope()
    val state = remember(scope, autoHideTimeoutMillis) {
        LivePlayerLayerState(
            scope = scope,
            autoHideTimeoutMillis = autoHideTimeoutMillis,
        )
    }
    DisposableEffect(state) {
        onDispose(state::dispose)
    }
    return state
}
