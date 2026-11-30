package at.bernhardberger.tvhplayer.touch.player

import android.content.res.Resources
import android.os.SystemClock
import android.view.Window
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.media3.common.util.UnstableApi
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.GrowingTimelineDisplayEnd
import at.bernhardberger.tvhplayer.core.RecordingMark
import at.bernhardberger.tvhplayer.core.RecordingTimelinePresentation
import at.bernhardberger.tvhplayer.core.SeekbarRange
import at.bernhardberger.tvhplayer.core.recordingTimelinePresentation
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection
import at.bernhardberger.tvhplayer.playback.RecordingSkipAction
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.touch.recordings.RecordingClock
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsTexts
import at.bernhardberger.tvhplayer.touch.recordings.dayText
import at.bernhardberger.tvhplayer.touch.recordings.recordingDay
import at.bernhardberger.tvhplayer.touch.recordings.recordingsTexts
import at.bernhardberger.tvhplayer.touch.ui.ArtworkModels
import at.bernhardberger.tvhplayer.touch.ui.LocalFrameNotices
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.touch.ui.rememberStandalonePicture
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.ui.common.programmeCreditFacts
import java.io.IOException
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import at.bernhardberger.tvhplayer.presentation.R as SharedR

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvheadendApi::class)
@Composable
internal fun RecordingPlayback(
    route: RecordingRoute, runtime: AppPlaybackRuntime, session: TvheadendSession, settings: PlayerSettingsStore,
    artwork: ArtworkModels, pictureWindow: PlayerWindow, window: Window,
    navigate: (LeaveTrigger) -> Unit, fullScreen: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    val now = rememberMinuteNow()
    val observation by session.observation.collectAsStateWithLifecycle()
    val texts = remember(context, locale, observation.dvrConfigurationsState) {
        recordingsTexts(context, locale, observation)
    }
    val active by runtime.activeTarget.collectAsStateWithLifecycle()
    val playback by runtime.state.collectAsStateWithLifecycle()
    val selection by runtime.recordingSelection.collectAsStateWithLifecycle()
    val admission by runtime.recordingAdmission.collectAsStateWithLifecycle()
    val failure by runtime.recordingPlaybackFailure.collectAsStateWithLifecycle()
    val video by runtime.videoPresentation.collectAsStateWithLifecycle()
    val inWindow by pictureWindow.inWindow.collectAsStateWithLifecycle()
    val windowAvailable by pictureWindow.available.collectAsStateWithLifecycle()
    val playWhenReady by rememberPlayWhenReady(runtime.player)
    val shown = remember(route.id) { mutableStateOf(true) }
    val brightness = remember { BrightnessHolder(brightnessSlider(systemBrightness(context))) }
    val target = AppPlaybackTarget.Recording(route.id)
    val owned = selection?.takeIf { it.recordingId == route.id && it.currentSession === observation.currentSession }
    val ownedAdmission = admission.takeIf { owned != null }
    val installed = ownsRecordingPlayback(target, active, selection, observation)
    val ownedPlayback = playback.takeIf {
        installed || owned != null && (it as? AppPlaybackState.Failed)?.target == target
    } ?: AppPlaybackState.Starting
    val growing = recordingIsCurrentlyGrowing(observation, owned, ownedAdmission)
    val samples = remember(video.epoch, route.id) { RecordingSamples() }
    SampleRecording(runtime, samples, installed, growing, shown, fastAllowed = playWhenReady && !inWindow)
    val timeline = recordingTimelinePresentation(0L, samples.durationMs, growing, samples.displayMs)
    val clock = remember(now, zone, locale) {
        RecordingClock(now.toJavaInstant(), zone, locale) { formatClock(it, locale) }
    }
    val info = remember(observation, route.id, ownedAdmission, clock, texts, resources) {
        recordingPlaybackInfo(observation, route.id, ownedAdmission, clock, texts, resources)
    }
    val recordedOn = info?.item?.start?.let {
        joinParts(listOf(dayText(recordingDay(it, clock)), clock.time(it.atZone(zone))))
    }.orEmpty()
    val markers = recordingMarkerPresentation(runtime, installed)
    val adBreaks = recordingAdBreakChoice(settings, route.id)
    val menus = rememberPlayerOptions(runtime, settings, target, installed) { observation.dvrEntry(it)?.channelId }
    val face = recordingPlayerState(
        target, observation, ownedPlayback, ownedAdmission, timeline, samples.position, markers.marks, markers.revision,
        markers.prompt, markers.controlsSkip, adBreaks.default, adBreaks.selected, playWhenReady, now, { recordedOn },
        { formatClock(it.toJavaInstant().atZone(zone), locale) }, texts.episode, texts.noChannel,
        stringResource(SharedR.string.recordings_title), menus.tracks, menus.options, menus.offered, brightness.value,
        windowAvailable, artwork, failure.takeIf { owned != null }, info,
    ).copy(growing = growing)
    RecordingPlaybackFace(
        face, menus, owned, runtime, session, pictureWindow, installed && video.visible, inWindow, timeline, samples,
        navigate, fullScreen,
        onControlsShown = remember(shown) { { shown.value = it } },
        onBrightness = remember(brightness, window) { { brightness.value = it; applyBrightness(window, it) } },
        onAdBreakMode = { if (face.hasAdBreakOptions) adBreaks.set(it) },
    )
}

