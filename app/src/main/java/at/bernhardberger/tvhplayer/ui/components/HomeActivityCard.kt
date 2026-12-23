package at.bernhardberger.tvhplayer.ui.components

import at.bernhardberger.tvhplayer.images.ProgrammeArtworkMode

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.Icon
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.programmeArtworkModel
import at.bernhardberger.tvhplayer.core.programmeBackdrop
import at.bernhardberger.tvhplayer.core.recordingBackdrop
import at.bernhardberger.tvhplayer.core.recordingElapsedProgress
import at.bernhardberger.tvhplayer.core.visibleChannelNumber
import at.bernhardberger.tvhplayer.ui.TvCardProgressStripHeight
import at.bernhardberger.tvhplayer.ui.TvLogoPlateColor
import at.bernhardberger.tvhplayer.ui.TvSurfaceColors
import at.bernhardberger.tvhplayer.ui.TvTextColors
import at.bernhardberger.tvhplayer.ui.common.formatHm
import at.bernhardberger.tvhplayer.ui.common.formatRecordedDuration
import at.bernhardberger.tvhplayer.ui.common.formatTimeInterval
import at.bernhardberger.tvhplayer.ui.common.isRunning
import at.bernhardberger.tvhplayer.ui.player.playerMinutesLeft
import coil3.compose.AsyncImage
import kotlin.math.ceil

/**
 * Home's current-activity card: a half-width 16:9 feature card with the programme's picture under a
 * bottom scrim, the channel plate, the title, the times and the on-air progress line, as in the
 * approved mockup. One card per activity item; the row never stretches it.
 */
