@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.profiling

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.exoplayer.ExoPlayer
import at.bernhardberger.tvheadend.sdk.android.TvheadendServerProfileStore
import at.bernhardberger.tvheadend.sdk.core.ServerProfileWriteResult
import at.bernhardberger.tvheadend.sdk.core.EpgCoverageAcquisitionResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvheadend.sdk.media3.TvheadendLiveStartBuffer
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendLoadControl
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendRenderersFactory
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.di.SdkRuntimeOwner
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore
import at.bernhardberger.tvhplayer.settings.ChannelsLayout
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.GuidePositionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.AppDestination
import at.bernhardberger.tvhplayer.ui.BrowsingScopeContent
import at.bernhardberger.tvhplayer.ui.ChannelsKey
import at.bernhardberger.tvhplayer.ui.HomeKey
import at.bernhardberger.tvhplayer.ui.screens.home.HomeScreen
import at.bernhardberger.tvhplayer.ui.GuideKey
import at.bernhardberger.tvhplayer.ui.RecordingsKey
import at.bernhardberger.tvhplayer.ui.SIDEBAR_SCENE_DESTINATION
import at.bernhardberger.tvhplayer.ui.appDestinationContentTransform
import at.bernhardberger.tvhplayer.ui.destination
import at.bernhardberger.tvhplayer.ui.navigateTopLevel
import at.bernhardberger.tvhplayer.ui.rememberAppNavBackStack
import at.bernhardberger.tvhplayer.ui.rememberSidebarGuideSceneStrategy
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.ui.screens.ChannelsScreen
import at.bernhardberger.tvhplayer.ui.screens.EpgGridScreen
import at.bernhardberger.tvhplayer.ui.screens.RecordingsScreen
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import org.koin.compose.KoinIsolatedContext
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/** Isolated SDK-domain fixtures feeding the unchanged production screens and state owners. */
@OptIn(DelicateCoilApi::class, ExperimentalTvheadendApi::class)
class JourneyProfileActivity : AppCompatActivity() {
    private var runtimeOwner: SdkRuntimeOwner? = null
    private var images: ImageLoader? = null
    internal var guideCompositionEntries = 0
        private set
    internal val guidePosition = GuidePositionStore()
    internal var channelCompositionEntries = 0
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dataset = intent.getStringExtra("dataset") ?: "normal"
        val journey = intent.getStringExtra("journey") ?: "home"
        require(dataset in setOf("normal", "stress"))
        require(journey in setOf("home", "channels", "guide"))
        val epoch = intent.getLongExtra(
            "datasetEpochSeconds", Clock.System.now().epochSeconds / 1800 * 1800 - 3600,
        )
        lifecycleScope.launch {
            val observation = withContext(Dispatchers.Default) {
                profileObservation(dataset == "stress", epoch)
            }
            val session = FakeTvheadendSession(observation)
            session.epgRepository.scriptCoverage(
                EpgCoverageAcquisitionResult.CoveredWithData(observation),
            )
            val settings = PlayerSettingsStore(this@JourneyProfileActivity)
            val tags = ChannelTagSettingsStore(this@JourneyProfileActivity)
            tags.save(at.bernhardberger.tvhplayer.settings.ChannelTagPreferences(
                userConnection = tags.settings.first().userConnection,
            ))
            val profileStore = TvheadendServerProfileStore(this@JourneyProfileActivity)
            // Only the isolated .profile UID sees this anonymous fixture identity.
            check(profileStore.addAnonymous("offline.invalid", 9982, activate = true)
                is ServerProfileWriteResult.Applied)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val profiles = AppProfileOwner(
                session, profileStore, settings, Dispatchers.IO,
            )
            val notices = at.bernhardberger.tvhplayer.notices.NoticeCenter(android.os.SystemClock::elapsedRealtime) {
                at.bernhardberger.tvhplayer.notices.NoticeContext(
                    profiles.configurationGeneration.value,
                    session.observation.value.currentSession?.generationIdentity,
                )
            }
            val audioOutput = at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider(this@JourneyProfileActivity)
            val loadControl = createTvheadendLoadControl(TvheadendLiveStartBuffer(500.milliseconds))
            val player = loadControl.configure(ExoPlayer.Builder(this@JourneyProfileActivity))
                .setRenderersFactory(createTvheadendRenderersFactory(this@JourneyProfileActivity, audioOutput))
                .build()
            val coordinator = createTvheadendPlaybackCoordinator(player, loadControl)
            val runtime = AppPlaybackRuntime(player, session, coordinator, settings, profiles, scope, audioOutput,
                at.bernhardberger.tvhplayer.playback.PlaybackAudioFocus.None,
                at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy.fromPlayerSettings(trace = ProfilePlaybackTrace),
                noticeCenter = notices)
            runtimeOwner = SdkRuntimeOwner.create(session, runtime, profiles, coordinator, player, scope)
            withTimeout(5_000) { profiles.serverProfile.filterNotNull().first() }
            session.publish(observation)
            val catalog = ViewModelProvider.create(
                this@JourneyProfileActivity,
                viewModelFactory { initializer { ChannelsViewModel(session, tags, profiles.liveProfile) } },
            )[ChannelsViewModel::class]
            val selection = ChannelSelectionStore()
            val lastPlayed = LastPlayedChannelStore(this@JourneyProfileActivity)
            // The fixture shows no server artwork: its own plain loader replaces the app's for this activity.
            SingletonImageLoader.setUnsafe(ImageLoader(this@JourneyProfileActivity).also { images = it })
            val dependencies = koinApplication {
                modules(module {
                    single<TvheadendSession> { session }
                    single { notices }
                    single { UiSettingsStore(this@JourneyProfileActivity) }
                })
            }
            setContent {
                KoinIsolatedContext(dependencies) {
                    val backStack = rememberAppNavBackStack(when (journey) {
                        "guide" -> GuideKey
                        "channels" -> ChannelsKey
                        else -> HomeKey
                    })
                    val route = backStack.last()
                    val browseBack = remember { mutableStateOf<() -> Unit>({ finish() }) }
                    BackHandler { browseBack.value() }
                    TVHeadendPlayerTheme {
                        SideRail(
                            rootRoute = AppDestination.HOME,
                            currentRoute = route.destination,
                            availableDestinations = setOf(
                                AppDestination.HOME, AppDestination.CHANNELS, AppDestination.GUIDE, AppDestination.RECORDINGS,
                            ),
                            onRootBack = { finish() },
                            onBackHandlerChanged = { browseBack.value = it },
                            onNavigate = {
                                backStack.navigateTopLevel(when (it) {
                                    AppDestination.HOME -> HomeKey
                                    AppDestination.GUIDE -> GuideKey
                                    AppDestination.RECORDINGS -> RecordingsKey
                                    else -> ChannelsKey
                                })
                            },
                        ) { padding, drawerActive ->
                            NavDisplay(
                                backStack = backStack,
                                onBack = { browseBack.value() },
                                entryDecorators = listOf(
                                    rememberSaveableStateHolderNavEntryDecorator(),
                                    rememberViewModelStoreNavEntryDecorator(),
                                ),
                                sceneStrategies = listOf(rememberSidebarGuideSceneStrategy(drawerActive, route)),
                                transitionSpec = { appDestinationContentTransform() },
                                popTransitionSpec = { appDestinationContentTransform() },
                                entryProvider = entryProvider {
                                    entry<HomeKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.HOME)) {
                                        BrowsingScopeContent(catalog, !drawerActive && route == HomeKey) {
                                            HomeScreen(
                                                contentPadding = padding,
                                                initialFocusEnabled = !drawerActive && route == HomeKey,
                                                channelsVm = catalog,
                                                playingChannelId = null,
                                                playingRecordingId = null,
                                                onPlay = { _, _ -> }, onPlayRecording = { _, _ -> },
                                                onReturnToRecording = { _, _ -> false }, onShowGuide = { _, _ -> },
                                                onGenre = { backStack.navigateTopLevel(GuideKey) },
                                                onRecordings = { _, _ -> backStack.navigateTopLevel(RecordingsKey) },
                                                lastPlayedStore = lastPlayed,
                                                profileOwner = profiles,
                                                lastUpdateTime = 0L, // The fixture has no app update to announce.
                                            )
                                        }
                                    }
                                    entry<GuideKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.GUIDE)) {
                                        DisposableEffect(Unit) {
                                            guideCompositionEntries++
                                            onDispose { }
                                        }
                                        BrowsingScopeContent(catalog, !drawerActive && route == GuideKey) { EpgGridScreen(
                                            contentPadding = padding, initialFocusEnabled = !drawerActive && route == GuideKey,
                                            channelViewModel = catalog, selection = selection, session = session,
                                            playerSession = runtime, lastPlayedStore = lastPlayed,
                                            guidePositionStore = guidePosition,
                                            onPlay = { _, _ -> },
                                        ) }
                                    }
                                     entry<RecordingsKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.RECORDINGS)) {
                                         RecordingsScreen(
                                             contentPadding = padding,
                                             initialFocusEnabled = !drawerActive && route == RecordingsKey,
                                             backEnabled = !drawerActive && route == RecordingsKey,
                                             session = session,
                                         )
                                    }
                                    entry<ChannelsKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.CHANNELS)) {
                                        DisposableEffect(Unit) {
                                            channelCompositionEntries++
                                            onDispose { }
                                        }
                                        BrowsingScopeContent(catalog, !drawerActive && route == ChannelsKey) { ChannelsScreen(
                                            contentPadding = padding, initialFocusEnabled = !drawerActive && route == ChannelsKey,
                                            channelViewModel = catalog, selection = selection,
                                            playingChannelId = null, connectionUiState = ConnectionUiState.Ready,
                                            onRetryConnection = {}, onOpenConnectionSettings = {}, onPlay = { _, _ -> },
                                            view = ChannelsView(ChannelsLayout.LIST),
                                        ) }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = profileTrace(
        if (event.action == KeyEvent.ACTION_DOWN) "P44:input:down" else "P44:input:other",
    ) {
        super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        // The fixture runtime is activity-owned, including on configuration recreation.
        // Do not retain a catalog that still observes the previous session.
        viewModelStore.clear()
        super.onDestroy()
        runtimeOwner?.requestClose()
        images?.shutdown()
        if (SingletonImageLoader.get(this) === images) SingletonImageLoader.reset()
    }
}
