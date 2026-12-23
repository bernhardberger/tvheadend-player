package at.bernhardberger.tvhplayer.ui.player

import at.bernhardberger.tvhplayer.di.PlayerStatsLevel

import at.bernhardberger.tvhplayer.ui.components.PanelListEdges

import at.bernhardberger.tvhplayer.ui.components.PlaybackOptionsOverlayFrame

import at.bernhardberger.tvhplayer.ui.TvSurfaceColors

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.size
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import at.bernhardberger.tvhplayer.ui.components.SettingsSwitchRow
import androidx.tv.material3.Text
import androidx.tv.material3.IconButtonDefaults
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.PlaybackOptionsPage
import at.bernhardberger.tvhplayer.core.PlaybackTrackContentState
import at.bernhardberger.tvhplayer.core.PlaybackTrackFocusTarget
import at.bernhardberger.tvhplayer.core.playbackOptionsCategories
import at.bernhardberger.tvhplayer.core.playbackQuickListOffered
import at.bernhardberger.tvhplayer.core.playbackTrackContentState
import at.bernhardberger.tvhplayer.core.playbackTrackFocusTarget
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.settings.AspectRatioMode
import at.bernhardberger.tvhplayer.ui.TvScrimModalAlpha
import at.bernhardberger.tvhplayer.ui.TvSpacing12
import at.bernhardberger.tvhplayer.ui.TvSpacing16
import at.bernhardberger.tvhplayer.ui.TvSpacing24
import at.bernhardberger.tvhplayer.ui.TvSpacing4
import at.bernhardberger.tvhplayer.ui.TvSpacing48
import at.bernhardberger.tvhplayer.ui.TvSpacing8
import at.bernhardberger.tvhplayer.ui.TvTextSecondaryAlpha
import at.bernhardberger.tvhplayer.ui.TvTextTertiaryAlpha
import at.bernhardberger.tvhplayer.ui.screens.settings.adBreakModeLabel
import at.bernhardberger.tvhplayer.ui.screens.settings.languageName
import at.bernhardberger.tvhplayer.ui.screens.settings.streamProfileLabel
import at.bernhardberger.tvhplayer.ui.screens.settings.streamProfilesStatus
import at.bernhardberger.tvhplayer.core.streamProfilePresentation
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

internal data class PlaybackOptionTrack(
    val key: String,
    val label: String,
    val supportingLabel: String? = null,
    val selected: Boolean = false,
    val headline: String = label,
    val overline: String? = null,
)

internal data class LiveStreamProfileOption(
    val profiles: StreamProfilesResult,
    val connected: Boolean,
    val setting: StreamProfileId?,
    val choice: String?,
    val select: (StreamProfileId?) -> Unit,
)

internal data class LivePlaybackOptions(
    val streamProfile: LiveStreamProfileOption,
    val subtitlesDefault: Boolean,
    val subtitleLanguage: String?,
)

@Composable
internal fun rememberLivePlaybackOptions(
    channel: ChannelId,
    connected: Boolean,
    runtime: AppPlaybackRuntime,
    onSelect: (StreamProfileId?) -> Unit,
): LivePlaybackOptions {
    val choices by runtime.channelStreamProfiles.collectAsStateWithLifecycle()
    val profiles by runtime.streamProfiles.collectAsStateWithLifecycle()
    val setting by runtime.selectedStreamProfileId.collectAsStateWithLifecycle()
    val latestSelect by rememberUpdatedState(onSelect)
    val select = remember { { id: StreamProfileId? -> latestSelect(id) } }
    val choice = choices?.get(channel.value)
    val profile = remember(profiles, connected, setting, choice, select) {
        LiveStreamProfileOption(profiles, connected, setting, choice, select)
    }
    val language by runtime.subtitleLanguage.collectAsStateWithLifecycle()
    val subtitlesDefault by runtime.subtitlesDefault.collectAsStateWithLifecycle()
    return remember(profile, language, subtitlesDefault) {
        LivePlaybackOptions(profile, subtitlesDefault, language)
    }
}

/**
 * Compact playback-dependent overlay with a structured root and detail pages.
 */
