package at.bernhardberger.tvhplayer.touch

import at.bernhardberger.tvhplayer.touch.ui.ConfirmDvrChange
import at.bernhardberger.tvhplayer.touch.ui.DvrControls
import androidx.compose.runtime.remember
import at.bernhardberger.tvhplayer.touch.ui.ArtworkFirstLoad
import at.bernhardberger.tvhplayer.touch.ui.LocalArtworkConnectedAt
import at.bernhardberger.tvhplayer.touch.ui.rememberArtworkConnectedAt
import at.bernhardberger.tvhplayer.touch.ui.traceArtworkMapping
import at.bernhardberger.tvhplayer.touch.ui.LocalArtworkModels
import at.bernhardberger.tvhplayer.touch.ui.ArtworkModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import at.bernhardberger.tvheadend.sdk.android.TvheadendDiscoveryState
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.touch.connect.ConnectViewModel
import at.bernhardberger.tvhplayer.touch.connect.FirstRunFlow
import at.bernhardberger.tvhplayer.touch.connect.connectionStatus
import at.bernhardberger.tvhplayer.touch.settings.SettingsCategory
import at.bernhardberger.tvhplayer.touch.settings.SettingsPageHost
import at.bernhardberger.tvhplayer.touch.settings.connectionHealthFor
import at.bernhardberger.tvhplayer.touch.ui.ConnectionHealth
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.SessionGenerationIdentity
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.core.HomePlaying
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.touch.channels.ChannelRowPrograms
import at.bernhardberger.tvhplayer.touch.channels.ChannelsPageHost
import at.bernhardberger.tvhplayer.touch.channels.ChannelsState
import at.bernhardberger.tvhplayer.touch.channels.ChannelsTextsFormat
import at.bernhardberger.tvhplayer.touch.channels.ChannelsTexts
import at.bernhardberger.tvhplayer.touch.channels.MappedChannelRow
import at.bernhardberger.tvhplayer.touch.channels.channelRowPrograms
import at.bernhardberger.tvhplayer.touch.channels.sameProgrammeAuthority
import at.bernhardberger.tvhplayer.touch.channels.channelsState
import at.bernhardberger.tvhplayer.touch.channels.channelsTextFormat
import at.bernhardberger.tvhplayer.touch.channels.rememberChannelsTexts
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import kotlin.time.Instant
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.guide.ChannelPageModel
import at.bernhardberger.tvhplayer.touch.guide.ProgramPageStack
import at.bernhardberger.tvhplayer.touch.ui.FrameNotices
import at.bernhardberger.tvhplayer.touch.ui.BottomWindowNotices
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.touch.ui.DestinationFrame
import at.bernhardberger.tvhplayer.touch.ui.LocalDestinationBackEnabled
import at.bernhardberger.tvhplayer.touch.guide.GuideDestination
import at.bernhardberger.tvhplayer.touch.home.HomeDestination
import at.bernhardberger.tvhplayer.touch.home.HomeShowAll
import at.bernhardberger.tvhplayer.touch.home.HomeViewModel
import at.bernhardberger.tvhplayer.touch.home.homeLanding
import at.bernhardberger.tvhplayer.touch.guide.GuideViewModel
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsDestination
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsRequest
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsView
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsViewModel
import at.bernhardberger.tvhplayer.touch.ui.LocalSelectDestination
import at.bernhardberger.tvhplayer.touch.ui.epgChangeCounts
import at.bernhardberger.tvhplayer.touch.ui.artworkMappingStart
import at.bernhardberger.tvhplayer.touch.ui.pageMove
import android.os.SystemClock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private enum class Page { Frame, Settings }

/**
 * The app's pages: first run while no connection is saved, else the frame with Settings over it.
 * First run stays until its save has finished, so the save is not cut short when the saved
 * connection appears.
 */
