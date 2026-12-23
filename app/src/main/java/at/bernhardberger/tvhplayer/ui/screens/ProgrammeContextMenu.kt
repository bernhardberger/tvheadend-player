package at.bernhardberger.tvhplayer.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvhplayer.core.*
import at.bernhardberger.tvhplayer.ui.common.isRunning
import at.bernhardberger.tvhplayer.ui.common.progress
import at.bernhardberger.tvhplayer.ui.common.programmeEpisodeLine
import at.bernhardberger.tvhplayer.ui.components.*

/** One programme menu for the opening programme and every related airing. */
@OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)
@Composable
internal fun ProgrammeContextMenu(
    event: EpgEvent,
    channel: Channel?,
    recording: DvrEntry?,
    nowSec: Long,
    canModify: Boolean,
    currentSession: CurrentSessionObservation?,
    observation: SessionObservation,
    canPlayRecording: Boolean,
    onAction: (EpgEvent, BrowseContextAction) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    simpleMode: Boolean = false,
    simpleShowGuide: Boolean = false,
    simpleRecordings: Boolean = false,
) {
    // The recording plays only as details would play it: admitted, with a session and a player route.
    val admission = recording?.takeIf { canPlayRecording && currentSession != null }
        ?.let(observation::recordingPlaybackAdmission)
    // Continue watching and Watch live are decided as on the details page.
    val actions = channelContextActions(event, nowSec, recording, admission, canModify,
        playing = currentSession != null && programmeWatched(event, nowSec),
        behindLive = currentSession != null && programmeBehindLive(event))
    val indicator = watchingIndicator(event, nowSec)
    val showGuide = BrowseContextAction.SHOW_GUIDE in programmeDetailsActions(event, nowSec, recording, null,
        canModify, channel != null && currentSession != null)
    BrowseContextMenu(
        title = event.title.orEmpty(),
        channel = channelTitleText(channel?.number, channel?.name.orEmpty()),
        episode = programmeEpisodeLine(event.episode, event.subtitle, LocalContext.current.resources),
        time = programmeAiringTime(event, nowSec),
        summary = event.summary?.takeIf(String::isNotBlank) ?: event.description.orEmpty(),
        actions = if (simpleMode) {
            programmeDetailsActions(event, nowSec, recording, null, canModify, channel != null,
                liveProgramme = observation.event(event.id) != null,
                simpleMode = true, simpleShowGuide = simpleShowGuide, simpleRecordings = simpleRecordings) +
                BrowseContextAction.DETAILS
        } else actions.filter { it != BrowseContextAction.SHOW_GUIDE } +
            listOfNotNull(BrowseContextAction.SHOW_GUIDE.takeIf { showGuide }),
        watchChannel = !event.isRunning(nowSec), programDetailsLabel = true,
        modifier = modifier, onAction = { onAction(event, it) }, onClose = onClose, backEnabled = backEnabled,
        recordingState = recording?.state,
        recordingRule = recording?.rule,
        playbackIndicator = channelWatchingIndicator(event.channelId),
        artwork = {
            // The menu shows its pictures with the session it was opened with.
            ProvideArtworkSession(currentSession, observation) {
                val still = rememberProgrammePicture(programmeStill(event))
                ProgrammeArtwork(still.image, channel?.icon, programmeProgress(event, nowSec),
                    Modifier.fillMaxSize().testTag(if (still.image != null && currentSession != null)
                        "browse-context-artwork" else "browse-context-picon"),
                    plateModifier = Modifier.testTag("browse-context-plate"),
                    progressModifier = Modifier.testTag("browse-context-progress"),
                    progressColor = progressColor(indicator.isPlayingItem, recording?.let(::recordingIsRunning) == true),
                    pictureLoad = still)
            }
        },
    )
}
