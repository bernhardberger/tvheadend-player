package at.bernhardberger.tvhplayer.core

enum class MainStartupMessageKind {
    PREPARING,
    CONNECTING,
    SYNCING_METADATA,
    WAITING_FOR_CURRENT_CHANNEL_METADATA,
    RECONNECTING,
    STARTING_TELEVISION,
    RESUMING_PLAYBACK,
}

sealed interface MainStartupPresentation {
    data object Inactive : MainStartupPresentation

    data class Passive(
        val messageKind: MainStartupMessageKind,
    ) : MainStartupPresentation

    /** A connection condition from the catalog with the actions available to the viewer. */
    data class Actionable(val error: AppError, val automaticRetry: Boolean = false) : MainStartupPresentation

    data class Enter(val request: ApplianceLaunchRequest) : MainStartupPresentation
}

internal fun MainStartupPresentation.withSimpleRetry(): MainStartupPresentation {
    val failure = this as? MainStartupPresentation.Actionable ?: return this
    return failure.copy(error = failure.error.copy(actions = listOf(AppErrorAction.RETRY)), automaticRetry = true)
}

internal fun MainStartupPresentation.withoutConnectionSettings(): MainStartupPresentation {
    val failure = this as? MainStartupPresentation.Actionable ?: return this
    val error = failure.error
    val actions = error.actions - AppErrorAction.CONNECTION_SETTINGS
    if (actions.isEmpty() && error.condition == AppErrorCondition.RECONNECTING) {
        return MainStartupPresentation.Passive(MainStartupMessageKind.RECONNECTING)
    }
    return failure.copy(error = error.copy(actions = actions.ifEmpty { listOf(AppErrorAction.CLOSE) }))
}

fun mainStartupPresentation(
    startupState: MainStartupState,
    launchState: ApplianceLaunchState,
    connectionState: ConnectionUiState,
    currentChannelReadiness: CurrentChannelReadiness,
    channelStartAtMillis: Long? = null,
    nowMillis: Long = 0L,
): MainStartupPresentation {
    if (startupState is MainStartupState.ResolvingLocal) {
        return MainStartupPresentation.Passive(MainStartupMessageKind.PREPARING)
    }
    val pendingLaunch = when (launchState) {
        ApplianceLaunchState.Idle -> return MainStartupPresentation.Inactive
        is ApplianceLaunchState.Entering ->
            return MainStartupPresentation.Passive(MainStartupMessageKind.STARTING_TELEVISION)
        is ApplianceLaunchState.Pending -> launchState
    }

    return when (connectionState) {
        ConnectionUiState.Connecting ->
            MainStartupPresentation.Passive(MainStartupMessageKind.CONNECTING)
        ConnectionUiState.SyncingChannels ->
            MainStartupPresentation.Passive(
                MainStartupMessageKind.SYNCING_METADATA,
            )
        ConnectionUiState.Reconnecting ->
            MainStartupPresentation.Passive(MainStartupMessageKind.RECONNECTING)
        ConnectionUiState.Ready -> when (currentChannelReadiness) {
            CurrentChannelReadiness.Waiting,
            is CurrentChannelReadiness.Browsable ->
                MainStartupPresentation.Passive(
                    MainStartupMessageKind.WAITING_FOR_CURRENT_CHANNEL_METADATA,
                )
            is CurrentChannelReadiness.Ready -> if (currentChannelReadiness.channels.isEmpty()) {
                MainStartupPresentation.Actionable(noChannelsAppError())
            } else {
                MainStartupPresentation.Enter(pendingLaunch.request)
            }
        }
        // A pending LIVE request and its player share one automatic-recovery deadline.
        ConnectionUiState.NeedsConfiguration,
        ConnectionUiState.CredentialUnavailable,
        is ConnectionUiState.Error -> {
            val failure = waitingConnectionFailurePresentation(connectionState)
            val deferred = pendingLaunch.request.destination == ApplianceEntryDestination.LIVE &&
                channelStartAtMillis != null &&
                channelStartConnectionFailure(connectionState, channelStartAtMillis, nowMillis) == null
            if (deferred) {
                MainStartupPresentation.Passive(MainStartupMessageKind.RECONNECTING)
            } else {
                failure
            }
        }
    }
}

/**
 * A cold start without autoplay waits until the landing frame has drawn saved or current
 * channels, or an authoritative empty catalog (the no-channels screen).
 * [failure] is the [waitingConnectionFailure] it keeps showing while automatic attempts run.
 */
