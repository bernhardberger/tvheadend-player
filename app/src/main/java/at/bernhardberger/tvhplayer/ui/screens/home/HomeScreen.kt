package at.bernhardberger.tvhplayer.ui.screens.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import at.bernhardberger.tvhplayer.ui.screens.DvrMutationActions
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.ui.screens.recordChannelProgramme
import at.bernhardberger.tvhplayer.ui.components.TabOwner
import at.bernhardberger.tvhplayer.ui.components.LocalTabOwner
import at.bernhardberger.tvhplayer.ui.components.AppErrorAlert
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseNavigationFocus
import at.bernhardberger.tvhplayer.ui.components.LocalBrowseContentLayering
import at.bernhardberger.tvhplayer.ui.components.LocalBrowsePreparationContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvhplayer.core.*
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.ui.common.rememberCurrentEpochSeconds
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.screens.ChannelContextMenu
import at.bernhardberger.tvhplayer.ui.screens.DvrMutationAction
import at.bernhardberger.tvhplayer.ui.rememberCloseBehindPlayer
import at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import org.koin.compose.koinInject
import kotlin.time.Instant
import at.bernhardberger.tvhplayer.settings.UiSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.ui.screens.ChannelsGroup
import at.bernhardberger.tvhplayer.ui.screens.channelsGroups
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Home's landing page. The page itself, including the scroll-away header, lives in
 * [HomeContent]. All rows use the same retained metadata and selected scope as Channels and Guide.
 */
