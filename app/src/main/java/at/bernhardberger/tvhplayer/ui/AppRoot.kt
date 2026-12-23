@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.ui

import at.bernhardberger.tvheadend.sdk.core.Channel
import kotlinx.coroutines.flow.catch

import at.bernhardberger.tvhplayer.ui.components.ProvideWatchingProgress
import at.bernhardberger.tvhplayer.ui.components.railNowPlaying

import at.bernhardberger.tvhplayer.profiling.profileRouteDraw

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.platform.LocalContext
import at.bernhardberger.tvhplayer.BuildConfig
import kotlinx.coroutines.Dispatchers
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.structuralEqualityPolicy
import kotlinx.coroutines.delay
import at.bernhardberger.tvhplayer.core.CHANNEL_START_CONNECTION_GRACE_MILLIS
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvhplayer.core.ApplianceLaunchRequests
import at.bernhardberger.tvhplayer.core.ApplianceLaunchState
import at.bernhardberger.tvhplayer.core.ApplianceLaunchTarget
import at.bernhardberger.tvhplayer.core.WarmReturnOpportunity
import at.bernhardberger.tvhplayer.core.ApplianceEntryDestination
import at.bernhardberger.tvhplayer.core.ApplianceEntryPolicy
import at.bernhardberger.tvhplayer.core.ApplianceGuideEntryAction
import at.bernhardberger.tvhplayer.core.BackAction
import at.bernhardberger.tvhplayer.core.CurrentChannelReadiness
import at.bernhardberger.tvhplayer.core.ChannelNavigation
import at.bernhardberger.tvhplayer.core.AppErrorAction
import at.bernhardberger.tvhplayer.core.MainStartupMessageKind
import at.bernhardberger.tvhplayer.core.MainStartupLoadingTiming
import at.bernhardberger.tvhplayer.core.MainStartupPresentation
import at.bernhardberger.tvhplayer.core.withSimpleRetry
import at.bernhardberger.tvhplayer.ui.player.SimpleRetry
import at.bernhardberger.tvhplayer.ui.player.rememberSimpleRetry
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.MainStartupPlaybackOutcome
import at.bernhardberger.tvhplayer.core.mainStartupReturningToPlayback
import at.bernhardberger.tvhplayer.core.MainStartupReveal
import at.bernhardberger.tvhplayer.core.channelsAvailable
import at.bernhardberger.tvhplayer.core.MainStartupState
import at.bernhardberger.tvhplayer.core.mainStartupPresentation
import at.bernhardberger.tvhplayer.core.rootBackAction
import at.bernhardberger.tvhplayer.core.serverSettingsForRuntime
import at.bernhardberger.tvhplayer.core.showGlobalNavigationRail
import at.bernhardberger.tvhplayer.core.RecordingFinishedAction
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.recordingEndOffers
import at.bernhardberger.tvhplayer.core.recordingWasRemoved
import at.bernhardberger.tvhplayer.core.recordingFinishedAction
import at.bernhardberger.tvhplayer.core.shouldMountPersistentPlayerSurface
import at.bernhardberger.tvhplayer.core.shouldShowWarmPlaybackScrim
import at.bernhardberger.tvhplayer.core.shouldStopPlaybackWhileBrowsing
import at.bernhardberger.tvhplayer.core.shouldCoverWarmPlayback
import at.bernhardberger.tvhplayer.settings.WarmPlaybackMode
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvhplayer.playback.SurfaceFrameRateRequest
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.currentLivePlaybackSelection
import at.bernhardberger.tvhplayer.playback.currentRecordingPlaybackSelection
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.startup.rememberColdStart
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.ServerSettings
import at.bernhardberger.tvhplayer.settings.UiSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.settings.UserProfile
import at.bernhardberger.tvhplayer.settings.UserProfileMode
import at.bernhardberger.tvhplayer.settings.viewingPolicy
import at.bernhardberger.tvhplayer.settings.UserProfiles
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.common.AppClock
import at.bernhardberger.tvhplayer.ui.components.PrecomputeWallClockWidth
import at.bernhardberger.tvhplayer.ui.components.ProvideAppArtwork
import at.bernhardberger.tvhplayer.ui.components.SideRail
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import at.bernhardberger.tvhplayer.ui.player.AppDisplayMode
import at.bernhardberger.tvhplayer.ui.player.PlayerMotion
import at.bernhardberger.tvhplayer.ui.player.ChannelZapPacer
import at.bernhardberger.tvhplayer.ui.player.LocalSessionChannelStepAllowed
import at.bernhardberger.tvhplayer.ui.player.scheduleChannelZap
import at.bernhardberger.tvhplayer.ui.player.PlayerMotionFrame
import at.bernhardberger.tvhplayer.ui.player.PlayerVideoSurface
import at.bernhardberger.tvhplayer.ui.player.leaving
import at.bernhardberger.tvhplayer.ui.player.rememberTargetAspect
import at.bernhardberger.tvhplayer.ui.player.rememberVideoCoverFadeMillis
import at.bernhardberger.tvhplayer.ui.screens.OnboardingScreen
import at.bernhardberger.tvhplayer.ui.screens.PlayerReturnFocus
import at.bernhardberger.tvhplayer.ui.screens.RecordingsScreenState
import at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyMode
import at.bernhardberger.tvhplayer.ui.startup.MainStartupScreen
import at.bernhardberger.tvhplayer.ui.startup.startupLoadingFeedback
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

internal data class MainStartupCompositionState(
    val presentation: MainStartupPresentation,
    val navigationStartDestination: AppNavKey?,
    val navigationAllowed: Boolean,
    val contentAllowed: Boolean = presentation == MainStartupPresentation.Inactive,
    val requestId: Long? = null,
    val loadingFeedbackEnabled: Boolean = true,
    val revealRequestId: Long? = null,
    val returningToPlayback: Boolean = false,
    val hideBranding: Boolean = returningToPlayback,
)

private data class MainStartupOutgoingVisual(
    val presentation: MainStartupPresentation,
    val feedback: at.bernhardberger.tvhplayer.core.MainStartupLoadingFeedback,
    val brandingVisible: Boolean,
)

internal fun enteringNavigationAllowed(
    hasBackStackEntry: Boolean,
    navigationStartDestination: AppNavKey?,
    exactStartDestination: AppNavKey,
    matchingVisiblePlayer: Boolean,
): Boolean = if (hasBackStackEntry) matchingVisiblePlayer else navigationStartDestination == exactStartDestination

internal fun completeEnteringPlayerVisibility(
    requests: ApplianceLaunchRequests,
    target: ApplianceLaunchTarget,
    channelId: ChannelId,
    channelName: String,
    outcome: MainStartupPlaybackOutcome?,
): Boolean = outcome != null && outcome != MainStartupPlaybackOutcome.RECOVERY &&
    requests.completePlayerVisibility(target, channelId, channelName)

@Composable
internal fun ApplyUiPresentationSettings(settings: UiSettings) {
    LaunchedEffect(settings.clockFormat, settings.showChannelNumbers) {
        AppClock.format = settings.clockFormat
        at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers.shown = settings.showChannelNumbers
    }
}

internal fun shouldShowMainNavigationRail(
    currentDestination: AppNavKey?,
    navigationStartDestination: AppNavKey?,
    simpleMode: Boolean = false,
): Boolean = showGlobalNavigationRail(
    playerVisible = when (currentDestination ?: navigationStartDestination) {
        is LivePlayerKey, is RecordingPlayerKey -> true
        GuideKey -> simpleMode
        else -> false
    },
)

/**
 * Browse with the rail, or a full-screen player. With [motionEnabled] the two cross-fade like the
 * player destination, so the rail and its page fade with the player instead of leaving in one
 * frame; the leaving shell keeps its layout but gives up focus, semantics and Back at once.
 * Otherwise the leaving shell is removed in the frame the other one appears.
 */
@Composable
internal fun MainNavigationShell(
    showRail: Boolean,
    rail: @Composable () -> Unit,
    fullScreen: @Composable () -> Unit,
    motionEnabled: Boolean = ValueAnimator.areAnimatorsEnabled(),
    coverBrowse: Boolean = false,
) {
    AnimatedContent(
        targetState = showRail,
        transitionSpec = {
            if (!motionEnabled) EnterTransition.None togetherWith ExitTransition.None using null
            else if (targetState) playerExitContentTransform(motionEnabled = true) using null
            else playerDestinationContentTransform(motionEnabled = true) using null
        },
        label = "navigation-shell",
    ) { railShown ->
        val exiting = leaving
        if (exiting && !motionEnabled) return@AnimatedContent
        val backOwner = rememberNavigationEventDispatcherOwner(enabled = !exiting)
        // The owner applies `enabled` from an effect; a leaving shell stops answering Back as it commits.
        SideEffect { backOwner.navigationEventDispatcher.isEnabled = !exiting }
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides backOwner) {
            // A move reversed mid-fade leaves this shell's entry focus spent: its frame restores it.
            PlayerMotionFrame(leaving = exiting, restoreFocusOnReturn = true) {
                if (railShown) {
                    // The cover belongs to browse, including its outgoing overlays and fade.
                    Box(Modifier.fillMaxSize()) {
                        if (coverBrowse) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                        rail()
                    }
                } else fullScreen()
            }
        }
    }
}

/**
 * The back stack a shell shows: the live one while its top belongs to the shell, else the one it
 * showed last, so a fading shell keeps its page instead of following the navigation.
 */
@Composable
private fun rememberShellBackStack(
    backStack: List<AppNavKey>, playerShell: Boolean, simpleMode: Boolean,
): List<AppNavKey> {
    val shown = remember { ShellBackStack() }
    val top = backStack.lastOrNull()
    val own = top == null || !shouldShowMainNavigationRail(top, null, simpleMode) == playerShell
    SideEffect { if (own) shown.keys = backStack.toList() }
    return if (own || shown.keys.isEmpty()) backStack else shown.keys
}

private class ShellBackStack {
    var keys: List<AppNavKey> = emptyList()
}

@Composable
internal fun MainStartupComposition(
    state: MainStartupCompositionState,
    onBack: () -> Unit,
    onAction: (AppErrorAction) -> Unit,
    registerActivityKeyContract: (MainStartupActivityKeyContract) -> (() -> Unit),
    modifier: Modifier = Modifier,
    loadingTiming: MainStartupLoadingTiming = remember { MainStartupLoadingTiming() },
    showWarmPlaybackScrim: Boolean = false,
    warmPlaybackScrimAlpha: Float = WarmPlaybackScrimAlpha,
    persistentSurface: @Composable BoxScope.() -> Unit = {},
    navigation: @Composable BoxScope.(AppNavKey, Boolean) -> Unit = { _, _ -> },
    notices: @Composable BoxScope.() -> Unit = {},
    motionEnabled: Boolean = ValueAnimator.areAnimatorsEnabled(),
    onRevealed: () -> Unit = {},
    startupChannel: Channel? = null,
    startupConnected: Boolean = false,
    simpleRetry: SimpleRetry? = null,
) {
    val livePresentation = when (state.presentation) {
        is MainStartupPresentation.Enter -> MainStartupPresentation.Passive(
            if (state.returningToPlayback) MainStartupMessageKind.RESUMING_PLAYBACK
            else MainStartupMessageKind.STARTING_TELEVISION,
        )
        MainStartupPresentation.Inactive -> MainStartupPresentation.Inactive
        else -> if (state.returningToPlayback && state.presentation ==
            MainStartupPresentation.Passive(MainStartupMessageKind.STARTING_TELEVISION)) {
            MainStartupPresentation.Passive(MainStartupMessageKind.RESUMING_PLAYBACK)
        } else state.presentation
    }
    val revealRequestId = state.revealRequestId.takeIf { state.presentation == MainStartupPresentation.Inactive }
    val revealAlpha = remember(revealRequestId) { Animatable(1f) }
    val latestOnRevealed by androidx.compose.runtime.rememberUpdatedState(onRevealed)
    LaunchedEffect(revealRequestId, motionEnabled) {
        if (revealRequestId == null) return@LaunchedEffect
        if (motionEnabled) {
            revealAlpha.animateTo(0f, tween(StartupRevealMs, PlayerMotion.PictureHoldMs, PlayerMotion.Standard))
        }
        latestOnRevealed()
    }
    val loadingFeedback = startupLoadingFeedback(
        presentation = livePresentation,
        timing = loadingTiming,
        requestId = state.requestId,
        enabled = state.loadingFeedbackEnabled,
    )
    var outgoing by remember { mutableStateOf<MainStartupOutgoingVisual?>(null) }
    val retained = remember(revealRequestId) { if (revealRequestId != null) outgoing else null }
    val renderedPresentation = retained?.presentation ?: livePresentation
    SideEffect {
        if (revealRequestId == null && livePresentation != MainStartupPresentation.Inactive) {
            outgoing = MainStartupOutgoingVisual(
                livePresentation, loadingFeedback,
                !state.hideBranding,
            )
        }
    }
    val keyMode = when (renderedPresentation) {
        MainStartupPresentation.Inactive -> MainStartupKeyMode.Inactive
        is MainStartupPresentation.Passive -> MainStartupKeyMode.Passive
        is MainStartupPresentation.Actionable -> MainStartupKeyMode.Actionable
        is MainStartupPresentation.Enter -> error("Enter is rendered as passive startup")
    }
    val keyContract = remember(keyMode) {
        MainStartupActivityKeyContract(mode = keyMode)
    }

    DisposableEffect(registerActivityKeyContract, keyContract) {
        val unregister = registerActivityKeyContract(keyContract)
        onDispose(unregister)
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .semantics { testTagsAsResourceId = true }) {
        persistentSurface()
        if (showWarmPlaybackScrim) WarmPlaybackScrim(targetAlpha = warmPlaybackScrimAlpha)
        val startDestination = state.navigationStartDestination
        if (state.navigationAllowed && startDestination != null) {
            CompositionLocalProvider(LocalWarmPlayback provides showWarmPlaybackScrim) {
                navigation(
                    startDestination,
                    state.contentAllowed,
                )
            }
        }
        if (renderedPresentation != MainStartupPresentation.Inactive) {
            MainStartupScreen(
                presentation = renderedPresentation,
                contentPadding = TvFullScreenPadding,
                onAction = onAction,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = if (revealRequestId != null) revealAlpha.value else 1f
                },
                loadingFeedback = retained?.feedback ?: loadingFeedback,
                // Pending cold art has zero-alpha tracks, but keeps its final layout.
                // The startup owner permanently ends branding's fresh-process lifetime.
                brandingVisible = retained?.brandingVisible ?: !state.hideBranding,
                motionEnabled = motionEnabled,
                channel = startupChannel,
                connected = startupConnected,
                simpleRetry = simpleRetry,
            )
        }
        notices()
    }

    BackHandler(
        enabled = renderedPresentation != MainStartupPresentation.Inactive,
        onBack = onBack,
    )
}

