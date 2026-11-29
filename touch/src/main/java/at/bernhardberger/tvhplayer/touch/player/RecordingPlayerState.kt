package at.bernhardberger.tvhplayer.touch.player

import androidx.compose.runtime.State
import androidx.compose.ui.graphics.painter.Painter
import at.bernhardberger.tvhplayer.core.RecordingMark
import at.bernhardberger.tvhplayer.core.recordingBarEnd
import at.bernhardberger.tvhplayer.core.recordingMarkStops
import at.bernhardberger.tvhplayer.playback.RecordingSkipAction
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.touch.channels.ChannelRow
import at.bernhardberger.tvhplayer.touch.guide.ProgramDetails
import at.bernhardberger.tvhplayer.touch.recordings.RecordingClock
import at.bernhardberger.tvhplayer.touch.recordings.RecordingItem

/** The properties used by the same picture, transport and menus in both faces. */
internal sealed interface PlayerFaceState {
    val key: String
    val channel: ChannelRow
    val frame: Painter?
    val status: LivePlayerStatus
    val paused: Boolean
    val brightness: Float
    val tracks: PlayerTracks
    val options: PlaybackOptions
    val offered: Set<PlayerControl>
    val seekable: Boolean
    val canSkipBack: Boolean
    val canSkipForward: Boolean
    val availableSkipBackSeconds: Int
    val availableSkipForwardSeconds: Int
}

internal data class RecordingPlayerState(
    override val key: String,
    override val channel: ChannelRow,
    val title: String,
    val episode: String?,
    val artwork: Painter?,
    /** Localized date of the recording, and a formatted wall clock for its projected finish. */
    val recordedOn: String,
    val endsAt: String?,
    override val frame: Painter?,
    val durationMs: Long,
    val positionMs: State<Long>,
    val marks: List<RecordingMark> = emptyList(),
    val adBreakSetting: AdBreakMode = AdBreakMode.ASK,
    val adBreakPick: AdBreakMode? = null,
    override val status: LivePlayerStatus = LivePlayerStatus.Playing,
    override val paused: Boolean = false,
    override val brightness: Float = 0.62f,
    override val tracks: PlayerTracks = PlayerTracks(),
    override val options: PlaybackOptions = PlaybackOptions(),
    override val offered: Set<PlayerControl> = setOf(
        PlayerControl.Timeshift, PlayerControl.Audio, PlayerControl.Subtitles, PlayerControl.Settings,
        PlayerControl.Info, PlayerControl.PictureInPicture, PlayerControl.FullScreen, PlayerControl.Markers,
    ),
    val buffering: Boolean = false,
    val programMarks: List<RecordingMark> = emptyList(),
    val skipPrompt: RecordingSkipAction? = null,
    val controlsSkip: RecordingSkipAction? = null,
    val markerRevision: Long? = null,
    val displayDurationMs: Long = durationMs,
    val growing: Boolean = false,
    val artworkModel: Any? = null,
    val failureDetail: String? = null,
    val info: RecordingPlayerInfo? = null,
    val hasAdBreakOptions: Boolean = true,
) : PlayerFaceState {
    val stops = recordingMarkStops(marks, durationMs)
    val hasMarkers get() = PlayerControl.Markers in offered && stops.isNotEmpty()
    override val seekable get() = durationMs > 0
    override val canSkipBack get() = seekable && positionMs.value > 0L
    override val canSkipForward get() =
        seekable && (!growing || recordingBarEnd(positionMs.value, durationMs, growing)?.atLive == false)
    override val availableSkipBackSeconds get() =
        if (seekable) remainingSeconds(positionMs.value.coerceIn(0L, durationMs)) else 0
    override val availableSkipForwardSeconds get() =
        if (canSkipForward) remainingSeconds((durationMs - positionMs.value).coerceAtLeast(0L)) else 0
}

private fun remainingSeconds(ms: Long): Int =
    if (ms <= 0L) 0 else (ms / MS_PER_SECOND).toInt().coerceAtLeast(1)

/** The recording's Details and any EPG metadata supplied for it. */
internal data class RecordingPlayerInfo(
    val item: RecordingItem,
    val clock: RecordingClock,
    val program: ProgramDetails? = null,
    val airingDetails: Map<String, ProgramDetails> = emptyMap(),
    val credits: List<Pair<String, List<String>>> = emptyList(),
)