@Composable
@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
internal fun HomeScreen(
    lastUpdateTime: Long?,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    channelsVm: ChannelsViewModel,
    playingChannelId: ChannelId?,
    playingRecordingId: DvrEntryId?,
    onPlay: (ChannelId, String) -> Unit,
    onPlayRecording: (RecordingPlaybackSelection, RecordingPlaybackStart) -> Unit,
    onReturnToRecording: (DvrEntryId, () -> Unit) -> Boolean,
    onShowGuide: (ChannelId, EpgEvent?) -> Unit,
    onGenre: (ProgrammeCategory) -> Unit,
    onRecordings: (DvrLibraryMode, DvrEntryId?) -> Unit,
    modifier: Modifier = Modifier,
    connectionUiState: ConnectionUiState = ConnectionUiState.Ready,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetry: () -> Unit = {},
    onOpenConnectionSettings: () -> Unit = {},
    onBrowseChannels: () -> Unit = {},
    focusMemory: MutableState<HomeFocusKey?> = remember { mutableStateOf(null) },
    lastPlayedStore: LastPlayedChannelStore = koinInject(),
    profileOwner: AppProfileOwner = koinInject(),
    onContentDrawn: () -> Unit = {},
) {
    val scope = channelsVm.scope.collectAsStateWithLifecycle().value
    val observation = channelsVm.observation.collectAsStateWithLifecycle().value
    val profile = profileOwner.liveProfile.collectAsStateWithLifecycle().value
    val configuration = profileOwner.configurationGeneration.collectAsStateWithLifecycle().value
    val switching = profileOwner.switchInProgress.collectAsStateWithLifecycle().value
    val settingsStore: UiSettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsStateWithLifecycle<UiSettings?>(null)
    val saveScope = rememberCoroutineScope()
    val recordSession: TvheadendSession = koinInject()
    val recordNotices: NoticeCenter = koinInject()
    val recordMutations = remember(recordSession) { DvrMutationActions(recordSession.dvrRepository) }
    val recordInFlight = remember { mutableStateOf<DvrMutationAction?>(null) }
    var hintNow by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        hintNow = System.currentTimeMillis()
        onPauseOrDispose { }
    }
    fun profileIsCurrent() = !switching && !profileOwner.switchInProgress.value &&
        profileOwner.liveProfile.value == profile && profileOwner.configurationGeneration.value == configuration
    val (recents, recentRecordings) = key(profile, configuration, switching) {
        lastPlayedStore.recentChannelIds.collectAsStateWithLifecycle(emptyList()).value to
            lastPlayedStore.recentRecordingIds.collectAsStateWithLifecycle(emptyList()).value
    }
    val nowSec = rememberCurrentEpochSeconds()()
    val playing = playingRecordingId?.let(HomePlaying::Recording)
        ?: playingChannelId?.let(HomePlaying::LiveChannel)
    val loadedSettings = settings ?: return
    val preparationContext = LocalBrowsePreparationContext.current
    var prepared by remember(profile, configuration, switching) {
        mutableStateOf<PreparedHome?>(null, referentialEqualityPolicy())
    }
    val hidden = loadedSettings.hiddenHomeSections
    val wakeScope = rememberUpdatedState(scope)
    val wakeObservation = rememberUpdatedState(observation)
    val displayOptions = rememberUpdatedState(
        HomePreparationOptions(recents, recentRecordings, playing, hidden, nowSec),
    )
    LaunchedEffect(channelsVm, profileOwner, profile, configuration, switching, preparationContext) {
        var cached = prepared
        snapshotFlow { Triple(wakeScope.value, wakeObservation.value, displayOptions.value) }.conflate().collect {
            while (profileIsCurrent()) {
                // Collected state can conflate A → B → A′ even when the authoritative instance changed.
                val currentScope = channelsVm.scope.value
                val currentObservation = channelsVm.observation.value
                if (currentScope.profileId != profile || !currentScope.isAlignedWith(currentObservation)) {
                    // Existing collectors may have missed the intermediate change. A fresh
                    // subscription starts from the authoritative pair, not the Compose wakeup.
                    combine(channelsVm.scope, channelsVm.observation) { latestScope, latestObservation ->
                        latestScope.profileId == profile && latestScope.isAlignedWith(latestObservation)
                    }.first { it }
                    continue
                }
                val options = displayOptions.value
                val result = withContext(preparationContext) {
                    prepareHome(cached, currentScope, currentObservation, options)
                }
                cached = result
                val sourcesCurrent =
                    channelsVm.scope.value === currentScope && channelsVm.observation.value === currentObservation
                if (profileIsCurrent() && sourcesCurrent && displayOptions.value == options) {
                    prepared = result
                    return@collect
                }
                // Retry even without a new Compose emission. Reuse completed guide/DVR slices.
            }
        }
    }
    // Pending work isn't an empty Home. Keep paired rows and artwork only for
    // the same profile/configuration, including while a reconnect settles.
    val frame = prepared?.takeIf { profileIsCurrent() && scope.settingsLoaded } ?: return
    val owner = remember(frame.scope.scope, frame.observation.currentSession, profile, configuration) {
        val frameScope = frame.scope.scope
        val frameSession = frame.observation.currentSession
        TabOwner {
            val latestScope = channelsVm.scope.value
            profileIsCurrent() && latestScope.profileId == profile && latestScope.scope == frameScope &&
                latestScope.observation?.currentSession === frameSession &&
                channelsVm.observation.value.currentSession === frameSession
        }
    }
    DisposableEffect(owner) { onDispose { owner.release() } }
    fun current(channelId: ChannelId? = null) = owner.isCurrent &&
        (channelId == null || channelsVm.scope.value.scope.visibleChannels.any { it.id == channelId })
    var laidOut by remember { mutableStateOf(false) }
    val latestOnContentDrawn by rememberUpdatedState(onContentDrawn)
    LaunchedEffect(laidOut) {
        if (laidOut) {
            // Layout runs in the frame being drawn. Release startup on the following frame,
            // never from composition while Home's first layout is still pending.
            withFrameNanos { }
            latestOnContentDrawn()
        }
    }
    CompositionLocalProvider(LocalTabOwner provides owner) {
        ProvideArtworkSession(frame.observation.currentSession, frame.scope.observation) {
        HomeScreenContent(frame.input, frame.observation, contentPadding, initialFocusEnabled,
            sections = frame.sections, latestObservation = { channelsVm.observation.value },
            liveNowSec = nowSec, hiddenHomeSections = hidden,
            mutationInFlight = recordInFlight,
            onRecordKey = { channelId -> if (current(channelId)) recordMutations.recordChannelProgramme(channelId,
                { recordSession.observation.value }, { System.currentTimeMillis() / 1000L },
                { settingsStore.settings.first().recordingProfileId },
                recordNotices, saveScope, recordInFlight) else null },
            updateHintShown = at.bernhardberger.tvhplayer.settings.whatsNewHintShown(
                loadedSettings.whatsNewSeenVersion, at.bernhardberger.tvhplayer.BuildConfig.VERSION_CODE, lastUpdateTime, hintNow),
            onWhatsNewOpened = { saveScope.launch { settingsStore.markWhatsNewSeen(at.bernhardberger.tvhplayer.BuildConfig.VERSION_CODE) } },
            focusMemory = focusMemory,
            onPlay = { id, name -> if (current(id)) onPlay(id, name) },
            onPlayRecording = { selection, start ->
                if (owner.isCurrent) onPlayRecording(selection, start)
            },
            onReturnToRecording = { id, before -> owner.isCurrent && onReturnToRecording(id, before) },
            onShowGuide = { id, event -> if (current(id)) onShowGuide(id, event) },
            // A recording's channel may sit outside the selected tag; Recordings acts on it as well.
            onWatchRecordingChannel = { id, name -> if (owner.isCurrent) onPlay(id, name) },
            onShowRecordingGuide = { id, event -> if (owner.isCurrent) onShowGuide(id, event) },
            onGenre = { if (current()) onGenre(it) }, onRecordings = { mode, entryId -> if (current()) onRecordings(mode, entryId) },
            modifier = modifier.onGloballyPositioned { laidOut = true }, connectionUiState = connectionUiState, connectionFailure = connectionFailure,
            onRetry = onRetry, onOpenConnectionSettings = onOpenConnectionSettings,
            onBrowseChannels = { if (current()) onBrowseChannels() },
            groups = remember(frame.scope.scope) { channelsGroups(frame.scope.scope) },
            activeTagId = frame.scope.scope.activeTagId,
            onSelectTag = { if (owner.isCurrent) channelsVm.selectTag(it) },
            onSectionVisibleChange = { section, visible ->
                if (owner.isCurrent) saveScope.launch { settingsStore.setHomeSectionVisible(section, visible) }
            },
            catalogCurrent = frame.scope.channelCatalogCurrent,
            hasChannelsOutsideScope = frame.scope.scope.allChannels.isNotEmpty())
        }
    }
}

