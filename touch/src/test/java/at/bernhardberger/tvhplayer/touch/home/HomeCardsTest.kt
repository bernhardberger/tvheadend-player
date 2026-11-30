package at.bernhardberger.tvhplayer.touch.home

import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrRecordingFile
import at.bernhardberger.tvheadend.sdk.core.RecordingProgressCapability
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionRecoveryDisposition
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.ChannelBrowsingScope
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.HomePlaying
import at.bernhardberger.tvhplayer.core.HomeSection
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.core.browseAppError
import at.bernhardberger.tvhplayer.data.ConnectionFailureKind
import at.bernhardberger.tvhplayer.touch.recordings.FixtureRecordingsTexts
import at.bernhardberger.tvhplayer.touch.recordings.RecordingClock
import at.bernhardberger.tvhplayer.touch.recordings.RecordingLinePart
import at.bernhardberger.tvhplayer.touch.testutil.ServerGuide
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.settings.ClockFormat
import at.bernhardberger.tvhplayer.ui.common.AppClock
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric because dates from a week out use the shared Android date-pattern formatter. */
@OptIn(TvheadendTestingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeCardsTest {
    private val guide = ServerGuide(Instant.fromEpochSeconds(NOW))
    private val clock = RecordingClock(java.time.Instant.ofEpochSecond(NOW), ZoneOffset.UTC, Locale.US) {
        formatClock(it, Locale.US, uses24Hour = false)
    }
    private val context = HomeCardContext(clock, FixtureRecordingsTexts, artwork = null)
    private val recents = Recents(listOf(guide.second.id, guide.first.id), emptyList())

    @Test
    fun touchOrdersTheSectionsAndLeavesTvOnlyRowsOut() {
        val observation = progressObservation(guide.dvr.entries + partlyWatched())
        val model = checkNotNull(homeModel(loaded(observation), observation, recents, null, NOW))

        assertEquals(
            listOf(
                HomeSectionKind.CURRENT_ACTIVITY, HomeSectionKind.UPCOMING, HomeSectionKind.CONTINUE_WATCHING,
                HomeSectionKind.RECENT_CHANNELS, HomeSectionKind.RECENTLY_RECORDED,
            ),
            homeRows(model, context).map { it.kind },
        )
        assertEquals(
            emptyList<HomeSectionKind>(),
            model.sections.map { it.kind }.filter { it in TouchHiddenHomeSections },
        )
    }

    @Test
    fun tapsWatchChannelsResumeRecordingsAndOpenTheRestInRecordings() {
        val observation = progressObservation(guide.dvr.entries + partlyWatched())
        val playing = HomePlaying.LiveChannel(guide.second.id)
        val model = checkNotNull(homeModel(loaded(observation), observation, recents, playing, NOW))
        val taps = homeRows(model, context).associate { row -> row.kind to row.cards.map { it.tap } }

        val second = guide.second.id.value.toString()
        val running = guide.recordingNow.id.value.toString()
        // Another running recording opens as a tap on it in Recordings does.
        assertEquals(
            listOf(HomeTap.Watch(second), HomeTap.Open(HomeShowAll.Recordings, running)),
            taps[HomeSectionKind.CURRENT_ACTIVITY],
        )
        assertEquals(
            listOf(HomeTap.Open(HomeShowAll.Scheduled, guide.scheduled.id.value.toString())),
            taps[HomeSectionKind.UPCOMING],
        )
        assertEquals(listOf(HomeTap.Resume(PARTLY.toString())), taps[HomeSectionKind.CONTINUE_WATCHING])
        // The playing channel is already on Right now.
        assertEquals(listOf(HomeTap.Watch(guide.first.id.value.toString())), taps[HomeSectionKind.RECENT_CHANNELS])
        val recorded = model.sections.filterIsInstance<HomeSection.RecentlyRecorded>().single().items
        assertEquals(
            recorded.map { HomeTap.Open(HomeShowAll.Recordings, it.entry.id.value.toString()) },
            taps[HomeSectionKind.RECENTLY_RECORDED],
        )

        // The recording that plays returns to the player; a channel without its catalog entry has no card yet.
        fun currentTaps(playing: HomePlaying) =
            homeRows(checkNotNull(homeModel(loaded(observation), observation, recents, playing, NOW)), context)
                .first { it.kind == HomeSectionKind.CURRENT_ACTIVITY }.cards.map { it.tap }
        assertEquals(listOf(HomeTap.Resume(running)), currentTaps(HomePlaying.Recording(guide.recordingNow.id)))
        assertEquals(
            listOf(HomeTap.Open(HomeShowAll.Recordings, running)),
            currentTaps(HomePlaying.LiveChannel(ChannelId(UNKNOWN_CHANNEL))),
        )
    }

    @Test
    fun rightNowMergesTheWatchedProgramsOwnRecordingEvenOutsideTheScope() {
        val unrelated = DvrEntry.create(
            id = DvrEntryId(UNRELATED), channelId = guide.first.id, start = guide.now - 10.minutes,
            stop = guide.now + 20.minutes, title = "Other timer", state = DvrEntryState.RECORDING,
        )
        val playing = HomePlaying.LiveChannel(guide.first.id)
        // Only the second channel is in the selected tag; the first plays from outside it.
        val secondOnly = ChannelBrowsingScope(
            allChannels = listOf(guide.first, guide.second), visibleChannels = listOf(guide.second),
            tags = listOf(guide.news), allChannelsVisible = false, activeTagId = guide.news.id,
        )
        fun current(entries: List<DvrEntry>): List<HomeCard> {
            val observation = guide.connected(entries)
            val state = ChannelScopeState(secondOnly, channelCatalogCurrent = true, observation = observation)
            val read = ScopeRead(state, false)
            val model = checkNotNull(homeModel(read, observation, recents, playing, NOW))
            return homeRows(model, context).first { it.kind == HomeSectionKind.CURRENT_ACTIVITY }.cards
        }

        val first = guide.first.id.value.toString()
        val merged = current(listOf(guide.recordingNow)).single()
        assertEquals(HomeTap.Watch(first), merged.tap)
        assertEquals(true, merged.recording)
        // A timer on the same channel for another program stays its own card.
        assertEquals(
            listOf(HomeTap.Watch(first), HomeTap.Open(HomeShowAll.Recordings, UNRELATED.toString())),
            current(listOf(unrelated)).map { it.tap },
        )
    }

    @Test
    fun aNewSessionClearsTheModelUntilItsScopeArrivesAndRemapsWithTheClockOfThatMoment() = runTest {
        val first = guide.connected()
        // The next server reuses the same channel and recording ids.
        val next = guide.connected()
        val scope = MutableStateFlow(loaded(first))
        val observation = MutableStateFlow(first)
        var now = NOW
        val models = mutableListOf<HomeModel?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            homeModels(scope, observation, flowOf(recents), flowOf(null), flowOf(Unit)) { now * 1_000 }.toList(models)
        }

        observation.value = next
        now += 60
        scope.value = loaded(next)

        assertEquals(listOf(first, null, next), models.map { it?.observation })
        assertEquals(NOW + 60, models.last()?.nowSec)
    }

    @Test
    fun thePhoneStacksTheNextThreeScheduledRecordingsAndTheTabletKeepsTheRow() {
        val later = (1..5).map { scheduledIn(it.hours, SOON + it) }
        val observation = guide.connected(later.reversed())
        val model = checkNotNull(homeModel(loaded(observation), observation, recents, null, NOW))
        fun upcoming(phone: Boolean) = homeRows(model, context, phone)
            .first { it.kind == HomeSectionKind.UPCOMING }.cards.map { (it.tap as HomeTap.Open).entryId }

        assertEquals(listOf("51", "52", "53"), upcoming(phone = true))
        assertEquals(listOf("51", "52", "53", "54", "55"), upcoming(phone = false))
    }

    @Test
    fun upcomingEndsOnItsTimeWithTheDayInTheSamePartOnlyOnAnotherDay() {
        val clockFormat = AppClock.format
        AppClock.format = ClockFormat.TWENTY_FOUR_HOUR
        try {
            // NOW is Friday 08:00 UTC: the last two are six and seven calendar days out, both under 7 × 24 hours.
            val late = scheduledIn(-1.days, SOON + 1)
            val today = scheduledIn(1.hours, SOON + 2)
            val sixDays = scheduledIn(6.days + 15.hours, SOON + 3)
            val sevenDays = scheduledIn(6.days + 17.hours, SOON + 4)
            val lines = upcomingLines(listOf(late, today, sixDays, sevenDays), ZoneOffset.UTC)

            // The card keeps its last part, so the time must be that part, with nothing after it.
            assertEquals(true, lines.all { line -> line.last() is RecordingLinePart.Time })
            assertEquals(true, lines.none { line -> line.any { it is RecordingLinePart.Day } })
            // A timer whose start has passed needs no day either.
            assertEquals(listOf("08:00", "09:00", "Thu 23:00", "Fri, Jan 22 01:00"), lines.map(::startOf))
            // At UTC+14 it is already Friday 22:00, so a start three hours on falls on Saturday there.
            val pacific = ZoneId.of("Pacific/Kiritimati")
            val saturday = upcomingLines(listOf(scheduledIn(3.hours, SOON + 5)), pacific)
            assertEquals(listOf("Sat 01:00"), saturday.map(::startOf))
        } finally {
            AppClock.format = clockFormat
        }
    }

    private fun upcomingLines(entries: List<DvrEntry>, zone: ZoneId): List<List<RecordingLinePart>> {
        val clock = RecordingClock(java.time.Instant.ofEpochSecond(NOW), zone, Locale.US) {
            formatClock(it, Locale.US, uses24Hour = true)
        }
        val observation = guide.connected(entries)
        val model = checkNotNull(homeModel(loaded(observation), observation, recents, null, NOW))
        return homeRows(model, HomeCardContext(clock, FixtureRecordingsTexts, artwork = null))
            .first { it.kind == HomeSectionKind.UPCOMING }.cards.map { it.line }
    }

    private fun startOf(line: List<RecordingLinePart>) = (line.last() as RecordingLinePart.Time).time

    @Test
    fun withoutRowsHomeLoadsOnlyWhileTheListsWouldAndOtherwiseSaysWhy() {
        fun ready(dvr: DvrRepositoryState) =
            SessionObservation.create(sessionState = guide.connected().sessionState, dvrState = dvr)
        val unreachable = ConnectionUiState.Error(
            ConnectionFailureKind.UNREACHABLE, SessionRecoveryDisposition.EXPLICIT_RETRY,
        )
        val waiting = SessionObservation.create()

        assertEquals(HomeStandIn.Loading, homeStandIn(waiting, ConnectionUiState.Connecting))
        assertEquals(HomeStandIn.Loading, homeStandIn(waiting, ConnectionUiState.SyncingChannels))
        assertEquals(HomeStandIn.Loading, homeStandIn(ready(DvrRepositoryState.Synchronizing(null)), ConnectionUiState.Ready))
        // A server out of reach ends the first load with the lists' failure message, not an endless spinner.
        assertEquals(HomeStandIn.Failed(checkNotNull(unreachable.browseAppError())), homeStandIn(waiting, unreachable))
        assertEquals(HomeStandIn.SignInNeeded, homeStandIn(waiting, ConnectionUiState.CredentialUnavailable))
        // Ready without a recordings list on its way: Home says it has nothing yet instead of loading forever.
        assertEquals(HomeStandIn.Empty, homeStandIn(ready(DvrRepositoryState.Empty), ConnectionUiState.Ready))
        assertEquals(HomeStandIn.Empty, homeStandIn(guide.connected(entries = emptyList()), ConnectionUiState.Ready))
        // A new session's scope is still on its way: nothing in the content's place.
        assertNull(homeStandIn(null, ConnectionUiState.Ready))
    }

    @Test
    fun withoutASessionTheCachedCardsShowButNothingPlays() {
        val connected = guide.connected()
        val offline = SessionObservation.create(
            channelState = connected.channelState, epgState = connected.epgState, dvrState = connected.dvrState,
        )
        val model = checkNotNull(homeModel(loaded(offline), offline, recents, null, NOW))
        val rows = homeRows(model, context)

        assertEquals(true, rows.isNotEmpty())
        // Opening an entry in Recordings still works offline; playing does not.
        assertEquals(
            emptyList<HomeTap>(),
            rows.flatMap { row -> row.cards.mapNotNull { it.tap?.takeUnless { tap -> tap is HomeTap.Open } } },
        )
    }

    @Test
    fun theLaunchOpensOnHomeOnceItHasSomethingAndNeverWaitsForTheServer() {
        val observation = guide.connected()
        val unread = ChannelScopeState(scope(), channelCatalogCurrent = true, settingsLoaded = false)
        val otherSession = loaded(guide.connected())
        val nothing = Recents(emptyList(), emptyList())
        val bare = guide.connected(entries = emptyList())

        assertNull(
            "channel settings not read yet",
            homeModel(ScopeRead(unread, false), observation, recents, null, NOW),
        )
        assertNull("scope of another session", homeModel(otherSession, observation, recents, null, NOW))
        val failed = checkNotNull(homeModel(ScopeRead(unread, true), observation, recents, null, NOW))
        assertEquals("settings unreadable: recordings still count", Destination.Home, homeLanding(failed))
        val empty = checkNotNull(homeModel(loaded(bare), bare, nothing, null, NOW))
        assertEquals("nothing to show yet", Destination.Channels, homeLanding(empty))
        assertNotNull(homeModel(loaded(bare), bare, recents, null, NOW)?.takeIf { homeLanding(it) == Destination.Home })

        // A cold start before the cached channel list is restored: the watched channels still count.
        val cold = SessionObservation.create()
        val noChannels = ScopeRead(
            ChannelScopeState(
                ChannelBrowsingScope(emptyList(), emptyList(), emptyList(), true, null),
                channelCatalogCurrent = false, observation = cold,
            ),
            false,
        )
        assertEquals(Destination.Home, homeLanding(checkNotNull(homeModel(noChannels, cold, recents, null, NOW))))
        assertEquals(Destination.Channels, homeLanding(checkNotNull(homeModel(noChannels, cold, nothing, null, NOW))))
    }

    private fun scope() = ChannelBrowsingScope(
        allChannels = listOf(guide.first, guide.second), visibleChannels = listOf(guide.first, guide.second),
        tags = listOf(guide.news), allChannelsVisible = true, activeTagId = null,
    )

    private fun loaded(observation: SessionObservation) =
        ScopeRead(ChannelScopeState(scope(), channelCatalogCurrent = true, observation = observation), false)

    @OptIn(ExperimentalTvheadendApi::class)
    private fun progressObservation(entries: List<DvrEntry>): SessionObservation {
        val connected = guide.connected(entries)
        return SessionObservation.create(
            sessionState = connected.sessionState,
            channelState = connected.channelState,
            epgState = connected.epgState,
            dvrState = connected.dvrState,
            recordingProgressCapability = RecordingProgressCapability.SUPPORTED,
        )
    }

    /** A finished recording on the second channel, watched for 20 of its 50 minutes. */
    private fun partlyWatched(): DvrEntry {
        val start = guide.now - 3.hours
        val stop = start + 50.minutes
        return DvrEntry.create(
            id = DvrEntryId(PARTLY), channelId = guide.second.id,
            start = start, stop = stop, title = "Quiet Coast", state = DvrEntryState.COMPLETED,
            files = listOf(DvrRecordingFile.create(fileId = 1, start = start, stop = stop, sizeBytes = 64)),
            playPosition = 20.minutes,
        )
    }

    private fun scheduledIn(after: kotlin.time.Duration, id: Long): DvrEntry {
        val start = guide.now + after
        return DvrEntry.create(
            id = DvrEntryId(id), channelId = guide.first.id, start = start, stop = start + 30.minutes,
            title = "Show $id", state = DvrEntryState.SCHEDULED,
        )
    }

    private companion object {
        const val NOW = 1_800_000_000L
        const val PARTLY = 40L
        const val SOON = 50L
        const val UNRELATED = 60L
        const val UNKNOWN_CHANNEL = 99L
    }
}