fun coldStartPresentation(
    connectionState: ConnectionUiState,
    currentChannelReadiness: CurrentChannelReadiness,
    failure: ConnectionUiState?,
    landingContentDrawn: Boolean = true,
): MainStartupPresentation {
    if (landingContentDrawn && (currentChannelReadiness.channelsAvailable() ||
        currentChannelReadiness is CurrentChannelReadiness.Ready)
    ) return MainStartupPresentation.Inactive
    failure?.let { return waitingConnectionFailurePresentation(it) }
    return when (connectionState) {
        ConnectionUiState.Connecting -> MainStartupPresentation.Passive(MainStartupMessageKind.CONNECTING)
        ConnectionUiState.SyncingChannels -> MainStartupPresentation.Passive(MainStartupMessageKind.SYNCING_METADATA)
        ConnectionUiState.Reconnecting -> MainStartupPresentation.Passive(MainStartupMessageKind.RECONNECTING)
        ConnectionUiState.Ready ->
            MainStartupPresentation.Passive(MainStartupMessageKind.WAITING_FOR_CURRENT_CHANNEL_METADATA)
        // Failures show only as [failure]: none here is the viewer's retry leaving the old one.
        ConnectionUiState.NeedsConfiguration,
        ConnectionUiState.CredentialUnavailable,
        is ConnectionUiState.Error -> MainStartupPresentation.Passive(MainStartupMessageKind.CONNECTING)
    }
}

/** Channels a browse screen can draw now: saved ones before the session is ready, or current ones. */
fun CurrentChannelReadiness.channelsAvailable(): Boolean = when (this) {
    CurrentChannelReadiness.Waiting -> false
    is CurrentChannelReadiness.Browsable -> channels.isNotEmpty()
    is CurrentChannelReadiness.Ready -> channels.isNotEmpty()
}

/**
 * The failure a surface waiting for its first connection shows: the current one, else the one
 * before while the automatic attempts after it run, so its actions stay put. Synchronizing or
 * Ready ends it.
 */
fun waitingConnectionFailure(
    connectionState: ConnectionUiState,
    previous: ConnectionUiState?,
): ConnectionUiState? = when (connectionState) {
    ConnectionUiState.NeedsConfiguration,
    ConnectionUiState.CredentialUnavailable,
    is ConnectionUiState.Error -> connectionState
    ConnectionUiState.Connecting,
    ConnectionUiState.Reconnecting -> previous
    ConnectionUiState.SyncingChannels,
    ConnectionUiState.Ready -> null
}

/**
 * [waitingConnectionFailure] across observations. The viewer's retry hides the failure it retries
 * until the connection leaves it, so the next attempt shows as connecting, not as the old failure.
 */
data class WaitingConnectionFailure(
    val latched: ConnectionUiState? = null,
    val retrying: Boolean = false,
) {
    fun shown(connectionState: ConnectionUiState): ConnectionUiState? =
        if (retrying) null else waitingConnectionFailure(connectionState, latched)

    fun observe(connectionState: ConnectionUiState): WaitingConnectionFailure = when {
        retrying && waitingConnectionFailure(connectionState, null) != null -> this
        else -> WaitingConnectionFailure(latched = waitingConnectionFailure(connectionState, latched.takeUnless { retrying }))
    }

    fun retry(): WaitingConnectionFailure = WaitingConnectionFailure(retrying = true)
}

internal const val CHANNEL_START_CONNECTION_GRACE_MILLIS = 15_000L

/** Only automatic connection recovery is quiet during a live channel entry/resume. */
internal fun channelStartConnectionFailure(
    failure: ConnectionUiState?,
    startedAtMillis: Long,
    nowMillis: Long,
): ConnectionUiState? = failure.takeUnless {
    it?.toAppError()?.condition == AppErrorCondition.RECONNECTING &&
        nowMillis - startedAtMillis < CHANNEL_START_CONNECTION_GRACE_MILLIS
}

/**
 * The recovery of a surface waiting for its first connection: the catalog's error for [failure]
 * with the buttons the SDK's guidance offers. While the connection retries by itself (110) that is
 * Connection settings only; the reconnecting text tells the viewer an attempt is on its way.
 */
fun waitingConnectionFailurePresentation(failure: ConnectionUiState): MainStartupPresentation.Actionable =
    MainStartupPresentation.Actionable(failure.toAppError() ?: AppErrorCondition.NOT_CONFIGURED.toAppError())

/** Shown cold-start screens stay at least this long, so they can be read; one never shown waits for nothing. */
internal const val ColdStartMinimumVisibleMillis = 500L

/** How much longer a cold-start screen first shown at [shownAtMillis] stays before it may leave. */
fun coldStartRemainingVisibleMillis(shownAtMillis: Long?, nowMillis: Long): Long =
    shownAtMillis?.let { (it + ColdStartMinimumVisibleMillis - nowMillis).coerceAtLeast(0L) } ?: 0L
