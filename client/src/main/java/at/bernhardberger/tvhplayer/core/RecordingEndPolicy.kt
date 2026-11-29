package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val PLAY_NEXT_WINDOW_MS = 30_000L

fun recordingPlayNextTrigger(durationMs: Long?, growing: Boolean): Long? =
    durationMs?.takeIf { !growing && it > 0 }?.let { (it - PLAY_NEXT_WINDOW_MS).coerceAtLeast(0) }

fun recordingPlayNextOffer(offers: List<RecordingEndOffer>): RecordingEndOffer.Recording? =
    (offers.firstOrNull() as? RecordingEndOffer.Recording)?.takeIf {
        it.kind == RecordingEndKind.CHAIN_PART || it.kind == RecordingEndKind.NEXT_EPISODE
    }

class RecordingPlayNextPolicy {
    // The serialized runtime reads this at EOF, including after a route remount.
    @Volatile var dismissed = false
        private set
    @Volatile var rejectedEntry: DvrEntryId? = null
        private set

    fun offersAt(triggerMs: Long?, durationMs: Long, positionMs: Long): Boolean =
        !dismissed && triggerMs != null && positionMs in triggerMs until durationMs
    fun dismiss() { dismissed = true }
    fun reject(entry: DvrEntryId) { rejectedEntry = entry }
}

enum class RecordingEndKind { CHAIN_PART, NEXT_EPISODE, OTHER_EPISODE }

sealed interface RecordingEndStart {
    data object FromBeginning : RecordingEndStart
    data class Resume(val position: Duration) : RecordingEndStart
    data class AtTime(val at: Instant) : RecordingEndStart
}

/** The fallback start mode; an [RecordingEndStart.AtTime] also carries a broadcast instant. */
fun RecordingEndStart.toPlaybackStart(): RecordingPlaybackStart =
    if (this is RecordingEndStart.Resume) RecordingPlaybackStart.RESUME else RecordingPlaybackStart.START_OVER

sealed interface RecordingEndOffer {
    data class Recording(
        val entry: DvrEntry, val kind: RecordingEndKind, val start: RecordingEndStart,
    ) : RecordingEndOffer {
        /** Display hint from this offer's file metadata; null means there is no overlap time to show. */
        val displayContinuationTime: Instant?
            get() {
                val at = (start as? RecordingEndStart.AtTime)?.at ?: return null
                val fileStart = recordingEndFileStart(entry) ?: return null
                return at.takeIf { it > fileStart }
            }
    }
    data class WatchLive(val channelId: ChannelId, val event: EpgEvent?) : RecordingEndOffer
}

/**
 * Ordered alternatives at [endedAt], the broadcast time reached in [ended] (not the wall clock).
 * Measure the chain gap from the stop of [ended]'s last file, or its padded stop if unavailable.
 * A still-running [ended] uses at least [endedAt] for the gap. Otherwise [endedAt] determines
 * where to continue, or proves overlap when a finished recording has no known end.
 * Overlapping files are only chain parts if their programme airs after [ended]'s programme.
 * Prefer an unpadded guide slot covering [endedAt], newest airing first. Otherwise use the
 * soonest start; earlier non-covering parts are dropped.
 * Use one session observation for the entries, EPG and [admission]. Play must revalidate its target.
 * Only [RecordingEndOffer.Recording] can start a countdown; the near-end pill uses only chain
 * parts or the next episode and revalidates the displayed choice at the captured press time.
 */
fun recordingEndOffers(
    ended: DvrEntry,
    endedAt: Instant?,
    recordings: List<DvrEntry>,
    epgEvent: (EventId) -> EpgEvent?,
    admission: (DvrEntry) -> RecordingPlaybackAdmission?,
    liveEvent: EpgEvent?,
    now: Instant,
): List<RecordingEndOffer> {
    val endedEvent = ended.eventId?.let(epgEvent)
    val endedAiring = endedEvent?.start ?: ended.start
    val playable = recordings.mapNotNull { entry ->
        if (entry.id == ended.id || sameRecordingBroadcast(ended, entry, epgEvent)) return@mapNotNull null
        val targetAdmission = admission(entry)
        (entry to targetAdmission).takeIf { recordingEligibleForEndOffer(entry, targetAdmission, now) }
    }
    val chain = recordingEndChain(ended, endedAt, endedAiring, playable.map { it.first }, epgEvent, now)
    val episodeCandidates = playable.filterNot { (entry, _) ->
        endedAt != null && recordingAiringWasCovered(ended, entry, endedAt, entry.eventId?.let(epgEvent))
    }
    val related = relatedRecordingEndOffers(ended, endedEvent, episodeCandidates, chain, epgEvent)
    val next = endedAiring?.let { start -> related.firstOrNull { it.first > start } }?.second
    val recorded = buildList {
        addAll(chain)
        if (size < 2) next?.let { add(it.copy(kind = RecordingEndKind.NEXT_EPISODE)) }
        for ((_, other) in related.asReversed()) {
            if (size == 2) break
            if (none { sameRecordingBroadcast(it.entry, other.entry, epgEvent) || it.entry.id == other.entry.id }) {
                add(other)
            }
        }
    }
    return recorded + listOfNotNull(recordingEndWatchLive(ended, endedAt, recorded, epgEvent, liveEvent, now))
}

