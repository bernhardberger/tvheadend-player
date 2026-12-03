package at.bernhardberger.tvhplayer.ui.player

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import android.view.KeyEvent as AndroidKeyEvent
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.AppErrorAction
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.MainStartupMessageKind
import at.bernhardberger.tvhplayer.core.MainStartupPresentation
import at.bernhardberger.tvhplayer.core.WaitingConnectionFailure
import at.bernhardberger.tvhplayer.core.CHANNEL_START_CONNECTION_GRACE_MILLIS
import at.bernhardberger.tvhplayer.core.channelStartConnectionFailure
import at.bernhardberger.tvhplayer.core.toConnectionUiState
import at.bernhardberger.tvhplayer.core.waitingConnectionFailurePresentation
import at.bernhardberger.tvhplayer.core.withoutConnectionSettings
import at.bernhardberger.tvhplayer.core.withSimpleRetry
import at.bernhardberger.tvhplayer.ui.common.AppErrorText
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.TvRecoveryAction
import at.bernhardberger.tvhplayer.ui.components.TvRecoveryOverlay
import at.bernhardberger.tvhplayer.ui.startup.ChannelStartupSurface
import kotlinx.coroutines.delay

/**
 * A live entry or foreground resume waits here while it has no session. The runtime owns
 * the start's lifetime; a connection lost after its first picture uses normal player recovery.
 * [connection] is AppRoot's profile-aware
 * state, so a missing or unavailable profile shows its recovery instead of connecting forever.
 */
@Stable
internal class LivePlayerServerWaitState(
    private val hasSession: State<Boolean>,
    private val observation: State<SessionObservation>,
    private val connection: State<ConnectionUiState>,
    private val close: PlayerClose,
    private val onReconnect: State<() -> Unit>,
    private val onOpenConnectionSettings: State<(() -> Unit)?>,
    private val channelStartAtMillis: Long?,
    private val nowMillis: State<Long>,
    private val playerRecovery: State<Boolean>,
    private val sessionSeen: State<Boolean>,
    private val simpleMode: State<Boolean>,
    private val blockedKeys: MutableSet<Int>,
) {
    /** The observation the wait shows its channel logo for: its profile names the saved copy. */
    val artworkObservation: SessionObservation get() = observation.value
    private var failures by mutableStateOf(WaitingConnectionFailure())
    val waitingForFirstSession: Boolean get() = !sessionSeen.value
    val canOpenConnectionSettings: Boolean get() = onOpenConnectionSettings.value != null

    /** Passive while connecting or retrying without an action; null when not waiting. */
    val presentation: MainStartupPresentation?
        get() = when {
            playerRecovery.value -> null
            channelStartAtMillis != null && hasSession.value ->
                MainStartupPresentation.Passive(MainStartupMessageKind.STARTING_TELEVISION)
            hasSession.value || channelStartAtMillis == null && sessionSeen.value -> null
            else -> failureState?.let {
                val failure = waitingConnectionFailurePresentation(it)
                when {
                    simpleMode.value -> failure.withSimpleRetry()
                    canOpenConnectionSettings -> failure
                    else -> failure.withoutConnectionSettings()
                }
            }
                ?: MainStartupPresentation.Passive(MainStartupMessageKind.CONNECTING)
        }

    private val failureState: ConnectionUiState?
        get() {
            val failure = failures.shown(connection.value)
            return if (channelStartAtMillis == null) failure
            else channelStartConnectionFailure(failure, channelStartAtMillis, nowMillis.value)
        }

    /** Applied after each composition. */
    fun observed() {
        failures = when {
            hasSession.value -> WaitingConnectionFailure()
            simpleMode.value && connection.value == ConnectionUiState.SyncingChannels -> failures
            else -> failures.observe(connection.value)
        }
    }

    fun retry() {
        if (!simpleMode.value) failures = failures.retry()
        onReconnect.value()
    }

    /** Connection settings leaves through [close], so nothing of this screen starts meanwhile. */
    fun openConnectionSettings() {
        val open = onOpenConnectionSettings.value ?: return
        close.close()
        open()
    }

    fun closePlayer() = close.close()

    /**
     * A panel keeps its navigation during either kind of wait. Other keys are blocked for
     * their full cycle, even if the wait ends or the panel closes before key-up.
     */
    fun consumesKey(event: KeyEvent, panelOwnsWait: Boolean, panelKey: Boolean): Boolean {
        val native = event.nativeKeyEvent
        val code = native.keyCode
        if (code in blockedKeys) {
            if (native.action == AndroidKeyEvent.ACTION_UP) blockedKeys.remove(code)
            return true
        }
        val wait = presentation ?: return false
        if (code == AndroidKeyEvent.KEYCODE_BACK || (panelOwnsWait && panelKey) ||
            (!panelOwnsWait && wait !is MainStartupPresentation.Passive) ||
            at.bernhardberger.tvhplayer.ui.startup.startupSystemKey(code)) return false
        if (native.action == AndroidKeyEvent.ACTION_DOWN) blockedKeys.add(code)
        return true
    }

}

