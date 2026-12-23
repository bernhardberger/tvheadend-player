package at.bernhardberger.tvhplayer.core

import at.bernhardberger.tvheadend.sdk.core.*
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.BrowseContextAction.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalTvheadendApi::class, TvheadendTestingApi::class)
class ProgrammeDetailsPolicyTest {
    @Test fun brightDetailsDimUsesCompositedLuminanceAndRetainsTheSmallestPassingAlpha() {
        fun luminance(alpha: Float): Pair<Double, Double> {
            val background = 1.0 * (1 - alpha) + 26.0 / 255 * alpha
            val foreground = 192.0 / 255 * .70 + background * .30
            return detailsRelativeLuminance(foreground, foreground, foreground) to
                detailsRelativeLuminance(background, background, background)
        }
        val dim = detailsBackdropDimAlpha(.4f, ::luminance)
        val (foreground, background) = luminance(dim)
        assertTrue(dim > .4f)
        assertTrue((foreground + .05) / (background + .05) >= 4.5)
        val (tooLightText, tooLightArt) = luminance(dim - .001f)
        assertTrue((tooLightText + .05) / (tooLightArt + .05) < 4.55)
    }

    @Test fun darkDetailsKeepTheirSharpScrolledAndReadingFloors() {
        val dark = IntArray(160 * 90) { 0x202020 }
        assertEquals(0f, measuredDetailsDim(dark, sharp = true, floor = 0f), 0f)
        assertEquals(.4f, measuredDetailsDim(dark, sharp = false, floor = .4f), 0f)
        assertEquals(.6f, measuredDetailsDim(dark, sharp = false, floor = .6f), 0f)
    }

    @Test fun isolatedHighlightsAreNotAveragedOutOfDetailsMeasurements() {
        val pixels = IntArray(320 * 180) { 0xff101010.toInt() }
        pixels[90 * 320 + 160] = 0xffffffff.toInt()
        val samples = detailsBackdropSamples(pixels, 320, 180)
        assertEquals(0xffffff, samples[45 * 160 + 80])
        assertTrue(measuredDetailsDim(samples, sharp = false, floor = .4f) > .4f)
    }

    @Test fun smallArtCoversEveryDetailsSample() {
        val samples = detailsBackdropSamples(IntArray(16 * 9) { 0xffffffff.toInt() }, 16, 9)
        assertTrue(samples.all { it == 0xffffff })
    }

    private val event = EpgEvent.create(EventId(1), ChannelId(1), Instant.fromEpochSeconds(100), Instant.fromEpochSeconds(200))
    private fun recording(state: DvrEntryState, position: Long = 0, files: List<DvrRecordingFile>? = null,
        autorec: AutorecRuleId? = null) = DvrEntry.create(
        DvrEntryId(1), state = state, start = event.start, stop = event.stop, playPosition = position.seconds,
        files = files, autorecRuleId = autorec)

    private fun file(path: String = "/rec/a.ts", start: Instant? = null, stop: Instant? = null) =
        TvheadendTestResultFactory.recordingFile(fileId = 1, serverPath = path, start = start, stop = stop)

    private fun admission(entry: DvrEntry, capability: RecordingProgressCapability = RecordingProgressCapability.SUPPORTED) =
        SessionObservation.create(recordingProgressCapability = capability).recordingPlaybackAdmission(entry)

    private fun actions(entry: DvrEntry, canWatchChannel: Boolean = true) =
        recordingDetailsActions(entry, admission(entry), canModifyRecordings = true, canWatchChannel = canWatchChannel, nowSec = 300)

    private fun facts(entry: DvrEntry, capability: RecordingProgressCapability = RecordingProgressCapability.SUPPORTED) =
        recordingDetailsFacts(entry, admission(entry, capability), nowSec = 300)

