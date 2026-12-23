package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import at.bernhardberger.tvhplayer.settings.UserProfiles
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ApplianceLaunchRequest(
    val id: Long,
    val destination: ApplianceEntryDestination = ApplianceEntryDestination.LIVE,
)

data class ApplianceLaunchTarget(
    val request: ApplianceLaunchRequest,
    val channelId: ChannelId,
    val channelName: String,
) {
    fun matchesPlayer(
        channelId: ChannelId,
        channelName: String,
    ): Boolean =
        this.channelId == channelId &&
            this.channelName == channelName
}

sealed interface ApplianceLaunchState {
    data object Idle : ApplianceLaunchState
    data class Pending(val request: ApplianceLaunchRequest) : ApplianceLaunchState
    data class Entering(val target: ApplianceLaunchTarget) : ApplianceLaunchState
}

class ApplianceLaunchRequests(
    restoredRequestId: Long? = null,
    private val onRetainedRequestIdChanged: (Long?) -> Unit = {},
    /**
     * Notes the viewer's playback intent for every launch request (appliance entry and
     * startup autoplay). The live player such a request opens starts its channel itself
     * and must not take an earlier user stop, such as the root exit before a relaunch
     * in the same process, for the latest playback event.
     */
    private val onLaunchRequested: () -> Unit = {},
) {
    private val nextRequestId = AtomicLong(restoredRequestId?.coerceAtLeast(0L) ?: 0L)
    private val _state = MutableStateFlow<ApplianceLaunchState>(
        restoredRequestId?.let { requestId ->
            ApplianceLaunchState.Pending(ApplianceLaunchRequest(requestId))
        } ?: ApplianceLaunchState.Idle,
    )
    val state = _state.asStateFlow()
    private var profile: ServerProfileReadResult? = null

    // AppRoot writes these on Main. Retain them across Activity recreation, not process death.
    // A profile publication may retire a request before the startup chooser can hand it off.
    /** The newest explicit entry, live included; the startup chooser hands it to the chosen profile. */
    internal var startupChooserDestination: ApplianceEntryDestination? = null
    internal var startupChooserSelectedProfileId: String? = null
    internal var startupRoutingUsers: UserProfiles? = null

    @Synchronized
    fun observeProfile(current: ServerProfileReadResult) {
        if (profile != null && profile !== current) cancel(_state.value)
        profile = current
    }

    @Synchronized
    fun request(destination: ApplianceEntryDestination = ApplianceEntryDestination.LIVE) {
        if (destination == ApplianceEntryDestination.LIVE) onLaunchRequested()
        while (true) {
            val previous = _state.value
            val pendingGuide = previous is ApplianceLaunchState.Pending &&
                previous.request.destination != ApplianceEntryDestination.LIVE
            if (previous != ApplianceLaunchState.Idle &&
                destination == ApplianceEntryDestination.LIVE && !pendingGuide) {
                return
            }

            val pending = ApplianceLaunchState.Pending(
                ApplianceLaunchRequest(
                    nextRequestId.updateAndGet { currentId ->
                        check(currentId < Long.MAX_VALUE) { "Launch request ID exhausted" }
                        currentId + 1L
                    },
                    destination = destination,
                )
            )
            // Guide navigation is activity/ViewModel-local, not a retained autoplay request.
            // Restoring a consumed entry intent must never reopen the Guide.
            val retainedId = pending.request.id.takeIf { destination == ApplianceEntryDestination.LIVE }
            if (transition(previous, pending, retainedId)) return
        }
    }

    @Synchronized
    fun requestEntry(destination: ApplianceEntryDestination, isPlayerVisible: Boolean) {
        startupChooserDestination = destination
        if (destination == ApplianceEntryDestination.LIVE && isPlayerVisible) {
            val pending = _state.value as? ApplianceLaunchState.Pending
            if (pending != null && pending.request.destination != ApplianceEntryDestination.LIVE) cancel(pending)
            return
        }
        request(destination)
    }

    @Synchronized
    fun requestStartup(autoStartPlayback: Boolean) {
        val pending = _state.value as? ApplianceLaunchState.Pending
        if (pending != null && pending.request.destination != ApplianceEntryDestination.LIVE) return
        if (autoStartPlayback) request()
    }

    @Synchronized
    internal fun redirectBrowseEntryToLive(isLivePlayerVisible: Boolean) {
        val pending = _state.value as? ApplianceLaunchState.Pending ?: return
        if (pending.request.destination != ApplianceEntryDestination.LIVE) {
            requestEntry(ApplianceEntryDestination.LIVE, isLivePlayerVisible)
        }
    }

    @Synchronized
    fun resolve(
        request: ApplianceLaunchRequest,
        readiness: CurrentChannelReadiness,
        persistedId: ChannelId?,
    ): ApplianceLaunchTarget? {
        if (request.destination != ApplianceEntryDestination.LIVE) return null
        val ready = readiness as? CurrentChannelReadiness.Ready ?: return null
        val channelId = LastPlayedChannelPolicy.resolve(
            orderedIds = orderBrowseChannels(ready.channels).map { it.id },
            persistedId = persistedId,
        ) ?: return null
        val channel = ready.channels.firstOrNull { it.id == channelId } ?: return null
        val target = ApplianceLaunchTarget(
            request = request,
            channelId = channel.id,
            channelName = channel.name.orEmpty(),
        )
        val pending = ApplianceLaunchState.Pending(request)

        return if (transition(pending, ApplianceLaunchState.Entering(target), request.id)) {
            target
        } else {
            null
        }
    }

    @Synchronized
    fun cancel(expectedState: ApplianceLaunchState): Boolean {
        if (expectedState == ApplianceLaunchState.Idle) return false
        return transition(expectedState, ApplianceLaunchState.Idle, retainedRequestId = null)
    }

    fun isEntering(target: ApplianceLaunchTarget): Boolean =
        _state.value == ApplianceLaunchState.Entering(target)

    @Synchronized
    fun completePlayerVisibility(
        target: ApplianceLaunchTarget,
        channelId: ChannelId,
        channelName: String,
    ): Boolean {
        if (!target.matchesPlayer(channelId, channelName)) return false
        return transition(
            ApplianceLaunchState.Entering(target),
            ApplianceLaunchState.Idle,
            retainedRequestId = null,
        )
    }

    private fun transition(
        expectedState: ApplianceLaunchState,
        newState: ApplianceLaunchState,
        retainedRequestId: Long?,
    ): Boolean {
        if (!_state.compareAndSet(expectedState, newState)) return false
        onRetainedRequestIdChanged(retainedRequestId)
        return true
    }
}