private fun recordingPlaybackInfo(
    observation: SessionObservation,
    id: DvrEntryId,
    admission: RecordingPlaybackAdmission?,
    clock: RecordingClock,
    texts: RecordingsTexts,
    resources: Resources,
): RecordingPlayerInfo? = observation.dvrEntry(id)?.let { entry ->
    recordingPlayerInfo(entry, admission, clock, texts).copy(
        credits = programmeCreditFacts(entry.eventId?.let(observation::event), resources),
    )
}

private data class RecordingAdBreakChoice(
    val default: AdBreakMode,
    val selected: AdBreakMode?,
    val set: (AdBreakMode?) -> Unit,
)

private data class RecordingMarkerPresentation(
    val marks: List<RecordingMark>,
    val revision: Long?,
    val prompt: RecordingSkipAction?,
    val controlsSkip: RecordingSkipAction?,
)

@Composable
private fun recordingMarkerPresentation(runtime: AppPlaybackRuntime, installed: Boolean): RecordingMarkerPresentation {
    if (!installed) return RecordingMarkerPresentation(emptyList(), null, null, null)
    val marks by runtime.recordingMarks.collectAsStateWithLifecycle()
    val revision by runtime.recordingMarkerRevision.collectAsStateWithLifecycle()
    val prompt by runtime.recordingSkipPrompt.collectAsStateWithLifecycle()
    val controlsSkip by runtime.recordingControlsSkip.collectAsStateWithLifecycle()
    return RecordingMarkerPresentation(marks, revision, prompt, controlsSkip)
}

