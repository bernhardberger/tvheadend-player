package at.bernhardberger.tvhplayer.ui

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.core.RecordingEndOffer
import at.bernhardberger.tvhplayer.core.recordingEndLiveWindow
import at.bernhardberger.tvhplayer.core.recordingIsRunning
import at.bernhardberger.tvhplayer.core.recordingPaddedStop
import at.bernhardberger.tvhplayer.playback.FinishedRecording
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

internal data class RecordingEndSession(
    val route: RecordingPlayerKey,
    val session: CurrentSessionObservation,
    val ended: DvrEntry,
    val offers: List<RecordingEndOffer>,
    val finished: FinishedRecording,
    val liveFailed: Boolean = false,
)

internal fun RecordingEndSession.nextLiveBoundary(observed: SessionObservation, now: Instant): Instant? {
    if (observed.currentSession !== session || liveFailed || finished.reachedAt == null) return null
    return observed.dvrEntry(ended.id)?.takeUnless(::recordingIsRunning)?.let { current ->
        val channel = current.channelId?.takeIf { observed.channel(it) != null }
        val stop = current.files?.lastOrNull()?.stop ?: recordingPaddedStop(current)
        if (channel == null || stop == null) null else liveWindowBoundary(observed, channel, now, stop)
    }
}

private fun RecordingEndSession.liveWindowBoundary(
    observed: SessionObservation, channel: ChannelId, now: Instant, stop: Instant,
): Instant? {
    val expires = stop + recordingEndLiveWindow + 1.milliseconds
    return when {
        expires <= now -> null
        now < stop -> stop
        else -> sequence {
            yield(expires)
            observed.eventAt(channel, now)?.stop?.let { yield(it) }
            yieldAll(observed.epgSnapshotForDisplay?.events.orEmpty().asSequence()
                .filter { it.channelId == channel }.map { it.start })
            yieldAll(recordingAiringBoundaries(observed, channel))
        }.filter { it > now }.minOrNull()
    }
}

private fun RecordingEndSession.recordingAiringBoundaries(observed: SessionObservation, channel: ChannelId) =
    offers.asSequence().filterIsInstance<RecordingEndOffer.Recording>()
        .mapNotNull { observed.dvrEntry(it.entry.id) }
        .flatMap { entry ->
            val event = entry.eventId?.let(observed::event)
            if ((event?.channelId ?: entry.channelId) == channel) {
                sequenceOf(event?.start ?: entry.start, event?.stop ?: entry.stop).filterNotNull()
            } else emptySequence()
        }