/**
 * Autoplay handoff: the full-screen startup screen fades into the first video frames over the
 * M3 long2 duration with M3 standard easing, after the first picture's [PlayerMotion.PictureHoldMs].
 */
internal const val StartupRevealMs = 500

/** True only when the live or recording picture is shown behind browse under [WarmPlaybackScrim]. */
internal val LocalWarmPlayback = compositionLocalOf { false }

@Composable
internal fun WarmPlaybackScrim(
    modifier: Modifier = Modifier,
    targetAlpha: Float = WarmPlaybackScrimAlpha,
) {
    val alpha = androidx.compose.animation.core.animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 300),
        label = "warmPlaybackScrimAlpha",
    )
    Box(modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = alpha.value)) }
        .testTag("warm-playback-scrim"))
}

internal fun cancelStartupAndSelectRoot(
    requests: ApplianceLaunchRequests,
    expectedState: ApplianceLaunchState,
    destination: AppNavKey,
    selectRoot: (AppNavKey) -> Unit,
): Boolean {
    if (!requests.cancel(expectedState)) return false
    selectRoot(destination)
    return true
}

internal fun closeNormalLivePlayer(
    popBackStack: () -> Boolean,
    selectRoot: (AppNavKey) -> Unit,
) {
    if (!popBackStack()) selectRoot(HomeKey)
}

internal fun performMainStartupBack(
    requests: ApplianceLaunchRequests,
    expectedState: ApplianceLaunchState,
    selectRoot: (AppNavKey) -> Unit,
) {
    cancelStartupAndSelectRoot(
        requests = requests,
        expectedState = expectedState,
        destination = HomeKey,
        selectRoot = selectRoot,
    )
}

internal enum class DeferredResolvingBackAction {
    NONE,
    CANCEL_TO_HOME,
}

internal fun deferredResolvingBackAction(
    cancellationRequested: Boolean,
): DeferredResolvingBackAction = when {
    !cancellationRequested -> DeferredResolvingBackAction.NONE
    else -> DeferredResolvingBackAction.CANCEL_TO_HOME
}

internal fun applyDeferredResolvingBack(
    action: DeferredResolvingBackAction,
    requests: ApplianceLaunchRequests,
    expectedState: ApplianceLaunchState,
    selectRoot: (AppNavKey) -> Unit,
): Boolean = when (action) {
    DeferredResolvingBackAction.NONE -> false
    DeferredResolvingBackAction.CANCEL_TO_HOME -> cancelStartupAndSelectRoot(
        requests = requests,
        expectedState = expectedState,
        destination = HomeKey,
        selectRoot = selectRoot,
    )
}

internal fun performMainStartupAction(
    action: AppErrorAction,
    onRetry: () -> Unit,
    onConnectionSettings: () -> Unit,
    onClose: () -> Unit,
) {
    when (action) {
        AppErrorAction.RETRY -> onRetry()
        AppErrorAction.CONNECTION_SETTINGS -> onConnectionSettings()
        AppErrorAction.CLOSE -> onClose()
    }
}