@Composable
private fun recordingAdBreakChoice(settings: PlayerSettingsStore, id: DvrEntryId): RecordingAdBreakChoice {
    val choices by settings.recordingAdBreaks.choices.collectAsStateWithLifecycle(null)
    val defaultMode by remember(settings) { settings.playerSettings.map { it.adBreakMode } }
        .collectAsStateWithLifecycle(AdBreakMode.ASK)
    val scope = rememberCoroutineScope()
    val rendered = choices
    return RecordingAdBreakChoice(defaultMode, rendered?.get(id.value)) { mode ->
        if (rendered != null) scope.launch { setRecordingAdBreakMode(settings, rendered.profile, id.value, mode) }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun RecordingPlaybackFace(
    face: RecordingPlayerState,
    menus: PlayerOptions,
    owned: RecordingPlaybackSelection?,
    runtime: AppPlaybackRuntime,
    session: TvheadendSession,
    pictureWindow: PlayerWindow,
    videoVisible: Boolean,
    inWindow: Boolean,
    timeline: RecordingTimelinePresentation,
    samples: RecordingSamples,
    navigate: (LeaveTrigger) -> Unit,
    fullScreen: () -> Unit,
    onControlsShown: (Boolean) -> Unit,
    onBrightness: (Float) -> Unit,
    onAdBreakMode: (AdBreakMode?) -> Unit,
) {
    val picture = rememberStandalonePicture(face.artwork, face.artworkModel)
    SideEffect { pictureWindow.mode = menus.aspect }
    fun ownsPlayback(): Boolean =
        owned != null && runtime.activeTarget.value == AppPlaybackTarget.Recording(owned.recordingId) &&
            runtime.recordingSelection.value == owned &&
            session.observation.value.currentSession === owned.currentSession
    PlayerScreen(
        face.copy(artwork = picture),
        onAction = { action ->
            when (action) {
                PlayerAction.Back -> navigate(LeaveTrigger.Back)
                PlayerAction.PictureInPicture -> navigate(LeaveTrigger.WindowButton)
                PlayerAction.FullScreen -> fullScreen()
                else -> if (ownsPlayback()) runtime.recordingAction(timeline, action, samples)
            }
        },
        onSeek = {
            if (ownsPlayback()) recordingDragMove(timeline.at(0L), it)?.let { move ->
                samples.noteSeek(move.positionMs)
                runtime.seekTo(move.positionMs)
            }
        },
        onBrightness = onBrightness,
        onChoice = {
            if (ownsPlayback() && !menus.choose(it)) runtime.recordingChoice(it, samples, onAdBreakMode)
        },
        video = remember(runtime.player, videoVisible, menus.aspect, menus.scaling, menus.splitCompare) {
            {
                TouchVideoSurface(
                    runtime.player, videoVisible, it, pictureWindow::attach, menus.aspect,
                    scaling = menus.scaling, splitCompare = menus.splitCompare,
                )
            }
        },
        onControlsShown = onControlsShown, inWindow = inWindow, hideAfterMs = rememberControlsTimeout(),
        progressing = rememberPlayerProgressing(runtime.player).value, notices = LocalFrameNotices.current,
    )
}

private fun AppPlaybackRuntime.recordingChoice(
    choice: PlayerChoice,
    samples: RecordingSamples,
    onAdBreakMode: (AdBreakMode?) -> Unit,
) {
    when (choice) {
        is RecordingMove.Marker -> {
            samples.noteSeek(choice.positionMs)
            seekRecordingMarker(choice.positionMs, choice.expectedRevision, choice.programMarks)
        }
        is RecordingSkipChoice.Accept -> {
            samples.wake()
            skipRecordingAdBreak(choice.action, choice.fromControls)
        }
        is RecordingSkipChoice.Dismiss -> dismissRecordingSkipPrompt(choice.action)
        is PlayerChoice.AdBreaks -> onAdBreakMode(choice.mode)
        else -> Unit
    }
}

private suspend fun setRecordingAdBreakMode(
    settings: PlayerSettingsStore,
    profile: String?,
    recordingId: Long,
    mode: AdBreakMode?,
) {
    try {
        settings.recordingAdBreaks.set(profile, recordingId, mode)
    } catch (_: IOException) {
        // Leave the selection as read from the store.
    }
}

@OptIn(UnstableApi::class)
private fun AppPlaybackRuntime.recordingAction(
    timeline: RecordingTimelinePresentation,
    action: PlayerAction,
    samples: RecordingSamples,
) {
    if (action == PlayerAction.TogglePlay) {
        if (player.playWhenReady) pause() else play()
        samples.wake()
    } else {
        recordingSkipMove(timeline.at(player.currentPosition), action, samples.stackedTargetMs)?.let {
            samples.noteSeek(it.positionMs)
            seekTo(it.positionMs)
        }
    }
}

private fun RecordingTimelinePresentation.at(positionMs: Long): SeekbarRange? =
    (this as? RecordingTimelinePresentation.Seekable)?.range?.let {
        it.copy(positionMs = positionMs.coerceIn(it.startMs, it.endMs))
    }

@kotlin.OptIn(ExperimentalTvheadendApi::class)
// Matches the TV's currentRecordingIsGrowing: the installed admission alone can outlive recording.
internal fun recordingIsCurrentlyGrowing(
    observation: SessionObservation,
    selection: RecordingPlaybackSelection?,
    admission: RecordingPlaybackAdmission?,
): Boolean = admission is RecordingPlaybackAdmission.Growing && selection != null &&
    observation.currentSession === selection.currentSession &&
    observation.dvrEntry(selection.recordingId)?.let(observation::recordingPlaybackAdmission) is
    RecordingPlaybackAdmission.Growing

private class RecordingSamples {
    private val positionMs = mutableLongStateOf(0L)
    val position: State<Long> get() = positionMs
    var durationMs by mutableStateOf<Long?>(null)
        private set
    var displayMs by mutableStateOf<Long?>(null)
        private set
    private val display = GrowingTimelineDisplayEnd()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var pendingTargetMs: Long? = null
    private var pendingUntilMs = 0L

    val stackedTargetMs: Long? get() = pendingTargetMs
    val settling: Boolean get() = pendingTargetMs != null

    fun noteSeek(targetMs: Long) {
        val clamped = durationMs?.let { targetMs.coerceIn(0L, it) } ?: targetMs.coerceAtLeast(0L)
        pendingTargetMs = clamped
        pendingUntilMs = SystemClock.elapsedRealtime() + RECORDING_SETTLE_TIMEOUT_MS
        positionMs.longValue = clamped
        wake.trySend(Unit)
    }

    fun wake() {
        wake.trySend(Unit)
    }

    suspend fun awaitWake(timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) { wake.receive() }
    }

    fun update(position: Long, duration: Long, growing: Boolean) {
        val pending = pendingTargetMs
        if (pending != null &&
            (abs(position - pending) <= RECORDING_SETTLE_TOLERANCE_MS ||
                SystemClock.elapsedRealtime() >= pendingUntilMs)
        ) {
            pendingTargetMs = null
        }
        positionMs.longValue = (pendingTargetMs ?: position).coerceAtLeast(0L)
        durationMs = duration.takeIf { it > 0 }
        displayMs = display.update(duration.coerceAtLeast(0L), SystemClock.elapsedRealtime(), growing)
            .takeIf { it > 0 }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SampleRecording(
    runtime: AppPlaybackRuntime,
    samples: RecordingSamples,
    installed: Boolean,
    growing: Boolean,
    shown: State<Boolean>,
    fastAllowed: Boolean,
) {
    val player = runtime.player
    val fast = fastAllowed && shown.value
    LaunchedEffect(samples, installed, growing, fast) {
        while (installed) {
            samples.update(player.currentPosition, player.duration, growing)
            samples.awaitWake(if (fast || samples.settling) ACTIVE_SAMPLE_MS else IDLE_SAMPLE_MS)
        }
    }
}

private const val ACTIVE_SAMPLE_MS = 250L
private const val IDLE_SAMPLE_MS = 1_000L
private const val RECORDING_SETTLE_TIMEOUT_MS = 1_500L
private const val RECORDING_SETTLE_TOLERANCE_MS = 1_000L
