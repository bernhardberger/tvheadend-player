package at.bernhardberger.tvhplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.recordingEndWatchLive
import at.bernhardberger.tvhplayer.core.toPlaybackStart
import at.bernhardberger.tvhplayer.core.withCurrentAdmission
import at.bernhardberger.tvhplayer.playback.AppPlaybackRuntime
import at.bernhardberger.tvhplayer.playback.RecordingEndOutcome
import at.bernhardberger.tvhplayer.playback.RecordingPlayNextPress
import at.bernhardberger.tvhplayer.ui.player.RecordingEndDisplayOffer
import at.bernhardberger.tvhplayer.ui.player.RecordingEndScreen
import at.bernhardberger.tvhplayer.ui.player.recordingEndDisplayOffers
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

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
    val displayed = rememberRecordingEndDisplay(end, session, runtime, endStart != null)
    fun playOffer(first: RecordingEndOffer, automatic: Boolean) {
        val opening = recordingEnd?.takeIf { it.route == end.route } ?: return
        if (endStart != null) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                playRecordingEndOffers(opening, endState, backStack, session, runtime, close, first, automatic)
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

@OptIn(ExperimentalTvheadendApi::class)
private fun currentRecordings(observed: SessionObservation, candidates: List<RecordingEndOffer>, now: Instant) =
    candidates.filterIsInstance<RecordingEndOffer.Recording>().mapNotNull { offer ->
        observed.dvrEntry(offer.entry.id)?.let {
            offer.withCurrentAdmission(it, observed.recordingPlaybackAdmission(it), now)
        }
    }
private fun RecordingEndSession.currentLive(
    observed: SessionObservation, now: Instant, recordings: List<RecordingEndOffer.Recording>,
) =
    observed.dvrEntry(ended.id)?.let { ended ->
        recordingEndWatchLive(ended, finished.reachedAt, recordings,
            observed::event, ended.channelId?.let { observed.eventAt(it, now) }, now)
    }?.takeIf { observed.channel(it.channelId) != null }
private fun RecordingEndSession.available(
    observed: SessionObservation, candidates: List<RecordingEndOffer>, now: Instant,
): List<RecordingEndOffer> {
    if (observed.currentSession !== session) return emptyList()
    val recordings = currentRecordings(observed, candidates, now)
    return recordings + listOfNotNull(if (liveFailed) null else currentLive(observed, now, recordings))
}

private fun sameOffer(first: RecordingEndOffer, second: RecordingEndOffer): Boolean = when (first) {
    is RecordingEndOffer.WatchLive -> (second as? RecordingEndOffer.WatchLive)?.channelId == first.channelId
    is RecordingEndOffer.Recording -> (second as? RecordingEndOffer.Recording)?.entry?.id == first.entry.id
}

private fun sameRecordingEndStart(first: RecordingEndOffer, second: RecordingEndOffer): Boolean {
    if (!sameOffer(first, second)) return false
    return when (second) {
        is RecordingEndOffer.Recording -> (first as RecordingEndOffer.Recording).start == second.start
        is RecordingEndOffer.WatchLive -> (first as RecordingEndOffer.WatchLive).event?.id == second.event?.id
    }
}

@Composable
private fun rememberRecordingEndDisplay(
    end: RecordingEndSession, session: TvheadendSession, runtime: AppPlaybackRuntime, starting: Boolean,
): List<RecordingEndDisplayOffer> {
    var displayed by remember(end.finished) {
        val observed = session.observation.value
        mutableStateOf(recordingEndDisplayOffers(
            end.available(observed, end.offers, runtime.recordingOffersNow()), observed,
        ))
    }
    LaunchedEffect(session, end, starting) {
        session.observation.collectLatest { observed ->
            do {
                val now = runtime.recordingOffersNow()
                val offers = end.available(observed, end.offers, now)
                displayed = recordingEndDisplayOffers(offers, observed)
                // A listed recording can suppress Watch live until its airing ends,
                // even without another SDK observation.
                val boundary = end.nextLiveBoundary(observed, now) ?: break
                delay((boundary - now).inWholeMilliseconds.coerceAtLeast(1L))
            } while (true)
        }
    }
    return displayed
}

private suspend fun playRecordingEndOffers(
    opening: RecordingEndSession, endState: MutableState<RecordingEndSession?>,
    backStack: MutableList<AppNavKey>, session: TvheadendSession, runtime: AppPlaybackRuntime,
    close: (RecordingEndSession) -> Unit, first: RecordingEndOffer, automatic: Boolean,
) {
    var next: RecordingEndOffer? = first
    while (next != null) {
        val offer = next
        val outcome = attemptRecordingEndOffer(opening, offer, endState, backStack, session, runtime)
        val currentEnd = endState.value?.takeIf {
            it.finished === opening.finished && backStack.lastOrNull() == opening.route
        } ?: return
        val remaining = currentEnd.offers.filterNot { sameOffer(it, offer) }
        val removed = when (outcome) {
            RecordingEndOutcome.PRESENTED -> false
            RecordingEndOutcome.SUPERSEDED -> { close(currentEnd); false }
            RecordingEndOutcome.STALE -> {
                val current = currentEnd.available(
                    session.observation.value, currentEnd.offers, runtime.recordingOffersNow(),
                ).firstOrNull { sameOffer(it, offer) }
                // A changed bookmark is still a valid card, but not the start the user saw.
                current == null
            }
            RecordingEndOutcome.FAILED -> true
        }
        if (!removed) break
        val failedLive = offer is RecordingEndOffer.WatchLive && outcome == RecordingEndOutcome.FAILED
        val updated = currentEnd.copy(offers = remaining, liveFailed = currentEnd.liveFailed || failedLive)
        endState.value = updated
        next = if (automatic) {
            updated.available(session.observation.value, remaining, runtime.recordingOffersNow()).firstOrNull()
        } else null
    }
}

private suspend fun attemptRecordingEndOffer(
    opening: RecordingEndSession, offer: RecordingEndOffer, endState: MutableState<RecordingEndSession?>,
    backStack: MutableList<AppNavKey>, session: TvheadendSession, runtime: AppPlaybackRuntime,
): RecordingEndOutcome {
    fun stillEligible(): Boolean {
        val current = endState.value?.takeIf { it.finished === opening.finished } ?: return false
        return current.available(session.observation.value, current.offers, runtime.recordingOffersNow())
            .any { sameRecordingEndStart(it, offer) }
    }
    // The runtime holds the intent lock during this callback; don't reenter it.
    return runtime.playRecordingEndOffer(opening.finished, offer, ::stillEligible) presented@{
        if (endState.value?.finished !== opening.finished || backStack.lastOrNull() != opening.route) {
            return@presented false
        }
        endState.value = null
        backStack.popNavigation()
        backStack.pushTransient(when (offer) {
            is RecordingEndOffer.Recording ->
                recordingPlayerKey(offer.entry.id, offer.start.toPlaybackStart())
            is RecordingEndOffer.WatchLive -> LivePlayerKey(offer.channelId.value,
                session.observation.value.channel(offer.channelId)?.name.orEmpty())
        })
        true
    }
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