@Composable
internal fun PlaybackOptionsSheet(
    page: PlaybackOptionsPage,
    player: Player,
    tracksResolving: Boolean,
    aspectRatio: AspectRatioMode,
    statsLevel: PlayerStatsLevel,
    onPageChange: (PlaybackOptionsPage) -> Unit,
    onAspectRatioChange: (AspectRatioMode) -> Unit,
    onStatsLevelChange: (PlayerStatsLevel) -> Unit,
    audioAutomatic: Boolean,
    onAutomaticAudio: () -> Unit,
    quickList: PlaybackQuickListSignals? = null,
    onQuickListClose: () -> Unit = {},
    recording: Boolean = false,
    adBreaks: RecordingAdBreakOption? = null,
    quickListTargetEpoch: Long = 0L,
    quickListAvailable: Boolean = true,
    isQuickListTargetCurrent: (Long) -> Boolean = { true },
    onAudioSelection: ((androidx.media3.common.TrackSelectionOverride?, Long?) -> Unit)? = null,
    subtitlesDefault: Boolean = false,
    onDefaultSubtitles: () -> Unit = {},
    subtitleLanguage: String? = null,
    onSubtitleSelection: ((androidx.media3.common.TrackSelectionOverride?, Boolean, Long?) -> Unit)? = null,
    streamProfile: LiveStreamProfileOption? = null,
    simpleMode: Boolean = false,
    onShowLeaveConfirmation: (() -> Unit)? = null,
    leaveConfirmationVisible: Boolean = false,
) {
    // What the quick list of this page restores on Back: the selection it opened with.
    val quickListStart = remember(page, quickList != null) { player.trackSelectionParameters }
    val openingEpoch = remember(page, quickList != null) { quickListTargetEpoch }
    // Back undoes only what this list changed: restoring an untouched Automatic list would
    // forget the channel's saved choice.
    var quickAudioChanged by remember(page, quickList != null) { mutableStateOf(false) }
    var quickSubtitlesChanged by remember(page, quickList != null) { mutableStateOf(false) }
    val targetAvailable by rememberUpdatedState(quickListAvailable && openingEpoch == quickListTargetEpoch)
    val targetCurrent by rememberUpdatedState(isQuickListTargetCurrent)
    fun canApply() = quickList == null ||
        (targetAvailable && targetCurrent(openingEpoch))
    // Do not re-key the opening snapshot to a successor. Retire it without applying
    // pending focus or restoring the predecessor's selection, even during disposal.
    if (quickList != null && (openingEpoch != quickListTargetEpoch || !canApply())) {
        LaunchedEffect(quickList) { onQuickListClose() }
        return
    }
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    var parameters by remember(player) { mutableStateOf(player.trackSelectionParameters) }
    DisposableEffect(player) {
        tracks = player.currentTracks
        parameters = player.trackSelectionParameters
        val listener = object : Player.Listener {
            override fun onTracksChanged(updatedTracks: Tracks) {
                tracks = updatedTracks
            }

            override fun onTrackSelectionParametersChanged(updated: androidx.media3.common.TrackSelectionParameters) {
                parameters = updated
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val choices = rememberPlaybackTrackChoices(tracks)
    val audioChoices = choices.audio
    val subtitleChoices = choices.subtitles
    val audioTracks = choices.audioTracks
    val subtitleTracks = choices.subtitleTracks
    val textOverride = parameters.overrides.values.singleOrNull { it.type == C.TRACK_TYPE_TEXT }

    PlaybackOptionsSheetContent(
        page = page,
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        subtitleSelectedKey = textOverride?.let { override ->
            subtitleChoices.firstOrNull {
                override.mediaTrackGroup == it.group.mediaTrackGroup &&
                    it.trackIndexInGroup in override.trackIndices
            }?.stableKey
        },
        tracksResolving = tracksResolving,
        aspectRatio = aspectRatio,
        statsLevel = statsLevel,
        audioAutomatic = audioAutomatic,
        subtitlesDefault = subtitlesDefault,
        subtitlesOff = C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes,
        onDefaultSubtitles = {
            if (canApply()) {
                if (quickList != null && onSubtitleSelection != null) {
                    quickSubtitlesChanged = true
                    onSubtitleSelection(null, false, openingEpoch)
                } else onDefaultSubtitles()
            }
        },
        subtitleLanguage = subtitleLanguage,
        onAutomaticAudio = {
            if (canApply()) {
                if (quickList != null && onAudioSelection != null) {
                    quickAudioChanged = true
                    onAudioSelection(null, openingEpoch)
                } else onAutomaticAudio()
            }
        },
        onPageChange = onPageChange,
        onAudioTrackSelected = { key ->
            if (canApply()) audioChoices.firstOrNull { it.stableKey == key }?.let {
                if (onAudioSelection != null) {
                    if (quickList != null) quickAudioChanged = true
                    onAudioSelection(
                        androidx.media3.common.TrackSelectionOverride(
                            it.group.mediaTrackGroup, listOf(it.trackIndexInGroup),
                        ),
                        openingEpoch.takeIf { quickList != null },
                    )
                } else selectAudioTrack(player, it)
            }
        },
        onSubtitleTrackSelected = { key ->
            if (canApply()) {
                val choice = key?.let { selectedKey ->
                    subtitleChoices.firstOrNull { it.stableKey == selectedKey }
                }
                if (onSubtitleSelection != null) {
                    if (quickList != null) quickSubtitlesChanged = true
                    onSubtitleSelection(
                        choice?.let { androidx.media3.common.TrackSelectionOverride(
                            it.group.mediaTrackGroup, listOf(it.trackIndexInGroup),
                        ) },
                        choice == null,
                        openingEpoch.takeIf { quickList != null },
                    )
                } else selectTextTrack(player, choice)
            }
        },
        onAspectRatioChange = onAspectRatioChange,
        onStatsLevelChange = onStatsLevelChange,
        quickList = quickList,
        onQuickListClose = onQuickListClose,
        onQuickListRestore = {
            if (canApply()) {
                if (page == PlaybackOptionsPage.AUDIO && onAudioSelection != null) {
                    // Enqueue even if the preview has not reached the player yet.
                    if (quickAudioChanged) onAudioSelection(
                        quickListStart.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }, openingEpoch,
                    )
                } else if (page == PlaybackOptionsPage.SUBTITLES && onSubtitleSelection != null) {
                    if (quickSubtitlesChanged) onSubtitleSelection(
                        quickListStart.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_TEXT },
                        C.TRACK_TYPE_TEXT in quickListStart.disabledTrackTypes,
                        openingEpoch,
                    )
                } else restoreQuickListStart(player, page, quickListStart, onAutomaticAudio, onDefaultSubtitles)
            }
        },
        recording = recording,
        adBreaks = adBreaks,
        streamProfile = streamProfile,
        simpleMode = simpleMode,
        onShowLeaveConfirmation = onShowLeaveConfirmation,
        leaveConfirmationVisible = leaveConfirmationVisible,
    )
}

/** The player's audio and subtitle tracks, labelled as the options lists show them. */
internal class PlaybackTrackChoices(val audio: List<UiTrack>, val subtitles: List<UiTrack>) {
    val audioTracks = audio.map(UiTrack::toPlaybackOptionTrack)
    val subtitleTracks = subtitles.map(UiTrack::toPlaybackOptionTrack)
}

@Composable
internal fun rememberPlaybackTrackChoices(player: Player): PlaybackTrackChoices {
    return rememberPlaybackTrackChoices(rememberPlayerTracks(player))
}

@Composable
private fun rememberPlaybackTrackChoices(currentTracks: Tracks): PlaybackTrackChoices {
    val unknownLanguage = stringResource(R.string.track_unknown_language)
    val multipleLanguages = stringResource(R.string.track_multiple_languages)
    val mono = stringResource(R.string.track_mono)
    val stereo = stringResource(R.string.track_stereo)
    val surround51 = stringResource(R.string.track_surround_5_1)
    val surround71 = stringResource(R.string.track_surround_7_1)
    val channelsTemplate = stringResource(R.string.track_channels_count)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val audioDescription = stringResource(R.string.audio_description)
    val clearDialogue = stringResource(R.string.track_clear_dialogue)
    val captions = stringResource(R.string.track_captions)
    return remember(
        currentTracks,
        unknownLanguage,
        multipleLanguages,
        mono,
        stereo,
        surround51,
        surround71,
        channelsTemplate,
        locale,
        audioDescription,
        clearDialogue,
        captions,
    ) {
        PlaybackTrackChoices(
            audio = collectTracks(
                tracks = currentTracks,
                trackType = C.TRACK_TYPE_AUDIO,
                unknownLanguageLabel = unknownLanguage,
                multipleLanguagesLabel = multipleLanguages,
                monoLabel = mono,
                stereoLabel = stereo,
                surround51Label = surround51,
                surround71Label = surround71,
                channelsLabel = { count -> channelsTemplate.format(locale, count) },
                audioDescriptionLabel = audioDescription,
                clearDialogueLabel = clearDialogue,
            ),
            subtitles = collectTracks(
                tracks = currentTracks,
                trackType = C.TRACK_TYPE_TEXT,
                captionsLabel = captions,
                unknownLanguageLabel = unknownLanguage,
                multipleLanguagesLabel = multipleLanguages,
                monoLabel = mono,
                stereoLabel = stereo,
                surround51Label = surround51,
                surround71Label = surround71,
                channelsLabel = { count -> channelsTemplate.format(locale, count) },
            ),
        )
    }
}

/** The action row's Audio button, while its list can open over what plays. */
@Composable
internal fun rememberPlayerTrackButtons(player: Player, available: Boolean): PlayerTrackButtons {
    val choices = rememberPlaybackTrackChoices(player)
    val unselected = stringResource(R.string.audio_track_unselected)
    if (!available) return PlayerTrackButtons()
    return PlayerTrackButtons(
        audio = choices.audioTracks.takeIf { playbackQuickListOffered(PlaybackOptionsPage.AUDIO, it.size) }
            ?.let { tracks -> tracks.firstOrNull(PlaybackOptionTrack::selected)?.label ?: unselected },
    )
}

@Composable
internal fun rememberPlayerTracks(player: Player): Tracks {
    var tracks by remember(player) { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) {
        tracks = player.currentTracks
        val listener = object : Player.Listener {
            override fun onTracksChanged(updatedTracks: Tracks) {
                tracks = updatedTracks
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return tracks
}

@Composable
internal fun PlaybackOptionsSheetContent(
    page: PlaybackOptionsPage,
    audioTracks: List<PlaybackOptionTrack>,
    subtitleTracks: List<PlaybackOptionTrack>,
    tracksResolving: Boolean,
    aspectRatio: AspectRatioMode,
    statsLevel: PlayerStatsLevel,
    onPageChange: (PlaybackOptionsPage) -> Unit,
    onAudioTrackSelected: (String) -> Unit,
    onSubtitleTrackSelected: (String?) -> Unit,
    onAspectRatioChange: (AspectRatioMode) -> Unit,
    onStatsLevelChange: (PlayerStatsLevel) -> Unit,
    audioAutomatic: Boolean = false,
    onAutomaticAudio: () -> Unit = {},
    quickList: PlaybackQuickListSignals? = null,
    onQuickListClose: () -> Unit = {},
    onQuickListRestore: () -> Unit = {},
    recording: Boolean = false,
    adBreaks: RecordingAdBreakOption? = null,
    subtitlesDefault: Boolean = false,
    subtitlesOff: Boolean = subtitleTracks.none(PlaybackOptionTrack::selected),
    onDefaultSubtitles: () -> Unit = {},
    subtitleLanguage: String? = null,
    subtitleSelectedKey: String? = subtitleTracks.firstOrNull(PlaybackOptionTrack::selected)?.key,
    streamProfile: LiveStreamProfileOption? = null,
    simpleMode: Boolean = false,
    onShowLeaveConfirmation: (() -> Unit)? = null,
    leaveConfirmationVisible: Boolean = false,
) {
    var lastRootPage by remember { mutableStateOf(PlaybackOptionsPage.AUDIO) }
    val liveStreamProfile = streamProfile.takeUnless { recording }
    val availableRootPages = playbackOptionsCategories(
        adBreaks = adBreaks != null, streamProfiles = liveStreamProfile != null,
        simpleMode = simpleMode,
    )
    val profileStatus = liveStreamProfile?.let { streamProfilesStatus(it.profiles, it.connected) }
    val profileDefault = liveStreamProfile?.let {
        stringResource(R.string.playback_option_default, streamProfileLabel(it.profiles, it.setting))
    }
    val profileChoice = (liveStreamProfile?.profiles as? StreamProfilesResult.Available)?.profiles
        ?.firstOrNull { it.id.value == liveStreamProfile.choice }
    val profileValue = profileStatus ?: profileChoice?.let {
        streamProfilePresentation(it.name, stringResource(R.string.profile_direct_streaming)).primaryLabel
    } ?: profileDefault
    LaunchedEffect(page, liveStreamProfile?.profiles) {
        if (page == PlaybackOptionsPage.STREAM_PROFILE &&
            liveStreamProfile?.profiles !is StreamProfilesResult.Available
        ) {
            onPageChange(PlaybackOptionsPage.ROOT)
        }
    }
    val rootRestorePage = lastRootPage.takeIf(availableRootPages::contains)
        ?: availableRootPages.first()
    val loadingLabel = stringResource(R.string.playback_tracks_loading)
    val noAudioLabel = stringResource(R.string.no_audio_tracks)
    val subtitlesOffLabel = stringResource(R.string.subtitles_off)
    // Read outside the fallback below: read inside it, a change between a subtitle track and
    // none rebuilt the whole panel, which moved focus to the page's first row.
    val noSubtitlesLabel = stringResource(R.string.no_subtitles)
    val audioState = playbackTrackContentState(audioTracks.size, tracksResolving)
    val subtitleState = playbackTrackContentState(subtitleTracks.size, tracksResolving)
    val audioValue = audioTracks.firstOrNull(PlaybackOptionTrack::selected)?.label
        ?: when (audioState) {
            PlaybackTrackContentState.LOADING -> loadingLabel
            PlaybackTrackContentState.AVAILABLE ->
                stringResource(R.string.audio_track_unselected)
            PlaybackTrackContentState.EMPTY -> noAudioLabel
        }
    val subtitlesValue = subtitleTracks.firstOrNull { it.selected && !subtitlesOff }?.label
        ?: if (subtitleState == PlaybackTrackContentState.LOADING) {
            loadingLabel
        } else if (subtitleState == PlaybackTrackContentState.EMPTY) {
            "$subtitlesOffLabel / $noSubtitlesLabel"
        } else {
            subtitlesOffLabel
        }
    val displayValue = stringResource(
        when (aspectRatio) {
            AspectRatioMode.FIT -> R.string.display_mode_auto
            AspectRatioMode.FORCE_16_9 -> R.string.display_mode_16_9
            AspectRatioMode.FORCE_4_3 -> R.string.display_mode_4_3
        }
    )
    val statsValue = statsLevel.label()
    val adBreaksValue = when {
        adBreaks == null -> null
        !adBreaks.marked -> stringResource(R.string.ad_breaks_none_marked)
        adBreaks.choice != null -> adBreakModeLabel(adBreaks.choice)
        else -> stringResource(R.string.playback_option_default, adBreakModeLabel(adBreaks.setting))
    }
    val playingAudio = audioTracks.firstOrNull(PlaybackOptionTrack::selected)?.label
    val automaticAudioSupport = if (audioAutomatic && playingAudio != null) {
        stringResource(R.string.audio_automatic_playing, playingAudio)
    } else {
        stringResource(R.string.audio_automatic_help)
    }
    val sheetTitle = stringResource(
        when (page) {
            PlaybackOptionsPage.ROOT -> R.string.playback_options
            PlaybackOptionsPage.AUDIO ->
                if (quickList != null) R.string.audio_quick_list else R.string.audio_track
            PlaybackOptionsPage.SUBTITLES -> R.string.subtitles
            PlaybackOptionsPage.DISPLAY -> R.string.display_mode
            PlaybackOptionsPage.STREAM_PROFILE -> R.string.profile
            PlaybackOptionsPage.AD_BREAKS -> R.string.ad_breaks_setting
            PlaybackOptionsPage.STATS -> R.string.stats_for_nerds
        }
    )

    val audioTitle = stringResource(
        if (quickList != null) R.string.audio_quick_list else R.string.audio_track
    )

    LaunchedEffect(page) {
        if (page != PlaybackOptionsPage.ROOT && availableRootPages.contains(page)) {
            lastRootPage = page
        }
    }

    fun openPage(target: PlaybackOptionsPage) {
        if (target != PlaybackOptionsPage.ROOT) {
            lastRootPage = target
        }
        onPageChange(target)
    }

    val pageContent: @Composable (PlaybackOptionsPage) -> Unit = { target ->
        Column(
            // Rows and lists own the start/end padding so a scaled focused row can use it.
            modifier = Modifier.padding(top = PlaybackPanelHeaderTop),
            verticalArrangement = Arrangement.spacedBy(TvSpacing16),
        ) {
            when (target) {
                PlaybackOptionsPage.ROOT -> PlaybackOptionsRoot(
                    audioValue = audioValue,
                    subtitlesValue = subtitlesValue,
                    displayValue = displayValue,
                    streamProfileValue = profileValue,
                    streamProfileAvailable = profileStatus == null,
                    statsLevel = statsLevel,
                    audioAvailable = true,
                    subtitlesAvailable = subtitleTracks.isNotEmpty(),
                    adBreaksValue = adBreaksValue,
                    adBreaksAvailable = adBreaks?.marked == true,
                    availablePages = availableRootPages,
                    initialPage = rootRestorePage,
                    onPageChange = ::openPage,
                    onShowLeaveConfirmation = onShowLeaveConfirmation,
                    leaveConfirmationVisible = leaveConfirmationVisible,
                )
                PlaybackOptionsPage.AUDIO -> TrackOptionsPage(
                    title = audioTitle,
                    currentValue = audioValue,
                    tracks = listOf(PlaybackOptionTrack("automatic", stringResource(R.string.audio_automatic),
                        automaticAudioSupport, audioAutomatic)) +
                        audioTracks.map { it.copy(selected = !audioAutomatic && it.selected) },
                    contentState = audioState,
                    unavailableLabel = noAudioLabel,
                    loadingLabel = loadingLabel,
                    subtitles = false,
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                    onSelect = { if (it == "automatic") onAutomaticAudio() else onAudioTrackSelected(it) },
                    quickList = quickList,
                    onQuickListClose = onQuickListClose,
                    onQuickListRestore = onQuickListRestore,
                )
                PlaybackOptionsPage.SUBTITLES -> TrackOptionsPage(
                    title = stringResource(R.string.subtitles),
                    // Without tracks the Off row says why once; the header names only the state.
                    currentValue = if (subtitleState == PlaybackTrackContentState.EMPTY) subtitlesOffLabel else subtitlesValue,
                    tracks = subtitleTracks.map {
                        it.copy(selected = !subtitlesDefault && !subtitlesOff && it.key == subtitleSelectedKey)
                    },
                    contentState = subtitleState,
                    unavailableLabel = stringResource(R.string.no_subtitles),
                    loadingLabel = loadingLabel,
                    subtitles = true,
                    defaultSubtitleLabel = if (subtitleTracks.isEmpty()) null else stringResource(
                        R.string.playback_option_default,
                        subtitleLanguage?.let { languageName(it) }
                            ?: stringResource(R.string.subtitle_follow_system_short),
                    ),
                    subtitlesDefault = subtitlesDefault,
                    subtitlesOff = subtitlesOff,
                    onDefaultSubtitles = onDefaultSubtitles,
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                    onSelectOff = { onSubtitleTrackSelected(null) },
                    onSelect = onSubtitleTrackSelected,
                    quickList = quickList,
                    onQuickListClose = onQuickListClose,
                    onQuickListRestore = onQuickListRestore,
                    emptyOffLabel = stringResource(
                        if (recording) R.string.no_subtitles_recording else R.string.no_subtitles_channel
                    ),
                )
                PlaybackOptionsPage.DISPLAY -> DisplayOptionsPage(
                    selected = aspectRatio,
                    currentValue = displayValue,
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                    onSelect = onAspectRatioChange,
                )
                PlaybackOptionsPage.AD_BREAKS -> if (adBreaks != null) AdBreakOptionsPage(
                    option = adBreaks,
                    currentValue = adBreaksValue.orEmpty(),
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                )
                PlaybackOptionsPage.STREAM_PROFILE -> if (
                    liveStreamProfile?.profiles is StreamProfilesResult.Available
                ) StreamProfileOptionsPage(
                    option = liveStreamProfile,
                    defaultLabel = profileDefault.orEmpty(),
                    currentValue = profileValue.orEmpty(),
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                )
                PlaybackOptionsPage.STATS -> StatsOptionsPage(
                    selected = statsLevel,
                    currentValue = statsValue,
                    onBack = { onPageChange(PlaybackOptionsPage.ROOT) },
                    onSelectedChange = onStatsLevelChange,
                )
            }
        }
    }

    PlaybackOptionsOverlayFrame(
        paneTitle = sheetTitle,
        modifier = Modifier.optionsPageKeys(atRoot = page == PlaybackOptionsPage.ROOT,
            onBack = optionsBackStep()),
    ) {
        // A quick list switches pages at once: closing one applies its focused row as it
        // leaves, and list keys must reach only the list that is open.
        OptionsPageHost(page, ::playbackOptionsPageDepth, animate = quickList == null, content = pageContent)
    }
}

private fun playbackOptionsPageDepth(page: PlaybackOptionsPage): Int =
    if (page == PlaybackOptionsPage.ROOT) 0 else 1

/** Keep Left on the same Back-policy path, including quick-list restoration and focus return. */
@Composable
private fun optionsBackStep(): () -> Unit {
    val dispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    return { dispatcher?.onBackPressed() }
}

/** Width of the floating side panel (Material for TV kit, modal drawer). */
internal val PlaybackPanelWidth = 320.dp

/** Wider panel for programme info, which reads a title and synopsis. */
internal val PlaybackInfoPanelWidth = 400.dp

/** Gap between the panel and the screen's end, top and bottom edges. */
internal val PlaybackPanelEdgeInset = TvSpacing24

/** Start/end padding inside the panel; rows are this far from the panel edge. */
internal val PlaybackPanelPadding = 20.dp

/** Space above the panel header, putting its glyph tops about 33 dp below the panel top. */
internal val PlaybackPanelHeaderTop = 26.dp

/** Start inset of a row's text inside the TV ListItem; the header title lines up with it. */
internal val PlaybackRowTextInset = 16.dp

/** Padding around non-scrolling rows: the panel padding at the sides and bottom. */
private val PanelRowsPadding = PaddingValues(
    start = PlaybackPanelPadding,
    end = PlaybackPanelPadding,
    bottom = PlaybackPanelPadding,
)

/** Padding of a panel without a scrolling list, such as programme info. */
internal val PlaybackInfoPanelPadding = PaddingValues(
    start = PlaybackPanelPadding,
    end = PlaybackPanelPadding,
    top = PlaybackPanelHeaderTop,
    bottom = PlaybackPanelPadding,
)

/** Level-3 elevation of the panel. */
internal val PlaybackPanelElevation = 6.dp

@Composable
private fun PlaybackOptionsRoot(
    audioValue: String,
    subtitlesValue: String,
    displayValue: String,
    streamProfileValue: String?,
    streamProfileAvailable: Boolean,
    statsLevel: PlayerStatsLevel,
    audioAvailable: Boolean,
    subtitlesAvailable: Boolean,
    // Null leaves the row out (live TV); unavailable keeps it visible but dimmed.
    adBreaksValue: String?,
    adBreaksAvailable: Boolean,
    availablePages: List<PlaybackOptionsPage>,
    initialPage: PlaybackOptionsPage,
    onPageChange: (PlaybackOptionsPage) -> Unit,
    onShowLeaveConfirmation: (() -> Unit)?,
    leaveConfirmationVisible: Boolean,
) {
    val audioFocus = remember { FocusRequester() }
    val subtitlesFocus = remember { FocusRequester() }
    val displayFocus = remember { FocusRequester() }
    val streamProfileFocus = remember { FocusRequester() }
    val adBreaksFocus = remember { FocusRequester() }
    val statsFocus = remember { FocusRequester() }
    val leaveFocus = remember { FocusRequester() }
    val requesters = buildList {
        if (audioAvailable) add(PlaybackOptionsPage.AUDIO to audioFocus)
        if (subtitlesAvailable) add(PlaybackOptionsPage.SUBTITLES to subtitlesFocus)
        if (PlaybackOptionsPage.DISPLAY in availablePages) add(PlaybackOptionsPage.DISPLAY to displayFocus)
        if (PlaybackOptionsPage.STREAM_PROFILE in availablePages && streamProfileAvailable) {
            add(PlaybackOptionsPage.STREAM_PROFILE to streamProfileFocus)
        }
        if (PlaybackOptionsPage.AD_BREAKS in availablePages && adBreaksAvailable) {
            add(PlaybackOptionsPage.AD_BREAKS to adBreaksFocus)
        }
        if (PlaybackOptionsPage.STATS in availablePages) add(PlaybackOptionsPage.STATS to statsFocus)
    }
    val orderedFocus = requesters.map(Pair<PlaybackOptionsPage, FocusRequester>::second) +
        listOfNotNull(leaveFocus.takeIf { onShowLeaveConfirmation != null })
    var focusedPage by remember { mutableStateOf<PlaybackOptionsPage?>(null) }
    var leaveFocused by remember { mutableStateOf(false) }
    var restoreLeaveFocus by remember { mutableStateOf(false) }
    LaunchedEffect(requesters.map { it.first }) {
        if (!leaveFocused && !leaveConfirmationVisible &&
            (focusedPage == null || requesters.none { it.first == focusedPage })) {
            val target = requesters.lastOrNull { it.first.ordinal <= initialPage.ordinal } ?: requesters.first()
            androidx.compose.runtime.withFrameNanos { }
            target.second.requestFocus()
        }
    }
    LaunchedEffect(leaveConfirmationVisible) {
        if (!leaveConfirmationVisible && restoreLeaveFocus && onShowLeaveConfirmation != null) {
            restoreLeaveFocus = false
            androidx.compose.runtime.withFrameNanos { }
            leaveFocus.requestFocus()
        }
    }

    OptionsHeader(
        title = stringResource(R.string.playback_options),
        currentValue = null,
        onBack = null,
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(PanelRowsPadding).focusGroup(),
        verticalArrangement = Arrangement.spacedBy(TvSpacing8),
    ) {
        PlaybackOptionRow(
            label = stringResource(R.string.audio_track),
            supportingLabel = audioValue,
            onClick = { onPageChange(PlaybackOptionsPage.AUDIO) },
            enabled = audioAvailable,
            showChevron = audioAvailable,
            modifier = Modifier
                .onFocusChanged { if (it.isFocused) focusedPage = PlaybackOptionsPage.AUDIO }
                .containedFocus(audioFocus, orderedFocus, index = orderedFocus.indexOf(audioFocus))
                .testTag("playback-options-audio"),
        )
        PlaybackOptionRow(
            label = stringResource(R.string.subtitles),
            supportingLabel = subtitlesValue,
            onClick = { onPageChange(PlaybackOptionsPage.SUBTITLES) },
            enabled = subtitlesAvailable,
            showChevron = subtitlesAvailable,
            modifier = Modifier
                .onFocusChanged { if (it.isFocused) focusedPage = PlaybackOptionsPage.SUBTITLES }
                .containedFocus(subtitlesFocus, orderedFocus, index = orderedFocus.indexOf(subtitlesFocus))
                .testTag("playback-options-subtitles"),
        )
        if (PlaybackOptionsPage.DISPLAY in availablePages) {
            PlaybackOptionRow(
                label = stringResource(R.string.display_mode),
                supportingLabel = displayValue,
                onClick = { onPageChange(PlaybackOptionsPage.DISPLAY) },
                showChevron = true,
                modifier = Modifier
                    .onFocusChanged { if (it.isFocused) focusedPage = PlaybackOptionsPage.DISPLAY }
                    .containedFocus(displayFocus, orderedFocus, index = orderedFocus.indexOf(displayFocus))
                    .testTag("playback-options-display"),
            )
        }
        if (PlaybackOptionsPage.STREAM_PROFILE in availablePages) {
            OptionalPlaybackOptionsRow(
                page = PlaybackOptionsPage.STREAM_PROFILE,
                label = stringResource(R.string.profile),
                value = streamProfileValue,
                available = streamProfileAvailable,
                focus = streamProfileFocus,
                orderedFocus = orderedFocus,
                onPageChange = onPageChange,
                onFocused = { focusedPage = PlaybackOptionsPage.STREAM_PROFILE },
                maxLines = 1,
                tag = "playback-options-stream-profile",
            )
        }
        if (PlaybackOptionsPage.AD_BREAKS in availablePages) {
            OptionalPlaybackOptionsRow(
                page = PlaybackOptionsPage.AD_BREAKS,
                label = stringResource(R.string.ad_breaks_setting),
                value = adBreaksValue,
                available = adBreaksAvailable,
                focus = adBreaksFocus,
                orderedFocus = orderedFocus,
                onPageChange = onPageChange,
                onFocused = { focusedPage = PlaybackOptionsPage.AD_BREAKS },
                tag = "playback-options-ad-breaks",
            )
        }
        if (PlaybackOptionsPage.STATS in availablePages) {
            PlaybackOptionRow(
                label = stringResource(R.string.stats_for_nerds),
                supportingLabel = statsLevel.label(),
                onClick = { onPageChange(PlaybackOptionsPage.STATS) },
                showChevron = true,
                modifier = Modifier
                    .onFocusChanged { if (it.isFocused) focusedPage = PlaybackOptionsPage.STATS }
                    .containedFocus(statsFocus, orderedFocus, index = orderedFocus.indexOf(statsFocus))
                    .testTag("playback-options-stats"),
            )
        }
        if (onShowLeaveConfirmation != null) {
            PlaybackOptionRow(
                label = stringResource(R.string.simple_mode_leave_option),
                onClick = {
                    restoreLeaveFocus = true
                    onShowLeaveConfirmation()
                },
                modifier = Modifier
                    .onFocusChanged { leaveFocused = it.isFocused }
                    .containedFocus(leaveFocus, orderedFocus, index = orderedFocus.lastIndex)
                    .testTag("playback-options-leave"),
            )
        }
    }
}

@Composable
private fun OptionalPlaybackOptionsRow(
    page: PlaybackOptionsPage,
    label: String,
    value: String?,
    available: Boolean,
    focus: FocusRequester,
    orderedFocus: List<FocusRequester>,
    onPageChange: (PlaybackOptionsPage) -> Unit,
    onFocused: () -> Unit,
    tag: String,
    maxLines: Int = 2,
) {
    if (value != null) PlaybackOptionRow(
        label = label,
        supportingLabel = value,
        onClick = { onPageChange(page) },
        enabled = available,
        showChevron = available,
        maxLines = maxLines,
        modifier = Modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .containedFocus(focus, orderedFocus, index = orderedFocus.indexOf(focus))
            .testTag(tag),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.TrackOptionsPage(
    title: String,
    currentValue: String,
    tracks: List<PlaybackOptionTrack>,
    contentState: PlaybackTrackContentState,
    unavailableLabel: String,
    loadingLabel: String,
    subtitles: Boolean,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    onSelectOff: (() -> Unit)? = null,
    quickList: PlaybackQuickListSignals? = null,
    onQuickListClose: () -> Unit = {},
    onQuickListRestore: () -> Unit = {},
    emptyOffLabel: String? = null,
    defaultSubtitleLabel: String? = null,
    subtitlesDefault: Boolean = false,
    subtitlesOff: Boolean = false,
    onDefaultSubtitles: () -> Unit = {},
) {
    val quick = quickList != null
    val headerBackFocus = remember { FocusRequester() }
    // The quick list has no way up to the root: no back row above the first row.
    val headerFocus = headerBackFocus.takeIf { !quick }
    val offFocus = remember { FocusRequester() }
    val defaultFocus = remember { FocusRequester() }
    val defaultOffered = defaultSubtitleLabel != null
    val offIndex = if (defaultOffered) 1 else 0
    val requesterStore = remember { mutableMapOf<String, FocusRequester>() }
    val trackRequesters = remember(tracks) {
        tracks.associate { track ->
            track.key to requesterStore.getOrPut(track.key) { FocusRequester() }
        }
    }
    val selectedKey = tracks.firstOrNull(PlaybackOptionTrack::selected)?.key
    val focusTarget = playbackTrackFocusTarget(
        trackKeys = tracks.map(PlaybackOptionTrack::key),
        selectedTrackKey = selectedKey,
        subtitles = subtitles,
        subtitleDefaultOffered = defaultOffered,
        subtitlesDefault = subtitlesDefault,
    )
    val focusableRequesters = buildList {
        if (defaultOffered) add(defaultFocus)
        if (subtitles) add(offFocus)
        tracks.forEach { track -> add(requireNotNull(trackRequesters[track.key])) }
    }
    val initialContentFocus = when (focusTarget) {
        PlaybackTrackFocusTarget.HeaderBack -> null
        PlaybackTrackFocusTarget.SubtitlesOff -> offFocus
        PlaybackTrackFocusTarget.SubtitlesDefault -> defaultFocus
        is PlaybackTrackFocusTarget.Track -> trackRequesters[focusTarget.key]
    }
    val listState = rememberLazyListState()
    val offered = subtitles && onSelectOff != null
    val rowKeys = buildList {
        if (defaultOffered) add(QUICK_LIST_DEFAULT_ROW)
        if (offered) add(QUICK_LIST_OFF_ROW)
        tracks.forEach { add(it.key) }
    }
    val checkedRow = QUICK_LIST_DEFAULT_ROW.takeIf { defaultOffered && subtitlesDefault } ?: selectedKey
        ?: QUICK_LIST_OFF_ROW.takeIf { offered && contentState != PlaybackTrackContentState.LOADING }
    val session = remember(quick) { QuickListSession() }
    session.checkedRow = checkedRow
    fun applyRow(row: String) = when (row) {
        QUICK_LIST_DEFAULT_ROW -> onDefaultSubtitles()
        QUICK_LIST_OFF_ROW -> onSelectOff?.invoke()
        else -> onSelect(row)
    }
    session.applyRow = ::applyRow
    var focusedRow by remember(quick) { mutableStateOf<String?>(null) }
    val closeQuickList by rememberUpdatedState(onQuickListClose)

    fun onRowFocused(row: String) {
        if (session.baselineRow == null) session.baselineRow = row
        session.focusedRow = row
        focusedRow = row
    }

    fun onRowClick(row: String) {
        if (!quick) {
            applyRow(row)
            return
        }
        // OK keeps the focused row, applying it at once if the settle delay has not.
        session.applyIfPending(row)
        closeQuickList()
    }

    if (quickList != null) {
        // Opened from the Audio button, the list is a picker: only OK applies a row, and
        // browsing neither previews, applies on close, nor times out. The list key turns
        // it into the hotkey list while this group lives, so the effects read the latest.
        val picker by rememberUpdatedState(quickList.picker)
        val restore by rememberUpdatedState(onQuickListRestore)
        DisposableEffect(quickList) {
            val handler = {
                session.cancelled = true
                restore()
            }
            quickList.bindRestore(handler)
            onDispose {
                quickList.unbindRestore(handler)
                // Closing applies the row focus rests on unless Back undid the list.
                if (!picker && !session.cancelled) session.focusedRow?.let(session::applyIfPending)
            }
        }
        // Focus switches the track once it has rested on a row; passing rows do not.
        LaunchedEffect(focusedRow, picker) {
            val row = focusedRow ?: return@LaunchedEffect
            if (picker || session.isApplied(row)) return@LaunchedEffect
            delay(PLAYBACK_QUICK_LIST_SETTLE_MS)
            if (!session.cancelled) session.applyIfPending(row)
        }
        // Every key press restarts the auto-close; closing keeps what is playing.
        LaunchedEffect(quickList.keyPresses, picker) {
            if (picker) return@LaunchedEffect
            delay(PLAYBACK_QUICK_LIST_AUTO_CLOSE_MS)
            closeQuickList()
        }
        // The key of the open list moves focus down one row, wrapping to the top.
        var handledMoves by remember { mutableIntStateOf(quickList.moveDownRequests) }
        LaunchedEffect(quickList.moveDownRequests) {
            val steps = quickList.moveDownRequests - handledMoves
            handledMoves = quickList.moveDownRequests
            if (steps <= 0 || rowKeys.isEmpty()) return@LaunchedEffect
            val current = rowKeys.indexOf(focusedRow)
                .takeIf { it >= 0 } ?: rowKeys.indexOf(checkedRow).coerceAtLeast(0)
            val next = (current + steps).mod(rowKeys.size)
            val requester = when (rowKeys[next]) {
                QUICK_LIST_DEFAULT_ROW -> defaultFocus
                QUICK_LIST_OFF_ROW -> offFocus
                else -> trackRequesters[rowKeys[next]]
            } ?: return@LaunchedEffect
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == next }) {
                listState.scrollToItem(next)
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == next } }
                    .first { it }
            }
            runCatching { requester.requestFocus() }
        }
    }

    // Whether focus has landed on loaded tracks; until then arriving tracks may move it.
    var landed by remember(quick) { mutableStateOf(false) }
    LaunchedEffect(quick, focusTarget, contentState) {
        // A quick list moves focus only on the first landing: a switched track must
        // not pull focus back from a row the user has moved on to.
        if (quick && focusedRow != null) return@LaunchedEffect
        // A page keeps focus through a track switch unless its row went away.
        if (landed && focusedRow in rowKeys) return@LaunchedEffect
        landed = contentState != PlaybackTrackContentState.LOADING
        when (focusTarget) {
            PlaybackTrackFocusTarget.HeaderBack -> runCatching {
                headerBackFocus.requestFocus()
            }
            PlaybackTrackFocusTarget.SubtitlesOff -> {
                listState.scrollToItem(offIndex)
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == offIndex } }
                    .first { it }
                runCatching { offFocus.requestFocus() }
            }
            PlaybackTrackFocusTarget.SubtitlesDefault -> {
                listState.scrollToItem(0)
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == 0 } }.first { it }
                runCatching { defaultFocus.requestFocus() }
            }
            is PlaybackTrackFocusTarget.Track -> {
                listState.scrollToItem(focusTarget.lazyIndex)
                snapshotFlow {
                    listState.layoutInfo.visibleItemsInfo.any { it.index == focusTarget.lazyIndex }
                }.first { it }
                runCatching { trackRequesters[focusTarget.key]?.requestFocus() }
            }
        }
    }

    OptionsHeader(
        title = title,
        currentValue = currentValue,
        onBack = onBack.takeIf { !quick },
        backFocusRequester = headerFocus,
        downFocusRequester = initialContentFocus,
    )
    PanelListEdges(listState) { edges ->
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(TvSpacing8),
            // The side padding leaves room for the ListItem focus scale; the bottom
            // padding lets the viewport run to the panel edge beneath the fade.
            contentPadding = PaddingValues(
                start = PlaybackPanelPadding,
                end = PlaybackPanelPadding,
                top = 4.dp,
                bottom = PlaybackPanelPadding,
            ),
            modifier = Modifier
                .fillMaxWidth()
                // Use the rest of the panel height rather than a fixed list height.
                .weight(1f, fill = false)
                .then(edges)
                .focusGroup()
                .testTag("playback-options-track-list"),
        ) {
            if (defaultSubtitleLabel != null) {
                item(key = QUICK_LIST_DEFAULT_ROW) {
                    PlaybackOptionRow(
                        label = defaultSubtitleLabel,
                        selected = subtitlesDefault,
                        onClick = { onRowClick(QUICK_LIST_DEFAULT_ROW) },
                        modifier = Modifier
                            .onFocusChanged { if (it.isFocused) onRowFocused(QUICK_LIST_DEFAULT_ROW) }
                            .containedFocus(defaultFocus, focusableRequesters, index = 0, headerFocus, lazy = true)
                            .testTag("playback-options-subtitles-default"),
                    )
                }
            }
            if (subtitles && onSelectOff != null) {
                item(key = "subtitles-off") {
                    PlaybackOptionRow(
                        label = stringResource(R.string.subtitles_off),
                        // Only Off is left without subtitles; the quick list says why.
                        supportingLabel = emptyOffLabel.takeIf {
                            quick && contentState == PlaybackTrackContentState.EMPTY
                        },
                        supportingTestTag = "playback-options-subtitles-off-support",
                        selected = contentState != PlaybackTrackContentState.LOADING &&
                            (tracks.isEmpty() || (!subtitlesDefault && subtitlesOff)),
                        onClick = { onRowClick(QUICK_LIST_OFF_ROW) },
                        modifier = Modifier
                            .onFocusChanged { if (it.isFocused) onRowFocused(QUICK_LIST_OFF_ROW) }
                            .containedFocus(offFocus, focusableRequesters, index = offIndex, headerFocus, lazy = true)
                            .testTag("playback-options-subtitles-off"),
                    )
                }
            }
            itemsIndexed(
                items = tracks,
                key = { _, track -> track.key },
            ) { index, track ->
                val focusIndex = index + if (subtitles) offIndex + 1 else 0
                PlaybackOptionRow(
                    label = track.headline,
                    overlineLabel = track.overline,
                    supportingLabel = track.distinguishingSupportingLabel,
                    supportingTestTag = "playback-options-track-support-${track.key}",
                    selected = track.selected,
                    onClick = { onRowClick(track.key) },
                    modifier = Modifier
                        .onFocusChanged { if (it.isFocused) onRowFocused(track.key) }
                        .containedFocus(
                            requester = requireNotNull(trackRequesters[track.key]),
                            orderedFocus = focusableRequesters,
                            index = focusIndex,
                            headerFocus = headerFocus,
                            lazy = true,
                        )
                        .testTag("playback-options-track-${track.key}"),
                )
            }
            if (
                contentState != PlaybackTrackContentState.AVAILABLE &&
                !(quick && offered && contentState == PlaybackTrackContentState.EMPTY)
            ) {
                item(key = "track-status") {
                    Text(
                        text = if (contentState == PlaybackTrackContentState.LOADING) {
                            loadingLabel
                        } else {
                            unavailableLabel
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = TvTextTertiaryAlpha),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = TvSpacing16, vertical = TvSpacing12)
                            .testTag(
                                if (contentState == PlaybackTrackContentState.LOADING) {
                                    "playback-options-track-loading"
                                } else {
                                    "playback-options-track-empty"
                                }
                            ),
                    )
                }
            }
        }
    }
}

