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
    val initialRoutingUsers = remember(applianceLaunchRequests) { applianceLaunchRequests.startupRoutingUsers }
    val users by profileOwner.userProfiles.collectAsStateWithLifecycle(
        initialValue = initialRoutingUsers ?: UserProfiles())
    val profileGeneration = profileOwner.configurationGeneration.collectAsStateWithLifecycle().value
    val serverProfile by profileOwner.serverProfile.collectAsStateWithLifecycle()
    val readyStartupState = startupState as? MainStartupState.Ready
    // The UI's two settings collectors can lag independently. A profile emission
    // invalidates this snapshot; it does not supply routing identity or mode.
    var routingUsers by remember(applianceLaunchRequests) { mutableStateOf(initialRoutingUsers) }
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

    var startupChooserFinished by rememberSaveable { mutableStateOf(false) }
    val startupChooser = readyStartupState.askForProfile && !startupChooserFinished
    val interruptedStartupSelection = remember(applianceLaunchRequests) {
        applianceLaunchRequests.startupChooserSelectedProfileId
    }
    val uiSettingsStore: UiSettingsStore = koinInject()
    val uiSettings by uiSettingsStore.settings.collectAsStateWithLifecycle(
        initialValue = UiSettings(simpleMode = readyStartupState.simpleMode),
    )
    var simpleSettings by rememberSaveable { mutableStateOf(false) }
    var awaitingSimpleConnection by rememberSaveable { mutableStateOf(false) }
    // Saved pages belong to the profile and connection they were opened on. After process death the
    // app may start on another profile, whose ids and mode they don't fit.
    val navigationOwner = "${activeUser?.id}:${activeUser?.currentConnectionId}"
    var savedNavigationOwner by rememberSaveable { mutableStateOf(navigationOwner) }
    var startsOver by remember {
        mutableStateOf((savedNavigationOwner != navigationOwner && !startupChooser).also {
            if (it) {
                simpleSettings = false
                awaitingSimpleConnection = false
            }
        })
    }
    SideEffect { savedNavigationOwner = navigationOwner }
    val viewingPolicy = activeUser.viewingPolicy()
    val simpleMode = viewingPolicy.simpleMode
    val simpleNeedsSetup = simpleMode && activeUser?.currentConnectionId == null
    val settingsOnly = simpleMode && (simpleSettings || simpleNeedsSetup || awaitingSimpleConnection)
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
    // A Simple start that found no usable connection. Once there is one, bootstrap retires the
    // request made for the old state, so live is requested again unless Back ended the start.
    var simpleStartWaits by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile, noServerInUse, settingsOnly, startupChooser) {
        if (simpleMode && !startupChooser && !settingsOnly && noServerInUse && routingIsCurrent()) {
            simpleStartWaits = true
            if (applianceLaunchRequests.state.value == ApplianceLaunchState.Idle) applianceLaunchRequests.request()
        }
    }
    LaunchedEffect(
        activeUser, profileGeneration, routedServerProfile, settingsOnly, serverConfigured, requestedLaunchState) {
        if (!simpleStartWaits || !serverConfigured) return@LaunchedEffect
        if (!simpleMode || settingsOnly || requestedLaunchState is ApplianceLaunchState.Entering) {
            simpleStartWaits = false
        } else if (requestedLaunchState == ApplianceLaunchState.Idle && routingIsCurrent()) {
            simpleStartWaits = false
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
    val onboardingNeeded = !serverConfigured && !noServerInUse &&
        readyStartupState.serverSettingsForRuntime(runtimeServerSettings).host.isBlank()
    if (!startupChooser && (savingFirstServer || onboardingNeeded)) {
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
                if (simpleNeedsSetup || awaitingSimpleConnection)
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
    val restoredBackStack = rememberAppNavBackStack(
        *listOfNotNull(navigationStartDestination).toTypedArray(),
    )
    // Emptied before the first frame, so another profile's saved page never shows.
    val backStack = remember(restoredBackStack) {
        restoredBackStack.apply { if (startsOver) clear() }
    }
    // A launch already under way owns this start; Back may end it before the effect below is done.
    val startsOverWithLaunch = remember { applianceLaunchRequests.state.value != ApplianceLaunchState.Idle }
    LaunchedEffect(startsOver, activeUser, profileGeneration, routedServerProfile) {
        if (!startsOver || !routingIsCurrent()) return@LaunchedEffect
        val startsOwnPlayback = !settingsOnly && !noServerInUse && !startsOverWithLaunch
        val autoplay = startsOwnPlayback && (simpleMode || uiSettingsStore.settings.first().autoStartPlayback)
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
            simpleStartWaits = false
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
    val navigateTopLevel: (AppNavKey) -> Unit = { destination ->
        backStack.navigateTopLevel(destination)
    }
    val recordingsScreenState = remember { RecordingsScreenState() }
    val focusManager = LocalFocusManager.current

    val appVm: AppConnectionViewModel = koinViewModel()
    val channelsVm: at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel = koinViewModel()
    val connectionPresentation by appVm.uiState.collectAsStateWithLifecycle()
    val connectionUiState = connectionPresentation.connection
    val connectionState by appVm.connectionState.collectAsStateWithLifecycle()
    val lastPlayedChannelStore: LastPlayedChannelStore = koinInject()
    val playbackRuntime: AppPlaybackRuntime = koinInject()
    val tvheadendSession: TvheadendSession = koinInject()
    val playbackSelectionScope = rememberCoroutineScope()
    var browseStop by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val playerEntry = remember { PlayerEntryHandoff() }
    val browseSteps = remember { BrowseChannelStepHandoff() }
    val playbackOrchestrator = remember { AppRootPlaybackOrchestrator() }
    val playerSettingsStore: PlayerSettingsStore = koinInject()
    val recordingEndState = remember { mutableStateOf<RecordingEndSession?>(null) }
    var recordingEnd by recordingEndState
    val endStartState = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var endStart by endStartState
    var recordingEndOrigin by remember { mutableStateOf<AppNavKey?>(null) }
    val playNextStartState = remember { mutableStateOf<Pair<RecordingPlayerKey, kotlinx.coroutines.Job>?>(null) }
    val playNextStart by playNextStartState
    val finishedRecording by playbackRuntime.finishedRecording.collectAsStateWithLifecycle()
    val stoppedRecordingEnd by playbackRuntime.stoppedRecordingEnd.collectAsStateWithLifecycle()
    val activityKeyCycles = at.bernhardberger.tvhplayer.ui.startup.LocalMainStartupKeyCycleOwner.current
    val endKeyCycles = remember { at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyCycleOwner() }
    val warmPlaybackMode by remember(playerSettingsStore) {
        playerSettingsStore.playerSettings.map { it.warmPlaybackMode }.distinctUntilChanged()
    }.collectAsStateWithLifecycle<WarmPlaybackMode?>(initialValue = null)
    val autoContinue by remember(playerSettingsStore) {
        playerSettingsStore.playerSettings.map { it.continueAutomatically }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val playbackState by playbackRuntime.state.collectAsStateWithLifecycle()
    val livePause by playbackRuntime.livePause.collectAsStateWithLifecycle()
    val activeTarget by playbackRuntime.activeTarget.collectAsStateWithLifecycle()
    val videoPresentation by playbackRuntime.videoPresentation.collectAsStateWithLifecycle()
    val activeChannelId = (activeTarget as? AppPlaybackTarget.Live)?.channelId
    val activeRecordingId = (activeTarget as? AppPlaybackTarget.Recording)?.recordingId
    // A failed or ended target stays active for Retry; browse shows and returns to it only while it plays.
    val browsePlaying = playingTarget(activeTarget, playbackState)
    val playingChannelId = (browsePlaying as? AppPlaybackTarget.Live)?.channelId
    val playingRecordingId = (browsePlaying as? AppPlaybackTarget.Recording)?.recordingId
    val recordingSelection by playbackRuntime.recordingSelection.collectAsStateWithLifecycle()
    val playbackObservation by tvheadendSession.observation.collectAsStateWithLifecycle()
    val playbackSession by remember(tvheadendSession) {
        derivedStateOf(referentialEqualityPolicy()) { playbackObservation.currentSession }
    }
    val warmRecordingId = warmRecordingId(browsePlaying, recordingSelection, playbackSession)
    val playingNow = { playingIds(playbackRuntime.activeTarget.value, playbackRuntime.state.value) }
    val recordingChannel by remember(tvheadendSession, activeRecordingId) {
        derivedStateOf(structuralEqualityPolicy()) {
            activeRecordingId?.let { playbackObservation.dvrEntry(it)?.channelId }
        }
    }
    // Created once here: the surface and both player screens read this one value.
    val targetAspect = rememberTargetAspect(activeTarget, playerSettingsStore) { recordingChannel }
    val context = LocalContext.current
    val appWindow = LocalActivity.current?.window
    LaunchedEffect(appWindow, uiSettings.displayRefreshRate) {
        appWindow?.let { AppDisplayMode.of(it).useAppRate(uiSettings.displayRefreshRate) }
    }
    val settingsScope = rememberCoroutineScope()
    var lastUpdateTime by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(uiSettingsStore) {
        val packageInfo = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }
        uiSettingsStore.initializeWhatsNew(BuildConfig.VERSION_CODE, packageInfo.firstInstallTime, packageInfo.lastUpdateTime)
        lastUpdateTime = packageInfo.lastUpdateTime
    }
    ApplyUiPresentationSettings(uiSettings)
    val browseFailure = at.bernhardberger.tvhplayer.ui.components.rememberBrowseConnectionFailure(
        connectionUiState, profileGeneration, appVm::reconnectNow)
    val browseConnectionFailure = browseFailure.failure
    val retryBrowseConnection = browseFailure.retry
    val currentChannelReadiness = connectionPresentation.currentChannelReadiness
    val landingCatalogAvailable = currentChannelReadiness.channelsAvailable() || currentChannelReadiness is CurrentChannelReadiness.Ready
    var startupReveal by remember { mutableStateOf<MainStartupReveal?>(null) }
    val revealingTarget = startupReveal?.targetFor(profileGeneration)
    val liveStartupRequest = when (val launch = applianceLaunchState) {
        is ApplianceLaunchState.Pending -> launch.request
        is ApplianceLaunchState.Entering -> launch.target.request
        ApplianceLaunchState.Idle -> null
    }?.takeIf { it.destination == ApplianceEntryDestination.LIVE }
    val channelStartAtMillis = remember(profileGeneration, liveStartupRequest?.id) {
        liveStartupRequest?.let { SystemClock.elapsedRealtime() }
    }
    var startupNow by remember(channelStartAtMillis) { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(channelStartAtMillis) {
        channelStartAtMillis?.let { started ->
            delay((started + CHANNEL_START_CONNECTION_GRACE_MILLIS -
                SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            startupNow = started + CHANNEL_START_CONNECTION_GRACE_MILLIS
        }
    }
    val startupPresentation = mainStartupPresentation(
        startupState = startupState,
        // A warm Guide entry does not obscure or steal focus from the current screen.
        launchState = if (guideRequest != null && backStack.isNotEmpty()) ApplianceLaunchState.Idle else applianceLaunchState,
        connectionState = connectionUiState,
        currentChannelReadiness = currentChannelReadiness,
        channelStartAtMillis = channelStartAtMillis,
        nowMillis = startupNow,
    )

    val currentDestination = backStack.lastOrNull()
    var playbackModePrepared by remember { mutableStateOf(simpleMode) }
    var changingUser by remember { mutableStateOf(false) }
    val preparingSimplePlayback = simpleMode && !startupChooser && !settingsOnly && !changingUser &&
        !playbackModePrepared && !noServerInUse
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile, preparingSimplePlayback) {
        if (simpleMode && !preparingSimplePlayback) return@LaunchedEffect
        if (!routingIsCurrent()) return@LaunchedEffect
        if (!simpleMode) playbackModePrepared = false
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
        if (fullPlayer != null) startupReveal = null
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
        playbackModePrepared = true
    }
    // The companion's GUIDE does what the key does in the Simple player: it toggles the schedule.
    var simpleScheduleEntry by remember(profileGeneration) { mutableStateOf<Long?>(null) }
    LaunchedEffect(browseEntry, redirectedBrowseEntry, activeUser, profileGeneration, routedServerProfile) {
        if (redirectedBrowseEntry && routingIsCurrent() && applianceLaunchRequests.state.value == browseEntry) {
            if (browseEntry?.request?.destination == ApplianceEntryDestination.GUIDE &&
                currentDestination is LivePlayerKey) {
                simpleScheduleEntry = browseEntry.request.id
            }
            applianceLaunchRequests.redirectBrowseEntryToLive(isLivePlayerVisible = currentDestination is LivePlayerKey)
        }
    }
    // Live player Back targets the browse destination it returned to, once.
    var livePlayerReturn by remember { mutableStateOf<Pair<AppNavKey, PlayerReturnFocus>?>(null) }
    var recordingPlayerReturnToGuide by remember { mutableStateOf(false) }
    var guideChannelRequest by remember { mutableStateOf<PlayerReturnFocus?>(null) }
    var simpleGuidePlayerReturn by remember(profileGeneration) { mutableStateOf<LivePlayerKey?>(null) }
    var simpleRecordingsReturn by remember(profileGeneration) { mutableStateOf<Pair<LivePlayerKey, DvrEntryId>?>(null) }
    LaunchedEffect(currentDestination, simpleRecordingsReturn) {
        simpleRecordingsReturn?.let { if (it.first !in backStack) simpleRecordingsReturn = null }
    }
    fun popRecordingPlayer(route: RecordingPlayerKey) {
        if (backStack.lastOrNull() != route || !backStack.popNavigation()) return
        simpleRecordingsReturn?.let { (origin, _) ->
            if (backStack.lastOrNull() == origin) simpleRecordingsReturn = origin to DvrEntryId(route.recordingId)
        }
        recordingPlayerReturnToGuide = backStack.lastOrNull() == GuideKey
    }
    var guideGenreRequest by remember { mutableStateOf<at.bernhardberger.tvhplayer.core.ProgrammeCategory?>(null) }
    var guideGenre by rememberSaveable { mutableStateOf(at.bernhardberger.tvhplayer.core.ProgrammeCategory.ALL) }
    val homeFocus = remember(profileGeneration) { mutableStateOf<at.bernhardberger.tvhplayer.core.HomeFocusKey?>(null) }
    LaunchedEffect(currentDestination, GuideKey in backStack) {
        if (livePlayerReturn?.first != currentDestination) livePlayerReturn = null
        if (simpleGuidePlayerReturn != currentDestination) simpleGuidePlayerReturn = null
        if (currentDestination != GuideKey) recordingPlayerReturnToGuide = false
        if (currentDestination != GuideKey) guideChannelRequest = null
        if (currentDestination != GuideKey) guideGenreRequest = null
        if (GuideKey !in backStack) {
            guideGenre = at.bernhardberger.tvhplayer.core.ProgrammeCategory.ALL
        }
    }
    val playerReturnFor = { destination: AppNavKey ->
        livePlayerReturn?.takeIf { it.first == destination }?.second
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
        simpleGuidePlayerReturn = player as? LivePlayerKey
        backStack.popNavigation()
    }
    LaunchedEffect(simpleGuide, playbackState, playerEntry.pending) {
        if (!simpleGuide || playerEntry.pending) return@LaunchedEffect
        val origin = backStack.getOrNull(backStack.lastIndex - 1) as? LivePlayerKey ?: return@LaunchedEffect
        if (playbackRuntime.liveRequestFailure(ChannelId(origin.channelId), null, playbackState) != null) {
            returnFromSimpleGuide()
        }
    }
    val retainsPlayer = isPlayer || simpleGuide
    val browseChannelStepEnabled = !retainsPlayer &&
        (warmPlaybackMode == WarmPlaybackMode.ON || warmPlaybackMode == WarmPlaybackMode.AUDIO_ONLY)
    SideEffect { browseSteps.playbackChanged(activeChannelId) }
    LaunchedEffect(playbackRuntime, browseSteps) {
        playbackRuntime.sessionStops.collect { browseSteps.withdrawPending() }
    }
    DisposableEffect(playbackRuntime, browseChannelStepEnabled) {
        val pacer = ChannelZapPacer()
        var pendingZap: kotlinx.coroutines.Job? = null
        var pendingIntent: Long? = null
        val unregister = if (browseChannelStepEnabled) {
            playbackRuntime.registerSessionChannelStep { direction ->
                if (playerEntry.pending) return@registerSessionChannelStep
                browseSteps.playbackChanged((playbackRuntime.activeTarget.value as? AppPlaybackTarget.Live)?.channelId)
                val channelCursor = browseSteps.channelCursor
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
                val step = browseSteps.queue(adjacentId) {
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
                    browseSteps.start(
                        playbackSelectionScope, step, entryPending = { playerEntry.pending },
                        onFinished = {
                            playbackRuntime.abandonLiveSelection(intent)
                            if (pendingIntent == intent) {
                                pendingIntent = null
                            }
                        },
                    ) {
                        browseStop?.join()
                        if (playbackRuntime.isPlaybackIntentStopped(intent)) return@start
                        playbackOrchestrator.startLiveChannelFromBrowse(adjacentId, intent) {
                            playbackRuntime.playLive(selection, it)
                        }
                    }
                }
            }
        } else null
        onDispose {
            unregister?.invoke()
            browseSteps.withdrawPending()
        }
    }
    LaunchedEffect(currentDestination != null, retainsPlayer, warmPlaybackMode, playbackRuntime) {
        val endOrigin = recordingEndOrigin
        recordingEndOrigin = null
        if (playNextStart != null || recordingEnd?.let { it.route != currentDestination } == true) {
            // The pending handoff fences both replacement retirement and any deferred
            // Off cleanup of the original. A generic stop could race a newer selection.
        } else if (!isPlayer && endOrigin != null && endOrigin == currentDestination) {
            // The end screen owns a fenced stop. Do not queue a second, unfenced browse stop.
        } else if (currentDestination != null && shouldStopPlaybackWhileBrowsing(retainsPlayer, warmPlaybackMode)) {
            // An accepted stop outlives route/setting changes; entry waits before reading the target.
            browseStop = playbackSelectionScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                withContext(NonCancellable) { playbackRuntime.stop() }
            }
        }
    }
    // Warm live playback behind browse has no player screen to retune it after a reconnect;
    // a channel paused there is stopped, since the restart ended what its Pause held.
    LaunchedEffect(isPlayer, simpleGuide, activeChannelId, warmPlaybackMode) {
        if (isPlayer || activeChannelId == null || warmPlaybackMode == null ||
            (!simpleGuide && warmPlaybackMode == WarmPlaybackMode.OFF)) return@LaunchedEffect
        tvheadendSession.observation.map { it.currentSession }.distinctUntilChanged { old, new -> old === new }
            .filterNotNull().collect {
                // Opening the player right after the reconnect must not abandon the retune halfway.
                withContext(NonCancellable) { playbackRuntime.retuneAfterReconnect(stopIfPaused = true) }
            }
    }
    val enteringLaunchTarget =
        (applianceLaunchState as? ApplianceLaunchState.Entering)?.target
    val launchRequest = (applianceLaunchState as? ApplianceLaunchState.Pending)?.request ?: enteringLaunchTarget?.request
    val enteringProfileGeneration = remember(launchRequest) { profileOwner.configurationGeneration.value }
    val visibleLivePlayer = currentDestination as? LivePlayerKey
    val visibleLivePlayerChannelId = visibleLivePlayer?.channelId?.let(::ChannelId)
    val visibleLivePlayerName = visibleLivePlayer?.channelName
    val matchingEnteringPlayerVisible = enteringLaunchTarget?.let { target ->
        visibleLivePlayerChannelId != null &&
            visibleLivePlayerName != null &&
            target.matchesPlayer(
                channelId = visibleLivePlayerChannelId,
                channelName = visibleLivePlayerName,
            )
    } == true
    var homeContentDrawn by remember(profileGeneration) { mutableStateOf(false) }
    val coldStart = rememberColdStart(
        // Nothing connects while no server is in use, so there is no connection to wait for.
        launchIdle = applianceLaunchState == ApplianceLaunchState.Idle && !noServerInUse && !settingsOnly,
        connectionState = connectionUiState,
        currentChannelReadiness = currentChannelReadiness,
        loadingTiming = startupLoadingTiming,
        landingContentDrawn = homeContentDrawn,
    )
    val coldStartVisible = !settingsOnly && !startupChooser && applianceLaunchState == ApplianceLaunchState.Idle &&
        coldStart.presentation != MainStartupPresentation.Inactive
    val actualStartupPresentation = if (coldStartVisible) coldStart.presentation else startupPresentation
    var pendingSimpleFailure by remember(simpleMode, profileGeneration, liveStartupRequest?.id) {
        mutableStateOf<MainStartupPresentation.Actionable?>(null)
    }
    val ownsSimpleStartup = simpleMode && applianceLaunchState !is ApplianceLaunchState.Entering &&
        actualStartupPresentation !is MainStartupPresentation.Enter &&
            actualStartupPresentation != MainStartupPresentation.Inactive
    val simpleStartupFailure = if (!ownsSimpleStartup) null else when (actualStartupPresentation) {
        is MainStartupPresentation.Actionable -> actualStartupPresentation
        is MainStartupPresentation.Passive -> pendingSimpleFailure
        else -> null
    }
    SideEffect { pendingSimpleFailure = simpleStartupFailure }
    val effectiveStartupPresentation = simpleStartupFailure?.withSimpleRetry() ?: actualStartupPresentation
    val startupRetry = rememberSimpleRetry(
        owner = Triple(ownsSimpleStartup, profileGeneration, liveStartupRequest?.id),
        enabled = simpleStartupFailure != null,
        inProgress = (connectionUiState == ConnectionUiState.Connecting &&
            playbackObservation.sessionState != SessionState.Disconnected) ||
            connectionUiState == ConnectionUiState.SyncingChannels,
    ) { _, stillOwned ->
        if (!routingIsCurrent()) return@rememberSimpleRetry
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
        val targetSettings = uiSettingsStore.settings.first()
        val committed = profileOwner.userProfiles.first()
        val current = committed.active?.takeIf { it.id == selected.id } ?: return
        if (!stillHere()) return
        val startSimple = current.mode == UserProfileMode.SIMPLE
        val requestedEntry = applianceLaunchRequests.startupChooserDestination
            .takeIf { startupChooser && !startSimple }
        applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
        // Observe the committed connection before requesting its start; bootstrap observes it too.
        profileOwner.serverProfile.value?.let(applianceLaunchRequests::observeProfile)
        startupReveal = null
        playbackModePrepared = startSimple
        simpleSettings = false
        awaitingSimpleConnection = startSimple && current.currentConnectionId == null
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
            startupChooserFinished = true
        }
    }

    LaunchedEffect(startupChooser, interruptedStartupSelection) {
        val id = interruptedStartupSelection ?: return@LaunchedEffect
        if (!startupChooser) return@LaunchedEffect
        // Never repeat sign-in after recreation. Continue only if the previous visit committed.
        profileOwner.switchInProgress.first { !it }
        val active = profileOwner.userProfiles.first().active
        val stillHere = { !startupChooserFinished && applianceLaunchRequests.startupChooserSelectedProfileId == id }
        if (!stillHere()) return@LaunchedEffect
        if (active?.id == id) startUser(active, stillHere)
        else applianceLaunchRequests.startupChooserSelectedProfileId = null
    }

    suspend fun changeUser(id: String?, leavingSimple: Boolean = false, stillHere: () -> Boolean = { true }) {
        if (changingUser || !stillHere()) return
        changingUser = true
        try {
                if (leavingSimple) {
                    applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
                    startupReveal = null
                }
                if (id == null) {
                    // This is a settings visit, not a change to the profile's stored mode.
                    simpleSettings = true
                    awaitingSimpleConnection = false
                    selectRoot(SettingsKey(SettingsSection.PROFILES))
                    playbackRuntime.stop()
                    return
                }
                val selected = profileOwner.useUserProfile(id, stillHere) {
                    browseSteps.withdrawPending()
                    browseSteps.joinStart()
                    browseStop?.join()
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
            changingUser = false
        }
    }

    LaunchedEffect(simpleNeedsSetup, startupChooser, activeUser, profileGeneration, routedServerProfile) {
        if (simpleNeedsSetup && !startupChooser && routingIsCurrent()) {
            awaitingSimpleConnection = true
            applianceLaunchRequests.cancel(applianceLaunchRequests.state.value)
            coldStart.settle()
            selectRoot(SettingsKey(SettingsSection.CONNECTION, openConnectionSetup = true))
        }
    }
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile) {
        if (!simpleMode && routingIsCurrent()) {
            simpleSettings = false
            awaitingSimpleConnection = false
        }
    }
    LaunchedEffect(activeUser, profileGeneration, routedServerProfile, awaitingSimpleConnection, noServerInUse) {
        if (simpleMode && awaitingSimpleConnection && activeUser?.currentConnectionId != null &&
            !noServerInUse && routingIsCurrent()) {
            awaitingSimpleConnection = false
            simpleSettings = false
            profileOwner.serverProfile.value?.let(applianceLaunchRequests::observeProfile)
            selectRoot(HomeKey)
            applianceLaunchRequests.request()
        }
    }

    // One-shot warm-player return: armed when a service/recording becomes active
    // or the user navigates deliberately while playback remains warm; consumed
    // before returning to the player so root Back cannot loop. Player Back alone
    // does not re-arm.
    val warmReturn = playbackOrchestrator.warmReturn
    val browseShortcutHandler = remember { mutableStateOf<(AppDestination) -> Boolean>({ false }) }
    fun browseShortcut(destination: AppNavKey) {
        if (showRail && browseShortcutHandler.value(destination.destination)) return
        if (currentDestination == destination) return
        playbackOrchestrator.browseNavigationSelected(playingChannelId, playingRecordingId)
        if (backStack.isEmpty()) navigationStartDestination = destination
        navigateTopLevel(destination)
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
        playbackOrchestrator.activePlaybackChanged(playingChannelId, playingRecordingId)
    }

    val visibleRecordingEnd = recordingEnd?.takeIf { it.route == currentDestination }
    fun closeRecordingEnd(
        end: RecordingEndSession, stop: Boolean = true, explicit: Boolean = false, pop: Boolean = true,
    ) {
        val current = recordingEnd?.takeIf { it.finished === end.finished &&
            (!pop || backStack.lastOrNull() == it.route) } ?: return
        val pending = endStart
        pending?.cancel()
        endStart = null
        recordingEnd = null
        if (pop) {
            popRecordingPlayer(current.route)
            recordingEndOrigin = backStack.lastOrNull()
        }
        if (stop) playbackSelectionScope.launch {
            pending?.join()
            playbackRuntime.stopRecordingEnd(current.finished, explicit)
        }
    }
    LaunchedEffect(stoppedRecordingEnd, visibleRecordingEnd?.finished) {
        val end = visibleRecordingEnd ?: return@LaunchedEffect
        if (stoppedRecordingEnd === end.finished) closeRecordingEnd(end, stop = false)
    }
    LaunchedEffect(playbackSession, visibleRecordingEnd?.finished) {
        val end = visibleRecordingEnd ?: return@LaunchedEffect
        if (playbackSession !== end.session) closeRecordingEnd(end)
    }
    LaunchedEffect(currentDestination) {
        playNextStart?.let { (route, job) ->
            if (backStack.none { it === route }) job.cancel()
        }
        if (recordingEndOrigin != currentDestination) recordingEndOrigin = null
        recordingEnd?.takeIf { it.route != currentDestination }?.let { closeRecordingEnd(it, pop = false) }
    }
    LaunchedEffect(finishedRecording, currentDestination, playbackState) {
        if (visibleRecordingEnd != null) return@LaunchedEffect
        val route = currentDestination as? RecordingPlayerKey
        fun returnToOrigin() {
            if (route != null && backStack.lastOrNull() == route) {
                popRecordingPlayer(route)
                recordingEndOrigin = backStack.lastOrNull()
            }
        }
        val finished = finishedRecording?.takeIf(playbackRuntime::isCurrentFinishedRecording)
        if (finished == null) {
            if (route != null && playbackState == AppPlaybackState.Finished &&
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
                    recordingEnd = RecordingEndSession(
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

    LaunchedEffect(startupReveal, profileGeneration, currentDestination, applianceLaunchState) {
        if (startupReveal != null && revealingTarget == null ||
            revealingTarget?.matchesPlayerKey(currentDestination) == false ||
            applianceLaunchState is ApplianceLaunchState.Pending ||
            (applianceLaunchState is ApplianceLaunchState.Entering && enteringLaunchTarget != revealingTarget)
        ) startupReveal = null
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
                simpleStartWaits = false
                applianceLaunchRequests.cancel(expectedState)
                startupReveal = null
                onRequestExit()
            } else if (revealingTarget != null) {
                startupReveal = null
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
        playerEntry.request(playbackSelectionScope) {
            browseSteps.withdrawPending()
            browseSteps.joinStart()
            if (browseStop?.isCompleted == false) return@request
            val (channelId, recordingId) = playingNow()
            // Full screen and the page shortcuts still work after Back has spent its one return.
            if (explicit) playbackOrchestrator.browseNavigationSelected(channelId, recordingId)
            if (!playbackOrchestrator.canReturnToPlayer(channelId, recordingId)) {
                onUnavailable()
                return@request
            }
            when (val target = playbackOrchestrator.consumeWarmPlayerTarget(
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
            if (!playerEntry.pending) returnFromSimpleGuide()
            return@rootBack
        }
        if (applianceLaunchActive) {
            startupBack()
            return@rootBack
        }
        if (currentDestination == HomeKey && browseSteps.starting) {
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
                warmReturn = playingNow().let { (channelId, recordingId) ->
                    if (playbackOrchestrator.canReturnToPlayer(channelId, recordingId)) warmReturn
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
        if (playerEntry.pending) return@start
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        val selection = currentLivePlaybackSelection(tvheadendSession.observation.value, channelId)
        val viewingIntent = playbackRuntime.notePlaybackIntent()
        playerEntry.request(playbackSelectionScope) {
            browseSteps.withdrawPending()
            browseSteps.joinStart()
            browseStop?.join()
            val target = playbackOrchestrator.requestLivePlayer(
                activeChannelId = playingNow().first,
                activeRecordingId = playingNow().second,
                requestedChannelId = channelId,
                requestedChannelName = name,
                viewingIntent = viewingIntent,
                startPlayback = { intent -> selection?.let { playbackRuntime.playLive(it, intent) } },
            ) ?: return@request
            val destination = LivePlayerKey(target.channelId.value, target.channelName)
            if (simpleGuide && backStack.lastOrNull() == GuideKey) {
                if (backStack.getOrNull(backStack.lastIndex - 1) is RecordingPlayerKey) {
                    simpleRecordingsReturn = null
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
        if (playerEntry.pending || browseSteps.starting) return@warmRecording false
        browseSteps.withdrawPending()
        val currentTarget = playbackRuntime.activeTarget.value
        val currentSelection = playbackRuntime.recordingSelection.value
        val stillWarm = browseStop?.isCompleted != false && warmRecordingId(
            playingTarget(currentTarget, playbackRuntime.state.value), currentSelection,
            tvheadendSession.observation.value.currentSession) == id
        if (stillWarm) {
            beforeRequest()
            playbackRuntime.notePlaybackIntent()
            playerEntry.request(playbackSelectionScope) {
                browseSteps.withdrawPending()
                browseSteps.joinStart()
                val target = playbackOrchestrator.requestRecordingPlayer(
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
                            lastUpdateTime = lastUpdateTime,
                            homeFocus = homeFocus,
                            contentAllowed = contentAllowed || coldStartVisible,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !coldStartVisible && !drawerActive && currentDestination == HomeKey,
                            onContentDrawn = {
                                if (landingCatalogAvailable) {
                                    homeContentDrawn = true
                                }
                            },
                            channelsVm = channelsVm,
                            playingChannelId = playingChannelId,
                            playingRecordingId = warmRecordingId,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseConnectionFailure,
                            onRetry = retryBrowseConnection,
                            onOpenConnectionSettings = { navigateTopLevel(SettingsKey(SettingsSection.CONNECTION)) },
                            onBrowseChannels = {
                                playbackOrchestrator.browseNavigationSelected(playingChannelId, playingRecordingId)
                                navigateTopLevel(ChannelsKey)
                            },
                            onPlay = requestLivePlayer,
                            onReturnToRecording = returnToWarmRecording,
                            onRecordings = { mode, entryId -> recordingsScreenState.open(mode, entryId); navigateTopLevel(RecordingsKey) },
                            onGenre = { category -> guideGenreRequest = category; navigateTopLevel(GuideKey) },
                            onShowGuide = { channelId, programme ->
                                guideChannelRequest = PlayerReturnFocus(channelId, channelId, programme?.id, programme?.start?.epochSeconds)
                                navigateTopLevel(GuideKey)
                            },
                            onPlayRecording = { selection, intent ->
                                playerEntry.request(playbackSelectionScope) {
                                    browseSteps.withdrawPending()
                                    browseSteps.joinStart()
                                    browseStop?.join()
                                    val target = playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playingNow().first,
                                        activeRecordingId = playingNow().second,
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
                                guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                    programme?.id, programme?.start?.epochSeconds)
                                navigateTopLevel(GuideKey)
                            },
                            channelsVm = channelsVm,
                            contentAllowed = contentAllowed,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !drawerActive && currentDestination == ChannelsKey,
                            playingChannelId = playingChannelId,
                            playerReturn = playerReturnFor(ChannelsKey),
                            view = uiSettings.channelsView,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseConnectionFailure,
                            onRetryConnection = retryBrowseConnection,
                            onOpenConnectionSettings = {
                                navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            },
                            onPlay = requestLivePlayer,
                            onPlayRecording = { selection ->
                                playerEntry.request(playbackSelectionScope) {
                                    browseSteps.withdrawPending()
                                    browseSteps.joinStart()
                                    browseStop?.join()
                                    val target = playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playingNow().first,
                                        activeRecordingId = playingNow().second,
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
                            playerReturn = guideChannelRequest ?: playerReturnFor(GuideKey),
                            genreRequest = guideGenreRequest,
                            genre = guideGenre,
                            onGenreChange = { guideGenre = it },
                            browseReturn = recordingPlayerReturnToGuide,
                            view = uiSettings.guideView,
                            programSelection = uiSettings.guideProgramSelection,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseConnectionFailure,
                            onRetry = retryBrowseConnection,
                            onOpenConnectionSettings = if (simpleMode) null else ({
                                navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            }),
                            onPlayRecording = { playbackSelection ->
                                val recordingId = playbackSelection.recordingId
                                playerEntry.request(playbackSelectionScope) {
                                    browseSteps.withdrawPending()
                                    browseSteps.joinStart()
                                    browseStop?.join()
                                    val target = playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playingNow().first,
                                        activeRecordingId = playingNow().second,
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
                                guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                    programme?.id, programme?.start?.epochSeconds)
                                navigateTopLevel(GuideKey)
                            },
                            playingRecordingId = warmRecordingId,
                            onReturnToRecording = returnToWarmRecording,
                            view = uiSettings.recordingsView,
                            onViewChange = { settingsScope.launch { uiSettingsStore.setRecordingsView(it) } },
                            onWatchChannel = requestLivePlayer,
                            contentAllowed = contentAllowed,
                            contentPadding = contentPadding,
                            initialFocusEnabled = !drawerActive && currentDestination == RecordingsKey,
                            backEnabled = !applianceLaunchActive,
                            connectionUiState = connectionUiState,
                            connectionFailure = browseConnectionFailure,
                            onRetry = retryBrowseConnection,
                            onOpenConnectionSettings = {
                                navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                            },
                            onPlayRecording = { playbackSelection, intent ->
                                val recordingId = playbackSelection.recordingId
                                playerEntry.request(playbackSelectionScope) {
                                    browseSteps.withdrawPending()
                                    browseSteps.joinStart()
                                    browseStop?.join()
                                    val target = playbackOrchestrator.requestRecordingPlayer(
                                        activeChannelId = playingNow().first,
                                        activeRecordingId = playingNow().second,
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
                            state = recordingsScreenState,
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
                            onGoHome = { if (!settingsOnly) navigateTopLevel(HomeKey) },
                            onUseUserProfile = { id, stillOnPage ->
                                changeUser(id) { backStack.lastOrNull() == destination && stillOnPage() }
                            },
                            openConnectionSetup = destination.openConnectionSetup,
                        )
                    }

                    entry<LivePlayerKey> { destination ->
                        CompositionLocalProvider(LocalSessionChannelStepAllowed provides (currentDestination == destination)) {
                            LivePlayerRouteContent(
                                viewingPolicy = viewingPolicy,
                                returningFromGuide = simpleGuidePlayerReturn == destination,
                                onGuideReturnConsumed = {
                                    if (simpleGuidePlayerReturn == destination) simpleGuidePlayerReturn = null
                                },
                                returningToRecording = simpleRecordingsReturn
                                    ?.takeIf { it.first == destination && currentDestination == destination }?.second,
                                onRecordingReturnConsumed = {
                                    if (simpleRecordingsReturn?.first == destination) simpleRecordingsReturn = null
                                },
                                onPlayFromRecordings = { channel, selection, start, onInstalling ->
                                    playerEntry.runRequest play@{
                                        browseSteps.withdrawPending()
                                        browseSteps.joinStart()
                                        browseStop?.join()
                                        val observation = tvheadendSession.observation.value
                                        if (backStack.lastOrNull() != destination || !routingIsCurrent() ||
                                            observation.currentSession !== selection.currentSession) return@play false
                                        val origin = if (channel.value == destination.channelId) destination else
                                            LivePlayerKey(channel.value, observation.channel(channel)?.name.orEmpty())
                                        var started = false
                                        var installing = false
                                        val target = playbackOrchestrator.requestRecordingPlayer(
                                            playingNow().first, playingNow().second, selection.recordingId,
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
                                        simpleRecordingsReturn = origin to target.recordingId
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
                                    simpleScheduleEntry.takeIf { currentDestination == destination },
                                onScheduleEntryConsumed = { simpleScheduleEntry = null },
                                onPlayRecording = { selection ->
                                    playerEntry.request(playbackSelectionScope) {
                                        browseSteps.withdrawPending()
                                        browseSteps.joinStart()
                                        browseStop?.join()
                                        val target = playbackOrchestrator.requestRecordingPlayer(
                                            playingNow().first,
                                            playingNow().second,
                                            selection.recordingId,
                                            startPlayback = { playbackRuntime.playRecording(selection, RecordingPlaybackStart.START_OVER) },
                                        ) ?: return@request
                                        backStack.pushTransient(recordingPlayerKey(target.recordingId, RecordingPlaybackStart.START_OVER))
                                    }
                                },
                                onShowGuide = showGuide@{ channelId, programme ->
                                    if (backStack.lastOrNull() != destination) return@showGuide
                                    if (simpleMode && !viewingPolicy.guide) return@showGuide
                                    guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                        programme?.id, programme?.start?.epochSeconds)
                                    if (simpleMode) {
                                        // Player zaps are local to the screen. Remember what actually plays,
                                        // not the programme's channel (Show in Guide can point elsewhere).
                                        val playingChannel = playingNow().first
                                        playingChannel?.takeIf { it.value != destination.channelId }?.let { playing ->
                                            val name =
                                                tvheadendSession.observation.value.channel(playing)?.name.orEmpty()
                                            backStack[backStack.lastIndex] = LivePlayerKey(playing.value, name)
                                        }
                                        backStack.add(GuideKey)
                                    } else navigateTopLevel(GuideKey)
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
                                    navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                                }),
                                connectionUiState = connectionUiState,
                                startupChannelStartAtMillis = channelStartAtMillis,
                                freshStart = freshStart,
                                startupTarget = (enteringLaunchTarget ?: revealingTarget)
                                    ?.takeIf { !preparingSimplePlayback && it.matchesPlayerKey(destination) },
                                onStartupOutcome = { target, outcome ->
                                    if (profileOwner.configurationGeneration.value != enteringProfileGeneration) {
                                        applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(target))
                                        if (startupReveal?.target == target) startupReveal = null
                                        false
                                    } else if (outcome == MainStartupPlaybackOutcome.RECOVERY) {
                                        val accepted = applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(target)) ||
                                            startupReveal?.target == target
                                        if (startupReveal?.target == target) startupReveal = null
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
                                            startupReveal = if (outcome == MainStartupPlaybackOutcome.PRESENTED) {
                                                MainStartupReveal(target, enteringProfileGeneration)
                                            } else null
                                        }
                                        completed
                                    }
                                },
                                onClose = close@{
                                    if (changingUser) return@close
                                    enteringLaunchTarget?.let {
                                        applianceLaunchRequests.cancel(ApplianceLaunchState.Entering(it))
                                    }
                                    startupReveal = null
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
                                        livePlayerReturn = backStack.lastOrNull()?.let {
                                            it to PlayerReturnFocus(playingId, originId)
                                        }
                                    }
                                },
                            )
                        }
                    }

                    entry<RecordingPlayerKey> { destination ->
                        val end = visibleRecordingEnd?.takeIf { it.route == destination }
                        if (end != null) {
                            RecordingEndRoute(
                                end, recordingEndState, endStartState, backStack,
                                tvheadendSession, playbackRuntime, playbackSelectionScope,
                                autoContinue = autoContinue, shown = contentAllowed,
                                suppressUntilUp = (activityKeyCycles ?: endKeyCycles)::consumeUntilUp,
                                close = { closeRecordingEnd(it) },
                            )
                        } else if (backStack.any { it === destination }) {
                            RecordingPlayerRouteContent(
                                viewingPolicy = viewingPolicy,
                                onShowGuide = { channelId, programme ->
                                    if (backStack.lastOrNull() == destination && (!simpleMode || viewingPolicy.guide)) {
                                        guideChannelRequest = PlayerReturnFocus(channelId, channelId,
                                            programme?.id, programme?.start?.epochSeconds)
                                        if (simpleMode) backStack.add(GuideKey) else navigateTopLevel(GuideKey)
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
                                    navigateTopLevel(SettingsKey(SettingsSection.CONNECTION))
                                }),
                                playNextPending = playNextStart?.first === destination,
                                onPlayNext = { press, onAccepted ->
                                    launchRecordingPlayNext(destination, press, onAccepted, playNextStartState,
                                        backStack, playbackRuntime, playbackSelectionScope) {
                                        backStack.none { it === destination } && shouldStopPlaybackWhileBrowsing(
                                            isPlayerRoute = backStack.lastOrNull().let {
                                                it is LivePlayerKey || it is RecordingPlayerKey
                                            },
                                            mode = warmPlaybackMode,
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
    val priorLiveChannelValue by rememberSaveable(startupRequestId, profileGeneration) {
        // Save the nullable value inside state so a saved null does not re-run initialization.
        mutableStateOf(activeChannelId?.value.takeIf { startupRequestId != null })
    }
    val priorLiveChannelId = priorLiveChannelValue?.let(::ChannelId)
    val returningToPlayback = mainStartupReturningToPlayback(
        priorLiveChannelId, enteringLaunchTarget ?: revealingTarget,
    )
    val startupChannelId = (enteringLaunchTarget ?: revealingTarget)?.channelId
    val startupChannel by remember(tvheadendSession, startupChannelId) {
        derivedStateOf(structuralEqualityPolicy()) { startupChannelId?.let { playbackObservation.channel(it) } }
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
            if (activityKeyCycles == null && endKeyCycles.keyEvent(MainStartupKeyMode.Inactive,
                    key.keyCode, key.action, key.repeatCount) ==
                at.bernhardberger.tvhplayer.ui.startup.MainStartupKeyDecision.CONSUME
            ) return@onPreviewKeyEvent true
            if (startupChooser && when (key.keyCode) {
                    android.view.KeyEvent.KEYCODE_DVR, android.view.KeyEvent.KEYCODE_GUIDE,
                    android.view.KeyEvent.KEYCODE_TV -> true
                    else -> false
                }) {
                if (initialPress) (activityKeyCycles ?: endKeyCycles).consumeUntilUp(key.keyCode)
                return@onPreviewKeyEvent true
            }
            if (visibleRecordingEnd != null) {
                if (key.keyCode != android.view.KeyEvent.KEYCODE_MEDIA_STOP) return@onPreviewKeyEvent false
                if (initialPress) {
                    (activityKeyCycles ?: endKeyCycles).consumeUntilUp(key.keyCode)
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
        startupConnected = playbackSession != null,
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
        onRevealed = { startupReveal = null },
        showWarmPlaybackScrim = shouldShowWarmPlaybackScrim(
            hasActivePlayback = playbackState !is AppPlaybackState.Idle,
            isPlayerRoute = isPlayer,
            mode = warmPlaybackMode,
        ),
        notices = { at.bernhardberger.tvhplayer.ui.notifications.AppShellNoticeHost() },
        persistentSurface = {
            if (shouldMountPersistentPlayerSurface(
                    hasActivePlayback = playbackState !is AppPlaybackState.Idle,
                    isPlayerRoute = isPlayer,
                )
            ) {
                val requestedFrameRate by playbackRuntime.frameRate.requested.collectAsStateWithLifecycle()
                PlayerVideoSurface(
                    player = playbackRuntime.player,
                    aspectRatio = targetAspect.mode,
                    videoVisible = videoPresentation.visible || visibleRecordingEnd != null,
                    debugVideoBackdropVisible = debugVideoBackdropVisible,
                    modifier = Modifier.fillMaxSize(),
                    // The startup screen and its reveal own an autoplay's first picture.
                    coverFadeMillis = rememberVideoCoverFadeMillis(
                        playerShown = isPlayer,
                        videoVisible = videoPresentation.visible,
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
                            if (startupChooserFinished ||
                                applianceLaunchRequests.startupChooserSelectedProfileId != null) {
                                return@launch
                            }
                            applianceLaunchRequests.startupChooserSelectedProfileId = active.id
                            startUser(active) {
                                !startupChooserFinished &&
                                    applianceLaunchRequests.startupChooserSelectedProfileId == active.id
                            }
                        }
                    },
                    atStartup = true,
                    contentPadding = TvFullScreenPadding,
                )
                return@navigation
            }
            MainNavigationShell(
                showRail = showRail,
                // Use the browse role, not the live destination: the outgoing shell still covers video.
                coverBrowse = shouldCoverWarmPlayback(isPlayerRoute = false, mode = warmPlaybackMode),
                // The startup screen and its reveal own the way into an autoplay.
                motionEnabled = !applianceLaunchActive && ValueAnimator.areAnimatorsEnabled(),
                rail = {
                    val railBackStack = rememberShellBackStack(backStack, playerShell = false, simpleMode = simpleMode)
                    // Hidden from the moment browse stops playback, not only once the stop completes.
                    val stopWhileBrowsing = shouldStopPlaybackWhileBrowsing(
                        isPlayerRoute = false, mode = warmPlaybackMode,
                    )
                    val railTarget = activeTarget
                    val railPlaybackState = playbackState
                    val nowPlaying by remember(
                        tvheadendSession, railTarget, railPlaybackState, warmRecordingId, stopWhileBrowsing,
                    ) {
                        derivedStateOf(structuralEqualityPolicy()) {
                            railNowPlaying(
                                railTarget, railPlaybackState, playbackObservation, warmRecordingId, stopWhileBrowsing,
                            )
                        }
                    }
                    PlayerEntryOverlays(playerEntry,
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
                        onShortcutHandlerChanged = { browseShortcutHandler.value = it },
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
                                playbackOrchestrator.browseNavigationSelected(
                                    activeChannelId = playingChannelId,
                                    activeRecordingId = playingRecordingId,
                                )
                                // The drawer opens the library; the Schedule screen is reached from its pill.
                                if (destination == AppDestination.RECORDINGS) {
                                    recordingsScreenState.open(at.bernhardberger.tvhplayer.core.DvrLibraryMode.ARCHIVE)
                                }
                                if (currentDestination == ProfileChooserKey) backStack.popNavigation()
                                navigateTopLevel(
                                    destination.toTopLevelKey(
                                        settingsSection = backStack.lastSettingsSection(),
                                    ),
                                )
                            }
                        },
                        nowPlaying = nowPlaying,
                        nowPlayingPaused = at.bernhardberger.tvhplayer.ui.components.drawerControlPaused(
                            nowPlaying?.target, activeTarget, livePause,
                            at.bernhardberger.tvhplayer.ui.components.rememberPlaybackIntent(playbackRuntime.player).value,
                        ) == true,
                        livePauseAvailable = livePause.availability == at.bernhardberger.tvhplayer.playback.LivePauseAvailability.READY ||
                            livePause.availability == at.bernhardberger.tvhplayer.playback.LivePauseAvailability.STARTING,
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
                                    target, playbackRuntime.activeTarget.value, browseStop?.isCompleted == false,
                                )) {
                                browseStop = playbackSelectionScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                    withContext(NonCancellable) { playbackRuntime.stop() }
                                }
                            }
                        },
                        // Read from the collected observation so a guide that arrives later reaches the slot.
                        programmeAt = { channelId, atSec ->
                            playbackObservation.eventAt(channelId, kotlin.time.Instant.fromEpochSeconds(atSec))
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
                                playerEntry, playerShown = { backStack.lastOrNull() is LivePlayerKey }) {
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