@Composable
fun AppRoot(
    startupState: MainStartupState,
    runtimeServerSettings: ServerSettings?,
    applianceLaunchRequests: ApplianceLaunchRequests,
    debugVideoBackdropVisible: Boolean = false,
    onPlayerVisibilityChanged: (Boolean) -> Unit,
    onRequestExit: () -> Unit,
    registerActivityKeyContract: (MainStartupActivityKeyContract) -> (() -> Unit) = { {} },
    /**
     * At least one server is stored. First-run setup is only for a TV with none; with servers
     * stored but none usable, the app opens Settings > Connection. Judged from the stored list,
     * not the active profile, so removing the server in use never passes through first run.
     */
    serversStored: Boolean = false,
    freshStart: Boolean = true,
    onStartupFinished: () -> Unit = {},
) {
    // Keep the warm-up alive across local bootstrap and the connection wait before Home.
    PrecomputeWallClockWidth()
    val requestedLaunchState by applianceLaunchRequests.state.collectAsStateWithLifecycle()
    val browseEntry = (requestedLaunchState as? ApplianceLaunchState.Pending)
        ?.takeIf { it.request.destination != ApplianceEntryDestination.LIVE }
    val startupLoadingTiming = remember { MainStartupLoadingTiming() }
    var savingFirstServer by remember { mutableStateOf(false) }
    var cancelBootstrapLaunchWhenReady by rememberSaveable { mutableStateOf(false) }
    val profileOwner: AppProfileOwner = koinInject()
    val users by profileOwner.userProfiles.collectAsStateWithLifecycle(
        initialValue = applianceLaunchRequests.startupRoutingUsers ?: UserProfiles())
    val profileGeneration = profileOwner.configurationGeneration.collectAsStateWithLifecycle().value
    val serverProfile by profileOwner.serverProfile.collectAsStateWithLifecycle()
    val readyStartupState = startupState as? MainStartupState.Ready
    // The UI's two settings collectors can lag independently. A profile emission
    // invalidates this snapshot; it does not supply routing identity or mode.
    var routingUsers by remember(applianceLaunchRequests) {
        mutableStateOf(applianceLaunchRequests.startupRoutingUsers)
    }
    fun updateRoutingUsers(committed: UserProfiles) {
        applianceLaunchRequests.startupRoutingUsers = committed
        routingUsers = committed
    }
    LaunchedEffect(readyStartupState, users.active, users.profiles.size, profileGeneration) {
        if (readyStartupState != null) {
            val committed = profileOwner.userProfiles.first()
            if (profileGeneration == profileOwner.configurationGeneration.value) updateRoutingUsers(committed)
        }
    }
    val committedUsers = routingUsers
    if (readyStartupState == null || committedUsers == null) {
        val expectedLaunchState = requestedLaunchState
        val resolvingBack = remember(expectedLaunchState) {
            {
                cancelBootstrapLaunchWhenReady = true
                if (expectedLaunchState != ApplianceLaunchState.Idle) {
                    applianceLaunchRequests.cancel(expectedLaunchState)
                }
                Unit
            }
        }
        MainStartupComposition(
            state = MainStartupCompositionState(
                presentation = MainStartupPresentation.Passive(MainStartupMessageKind.PREPARING),
                navigationStartDestination = null,
                navigationAllowed = false,
                loadingFeedbackEnabled = !cancelBootstrapLaunchWhenReady,
                hideBranding = !freshStart,
            ),
            loadingTiming = startupLoadingTiming,
            onBack = resolvingBack,
            onAction = {},
            registerActivityKeyContract = registerActivityKeyContract,
        )
        return
    }
    val activeUser = committedUsers.active
    val routedServerProfile = serverProfile
    // Read again before changing a request or route: a queued effect may predate
    // the profile commit even when the current composition was internally consistent.
    fun routingOwnerIsCurrent(): Boolean =
        (routedServerProfile !is ServerProfileReadResult.Available ||
            routedServerProfile.id.value == activeUser?.currentConnectionId) &&
            profileGeneration == profileOwner.configurationGeneration.value &&
            routedServerProfile === profileOwner.serverProfile.value
    suspend fun routingIsCurrent(): Boolean =
        profileOwner.userProfiles.first().active == activeUser && routingOwnerIsCurrent()

    val startupFlags = rememberAppRootStartupFlags()
    val startupChooser = readyStartupState.askForProfile && !startupFlags.startupChooserFinished
    val ui = rememberAppRootUiSettings(UiSettings(simpleMode = readyStartupState.simpleMode))
    // Saved pages belong to the profile and connection they were opened on. After process death the
    // app may start on another profile, whose ids and mode they don't fit.
    var startsOver by rememberStartsOver(
        navigationOwner = "${activeUser?.id}:${activeUser?.currentConnectionId}",
        startupChooser = startupChooser,
    ) {
        startupFlags.simpleSettings = false
        startupFlags.awaitingSimpleConnection = false
    }
    val viewingPolicy = activeUser.viewingPolicy()
    val simpleMode = viewingPolicy.simpleMode
    val simpleNeedsSetup = simpleMode && activeUser?.currentConnectionId == null
    val settingsOnly = simpleMode &&
        (startupFlags.simpleSettings || simpleNeedsSetup || startupFlags.awaitingSimpleConnection)
    val serverConfigured = routedServerProfile is ServerProfileReadResult.Available &&
        routedServerProfile.id.value == activeUser?.currentConnectionId
    // Without a readable list of connections, a Simple profile's own choice still says it was set up.
    val noServerInUse = !serverConfigured && (serversStored || committedUsers.profiles.size > 1 || settingsOnly ||
        simpleMode && activeUser?.currentConnectionId != null)
    val guideRequest = browseEntry?.takeUnless {
        startupChooser || simpleMode && (serverConfigured || noServerInUse)
    }
    val redirectedBrowseEntry = !startupChooser && browseEntry != null && guideRequest == null
    val applianceLaunchState =
        if (redirectedBrowseEntry || settingsOnly || startupChooser) ApplianceLaunchState.Idle else requestedLaunchState
    val deferredBackAction = deferredResolvingBackAction(
        cancellationRequested = cancelBootstrapLaunchWhenReady,
    )
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile, noServerInUse, settingsOnly, startupChooser) {
        if (simpleMode && !startupChooser && !settingsOnly && noServerInUse && routingIsCurrent()) {
            startupFlags.simpleStartWaits = true
            if (applianceLaunchRequests.state.value == ApplianceLaunchState.Idle) applianceLaunchRequests.request()
        }
    }
    LaunchedEffect(
        activeUser, profileGeneration, routedServerProfile, settingsOnly, serverConfigured, requestedLaunchState) {
        if (!startupFlags.simpleStartWaits || !serverConfigured) return@LaunchedEffect
        if (!simpleMode || settingsOnly || requestedLaunchState is ApplianceLaunchState.Entering) {
            startupFlags.simpleStartWaits = false
        } else if (requestedLaunchState == ApplianceLaunchState.Idle && routingIsCurrent()) {
            startupFlags.simpleStartWaits = false
            applianceLaunchRequests.request()
        }
    }
    LaunchedEffect(guideRequest, activeUser, profileGeneration, routedServerProfile, serverConfigured) {
        if (!serverConfigured && guideRequest != null && routingIsCurrent()) {
            applianceLaunchRequests.cancel(guideRequest)
        }
    }
    // Keep an already configured browse surface while runtime settings settle. That fallback
    // is only for onboarding visibility, never for a launch cancellation or redirect.
    fun onboardingNeeded() = !serverConfigured && !noServerInUse &&
        readyStartupState.serverSettingsForRuntime(runtimeServerSettings).host.isBlank()
    if (!startupChooser && (savingFirstServer || onboardingNeeded())) {
        MainStartupComposition(
            state = MainStartupCompositionState(
                presentation = MainStartupPresentation.Inactive,
                navigationStartDestination = HomeKey,
                navigationAllowed = true,
                contentAllowed = true,
            ),
            onBack = {},
            onAction = {},
            registerActivityKeyContract = registerActivityKeyContract,
            loadingTiming = startupLoadingTiming,
            navigation = { _, _ ->
                OnboardingScreen(onExit = onRequestExit, onSavingChanged = { savingFirstServer = it })
            },
        )
        return
    }

    var navigationStartDestination by remember {
        mutableStateOf<AppNavKey?>(
            if (settingsOnly) {
                if (simpleNeedsSetup || startupFlags.awaitingSimpleConnection)
                    SettingsKey(SettingsSection.CONNECTION, openConnectionSetup = true)
                else SettingsKey(SettingsSection.PROFILES)
            } else if (noServerInUse) {
                if (simpleMode) null else SettingsKey(SettingsSection.CONNECTION)
            }
            else if (simpleMode && (startsOver || redirectedBrowseEntry ||
                    deferredBackAction != DeferredResolvingBackAction.NONE)) null
            else when (val launchState = applianceLaunchState) {
                ApplianceLaunchState.Idle -> HomeKey
                is ApplianceLaunchState.Pending -> if (
                    deferredBackAction ==
                    DeferredResolvingBackAction.CANCEL_TO_HOME
                ) {
                    HomeKey
                } else {
                    null
                }
                is ApplianceLaunchState.Entering -> if (
                    deferredBackAction ==
                    DeferredResolvingBackAction.CANCEL_TO_HOME
                ) {
                    HomeKey
                } else {
                    LivePlayerKey(
                        channelId = launchState.target.channelId.value,
                        channelName = launchState.target.channelName,
                    )
                }
            },
        )
    }
    val backStack = rememberAppNavBackStack(
        *listOfNotNull(navigationStartDestination).toTypedArray(),
    ).let { restored ->
        // Emptied before the first frame, so another profile's saved page never shows.
        remember(restored) { restored.apply { if (startsOver) clear() } }
    }
    val rootState = remember {
        AppRootState(simpleMode, startedWithLaunch = applianceLaunchRequests.state.value != ApplianceLaunchState.Idle,
            interruptedStartupSelection = applianceLaunchRequests.startupChooserSelectedProfileId)
    }
    LaunchedEffect(startsOver, activeUser, profileGeneration, routedServerProfile) {
        if (!startsOver || !routingIsCurrent()) return@LaunchedEffect
        val startsOwnPlayback = !settingsOnly && !noServerInUse && !rootState.startedWithLaunch
        val autoplay = startsOwnPlayback && (simpleMode || ui.store.settings.first().autoStartPlayback)
        if (!routingIsCurrent()) return@LaunchedEffect
        // Clearing this ends the effect at its next suspension, so nothing may suspend after it.
        startsOver = false
        if (applianceLaunchRequests.state.value != ApplianceLaunchState.Idle) return@LaunchedEffect
        if (autoplay) applianceLaunchRequests.request()
    }
    LaunchedEffect(navigationStartDestination, activeUser, profileGeneration, routedServerProfile) {
        val destination = navigationStartDestination
        if (destination != null && backStack.isEmpty() && routingIsCurrent()) {
            backStack.add(destination)
        } else if (destination == null && backStack.isNotEmpty()) {
            navigationStartDestination = backStack.first()
        }
    }
    LaunchedEffect(deferredBackAction, applianceLaunchState, activeUser, profileGeneration, routedServerProfile) {
        if (deferredBackAction == DeferredResolvingBackAction.NONE) {
            return@LaunchedEffect
        }
        if (!routingIsCurrent()) return@LaunchedEffect
        val expectedState = applianceLaunchState
        if (simpleMode) {
            startupFlags.simpleStartWaits = false
            applianceLaunchRequests.cancel(expectedState)
            onRequestExit()
        } else {
            applyDeferredResolvingBack(
                action = deferredBackAction,
                requests = applianceLaunchRequests,
                expectedState = expectedState,
                selectRoot = { navigationStartDestination = it },
            )
        }
        cancelBootstrapLaunchWhenReady = false
    }
    val profileState = remember(profileGeneration) { AppRootProfileState() }

    val appVm: AppConnectionViewModel = koinViewModel()
    val channelsVm: at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel = koinViewModel()
    val connectionPresentation by appVm.uiState.collectAsStateWithLifecycle()
    val connectionUiState = connectionPresentation.connection
    val connectionState by appVm.connectionState.collectAsStateWithLifecycle()
    val lastPlayedChannelStore: LastPlayedChannelStore = koinInject()
    val playbackRuntime: AppPlaybackRuntime = koinInject()
    val tvheadendSession: TvheadendSession = koinInject()
    val playbackSelectionScope = rememberCoroutineScope()
    val activityKeyCycles = at.bernhardberger.tvhplayer.ui.startup.LocalMainStartupKeyCycleOwner.current
    val runtimePlayback = rememberAppRootPlayback(playbackRuntime, tvheadendSession)
    val activeChannelId = (runtimePlayback.activeTarget as? AppPlaybackTarget.Live)?.channelId
    val activeRecordingId = (runtimePlayback.activeTarget as? AppPlaybackTarget.Recording)?.recordingId
    val playingChannelId = (runtimePlayback.playing as? AppPlaybackTarget.Live)?.channelId
    val playingRecordingId = (runtimePlayback.playing as? AppPlaybackTarget.Recording)?.recordingId
    val warmRecordingId = warmRecordingId(
        runtimePlayback.playing, playbackRuntime.recordingSelection.collectAsStateWithLifecycle().value,
        runtimePlayback.playbackSession)
    // Created once here: the surface and both player screens read this one value.
    val targetAspect = remember(tvheadendSession, activeRecordingId) {
        derivedStateOf(structuralEqualityPolicy()) {
            activeRecordingId?.let { runtimePlayback.playbackObservation.dvrEntry(it)?.channelId }
        }
    }.let { recordingChannel ->
        rememberTargetAspect(runtimePlayback.activeTarget, runtimePlayback.settings) { recordingChannel.value }
    }
    AppDisplayRate(ui)
    val settingsScope = rememberCoroutineScope()
    InitializeWhatsNew(ui.store) { rootState.lastUpdateTime = it }
    ApplyUiPresentationSettings(ui.settings)
    val browseFailure = at.bernhardberger.tvhplayer.ui.components.rememberBrowseConnectionFailure(
        connectionUiState, profileGeneration, appVm::reconnectNow)
    val currentChannelReadiness = connectionPresentation.currentChannelReadiness
    val landingCatalogAvailable = currentChannelReadiness.channelsAvailable() || currentChannelReadiness is CurrentChannelReadiness.Ready
    val revealingTarget = rootState.startupReveal?.targetFor(profileGeneration)
    val liveStartupRequest = when (val launch = applianceLaunchState) {
        is ApplianceLaunchState.Pending -> launch.request
        is ApplianceLaunchState.Entering -> launch.target.request
        ApplianceLaunchState.Idle -> null
    }?.takeIf { it.destination == ApplianceEntryDestination.LIVE }
    val channelStartAtMillis = remember(profileGeneration, liveStartupRequest?.id) {
        liveStartupRequest?.let { SystemClock.elapsedRealtime() }
    }
    val startupPresentation = mainStartupPresentation(
        startupState = startupState,
        // A warm Guide entry does not obscure or steal focus from the current screen.
        launchState = if (guideRequest != null && backStack.isNotEmpty()) ApplianceLaunchState.Idle else applianceLaunchState,
        connectionState = connectionUiState,
        currentChannelReadiness = currentChannelReadiness,
        channelStartAtMillis = channelStartAtMillis,
        nowMillis = rememberChannelStartNow(channelStartAtMillis),
    )

    val currentDestination = backStack.lastOrNull()
    val preparingSimplePlayback = simpleMode && !startupChooser && !settingsOnly && !rootState.changingUser &&
        !rootState.playbackModePrepared && !noServerInUse
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile, preparingSimplePlayback) {
        if (simpleMode && !preparingSimplePlayback) return@LaunchedEffect
        if (!routingIsCurrent()) return@LaunchedEffect
        if (!simpleMode) rootState.playbackModePrepared = false
        if (!preparingSimplePlayback) return@LaunchedEffect
        val fullPlayer = currentDestination as? LivePlayerKey
        val fullTarget = playbackRuntime.activeTarget.value
        val resumePlayer = fullPlayer?.let { route ->
            val selected = (fullTarget as? AppPlaybackTarget.Live)?.channelId
            if (selected == null || selected.value == route.channelId ||
                applianceLaunchRequests.state.value is ApplianceLaunchState.Entering
            ) route else LivePlayerKey(
                selected.value,
                tvheadendSession.observation.value.channel(selected)?.name.orEmpty(),
            )
        }
        if (fullPlayer != null) rootState.startupReveal = null
        // Retire the Full subscription without recording a user Stop against a pending launch.
        if (fullTarget != null) {
            playbackRuntime.stopAfterLoss()
            if (!routingIsCurrent()) return@LaunchedEffect
        }
        if (deferredBackAction == DeferredResolvingBackAction.NONE) {
            if (resumePlayer != null && backStack.lastOrNull() == fullPlayer) {
                if (backStack.size > 1 || resumePlayer != fullPlayer) backStack.replaceRoot(resumePlayer)
            } else if (applianceLaunchRequests.state.value == ApplianceLaunchState.Idle) {
                applianceLaunchRequests.request()
            }
        }
        rootState.playbackModePrepared = true
    }
    // The companion's GUIDE does what the key does in the Simple player: it toggles the schedule.
    LaunchedEffect(browseEntry, redirectedBrowseEntry, activeUser, profileGeneration, routedServerProfile) {
        if (redirectedBrowseEntry && routingIsCurrent() && applianceLaunchRequests.state.value == browseEntry) {
            if (browseEntry?.request?.destination == ApplianceEntryDestination.GUIDE &&
                currentDestination is LivePlayerKey) {
                profileState.simpleScheduleEntry = browseEntry.request.id
            }
            applianceLaunchRequests.redirectBrowseEntryToLive(isLivePlayerVisible = currentDestination is LivePlayerKey)
        }
    }
    LaunchedEffect(currentDestination, profileState.simpleRecordingsReturn) {
        profileState.simpleRecordingsReturn?.let {
            if (it.first !in backStack) profileState.simpleRecordingsReturn = null
        }
    }
    fun popRecordingPlayer(route: RecordingPlayerKey) {
        if (backStack.lastOrNull() != route || !backStack.popNavigation()) return
        profileState.simpleRecordingsReturn?.let { (origin, _) ->
            if (backStack.lastOrNull() == origin) {
                profileState.simpleRecordingsReturn = origin to DvrEntryId(route.recordingId)
            }
        }
        rootState.recordingPlayerReturnToGuide = backStack.lastOrNull() == GuideKey
    }
    var guideGenre by rememberSaveable { mutableStateOf(at.bernhardberger.tvhplayer.core.ProgrammeCategory.ALL) }
    LaunchedEffect(currentDestination, GuideKey in backStack) {
        if (rootState.livePlayerReturn?.first != currentDestination) rootState.livePlayerReturn = null
        if (profileState.simpleGuidePlayerReturn != currentDestination) profileState.simpleGuidePlayerReturn = null
        if (currentDestination != GuideKey) rootState.recordingPlayerReturnToGuide = false
        if (currentDestination != GuideKey) rootState.guideChannelRequest = null
        if (currentDestination != GuideKey) rootState.guideGenreRequest = null
        if (GuideKey !in backStack) {
            guideGenre = at.bernhardberger.tvhplayer.core.ProgrammeCategory.ALL
        }
    }
    val showRail = shouldShowMainNavigationRail(
        currentDestination = currentDestination,
        navigationStartDestination = navigationStartDestination,
        simpleMode = simpleMode,
    )

    val isPlayer = currentDestination is LivePlayerKey ||
        currentDestination is RecordingPlayerKey
    val simpleGuide = simpleMode && currentDestination == GuideKey
    // Both Back and a terminal failure return to the same player; only that player retries.
    fun returnFromSimpleGuide() {
        if (backStack.lastOrNull() != GuideKey) return
        val player = backStack.getOrNull(backStack.lastIndex - 1)
        if (player !is LivePlayerKey && player !is RecordingPlayerKey) return
        profileState.simpleGuidePlayerReturn = player as? LivePlayerKey
        backStack.popNavigation()
    }
    LaunchedEffect(simpleGuide, runtimePlayback.playbackState, rootState.playerEntry.pending) {
        if (!simpleGuide || rootState.playerEntry.pending) return@LaunchedEffect
        val origin = backStack.getOrNull(backStack.lastIndex - 1) as? LivePlayerKey ?: return@LaunchedEffect
        val state = runtimePlayback.playbackState
        if (playbackRuntime.liveRequestFailure(ChannelId(origin.channelId), null, state) != null) {
            returnFromSimpleGuide()
        }
    }
    val retainsPlayer = isPlayer || simpleGuide
    val browseChannelStepEnabled = !retainsPlayer &&
        (runtimePlayback.warmPlaybackMode == WarmPlaybackMode.ON ||
            runtimePlayback.warmPlaybackMode == WarmPlaybackMode.AUDIO_ONLY)
    SideEffect { rootState.browseSteps.playbackChanged(activeChannelId) }
    LaunchedEffect(playbackRuntime, rootState.browseSteps) {
        playbackRuntime.sessionStops.collect { rootState.browseSteps.withdrawPending() }
    }
    DisposableEffect(playbackRuntime, browseChannelStepEnabled) {
        val pacer = ChannelZapPacer()
        var pendingZap: kotlinx.coroutines.Job? = null
        var pendingIntent: Long? = null
        val unregister = if (browseChannelStepEnabled) {
            playbackRuntime.registerSessionChannelStep { direction ->
                if (rootState.playerEntry.pending) return@registerSessionChannelStep
                rootState.browseSteps.playbackChanged(
                    (playbackRuntime.activeTarget.value as? AppPlaybackTarget.Live)?.channelId)
                val channelCursor = rootState.browseSteps.channelCursor
                    ?: return@registerSessionChannelStep
                val channels = channelsVm.scope.value.scope.visibleChannels
                val adjacentId = ChannelNavigation.adjacentId(
                    orderedIds = channels.map { it.id },
                    currentId = channelCursor,
                    direction = direction,
                ) ?: return@registerSessionChannelStep
                @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                val selection = currentLivePlaybackSelection(tvheadendSession.observation.value, adjacentId)
                    ?: return@registerSessionChannelStep
                val intent = playbackRuntime.notePlaybackIntent()
                val step = rootState.browseSteps.queue(adjacentId) {
                    pendingZap?.cancel()
                    playbackRuntime.abandonLiveSelection(intent)
                    if (pendingIntent == intent) {
                        pendingIntent = null
                    }
                }
                playbackRuntime.noteLiveSelection(intent)
                pendingIntent = intent
                pendingZap = playbackSelectionScope.scheduleChannelZap(
                    pendingZap, pacer.settleDelayMs(SystemClock.uptimeMillis(), repeat = false),
                ) {
                    rootState.browseSteps.start(
                        playbackSelectionScope, step, entryPending = { rootState.playerEntry.pending },
                        onFinished = {
                            playbackRuntime.abandonLiveSelection(intent)
                            if (pendingIntent == intent) {
                                pendingIntent = null
                            }
                        },
                    ) {
                        rootState.browseStop?.join()
                        if (playbackRuntime.isPlaybackIntentStopped(intent)) return@start
                        rootState.playbackOrchestrator.startLiveChannelFromBrowse(adjacentId, intent) {
                            playbackRuntime.playLive(selection, it)
                        }
                    }
                }
            }
        } else null
        onDispose {
            unregister?.invoke()
            rootState.browseSteps.withdrawPending()
        }
    }
    LaunchedEffect(currentDestination != null, retainsPlayer, runtimePlayback.warmPlaybackMode, playbackRuntime) {
        val endOrigin = rootState.recordingEndOrigin
        rootState.recordingEndOrigin = null
        if (rootState.playNextStart != null || rootState.recordingEnd?.let { it.route != currentDestination } == true) {
            // The pending handoff fences both replacement retirement and any deferred
            // Off cleanup of the original. A generic stop could race a newer selection.
        } else if (!isPlayer && endOrigin != null && endOrigin == currentDestination) {
            // The end screen owns a fenced stop. Do not queue a second, unfenced browse stop.
        } else if (currentDestination != null &&
            shouldStopPlaybackWhileBrowsing(retainsPlayer, runtimePlayback.warmPlaybackMode)
        ) {
            // An accepted stop outlives route/setting changes; entry waits before reading the target.
            rootState.browseStop = playbackSelectionScope.launch(
                start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED,
            ) {
                withContext(NonCancellable) { playbackRuntime.stop() }
            }
        }
    }
    // Warm live playback behind browse has no player screen to retune it after a reconnect;
    // a channel paused there is stopped, since the restart ended what its Pause held.
    LaunchedEffect(isPlayer, simpleGuide, activeChannelId, runtimePlayback.warmPlaybackMode) {
        if (isPlayer || activeChannelId == null || runtimePlayback.warmPlaybackMode == null ||
            (!simpleGuide && runtimePlayback.warmPlaybackMode == WarmPlaybackMode.OFF)) return@LaunchedEffect
        tvheadendSession.observation.map { it.currentSession }.distinctUntilChanged { old, new -> old === new }
            .filterNotNull().collect {
                // Opening the player right after the reconnect must not abandon the retune halfway.
                withContext(NonCancellable) { playbackRuntime.retuneAfterReconnect(stopIfPaused = true) }
            }
    }
    val enteringLaunchTarget =
        (applianceLaunchState as? ApplianceLaunchState.Entering)?.target
    val enteringProfileGeneration = remember(
        (applianceLaunchState as? ApplianceLaunchState.Pending)?.request ?: enteringLaunchTarget?.request,
    ) { profileOwner.configurationGeneration.value }
    val visibleLivePlayer = currentDestination as? LivePlayerKey
    val matchingEnteringPlayerVisible = enteringLaunchTarget?.matchesPlayerKey(visibleLivePlayer) == true
    val coldStart = rememberColdStart(
        // Nothing connects while no server is in use, so there is no connection to wait for.
        launchIdle = applianceLaunchState == ApplianceLaunchState.Idle && !noServerInUse && !settingsOnly,
        connectionState = connectionUiState,
        currentChannelReadiness = currentChannelReadiness,
        loadingTiming = startupLoadingTiming,
        landingContentDrawn = profileState.homeContentDrawn,
    )
    val coldStartVisible = !settingsOnly && !startupChooser && applianceLaunchState == ApplianceLaunchState.Idle &&
        coldStart.presentation != MainStartupPresentation.Inactive
    val (effectiveStartupPresentation, startupRetry) = rememberSimpleStartup(
        actual = if (coldStartVisible) coldStart.presentation else startupPresentation,
        retryable = simpleMode && applianceLaunchState !is ApplianceLaunchState.Entering,
        simpleMode = simpleMode,
        profileGeneration = profileGeneration,
        requestId = liveStartupRequest?.id,
        inProgress = (connectionUiState == ConnectionUiState.Connecting &&
            runtimePlayback.playbackObservation.sessionState != SessionState.Disconnected) ||
            connectionUiState == ConnectionUiState.SyncingChannels,
    ) { stillOwned ->
        if (!routingIsCurrent()) return@rememberSimpleStartup
        appVm.retrySimpleConnection(profileGeneration) {
            stillOwned() && when (val launch = applianceLaunchRequests.state.value) {
                is ApplianceLaunchState.Pending -> launch.request.id == liveStartupRequest?.id
                ApplianceLaunchState.Idle -> coldStartVisible
                is ApplianceLaunchState.Entering -> false
            }
        }
    }
    val applianceLaunchActive =
        effectiveStartupPresentation != MainStartupPresentation.Inactive || revealingTarget != null
    val navigationAllowed = when (val launchState = applianceLaunchState) {
        ApplianceLaunchState.Idle ->
            ((coldStartVisible && landingCatalogAvailable) || effectiveStartupPresentation == MainStartupPresentation.Inactive) &&
                navigationStartDestination != null &&
                backStack.isNotEmpty()
        is ApplianceLaunchState.Pending -> guideRequest != null && backStack.isNotEmpty()
        is ApplianceLaunchState.Entering -> {
            val exactStart = LivePlayerKey(
                channelId = launchState.target.channelId.value,
                channelName = launchState.target.channelName,
            )
            backStack.isNotEmpty() && enteringNavigationAllowed(
                hasBackStackEntry = backStack.isNotEmpty(),
                navigationStartDestination = navigationStartDestination,
                exactStartDestination = exactStart,
                matchingVisiblePlayer = matchingEnteringPlayerVisible,
            )
        }
    }
    LaunchedEffect(applianceLaunchActive, navigationAllowed, startupChooser, activeUser,
        profileGeneration, routedServerProfile) {
        if (!startupChooser && !applianceLaunchActive && navigationAllowed && routingIsCurrent()) onStartupFinished()
    }
    val selectRoot = remember(backStack) {
        { destination: AppNavKey ->
            navigationStartDestination = destination
            if (backStack.isNotEmpty()) {
                backStack.replaceRoot(destination)
            }
        }
    }

    suspend fun startUser(selected: UserProfile, stillHere: () -> Boolean) {
        val targetSettings = ui.store.settings.first()
        val committed = profileOwner.userProfiles.first()
        val current = committed.active?.takeIf { it.id == selected.id } ?: return
        if (!stillHere()) return
        val startSimple = current.mode == UserProfileMode.SIMPLE
        val requestedEntry = applianceLaunchRequests.startupChooserDestination
            .takeIf { startupChooser && !startSimple }
        applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
        // Observe the committed connection before requesting its start; bootstrap observes it too.
        profileOwner.serverProfile.value?.let(applianceLaunchRequests::observeProfile)
        rootState.startupReveal = null
        rootState.playbackModePrepared = startSimple
        startupFlags.simpleSettings = false
        startupFlags.awaitingSimpleConnection = startSimple && current.currentConnectionId == null
        updateRoutingUsers(committed)
        if (current.currentConnectionId == null) {
            selectRoot(SettingsKey(SettingsSection.CONNECTION, openConnectionSetup = true))
        } else {
            selectRoot(HomeKey)
            if (requestedEntry != null) {
                applianceLaunchRequests.request(requestedEntry)
            } else if (startSimple || targetSettings.autoStartPlayback) {
                applianceLaunchRequests.request()
            }
        }
        if (startupChooser) {
            applianceLaunchRequests.startupChooserDestination = null
            applianceLaunchRequests.startupChooserSelectedProfileId = null
            startupFlags.startupChooserFinished = true
        }
    }

    LaunchedEffect(startupChooser) {
        val id = rootState.interruptedStartupSelection ?: return@LaunchedEffect
        if (!startupChooser) return@LaunchedEffect
        // Never repeat sign-in after recreation. Continue only if the previous visit committed.
        profileOwner.switchInProgress.first { !it }
        val active = profileOwner.userProfiles.first().active
        val stillHere = {
            !startupFlags.startupChooserFinished && applianceLaunchRequests.startupChooserSelectedProfileId == id
        }
        if (!stillHere()) return@LaunchedEffect
        if (active?.id == id) startUser(active, stillHere)
        else applianceLaunchRequests.startupChooserSelectedProfileId = null
    }

    suspend fun changeUser(id: String?, leavingSimple: Boolean = false, stillHere: () -> Boolean = { true }) {
        if (rootState.changingUser || !stillHere()) return
        rootState.changingUser = true
        try {
                if (leavingSimple) {
                    applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
                    rootState.startupReveal = null
                }
                if (id == null) {
                    // This is a settings visit, not a change to the profile's stored mode.
                    startupFlags.simpleSettings = true
                    startupFlags.awaitingSimpleConnection = false
                    selectRoot(SettingsKey(SettingsSection.PROFILES))
                    playbackRuntime.stop()
                    return
                }
                val selected = profileOwner.useUserProfile(id, stillHere) {
                    rootState.browseSteps.withdrawPending()
                    rootState.browseSteps.joinStart()
                    rootState.browseStop?.join()
                    playbackRuntime.stop()
                }
                if (selected == null) {
                    if (leavingSimple && playbackRuntime.activeTarget.value == null) {
                        applianceLaunchRequests.request()
                    }
                    return
                }
                startUser(selected, stillHere)
        } finally {
            rootState.changingUser = false
        }
    }

    LaunchedEffect(simpleNeedsSetup, startupChooser, activeUser, profileGeneration, routedServerProfile) {
        if (simpleNeedsSetup && !startupChooser && routingIsCurrent()) {
            startupFlags.awaitingSimpleConnection = true
            applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
            coldStart.settle()
            selectRoot(SettingsKey(SettingsSection.CONNECTION, openConnectionSetup = true))
        }
    }
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile) {
        if (!simpleMode && routingIsCurrent()) {
            startupFlags.simpleSettings = false
            startupFlags.awaitingSimpleConnection = false
        }
    }
    LaunchedEffect(
        activeUser, profileGeneration, routedServerProfile, startupFlags.awaitingSimpleConnection, noServerInUse,
    ) {
        if (simpleMode && startupFlags.awaitingSimpleConnection && activeUser?.currentConnectionId != null &&
            !noServerInUse && routingIsCurrent()) {
            startupFlags.awaitingSimpleConnection = false
            startupFlags.simpleSettings = false
            profileOwner.serverProfile.value?.let(applianceLaunchRequests::observeProfile)
            selectRoot(HomeKey)
            applianceLaunchRequests.request()
        }
    }

    // One-shot warm-player return: armed when a service/recording becomes active
    // or the user navigates deliberately while playback remains warm; consumed
    // before returning to the player so root Back cannot loop. Player Back alone
    // does not re-arm.
    val warmReturn = rootState.playbackOrchestrator.warmReturn
    fun browseShortcut(destination: AppNavKey) {
        if (showRail && rootState.browseShortcutHandler(destination.destination)) return
        if (currentDestination == destination) return
        rootState.playbackOrchestrator.browseNavigationSelected(playingChannelId, playingRecordingId)
        if (backStack.isEmpty()) navigationStartDestination = destination
        backStack.navigateTopLevel(destination)
    }
    val guideEntryAction = ApplianceEntryPolicy.guideEntryAction(
        connectionState = connectionUiState,
        readiness = currentChannelReadiness,
        warm = backStack.isNotEmpty(),
        connectionSettingsVisible = currentDestination == SettingsKey(SettingsSection.CONNECTION),
    )
    LaunchedEffect(guideRequest, guideEntryAction, currentDestination, activeUser,
        profileGeneration, routedServerProfile) {
        val pending = guideRequest ?: return@LaunchedEffect
        if (guideEntryAction == ApplianceGuideEntryAction.WAIT) return@LaunchedEffect
        if (!routingIsCurrent()) return@LaunchedEffect
        if (!applianceLaunchRequests.cancel(pending)) return@LaunchedEffect
        when (guideEntryAction) {
            ApplianceGuideEntryAction.OPEN_GUIDE -> {
                coldStart.settle()
                val destination = if (pending.request.destination == ApplianceEntryDestination.RECORDINGS)
                    RecordingsKey else GuideKey
                browseShortcut(destination)
            }
            ApplianceGuideEntryAction.DROP,
            ApplianceGuideEntryAction.WAIT -> Unit
        }
    }
    LaunchedEffect(playingChannelId, playingRecordingId) {
        rootState.playbackOrchestrator.activePlaybackChanged(playingChannelId, playingRecordingId)
    }

    val visibleRecordingEnd = rootState.recordingEnd?.takeIf { it.route == currentDestination }
    fun closeRecordingEnd(
        end: RecordingEndSession, stop: Boolean = true, explicit: Boolean = false, pop: Boolean = true,
    ) {
        val current = rootState.recordingEnd?.takeIf { it.finished === end.finished &&
            (!pop || backStack.lastOrNull() == it.route) } ?: return
        val pending = rootState.endStart
        pending?.cancel()
        rootState.endStart = null
        rootState.recordingEnd = null
        if (pop) {
            popRecordingPlayer(current.route)
            rootState.recordingEndOrigin = backStack.lastOrNull()
        }
        if (stop) playbackSelectionScope.launch {
            pending?.join()
            playbackRuntime.stopRecordingEnd(current.finished, explicit)
        }
    }
    LaunchedEffect(runtimePlayback.stoppedRecordingEnd, visibleRecordingEnd?.finished) {
        val end = visibleRecordingEnd ?: return@LaunchedEffect
        if (runtimePlayback.stoppedRecordingEnd === end.finished) closeRecordingEnd(end, stop = false)
    }
    LaunchedEffect(runtimePlayback.playbackSession, visibleRecordingEnd?.finished) {
        val end = visibleRecordingEnd ?: return@LaunchedEffect
        if (runtimePlayback.playbackSession !== end.session) closeRecordingEnd(end)
    }
    LaunchedEffect(currentDestination) {
        rootState.playNextStart?.let { (route, job) ->
            if (backStack.none { it === route }) job.cancel()
        }
        if (rootState.recordingEndOrigin != currentDestination) rootState.recordingEndOrigin = null
        rootState.recordingEnd?.takeIf { it.route != currentDestination }?.let { closeRecordingEnd(it, pop = false) }
    }
    LaunchedEffect(runtimePlayback.finishedRecording, currentDestination, runtimePlayback.playbackState) {
        if (visibleRecordingEnd != null) return@LaunchedEffect
        val route = currentDestination as? RecordingPlayerKey
        fun returnToOrigin() {
            if (route != null && backStack.lastOrNull() == route) {
                popRecordingPlayer(route)
                rootState.recordingEndOrigin = backStack.lastOrNull()
            }
        }
        val finished = runtimePlayback.finishedRecording?.takeIf(playbackRuntime::isCurrentFinishedRecording)
        if (finished == null) {
            if (route != null && runtimePlayback.playbackState == AppPlaybackState.Finished &&
                playbackRuntime.stopUnownedFinishedRecording(DvrEntryId(route.recordingId))
            ) returnToOrigin()
            return@LaunchedEffect
        }
        val finishedId = finished.selection.recordingId
        if (route != null && route.recordingId != finishedId.value) return@LaunchedEffect
        val observation = tvheadendSession.observation.value
        val owner = finished.selection.currentSession
        val ended = observation.dvrEntry(finishedId)
        val offers = if (route != null && observation.currentSession === owner && ended != null) {
            val now = playbackRuntime.recordingOffersNow()
            recordingEndOffers(ended, finished.reachedAt, observation.dvrSnapshotForDisplay?.entries.orEmpty()
                .filterNot { it.id == finished.rejectedPlayNext || recordingWasRemoved(it) },
                observation::event, observation::recordingPlaybackAdmission,
                ended.channelId?.let { observation.eventAt(it, now) }, now)
        } else emptyList()
        when (
            recordingFinishedAction(
                recordingFinished = true,
                activeRecordingId = finishedId,
                recordingPlayerVisible = route != null,
                hasOffers = offers.isNotEmpty(),
            )
        ) {
            RecordingFinishedAction.NONE -> Unit
            RecordingFinishedAction.SHOW_END_SCREEN -> {
                if (playbackRuntime.isCurrentFinishedRecording(finished) &&
                    tvheadendSession.observation.value.currentSession === owner
                ) {
                    rootState.recordingEnd = RecordingEndSession(
                        checkNotNull(route), owner, checkNotNull(ended), offers, finished,
                    )
                } else if (playbackRuntime.stopRecordingEnd(finished)) {
                    returnToOrigin()
                }
            }
            RecordingFinishedAction.STOP -> playbackRuntime.stopRecordingEnd(finished)
            RecordingFinishedAction.STOP_AND_CLOSE_PLAYER -> {
                if (playbackRuntime.stopRecordingEnd(finished)) returnToOrigin()
            }
        }
    }

    SideEffect { onPlayerVisibilityChanged(isPlayer) }

    LaunchedEffect(rootState.startupReveal, profileGeneration, currentDestination, applianceLaunchState) {
        if (rootState.startupReveal != null && revealingTarget == null ||
            revealingTarget?.matchesPlayerKey(currentDestination) == false ||
            applianceLaunchState is ApplianceLaunchState.Pending ||
            (applianceLaunchState is ApplianceLaunchState.Entering && enteringLaunchTarget != revealingTarget)
        ) rootState.startupReveal = null
    }
    LaunchedEffect(applianceLaunchState, profileGeneration) {
        if (applianceLaunchState != ApplianceLaunchState.Idle &&
            enteringProfileGeneration != profileOwner.configurationGeneration.value) {
            applianceLaunchRequests.cancel(applianceLaunchState)
        }
    }

    val enterDirective = (startupPresentation as? MainStartupPresentation.Enter).takeUnless { preparingSimplePlayback }
    LaunchedEffect(
        applianceLaunchState, navigationStartDestination, activeUser, profileGeneration, routedServerProfile) {
        if (applianceLaunchState == ApplianceLaunchState.Idle && navigationStartDestination == null) {
            if (backStack.isNotEmpty()) navigationStartDestination = backStack.first()
            else if (!simpleMode && routingIsCurrent()) selectRoot(HomeKey)
        }
    }
    LaunchedEffect(enterDirective, currentChannelReadiness, activeUser, profileGeneration, routedServerProfile) {
        val directive = enterDirective ?: return@LaunchedEffect
        val readiness = currentChannelReadiness as? CurrentChannelReadiness.Ready
            ?: return@LaunchedEffect
        val persistedId = lastPlayedChannelStore.channelId.catch { emit(null) }.first()
        if (!routingIsCurrent()) return@LaunchedEffect
        val target = applianceLaunchRequests.resolve(
            request = directive.request,
            readiness = readiness,
            persistedId = persistedId,
        ) ?: return@LaunchedEffect
        val targetDestination = LivePlayerKey(
            channelId = target.channelId.value,
            channelName = target.channelName,
        )
        if (backStack.isEmpty() && navigationStartDestination == null) {
            // Fresh autoplay starts at the exact player without composing browse content.
            navigationStartDestination = targetDestination
        } else if (!target.matchesPlayerKey(currentDestination)) {
            // Startup entry owns a root replacement. Clearing the prior graph
            // prevents browse destinations from composing during the handoff.
            backStack.replaceRoot(targetDestination)
        }
    }

    val startupBack = remember(applianceLaunchState, revealingTarget, selectRoot, simpleMode, onRequestExit) {
        val expectedState = applianceLaunchState
        {
            if (simpleMode) {
                startupFlags.simpleStartWaits = false
                applianceLaunchRequests.cancel(expectedState)
                rootState.startupReveal = null
                onRequestExit()
            } else if (revealingTarget != null) {
                rootState.startupReveal = null
                selectRoot(HomeKey)
            } else performMainStartupBack(
                requests = applianceLaunchRequests,
                expectedState = expectedState,
                selectRoot = selectRoot,
            )
        }
    }
    // Back with no player to return to: what rootBackAction does for an unarmed return.
    val backWithoutWarmPlayer: () -> Unit = {
        val action = rootBackAction(currentDestination == HomeKey, WarmReturnOpportunity())
        when (action) {
            BackAction.FINISH_ACTIVITY -> onRequestExit()
            BackAction.POP_NAVIGATION -> if (!backStack.navigateBackTowardHome()) onRequestExit()
            else -> Unit
        }
    }
    fun returnToWarmPlayer(onUnavailable: () -> Unit, explicit: Boolean = false) {
        rootState.playerEntry.request(playbackSelectionScope) {
            rootState.browseSteps.withdrawPending()
            rootState.browseSteps.joinStart()
            if (rootState.browseStop?.isCompleted == false) return@request
            val (channelId, recordingId) = playbackRuntime.playingNow()
            // Full screen and the page shortcuts still work after Back has spent its one return.
            if (explicit) rootState.playbackOrchestrator.browseNavigationSelected(channelId, recordingId)
            if (!rootState.playbackOrchestrator.canReturnToPlayer(channelId, recordingId)) {
                onUnavailable()
                return@request
            }
            when (val target = rootState.playbackOrchestrator.consumeWarmPlayerTarget(
                activeChannelId = channelId,
                activeRecordingId = recordingId,
                currentChannelReadiness = currentChannelReadiness,
                noteViewingIntent = { playbackRuntime.notePlaybackIntent() },
            )) {
                is PlayerRouteTarget.Live -> backStack.pushTransient(LivePlayerKey(target.channelId.value, target.channelName))
                is PlayerRouteTarget.Recording -> backStack.pushTransient(RecordingPlayerKey(target.recordingId.value))
                null -> Unit
            }
        }
    }
    val handleRootBack: () -> Unit = rootBack@{
        if (simpleGuide) {
            if (!rootState.playerEntry.pending) returnFromSimpleGuide()
            return@rootBack
        }
        if (applianceLaunchActive) {
            startupBack()
            return@rootBack
        }
        if (currentDestination == HomeKey && rootState.browseSteps.starting) {
            returnToWarmPlayer(backWithoutWarmPlayer)
            return@rootBack
        }
        if (settingsOnly) {
            onRequestExit()
            return@rootBack
        }

        when (
            rootBackAction(
                isStartDestination = currentDestination == HomeKey,
                warmReturn = playbackRuntime.playingNow().let { (channelId, recordingId) ->
                    if (rootState.playbackOrchestrator.canReturnToPlayer(channelId, recordingId)) warmReturn
                    else WarmReturnOpportunity()
                },
            )
        ) {
            BackAction.FINISH_ACTIVITY -> onRequestExit()
            BackAction.POP_NAVIGATION -> {
                if (!backStack.navigateBackTowardHome()) onRequestExit()
            }
            BackAction.RETURN_TO_PARENT -> Unit
            BackAction.RETURN_TO_PLAYER -> returnToWarmPlayer(backWithoutWarmPlayer)
        }
    }
    val browseBackHandler = remember { mutableStateOf(handleRootBack) }
    // NavDisplay does not intercept Back for a singleton root. The browse shell
    // still owns its focus layers before MainActivity's exit fallback may run.
    BackHandler(enabled = navigationAllowed && !applianceLaunchActive) {
        if (showRail) browseBackHandler.value() else handleRootBack()
    }
    // Every live start from browse: before the session is playable the player opens at once and
    // waits for it, then its entry start tunes this channel.
    val requestLivePlayer: (ChannelId, String) -> Unit = start@{ channelId, name ->
        // One request at a time: a repeated activation is consumed before it notes another intent.
        if (rootState.playerEntry.pending) return@start
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        val selection = currentLivePlaybackSelection(tvheadendSession.observation.value, channelId)
        val viewingIntent = playbackRuntime.notePlaybackIntent()
        rootState.playerEntry.request(playbackSelectionScope) {
            rootState.browseSteps.withdrawPending()
            rootState.browseSteps.joinStart()
            rootState.browseStop?.join()
            val target = rootState.playbackOrchestrator.requestLivePlayer(
                activeChannelId = playbackRuntime.playingNow().first,
                activeRecordingId = playbackRuntime.playingNow().second,
                requestedChannelId = channelId,
                requestedChannelName = name,
                viewingIntent = viewingIntent,
                startPlayback = { intent -> selection?.let { playbackRuntime.playLive(it, intent) } },
            ) ?: return@request
            val destination = LivePlayerKey(target.channelId.value, target.channelName)
            if (simpleGuide && backStack.lastOrNull() == GuideKey) {
                if (backStack.getOrNull(backStack.lastIndex - 1) is RecordingPlayerKey) {
                    profileState.simpleRecordingsReturn = null
                    backStack.replaceRoot(destination)
                } else {
                    backStack.popNavigation()
                    backStack[backStack.lastIndex] = destination
                }
            } else {
                // A player already open for another channel is replaced.
                if (backStack.lastOrNull() is LivePlayerKey) backStack.popNavigation()
                backStack.pushTransient(destination)
            }
        }
    }
    // Returns to the recording that still plays behind browse, without restarting it.
    val returnToWarmRecording: (DvrEntryId, () -> Unit) -> Boolean = warmRecording@{ id, beforeRequest ->
        // No recording can be adopted while a browse live start is changing the target.
        // Returning false leaves the caller's ordinary recording selection to join that start.
        if (rootState.playerEntry.pending || rootState.browseSteps.starting) return@warmRecording false
        rootState.browseSteps.withdrawPending()
        val currentTarget = playbackRuntime.activeTarget.value
        val currentSelection = playbackRuntime.recordingSelection.value
        val stillWarm = rootState.browseStop?.isCompleted != false && warmRecordingId(
            playingTarget(currentTarget, playbackRuntime.state.value), currentSelection,
            tvheadendSession.observation.value.currentSession) == id
        if (stillWarm) {
            beforeRequest()
            playbackRuntime.notePlaybackIntent()
            rootState.playerEntry.request(playbackSelectionScope) {
                rootState.browseSteps.withdrawPending()
                rootState.browseSteps.joinStart()
                val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                    activeChannelId = null, activeRecordingId = id, requestedRecordingId = id,
                    restartPlayback = false,
                    startPlayback = {
                        playbackRuntime.playRecording(requireNotNull(currentSelection), RecordingPlaybackStart.RESUME)
                    },
                ) ?: return@request
                backStack.pushTransient(recordingPlayerKey(target.recordingId, RecordingPlaybackStart.RESUME))
            }
        }
        stillWarm
    }
    val livePlayerRoute: @Composable (LivePlayerKey, Boolean) -> Unit = { destination, contentAllowed ->
        CompositionLocalProvider(LocalSessionChannelStepAllowed provides (currentDestination == destination)) {
            LivePlayerRouteContent(
                viewingPolicy = viewingPolicy,
                returningFromGuide = profileState.simpleGuidePlayerReturn == destination,
                onGuideReturnConsumed = {
                    if (profileState.simpleGuidePlayerReturn == destination) profileState.simpleGuidePlayerReturn = null
                },
                returningToRecording = profileState.simpleRecordingsReturn
                    ?.takeIf { it.first == destination && currentDestination == destination }?.second,
                onRecordingReturnConsumed = {
                    if (profileState.simpleRecordingsReturn?.first == destination) {
                        profileState.simpleRecordingsReturn = null
                    }
                },
                onPlayFromRecordings = { channel, selection, start, onInstalling ->
                    rootState.playerEntry.runRequest play@{
                        rootState.browseSteps.withdrawPending()
                        rootState.browseSteps.joinStart()
                        rootState.browseStop?.join()
                        val observation = tvheadendSession.observation.value
                        if (backStack.lastOrNull() != destination || !routingIsCurrent() ||
                            observation.currentSession !== selection.currentSession) return@play false
                        val origin = if (channel.value == destination.channelId) destination else
                            LivePlayerKey(channel.value, observation.channel(channel)?.name.orEmpty())
                        var started = false
                        var installing = false
                        val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                            playbackRuntime.playingNow().first,
                            playbackRuntime.playingNow().second,
                            selection.recordingId,
                            startPlayback = {
                                started =
                                    playbackRuntime.playRecording(selection, start, onInstalling = {
                                    installing = true
                                    onInstalling()
                                })?.isStarted == true
                            },
                        ) ?: return@play false
                        // Once live can be retired, the recording player owns any start error,
                        // as in Full.
                        if (!started && !installing) return@play false
                        // Do not suspend between replacing playback and publishing its route.
                        if (backStack.lastOrNull() != destination ||
                            !routingOwnerIsCurrent()
                        ) return@play false
                        backStack[backStack.lastIndex] = origin
                        profileState.simpleRecordingsReturn = origin to target.recordingId
                        backStack.pushTransient(recordingPlayerKey(target.recordingId, start))
                        true
                    }
                },
                onLeaveSimpleMode = {
                    settingsScope.launch {
                        changeUser(profileOwner.userProfiles.first().lastFull?.id, leavingSimple = true)
                    }
                },
                scheduleEntryRequestId =
                    profileState.simpleScheduleEntry.takeIf { currentDestination == destination },
                onScheduleEntryConsumed = { profileState.simpleScheduleEntry = null },
                onPlayRecording = { selection ->
                    rootState.playerEntry.request(playbackSelectionScope) {
                        rootState.browseSteps.withdrawPending()
                        rootState.browseSteps.joinStart()
                        rootState.browseStop?.join()
                        val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                            playbackRuntime.playingNow().first,
                            playbackRuntime.playingNow().second,
                            selection.recordingId,
                            startPlayback = { playbackRuntime.playRecording(selection, RecordingPlaybackStart.START_OVER) },
                        ) ?: return@request
                        backStack.pushTransient(recordingPlayerKey(target.recordingId, RecordingPlaybackStart.START_OVER))
                    }
                },
                onShowGuide = showGuide@{ channelId, programme ->
                    if (backStack.lastOrNull() != destination) return@showGuide
                    if (simpleMode && !viewingPolicy.guide) return@showGuide
                    rootState.guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                        programme?.id, programme?.start?.epochSeconds)
                    if (simpleMode) {
                        // Player zaps are local to the screen. Remember what actually plays,
                        // not the programme's channel (Show in Guide can point elsewhere).
                        val playingChannel = playbackRuntime.playingNow().first
                        playingChannel?.takeIf { it.value != destination.channelId }?.let { playing ->
                            val name =
                                tvheadendSession.observation.value.channel(playing)?.name.orEmpty()
                            backStack[backStack.lastIndex] = LivePlayerKey(playing.value, name)
                        }
                        backStack.add(GuideKey)
                    } else backStack.navigateTopLevel(GuideKey)
                },
                channelsVm = channelsVm,
                targetAspect = targetAspect,
                // Withdraw Full's player entry until its subscription is retired.
                contentAllowed = contentAllowed && !preparingSimplePlayback,
                channelId = ChannelId(destination.channelId),
                channelName = destination.channelName,
                onReconnect = {
                    appVm.reconnectNow(allowAutomaticBackoff = true)
                },
                onSimpleReconnect = { stillOwned ->
                    appVm.retrySimpleConnection(profileGeneration) {
                        stillOwned() && backStack.lastOrNull() == destination
                    }
                },
                onOpenConnectionSettings = if (simpleMode) null else ({
                    backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                }),
                connectionUiState = connectionUiState,
                startupChannelStartAtMillis = channelStartAtMillis,
                freshStart = freshStart,
                startupTarget = (enteringLaunchTarget ?: revealingTarget)
                    ?.takeIf { !preparingSimplePlayback && it.matchesPlayerKey(destination) },
                onStartupOutcome = { target, outcome ->
                    if (profileOwner.configurationGeneration.value != enteringProfileGeneration) {
                        applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(target))
                        if (rootState.startupReveal?.target == target) rootState.startupReveal = null
                        false
                    } else if (outcome == MainStartupPlaybackOutcome.RECOVERY) {
                        val accepted = applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(target)) ||
                            rootState.startupReveal?.target == target
                        if (rootState.startupReveal?.target == target) rootState.startupReveal = null
                        if (accepted) onStartupFinished()
                        accepted
                    } else {
                        val completed = completeEnteringPlayerVisibility(
                            requests = applianceLaunchRequests,
                            target = target,
                            channelId = ChannelId(destination.channelId),
                            channelName = destination.channelName,
                            outcome = outcome,
                        )
                        if (completed) {
                            onStartupFinished()
                            rootState.startupReveal = if (outcome == MainStartupPlaybackOutcome.PRESENTED) {
                                MainStartupReveal(target, enteringProfileGeneration)
                            } else null
                        }
                        completed
                    }
                },
                onClose = close@{
                    if (rootState.changingUser) return@close
                    enteringLaunchTarget?.let {
                        applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(it))
                    }
                    rootState.startupReveal = null
                    val originId = ChannelId(destination.channelId)
                    val playingId = (playbackRuntime.activeTarget.value as? AppPlaybackTarget.Live)
                        ?.channelId ?: originId
                    if (simpleMode) {
                        // A stop observed while Leave is replacing the route must not finish Home.
                        if (backStack.lastOrNull() == destination) onRequestExit()
                    } else {
                        closeNormalLivePlayer(
                            popBackStack = backStack::popNavigation,
                            selectRoot = selectRoot,
                        )
                        rootState.livePlayerReturn = backStack.lastOrNull()?.let {
                            it to PlayerReturnFocus(playingId, originId)
                        }
                    }
                },
            )
        }
    }
    val content: @Composable (PaddingValues, Boolean, Boolean, List<AppNavKey>) -> Unit = {
            contentPadding, drawerActive, contentAllowed, shellBackStack ->
            Box(Modifier.fillMaxSize().profileRouteDraw(currentDestination?.destination?.name ?: "NONE", drawerActive)
                .then(if (coldStartVisible) Modifier.clearAndSetSemantics {} else Modifier)) {
                val playerTransition = !shouldShowMainNavigationRail(shellBackStack.lastOrNull(), null, simpleMode)
                NavDisplay(
                    backStack = shellBackStack,
                    sceneStrategies = listOf(
                        rememberSidebarGuideSceneStrategy(drawerActive, currentDestination),
                    ),
                    onBack = {
                        if (showRail) browseBackHandler.value() else handleRootBack()
                    },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    transitionSpec = { appRouteContentTransform(playerTransition) },
                    popTransitionSpec = { appRouteContentTransform(playerTransition) },
                    predictivePopTransitionSpec = { appRouteContentTransform(playerTransition) },
                    entryProvider = entryProvider {
                    entry<HomeKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.HOME),
                    ) {
                        HomeRouteContent(
                            lastUpdateTime = rootState.lastUpdateTime,
                            homeFocus = profileState.homeFocus,
                            contentAllowed = contentAllowed || coldStartVisible,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !coldStartVisible && !drawerActive && currentDestination == HomeKey,
                            onContentDrawn = {
                                if (landingCatalogAvailable) {
                                    profileState.homeContentDrawn = true
                                }
                            },
                            channelsVm = channelsVm,
                            playingChannelId = playingChannelId,
                            playingRecordingId = warmRecordingId,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseFailure.failure,
                            onRetry = browseFailure.retry,
                            onOpenConnectionSettings = {
                                backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            },
                            onBrowseChannels = {
                                rootState.playbackOrchestrator.browseNavigationSelected(
                                    playingChannelId, playingRecordingId)
                                backStack.navigateTopLevel(ChannelsKey)
                            },
                            onPlay = requestLivePlayer,
                            onReturnToRecording = returnToWarmRecording,
                            onRecordings = { mode, entryId ->
                                rootState.recordingsScreenState.open(mode, entryId)
                                backStack.navigateTopLevel(RecordingsKey)
                            },
                            onGenre = { category ->
                                rootState.guideGenreRequest = category
                                backStack.navigateTopLevel(GuideKey)
                            },
                            onShowGuide = { channelId, programme ->
                                rootState.guideChannelRequest = PlayerReturnFocus(
                                    channelId, channelId, programme?.id, programme?.start?.epochSeconds)
                                backStack.navigateTopLevel(GuideKey)
                            },
                            onPlayRecording = { selection, intent ->
                                rootState.playerEntry.request(playbackSelectionScope) {
                                    rootState.browseSteps.withdrawPending()
                                    rootState.browseSteps.joinStart()
                                    rootState.browseStop?.join()
                                    val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playbackRuntime.playingNow().first,
                                        activeRecordingId = playbackRuntime.playingNow().second,
                                        requestedRecordingId = selection.recordingId,
                                        startPlayback = { playbackRuntime.playRecording(selection, intent) },
                                    ) ?: return@request
                                    backStack.pushTransient(recordingPlayerKey(target.recordingId, intent))
                                }
                            },
                        )
                    }

                    entry<ChannelsKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.CHANNELS),
                    ) {
                        ChannelsRouteContent(
                            onShowGuide = { channelId, programme ->
                                rootState.guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                    programme?.id, programme?.start?.epochSeconds)
                                backStack.navigateTopLevel(GuideKey)
                            },
                            channelsVm = channelsVm,
                            contentAllowed = contentAllowed,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !drawerActive && currentDestination == ChannelsKey,
                            playingChannelId = playingChannelId,
                            playerReturn = rootState.playerReturnFor(ChannelsKey),
                            view = ui.settings.channelsView,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseFailure.failure,
                            onRetryConnection = browseFailure.retry,
                            onOpenConnectionSettings = {
                                backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            },
                            onPlay = requestLivePlayer,
                            onPlayRecording = { selection ->
                                rootState.playerEntry.request(playbackSelectionScope) {
                                    rootState.browseSteps.withdrawPending()
                                    rootState.browseSteps.joinStart()
                                    rootState.browseStop?.join()
                                    val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playbackRuntime.playingNow().first,
                                        activeRecordingId = playbackRuntime.playingNow().second,
                                        requestedRecordingId = selection.recordingId,
                                        startPlayback = { playbackRuntime.playRecording(selection, RecordingPlaybackStart.START_OVER) },
                                    ) ?: return@request
                                    backStack.pushTransient(recordingPlayerKey(target.recordingId, RecordingPlaybackStart.START_OVER))
                                }
                            },
                        )
                    }

                    entry<GuideKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.GUIDE),
                    ) {
                        GuideRouteContent(
                            simpleMode = simpleMode,
                            simpleRecordings = viewingPolicy.recordings,
                            onBackToPlayer = handleRootBack.takeIf { simpleGuide },
                            guideActive = currentDestination == GuideKey,
                            channelsVm = channelsVm,
                            contentAllowed = contentAllowed,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !drawerActive && currentDestination == GuideKey,
                            playerReturn = rootState.guideChannelRequest ?: rootState.playerReturnFor(GuideKey),
                            genreRequest = rootState.guideGenreRequest,
                            genre = guideGenre,
                            onGenreChange = { guideGenre = it },
                            browseReturn = rootState.recordingPlayerReturnToGuide,
                            view = ui.settings.guideView,
                            programSelection = ui.settings.guideProgramSelection,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseFailure.failure,
                            onRetry = browseFailure.retry,
                            onOpenConnectionSettings = if (simpleMode) null else ({
                                backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            }),
                            onPlayRecording = { playbackSelection ->
                                val recordingId = playbackSelection.recordingId
                                rootState.playerEntry.request(playbackSelectionScope) {
                                    rootState.browseSteps.withdrawPending()
                                    rootState.browseSteps.joinStart()
                                    rootState.browseStop?.join()
                                    val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playbackRuntime.playingNow().first,
                                        activeRecordingId = playbackRuntime.playingNow().second,
                                        requestedRecordingId = recordingId,
                                        startPlayback = {
                                            playbackRuntime.playRecording(
                                                playbackSelection,
                                                RecordingPlaybackStart.START_OVER,
                                            )
                                        },
                                    ) ?: return@request
                                    backStack.pushTransient(
                                        recordingPlayerKey(
                                            recordingId = target.recordingId,
                                            start = RecordingPlaybackStart.START_OVER,
                                        ),
                                    )
                                }
                            },
                            onPlay = requestLivePlayer,
                        )
                    }

                    entry<RecordingsKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.RECORDINGS),
                    ) {
                        RecordingsRouteContent(
                            onShowGuide = { channelId, programme ->
                                rootState.guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                    programme?.id, programme?.start?.epochSeconds)
                                backStack.navigateTopLevel(GuideKey)
                            },
                            playingRecordingId = warmRecordingId,
                            onReturnToRecording = returnToWarmRecording,
                            view = ui.settings.recordingsView,
                            onViewChange = { settingsScope.launch { ui.store.setRecordingsView(it) } },
                            onWatchChannel = requestLivePlayer,
                            contentAllowed = contentAllowed,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !drawerActive && currentDestination == RecordingsKey,
                            backEnabled = !applianceLaunchActive,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseFailure.failure,
                            onRetry = browseFailure.retry,
                            onOpenConnectionSettings = {
                                backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            },
                            onPlayRecording = { playbackSelection, intent ->
                                val recordingId = playbackSelection.recordingId
                                rootState.playerEntry.request(playbackSelectionScope) {
                                    rootState.browseSteps.withdrawPending()
                                    rootState.browseSteps.joinStart()
                                    rootState.browseStop?.join()
                                    val target = rootState.playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playbackRuntime.playingNow().first,
                                        activeRecordingId = playbackRuntime.playingNow().second,
                                        requestedRecordingId = recordingId,
                                        startPlayback = {
                                            playbackRuntime.playRecording(
                                                playbackSelection,
                                                intent,
                                            )
                                        },
                                    ) ?: return@request
                                    backStack.pushTransient(
                                        recordingPlayerKey(target.recordingId, intent),
                                    )
                                }
                            },
                            state = rootState.recordingsScreenState,
                        )
                    }

                    entry<ProfileChooserKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.SWITCH_PROFILE),
                    ) {
                        if (contentAllowed) at.bernhardberger.tvhplayer.ui.screens.ProfileChooserScreen(
                            users, profileOwner,
                            onChoose = { id, stillHere ->
                                if (id == profileOwner.userProfiles.first().active?.id) {
                                    if (backStack.lastOrNull() == ProfileChooserKey && stillHere()) {
                                        backStack.popNavigation()
                                    }
                                } else changeUser(id) { backStack.lastOrNull() == ProfileChooserKey && stillHere() }
                            },
                            onBack = { if (backStack.lastOrNull() == ProfileChooserKey) backStack.popNavigation() },
                            atStartup = false,
                            initialFocusEnabled = !drawerActive && currentDestination == ProfileChooserKey,
                            isCurrent = currentDestination == ProfileChooserKey,
                            contentPadding = contentPadding,
                        )
                    }

                    entry<SettingsKey>(
                        metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.SETTINGS),
                    ) { destination ->
                        SettingsRouteContent(
                            channelsVm = channelsVm,
                            connectionPresentation = connectionPresentation,
                            onRetry = { appVm.reconnectNow(allowAutomaticBackoff = true) },
                            contentAllowed = contentAllowed || coldStartVisible,
                            section = destination.section,
                            isCurrent = currentDestination == destination,
                            initialFocusEnabled = !drawerActive && currentDestination == destination,
                            contentPadding = contentPadding,
                            backEnabled = !applianceLaunchActive,
                            onGoHome = { if (!settingsOnly) backStack.navigateTopLevel(HomeKey) },
                            onUseUserProfile = { id, stillOnPage ->
                                changeUser(id) { backStack.lastOrNull() == destination && stillOnPage() }
                            },
                            openConnectionSetup = destination.openConnectionSetup,
                        )
                    }

                    entry<LivePlayerKey> { destination -> livePlayerRoute(destination, contentAllowed) }

                    entry<RecordingPlayerKey> { destination ->
                        val end = visibleRecordingEnd?.takeIf { it.route == destination }
                        if (end != null) {
                            RecordingEndRoute(
                                end, rootState.recordingEndState, rootState.endStartState, backStack,
                                tvheadendSession, playbackRuntime, playbackSelectionScope,
                                autoContinue = runtimePlayback.autoContinue, shown = contentAllowed,
                                suppressUntilUp = (activityKeyCycles ?: rootState.endKeyCycles)::consumeUntilUp,
                                close = { closeRecordingEnd(it) },
                            )
                        } else if (backStack.any { it === destination }) {
                            RecordingPlayerRouteContent(
                                viewingPolicy = viewingPolicy,
                                onShowGuide = { channelId, programme ->
                                    if (backStack.lastOrNull() == destination && (!simpleMode || viewingPolicy.guide)) {
                                        rootState.guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                            programme?.id, programme?.start?.epochSeconds)
                                        if (simpleMode) backStack.add(GuideKey)
                                        else backStack.navigateTopLevel(GuideKey)
                                    }
                                },
                                targetAspect = targetAspect,
                                contentAllowed = contentAllowed,
                                recordingId = DvrEntryId(destination.recordingId),
                                playbackStart = destination.start.toPlaybackStart(),
                                connectionState = connectionState,
                                onReconnect = appVm::reconnectNow,
                                onClose = { popRecordingPlayer(destination) },
                                onOpenConnectionSettings = if (simpleMode) null else ({
                                    backStack.navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                                }),
                                playNextPending = rootState.playNextStart?.first === destination,
                                onPlayNext = { press, onAccepted ->
                                    launchRecordingPlayNext(
                                        destination, press, onAccepted, rootState.playNextStartState,
                                        backStack, playbackRuntime, playbackSelectionScope) {
                                        backStack.none { it === destination } && shouldStopPlaybackWhileBrowsing(
                                            isPlayerRoute = backStack.lastOrNull().let {
                                                it is LivePlayerKey || it is RecordingPlayerKey
                                            },
                                            mode = runtimePlayback.warmPlaybackMode,
                                        )
                                    }
                                },
                            )
                        }
                    }
                },
                )

            }
    }

    // Full can open the server list; Simple remains on the retrying startup surface.
    LaunchedEffect(
        activeUser, profileGeneration, routedServerProfile, noServerInUse, applianceLaunchState, selectRoot) {
        if (simpleMode || !noServerInUse || applianceLaunchState == ApplianceLaunchState.Idle) return@LaunchedEffect
        if (!routingIsCurrent()) return@LaunchedEffect
        cancelStartupAndSelectRoot(
            requests = applianceLaunchRequests,
            expectedState = applianceLaunchState,
            destination = SettingsKey(SettingsSection.CONNECTION),
            selectRoot = selectRoot,
        )
    }
    val startupAction = remember(applianceLaunchState, selectRoot, appVm, simpleMode, startupBack) {
        val expectedState = applianceLaunchState
        { action: AppErrorAction ->
            performMainStartupAction(
                action = action,
                onRetry = {
                    if (simpleMode) startupRetry.retryNow() else appVm.reconnectNow()
                },
                onConnectionSettings = {
                    if (!simpleMode) cancelStartupAndSelectRoot(
                        requests = applianceLaunchRequests,
                        expectedState = expectedState,
                        destination = SettingsKey(SettingsSection.CONNECTION),
                        selectRoot = selectRoot,
                    )
                },
                onClose = startupBack,
            )
        }
    }
    val startupRequestId = when (val launch = applianceLaunchState) {
        ApplianceLaunchState.Idle -> revealingTarget?.request?.id
        is ApplianceLaunchState.Pending -> launch.request.id.takeIf { guideRequest == null }
        is ApplianceLaunchState.Entering -> launch.target.request.id
    }
    // Capture the existing service at request entry, not the autoplay it subsequently starts.
    val returningToPlayback = mainStartupReturningToPlayback(
        rememberSaveable(startupRequestId, profileGeneration) {
            // Save the nullable value inside state so a saved null does not re-run initialization.
            mutableStateOf(activeChannelId?.value.takeIf { startupRequestId != null })
        }.value?.let(::ChannelId),
        enteringLaunchTarget ?: revealingTarget,
    )
    val startupChannelId = (enteringLaunchTarget ?: revealingTarget)?.channelId
    val startupChannel by remember(tvheadendSession, startupChannelId) {
        derivedStateOf(structuralEqualityPolicy()) {
            startupChannelId?.let { runtimePlayback.playbackObservation.channel(it) }
        }
    }
    val startupProfileChooser: @Composable () -> Unit = {
        at.bernhardberger.tvhplayer.ui.screens.ProfileChooserScreen(users, profileOwner,
            onChoose = { id, stillHere ->
                applianceLaunchRequests.startupChooserSelectedProfileId = id
                val active = profileOwner.userProfiles.first().active
                if (active?.id == id) startUser(active, stillHere) else changeUser(id, stillHere = stillHere)
                if (applianceLaunchRequests.startupChooserSelectedProfileId == id) {
                    applianceLaunchRequests.startupChooserSelectedProfileId = null
                }
            },
            onBack = {
                applianceLaunchRequests.startupChooserSelectedProfileId = null
                settingsScope.launch {
                    profileOwner.switchInProgress.first { !it }
                    val active = profileOwner.userProfiles.first().active ?: return@launch
                    if (startupFlags.startupChooserFinished ||
                        applianceLaunchRequests.startupChooserSelectedProfileId != null) {
                        return@launch
                    }
                    applianceLaunchRequests.startupChooserSelectedProfileId = active.id
                    startUser(active) {
                        !startupFlags.startupChooserFinished &&
                            applianceLaunchRequests.startupChooserSelectedProfileId == active.id
                    }
                }
            },
            atStartup = true,
            contentPadding = TvFullScreenPadding,
        )
    }
    // Logos and programme pictures load with the latest current session; the provider recomposes
    // nothing for guide or recording updates.
    ProvideAppArtwork(tvheadendSession) {
    MainStartupComposition(
        // Remote shortcuts that work on every screen. Each owns its whole key cycle, so the
        // release and repeats never reach what the press brought into focus.
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            val initialPress = key.action == android.view.KeyEvent.ACTION_DOWN && key.repeatCount == 0
            if (activityKeyCycles == null && rootState.endKeyCycles.keyEvent(MainStartupKeyMode.Inactive,
                    key.keyCode, key.action, key.repeatCount) ==
                at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyDecision.CONSUME
            ) return@onPreviewKeyEvent true
            if (startupChooser && when (key.keyCode) {
                    android.view.KeyEvent.KEYCODE_DVR, android.view.KeyEvent.KEYCODE_GUIDE,
                    android.view.KeyEvent.KEYCODE_TV -> true
                    else -> false
                }) {
                if (initialPress) (activityKeyCycles ?: rootState.endKeyCycles).consumeUntilUp(key.keyCode)
                return@onPreviewKeyEvent true
            }
            if (visibleRecordingEnd != null) {
                if (key.keyCode != android.view.KeyEvent.KEYCODE_MEDIA_STOP) return@onPreviewKeyEvent false
                if (initialPress) {
                    (activityKeyCycles ?: rootState.endKeyCycles).consumeUntilUp(key.keyCode)
                    closeRecordingEnd(visibleRecordingEnd, explicit = true)
                }
                return@onPreviewKeyEvent true
            }
            when (key.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_STOP -> simpleGuide
                android.view.KeyEvent.KEYCODE_DVR, android.view.KeyEvent.KEYCODE_GUIDE -> {
                    val isDvr = key.keyCode == android.view.KeyEvent.KEYCODE_DVR
                    // Simple mode has no pages to open: its live player shows the channel's schedule
                    // and, with Recordings on, the recordings list.
                    if (simpleMode && visibleLivePlayer != null && (!isDvr || viewingPolicy.recordings)) {
                        return@onPreviewKeyEvent false
                    }
                    if (!simpleMode && initialPress && navigationAllowed) {
                        browseShortcut(if (isDvr) RecordingsKey else GuideKey)
                    }
                    true
                }
                // TV returns to live TV on the last channel through the Appliance entry's request.
                // Unlike that entry it also leaves the recordings player: only live TV is "already there".
                android.view.KeyEvent.KEYCODE_TV -> {
                    if (initialPress && navigationAllowed) {
                        applianceLaunchRequests.requestEntry(
                            ApplianceEntryDestination.LIVE,
                            isPlayerVisible = visibleLivePlayer != null,
                        )
                    }
                    true
                }
                else -> false
            }
        }.onKeyEvent { event ->
            when (event.nativeKeyEvent.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_RECORD, android.view.KeyEvent.KEYCODE_GUIDE,
                android.view.KeyEvent.KEYCODE_DVR -> true
                else -> false
            }
        },
        state = MainStartupCompositionState(
            presentation = if (startupChooser) MainStartupPresentation.Inactive else effectiveStartupPresentation,
            navigationStartDestination = if (startupChooser) ProfileChooserKey else navigationStartDestination,
            navigationAllowed = startupChooser || navigationAllowed,
            contentAllowed =
                (applianceLaunchState == ApplianceLaunchState.Idle || guideRequest != null && backStack.isNotEmpty()) &&
                    effectiveStartupPresentation == MainStartupPresentation.Inactive &&
                    revealingTarget == null,
            requestId = startupRequestId,
            revealRequestId = revealingTarget?.request?.id,
            returningToPlayback = returningToPlayback,
            hideBranding = !freshStart,
        ),
        loadingTiming = startupLoadingTiming,
        startupChannel = startupChannel,
        startupConnected = runtimePlayback.playbackSession != null,
        simpleRetry = startupRetry,
        onBack = if (coldStartVisible) onRequestExit else startupBack,
        onAction = if (coldStartVisible) { action ->
            performMainStartupAction(
                action = action,
                onRetry = {
                    if (simpleMode) {
                        startupRetry.retryNow()
                    } else {
                        coldStart.retry()
                        appVm.reconnectNow(allowAutomaticBackoff = true)
                    }
                },
                onConnectionSettings = {
                    if (!simpleMode) {
                        coldStart.settle()
                        selectRoot(SettingsKey(SettingsSection.CONNECTION))
                    }
                },
                onClose = onRequestExit,
            )
        } else startupAction,
        registerActivityKeyContract = registerActivityKeyContract,
        onRevealed = { rootState.startupReveal = null },
        showWarmPlaybackScrim = shouldShowWarmPlaybackScrim(
            hasActivePlayback = runtimePlayback.playbackState !is AppPlaybackState.Idle,
            isPlayerRoute = isPlayer,
            mode = runtimePlayback.warmPlaybackMode,
        ),
        notices = { at.bernhardberger.tvhplayer.ui.notifications.AppShellNoticeHost() },
        persistentSurface = {
            if (shouldMountPersistentPlayerSurface(
                    hasActivePlayback = runtimePlayback.playbackState !is AppPlaybackState.Idle,
                    isPlayerRoute = isPlayer,
                )
            ) {
                val requestedFrameRate by playbackRuntime.frameRate.requested.collectAsStateWithLifecycle()
                PlayerVideoSurface(
                    player = playbackRuntime.player,
                    aspectRatio = targetAspect.mode,
                    videoVisible = runtimePlayback.videoPresentation.visible || visibleRecordingEnd != null,
                    debugVideoBackdropVisible = debugVideoBackdropVisible,
                    modifier = Modifier.fillMaxSize(),
                    // The startup screen and its reveal own an autoplay's first picture.
                    coverFadeMillis = rememberVideoCoverFadeMillis(
                        playerShown = isPlayer,
                        videoVisible = runtimePlayback.videoPresentation.visible,
                        instant = applianceLaunchActive || !ValueAnimator.areAnimatorsEnabled(),
                    ),
                    // Browse drops seamless requests, but avoids another HDMI blank for non-seamless ones.
                    frameRate = requestedFrameRate,
                    playerShown = isPlayer,
                )
            }
        },
        navigation = navigation@{ _, contentAllowed ->
            if (startupChooser) {
                startupProfileChooser()
                return@navigation
            }
            MainNavigationShell(
                showRail = showRail,
                // Use the browse role, not the live destination: the outgoing shell still covers video.
                coverBrowse = shouldCoverWarmPlayback(isPlayerRoute = false, mode = runtimePlayback.warmPlaybackMode),
                // The startup screen and its reveal own the way into an autoplay.
                motionEnabled = !applianceLaunchActive && ValueAnimator.areAnimatorsEnabled(),
                rail = {
                    val focusManager = LocalFocusManager.current
                    val railBackStack = rememberShellBackStack(backStack, playerShell = false, simpleMode = simpleMode)
                    // Hidden from the moment browse stops playback, not only once the stop completes.
                    val stopWhileBrowsing = shouldStopPlaybackWhileBrowsing(
                        isPlayerRoute = false, mode = runtimePlayback.warmPlaybackMode,
                    )
                    val railTarget = runtimePlayback.activeTarget
                    val railPlaybackState = runtimePlayback.playbackState
                    val nowPlaying by remember(
                        tvheadendSession, railTarget, railPlaybackState, warmRecordingId, stopWhileBrowsing,
                    ) {
                        derivedStateOf(structuralEqualityPolicy()) {
                            railNowPlaying(
                                railTarget, railPlaybackState, runtimePlayback.playbackObservation, warmRecordingId,
                                stopWhileBrowsing,
                            )
                        }
                    }
                    PlayerEntryOverlays(rootState.playerEntry,
                        playerShown = { !shouldShowMainNavigationRail(backStack.lastOrNull(), navigationStartDestination) }) {
                    ProvideWatchingProgress(playbackRuntime) {
                    SideRail(
                        modifier = if (coldStartVisible) Modifier.clearAndSetSemantics {} else Modifier,
                        // A fading rail keeps marking the page it fades with.
                        currentRoute = (railBackStack.lastOrNull() ?: currentDestination)?.destination,
                        connectionDegraded = connectionPresentation.degraded,
                        rootRoute = if (settingsOnly) AppDestination.SETTINGS else AppDestination.HOME,
                        availableDestinations = buildSet {
                            if (!settingsOnly) {
                                add(AppDestination.HOME)
                                add(AppDestination.CHANNELS)
                                add(AppDestination.GUIDE)
                                add(AppDestination.RECORDINGS)
                                if (!simpleMode && users.profiles.size > 1) add(AppDestination.SWITCH_PROFILE)
                            }
                            add(AppDestination.SETTINGS)
                        },
                        rootBackPriority = applianceLaunchActive,
                        onRootBack = handleRootBack,
                        onBackHandlerChanged = { browseBackHandler.value = it },
                        onShortcutHandlerChanged = { rootState.browseShortcutHandler = it },
                        onNavigate = navigate@{ destination ->
                            if (destination == AppDestination.SWITCH_PROFILE &&
                                currentDestination != ProfileChooserKey) {
                                backStack.pushTransient(ProfileChooserKey)
                                return@navigate
                            }
                            if (currentDestination?.destination == destination) {
                                focusManager.moveFocus(FocusDirection.Right)
                            } else {
                                // Deliberate rail navigation re-arms one warm return while
                                // playback remains active. Returning from the player via
                                // Back does not go through this path and must not re-arm.
                                rootState.playbackOrchestrator.browseNavigationSelected(
                                    activeChannelId = playingChannelId,
                                    activeRecordingId = playingRecordingId,
                                )
                                // The drawer opens the library; the Schedule screen is reached from its pill.
                                if (destination == AppDestination.RECORDINGS) {
                                    rootState.recordingsScreenState.open(
                                        at.bernhardberger.tvhplayer.core.DvrLibraryMode.ARCHIVE)
                                }
                                if (currentDestination == ProfileChooserKey) backStack.popNavigation()
                                backStack.navigateTopLevel(
                                    destination.toTopLevelKey(
                                        settingsSection = backStack.lastSettingsSection(),
                                    ),
                                )
                            }
                        },
                        nowPlaying = nowPlaying,
                        nowPlayingPaused = at.bernhardberger.tvhplayer.ui.components.drawerControlPaused(
                            nowPlaying?.target, runtimePlayback.activeTarget, runtimePlayback.livePause,
                            at.bernhardberger.tvhplayer.ui.components.rememberPlaybackIntent(playbackRuntime.player).value,
                        ) == true,
                        livePauseAvailable = runtimePlayback.livePause.availability == at.bernhardberger.tvhplayer.playback.LivePauseAvailability.READY ||
                            runtimePlayback.livePause.availability ==
                                at.bernhardberger.tvhplayer.playback.LivePauseAvailability.STARTING,
                        onToggleNowPlayingPause = {
                            val target = nowPlaying?.target
                            val playWhenReady = at.bernhardberger.tvhplayer.ui.components.drawerTogglePlayWhenReady(
                                target, playbackRuntime.activeTarget.value,
                                playbackRuntime.livePause.value, playbackRuntime.player.playWhenReady,
                            )
                            if (playWhenReady != null) {
                                // Same local/server transport as player keys, with the runtime's intent fence.
                                playbackRuntime.setSessionPlayWhenReady(playWhenReady) { playbackRuntime.activeTarget.value == target }
                            }
                        },
                        onStopNowPlaying = {
                            val target = nowPlaying?.target
                            if (at.bernhardberger.tvhplayer.ui.components.shouldStopDrawerPlayback(
                                    target, playbackRuntime.activeTarget.value,
                                    rootState.browseStop?.isCompleted == false,
                                )) {
                                rootState.browseStop = playbackSelectionScope.launch(
                                    start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED,
                                ) {
                                    withContext(NonCancellable) { playbackRuntime.stop() }
                                }
                            }
                        },
                        // Read from the collected observation so a guide that arrives later reaches the slot.
                        programmeAt = { channelId, atSec ->
                            runtimePlayback.playbackObservation.eventAt(
                                channelId, kotlin.time.Instant.fromEpochSeconds(atSec))
                        },
                        // The same warm return as Continue watching: the player opens on what plays.
                        onOpenNowPlaying = { returnToWarmPlayer(onUnavailable = {}, explicit = true) },
                        content = { contentPadding, drawerActive ->
                            content(contentPadding, drawerActive, contentAllowed, railBackStack)
                        },
                    )
                    }
                    }
                },
                fullScreen = {
                    ProvideWatchingProgress(playbackRuntime) {
                        val playerBackStack =
                            rememberShellBackStack(backStack, playerShell = true, simpleMode = simpleMode)
                        if (simpleMode) {
                            PlayerEntryOverlays(
                                rootState.playerEntry, playerShown = { backStack.lastOrNull() is LivePlayerKey }) {
                                content(TvFullScreenPadding, false, contentAllowed, playerBackStack)
                            }
                        } else content(TvFullScreenPadding, false, contentAllowed, playerBackStack)
                    }
                },
            )
        },
    )
    }
}

