package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.media3.RecordingPlaybackStart
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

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
    data class Recording(val entry: DvrEntry, val kind: RecordingEndKind, val start: RecordingEndStart) : RecordingEndOffer {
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
    val channel = ended.channelId
    val endedEvent = ended.eventId?.let(epgEvent)
    val endedAiring = endedEvent?.start ?: ended.start
    val endedIsRunning = recordingIsRunning(ended)
    val lastStop = ended.files?.lastOrNull()?.stop
    val recordingEnd = if (endedIsRunning && endedAt != null) maxOf(lastStop ?: endedAt, endedAt)
        else lastStop ?: recordingPaddedStop(ended)
    val latestStart = recordingEnd?.plus(chainGap)
    val playable = recordings.mapNotNull { entry ->
        if (entry.id == ended.id || sameRecordingBroadcast(ended, entry, epgEvent)) return@mapNotNull null
        val targetAdmission = admission(entry)
        if (!recordingPlaybackOffered(targetAdmission) ||
            recordingWatchState(entry, offeredResumePosition(targetAdmission), now.epochSeconds) == RecordingWatchState.Watched
        ) return@mapNotNull null
        entry to targetAdmission
    }
    val chainCandidates = if (channel == null || endedAt == null || endedAiring == null) emptyList() else playable.mapNotNull { (entry, _) ->
        if (entry.channelId != channel || entry.state == DvrEntryState.MISSED) return@mapNotNull null
        val event = entry.eventId?.let(epgEvent)
        val airing = event?.start ?: entry.start ?: return@mapNotNull null
        if (airing <= endedAiring) return@mapNotNull null
        val covers = airing <= endedAt && (event?.stop ?: entry.stop)?.let { endedAt < it } == true
        if (!covers && airing < endedAt) return@mapNotNull null
        val start = recordingEndFileStart(entry) ?: return@mapNotNull null
        val file = entry.files?.lastOrNull() ?: return@mapNotNull null
        val stop = file.stop ?: (if (recordingIsRunning(entry)) now else recordingPaddedStop(entry))
            ?: return@mapNotNull null
        val startsInTime = latestStart?.let { start <= it } ?: (start < endedAt)
        if (!startsInTime || stop <= maxOf(start, endedAt)) return@mapNotNull null
        Triple(covers, airing, RecordingEndOffer.Recording(entry, RecordingEndKind.CHAIN_PART,
            RecordingEndStart.AtTime(endedAt)))
    }.sortedWith(compareBy<Triple<Boolean, Instant, RecordingEndOffer.Recording>> { !it.first }
        .thenComparator { a, b -> if (a.first) b.second.compareTo(a.second) else a.second.compareTo(b.second) }
        .thenBy { recordingEndFileStart(it.third.entry) }
        .thenBy { it.third.entry.id.value })
    val chain = buildList<RecordingEndOffer.Recording> {
        for ((_, _, candidate) in chainCandidates) {
            if (none { sameRecordingBroadcast(it.entry, candidate.entry, epgEvent) }) add(candidate)
            if (size == 2) break
        }
    }

    val rule = ended.autorecRuleId
    val series = endedEvent?.seriesLinkUri?.takeIf(String::isNotBlank)
    val related = if (rule == null && series == null) emptyList() else playable.mapNotNull { (entry, admission) ->
        if (chain.any { it.entry.id == entry.id || sameRecordingBroadcast(it.entry, entry, epgEvent) }) {
            return@mapNotNull null
        }
        val event = entry.eventId?.let(epgEvent)
        if ((rule == null || entry.autorecRuleId != rule) && (series == null || event?.seriesLinkUri != series)) {
            return@mapNotNull null
        }
        val resume = offeredResumePosition(admission)
        val airing = event?.start ?: entry.start ?: return@mapNotNull null
        airing to RecordingEndOffer.Recording(entry, RecordingEndKind.OTHER_EPISODE,
            if (resume != null) RecordingEndStart.Resume(resume) else RecordingEndStart.FromBeginning)
    }.sortedWith(compareBy({ it.first }, { it.second.entry.id.value }))
    val next = endedAiring?.let { start -> related.firstOrNull { it.first > start } }?.second
    val recorded = buildList {
        addAll(chain)
        if (size < 2) next?.let { add(it.copy(kind = RecordingEndKind.NEXT_EPISODE)) }
        for ((_, other) in related.asReversed()) {
            if (size == 2) break
            if (none { sameRecordingBroadcast(it.entry, other.entry, epgEvent) || it.entry.id == other.entry.id }) add(other)
        }
    }
    return recorded + listOfNotNull(recordingEndWatchLive(ended, endedAt, recorded, epgEvent, liveEvent, now))
}