private const val QUICK_LIST_OFF_ROW = "subtitles-off"
private const val QUICK_LIST_DEFAULT_ROW = "subtitles-default"

/**
 * Plain bookkeeping of one open quick list, read from key callbacks and disposal
 * where composition state could be stale.
 */
private class QuickListSession {
    var checkedRow: String? = null
    var baselineRow: String? = null
    var appliedRow: String? = null
    var focusedRow: String? = null
    var cancelled = false
    var applyRow: (String) -> Unit = {}

    /** The row that is playing: the last one applied, else the checked or first-focused row. */
    fun isApplied(row: String): Boolean = row == (appliedRow ?: checkedRow ?: baselineRow)

    fun applyIfPending(row: String) {
        if (isApplied(row)) return
        appliedRow = row
        applyRow(row)
    }
}

@Composable
private fun DisplayOptionsPage(
    selected: AspectRatioMode,
    currentValue: String,
    onBack: () -> Unit,
    onSelect: (AspectRatioMode) -> Unit,
) {
    val headerBackFocus = remember { FocusRequester() }
    val fitFocus = remember { FocusRequester() }
    val wideFocus = remember { FocusRequester() }
    val standardFocus = remember { FocusRequester() }
    val requesters = listOf(fitFocus, wideFocus, standardFocus)
    val initialFocus = when (selected) {
        AspectRatioMode.FIT -> fitFocus
        AspectRatioMode.FORCE_16_9 -> wideFocus
        AspectRatioMode.FORCE_4_3 -> standardFocus
    }

    // Focus the selected row once as the page opens: a later selection comes from the
    // focused row itself, and focus must stay wherever the viewer moves on to.
    LaunchedEffect(Unit) {
        // Wait one frame so the row is ready to draw its focused state.
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    OptionsHeader(
        title = stringResource(R.string.display_mode),
        currentValue = currentValue,
        onBack = onBack,
        backFocusRequester = headerBackFocus,
        downFocusRequester = initialFocus,
    )
    Column(
        modifier = Modifier.padding(PanelRowsPadding),
        verticalArrangement = Arrangement.spacedBy(TvSpacing8),
    ) {
        PlaybackOptionRow(
            label = stringResource(R.string.display_mode_auto),
            selected = selected == AspectRatioMode.FIT,
            onClick = { onSelect(AspectRatioMode.FIT) },
            modifier = Modifier.containedFocus(fitFocus, requesters, 0, headerBackFocus),
        )
        PlaybackOptionRow(
            label = stringResource(R.string.display_mode_16_9),
            selected = selected == AspectRatioMode.FORCE_16_9,
            onClick = { onSelect(AspectRatioMode.FORCE_16_9) },
            modifier = Modifier.containedFocus(wideFocus, requesters, 1, headerBackFocus),
        )
        PlaybackOptionRow(
            label = stringResource(R.string.display_mode_4_3),
            selected = selected == AspectRatioMode.FORCE_4_3,
            onClick = { onSelect(AspectRatioMode.FORCE_4_3) },
            modifier = Modifier.containedFocus(standardFocus, requesters, 2, headerBackFocus),
        )
    }
}

/** A channel choice follows the connection again when the viewer selects Default. */
@Composable
private fun ColumnScope.StreamProfileOptionsPage(
    option: LiveStreamProfileOption,
    defaultLabel: String,
    currentValue: String,
    onBack: () -> Unit,
) {
    val profiles = (option.profiles as? StreamProfilesResult.Available)?.profiles ?: return
    val ids = listOf<StreamProfileId?>(null) + profiles.map { it.id }
    val selected = profiles.firstOrNull { it.id.value == option.choice }?.id
    val headerFocus = remember { FocusRequester() }
    val requesters = remember(ids) { ids.map { FocusRequester() } }
    val initialIndex = remember(ids) { ids.indexOf(selected) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    LaunchedEffect(ids) {
        listState.scrollToItem(initialIndex)
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == initialIndex } }.first { it }
        requesters[initialIndex].requestFocus()
    }
    OptionsHeader(
        title = stringResource(R.string.profile), currentValue = currentValue,
        onBack = onBack, backFocusRequester = headerFocus,
        downFocusRequester = requesters.first(),
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusGroup(),
        contentPadding = PanelRowsPadding,
        verticalArrangement = Arrangement.spacedBy(TvSpacing8),
    ) {
        itemsIndexed(ids, key = { _, id -> id?.value ?: "default" }) { index, id ->
            val presentation = profiles.firstOrNull { it.id == id }?.let {
                streamProfilePresentation(it.name, stringResource(R.string.profile_direct_streaming))
            }
            PlaybackOptionRow(
                label = presentation?.primaryLabel ?: defaultLabel,
                supportingLabel = presentation?.secondaryLabel,
                selected = selected == id, radio = true, maxLines = 1,
                onClick = { option.select(id) },
                modifier = Modifier.containedFocus(requesters[index], requesters, index, headerFocus, lazy = true)
                    .testTag("playback-options-stream-profile-${id?.value ?: "default"}"),
            )
        }
    }
}

