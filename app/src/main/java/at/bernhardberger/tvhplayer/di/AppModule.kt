@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.di

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import at.bernhardberger.tvheadend.sdk.android.TvheadendElapsedTimeSource
import at.bernhardberger.tvheadend.sdk.android.TvheadendServerProfileStore
import at.bernhardberger.tvheadend.sdk.core.createTvheadendSession
import at.bernhardberger.tvheadend.sdk.media3.TvheadendAudioOutputProvider
import at.bernhardberger.tvheadend.sdk.media3.TvheadendLiveStartBuffer
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendLoadControl
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendPlaybackCoordinator
import at.bernhardberger.tvheadend.sdk.media3.createTvheadendRenderersFactory
import at.bernhardberger.tvhplayer.BuildConfig
import at.bernhardberger.tvhplayer.core.GUIDE_EPG_COVERAGE_POLICY
import at.bernhardberger.tvhplayer.core.appMetadataCachePolicy
import at.bernhardberger.tvhplayer.images.ChannelAccents
import at.bernhardberger.tvhplayer.images.buildImageLoader
import at.bernhardberger.tvhplayer.images.RemoteLogoCache
import at.bernhardberger.tvhplayer.images.DetailsArtColors
import at.bernhardberger.tvhplayer.images.RemoteLogoUserAgent
import at.bernhardberger.tvhplayer.ui.player.PlayerMotion
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AndroidPlaybackAudioFocus
import at.bernhardberger.tvhplayer.playback.AndroidPlaybackAudioOutputs
import at.bernhardberger.tvhplayer.playback.PlaybackRuntimePolicy
import at.bernhardberger.tvhplayer.playback.StartupBufferController
import at.bernhardberger.tvhplayer.playback.startupBufferIdentity
import at.bernhardberger.tvhplayer.profiling.ProfilePlaybackTrace
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ChannelTagSettingsStore
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import kotlinx.coroutines.flow.first
import at.bernhardberger.tvhplayer.stores.ChannelAccentStore
import at.bernhardberger.tvhplayer.stores.ChannelSelectionStore
import at.bernhardberger.tvhplayer.stores.GuidePositionStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.MainStartupViewModel
import at.bernhardberger.tvhplayer.viewmodels.SettingsPlayerViewModel
import at.bernhardberger.tvhplayer.viewmodels.SettingsStorageViewModel
import at.bernhardberger.tvhplayer.viewmodels.VideoPlayerViewModel
import coil3.ImageLoader
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.dsl.onClose