@Composable
internal fun HomeActivityCard(
    channel: Channel?,
    event: EpgEvent?,
    entry: DvrEntry?,
    playing: Boolean,
    nowSec: Long,
    width: Dp,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    playingRecording: Boolean = false,
) {
    val contextMenu = rememberBrowseContextMenuTrigger(onLongClick, menuKey = true)
    val running = event?.takeIf { it.isRunning(nowSec) }
    val recordingOnly = !playing && entry != null
    val recordingNow = entry?.state == DvrEntryState.RECORDING || entry?.state == DvrEntryState.RECORDING_ERROR
    val playback = when {
        !playing -> ChannelPlaybackIndicator.NONE
        playingRecording -> watchingIndicator(entry?.id)
        else -> channelWatchingIndicator(channel?.id)
    }
    val playbackLabel = when {
        playback == ChannelPlaybackIndicator.PAUSED -> stringResource(R.string.player_paused)
        playback == ChannelPlaybackIndicator.TUNING -> stringResource(R.string.loading)
        playingRecording -> stringResource(R.string.home_back_to_recording)
        playing -> stringResource(R.string.home_activity_watching_live)
        else -> null
    }
    val viewer = if (playingRecording) recordingViewerPosition(entry?.id) else null
    val session = LocalArtworkContext.current.currentSession
    val artwork = rememberProgrammePicture((if (recordingOnly) entry?.let(::recordingBackdrop)
        else running?.let(::programmeBackdrop) ?: entry?.let(::recordingBackdrop))?.takeIf { session != null })
    val image = artwork.image
    val icon = channel?.icon
    val model = remember(session, image) { image?.let { programmeArtworkModel(it, session) } }
    val load = rememberPictureLoad(model, artwork, image)
    val request = rememberProgrammeImageRequest(model, mode = ProgrammeArtworkMode.TITLE_CARD)
    val pictured = model != null && !load.failed
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring = rememberCardFocusRing(interaction)
    // The current programme gives the title; a bare running entry shows its own text without EPG.
    val title = (if (recordingOnly) entry?.title else running?.title ?: entry?.title)?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.no_epg)
    val channelLabel = channel?.let { channelTitleText(it.visibleChannelNumber, it.name.orEmpty()) }
        ?: entry?.channelName.orEmpty()
    Card(
        onClick = onClick,
        onLongClick = contextMenu.onLongClick,
        interactionSource = interaction,
        modifier = modifier
            .returnToFullScreenAction(playing)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(playbackLabel, description).joinToString(", ")
            }
            .cardFocusRing(ring, MaterialTheme.colorScheme.onSurface)
            .width(width)
            .aspectRatio(16f / 9f)
            .then(contextMenu.modifier),
        colors = CardDefaults.colors(containerColor = TvSurfaceColors.containerLowest),
        glow = artworkCardGlow(image, icon, interaction),
        scale = EmbeddedProgressCardScale,
        border = embeddedProgressCardBorder(),
    ) {
        Box(Modifier.fillMaxSize()) {
            // The channel's logo on its ambient fill, until and unless the programme's picture covers it.
            if (load.needsFallback && channel != null) {
                ChannelAccentFill(rememberChannelAccentTarget(icon, channel.id), Modifier.fillMaxSize())
                if (icon != null) PiconBox(
                    icon,
                    Modifier.align(Alignment.TopEnd)
                        .padding(12.dp)
                        .size(width * 0.55f, width * 0.4f)
                        .graphicsLayer {
                            alpha = 0.28f
                        },
                    ground = null,
                    placeholders = false,
                )
            }
            if (pictured) {
                AsyncImage(
                    request,
                    null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = load::onSuccess,
                    onError = { load.onError(artwork, image) },
                )
            }
            // The scrim carries the labels; the picture stays readable above it.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.3f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.9f),
                    ),
                ),
            )
            if (playback != ChannelPlaybackIndicator.NONE || entry != null) {
                Row(
                    Modifier.align(if (pictured) Alignment.TopEnd else Alignment.TopStart).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (playback != ChannelPlaybackIndicator.NONE) {
                        Box(
                            Modifier
                                .background(TvLogoPlateColor, MaterialTheme.shapes.extraSmall)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            androidx.compose.runtime.CompositionLocalProvider(
                                LocalContentColor provides TvTextColors.primary,
                            ) {
                                ChannelPlaybackMarker(playback, announceState = false)
                            }
                        }
                    }
                    if (recordingNow) entry?.let {
                        Box(Modifier.clearAndSetSemantics {}) { RecordingBadge(it.state, rule = it.rule) }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp).mutedTextPastRowStart(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ProgrammeEyebrow(picon = icon, text = channelLabel, modifier = Modifier.fillMaxWidth())
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TvTextColors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // Only this last row shares its width with the action hint; the title above keeps the full card.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val timesLine = if (playingRecording && viewer?.fraction != null) {
                        playerMinutesLeft(((viewer.durationMs - viewer.positionMs).coerceAtLeast(0L) + 59_999L).div(60_000L).toInt())
                    } else activityTimesLine(event, entry, playing, nowSec)
                    Text(
                        timesLine,
                        Modifier.weight(1f).alignBy(LastBaseline),
                        style = MaterialTheme.typography.labelMedium,
                        color = TvTextColors.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.alignBy(LastBaseline),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val hintColor = if (focused) TvTextColors.primary else TvTextColors.secondary
                        Icon(painterResource(if (playing) AppR.drawable.ic_fullscreen else AppR.drawable.ic_play_arrow),
                            contentDescription = null, modifier = Modifier.size(18.dp), tint = hintColor)
                        Text(stringResource(when {
                            !playing -> R.string.watch
                            playingRecording -> R.string.home_back_to_recording
                            else -> R.string.home_back_to_live_tv
                        }),
                            style = MaterialTheme.typography.labelMedium, color = hintColor, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val progress = if (playingRecording) viewer?.fraction else if (recordingOnly) {
                entry?.let { recordingElapsedProgress(it, nowSec) }
            } else running?.let { programmeProgress(it, nowSec) }
            // The strip follows the viewer when Home's resident channel plays this programme, as
            // Channels' cards do; colour follows the watching-progress locals.
            if (progress != null) {
                ProgressStrip(
                    progress,
                    Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                    color = progressColor(playingRecording || !recordingOnly && running?.let { watchingIndicator(it, nowSec).isPlayingItem } == true,
                        recording = recordingNow),
                    height = TvCardProgressStripHeight,
                )
            }
        }
    }
}

/** "18:58–21:05 • N min left" for the running programme, else the entry's schedule. */
@Composable
private fun activityTimesLine(event: EpgEvent?, entry: DvrEntry?, playing: Boolean, nowSec: Long): String {
    val recordingOnly = !playing && entry != null
    val start = if (recordingOnly) entry?.start?.epochSeconds else event?.start?.epochSeconds ?: entry?.start?.epochSeconds
    val stop = if (recordingOnly) entry?.stop?.epochSeconds else event?.stop?.epochSeconds ?: entry?.stop?.epochSeconds
    if (recordingOnly && start != null && nowSec < start) {
        return stringResource(R.string.home_recording_starts_at, formatHm(start))
    }
    val range = when {
        start != null && stop != null -> formatTimeInterval(start, stop)
        start != null -> formatHm(start)
        else -> return ""
    }
    // A playing recording resumes where it was left; a programme that is still on air counts down.
    val minutesLeft = stop
        ?.takeIf { (recordingOnly || event != null) && it > nowSec }
        ?.let { ceil((it - nowSec) / 60.0).toLong() }
    val left = minutesLeft?.let { minutes ->
        stringResource(
            R.string.player_minutes_left,
            formatRecordedDuration(minutes * 60L, LocalContext.current.resources),
        )
    }
    return listOfNotNull(range, left).joinToString(" • ")
}