@Suppress("LongParameterList", "LongMethod") // The activity's owners and the two page entries are wired here.
@Composable
internal fun TouchApp(
    session: TvheadendSession,
    owner: AppProfileOwner,
    connection: AppConnectionViewModel,
    channels: ChannelsViewModel,
    recordings: RecordingsViewModel,
    guide: GuideViewModel,
    notices: NoticeCenter,
    home: HomeViewModel,
    playingId: String? = null,
    playingRecordingId: DvrEntryId? = null,
    onWatch: ((String) -> Unit)? = null,
    onPlayRecording: ((String, Boolean) -> Unit)? = null,
    lastWatchedId: ChannelId? = null,
    behindLiveId: String? = null,
    onChannelWatch: ((String, BrowseContextAction, String?) -> Unit)? = null,
    channelsDispatcher: CoroutineDispatcher = ChannelsMappingDispatcher,
    playerSettings: PlayerSettingsStore? = null,
    onClearCache: (suspend () -> Unit)? = null,
    discovery: () -> Flow<TvheadendDiscoveryState>,
) {
    val profile by owner.serverProfile.collectAsStateWithLifecycle()
    val presentation by connection.uiState.collectAsStateWithLifecycle()
    val connectedAt = rememberArtworkConnectedAt(session)
    val connect = viewModel { ConnectViewModel(session, owner) }
    val dvr = viewModel { DvrControls(session, notices) }
    val channelsCache = viewModel { ChannelsMappingCache(session) }
    // The open channel belongs to this visit, not to either of its navigation entries.
    val openChannel = channelsCache.pages.rootChannel
    val openChannelModel = openChannel?.let { visit ->
        key(visit) {
            val store = rememberViewModelStoreOwner()
            viewModel(viewModelStoreOwner = store) {
                ChannelPageModel(
                    session, Dispatchers.Default, channelsDispatcher, ChannelId(visit.channelId.toLong()), null,
                    retainScroll = true,
                )
            }
        }
    }
    LaunchedEffect(owner, channels, channelsCache) {
        // The saved scope and the live connection publish independently.
        val scopeProfile = channels.scope.map { it.profileId }.distinctUntilChanged()
        combine(owner.liveProfile, scopeProfile, ::Pair).collect { (profileId, scopeProfileId) ->
            if (channelsCache.pageProfileId != profileId || channelsCache.pageScopeId != scopeProfileId) {
                channelsCache.pages.clear()
                channelsCache.pageProfileId = profileId
                channelsCache.pageScopeId = scopeProfileId
            }
        }
    }
    SideEffect { connect.discovery = discovery }
    var backStack by rememberSaveable { mutableStateOf(listOf(Page.Frame)) }
    // Sign-in is an editor in Settings -> Servers, not a second page to animate to.
    var signIn by rememberSaveable { mutableStateOf(false) }
    var settingsCategory by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var directSection by rememberSaveable { mutableStateOf(false) }
    val closeSettings = {
        signIn = false
        settingsCategory = null
        directSection = false
        backStack = listOf(Page.Frame)
    }
    val openSettings: (SettingsCategory?, Boolean, Boolean) -> Unit = { category, openPassword, direct ->
        if (backStack.last() == Page.Frame) {
            settingsCategory = category
            signIn = openPassword
            directSection = direct
            backStack = backStack + Page.Settings
        }
    }
    // First run follows the settled profile: a removal's passing "no connection" does not open it,
    // and it stays until its own save and naming have finished.
    val firstRun = (profile == ServerProfileReadResult.Missing && !connect.removing) || connect.firstRunSettling
    LaunchedEffect(firstRun) {
        // Whatever was open belonged to the removed connection; nothing stays behind first run.
        if (firstRun) closeSettings() else connect.releaseFirstRun()
    }
    FrameNotices(notices, owner, session) {
        when {
            profile == null -> Surface(Modifier.fillMaxSize()) {}
            firstRun -> Box(Modifier.fillMaxSize()) {
                FirstRunFlow(connect.firstRun())
                BottomWindowNotices()
            }
            else -> {
                val forward = pageMove(forward = true)
                val backward = pageMove(forward = false)
                val health = connectionHealthFor(connectionStatus(profile, presentation))
                // NavDisplay can retain a scene across recompositions. Its entry must read current
                // inputs (notably the playing IDs), even when that scene's key has not changed.
                val frame by rememberUpdatedState<@Composable () -> Unit> {
                    CompositionLocalProvider(
                        LocalArtworkConnectedAt provides connectedAt,
                        LocalDestinationBackEnabled provides (backStack.last() == Page.Frame),
                    ) {
                        AppDestinations(
                            channelsCache, dvr, connection, channels, recordings, guide,
                            playingId, onWatch, onPlayRecording,
                            home = home,
                            openChannelModel = openChannelModel,
                            channelsDispatcher = channelsDispatcher,
                            playingRecordingId = playingRecordingId,
                            lastWatchedId = lastWatchedId,
                            behindLiveId = behindLiveId,
                            onChannelWatch = onChannelWatch,
                            onOpenSettings = { openSettings(null, false, false) },
                            onOpenConnections = { openSettings(SettingsCategory.Servers, false, true) },
                            onSignIn = { openSettings(SettingsCategory.Servers, true, true) },
                            connectionHealth = health,
                        )
                    }
                }
                NavDisplay(
                    backStack = backStack,
                    modifier = Modifier.fillMaxSize(),
                    onBack = closeSettings,
                    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                    transitionSpec = { forward },
                    popTransitionSpec = { backward },
                    predictivePopTransitionSpec = { backward },
                    entryProvider = { page ->
                        NavEntry(page) {
                            when (page) {
                                Page.Frame -> frame()
                                Page.Settings -> SettingsPageHost(
                                    session = session,
                                    owner = owner,
                                    connect = connect,
                                    connection = connection,
                                    channels = channels,
                                    notices = notices,
                                    playerSettings = playerSettings,
                                    onClearCache = onClearCache,
                                    initialCategory = settingsCategory,
                                    directSection = directSection,
                                    signIn = signIn,
                                    onBack = closeSettings,
                                    onSaved = { signIn = false },
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun AppFrame(
    connection: AppConnectionViewModel,
    channels: ChannelsViewModel,
    playingId: String?,
    onWatch: ((String) -> Unit)?,
    onOpenConnections: () -> Unit,
    onSignIn: () -> Unit,
    mappingDispatcher: CoroutineDispatcher,
    cache: ChannelsMappingCache,
    dvr: DvrControls,
    lastWatchedId: ChannelId?,
    behindLiveId: String?,
    onChannelWatch: ((String, BrowseContextAction, String?) -> Unit)?,
    openChannelModel: ChannelPageModel?,
) {
    val scope = channels.scope.collectAsStateWithLifecycle().value
    val observedSession = channels.observation.collectAsStateWithLifecycle()
    val generation by remember(observedSession) {
        derivedStateOf(structuralEqualityPolicy()) { observedSession.value.currentSession?.generationIdentity }
    }
    val format = channelsTextFormat()
    val texts = rememberChannelsTexts(format)
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, channels, connection, playingId, format, texts, cache, mappingDispatcher) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // The scope changes with the catalog or tag, not with every guide update.
            combine(channels.scope, connection.uiState, channels.observation) { scope, presentation, observation ->
                val key = ChannelsMappingKey(
                    scope, presentation.connection, presentation.degraded, format, playingId, cache.artwork,
                )
                key to observation
            }.collectLatest { (key, observation) ->
                // The catalog scope and the session can arrive on separate flow emissions.
                if (key.scope.observation?.currentSession?.generationIdentity !==
                    observation.currentSession?.generationIdentity
                ) return@collectLatest
                while (true) {
                    // A clock wake and a data update in the same UI turn need only the newest inputs.
                    yield()
                    val previous = cache.mapped
                    val now = Instant.fromEpochSeconds(System.currentTimeMillis() / MILLIS_PER_SECOND)
                    val reasons = key.mappingReasons(previous, observation, now.epochSeconds)
                    val result = if (reasons.isEmpty() && previous != null) previous else {
                        withContext(mappingDispatcher) { key.map(context, observation, previous, now, reasons, texts) }
                    }
                    // The source may already have changed before combine can cancel this pass.
                    if (!key.inputsAreCurrent(channels, connection, observation)) return@collectLatest
                    cache.mapped = result
                    delay((result.nextWakeSec * MILLIS_PER_SECOND - System.currentTimeMillis()).coerceAtLeast(1L))
                }
            }
        }
    }
    val state = cache.mapped?.takeIf { it.matchesDisplay(scope, generation, format) }?.state ?: ChannelsState.Loading
    ArtworkFirstLoad("Channels", if (state == ChannelsState.Loading) when {
        !scope.settingsLoaded -> "settings"
        scope.scope.visibleChannels.isEmpty() -> "channels"
        else -> "mapping"
    } else null)
    ChannelsPageHost(
        state, scope, cache.session, channels, cache.pages.takeIf { cache.pageScopeId == scope.profileId },
        dvr, mappingDispatcher,
        playingId, lastWatchedId, behindLiveId, onWatch, onChannelWatch,
        { connection.reconnectNow() }, onOpenConnections, onSignIn,
        openChannelModel,
    )
}

/** Keep the last rows across browse composition and configuration changes, not process death. */
private class ChannelsMappingCache(val session: TvheadendSession) : ViewModel() {
    val artwork = ArtworkModels(session)
    val pages = ProgramPageStack()
    var pageProfileId: ServerProfileId? = null
    var pageScopeId by mutableStateOf<ServerProfileId?>(null)
    var mapped by mutableStateOf<ChannelsMappingResult?>(null)
}

private data class ChannelsMappingKey(
    val scope: ChannelScopeState,
    val connection: ConnectionUiState,
    val degraded: Boolean,
    val format: ChannelsTextsFormat,
    val playingId: String?,
    val artwork: ArtworkModels?,
) {
    fun inputsAreCurrent(
        channels: ChannelsViewModel,
        connectionViewModel: AppConnectionViewModel,
        observation: SessionObservation,
    ): Boolean {
        if (scope !== channels.scope.value || observation !== channels.observation.value) return false
        val current = connectionViewModel.uiState.value
        return connection == current.connection && degraded == current.degraded
    }
}

private class ChannelsMappingResult(
    val key: ChannelsMappingKey,
    val observation: SessionObservation,
    val programs: List<ChannelRowPrograms>,
    val state: ChannelsState,
    val rows: Map<ChannelId, MappedChannelRow>,
    val atSec: Long,
    val nextBoundarySec: Long,
) {
    val nextWakeSec: Long get() = minOf(nextBoundarySec, nextChannelMinute(atSec))

    fun matchesDisplay(
        scope: ChannelScopeState,
        generation: SessionGenerationIdentity?,
        format: ChannelsTextsFormat,
    ): Boolean {
        val sameScope = key.scope.profileId == scope.profileId && key.scope.scope.activeTagId == scope.scope.activeTagId
        return sameScope && observation.currentSession?.generationIdentity === generation && key.format == format
    }
}

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private val ChannelsMappingDispatcher = Dispatchers.Default.limitedParallelism(1)

private fun nextChannelMinute(second: Long): Long =
    second + (SECONDS_PER_MINUTE - Math.floorMod(second, SECONDS_PER_MINUTE))

private suspend fun ChannelsMappingKey.map(
    context: android.content.Context,
    observation: SessionObservation,
    previous: ChannelsMappingResult?,
    now: Instant,
    reasons: List<String>,
    texts: ChannelsTexts,
): ChannelsMappingResult {
    val job = kotlin.coroutines.coroutineContext
    job.ensureActive()
    val nowSec = now.epochSeconds
    val started = context.artworkMappingStart()
    val programs = scope.scope.visibleChannels.map {
        job.ensureActive()
        observation.channelRowPrograms(it.id, now, includeDetails = false)
    }
    val boundary = programs.minOfOrNull { it.nextBoundary(now) } ?: Long.MAX_VALUE
    val projectionMs = started?.let { SystemClock.elapsedRealtime() - it }
    val sameRows = previous != null && reasons.all { it == "epg" } && previous.programs == programs &&
        observation.currentSession != null &&
        observation.channelCatalogForDisplay === previous.observation.channelCatalogForDisplay
    val rows = mutableMapOf<ChannelId, MappedChannelRow>()
    val state = if (sameRows) previous.state else {
        val previousRows = previous?.takeIf {
            it.key.scope.profileId == scope.profileId && it.observation.currentSession === observation.currentSession &&
                it.key.format == format && it.key.artwork === artwork && nowSec >= it.atSec
        }?.rows.orEmpty()
        val counts = if ("epg" in reasons) context.epgChangeCounts(previous?.observation, observation) else ""
        traceArtworkMapping(context, "Channels", reasons.joinToString("+") + counts, projectionMs) {
            val mapped = channelsState(
                scope, connection, degraded, observation, now, texts, playingId, artwork, programs, job::ensureActive,
                previousRows = previousRows, mappedRows = rows,
                includeDetails = false,
            )
            job.ensureActive()
            mapped
        }
    }
    return ChannelsMappingResult(this, observation, programs, state, if (sameRows) previous.rows else rows,
        nowSec, boundary)
}

private fun ChannelsMappingKey.mappingReasons(
    previous: ChannelsMappingResult?,
    observation: SessionObservation,
    nowSec: Long,
): List<String> {
    if (previous == null) return listOf("initial")
    return buildList {
        if (this@mappingReasons != previous.key ||
            observation.channelCatalogForDisplay !== previous.observation.channelCatalogForDisplay
        ) add("input")
        if (nowSec >= previous.nextBoundarySec) add("boundary")
        if (nowSec >= nextChannelMinute(previous.atSec) || nowSec < previous.atSec) add("minute")
        if (observation.epgSnapshotForDisplay?.events !== previous.observation.epgSnapshotForDisplay?.events) add("epg")
        if (observation.dvrSnapshotForDisplay !== previous.observation.dvrSnapshotForDisplay ||
            !observation.sameProgrammeAuthority(previous.observation)
        ) add("dvr")
    }
}

/** Only the selected destination and its header change inside the shared browse frame. */
@Suppress("LongParameterList") // One view model per destination.
@Composable
private fun AppDestinations(
    channelsCache: ChannelsMappingCache,
    dvr: DvrControls,
    connection: AppConnectionViewModel,
    channels: ChannelsViewModel,
    recordings: RecordingsViewModel,
    guide: GuideViewModel,
    playingId: String?,
    onWatch: ((String) -> Unit)?,
    onPlayRecording: ((String, Boolean) -> Unit)?,
    home: HomeViewModel,
    openChannelModel: ChannelPageModel?,
    channelsDispatcher: CoroutineDispatcher,
    playingRecordingId: DvrEntryId?,
    lastWatchedId: ChannelId?,
    behindLiveId: String?,
    onChannelWatch: ((String, BrowseContextAction, String?) -> Unit)?,
    onOpenSettings: () -> Unit,
    onOpenConnections: () -> Unit,
    onSignIn: () -> Unit,
    connectionHealth: ConnectionHealth,
) {
    ConfirmDvrChange(dvr)
    val homeModel by home.state.collectAsStateWithLifecycle()
    val playing = playingRecordingId?.let(HomePlaying::Recording)
        ?: playingId?.toLongOrNull()?.let { HomePlaying.LiveChannel(ChannelId(it)) }
    SideEffect { home.setPlaying(playing) }
    // Decided once per launch from Home's first local model, and kept across restores.
    var start by rememberSaveable { mutableStateOf<Destination?>(null) }
    val landing = start ?: homeModel?.let(::homeLanding) ?: return
    if (start == null) SideEffect { start = landing }
    var pendingRecording by remember { mutableStateOf<RecordingsRequest?>(null) }
    CompositionLocalProvider(LocalArtworkModels provides channelsCache.artwork) {
        DestinationFrame(
            initialDestination = landing,
            onOpenSettings = onOpenSettings,
            connectionHealth = connectionHealth,
        ) { destination ->
            when (destination) {
                Destination.Home -> {
                    val select = LocalSelectDestination.current
                    val onOpenRecording: (HomeShowAll, String?) -> Unit = remember(select) {
                        { view, entryId ->
                            val recordingsView = when (view) {
                                HomeShowAll.Scheduled -> RecordingsView.Scheduled
                                HomeShowAll.Recordings -> RecordingsView.Library
                            }
                            val entry = entryId?.toLongOrNull()?.let(::DvrEntryId)
                            pendingRecording = RecordingsRequest(recordingsView, entry)
                            select?.invoke(Destination.Recordings)
                        }
                    }
                    HomeDestination(
                        homeModel, connection, onWatch, onPlayRecording, onOpenSettings, onOpenConnections, onSignIn,
                        onOpenRecording = onOpenRecording,
                    )
                }
                Destination.Recordings ->
                    RecordingsDestination(
                        recordings, connection, AppDestinationList, dvr, onOpenConnections, onSignIn, onPlayRecording,
                        playingRecordingId, request = pendingRecording, onRequestHandled = { pendingRecording = null },
                    )
                Destination.Guide ->
                    GuideDestination(
                        guide, channels, connection, AppDestinationList, playingId, onWatch, dvr,
                        onOpenConnections, onSignIn,
                        behindLiveId, onChannelWatch,
                    )
                Destination.Channels ->
                    AppFrame(
                        connection, channels, playingId, onWatch, onOpenConnections, onSignIn,
                        channelsDispatcher, channelsCache, dvr, lastWatchedId, behindLiveId, onChannelWatch,
                        openChannelModel,
                    )
            }
        }
    }
}

private val AppDestinationList = Destination.entries