/** What has to survive a process death while the app is still starting or is in a Simple profile's setup. */
private class AppRootStartupFlags(
    chooserFinished: MutableState<Boolean>,
    settings: MutableState<Boolean>,
    awaitingConnection: MutableState<Boolean>,
    startWaits: MutableState<Boolean>,
) {
    var startupChooserFinished by chooserFinished
    var simpleSettings by settings
    var awaitingSimpleConnection by awaitingConnection
    // A Simple start that found no usable connection. Once there is one, bootstrap retires the
    // request made for the old state, so live is requested again unless Back ended the start.
    var simpleStartWaits by startWaits
}

@Composable
private fun rememberAppRootStartupFlags(): AppRootStartupFlags {
    val chooserFinished = rememberSaveable { mutableStateOf(false) }
    val settings = rememberSaveable { mutableStateOf(false) }
    val awaitingConnection = rememberSaveable { mutableStateOf(false) }
    val startWaits = rememberSaveable { mutableStateOf(false) }
    return remember { AppRootStartupFlags(chooserFinished, settings, awaitingConnection, startWaits) }
}

private class AppRootUiSettings(val store: UiSettingsStore, state: State<UiSettings>) {
    val settings by state
}

@Composable
private fun rememberAppRootUiSettings(
    initial: UiSettings,
    store: UiSettingsStore = koinInject(),
): AppRootUiSettings {
    val state = store.settings.collectAsStateWithLifecycle(initialValue = initial)
    return remember(store, state) { AppRootUiSettings(store, state) }
}