private fun ChannelScopeState.isAlignedWith(latest: SessionObservation): Boolean =
    settingsLoaded && observation?.currentSession === latest.currentSession &&
        observation?.channelState?.channelCatalogForDisplay == latest.channelState.channelCatalogForDisplay

private data class HomePreparationOptions(
    val recents: List<ChannelId>,
    val recentRecordings: List<DvrEntryId>,
    val playing: HomePlaying?,
    val hidden: Set<HomeSectionKind>,
    val nowSec: Long,
)

private class PreparedHome(
    val scope: ChannelScopeState,
    val observation: SessionObservation,
    val input: HomeInput,
    val genres: HomeSection.Genres?,
    val recordings: List<HomeSection>,
    val sections: List<HomeSection>,
)

@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
private suspend fun prepareHome(
    previous: PreparedHome?,
    scope: ChannelScopeState,
    observation: SessionObservation,
    options: HomePreparationOptions,
): PreparedHome {
    val nowSec = options.nowSec
    val worker = currentCoroutineContext()
    worker.ensureActive()
    val channels = scope.scope.visibleChannels
    val epg = observation.epgSnapshotForDisplay
    val dvr = observation.dvrSnapshotForDisplay
    val oldGuide = previous?.takeIf { it.observation.epgSnapshotForDisplay == epg }
    val oldGuideSlice = oldGuide?.takeIf { it.input.channels == channels && it.input.nowSec == nowSec }
    val events = oldGuideSlice?.input?.currentEvents ?: homeCurrentEvents(channels, observation, nowSec)
    val upcoming = oldGuide?.input?.upcomingEvents ?: guideDisplayEvents(epg)
    worker.ensureActive()
    val oldDvr = previous?.takeIf { it.observation.dvrSnapshotForDisplay == dvr }
    val entries = oldDvr?.input?.dvrEntries ?: dvr?.entries.orEmpty().filterNot(::recordingWasRemoved)
    val oldAdmission = oldDvr?.takeIf {
        it.observation.recordingProgressCapability == observation.recordingProgressCapability
    }
    val admission = oldAdmission?.input?.admission ?: run {
        // SDK admission for an entry depends only on the recording progress capability.
        val admissions = entries.associateWith(observation::recordingPlaybackAdmission)
        val lookup: (DvrEntry) -> RecordingPlaybackAdmission? = admissions::get
        lookup
    }
    val input = HomeInput(
        channels, events, upcoming, options.recents, entries, admission, options.playing, nowSec,
        options.hidden, options.recentRecordings,
    )
    val genres = if (oldGuideSlice != null) oldGuideSlice.genres else genresSection(input)
    val recordings = oldAdmission?.takeIf {
        val old = it.input
        val continueWatchingWasHidden = HomeSectionKind.CONTINUE_WATCHING in old.hiddenSections
        val continueWatchingHidden = HomeSectionKind.CONTINUE_WATCHING in options.hidden
        old.recentRecordingIds == options.recentRecordings && old.nowSec == nowSec &&
            continueWatchingWasHidden == continueWatchingHidden
    }?.recordings ?: homeRecordingSections(input)
    worker.ensureActive()
    val liveEvent = (options.playing as? HomePlaying.LiveChannel)?.channelId?.let(events::get)
    val linkedRecording = observation.runningRecordingForEvent(liveEvent)?.id
    val oldSections = previous?.sections.orEmpty()
    // Strong skipping compares these ordinary lists by identity. Retain equal
    // shelves even when another shelf appears or disappears ahead of them.
    val sections = homeSections(input, linkedRecording, genres, recordings).map { section ->
        oldSections.firstOrNull { it == section } ?: section
    }.let { if (it == oldSections) oldSections else it }
    return PreparedHome(scope, observation, input, genres, recordings, sections)
}

