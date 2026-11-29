package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val chainGap = 2.minutes

/** Playhead boundaries at which the first near-end offer can change. */
fun recordingPlayNextBoundaries(
    observation: SessionObservation,
    ended: DvrEntry?,
): List<Instant> {
    val channel = ended?.channelId ?: return emptyList()
    return buildList {
        for (entry in observation.dvrSnapshotForDisplay?.entries.orEmpty()) {
            val file = entry.files?.lastOrNull()?.takeUnless {
                entry.id == ended.id || entry.channelId != channel || entry.state == DvrEntryState.MISSED
            } ?: continue
            val event = entry.eventId?.let(observation::event)
            (event?.start ?: entry.start)?.let(::add)
            (event?.stop ?: entry.stop)?.let(::add)
            val stop = file.stop ?: if (!recordingIsRunning(entry)) recordingPaddedStop(entry) else null
            stop?.let(::add)
        }
    }.distinct().sorted()
}

internal fun recordingEndChain(
    ended: DvrEntry, endedAt: Instant?, endedAiring: Instant?, playable: List<DvrEntry>,
    epgEvent: (EventId) -> EpgEvent?, now: Instant,
): List<RecordingEndOffer.Recording> {
    val channel = ended.channelId
    if (channel == null || endedAt == null || endedAiring == null) return emptyList()
    val lastStop = ended.files?.lastOrNull()?.stop
    val recordingEnd = if (recordingIsRunning(ended)) maxOf(lastStop ?: endedAt, endedAt)
        else lastStop ?: recordingPaddedStop(ended)
    val latestStart = recordingEnd?.plus(chainGap)
    val candidates = playable.mapNotNull { entry ->
        chainCandidate(entry, channel, endedAt, endedAiring, latestStart, epgEvent, now)
    }.sortedWith(compareBy<Triple<Boolean, Instant, RecordingEndOffer.Recording>> { !it.first }
        .thenComparator { a, b -> if (a.first) b.second.compareTo(a.second) else a.second.compareTo(b.second) }
        .thenBy { recordingEndFileStart(it.third.entry) }
        .thenBy { it.third.entry.id.value })
    return buildList {
        for ((_, _, candidate) in candidates) {
            if (none { sameRecordingBroadcast(it.entry, candidate.entry, epgEvent) }) add(candidate)
            if (size == 2) break
        }
    }
}

private fun chainFileCanContinue(entry: DvrEntry, latestStart: Instant?, endedAt: Instant, now: Instant): Boolean {
    val start = recordingEndFileStart(entry)
    val file = entry.files?.lastOrNull()
    if (start == null || file == null) return false
    val stop = file.stop ?: (if (recordingIsRunning(entry)) now else recordingPaddedStop(entry))
    val startsInTime = latestStart?.let { start <= it } ?: (start < endedAt)
    return startsInTime && stop != null && stop > maxOf(start, endedAt)
}

private fun chainCandidate(
    entry: DvrEntry, channel: ChannelId, endedAt: Instant, endedAiring: Instant,
    latestStart: Instant?, epgEvent: (EventId) -> EpgEvent?, now: Instant,
): Triple<Boolean, Instant, RecordingEndOffer.Recording>? {
    val airing = entry.eventId?.let(epgEvent)
    val start = (airing?.start ?: entry.start)?.takeIf { it > endedAiring }
    if (entry.channelId != channel || entry.state == DvrEntryState.MISSED || start == null) {
        return null
    }
    val covers = start <= endedAt && (airing?.stop ?: entry.stop)?.let { endedAt < it } == true
    val eligible = (covers || start >= endedAt) && chainFileCanContinue(entry, latestStart, endedAt, now)
    return if (eligible) Triple(covers, start,
        RecordingEndOffer.Recording(entry, RecordingEndKind.CHAIN_PART, RecordingEndStart.AtTime(endedAt))) else null
}

/** A programme already covered by the played file must not come back as a separate episode. */
internal fun recordingAiringWasCovered(
    ended: DvrEntry, entry: DvrEntry, reached: Instant, airing: EpgEvent?,
): Boolean {
    val sameChannel = ended.channelId != null && (airing?.channelId ?: entry.channelId) == ended.channelId
    val playedStart = recordingEndFileStart(ended).takeIf { sameChannel } ?: return false
    val playedStop = ended.files?.lastOrNull()?.stop
        ?: if (recordingIsRunning(ended)) reached else recordingPaddedStop(ended)
    val start = airing?.start ?: entry.start
    val stop = airing?.stop ?: entry.stop
    return start != null && stop != null && start >= playedStart && stop <= minOf(playedStop ?: reached, reached)
}

/** Tvheadend opens the last listed file, not a concatenation of all file observations. */
fun recordingEndFileStart(entry: DvrEntry): Instant? {
    val files = entry.files ?: return null
    return files.lastOrNull()?.start ?: if (files.size == 1) recordingPaddedStart(entry) else null
}
