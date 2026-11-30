package at.bernhardberger.tvhplayer.touch.home

import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.CurrentActivityItem
import at.bernhardberger.tvhplayer.core.HomePlaying
import at.bernhardberger.tvhplayer.core.HomeSection
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.core.recordingStill
import at.bernhardberger.tvhplayer.touch.recordings.RecordingClock
import at.bernhardberger.tvhplayer.touch.recordings.RecordingItem
import at.bernhardberger.tvhplayer.touch.recordings.RecordingLinePart
import at.bernhardberger.tvhplayer.touch.recordings.RecordingProgress
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsTexts
import at.bernhardberger.tvhplayer.touch.recordings.recordingDay
import at.bernhardberger.tvhplayer.touch.recordings.recordingItem
import at.bernhardberger.tvhplayer.touch.recordings.recordingTime
import at.bernhardberger.tvhplayer.touch.ui.ArtworkModels
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.ui.common.formatDateAndClock
import at.bernhardberger.tvhplayer.ui.common.formatRecordingDate
import java.time.Duration
import java.time.temporal.ChronoUnit
import kotlin.time.Instant

/** The bar's meaning: a live program's time, a running recording, or how much was watched. */
internal enum class HomeBar { Live, Recording, Watched }

/** What a card's tap does; a card without one does nothing on a tap. */
internal sealed interface HomeTap {
    /** Watch the channel live, as a Channels row does. */
    data class Watch(val channelId: String) : HomeTap

    /** Play the recording on from where it was left. */
    data class Resume(val entryId: String) : HomeTap

    /** Open the entry in Recordings: a scheduled one under Scheduled, a recorded one as a tap there does. */
    data class Open(val view: HomeShowAll, val entryId: String) : HomeTap
}

/** Contained cards carry a logo tile; picture cards a 16:9 still with the logo in its corner. */
internal enum class HomeRowStyle { Contained, Picture }

/** The part of Recordings a section's link or card leads to. */
internal enum class HomeShowAll { Scheduled, Recordings }

internal data class HomeCard(
    val key: String,
    /** A contained card's channel name, or a picture card's title. */
    val headline: String,
    val line: List<RecordingLinePart>,
    /** The channel's name where its logo would stand; a picture card shows it when there is no logo. */
    val channelName: String? = null,
    val logoModel: Any? = null,
    val pictureModel: Any? = null,
    val progress: Float? = null,
    val bar: HomeBar = HomeBar.Live,
    val recording: Boolean = false,
    val scheduled: Boolean = false,
    /** What plays now: drawn as a Channels row playing is, with the watched bar. */
    val playing: Boolean = false,
    val tap: HomeTap? = null,
)

internal data class HomeRow(
    val kind: HomeSectionKind,
    val style: HomeRowStyle,
    val showAll: HomeShowAll?,
    val cards: List<HomeCard>,
)

/** The clock, texts and image models the cards are written with. */
internal class HomeCardContext(
    val clock: RecordingClock,
    val texts: RecordingsTexts,
    val artwork: ArtworkModels?,
)

/**
 * The app opens on Home once it has something to show, and on Channels until then. Recordings
 * only come from the server, so at launch that is mostly the recent channels, counted even
 * before their channel list has arrived.
 */
internal fun homeLanding(model: HomeModel): Destination =
    if (model.sections.isEmpty() && !model.awaitsChannels) Destination.Channels else Destination.Home

/**
 * One row per section, in the model's order; a section's cards keep the policy's order. A [phone]
 * stacks only the next [PHONE_UPCOMING_LIMIT] scheduled recordings; "All scheduled" covers the rest.
 */
internal fun homeRows(model: HomeModel, context: HomeCardContext, phone: Boolean = false): List<HomeRow> {
    val cards = HomeCardMapper(model, context)
    return model.sections.map { section ->
        when (section) {
            is HomeSection.CurrentActivity ->
                HomeRow(section.kind, HomeRowStyle.Contained, null, section.items.mapNotNull(cards::current))
            is HomeSection.Upcoming -> {
                val items = if (phone) section.items.take(PHONE_UPCOMING_LIMIT) else section.items
                HomeRow(section.kind, HomeRowStyle.Contained, HomeShowAll.Scheduled, items.map {
                    cards.upcoming(it.entry)
                })
            }
            is HomeSection.ContinueWatching ->
                HomeRow(section.kind, HomeRowStyle.Picture, HomeShowAll.Recordings, section.items.map {
                    cards.picture(it.entry, resume = true)
                })
            is HomeSection.RecentChannels ->
                HomeRow(section.kind, HomeRowStyle.Contained, null, section.items.map {
                    cards.live(it.channel, it.channel.id, it.event, recording = null, playing = false)
                })
            is HomeSection.RecentlyRecorded ->
                HomeRow(section.kind, HomeRowStyle.Picture, HomeShowAll.Recordings, section.items.map {
                    cards.picture(it.entry, resume = false)
                })
            // Touch hides these (TouchHiddenHomeSections); a row is never drawn for them.
            is HomeSection.OnNow, is HomeSection.Genres, is HomeSection.ExpiringSoon ->
                HomeRow(section.kind, HomeRowStyle.Contained, null, emptyList())
        }
    }.filter { it.cards.isNotEmpty() }
}