/** The playback facts the shell follows; reading one subscribes the reader to it alone. */
private class AppRootPlayback(
    val settings: PlayerSettingsStore,
    state: State<at.bernhardberger.tvhplayer.playback.AppPlaybackState>,
    target: State<AppPlaybackTarget?>,
    pause: State<at.bernhardberger.tvhplayer.playback.LivePauseState>,
    video: State<at.bernhardberger.tvhplayer.playback.AppVideoPresentation>,
    finished: State<at.bernhardberger.tvhplayer.playback.FinishedRecording?>,
    stoppedEnd: State<at.bernhardberger.tvhplayer.playback.FinishedRecording?>,
    warmMode: State<WarmPlaybackMode?>,
    continueAutomatically: State<Boolean>,
    observation: State<at.bernhardberger.tvheadend.sdk.core.SessionObservation>,
) {
    val playbackState by state
    val activeTarget by target
    val livePause by pause
    // A failed or ended target stays active for Retry; browse shows and returns to it only while it plays.
    val playing get() = playingTarget(activeTarget, playbackState)
    val videoPresentation by video
    val finishedRecording by finished
    val stoppedRecordingEnd by stoppedEnd
    val warmPlaybackMode by warmMode
    val autoContinue by continueAutomatically
    val playbackObservation by observation
    val playbackSession by derivedStateOf(referentialEqualityPolicy()) { playbackObservation.currentSession }
}