@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
internal fun homeInput(
    scope: ChannelScopeState,
    observation: SessionObservation,
    recents: List<ChannelId>,
    playing: HomePlaying?,
    nowSec: Long,
): HomeInput? {
    if (scope.observation?.currentSession !== observation.currentSession) return null
    val channels = scope.scope.visibleChannels
    return HomeInput(
        channels = channels,
        currentEvents = homeCurrentEvents(channels, observation, nowSec),
        upcomingEvents = guideDisplayEvents(observation.epgSnapshotForDisplay),
        recentChannelIds = recents,
        dvrEntries = observation.dvrSnapshotForDisplay?.entries.orEmpty().filterNot(::recordingWasRemoved),
        admission = observation::recordingPlaybackAdmission,
        playing = playing,
        nowSec = nowSec,
    )
}

private fun homeCurrentEvents(
    channels: List<Channel>,
    observation: SessionObservation,
    nowSec: Long,
): Map<ChannelId, EpgEvent> {
    val now = Instant.fromEpochSeconds(nowSec)
    return channels.mapNotNull { channel ->
        observation.eventAt(channel.id, now)?.let { channel.id to it }
    }.toMap()
}

@Composable
@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
internal fun HomeScreenContent(
    input: HomeInput,
    observation: SessionObservation,
    contentPadding: PaddingValues,
    initialFocusEnabled: Boolean,
    onPlay: (ChannelId, String) -> Unit,
    onPlayRecording: (RecordingPlaybackSelection, RecordingPlaybackStart) -> Unit,
    onReturnToRecording: (DvrEntryId, () -> Unit) -> Boolean,
    onShowGuide: (ChannelId, EpgEvent?) -> Unit,
    onGenre: (ProgrammeCategory) -> Unit,
    onRecordings: (DvrLibraryMode, DvrEntryId?) -> Unit,
    modifier: Modifier = Modifier,
    connectionUiState: ConnectionUiState = ConnectionUiState.Ready,
    connectionFailure: ConnectionUiState? = connectionUiState,
    onRetry: () -> Unit = {},
    onOpenConnectionSettings: () -> Unit = {},
    onBrowseChannels: () -> Unit = {},
    onWatchRecordingChannel: (ChannelId, String) -> Unit = onPlay,
    onShowRecordingGuide: (ChannelId, EpgEvent?) -> Unit = onShowGuide,
    groups: List<ChannelsGroup> = emptyList(),
    activeTagId: ChannelTagId? = null,
    onSelectTag: (ChannelTagId?) -> Unit = {},
    onSectionVisibleChange: (HomeSectionKind, Boolean) -> Unit = { _, _ -> },
    catalogCurrent: Boolean = observation.channelState.channelCatalogAuthority == RetainedMetadataAuthority.CURRENT,
    hasChannelsOutsideScope: Boolean = observation.channelState.channelCatalogForDisplay?.channels?.isNotEmpty() == true,
    focusMemory: MutableState<HomeFocusKey?> = remember { mutableStateOf(null) },
    updateHintShown: Boolean = false,
    onWhatsNewOpened: () -> Unit = {},
    onRecordKey: (ChannelId) -> BrowseContextAction?,
    mutationInFlight: MutableState<DvrMutationAction?> = remember { mutableStateOf(null) },
    sections: List<HomeSection>,
    latestObservation: () -> SessionObservation = { observation },
    liveNowSec: Long = input.nowSec,
    hiddenHomeSections: Set<HomeSectionKind> = input.hiddenSections,
) {
    val detailsLayering = LocalBrowseContentLayering.current
    val owner = LocalTabOwner.current
    val playingRecordingId = (input.playing as? HomePlaying.Recording)?.entryId
    var focused by focusMemory
    // Startup priority applies until a card lands; later metadata must not replace that card.
    var followInitialFocus by remember { mutableStateOf(focused == null) }
    var hadFocusOwnership by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(false) }
    val tagsFocus = remember { FocusRequester() }
    var restoreHeader by remember { mutableStateOf(false) }
    var restoreTagHeader by remember { mutableStateOf(false) }
    val viewFocus = remember { FocusRequester() }
    var channelMenu by remember { mutableStateOf<ChannelId?>(null) }
    var channelDetails by remember { mutableStateOf(false) }
    var recordInitialAction by remember { mutableStateOf<BrowseContextAction?>(null) }
    var cardFocused by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<DvrEntry?>(null) }
    var recordingMenu by remember { mutableStateOf(false) }
    val mutationScope = rememberCoroutineScope()
    fun recordFocusedProgramme(channelId: ChannelId) {
        when (val action = onRecordKey(channelId)) {
            BrowseContextAction.STOP, BrowseContextAction.CANCEL,
            BrowseContextAction.SKIP, BrowseContextAction.UNSKIP -> {
                recordInitialAction = action
                channelDetails = true
                channelMenu = channelId
            }
            else -> Unit
        }
    }
    val closeBehindPlayer = rememberCloseBehindPlayer()
    fun latestChannel(id: ChannelId) = latestObservation().channel(id)
    fun latestRecording(id: DvrEntryId) = latestObservation().dvrEntry(id)?.takeUnless(::recordingWasRemoved)
    fun openRecording(id: DvrEntryId, menu: Boolean) {
        val entry = latestRecording(id)
        if (owner?.isCurrent == false || entry == null) return
        if (!menu && entry.id == playingRecordingId &&
            onReturnToRecording(entry.id) { closeBehindPlayer { recording = null } }) return
        val latest = latestObservation()
        val capability = latest.currentSession
        val action = recordingOpenAction(latest.recordingPlaybackAdmission(entry))
        if (!menu && !recordingIsRunning(entry) && capability != null &&
            (action == RecordingOpenAction.START_OVER || action == RecordingOpenAction.RESUME)) {
            onPlayRecording(RecordingPlaybackSelection(capability, entry.id),
                if (action == RecordingOpenAction.RESUME) RecordingPlaybackStart.RESUME else RecordingPlaybackStart.START_OVER)
        } else { recordingMenu = menu; recording = entry }
    }
    val activate: (HomeFocusKey, Boolean) -> Unit = activate@{ key, menu ->
        if (owner?.isCurrent == false) return@activate
        val section = sections.firstOrNull { it.kind == key.section } ?: return@activate
        val position = section.itemKeys().indexOf(key.item)
        fun activateChannel(id: ChannelId) {
            val channel = latestChannel(id) ?: return
            if (menu) { channelDetails = false; channelMenu = id } else onPlay(id, channel.name.orEmpty())
        }
        when (section) {
            is HomeSection.CurrentActivity -> section.items.getOrNull(position)?.let { item ->
                when (val current = item.playing) {
                    is HomePlaying.LiveChannel -> if (!menu) latestChannel(current.channelId)
                        ?.let { onPlay(it.id, it.name.orEmpty()) }
                    is HomePlaying.Recording -> if (menu || !onReturnToRecording(current.entryId) {}) {
                        openRecording(current.entryId, menu)
                    }
                    null -> item.recording?.let { openRecording(it.id, menu) }
                }
            }
            is HomeSection.RecentChannels -> if (key.item == "all-channels") {
                if (!menu) onBrowseChannels()
            } else section.items.getOrNull(position)?.let { activateChannel(it.channel.id) }
            is HomeSection.OnNow -> section.items.getOrNull(position)?.let { activateChannel(it.channel.id) }
            is HomeSection.Genres -> if (!menu) section.items.getOrNull(position)?.let { onGenre(it.category) }
            is HomeSection.ContinueWatching -> if (key.item == "all-recordings") {
                if (!menu) onRecordings(DvrLibraryMode.ARCHIVE, null)
            } else section.items.getOrNull(position)?.let { openRecording(it.entry.id, menu) }
            is HomeSection.RecentlyRecorded -> if (key.item == "all-recordings") {
                if (!menu) onRecordings(DvrLibraryMode.ARCHIVE, null)
            } else section.items.getOrNull(position)?.let { openRecording(it.entry.id, menu) }
            is HomeSection.ExpiringSoon -> if (key.item == "all-recordings") {
                if (!menu) onRecordings(DvrLibraryMode.ARCHIVE, null)
            } else section.items.getOrNull(position)?.let { openRecording(it.entry.id, menu) }
            is HomeSection.Upcoming -> if (!menu) {
                if (key.item == "all-scheduled") onRecordings(DvrLibraryMode.SCHEDULE, null)
                else section.items.getOrNull(position)?.entry?.id?.let(::latestRecording)
                    ?.takeIf { it.state == DvrEntryState.SCHEDULED }
                    ?.let { onRecordings(DvrLibraryMode.SCHEDULE, it.id) }
            }
        }
    }
    val latestActivate by rememberUpdatedState(activate)
    val error = if (sections.isEmpty()) connectionFailure?.browseAppError()
        ?: connectionUiState.browseAppError(noChannels = catalogCurrent && input.channels.isEmpty() && !hasChannelsOutsideScope)
            .takeIf { connectionUiState == ConnectionUiState.Ready }
        else null
    // The empty slot outlives the first rows until a card takes focus: swapping the alert for the
    // empty state in that moment would drop its focused action onto the navigation rail.
    var lastEmptyError by remember { mutableStateOf(error) }
    SideEffect { if (sections.isEmpty()) lastEmptyError = error }
    val shownError = if (sections.isEmpty()) error else lastEmptyError
    // Known channels with no rows yet only mean an empty Home once the guide and recordings have
    // synchronized. Saved data arrives moments after the catalog on a cold start.
    val waiting = sections.isEmpty() && error == null && when {
        input.channels.isEmpty() -> !catalogCurrent
        input.hiddenSections.size == HomeSectionKind.entries.size -> false
        else -> !catalogCurrent || observation.epgSnapshotAuthority != RetainedMetadataAuthority.CURRENT ||
            observation.dvrSnapshotAuthority != RetainedMetadataAuthority.CURRENT
    }
    var loadingDelayed by remember(waiting) { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        if (waiting) { delay(10_000); loadingDelayed = true }
    }
    // Rows that never arrive still end in the real empty Home, with its way into Channels.
    val loading = waiting && (input.channels.isEmpty() || !loadingDelayed)
    val openOptions = { if (owner?.isCurrent != false) { restoreTagHeader = false; restoreHeader = true; options = true } }
    val errorFocus = remember { FocusRequester() }
    val contentFocusEnabled = initialFocusEnabled && channelMenu == null && recording == null && !options && !tags
    LaunchedEffect(contentFocusEnabled) {
        if (contentFocusEnabled) hadFocusOwnership = true
        else if (hadFocusOwnership) followInitialFocus = false
    }
    HomeContent(
        updateHintShown = updateHintShown,
        onWhatsNewOpened = onWhatsNewOpened,
        sections = sections,
        contentPadding = contentPadding,
        initialFocus = if (followInitialFocus) homeInitialFocus(sections) else focused?.let { previous ->
            if (previous.item in HomeEndCardKeys && sections.any { it.kind == previous.section }) previous
            else homeRestoreFocus(sections, previous)
        } ?: homeInitialFocus(sections),
        onFocused = { focused = it; cardFocused = true; followInitialFocus = false; restoreHeader = false },
        modifier = modifier.graphicsLayer {
            alpha = 1f - (detailsLayering?.detailsAlpha() ?: 0f)
        }.onPreviewKeyEvent { key ->
            // Drawer entry may deliver only the release to Home; it is still viewer input.
            followInitialFocus = false
            if (key.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_MEDIA_RECORD) false
            else {
                val initialPress = key.type == KeyEventType.KeyDown && key.nativeKeyEvent.repeatCount == 0
                val contentOwnsRecord = contentFocusEnabled && cardFocused && owner?.isCurrent != false
                if (initialPress && contentOwnsRecord) {
                    val focus = focused
                    val section = sections.firstOrNull { it.kind == focus?.section }
                    val position = section?.itemKeys()?.indexOf(focus?.item) ?: -1
                    val channelId = when (section) {
                        is HomeSection.CurrentActivity ->
                            (section.items.getOrNull(position)?.playing as? HomePlaying.LiveChannel)
                                ?.channelId
                        is HomeSection.RecentChannels -> section.items.getOrNull(position)?.channel?.id
                        is HomeSection.OnNow -> section.items.getOrNull(position)?.channel?.id
                        else -> null
                    }
                    if (channelId != null && latestChannel(channelId) != null) recordFocusedProgramme(channelId)
                }
                true
            }
        },
        followInitialFocus = followInitialFocus && sections.isNotEmpty(),
        focusEnabled = contentFocusEnabled,
        tagsRequester = tagsFocus,
        tag = activeTagId?.let { id -> groups.firstOrNull { it.tagId == id }?.name },
        onTags = { if (owner?.isCurrent != false) { restoreTagHeader = true; restoreHeader = true; tags = true } },
        restoreTags = restoreTagHeader,
        viewRequester = viewFocus, restoreHeader = restoreHeader,
        onHeaderFocused = { cardFocused = false; restoreHeader = false },
        emptyFocus = errorFocus.takeUnless { loading && !loadingDelayed },
        onViewOptions = openOptions,
        emptyContent = {
            if (shownError != null) AppErrorAlert(error = shownError, actionFocus = errorFocus,
                leadingExit = LocalBrowseNavigationFocus.current ?: FocusRequester.Default,
                upExit = viewFocus, modifier = Modifier.fillMaxSize(), onAction = {
                    when (it) {
                        AppErrorAction.RETRY -> onRetry()
                        AppErrorAction.CONNECTION_SETTINGS -> onOpenConnectionSettings()
                        AppErrorAction.CLOSE -> Unit
                    }
                }) else HomeEmptyState(input, loading, hasChannelsOutsideScope,
                    loadingDelayed, contentPadding, errorFocus, viewFocus, onOpenConnectionSettings,
                    onBrowseChannels, openOptions)
        },
        observation = observation,
        input = input,
        liveNowSec = liveNowSec,
        onActivate = { latestActivate(it, false) },
        onContextMenu = { latestActivate(it, true) },
    )
    if (options) {
        val openingOwner = remember { owner }
        Box(Modifier.onPreviewKeyEvent { openingOwner?.isCurrent == false }) {
            HomeViewOptionsPanel(hiddenHomeSections,
                { section, visible -> if (openingOwner?.isCurrent != false) onSectionVisibleChange(section, visible) },
                onClose = { runCatching { viewFocus.requestFocus() }; options = false })
        }
        LaunchedEffect(owner) { if (openingOwner?.isCurrent == false) options = false }
    }
    if (tags) {
        val openingOwner = remember { owner }
        Box(Modifier.onPreviewKeyEvent { openingOwner?.isCurrent == false }) {
            at.bernhardberger.tvhplayer.ui.screens.ChannelsTagsPanel(groups, activeTagId,
                onSelect = {
                    if (openingOwner?.isCurrent != false) onSelectTag(it)
                    runCatching { tagsFocus.requestFocus() }
                    tags = false
                },
                onClose = { runCatching { tagsFocus.requestFocus() }; tags = false })
        }
        LaunchedEffect(owner) { if (openingOwner?.isCurrent == false) tags = false }
    }
    channelMenu?.let { id ->
        val openingOwner = remember(id) { owner }
        Box(Modifier.onPreviewKeyEvent { openingOwner?.isCurrent == false }) {
            ChannelContextMenu(id, latestObservation(), { liveNowSec }, mutationScope, mutationInFlight,
                onPlay = onPlay, onShowGuide = onShowGuide,
                onClose = { channelMenu = null; recordInitialAction = null }, showDetails = channelDetails,
                initialAction = recordInitialAction,
                onShowDetails = { channelDetails = true },
                onPlayRecording = { onPlayRecording(it, RecordingPlaybackStart.START_OVER) })
        }
        LaunchedEffect(owner) { if (openingOwner?.isCurrent == false) channelMenu = null }
    }
    recording?.let { entry ->
        val openingOwner = remember(entry.id) { owner }
        Box(Modifier.onPreviewKeyEvent { openingOwner?.isCurrent == false }) {
            HomeRecordingActions(entry, latestObservation(), recordingMenu, liveNowSec, onPlayRecording,
                onWatchRecordingChannel, onShowRecordingGuide, onReturnToRecording, onClose = { recording = null })
        }
        LaunchedEffect(owner) { if (openingOwner?.isCurrent == false) recording = null }
    }
}