private class HomeCardMapper(private val model: HomeModel, private val context: HomeCardContext) {
    private val observation = model.observation
    private val nowSec = model.nowSec
    private val channels = observation.channelCatalogForDisplay?.channels.orEmpty().associateBy { it.id }

    // Cached data still shows offline, but nothing plays without a session.
    private val canPlay = observation.currentSession != null

    fun current(item: CurrentActivityItem): HomeCard? =
        when (val playing = item.playing) {
            // Without its channel yet the card would have no name; it comes with the channel list.
            is HomePlaying.LiveChannel -> channels[playing.channelId]?.let { channel ->
                live(channel, playing.channelId,
                    observation.eventAt(playing.channelId, Instant.fromEpochSeconds(nowSec)), item.recording,
                    playing = true)
            }
            is HomePlaying.Recording ->
                (item.recording ?: observation.dvrSnapshotForDisplay?.entries?.firstOrNull { it.id == playing.entryId })
                    ?.let { recordingNow(it, playing = true) }
            null -> item.recording?.let { recordingNow(it, playing = false) }
        }

    /** A channel's card: what runs on it and its time left, or its recording until when. */
    fun live(channel: Channel, id: ChannelId, event: EpgEvent?, recording: DvrEntry?, playing: Boolean): HomeCard {
        val item = recording?.let(::item)
        val running = item?.state as? RecordingProgress.Recording
        val line = buildList {
            (event?.title ?: item?.title)?.takeIf { it.isNotBlank() }?.let { add(RecordingLinePart.Episode(it)) }
            when {
                running != null -> add(RecordingLinePart.Until(recordingTime(running.until, context.clock)))
                event != null -> left(event)?.let(::add)
            }
        }
        val channelId = id.value.toString()
        return HomeCard(
            key = "channel:$channelId",
            headline = channel.name ?: context.texts.noChannel,
            line = line,
            channelName = channel.name,
            logoModel = context.artwork?.logo(channel.icon, observation),
            progress = running?.progress ?: event?.let(::elapsed),
            bar = when {
                running != null -> HomeBar.Recording
                playing -> HomeBar.Watched
                else -> HomeBar.Live
            },
            recording = running != null,
            playing = playing,
            tap = HomeTap.Watch(channelId).takeIf { canPlay },
        )
    }

    /** A recording on Right now: running until when, or the one playing with its time left. */
    private fun recordingNow(entry: DvrEntry, playing: Boolean): HomeCard {
        val item = item(entry)
        val state = item.state
        val line = buildList {
            item.title.takeIf { it.isNotBlank() }?.let { add(RecordingLinePart.Episode(it)) }
            when (state) {
                is RecordingProgress.Recording ->
                    add(RecordingLinePart.Until(recordingTime(state.until, context.clock)))
                is RecordingProgress.PartlyWatched -> add(RecordingLinePart.Left(state.left))
                else -> Unit
            }
        }
        val channel = entry.channelId?.let(channels::get)
        return HomeCard(
            key = "recording:${item.id}",
            headline = item.channel ?: item.title,
            line = line,
            channelName = item.channel,
            logoModel = context.artwork?.logo(channel?.icon, observation),
            progress = state.progress,
            bar = if (state is RecordingProgress.Recording) HomeBar.Recording else HomeBar.Watched,
            recording = state is RecordingProgress.Recording,
            playing = playing,
            // What plays returns to the player; any other running recording opens as a tap in Recordings does.
            tap = when {
                !playing -> HomeTap.Open(HomeShowAll.Recordings, item.id)
                canPlay -> HomeTap.Resume(item.id)
                else -> null
            },
        )
    }

