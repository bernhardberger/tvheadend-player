package at.bernhardberger.tvhplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.recordingEndWatchLive
import at.bernhardberger.tvhplayer.core.toPlaybackStart
import at.bernhardberger.tvhplayer.core.withCurrentAdmission
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.FinishedRecording
import at.bernhardberger.tvhplayer.playback.RecordingEndOutcome
import at.bernhardberger.tvhplayer.playback.RecordingPlayNextPress
import at.bernhardberger.tvhplayer.ui.player.RecordingEndScreen
import at.bernhardberger.tvhplayer.ui.player.recordingEndDisplayOffers
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal data class RecordingEndSession(
    val route: RecordingPlayerKey,
    val session: CurrentSessionObservation,
    val ended: DvrEntry,
    val offers: List<RecordingEndOffer>,
    val finished: FinishedRecording,
)

@OptIn(ExperimentalTvheadendApi::class)
@Composable
internal fun RecordingEndRoute(
    end: RecordingEndSession,
    endState: MutableState<RecordingEndSession?>,
    startState: MutableState<Job?>,
    backStack: MutableList<AppNavKey>,
    session: TvheadendSession,
    runtime: AppPlaybackRuntime,
    scope: CoroutineScope,
    autoContinue: Boolean,
    shown: Boolean,
    suppressUntilUp: (Int) -> Unit,
    close: (RecordingEndSession) -> Unit,
) {
    var recordingEnd by endState
    var endStart by startState
    fun currentRecordings(observed: SessionObservation, candidates: List<RecordingEndOffer>, now: Instant) = candidates
        .filterIsInstance<RecordingEndOffer.Recording>().mapNotNull { offer ->
            observed.dvrEntry(offer.entry.id)?.let {
                offer.withCurrentAdmission(it, observed.recordingPlaybackAdmission(it), now)
            }
        }
    fun currentLive(observed: SessionObservation, now: Instant, recordings: List<RecordingEndOffer.Recording>) =
        observed.dvrEntry(end.ended.id)?.let { ended ->
            recordingEndWatchLive(ended, end.finished.reachedAt, recordings,
                observed::event, ended.channelId?.let { observed.eventAt(it, now) }, now)
        }?.takeIf { observed.channel(it.channelId) != null }
    fun available(observed: SessionObservation, candidates: List<RecordingEndOffer>, now: Instant): List<RecordingEndOffer> {
        if (observed.currentSession !== end.session) return emptyList()
        val recordings = currentRecordings(observed, candidates, now)
        return recordings + listOfNotNull(
            if (candidates.any { it is RecordingEndOffer.WatchLive }) currentLive(observed, now, recordings) else null,
        )
    }
    var displayed by remember(end.finished) {
        val observed = session.observation.value
        mutableStateOf(recordingEndDisplayOffers(available(observed, end.offers, runtime.recordingOffersNow()), observed))
    }
    LaunchedEffect(session, end) {
        session.observation.collectLatest { observed ->
            do {
                val now = runtime.recordingOffersNow()
                val offers = available(observed, end.offers, now)
                displayed = recordingEndDisplayOffers(offers, observed)
                // A listed recording can suppress Watch live until its airing ends,
                // even without another SDK observation.
                if (observed.currentSession !== end.session ||
                    end.offers.none { it is RecordingEndOffer.WatchLive } ||
                    currentLive(observed, now, emptyList()) == null) break
                delay(1_000L)
            } while (true)
        }
    }
    fun playOffer(first: RecordingEndOffer, automatic: Boolean) {
        val opening = recordingEnd?.takeIf { it.route == end.route } ?: return
        if (endStart != null) return
        fun sameOffer(first: RecordingEndOffer, second: RecordingEndOffer): Boolean = when (first) {
            is RecordingEndOffer.WatchLive -> (second as? RecordingEndOffer.WatchLive)?.channelId == first.channelId
            is RecordingEndOffer.Recording -> (second as? RecordingEndOffer.Recording)?.entry?.id == first.entry.id
        }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                var next: RecordingEndOffer? = first
                while (next != null) {
                    val offer = next
                    fun stillEligible(): Boolean = available(
                        session.observation.value, recordingEnd?.offers.orEmpty(), runtime.recordingOffersNow(),
                    ).any {
                        sameOffer(it, offer) && (offer !is RecordingEndOffer.Recording ||
                            (it as RecordingEndOffer.Recording).start == offer.start)
                    }
                    // The runtime holds the intent lock during this callback; don't reenter it.
                    val outcome = runtime.playRecordingEndOffer(opening.finished, offer, ::stillEligible) presented@{
                        if (recordingEnd?.finished !== opening.finished || backStack.lastOrNull() != end.route) {
                            return@presented false
                        }
                        recordingEnd = null
                        backStack.popNavigation()
                        backStack.pushTransient(when (offer) {
                            is RecordingEndOffer.Recording -> recordingPlayerKey(offer.entry.id, offer.start.toPlaybackStart())
                            is RecordingEndOffer.WatchLive -> LivePlayerKey(offer.channelId.value,
                                session.observation.value.channel(offer.channelId)?.name.orEmpty())
                        })
                        true
                    }
                    val currentEnd = recordingEnd?.takeIf { it.finished === opening.finished } ?: return@launch
                    if (backStack.lastOrNull() != end.route) return@launch
                    val remaining = currentEnd.offers.filterNot { sameOffer(it, offer) }
                    when (outcome) {
                        RecordingEndOutcome.PRESENTED -> return@launch
                        RecordingEndOutcome.SUPERSEDED -> { close(currentEnd); return@launch }
                        RecordingEndOutcome.STALE -> {
                            val current = available(session.observation.value, currentEnd.offers, runtime.recordingOffersNow())
                                .firstOrNull { sameOffer(it, offer) }
                            // A changed bookmark is still a valid card, but not the start the user saw.
                            if (current != null) return@launch
                            recordingEnd = currentEnd.copy(offers = remaining)
                        }
                        RecordingEndOutcome.FAILED -> recordingEnd = currentEnd.copy(offers = remaining)
                    }
                    next = if (automatic) {
                        available(session.observation.value, remaining, runtime.recordingOffersNow()).firstOrNull()
                    } else null
                }
            } finally {
                if (endStart === coroutineContext[Job]) endStart = null
            }
        }
        endStart = job
        job.start()
    }
    RecordingEndScreen(displayed,
        autoContinue = autoContinue && !end.finished.playNextDismissed,
        shown = shown, starting = endStart != null,
        suppressUntilUp = suppressUntilUp,
        onClose = { close(end) },
        onPlay = ::playOffer,
    )
}

internal fun launchRecordingPlayNext(
    destination: RecordingPlayerKey,
    press: RecordingPlayNextPress,
    onAccepted: () -> Unit,
    startState: MutableState<Pair<RecordingPlayerKey, Job>?>,
    backStack: MutableList<AppNavKey>,
    runtime: AppPlaybackRuntime,
    scope: CoroutineScope,
    shouldStopOriginInBrowse: () -> Boolean,
) {
    var playNextStart by startState
    if (backStack.lastOrNull() !== destination || playNextStart != null) return
    val job = scope.launch(start = CoroutineStart.LAZY) {
        try {
            runtime.playRecordingNext(press, shouldStopOriginInBrowse, onAccepted) swap@{ offer ->
                val index = backStack.indexOfLast { it === destination }
                if (index < 0) return@swap false
                backStack[index] = recordingPlayerKey(offer.entry.id, offer.start.toPlaybackStart())
                true
            }
        } finally {
            if (playNextStart?.first === destination) playNextStart = null
        }
    }
    playNextStart = destination to job
    job.start()
}