private fun AppPlaybackRuntime.playingNow() = playingIds(activeTarget.value, state.value)

@Composable
private fun rememberAppRootPlayback(
    runtime: AppPlaybackRuntime,
    session: TvheadendSession,
    settings: PlayerSettingsStore = koinInject(),
): AppRootPlayback {
    val state = runtime.state.collectAsStateWithLifecycle()
    val target = runtime.activeTarget.collectAsStateWithLifecycle()
    val pause = runtime.livePause.collectAsStateWithLifecycle()
    val video = runtime.videoPresentation.collectAsStateWithLifecycle()
    val finished = runtime.finishedRecording.collectAsStateWithLifecycle()
    val stoppedEnd = runtime.stoppedRecordingEnd.collectAsStateWithLifecycle()
    val warmMode = remember(settings) {
        settings.playerSettings.map { it.warmPlaybackMode }.distinctUntilChanged()
    }.collectAsStateWithLifecycle<WarmPlaybackMode?>(initialValue = null)
    val continueAutomatically = remember(settings) {
        settings.playerSettings.map { it.continueAutomatically }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val observation = session.observation.collectAsStateWithLifecycle()
    // Each State above is one object for as long as the shell is composed.
    return remember(session) {
        AppRootPlayback(
            settings, state, target, pause, video, finished, stoppedEnd, warmMode, continueAutomatically, observation,
        )
    }
}

/**
 * Whether the saved pages belong to another [navigationOwner] than the one the app starts on.
 * Decided once, on the first composition; [onStartOver] then drops what else was saved with them.
 */
@Composable
private fun rememberStartsOver(
    navigationOwner: String,
    startupChooser: Boolean,
    onStartOver: () -> Unit,
): MutableState<Boolean> {
    var savedNavigationOwner by rememberSaveable { mutableStateOf(navigationOwner) }
    val startsOver = remember {
        mutableStateOf((savedNavigationOwner != navigationOwner && !startupChooser).also { if (it) onStartOver() })
    }
    SideEffect { savedNavigationOwner = navigationOwner }
    return startsOver
}

/**
 * What startup shows and its retry. A Simple start holds a connection failure through its next attempt
 * and retries it by itself; every other start shows [actual] as it is.
 */
@Composable
private fun rememberSimpleStartup(
    actual: MainStartupPresentation,
    retryable: Boolean,
    simpleMode: Boolean,
    profileGeneration: Long,
    requestId: Long?,
    inProgress: Boolean,
    onRetry: suspend (stillOwned: () -> Boolean) -> Unit,
): Pair<MainStartupPresentation, SimpleRetry> {
    var pending by remember(simpleMode, profileGeneration, requestId) {
        mutableStateOf<MainStartupPresentation.Actionable?>(null)
    }
    val owned = retryable && actual !is MainStartupPresentation.Enter && actual != MainStartupPresentation.Inactive
    val failure = if (!owned) null else when (actual) {
        is MainStartupPresentation.Actionable -> actual
        is MainStartupPresentation.Passive -> pending
        else -> null
    }
    SideEffect { pending = failure }
    val retry = rememberSimpleRetry(
        owner = Triple(owned, profileGeneration, requestId),
        enabled = failure != null,
        inProgress = inProgress,
    ) { _, stillOwned -> onRetry(stillOwned) }
    return (failure?.withSimpleRetry() ?: actual) to retry
}

/** The time a channel start is judged by: when it began, then once more when its connection grace ends. */
@Composable
private fun rememberChannelStartNow(channelStartAtMillis: Long?): Long {
    var startupNow by remember(channelStartAtMillis) { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(channelStartAtMillis) {
        channelStartAtMillis?.let { started ->
            delay((started + CHANNEL_START_CONNECTION_GRACE_MILLIS -
                SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            startupNow = started + CHANNEL_START_CONNECTION_GRACE_MILLIS
        }
    }
    return startupNow
}

@Composable
private fun AppDisplayRate(ui: AppRootUiSettings) {
    val appWindow = LocalActivity.current?.window
    LaunchedEffect(appWindow, ui.settings.displayRefreshRate) {
        appWindow?.let { AppDisplayMode.of(it).useAppRate(ui.settings.displayRefreshRate) }
    }
}

@Composable
private fun InitializeWhatsNew(store: UiSettingsStore, onLastUpdateTime: (Long) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(store) {
        val packageInfo = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }
        store.initializeWhatsNew(BuildConfig.VERSION_CODE, packageInfo.firstInstallTime, packageInfo.lastUpdateTime)
        onLastUpdateTime(packageInfo.lastUpdateTime)
    }
}

/** What the shell remembers while it is composed, whichever profile is in use. */
private class AppRootState(
    simpleMode: Boolean,
    // A launch already under way owns this start; Back may end it before the start-over effect is done.
    val startedWithLaunch: Boolean,
    // The profile picked in the startup chooser before the activity was recreated.
    val interruptedStartupSelection: String?,
) {
    val recordingsScreenState = RecordingsScreenState()
    val playerEntry = PlayerEntryHandoff()
    val browseSteps = BrowseChannelStepHandoff()
    val playbackOrchestrator = AppRootPlaybackOrchestrator()
    val endKeyCycles = at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyCycleOwner()
    var browseStop by mutableStateOf<kotlinx.coroutines.Job?>(null)
    val recordingEndState = mutableStateOf<RecordingEndSession?>(null)
    var recordingEnd by recordingEndState
    val endStartState = mutableStateOf<kotlinx.coroutines.Job?>(null)
    var endStart by endStartState
    var recordingEndOrigin by mutableStateOf<AppNavKey?>(null)
    val playNextStartState = mutableStateOf<Pair<RecordingPlayerKey, kotlinx.coroutines.Job>?>(null)
    val playNextStart by playNextStartState
    var lastUpdateTime by mutableStateOf<Long?>(null)
    var startupReveal by mutableStateOf<MainStartupReveal?>(null)
    var playbackModePrepared by mutableStateOf(simpleMode)
    var changingUser by mutableStateOf(false)
    // Live player Back targets the browse destination it returned to, once.
    var livePlayerReturn by mutableStateOf<Pair<AppNavKey, PlayerReturnFocus>?>(null)
    var recordingPlayerReturnToGuide by mutableStateOf(false)
    var guideChannelRequest by mutableStateOf<PlayerReturnFocus?>(null)
    var guideGenreRequest by mutableStateOf<at.bernhardberger.tvhplayer.core.ProgrammeCategory?>(null)
    var browseShortcutHandler by mutableStateOf<(AppDestination) -> Boolean>({ false })

    fun playerReturnFor(destination: AppNavKey): PlayerReturnFocus? =
        livePlayerReturn?.takeIf { it.first == destination }?.second
}

/** What the shell forgets when the profile or its connection changes. */
private class AppRootProfileState {
    var simpleScheduleEntry by mutableStateOf<Long?>(null)
    var simpleGuidePlayerReturn by mutableStateOf<LivePlayerKey?>(null)
    var simpleRecordingsReturn by mutableStateOf<Pair<LivePlayerKey, DvrEntryId>?>(null)
    val homeFocus = mutableStateOf<at.bernhardberger.tvhplayer.core.HomeFocusKey?>(null)
    var homeContentDrawn by mutableStateOf(false)
}

private fun ApplianceLaunchTarget.matchesPlayerKey(destination: AppNavKey?): Boolean {
    val player = destination as? LivePlayerKey ?: return false
    return matchesPlayer(
        channelId = ChannelId(player.channelId),
        channelName = player.channelName,
    )
}

private fun AppDestination.toTopLevelKey(
    settingsSection: SettingsSection?,
): AppNavKey = when (this) {
    AppDestination.HOME -> HomeKey
    AppDestination.CHANNELS -> ChannelsKey
    AppDestination.GUIDE -> GuideKey
    AppDestination.RECORDINGS -> RecordingsKey
    AppDestination.SETTINGS -> SettingsKey(settingsSection ?: SettingsSection.GENERAL)
    AppDestination.SWITCH_PROFILE,
    AppDestination.LIVE_PLAYER,
    AppDestination.RECORDING_PLAYER -> error("Transient destination is not top-level")
}

internal fun recordingPlayerKey(
    recordingId: DvrEntryId,
    start: RecordingPlaybackStart,
): RecordingPlayerKey = RecordingPlayerKey(
    recordingId = recordingId.value,
    start = when (start) {
        RecordingPlaybackStart.RESUME -> RecordingStartMode.RESUME
        RecordingPlaybackStart.START_OVER -> RecordingStartMode.START_OVER
    },
)

private fun RecordingStartMode.toPlaybackStart(): RecordingPlaybackStart = when (this) {
    RecordingStartMode.RESUME -> RecordingPlaybackStart.RESUME
    RecordingStartMode.START_OVER -> RecordingPlaybackStart.START_OVER
}