@Composable
internal fun rememberLivePlayerServerWait(
    observation: State<SessionObservation>,
    sessionReady: Boolean,
    connectionUiState: ConnectionUiState?,
    close: PlayerClose,
    onReconnect: () -> Unit,
    onOpenConnectionSettings: (() -> Unit)?,
    channelStartAtMillis: Long?,
    playerRecovery: Boolean = false,
    simpleMode: Boolean = false,
): LivePlayerServerWaitState {
    val hasSession = rememberUpdatedState(sessionReady)
    // Ordinary entries wait only for their first session, never again for a later loss.
    val sessionSeen = remember(close) { mutableStateOf(sessionReady) }
    val suppliedConnection = rememberUpdatedState(connectionUiState)
    val connection = remember(observation) {
        derivedStateOf(structuralEqualityPolicy()) {
            suppliedConnection.value ?: observation.value.sessionState.toConnectionUiState()
        }
    }
    val reconnect = rememberUpdatedState(onReconnect)
    val connectionSettings = rememberUpdatedState(onOpenConnectionSettings)
    val now = remember(channelStartAtMillis) { mutableStateOf(SystemClock.elapsedRealtime()) }
    val recovery = rememberUpdatedState(playerRecovery)
    val simple = rememberUpdatedState(simpleMode)
    val blockedKeys = remember(close) { mutableSetOf<Int>() }
    LaunchedEffect(channelStartAtMillis) {
        if (channelStartAtMillis != null) {
            delay((channelStartAtMillis + CHANNEL_START_CONNECTION_GRACE_MILLIS - now.value).coerceAtLeast(0L))
            now.value = channelStartAtMillis + CHANNEL_START_CONNECTION_GRACE_MILLIS
        }
    }
    val state = remember(close, channelStartAtMillis, observation, connection) {
        LivePlayerServerWaitState(
            hasSession, observation, connection, close, reconnect, connectionSettings,
            channelStartAtMillis, now, recovery, sessionSeen, simple, blockedKeys,
        )
    }
    SideEffect {
        if (hasSession.value) sessionSeen.value = true
        state.observed()
    }
    return state
}

/**
 * The wait of [state]: the channel, the connecting text and the player's busy ring, with no
 * action, then the player's recovery overlay with the catalog's actions once connecting failed.
 */
@Composable
internal fun LivePlayerServerWait(
    state: LivePlayerServerWaitState,
    channel: Channel?,
    channelName: String,
    rootFocus: FocusRequester,
    motionEnabled: Boolean = ValueAnimator.areAnimatorsEnabled(),
    announceStatus: Boolean = true,
    freshStart: Boolean = false,
    simpleRetry: SimpleRetry? = null,
    visible: Boolean = true,
) {
    val presentation = state.presentation.takeIf { visible }
    val passive = presentation as? MainStartupPresentation.Passive
    val connecting = passive != null
    // Nothing here takes focus; the screen keeps it, so a key reaches no action behind the wait.
    LaunchedEffect(connecting) { if (connecting) runCatching { rootFocus.requestFocus() } }
    AnimatedVisibility(
        visible = connecting,
        enter = fadeIn(tween(if (motionEnabled) PlayerMotion.MediumMs else 0, easing = PlayerMotion.Standard)),
        exit = fadeOut(tween(
            if (motionEnabled) PlayerMotion.MediumMs else 0, easing = PlayerMotion.StandardAccelerate,
        )),
    ) {
        ProvideArtworkSession(state.artworkObservation.currentSession, state.artworkObservation) {
            ChannelStartupSurface(
                channel = channel,
                channelName = channelName,
                status = stringResource(when (passive?.messageKind) {
                    MainStartupMessageKind.STARTING_TELEVISION -> R.string.main_startup_message_starting
                    MainStartupMessageKind.RECONNECTING -> R.string.main_startup_message_reconnecting
                    else -> R.string.main_startup_message_connecting
                }),
                modifier = Modifier.testTag(LivePlayerServerWaitTag),
                motionEnabled = motionEnabled,
                announceStatus = announceStatus,
                freshStart = freshStart,
                tuningChannel = channel?.takeIf { freshStart &&
                    passive?.messageKind == MainStartupMessageKind.STARTING_TELEVISION },
            )
        }
    }
    val actionable = presentation as? MainStartupPresentation.Actionable
    val current = actionable?.error
    val retry = simpleRetry.takeIf { actionable?.automaticRetry == true }
    // The exit keeps the failure it showed, so its actions do not turn into a spinner while it fades.
    val failure = rememberLastShown(current)
    val context = LocalContext.current
    val text = remember(context) { AppErrorText(context) }
    TvRecoveryOverlay(
        visible = current != null,
        message = failure?.let { text.title(it.condition) }.orEmpty(),
        detail = if (retry != null) simpleRetryDetail(text, failure?.condition)
            else failure?.let { text.paragraph(it.condition) },
        status = retry?.status(text),
        busy = retry != null,
        icon = painterResource(AppR.drawable.ic_error_outlined),
        actions = failure?.actions.orEmpty().map { action ->
            when (action) {
                AppErrorAction.RETRY -> retry?.retryNow ?: state::retry
                AppErrorAction.CONNECTION_SETTINGS -> state::openConnectionSettings
                AppErrorAction.CLOSE -> state::closePlayer
            }.let { TvRecoveryAction(text.label(action), it) }
        },
    )
}

internal const val LivePlayerServerWaitTag = "player-server-wait"