private fun recordingEligibleForEndOffer(
    entry: DvrEntry, admission: RecordingPlaybackAdmission?, now: Instant,
): Boolean = recordingPlaybackOffered(admission) &&
    recordingWatchState(entry, offeredResumePosition(admission), now.epochSeconds) != RecordingWatchState.Watched

private fun relatedRecordingEndOffers(
    ended: DvrEntry, endedEvent: EpgEvent?, playable: List<Pair<DvrEntry, RecordingPlaybackAdmission?>>,
    chain: List<RecordingEndOffer.Recording>, epgEvent: (EventId) -> EpgEvent?,
): List<Pair<Instant, RecordingEndOffer.Recording>> {
    val rule = ended.autorecRuleId
    val series = endedEvent?.seriesLinkUri?.takeIf(String::isNotBlank)
    if (rule == null && series == null) return emptyList()
    return playable.mapNotNull { (entry, admission) ->
        if (chain.any { it.entry.id == entry.id || sameRecordingBroadcast(it.entry, entry, epgEvent) }) {
            return@mapNotNull null
        }
        val event = entry.eventId?.let(epgEvent)
        val sameRule = rule != null && entry.autorecRuleId == rule
        val sameSeries = series != null && event?.seriesLinkUri == series
        if (!sameRule && !sameSeries) return@mapNotNull null
        val resume = offeredResumePosition(admission)
        val airing = event?.start ?: entry.start ?: return@mapNotNull null
        airing to RecordingEndOffer.Recording(entry, RecordingEndKind.OTHER_EPISODE,
            if (resume != null) RecordingEndStart.Resume(resume) else RecordingEndStart.FromBeginning)
    }.sortedWith(compareBy({ it.first }, { it.second.entry.id.value }))
}

fun recordingEndWatchLive(
    ended: DvrEntry,
    endedAt: Instant?,
    recordings: List<RecordingEndOffer.Recording>,
    epgEvent: (EventId) -> EpgEvent?,
    liveEvent: EpgEvent?,
    now: Instant,
): RecordingEndOffer.WatchLive? {
    val channel = ended.channelId
    if (endedAt == null || recordingIsRunning(ended) || channel == null) return null
    val onAir = liveEvent?.takeIf {
        val matchesChannel = it.channelId == null || it.channelId == channel
        matchesChannel && now >= it.start && now < it.stop
    }
    val stop = ended.files?.lastOrNull()?.stop ?: recordingPaddedStop(ended)
    val insideWindow = stop != null && now in stop..(stop + recordingEndLiveWindow)
    return RecordingEndOffer.WatchLive(channel, onAir).takeIf {
        insideWindow && recordings.none { offer -> recordingCoversLive(offer.entry, channel, onAir, epgEvent, now) }
    }
}

val recordingEndLiveWindow: Duration = 3.minutes

private fun recordingCoversLive(
    entry: DvrEntry, channel: ChannelId, onAir: EpgEvent?, epgEvent: (EventId) -> EpgEvent?, now: Instant,
): Boolean {
    if (onAir != null) {
        return entry.eventId == onAir.id || entry.id == onAir.dvrEntryId ||
            (entry.channelId == channel && entry.start == onAir.start && entry.stop == onAir.stop)
    }
    val airing = entry.eventId?.let(epgEvent)
    val start = airing?.start ?: entry.start
    val end = airing?.stop ?: entry.stop
    val inSlot = start != null && end != null && now >= start && now < end
    return (airing?.channelId ?: entry.channelId) == channel && inSlot
}

fun RecordingEndOffer.Recording.withCurrentAdmission(
    currentEntry: DvrEntry,
    admission: RecordingPlaybackAdmission?,
    now: Instant,
): RecordingEndOffer.Recording? {
    if (recordingWasRemoved(currentEntry) || !recordingEligibleForEndOffer(currentEntry, admission, now)) return null
    val resume = offeredResumePosition(admission)
    val currentStart = if (kind == RecordingEndKind.CHAIN_PART) start
        else resume?.let(RecordingEndStart::Resume) ?: RecordingEndStart.FromBeginning
    return copy(entry = currentEntry, start = currentStart)
}

@OptIn(ExperimentalTvheadendApi::class)
fun recordingPlayNextOffer(
    observation: SessionObservation,
    recordingId: DvrEntryId,
    reachedAt: Instant?,
    now: Instant,
): RecordingEndOffer.Recording? = observation.dvrEntry(recordingId)?.let { ended ->
    recordingPlayNextOffer(recordingEndOffers(ended, reachedAt,
        observation.dvrSnapshotForDisplay?.entries.orEmpty().filterNot(::recordingWasRemoved),
        observation::event, observation::recordingPlaybackAdmission, null, now))
}

internal fun sameRecordingBroadcast(first: DvrEntry, second: DvrEntry, epgEvent: (EventId) -> EpgEvent?): Boolean {
    if (first.eventId != null && first.eventId == second.eventId) return true
    val firstAiring = first.eventId?.let(epgEvent)
    val secondAiring = second.eventId?.let(epgEvent)
    val matchingChannel = first.channelId != null && first.channelId == second.channelId
    val matchingSlot = first.start != null && first.stop != null &&
        first.start == second.start && first.stop == second.stop
    return if (firstAiring != null && secondAiring != null) firstAiring.id == secondAiring.id
    else matchingChannel && matchingSlot
}