val appModule = module {
    single { PlayerStatsStore() }
    single<CoroutineDispatcher>(qualifier = named("io")) { Dispatchers.IO }
    single { PlayerSettingsStore(androidContext()) { !UiSettingsStore.simpleMode(it) } }
    single { ChannelTagSettingsStore(androidContext()) }
    single { UiSettingsStore(androidContext()) }
    single {
        at.bernhardberger.tvhplayer.notices.NoticeCenter(android.os.SystemClock::elapsedRealtime) {
            at.bernhardberger.tvhplayer.notices.NoticeContext(
                get<AppProfileOwner>().configurationGeneration.value,
                get<SdkRuntimeOwner>().session.observation.value.currentSession?.generationIdentity,
            )
        }
    }

    single(createdAtStart = true) {
        at.bernhardberger.tvhplayer.notices.DvrChangeNoticeSource(get<SdkRuntimeOwner>().session.dvrRepository, get())
            .also { source -> get<CoroutineScope>(qualifier = named("application")).launch { source.run() } }
    }

    single(createdAtStart = true) {
        at.bernhardberger.tvhplayer.notices.ConnectionNoticeSource(
            get<SdkRuntimeOwner>().session.observation, get<AppProfileOwner>().configurationGeneration, get(),
            get<AppProfileOwner>().switchInProgress,
        ).also { source ->
            get<CoroutineScope>(qualifier = named("application")).launch { source.run() }
        }
    }

    single(qualifier = named("application")) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    // The eager ConnectionNoticeSource resolves this graph from Application.onCreate on main.
    single {
        val applicationScope = get<CoroutineScope>(qualifier = named("application"))
        val cacheRoot = androidContext().cacheDir
        val session = createTvheadendSession(
            GUIDE_EPG_COVERAGE_POLICY,
            appMetadataCachePolicy(cacheRoot),
            elapsedTimeSource = TvheadendElapsedTimeSource,
        )
        val playerSettings = get<PlayerSettingsStore>()
        val uiSettings = get<UiSettingsStore>()
        val profileOwner = AppProfileOwner(
            session = session,
            profileStore = TvheadendServerProfileStore(androidContext()),
            playerSettings = playerSettings,
            ioDispatcher = get(qualifier = named("io")),
            noticeCenter = { get() },
            defaultUserName = { androidContext().getString(at.bernhardberger.tvhplayer.presentation.R.string.default_user_profile_name) },
        )
        val audioOutput = TvheadendAudioOutputProvider(androidContext())
        val liveStartBuffer = TvheadendLiveStartBuffer(500.milliseconds)
        val loadControl = createTvheadendLoadControl(liveStartBuffer)
        val player = loadControl.configure(ExoPlayer.Builder(androidContext()))
            .setRenderersFactory(createTvheadendRenderersFactory(androidContext(), audioOutput))
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            .setHandleAudioBecomingNoisy(false)
            .build()
        val startupBuffer = StartupBufferController(
            liveStartBuffer = liveStartBuffer,
            settings = playerSettings,
            serverIdentity = profileOwner.startupBufferIdentity(),
            scope = applicationScope,
        ).also { it.attach(player) }
        lateinit var playbackRuntime: AppPlaybackRuntime
        val coordinator = createTvheadendPlaybackCoordinator(
            player = player,
            loadControl = loadControl,
            onRecoveryRequired = { reason -> playbackRuntime.onRecoveryRequired(reason) },
        )
        playbackRuntime = AppPlaybackRuntime(
            player = player,
            session = session,
            coordinator = coordinator,
            settings = playerSettings,
            profileOwner = profileOwner,
            scope = applicationScope,
            audioOutput = audioOutput,
            audioFocus = AndroidPlaybackAudioFocus(androidContext(), player.applicationLooper),
            audioOutputs = AndroidPlaybackAudioOutputs(androidContext()),
            policy = PlaybackRuntimePolicy.fromPlayerSettings(
                trace = ProfilePlaybackTrace,
                seekDiagnostics = BuildConfig.DEBUG,
            ),
            startupBuffer = startupBuffer,
            noticeCenter = get(),
            simpleMode = { uiSettings.settings.first().simpleMode },
        )
        // Application scope outlives a stopped/destroyed activity while a tuner is kept.
        val context = androidContext()
        applicationScope.launch {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                    if (intent?.action == android.content.Intent.ACTION_SCREEN_OFF) playbackRuntime.onDeviceStandby()
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(context, receiver,
                android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            try { awaitCancellation() } finally { context.unregisterReceiver(receiver) }
        }
        SdkRuntimeOwner.create(
            session = session,
            playbackRuntime = playbackRuntime,
            appProfileOwner = profileOwner,
            coordinator = coordinator,
            player = player,
            applicationScope = applicationScope,
        )
    } onClose { owner -> owner?.requestClose() }

    single { get<SdkRuntimeOwner>().session }
    single { get<SdkRuntimeOwner>().appProfileOwner }
    single { get<SdkRuntimeOwner>().session.epgRepository }
    single { get<SdkRuntimeOwner>().playbackRuntime }

    single { ChannelSelectionStore() }
    single { LastPlayedChannelStore(androidContext()) }
    single { GuidePositionStore() }

    single { RemoteLogoCache(androidContext(), onClear = DetailsArtColors::clear) }
    single<ImageLoader> {
        buildImageLoader(androidContext(), get<SdkRuntimeOwner>().session, get(),
            userAgent = RemoteLogoUserAgent, crossfadeMillis = PlayerMotion.MediumMs)
    }

    single { ChannelAccentStore(androidContext()) }
    single {
        val session = get<SdkRuntimeOwner>().session
        val context = androidContext()
        ChannelAccents(get(), session.artwork::cacheKey).also { accents ->
            get<CoroutineScope>(qualifier = named("application")).launch(Dispatchers.Default) {
                accents.fillIn(session.observation, context)
            }
        }
    }

    viewModel {
        AppConnectionViewModel(
            session = get(),
            profileOwner = get(),
            connectionNotices = get(),
        )
    }
    viewModel {
        MainStartupViewModel(
            profileOwner = get(),
            uiSettingsStore = get(),
            savedStateHandle = get(),
            noteViewingIntent = get<AppPlaybackRuntime>()::notePlaybackIntent,
        )
    }
    viewModel { VideoPlayerViewModel(playbackRuntime = get(), session = get()) }
    viewModel {
        ChannelsViewModel(session = get(), tagSettings = get(), liveProfile = get<AppProfileOwner>().liveProfile)
    }
    viewModel { SettingsStorageViewModel(get<SdkRuntimeOwner>().session.cache, get(), get(),
        clearRemoteLogos = { get<RemoteLogoCache>().clear() }) }
    viewModel {
        SettingsPlayerViewModel(
            settingsStore = get(),
            playbackRuntime = get(),
            session = get(),
            profileOwner = get(),
            uiSettingsStore = get(),
        )
    }
}