    @Test fun programmeActionsPreservePermissionAndTime() {
        assertEquals(listOf(WATCH, RECORD, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 150, null, null, true, true))
        assertEquals(listOf(WATCH, RECORD, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 50, null, null, true, true))
        assertEquals(listOf(WATCH, SHOW_GUIDE), programmeDetailsActions(event, 150, null, null, false, true))
        assertEquals(listOf(WATCH, SHOW_GUIDE), programmeDetailsActions(event, 200, null, null, true, true))
        assertEquals(emptyList<BrowseContextAction>(), programmeDetailsActions(event, 150, null, null, false, false))
        assertFalse(programmeDetailsActions(event, 150, null, null, true, true, liveProgramme = false).contains(RECORD))
        for (state in listOf(DvrEntryState.RECORDING, DvrEntryState.RECORDING_ERROR)) {
            val entry = recording(state, files = listOf(file()))
            assertEquals(listOf(WATCH, START_OVER, STOP, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
                programmeDetailsActions(event, 150, entry, admission(entry), true, true))
            assertEquals(listOf(CONTINUE_WATCHING, WATCH_LIVE, START_OVER, SHOW_GUIDE),
                programmeDetailsActions(event, 150, entry, admission(entry), false, true, playing = true, behindLive = true))
            assertEquals(listOf(WATCH, SHOW_GUIDE), programmeDetailsActions(event, 150, entry, null, false, true))
        }
    }

    @Test fun livePlayerReplacesWatchWithContinueAndKeepsGuardedRecordingAndGuide() {
        assertEquals(listOf(CONTINUE_WATCHING, RECORD, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 150, null, null, true, true, playing = true))
        assertEquals(listOf(CONTINUE_WATCHING, SHOW_GUIDE),
            programmeDetailsActions(event, 150, null, null, false, true, playing = true))
        assertEquals(listOf(CONTINUE_WATCHING, CANCEL, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 150, recording(DvrEntryState.SCHEDULED), null,
                true, true, playing = true))
        val recording = recording(DvrEntryState.RECORDING, files = listOf(file()))
        assertEquals(listOf(WATCH),
            programmeDetailsActions(event, 150, recording, admission(recording), true, true,
                playing = true, behindLive = true, simpleMode = true))
        assertTrue(programmeDetailsActions(event, 150, recording, admission(recording), true, false,
            simpleMode = true).isEmpty())
    }

    @Test fun simpleDetailsRecordAndEndTheProgrammeOnlyWithRecordingsOn() {
        fun actions(entry: DvrEntry?, recordings: Boolean = true, canModify: Boolean = true) = programmeDetailsActions(
            event, 150, entry, entry?.let(::admission), canModify, true, ruleAvailable = true,
            simpleMode = true, simpleShowGuide = true, simpleRecordings = recordings)
        assertEquals(listOf(WATCH, RECORD, SHOW_GUIDE), actions(null))
        assertEquals(listOf(WATCH, SHOW_GUIDE), actions(null, recordings = false))
        assertEquals(listOf(WATCH, SHOW_GUIDE), actions(null, canModify = false))
        assertEquals(listOf(WATCH, CANCEL, SHOW_GUIDE), actions(recording(DvrEntryState.SCHEDULED)))
        assertEquals(listOf(WATCH, BrowseContextAction.STOP, SHOW_GUIDE),
            actions(recording(DvrEntryState.RECORDING, files = listOf(file()))))
    }

    @Test fun behindLiveOffersLiveBesideContinueWatchingOnlyForThePlayingProgramme() {
        assertEquals(listOf(CONTINUE_WATCHING, WATCH_LIVE, RECORD, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 150, null, null, true, true, playing = true, behindLive = true))
        assertEquals(listOf(WATCH, RECORD, BrowseContextAction.RECORD_TITLE, SHOW_GUIDE),
            programmeDetailsActions(event, 150, null, null, true, true, behindLive = true))
    }

    @Test fun warmProgrammeOnlyReplacesWatchAndNeverHidesOtherActions() {
        for (entry in listOf(null, recording(DvrEntryState.SCHEDULED), recording(DvrEntryState.RECORDING),
            recording(DvrEntryState.RECORDING_ERROR))) {
            for (observed in listOf(true, false)) {
                val ordinary = programmeDetailsActions(event, event.stop.epochSeconds, entry, entry?.let(::admission),
                    true, true, liveProgramme = observed)
                assertEquals(listOf(CONTINUE_WATCHING) + ordinary.filter { it != WATCH },
                    programmeDetailsActions(event, event.stop.epochSeconds, entry, entry?.let(::admission), true, true,
                        liveProgramme = observed, playing = true))
            }
        }
    }

    @Test fun warmRecordingKeepsDetailsActionsExceptForTheReplacedPlayAction() {
        for (state in listOf(DvrEntryState.SCHEDULED, DvrEntryState.RECORDING,
            DvrEntryState.COMPLETED, DvrEntryState.MISSED, DvrEntryState.COMPLETED_ERROR)) {
            val entry = recording(state)
            val ordinary = recordingDetailsActions(entry, admission(entry), true, true, nowSec = 150)
            assertEquals("$state", listOf(CONTINUE_WATCHING) + ordinary.filter { it !in listOf(WATCH, RESUME, PLAY) },
                 recordingDetailsActions(entry, admission(entry), true, true, playing = true, nowSec = 150))
        }
    }

    @Test fun idleDetailsAndContextMenusNeverOfferContinueWatching() {
        for (canModify in listOf(false, true)) {
            assertFalse(CONTINUE_WATCHING in channelContextActions(null, 150, null, null, canModify))
            val entries = listOf<DvrEntry?>(null) + listOf(DvrEntryState.SCHEDULED, DvrEntryState.RECORDING,
                DvrEntryState.RECORDING_ERROR, DvrEntryState.COMPLETED, DvrEntryState.COMPLETED_ERROR,
                DvrEntryState.MISSED, DvrEntryState.INVALID, DvrEntryState.REMOVED).map { recording(it) }
            for (entry in entries) {
                val playback = entry?.let { admission(it) }
                for (now in listOf(50L, 150L, 250L)) {
                    assertFalse(CONTINUE_WATCHING in channelContextActions(event, now, entry, playback, canModify))
                    assertFalse(CONTINUE_WATCHING in programmeDetailsActions(event, now, entry, playback,
                        canModify, true))
                }
                if (entry != null) {
                    assertFalse(CONTINUE_WATCHING in recordingContextActions(entry, playback, canModify))
                    assertFalse(CONTINUE_WATCHING in recordingDetailsActions(entry, playback, canModify, true, nowSec = 150))
                }
            }
        }
    }

    @Test fun recordingActionsFollowLifecycleAndPlaybackAuthority() {
        for (state in listOf(DvrEntryState.RECORDING, DvrEntryState.RECORDING_ERROR)) {
            val owned = recording(state, autorec = AutorecRuleId("series"))
            assertEquals(listOf(STOP, EDIT_RULE, SHOW_GUIDE),
                recordingDetailsActions(owned, null, true, true, nowSec = 150, ruleAvailable = true))
        }
        assertEquals(listOf(PLAY, MARK_WATCHED, DELETE), actions(recording(DvrEntryState.COMPLETED)))
        assertEquals(listOf(RESUME, START_OVER, MARK_WATCHED, DELETE), actions(recording(DvrEntryState.COMPLETED, 20)))
        assertEquals(listOf(WATCH, STOP), actions(recording(DvrEntryState.RECORDING, files = listOf(file()))))
        assertEquals(listOf(STOP), actions(recording(DvrEntryState.RECORDING)))
        assertEquals(listOf(WATCH, CANCEL), actions(recording(DvrEntryState.SCHEDULED)))
        assertEquals(listOf(CANCEL), actions(recording(DvrEntryState.SCHEDULED), canWatchChannel = false))
        assertEquals(listOf(REMOVE_ENTRY), actions(recording(DvrEntryState.MISSED)))
        assertEquals(emptyList<BrowseContextAction>(),
            recordingDetailsActions(recording(DvrEntryState.COMPLETED), null, false, false, nowSec = 150))
    }

    @Test fun showGuideDependsOnlyOnAWatchableChannel() {
        assertTrue(SHOW_GUIDE in programmeDetailsActions(event, 50, null, null, true, true))
        assertFalse(SHOW_GUIDE in programmeDetailsActions(event, 50, null, null, true, false))
    }

    @Test fun recordingGuideActionRequiresAnUnfinishedAiringAndWatchableChannel() {
        val states = listOf(DvrEntryState.SCHEDULED, DvrEntryState.RECORDING, DvrEntryState.RECORDING_ERROR,
            DvrEntryState.COMPLETED, DvrEntryState.COMPLETED_ERROR, DvrEntryState.MISSED,
            DvrEntryState.INVALID, DvrEntryState.REMOVED)
        for (state in states) for (watchable in listOf(true, false)) for (now in listOf(50L, 150L, 200L)) {
            val entry = recording(state)
            val expected = watchable && now < 200 && state in listOf(DvrEntryState.SCHEDULED,
                DvrEntryState.RECORDING, DvrEntryState.RECORDING_ERROR)
            assertEquals("$state $watchable $now", expected,
                SHOW_GUIDE in recordingDetailsActions(entry, admission(entry), true, watchable, nowSec = now))
        }
    }

    @Test fun factsFollowProgrammeTimeAndPartialRecordingProgress() {
        assertEquals(listOf(DetailsFact(DetailsFactKind.STARTS, 100), DetailsFact(DetailsFactKind.LENGTH, 100)), programmeDetailsFacts(event, 50))
        assertEquals(DetailsFact(DetailsFactKind.LEFT, 50), programmeDetailsFacts(event, 150).last())
        assertEquals(DetailsFactKind.STARTED, programmeDetailsFacts(event, 200).first().kind)
        assertEquals(listOf(DetailsFact(DetailsFactKind.RECORDED, 100), DetailsFact(DetailsFactKind.LENGTH, 100)),
            facts(recording(DvrEntryState.COMPLETED)))
        assertEquals(DetailsFact(DetailsFactKind.LEFT, 80), facts(recording(DvrEntryState.COMPLETED, 20)).last())
        assertFalse(facts(recording(DvrEntryState.COMPLETED, 100)).any { it.kind == DetailsFactKind.LEFT })
        // The length is what the files hold, not the schedule.
        assertEquals(DetailsFact(DetailsFactKind.LENGTH, 30), facts(recording(DvrEntryState.COMPLETED, files = listOf(
            DvrRecordingFile.create(start = Instant.fromEpochSeconds(100), stop = Instant.fromEpochSeconds(130))))).last())
        // A missed recording never ran: when it was due, but no length.
        assertEquals(listOf(DetailsFact(DetailsFactKind.RECORDED, 100)),
            recordingDetailsFacts(recording(DvrEntryState.MISSED), null, nowSec = 300))
    }

    @Test fun progressIsShownOnlyWhereTheAdmissionOffersResume() {
        val partial = recording(DvrEntryState.COMPLETED, 20)
        listOf(RecordingProgressCapability.UNKNOWN, RecordingProgressCapability.UNSUPPORTED).forEach {
            assertFalse("$it", facts(partial, it).any { fact -> fact.kind == DetailsFactKind.LEFT })
        }
        assertFalse(recordingDetailsFacts(partial, null, nowSec = 300).any { it.kind == DetailsFactKind.LEFT })
        assertFalse(facts(recording(DvrEntryState.RECORDING, 20, listOf(file("/rec/a.mp4", start = event.start))))
            .any { it.kind == DetailsFactKind.LEFT })
        // A running recording's length is what its files hold so far; without file times it is unknown.
        for (path in listOf("/rec/a.ts", "/rec/a.mkv")) {
            assertEquals(path, DetailsFact(DetailsFactKind.LEFT, 180),
                facts(recording(DvrEntryState.RECORDING, 20, listOf(file(path, start = event.start)))).last())
        }
        assertFalse(facts(recording(DvrEntryState.RECORDING, 20, listOf(file())))
            .any { it.kind == DetailsFactKind.LENGTH || it.kind == DetailsFactKind.LEFT })
    }

    @Test fun failedRecordingProgressFollowsTheSdkResumeOffer() {
        assertEquals(DetailsFact(DetailsFactKind.LEFT, 80),
            facts(recording(DvrEntryState.COMPLETED_ERROR, 20, listOf(file(start = event.start, stop = event.stop)))).last())
        // A failed file without times has no known length, so nothing is left to count down.
        assertFalse(facts(recording(DvrEntryState.COMPLETED_ERROR, 20, listOf(file()))).any { it.kind == DetailsFactKind.LEFT })
        assertFalse(facts(recording(DvrEntryState.MISSED, 20, listOf(file()))).any { it.kind == DetailsFactKind.LEFT })
        assertFalse(facts(recording(DvrEntryState.COMPLETED_ERROR, 20)).any { it.kind == DetailsFactKind.LEFT })
        assertEquals(listOf(RESUME, START_OVER, MARK_WATCHED, KEEP_UNTIL, DELETE),
            actions(recording(DvrEntryState.COMPLETED_ERROR, 20, listOf(file()))))
        assertEquals(listOf(PLAY, DELETE), actions(recording(DvrEntryState.MISSED, 20, listOf(file()))))
        assertEquals(listOf(REMOVE_ENTRY), actions(recording(DvrEntryState.MISSED, 20)))
    }

    private fun direct(vararg actions: BrowseContextAction) = actions.map(DetailsRowButton::Direct)

    @Test fun detailsRowPlaysFirstThenOneRecordingButtonThenTheRest() {
        val ruleRecording = recording(DvrEntryState.RECORDING, files = listOf(file(start = event.start)),
            autorec = AutorecRuleId("series"))
        // On air, recorded by a rule, watched behind live.
        assertEquals(direct(CONTINUE_WATCHING, START_OVER, WATCH_LIVE, STOP) +
            DetailsRowButton.More(listOf(EDIT_RULE, SHOW_GUIDE)), detailsActionRow(programmeDetailsActions(event, 150,
                ruleRecording, admission(ruleRecording), true, true, playing = true, behindLive = true,
                ruleAvailable = true)))
        // Upcoming or on air, not recorded: the ways to record behind one button.
        for (now in listOf(50L, 150L)) assertEquals(listOf(DetailsRowButton.Direct(WATCH),
            DetailsRowButton.RecordChoice(listOf(RECORD, RECORD_TITLE)), DetailsRowButton.Direct(SHOW_GUIDE)),
            detailsActionRow(programmeDetailsActions(event, now, null, null, true, true)))
        // A finished recording, partly watched.
        val finished = recording(DvrEntryState.COMPLETED_ERROR, 20, listOf(file()))
        assertEquals(direct(RESUME, START_OVER, DELETE) + DetailsRowButton.More(listOf(MARK_WATCHED, KEEP_UNTIL)),
            detailsActionRow(actions(finished)))
        // Scheduled by a rule, from the programme and from the recording.
        val scheduled = recording(DvrEntryState.SCHEDULED, autorec = AutorecRuleId("series"))
        val expected = direct(WATCH, SKIP) + DetailsRowButton.More(listOf(EDIT_RULE, SHOW_GUIDE))
        assertEquals(expected, detailsActionRow(recordingDetailsActions(scheduled, null, true, true, nowSec = 50,
            ruleAvailable = true)))
        assertEquals(expected, detailsActionRow(programmeDetailsActions(event, 50, scheduled, null, true, true,
            ruleAvailable = true)))
    }

    @Test fun detailsRowKeepsASingleRecordOrLeftoverActionAsItsOwnButton() {
        assertEquals(direct(WATCH, RECORD, SHOW_GUIDE), detailsActionRow(listOf(WATCH, RECORD, SHOW_GUIDE)))
        assertEquals(direct(PLAY, DELETE, MARK_WATCHED), detailsActionRow(actions(recording(DvrEntryState.COMPLETED))))
        // The recording's own action is the one recording button; another way to record it joins the rest.
        assertEquals(direct(WATCH, CANCEL) + DetailsRowButton.More(listOf(RECORD_TITLE, SHOW_GUIDE)),
            detailsActionRow(programmeDetailsActions(event, 50, recording(DvrEntryState.SCHEDULED), null, true, true)))
    }

    @Test fun detailsRowFocusFindsTheButtonHoldingTheActionOrWhatReplacedIt() {
        val record = DetailsRowButton.RecordChoice(listOf(RECORD, RECORD_SERIES, RECORD_TITLE))
        val offering = listOf(DetailsRowButton.Direct(WATCH), record, DetailsRowButton.Direct(SHOW_GUIDE))
        assertEquals(record, detailsRowFocus(offering, RECORD_TITLE, null))
        assertEquals(record, detailsRowFocus(offering, null, RECORD_SERIES))
        assertEquals(offering.first(), detailsRowFocus(offering, null, null))
        // Recorded: the recording button now holds the recording's own action.
        val recorded = detailsActionRow(listOf(WATCH, CANCEL, SHOW_GUIDE))
        assertEquals(DetailsRowButton.Direct(CANCEL), detailsRowFocus(recorded, RECORD, null))
        val ruled = detailsActionRow(listOf(WATCH, SKIP, EDIT_RULE, SHOW_GUIDE))
        assertEquals(ruled.last(), detailsRowFocus(ruled, RECORD_SERIES, null))
        assertEquals(DetailsRowButton.Direct(SKIP), detailsRowFocus(detailsActionRow(listOf(WATCH, SKIP, SHOW_GUIDE)),
            RECORD_SERIES, null))
        // Marked inside More: More still holds its replacement.
        val marked = detailsActionRow(listOf(RESUME, START_OVER, MARK_UNWATCHED, KEEP_UNTIL, DELETE))
        assertEquals(marked.last(), detailsRowFocus(marked, MARK_WATCHED, null))
        // Gone from the rest: the last button, when it is the rest's.
        assertEquals(DetailsRowButton.Direct(SHOW_GUIDE), detailsRowFocus(detailsActionRow(listOf(WATCH, RECORD,
            SHOW_GUIDE)), EDIT_RULE, null))
        assertEquals(DetailsRowButton.Direct(WATCH), detailsRowFocus(direct(WATCH, CANCEL), EDIT_RULE, null))
    }

    @Test fun statusPrioritizesRecordingLifecycleOverAiring() {
        assertNull(detailsStatus(event, null, 99))
        assertEquals(DetailsStatus.ON_NOW, detailsStatus(event, null, 100))
        assertNull(detailsStatus(event, null, 200))
        assertEquals(DetailsStatus.RECORDING, detailsStatus(event, recording(DvrEntryState.RECORDING), 150))
        assertEquals(DetailsStatus.SCHEDULED, detailsStatus(event, recording(DvrEntryState.SCHEDULED), 50))
        assertEquals(DetailsStatus.RECORDING_ERRORS, detailsStatus(event, recording(DvrEntryState.RECORDING_ERROR), 150))
        assertEquals(DetailsStatus.MISSED, detailsStatus(null, recording(DvrEntryState.MISSED), 150))
        // Canceled is neutral, as in the list, the pane and Problems; only real failures are red.
        assertEquals(DetailsStatus.CANCELLED, detailsStatus(null, recording(DvrEntryState.INVALID), 150))
        listOf(DvrEntryState.COMPLETED_ERROR).forEach {
            assertEquals(DetailsStatus.FAILED, detailsStatus(null, recording(it), 150))
        }
        assertNull(detailsStatus(null, recording(DvrEntryState.COMPLETED), 150))
    }
}
