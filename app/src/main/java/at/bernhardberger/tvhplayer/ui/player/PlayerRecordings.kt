package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.dvrSnapshotForDisplay
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.RecordingOpenAction
import at.bernhardberger.tvhplayer.core.offeredResumePosition
import at.bernhardberger.tvhplayer.core.recordingOpenAction
import at.bernhardberger.tvhplayer.playback.RecordingPlaybackSelection
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvTextColors
import at.bernhardberger.tvhplayer.ui.components.PlayerListPanelColumn
import at.bernhardberger.tvhplayer.ui.components.PlayerListPanelEmpty
import at.bernhardberger.tvhplayer.ui.components.PlayerListPanelHeader
import at.bernhardberger.tvhplayer.ui.components.PlayerListPanelRows
import at.bernhardberger.tvhplayer.ui.components.PlayerListTextKeyline
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.playerListRowFocus
import at.bernhardberger.tvhplayer.ui.components.rememberListEdgeBringIntoView
import at.bernhardberger.tvhplayer.ui.screens.RecordingPlaybackChoice
import at.bernhardberger.tvhplayer.ui.screens.recordings.RecordingListRow

@OptIn(ExperimentalTvheadendApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlayerRecordings(
    observation: SessionObservation,
    currentObservation: () -> SessionObservation,
    initialRecording: DvrEntryId?,
    nowSec: Long,
    installing: Boolean,
    onClose: () -> Unit,
    onCancelStart: () -> Boolean,
    onPlay: (RecordingPlaybackSelection, RecordingPlaybackStart, onFailure: () -> Unit) -> Unit,
) {
    val owner = observation.currentSession
    val snapshot = observation.dvrSnapshotForDisplay
    val entries = remember(snapshot) {
        snapshot?.entries.orEmpty().filter(::isPlayerRecording).sortedByDescending { it.start }
    }
    var choice by remember(owner) { mutableStateOf<DvrEntryId?>(null) }
    var focus by remember { mutableStateOf(initialRecording) }
    var focusedOnce by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val bringIntoView = rememberListEdgeBringIntoView(listState, 0.dp)
    val rowFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val selectedIndex = entries.indexOfFirst { it.id == focus }.coerceAtLeast(0)
    val selectedId = entries.getOrNull(selectedIndex)?.id
    var unavailable by remember(owner) { mutableStateOf<DvrEntryId?>(null) }
    val title = stringResource(R.string.nav_recordings)

    fun showUnavailable(id: DvrEntryId) {
        unavailable = id
        if (choice == id) {
            focusedOnce = false
            choice = null
        }
    }

    fun play(id: DvrEntryId, start: RecordingPlaybackStart? = null) {
        val latest = currentObservation()
        val entry = owner?.takeIf { latest.currentSession === it }?.let { latest.dvrEntry(id) }
            ?.takeIf(::isPlayerRecording)
        val action = recordingOpenAction(entry?.let(latest::recordingPlaybackAdmission))
        when {
            owner == null || entry == null || action == RecordingOpenAction.DETAILS -> showUnavailable(id)
            start != null -> onPlay(RecordingPlaybackSelection(owner, id), start) { showUnavailable(id) }
            action == RecordingOpenAction.RESUME_CHOICE -> choice = id
            else -> onPlay(RecordingPlaybackSelection(owner, id),
                if (action == RecordingOpenAction.RESUME) RecordingPlaybackStart.RESUME
                    else RecordingPlaybackStart.START_OVER,
            ) { showUnavailable(id) }
        }
    }

    PlayerListPanel(paneTitle = title, panelTag = "player-recordings-panel") {
        ProvideArtworkSession(owner, observation) {
            PlayerListPanelColumn(Modifier.focusProperties { onExit = { if (choice == null) cancelFocusChange() } }
                .focusGroup()) {
                PlayerListPanelHeader {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                val status = when {
                    owner == null -> R.string.connection_offline_badge
                    unavailable != null -> R.string.recording_notice_invalid_target
                    entries.isNotEmpty() -> null
                    observation.dvrState is DvrRepositoryState.Current -> R.string.recordings_empty
                    else -> R.string.recordings_loading
                }
                if (entries.isEmpty() && status != null) {
                    PlayerListPanelEmpty(stringResource(status), closeFocus, onClose)
                }
                if (entries.isNotEmpty()) {
                    status?.let {
                        Text(stringResource(it), Modifier.padding(horizontal = PlayerListTextKeyline)
                            .semantics { liveRegion = LiveRegionMode.Polite }, color = TvTextColors.secondary,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                        PlayerListPanelRows(listState, Modifier.weight(1f)) {
                            itemsIndexed(entries, key = { _, entry -> entry.id.value }) { index, entry ->
                                val channel = entry.channelId?.let(observation::channel)
                                RecordingListRow(
                                    entry = entry, piconPath = channel?.icon,
                                    resumePosition =
                                        offeredResumePosition(observation.recordingPlaybackAdmission(entry)),
                                    selected = false, focusTarget = index == selectedIndex, selectedFocus = rowFocus,
                                    modifier = Modifier.playerListRowFocus(index, entries.lastIndex),
                                    onFocused = { focus = entry.id },
                                    onClick = {
                                        focus = entry.id
                                        unavailable = null
                                        play(entry.id)
                                    },
                                    playbackOnly = true, channelName = channel?.name ?: entry.channelName,
                                    recordingRule = null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(choice, selectedId) {
        if (choice != null || (selectedId != null && focusedOnce && focus == selectedId)) return@LaunchedEffect
        if (selectedId != null) listState.scrollToItem(selectedIndex)
        withFrameNanos { }
        if (selectedId == null) {
            focusedOnce = false
            closeFocus.requestFocus()
        } else if (rowFocus.requestFocus()) focusedOnce = true
    }
    val choiceEntry = entries.firstOrNull { it.id == choice }
    val admission = choiceEntry?.let(observation::recordingPlaybackAdmission)
    if (choiceEntry != null && recordingOpenAction(admission) == RecordingOpenAction.RESUME_CHOICE) {
        RegisterPlayerModal(backEnabled = !installing, identity = choiceEntry.id)
        RecordingPlaybackChoice(choiceEntry, admission, observation,
            choiceEntry.channelId?.let(observation::channel), nowSec,
            onPlay = { play(choiceEntry.id, it) }, onClose = {
                if (onCancelStart()) {
                    focusedOnce = false
                    choice = null
                }
            },
            backEnabled = !installing,
        )
    } else if (choice != null && !installing) {
        LaunchedEffect(choice) {
            onCancelStart()
            focusedOnce = false
            choice = null
        }
    }
}

private fun isPlayerRecording(entry: DvrEntry): Boolean =
    entry.state == DvrEntryState.COMPLETED || entry.state == DvrEntryState.RECORDING