    /** A scheduled recording: its channel, then title and when it starts. */
    fun upcoming(entry: DvrEntry): HomeCard {
        val item = item(entry)
        val line = buildList {
            item.title.takeIf { it.isNotBlank() }?.let { add(RecordingLinePart.Episode(it)) }
            item.start?.let { start -> add(RecordingLinePart.Time(upcomingStart(start, context.clock))) }
        }
        val channel = entry.channelId?.let(channels::get)
        return HomeCard(
            key = "upcoming:${item.id}",
            headline = item.channel ?: item.title,
            line = line,
            channelName = item.channel,
            logoModel = context.artwork?.logo(channel?.icon, observation),
            progress = null,
            scheduled = true,
            tap = HomeTap.Open(HomeShowAll.Scheduled, item.id),
        )
    }

    /**
     * A recording's picture card. To continue: its episode and time left over the watched strip,
     * and a tap plays on. New: its channel and when it was recorded.
     */
    fun picture(entry: DvrEntry, resume: Boolean): HomeCard {
        val item = item(entry)
        val partly = item.state as? RecordingProgress.PartlyWatched
        val line = buildList {
            if (resume) {
                item.episode?.takeIf { it.isNotBlank() && !it.equals(item.title, ignoreCase = true) }
                    ?.let { add(RecordingLinePart.Episode(it)) }
                partly?.let { add(RecordingLinePart.Left(it.left)) }
            } else {
                item.channel?.let { add(RecordingLinePart.Episode(it)) }
                // The card writes a day and the time after it as one part, as drawn: "Today 12:15 PM".
                item.start?.let { start ->
                    add(RecordingLinePart.Day(recordingDay(start, context.clock)))
                    add(RecordingLinePart.Time(recordingTime(start, context.clock)))
                }
            }
        }
        val channel = entry.channelId?.let(channels::get)
        return HomeCard(
            key = "picture:${item.id}",
            headline = item.title,
            line = line,
            channelName = item.channel,
            logoModel = context.artwork?.logo(channel?.icon, observation),
            pictureModel = context.artwork?.picture(recordingStill(entry), observation),
            progress = partly?.progress,
            bar = HomeBar.Watched,
            tap = when {
                !resume -> HomeTap.Open(HomeShowAll.Recordings, item.id)
                canPlay -> HomeTap.Resume(item.id)
                else -> null
            },
        )
    }

    @OptIn(ExperimentalTvheadendApi::class)
    private fun item(entry: DvrEntry): RecordingItem {
        val channel = entry.channelId?.let(channels::get)?.name ?: entry.channelName
        return recordingItem(entry, observation.recordingPlaybackAdmission(entry), channel, context.texts, nowSec)
    }

    private fun left(event: EpgEvent): RecordingLinePart? {
        val seconds = event.stop.epochSeconds - nowSec
        return if (seconds > 0) RecordingLinePart.Left(Duration.ofSeconds(seconds)) else null
    }

    private fun elapsed(event: EpgEvent): Float? {
        val length = event.stop.epochSeconds - event.start.epochSeconds
        if (length <= 0) return null
        return ((nowSec - event.start.epochSeconds).toFloat() / length).coerceIn(0f, 1f)
    }
}

/** The owner's choice for the phone's stacked Upcoming section. */
internal const val PHONE_UPCOMING_LIMIT = 3

/**
 * When an Upcoming recording starts, as one part: the time alone today, the weekday before it within
 * the next six days ("Mon 7:50 PM"), and from seven calendar days out the date as well
 * ("Mon, Dec 14 7:50 PM").
 */
private fun upcomingStart(start: java.time.Instant, clock: RecordingClock): String {
    val at = start.atZone(clock.zone)
    val days = ChronoUnit.DAYS.between(clock.now.atZone(clock.zone).toLocalDate(), at.toLocalDate())
    return when {
        // A start already past, as a late timer's, needs no day either.
        days <= 0L -> recordingTime(start, clock)
        days < UPCOMING_WEEKDAY_DAYS -> formatDateAndClock(at, UPCOMING_DAY_PATTERN, clock.locale)
        else -> formatRecordingDate(
            start.epochSecond, locale = clock.locale, nowSec = clock.now.epochSecond, zone = clock.zone,
        )
    }
}

/** The weekday that [formatDateAndClock] puts before an Upcoming recording's time on another day. */
private const val UPCOMING_DAY_PATTERN = "EEE"

/** From this many calendar days out a weekday alone would be ambiguous, so the date is added. */
private const val UPCOMING_WEEKDAY_DAYS = 7L

private val RecordingProgress.progress: Float?
    get() = when (this) {
        is RecordingProgress.Recording -> progress
        is RecordingProgress.PartlyWatched -> progress
        else -> null
    }