/** The recording's own ad-break handling: the first row follows the setting again. */
@Composable
private fun AdBreakOptionsPage(
    option: RecordingAdBreakOption,
    currentValue: String,
    onBack: () -> Unit,
) {
    val headerBackFocus = remember { FocusRequester() }
    val modes = listOf<AdBreakMode?>(null) + AdBreakMode.entries
    val requesters = remember { modes.map { FocusRequester() } }
    val initialFocus = requesters[modes.indexOf(option.choice)]
    LaunchedEffect(Unit) {
        // Wait one frame so the row is ready to draw its focused state.
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    OptionsHeader(
        title = stringResource(R.string.ad_breaks_setting),
        currentValue = currentValue,
        onBack = onBack,
        backFocusRequester = headerBackFocus,
        downFocusRequester = initialFocus,
    )
    Column(
        modifier = Modifier.padding(PanelRowsPadding),
        verticalArrangement = Arrangement.spacedBy(TvSpacing8),
    ) {
        modes.forEachIndexed { index, mode ->
            PlaybackOptionRow(
                label = if (mode == null) {
                    stringResource(R.string.playback_option_default, adBreakModeLabel(option.setting))
                } else adBreakModeLabel(mode),
                selected = option.choice == mode,
                onClick = { option.select(mode) },
                modifier = Modifier.containedFocus(requesters[index], requesters, index, headerBackFocus)
                    .testTag("playback-options-ad-breaks-${mode?.name ?: "DEFAULT"}"),
            )
        }
    }
}

@Composable
private fun StatsOptionsPage(
    selected: PlayerStatsLevel,
    currentValue: String,
    onBack: () -> Unit,
    onSelectedChange: (PlayerStatsLevel) -> Unit,
) {
    val headerBackFocus = remember { FocusRequester() }
    val requesters = remember { PlayerStatsLevel.entries.map { FocusRequester() } }
    val initialFocus = requesters[selected.ordinal]
    LaunchedEffect(Unit) {
        // Wait one frame so the row is ready to draw its focused state.
        withFrameNanos { }
        runCatching { initialFocus.requestFocus() }
    }
    OptionsHeader(
        title = stringResource(R.string.stats_for_nerds),
        currentValue = currentValue,
        onBack = onBack,
        backFocusRequester = headerBackFocus,
        downFocusRequester = initialFocus,
    )
    Column(
        modifier = Modifier.padding(PanelRowsPadding),
        verticalArrangement = Arrangement.spacedBy(TvSpacing8),
    ) {
        PlayerStatsLevel.entries.forEachIndexed { index, level ->
            PlaybackOptionRow(
                label = level.label(),
                selected = selected == level,
                onClick = { onSelectedChange(level) },
                modifier = Modifier.containedFocus(requesters[index], requesters, index, headerBackFocus),
            )
        }
    }
}

@Composable
internal fun PlayerStatsLevel.label(): String = stringResource(when (this) {
    PlayerStatsLevel.OFF -> R.string.stats_off
    PlayerStatsLevel.STREAM_PATH -> R.string.stats_stream_path
    PlayerStatsLevel.DEBUG -> R.string.stats_stream_path_debug
})

@Composable
internal fun OptionsHeader(
    title: String,
    currentValue: String?,
    onBack: (() -> Unit)?,
    backFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
) {
    val backShown = onBack != null && backFocusRequester != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Without a back button the title starts on the row text column.
            .padding(
                start = PlaybackPanelPadding + if (backShown) 0.dp else PlaybackRowTextInset,
                end = PlaybackPanelPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TvSpacing12),
    ) {
        if (backShown) {
            IconButton(
                onClick = requireNotNull(onBack),
                modifier = Modifier
                    .focusRequester(requireNotNull(backFocusRequester))
                    .focusProperties {
                        up = FocusRequester.Cancel
                        down = downFocusRequester ?: FocusRequester.Cancel
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .testTag("playback-options-header-back"),
            ) {
                Icon(
                    painter = painterResource(AppR.drawable.ic_keyboard_arrow_left),
                    contentDescription = stringResource(R.string.back),
                    modifier = Modifier.size(IconButtonDefaults.MediumIconSize),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .testTag("playback-options-title")
                    .semantics { heading() },
            )
            currentValue?.let {
                Text(
                    text = it,
                    modifier = Modifier.testTag("playback-options-current-value"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = TvTextTertiaryAlpha),
                    // The narrow panel wraps a long German value at large text.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun PlaybackOptionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supportingLabel: String? = null,
    overlineLabel: String? = null,
    supportingTestTag: String? = null,
    selected: Boolean = false,
    showChevron: Boolean = false,
    enabled: Boolean = true,
    radio: Boolean = false,
    leadingIcon: Int? = null,
    checked: Boolean? = null,
    leadingDot: Color? = null,
    leadingLabel: String? = null,
    trailingLabel: String? = null,
    maxLines: Int = 2,
) {
    val endKey = optionsPageEndKey()
    ListItem(
        enabled = enabled,
        // Compose maps ListItem's Selected to platform checked, even for a Switch.
        selected = checked ?: selected,
        colors = if (checked == null) ListItemDefaults.colors() else ListItemDefaults.colors(
            // Preserve the unselected switch-row picture; choices keep their selected treatment.
            selectedContainerColor = Color.Transparent,
            selectedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        onClick = onClick,
        headlineContent = {
            when {
                // Inline rather than leading content, which would raise the row above the panel's 48dp.
                leadingDot != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(leadingDot, CircleShape).testTag("option-dot"))
                    Spacer(Modifier.width(TvSpacing12))
                    Text(text = label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                // The value is measured first and never cut; a long label gives way with an ellipsis.
                leadingLabel != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = leadingLabel, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(TvSpacing8))
                    val color = androidx.tv.material3.LocalContentColor.current
                    Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = color.copy(alpha = color.alpha * TvTextSecondaryAlpha))
                }
                else -> Text(text = label, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
            }
        },
        leadingContent = leadingIcon?.let { icon ->
            { Icon(painterResource(icon), contentDescription = null, Modifier.size(ListItemDefaults.IconSize)) }
        },
        overlineContent = overlineLabel?.let { text ->
            { Text(text = text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        },
        supportingContent = supportingLabel?.let { text ->
            {
                Text(
                    text = text,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = supportingTestTag?.let(Modifier::testTag) ?: Modifier,
                )
            }
        },
        trailingContent = {
            when {
                checked != null -> androidx.tv.material3.Switch(checked = checked, onCheckedChange = null, enabled = enabled,
                    // The row owns the toggle action and its state.
                    modifier = Modifier.clearAndSetSemantics { })
                radio -> androidx.tv.material3.RadioButton(selected = selected, onClick = null,
                    colors = androidx.tv.material3.RadioButtonDefaults.colors(
                        selectedColor = androidx.tv.material3.LocalContentColor.current,
                        unselectedColor = androidx.tv.material3.LocalContentColor.current))
                showChevron -> Icon(
                    painterResource(AppR.drawable.ic_keyboard_arrow_right),
                    contentDescription = null,
                )
                selected -> Icon(painterResource(AppR.drawable.ic_check), contentDescription = null)
                trailingLabel != null -> Text(text = trailingLabel, maxLines = 1, softWrap = false)
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .then(if (checked == null) Modifier else Modifier.semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            })
            .onPreviewKeyEvent { event ->
                if (event.key != endKey || !showChevron) {
                    false
                } else {
                    if (enabled && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        onClick()
                    }
                    true
                }
            },
    )
}

internal fun Modifier.containedFocus(
    requester: FocusRequester,
    orderedFocus: List<FocusRequester>,
    index: Int,
    headerFocus: FocusRequester? = null,
    lazy: Boolean = false,
): Modifier = focusRequester(requester).focusProperties {
    up = if (lazy && index > 0) FocusRequester.Default
        else orderedFocus.getOrNull(index - 1) ?: headerFocus ?: FocusRequester.Cancel
    down = if (lazy && index < orderedFocus.lastIndex) FocusRequester.Default
        else orderedFocus.getOrNull(index + 1) ?: FocusRequester.Cancel
    left = FocusRequester.Cancel
    right = FocusRequester.Cancel
}

@get:UnstableApi
private val UiTrack.stableKey: String
    get() {
        val format = group.getTrackFormat(trackIndexInGroup)
        val formatIdentity = format.id?.takeIf(String::isNotBlank)
            ?: "index-$trackIndexInGroup"
        return listOf(
            group.type.toString(),
            group.mediaTrackGroup.id,
            formatIdentity,
        ).joinToString(":")
    }

private fun UiTrack.toPlaybackOptionTrack(): PlaybackOptionTrack = PlaybackOptionTrack(
    key = stableKey,
    label = label,
    supportingLabel = secondaryLabel,
    selected = selected,
    headline = headline,
    overline = overline,
)

private val PlaybackOptionTrack.distinguishingSupportingLabel: String?
    get() {
        val distinguishingSuffix = headline.takeIf { it.length > 40 }?.takeLast(32)
        return listOfNotNull(distinguishingSuffix, supportingLabel)
            .distinct()
            .takeIf(List<String>::isNotEmpty)
            ?.joinToString(" • ")
    }