fun recordingEndWatchLive(
    ended: DvrEntry,
    endedAt: Instant?,
    recordings: List<RecordingEndOffer.Recording>,
    epgEvent: (EventId) -> EpgEvent?,
    liveEvent: EpgEvent?,
    now: Instant,
): RecordingEndOffer.WatchLive? {
    if (endedAt == null || recordingIsRunning(ended)) return null
    val channel = ended.channelId ?: return null
    val stop = ended.files?.lastOrNull()?.stop ?: recordingPaddedStop(ended) ?: return null
    if (now - stop !in Duration.ZERO..3.minutes) return null
    val onAir = liveEvent?.takeIf { (it.channelId == null || it.channelId == channel) && now >= it.start && now < it.stop }
    val alreadyOffered = recordings.any { offer ->
        val entry = offer.entry
        if (onAir != null) {
            entry.eventId == onAir.id || entry.id == onAir.dvrEntryId ||
                (entry.channelId == channel && entry.start == onAir.start && entry.stop == onAir.stop)
        } else {
            val airing = entry.eventId?.let(epgEvent)
            val start = airing?.start ?: entry.start
            val end = airing?.stop ?: entry.stop
            (airing?.channelId ?: entry.channelId) == channel && start != null && end != null && now >= start && now < end
        }
    }
    return if (alreadyOffered) null else RecordingEndOffer.WatchLive(channel, onAir)
}

fun RecordingEndOffer.Recording.withCurrentAdmission(
    currentEntry: DvrEntry,
    admission: RecordingPlaybackAdmission?,
    now: Instant,
): RecordingEndOffer.Recording? {
    if (recordingWasRemoved(currentEntry) || !recordingPlaybackOffered(admission)) return null
    val resume = offeredResumePosition(admission)
    if (recordingWatchState(currentEntry, resume, now.epochSeconds) == RecordingWatchState.Watched) return null
    val currentStart = if (kind == RecordingEndKind.CHAIN_PART) start
        else resume?.let(RecordingEndStart::Resume) ?: RecordingEndStart.FromBeginning
    return copy(entry = currentEntry, start = currentStart)
}

private val chainGap = 2.minutes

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

/**
 * Playhead boundaries at which the first near-end offer can change.
 */
fun recordingPlayNextBoundaries(
    observation: SessionObservation,
    ended: DvrEntry?,
): List<Instant> {
    val channel = ended?.channelId ?: return emptyList()
    return buildList {
        for (entry in observation.dvrSnapshotForDisplay?.entries.orEmpty()) {
            if (entry.id == ended.id || entry.channelId != channel || entry.state == DvrEntryState.MISSED) continue
            val file = entry.files?.lastOrNull() ?: continue
            val event = entry.eventId?.let(observation::event)
            (event?.start ?: entry.start)?.let(::add)
            (event?.stop ?: entry.stop)?.let(::add)
            val stop = file.stop ?: if (!recordingIsRunning(entry)) recordingPaddedStop(entry) else null
            stop?.let(::add)
        }
    }.distinct().sorted()
}

/** Tvheadend opens the last listed file, not a concatenation of all file observations. */
fun recordingEndFileStart(entry: DvrEntry): Instant? {
    val files = entry.files ?: return null
    return files.lastOrNull()?.start ?: if (files.size == 1) recordingPaddedStart(entry) else null
}

private fun sameRecordingBroadcast(first: DvrEntry, second: DvrEntry, epgEvent: (EventId) -> EpgEvent?): Boolean {
    if (first.eventId != null && first.eventId == second.eventId) return true
    val firstAiring = first.eventId?.let(epgEvent)
    val secondAiring = second.eventId?.let(epgEvent)
    if (firstAiring != null && secondAiring != null) return firstAiring.id == secondAiring.id
    return first.channelId != null && first.channelId == second.channelId && first.start != null && first.stop != null &&
        first.start == second.start && first.stop == second.stop
}
