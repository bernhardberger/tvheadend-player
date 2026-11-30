package at.bernhardberger.tvhplayer.touch.guide

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.BackEventCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.runtime.CompositionLocalProvider
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.EpgRepository
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.core.TvheadendTestingApi
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.testutil.FakeConnection
import at.bernhardberger.tvhplayer.touch.testutil.ServerGuide
import at.bernhardberger.tvhplayer.touch.testutil.TouchCanvas
import at.bernhardberger.tvhplayer.touch.testutil.captureTouch
import at.bernhardberger.tvhplayer.touch.testutil.captureTouchWindows
import at.bernhardberger.tvhplayer.touch.ui.CompactBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.DvrChangeDialog
import at.bernhardberger.tvhplayer.touch.ui.DvrControls
import at.bernhardberger.tvhplayer.touch.ui.ProgramRecordControl
import at.bernhardberger.tvhplayer.touch.ui.RuleSchedule
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.DestinationFrame
import at.bernhardberger.tvhplayer.touch.ui.LocalBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.LocalDestinationReselections
import at.bernhardberger.tvhplayer.touch.ui.WideBrowseMargin
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.bernhardberger.tvhplayer.touch.ui.TouchDarkColors
import at.bernhardberger.tvhplayer.ui.screens.recordings.StopConfirmationTimes
import at.bernhardberger.tvhplayer.ui.screens.recordings.stopConfirmationSentence
import java.util.TimeZone
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import android.content.res.Configuration
import at.bernhardberger.tvhplayer.ui.common.AppClock
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(TvheadendTestingApi::class)
class GuideScreenTest {
    private val motionScale = object : MotionDurationScale { override var scaleFactor = 1f }
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(effectContext = motionScale)

    private val details = mutableListOf<String?>()
    private val watched = mutableListOf<String>()
    private val cancelled = mutableListOf<String>()
    private val stopped = mutableListOf<String>()
    private val selectedDays = mutableListOf<Int>()

    @Test
    @Config(qualifiers = TABLET)
    fun tabletOverviewOpensAProgramInPlaceAndAChannelHeadOpensItsDay() {
        val fixture = overviewFixture()
        val state = mutableStateOf(fixture)
        show(fixture, state = { state.value })
        capture("tablet-guide-overview", TouchCanvas.TABLET)
        val firstHead = compose.onNodeWithContentDescription("Open ${fixture.channels.first().name}")
        val guideStart = firstHead.getBoundsInRoot().left

        // A tap opens the program where it is and plays nothing; only on-air programs offer Watch.
        val row = compose.onAllNodesWithText("Coastal Miles")[0]
        val titleTop = row.getBoundsInRoot().top
        // Open the program without leaving a native press ripple in the next captures.
        row.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        compose.onNodeWithText("50m • Travel", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodes(hasText("Watch")).assertCountEquals(0)
        assertEquals(emptyList<String>(), watched)
        // Details always stays: on Record's line where the column has room for both, as here.
        val record = compose.onNodeWithText("Record").getBoundsInRoot()
        val detailsButton = compose.onNodeWithText("Details").assertIsDisplayed().getBoundsInRoot()
        assertTrue(detailsButton.top < record.bottom)
        assertEquals("an already visible row stays put", titleTop, row.getBoundsInRoot().top)
        capture("tablet-guide-overview-open", TouchCanvas.TABLET)

        // Back folds it again.
        back()
        compose.onAllNodes(hasText(COASTAL_MILES_SYNOPSIS_START, substring = true)).assertCountEquals(0)

        compose.runOnIdle { state.value = fixture.withoutLogo("ridge-earth") }
        val head = hasContentDescription("Open Ridge Earth")
        compose.onNode(hasTestTag("channel-logo-tile") and hasAnyAncestor(head), useUnmergedTree = true)
            .assertDoesNotExist()
        assertEquals(
            compose.onNode(head).getBoundsInRoot().left,
            compose.onNode(hasText("Ridge Earth") and hasAnyAncestor(head), useUnmergedTree = true).getBoundsInRoot().left,
        )
        capture("tablet-guide-overview-no-logo", TouchCanvas.TABLET)

        // Removing the unrelated first channel does not change which program is open.
        row.performClick()
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(channels = state.value.channels.drop(1)) }
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        compose.runOnIdle { state.value = fixture.withoutLogo("ridge-earth") }
        back()

        compose.onNode(head).performSemanticsAction(SemanticsActions.OnClick) { click -> click(); click() }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.recordings_back)).assertIsDisplayed()
        compose.onNodeWithText("Today").assertIsSelected()
        compose.onNodeWithText("Ridge Earth").assertIsDisplayed()
        val onNow = compose.onNodeWithText("On now", useUnmergedTree = true).getBoundsInRoot()
        val tab = compose.onNodeWithText("Today", useUnmergedTree = true).getBoundsInRoot()
        val rowBounds = compose.onAllNodesWithText("Tide Watch").onFirst().getBoundsInRoot()
        assertEquals("The full channel page shares the Guide start keyline",
            listOf(guideStart, guideStart, guideStart), listOf(onNow.left, tab.left, rowBounds.left),
        )
        capture("tablet-channel-page-in-guide", TouchCanvas.TABLET)
        back()
        compose.onNode(head).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletOverviewRequestsLaterColumnsWhileCoverageIsPending() {
        val fixture = overviewFixture()
        val head = fixture.channels.first()
        val program = head.programs.first()
        val later = head.copy(programs = listOf(program))
        val seed = List(8) { index ->
            GuideChannel("empty-$index", "Channel ${index + 1}", gap = if (index == 0) GuideGap("8:00", "9:00") else null)
        }
        val state = mutableStateOf(
            fixture.copy(channels = seed + later.copy(programs = emptyList(), overviewPending = true), dayLoading = true),
        )
        show(fixture, state = { state.value }, onOverviewViewport = { visible ->
            if (later.id in visible) state.value = state.value.copy(channels = seed + later)
        })

        val noPrograms = compose.activity.getString(R.string.guide_no_programs)
        val list = compose.onNode(
            hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange),
        )
        list.assertIsDisplayed()
        compose.onNodeWithText(noPrograms).assertDoesNotExist()
        list.performScrollToIndex(seed.size)
        compose.onNodeWithText(program.title).assertIsDisplayed()
        list.performScrollToIndex(0)
        compose.onNodeWithText(noPrograms).assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(dayLoading = false) }
        compose.onNodeWithText(noPrograms).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h560dp-land-xhdpi")
    fun tabletOverviewRevealsActionsWhenTheLastVisibleProgramOpens() {
        val fixture = overviewFixture()
        val synopsis = fixture.channels[1].programs.firstNotNullOf { it.synopsis }.substringBefore(".")
        val column = fixture.channels.first().let { channel ->
            channel.copy(programs = channel.programs.take(5).map { it.copy(synopsis = synopsis) })
        }
        show(fixture.copy(channels = listOf(column)))

        val lastVisible = column.programs.map { compose.onNodeWithText(it.title) }.last { it.isDisplayed() }
        lastVisible.performClick()
        compose.onNodeWithText("Details").assertIsDisplayed()
        lastVisible.assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h558dp-port-xhdpi")
    fun phoneOverviewRevealsActionsWhenTheLastVisibleProgramOpens() {
        val fixture = overviewFixture()
        val synopsis = fixture.channels[1].programs.firstNotNullOf { it.synopsis }.substringBefore(".")
        val channel = fixture.channels.first().let { ch ->
            ch.copy(programs = ch.programs.take(5).map { it.copy(synopsis = synopsis) })
        }
        show(fixture.copy(channels = listOf(channel)))

        val lastVisible = channel.programs.map { compose.onNodeWithText(it.title) }.last { it.isDisplayed() }
        lastVisible.performClick()
        compose.onNodeWithText("Details").assertIsDisplayed()
        lastVisible.assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletProgramsOfferOnlyTheirOwnRecordingControl() {
        var asking by mutableStateOf(false)
        var askingStop by mutableStateOf(false)
        val stopTimes = StopConfirmationTimes(recordedSec = 17 * 60L, remainingSec = 88 * 60L)
        show(
            overviewFixture().withRecordControls(
                mapOf(SNOWLINE_ID to ProgramRecordControl.Cancel, HARBOR_KICKOFF_ID to ProgramRecordControl.Stop),
            ).withRuleSchedules(mapOf(TIDE_WATCH_ID to RuleSchedule.Scheduled, COASTAL_MILES_ID to RuleSchedule.Skipped)),
        ) {
            if (askingStop) {
                DvrChangeDialog(
                    SharedR.string.stop_recording_confirm_title, SharedR.string.stop_recording_confirm_body,
                    SharedR.string.keep_recording, SharedR.string.stop_recording, {}, { askingStop = false },
                    stopTimes = stopTimes,
                )
            } else if (asking) {
                DvrChangeDialog(
                    SharedR.string.cancel_recording_confirm_title, SharedR.string.cancel_recording_confirm_body,
                    SharedR.string.keep_recording, SharedR.string.cancel_recording, {}, { asking = false },
                )
            }
        }
        // A skipped program says so where Record would stand; the row marks it instead of showing a clock.
        compose.onAllNodesWithText("Coastal Miles")[0].performClick()
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        val skipped = compose.activity.getString(SharedR.string.autorec_editor_skipped)
        compose.onNodeWithText(skipped).assertIsDisplayed()
        compose.onNodeWithContentDescription(skipped).assertIsDisplayed()
        listOf("Record", "Cancel recording", "Stop recording").forEach {
            compose.onAllNodes(hasText(it)).assertCountEquals(0)
        }

        // A program an automatic recording scheduled says so where Record would stand, and offers neither.
        compose.onAllNodesWithText("Tide Watch")[0].performClick()
        compose.onNodeWithText(compose.activity.getString(SharedR.string.recording_state_scheduled)).assertIsDisplayed()
        listOf("Record", "Cancel recording").forEach { compose.onAllNodes(hasText(it)).assertCountEquals(0) }
        capture("tablet-guide-scheduled-series", TouchCanvas.TABLET)

        compose.onAllNodesWithText("Snowline").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.onAllNodes(hasText("Record")).assertCountEquals(0)
        compose.onNodeWithText("Cancel recording").performClick()
        assertEquals(listOf(SNOWLINE_ID), cancelled)
        asking = true
        compose.onNodeWithText(compose.activity.getString(SharedR.string.cancel_recording_confirm_title))
            .assertIsDisplayed()
        compose.captureTouchWindows(GROUP, "tablet-guide-cancel-confirm", TouchCanvas.TABLET)
        compose.onNodeWithText(compose.activity.getString(SharedR.string.keep_recording)).performClick()

        compose.onAllNodesWithText("Harbor Kickoff")[0].performClick()
        compose.onNodeWithText(compose.activity.getString(SharedR.string.stop_recording)).performClick()
        assertEquals(listOf(HARBOR_KICKOFF_ID), stopped)
        askingStop = true
        val spoken = stopConfirmationSentence(stopTimes, compose.activity.resources, spoken = true)
        compose.onNodeWithText(spoken).assertIsDisplayed()
        compose.captureTouchWindows(GROUP, "tablet-guide-stop-confirm", TouchCanvas.TABLET)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun anOpenedProgramDoesNotReopenAfterLeavingItsList() {
        val fixture = overviewFixture()
        var state by mutableStateOf(fixture)
        show(fixture, state = { state })
        compose.onAllNodesWithText("Coastal Miles")[0].performClick()
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        val pending = fixture.copy(channels = fixture.channels.map { channel ->
            if (channel.programs.any { it.title == "Coastal Miles" }) {
                channel.copy(programs = emptyList(), overviewPending = true)
            } else channel
        })
        state = pending
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertDoesNotExist()
        state = fixture
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertIsDisplayed()
        state = pending
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertDoesNotExist()
        state = fixture.copy(channels = fixture.channels.map { channel ->
            channel.copy(programs = channel.programs.filterNot { it.title == "Coastal Miles" })
        })
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertDoesNotExist()
        state = fixture
        compose.onNodeWithText(COASTAL_MILES_SYNOPSIS_START, substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun channelWithoutGuideDataShowsTheEmptyState() {
        val now = Instant.parse("2027-01-15T12:00:00Z")
        assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
        val server = ServerGuide(now)
        val calls = mutableListOf<Triple<String, BrowseContextAction, String?>>()
        val connection = FakeConnection()
        try {
            connection.session.publish(server.connected())
            showChannelDestination(connection, server.second.id, onWatch = { id, action, recording ->
                calls += Triple(id, action, recording)
            })
            compose.onNodeWithText("No schedule").assertIsDisplayed()
            capture("phone-channel-page-empty", TouchCanvas.PHONE)
            compose.onNodeWithContentDescription(compose.activity.getString(SharedR.string.context_watch)).performClick()
            assertEquals(listOf(Triple(server.second.id.value.toString(), BrowseContextAction.WATCH, null)), calls)
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletDetailsOpenFromTheOpenedProgramAndBackReturns() {
        show(overviewFixture())
        compose.onAllNodesWithText("Glass Harbor")[0].performClick()
        compose.onNodeWithText("Details").performClick()
        assertEquals(listOf(GLASS_HARBOR_ID), details)
        compose.onNodeWithText("Other airings of Glass Harbor").assertIsDisplayed()
        capture("tablet-details", TouchCanvas.TABLET)

        back()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onAllNodes(hasText("Other airings of Glass Harbor")).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletOverviewWithoutSomePicturesLeadsWithTheText() {
        show(overviewFixture().withoutSomePictures())
        // Without its picture a running recording's REC stands after the title, as in a Channels row.
        compose.onNodeWithContentDescription("Recording").assertIsDisplayed()
        capture("tablet-guide-overview-no-picture", TouchCanvas.TABLET)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletFirstLoad() {
        show(overviewFixture().copy(availability = GuideAvailability.Loading))
        compose.onNodeWithText("Loading guide…").assertIsDisplayed()
        // The day bar comes with the list.
        compose.onNodeWithText("Now").assertDoesNotExist()
        capture("tablet-guide-loading", TouchCanvas.TABLET)
    }

    @Test
    @Config(qualifiers = UPRIGHT)
    fun uprightOverview() {
        show(overviewFixture(upright = true))
        assertPartLinesWhole()
        assertTimeLeftStays()
        capture("tablet-upright-guide-overview", TouchCanvas.TABLET_UPRIGHT)
    }

    @Test
    @Config(qualifiers = UPRIGHT)
    fun uprightDetails() {
        show(overviewFixture(upright = true), detailsId = GLASS_HARBOR_ID)
        capture("tablet-upright-details", TouchCanvas.TABLET_UPRIGHT)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneOverviewOpensInPlace() {
        val base = overviewFixture()
        val withUpcomingStill = base.copy(
            channels = base.channels.map { ch ->
                val leadStill = ch.programs.firstOrNull()?.still
                ch.copy(
                    programs = ch.programs.mapIndexed { idx, p ->
                        if (idx == 1 && leadStill != null) p.copy(still = leadStill) else p
                    },
                )
            },
        )
        val upcomingId = withUpcomingStill.channels.first().programs[1].id
        show(withUpcomingStill)
        assertPartLinesWhole()
        compose.onNode(isSelectable() and hasText("Ridge Earth")).assertIsSelected()
        compose.onNodeWithText(compose.activity.getString(R.string.channels_on_now)).assertIsDisplayed()
        compose.onNodeWithTag("guide-column-picture-$upcomingId", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithText("Tide Watch").onFirst().assertIsDisplayed()
        capture("phone-guide-overview", TouchCanvas.PHONE)

        // Expanding the on-now program shows Watch, Record, and Details.
        compose.onAllNodesWithText("Ridge Light").onFirst().performClick()
        compose.onNodeWithText("Watch").assertIsDisplayed()
        compose.onNodeWithText("Record").assertIsDisplayed()
        compose.onNodeWithText("Details").assertIsDisplayed()
        capture("phone-guide-overview-open", TouchCanvas.PHONE)

        // Expanding a future program omits Watch and reveals its thumbnail.
        compose.onAllNodesWithText("Tide Watch").onFirst().performClick()
        compose.onAllNodes(hasText("Watch")).assertCountEquals(0)
        compose.onNodeWithText("Record").assertIsDisplayed()
        compose.onNodeWithTag("guide-column-picture-$upcomingId", useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()

        back()
        compose.onAllNodes(hasText("Record")).assertCountEquals(0)
        compose.onAllNodesWithText("Ridge Light").onFirst().assertIsDisplayed()

        // Selecting another channel tab switches to its schedule, centers it, and stays across day changes.
        compose.onNode(isSelectable() and hasText("Amber Stage")).performClick()
        compose.onNode(isSelectable() and hasText("Amber Stage")).assertIsSelected()
        compose.onAllNodesWithText("Glass Harbor").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Today").performClick()
        compose.onNodeWithText("Tomorrow").performClick()
        compose.onNode(isSelectable() and hasText("Amber Stage")).assertIsSelected()

        val middleTab = compose.onNode(isSelectable() and hasText("Harbor Sport"))
        middleTab.performClick()
        val tabBarBounds = compose.onNode(hasTestTag("phone-guide-channel-tabs")).getBoundsInRoot()
        val tabBounds = middleTab.getBoundsInRoot()
        val barCenterX = (tabBarBounds.left.value + tabBarBounds.right.value) / 2f
        val tabCenterX = (tabBounds.left.value + tabBounds.right.value) / 2f
        assertTrue("Selected middle tab should be centered (tab=$tabCenterX bar=$barCenterX)",
            kotlin.math.abs(tabCenterX - barCenterX) <= 24f)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneOverviewWithoutSomePictures() {
        show(overviewFixture().withoutSomePictures())
        compose.onNode(isSelectable() and hasText("Harbor Sport")).performClick()
        // REC does not vanish with the lead picture, and the progress bar stays under the bare card.
        compose.onNodeWithContentDescription("Recording").assertIsDisplayed()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.16f, 0f..1f)), useUnmergedTree = true)
            .assertIsDisplayed()
        capture("phone-guide-overview-no-picture", TouchCanvas.PHONE)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneOverviewRequestsLaterChannelsAndHandlesNoSchedule() {
        val base = overviewFixture()
        val sample = base.channels.first().programs.first()
        val pendingId = "pending-8"
        val loaded = GuideChannel(
            pendingId, "Channel 9",
            programs = listOf(sample.copy(id = "ch9-lead", title = "Channel Nine Live")),
        )
        val emptyChannels = List(3) { offset ->
            val index = base.channels.size + offset
            GuideChannel("empty-$index", "Channel ${index + 1}", programs = emptyList(), gap = null)
        }
        val state = mutableStateOf(
            base.copy(
                channels = base.channels + emptyChannels + loaded.copy(programs = emptyList(), overviewPending = true),
                dayLoading = true,
            ),
        )
        show(state.value, state = { state.value }, onOverviewViewport = { visible ->
            if (pendingId in visible) {
                state.value = state.value.copy(
                    channels = state.value.channels.map { if (it.id == pendingId) loaded else it },
                    dayLoading = false,
                )
            }
        })

        compose.onNode(hasTestTag("phone-guide-channel-tabs")).performScrollToIndex(state.value.channels.lastIndex)
        compose.onNode(isSelectable() and hasText("Channel 9")).performClick()
        compose.onNodeWithText("Channel Nine Live").assertIsDisplayed()

        compose.onNode(isSelectable() and hasText("Channel 6")).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.guide_no_schedule)).assertIsDisplayed()
        compose.onNodeWithText("Watch").performClick()
        assertEquals(listOf("empty-5"), watched)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneFirstLoad() {
        show(phoneOverviewFixture().copy(availability = GuideAvailability.Loading))
        compose.onNodeWithText("Loading guide…").assertIsDisplayed()
        capture("phone-guide-loading", TouchCanvas.PHONE)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneChannelPageScrollsToStickyDayTabsAndSwipesBetweenDays() {
        val state = channelPageFixture(byChannelFixture(phone = true, upright = true).channels.first(), compose.activity)
        showChannelFixture(state, inPane = false)
        compose.onNodeWithText("On now").assertIsDisplayed()
        compose.onNodeWithText("Watch").assertDoesNotExist()
        val tide = compose.onAllNodesWithText("Tide Watch", useUnmergedTree = true).onFirst().getBoundsInRoot()
        val snowline = compose.onAllNodesWithText("Snowline", useUnmergedTree = true).onFirst().getBoundsInRoot()
        val clock = compose.onNodeWithContentDescription("Recording scheduled", useUnmergedTree = true)
            .getBoundsInRoot()
        val row = compose.onAllNodesWithText("Snowline").onFirst().getBoundsInRoot()
        val onNow = compose.onNodeWithText("On now", useUnmergedTree = true).getBoundsInRoot()
        val todayTab = compose.onNodeWithText("Today", useUnmergedTree = true).getBoundsInRoot()
        assertEquals("The phone's first day label and On now share the row start keyline",
            listOf(row.left, row.left), listOf(onNow.left, todayTab.left),
        )
        assertTrue("The scheduled clock belongs next to the title, not at the row's end",
            clock.left >= snowline.right && clock.left - snowline.right < row.right - clock.right,
        )
        assertEquals("Different time widths share a title keyline", tide.left, snowline.left)
        capture("phone-channel-page-today", TouchCanvas.PHONE)
        compose.onAllNodesWithText("Snowline").onFirst().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf(state.retained.getValue(state.days.keys.first()).first { it.title == "Snowline" }.id), details)

        compose.onRoot().performTouchInput {
            swipe(Offset(center.x, height * 0.86f), Offset(center.x, height * 0.34f))
        }
        assertFalse(compose.onNodeWithText("On now").isDisplayed())
        compose.onNodeWithText("Today").assertIsSelected()
        capture("phone-channel-page-sticky-tabs", TouchCanvas.PHONE)

        dragPastHalfway {
            assertEquals(emptyList<Int>(), selectedDays)
            compose.onNodeWithText("Tomorrow").assertIsSelected()
        }
        compose.onNodeWithText("Tomorrow").assertIsSelected()
        assertEquals(listOf(1), selectedDays)
        tapDistantTab(state.days.values.last(), state.days.values.toList())
        assertEquals(listOf(1, state.days.size - 1), selectedDays)
        capture("phone-channel-page-later-day", TouchCanvas.PHONE)

        compose.onRoot().performTouchInput {
            swipe(Offset(center.x, height * 0.32f), Offset(center.x, height * 0.83f))
        }
        compose.onNodeWithText("On now").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w740dp-h800dp-port-xhdpi")
    fun channelPaneHasNoBackButton() {
        showChannelFixture(channelPageFixture(byChannelFixture().channels.first(), compose.activity), inPane = true)
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.onNodeWithText("Ridge Earth").assertIsDisplayed()
        val tile = compose.onNode(hasTestTag("channel-logo-tile"), useUnmergedTree = true).getBoundsInRoot()
        val onNow = compose.onNodeWithText("On now", useUnmergedTree = true).getBoundsInRoot()
        val tab = compose.onNodeWithText("Today", useUnmergedTree = true).getBoundsInRoot()
        val row = compose.onNodeWithText("Snowline").getBoundsInRoot()
        val timeLeft = compose.onNodeWithText("13m left", useUnmergedTree = true).getBoundsInRoot()
        assertEquals("The pane begins on one keyline", listOf(tile.left, tile.left, tile.left),
            listOf(onNow.left, tab.left, row.left),
        )
        assertEquals("The pane ends on one keyline", row.right, timeLeft.right)
        capture("tablet-channel-pane", TouchCanvas.TABLET_CHANNEL_PANE)
    }

    private fun dragPastHalfway(assertDuringDrag: () -> Unit) {
        compose.mainClock.autoAdvance = false
        try {
            compose.onRoot().performTouchInput {
                val start = Offset(width * 0.96f, height * 0.54f)
                down(start)
                moveTo(start - Offset(width * 0.65f, 0f))
            }
            try {
                compose.mainClock.advanceTimeByFrame()
                assertDuringDrag()
            } finally {
                compose.onRoot().performTouchInput { up() }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun guideTabs(labels: List<String>) = isSelectable() and labels.map { hasText(it) }.reduce { a, b -> a or b }

    private fun tapDistantTab(label: String, labels: List<String>) {
        val tabs = guideTabs(labels)
        val destination = compose.onNode(hasText(label) and tabs)
        destination.performScrollTo()
        compose.mainClock.autoAdvance = false
        try {
            destination.performClick()
            repeat(4) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodes(tabs and isSelected()).assertCountEquals(1)
                destination.assertIsSelected()
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        destination.assertIsSelected()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneDetails() {
        show(overviewFixture(), detailsId = GLASS_HARBOR_ID)
        capture("phone-details", TouchCanvas.PHONE)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h558dp-port-xhdpi")
    fun backKeepsTheChannelScrollAndReselectingGuidePopsTheStack() {
        motionScale.scaleFactor = 0f
        val taps = MutableSharedFlow<Destination>(extraBufferCapacity = 1)
        val fixture = byChannelFixture(phone = true)
        val channel = byChannelFixture(phone = true, upright = true).channels.first()
        val program = channel.programs.last()
        val first = glassHarborDetails().copy(id = program.id, channelId = channel.id)
        val airing = first.otherAirings.first()
        val returnAiring = airing.copy(id = first.id, time = "Today 8:00 PM")
        val second = first.copy(id = airing.id, title = "The next showing", otherAirings = listOf(returnAiring))
        val page = channelPageFixture(channel, compose.activity)
        val running = checkNotNull(page.onNow)
        val synopsis = "${checkNotNull(running.synopsis)} ".repeat(5).trimEnd()
        show(
            fixture, detailsFixture = listOf(first), extraDetails = second,
            channel = channel.id, taps = taps, channelFixture = page.copy(onNow = running.copy(synopsis = synopsis)),
        )
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(synopsis)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue("On now synopsis used ${layout.lineCount} lines; expected at most three", layout.lineCount <= 3)
        assertTrue("The long On now synopsis has visual overflow", layout.hasVisualOverflow)
        assertTrue("The last On now synopsis line ends in an ellipsis", layout.isLineEllipsized(layout.lineCount - 1))
        compose.onNodeWithText(compose.activity.getString(R.string.channels_record)).assertIsDisplayed()
        compose.onNodeWithText(page.days.values.first()).assertIsDisplayed()
        val list = channelRows()
        compose.onNode(hasTestTag("channel-page-scroll")).performScrollToIndex(1)
        list.performScrollToIndex(channel.programs.lastIndex - 1)
        fun position() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val scrolled = position()
        compose.onNodeWithText(program.title).performSemanticsAction(SemanticsActions.OnClick) { click -> click(); click() }
        fun openAiring() {
            compose.onNodeWithText(airing.time).performScrollTo().performClick()
            compose.onNodeWithText(second.title).assertIsDisplayed()
        }
        openAiring()
        back()
        compose.onNodeWithText(first.title).assertExists()
        back()
        compose.onNodeWithText("Today").assertIsSelected()
        val afterBack = position()
        val beforeReselect = position()
        compose.onNodeWithText(program.title).performSemanticsAction(SemanticsActions.OnClick)
        openAiring()
        compose.onNodeWithText(returnAiring.time).performScrollTo().performClick()
        compose.onNodeWithText(first.title).assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText(second.title).assertIsDisplayed()
        compose.runOnIdle { check(taps.tryEmit(Destination.Guide)) }
        compose.onNode(hasTestTag("channel-page-scroll")).assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        assertTrue("The schedule was scrolled before navigation", scrolled > 0f)
        assertEquals("Back restores the scrolled schedule", scrolled, afterBack)
        assertEquals("The restored position stays put", scrolled, beforeReselect)
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun phoneChannelDayStaysScrolledDuringBackgroundPublications() {
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(now)
        val end = fixture.snapshot.events.last().stop.epochSeconds
        val schedule = fixture.snapshot.events + List(12) { index ->
            val start = end + index * 900
            EpgEvent.create(
                EventId(100L + index), fixture.first.id,
                Instant.fromEpochSeconds(start), Instant.fromEpochSeconds(start + 900), title = "Programme $index",
            )
        }
        val worker = StandardTestDispatcher()
        fun finishMapping() {
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.waitForIdle()
        }
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(fixture.connected(epg = EpgSnapshot.create(schedule)))
            showChannelDestination(connection, fixture.first.id, mappingDispatcher = worker)
            finishMapping()

            val list = channelRows()
            val loading = compose.onNodeWithContentDescription(compose.activity.getString(SharedR.string.epg_loading))
            fun position() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            val last = schedule.last()
            compose.onNode(hasTestTag("channel-page-scroll")).performScrollToIndex(1)
            val scheduledToday = schedule.count { it.channelId == fixture.first.id && it.start > now }
            list.performScrollToIndex(scheduledToday - 1)
            val scrolled = position()
            assertTrue(scrolled > 0f)
            fun assertDayHeld() {
                loading.assertDoesNotExist()
                assertEquals("The open list keeps its scroll position", scrolled, position(), 0f)
            }

            val revised = listOf("Updated programme", "Revised programme").map { title ->
                EpgSnapshot.create(schedule.dropLast(1) +
                    EpgEvent.create(last.id, fixture.first.id, last.start, last.stop, title = title))
            }
            revised.forEach { epg ->
                compose.runOnIdle { connection.session.publish(fixture.connected(epg = epg)) }
                assertDayHeld()
                finishMapping()
                assertDayHeld()
                compose.onNodeWithText(epg.events.last().title.orEmpty()).assertIsDisplayed()
            }
            compose.runOnIdle {
                connection.session.publish(fixture.connected(fixture.withRecordingSize(4096), epg = revised.last()))
            }
            assertDayHeld()
            finishMapping()
            assertDayHeld()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = TABLET, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun guidePrunesAMissingChannelAndItsLaterPagesOnlyWithACurrentCatalogInItsSession() {
        motionScale.scaleFactor = 0f
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val server = ServerGuide(now)
        val reduced = ChannelCatalog.create(listOf(server.first), listOf(server.news))
        fun withCatalog(observation: SessionObservation, state: ChannelRepositoryState) = SessionObservation.create(
            sessionState = observation.sessionState, channelState = state, epgState = observation.epgState,
            dvrState = observation.dvrState,
        )
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(server.connected())
            val channelObservation = MutableStateFlow(connection.session.observation.value)
            val channelSession = object : TvheadendSession by connection.session {
                override val observation = channelObservation
            }
            val channels = ChannelsViewModel(channelSession, connection.channelTagSettings(), connection.owner.liveProfile)
            val guide = showDestination(connection, channels = channels) {}
            val head = compose.onNodeWithContentDescription("Open ${server.second.name}")
            val pageBack = compose.onNodeWithContentDescription("Back")
            head.performClick()
            pageBack.assertIsDisplayed()
            compose.runOnIdle { channels.selectTag(server.news.id) }
            pageBack.assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(withCatalog(server.connected(), ChannelRepositoryState.Stale(reduced)))
                channelObservation.value = connection.session.observation.value
            }
            pageBack.assertIsDisplayed()

            compose.runOnIdle {
                // Let the Guide move on before its independently collected scope catches up.
                connection.session.publish(withCatalog(server.connected(), ChannelRepositoryState.Current(reduced)))
                channelObservation.value = connection.session.observation.value
                connection.session.replaceGeneration(server.connected())
            }
            pageBack.assertIsDisplayed()
            compose.runOnIdle {
                channelObservation.value = connection.session.observation.value
                guide.pageStack.openDetails(server.snapshot.events.first().id.value.toString())
            }
            compose.onNodeWithText("About Evening News").assertExists()
            compose.runOnIdle {
                connection.session.publish(withCatalog(server.connected(), ChannelRepositoryState.Current(reduced)))
                channelObservation.value = connection.session.observation.value
            }
            pageBack.assertDoesNotExist()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun backCancelsAnUnmappedDetailsVisitWithoutFoldingTheOverview() {
        assertPendingOverviewDetailsAreCancelled { back() }
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun reselectingGuideCancelsAnUnmappedDetailsVisit() {
        assertPendingOverviewDetailsAreCancelled {
            compose.onNode(hasText("Guide") and hasClickAction()).performClick()
        }
    }

    private fun assertPendingOverviewDetailsAreCancelled(cancel: () -> Unit) {
        motionScale.scaleFactor = 0f
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val worker = StandardTestDispatcher()
        val connection = FakeConnection()
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(ServerGuide(now).connected())
            showDestination(connection, mappingDispatcher = worker, destinations = Destination.entries) {}
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Evening News").performClick()
            val detailsButton = compose.onNodeWithText("Details")
            val pageBack = compose.onNodeWithContentDescription("Back")
            detailsButton.performScrollTo().performClick()
            pageBack.assertDoesNotExist()
            cancel()
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            pageBack.assertDoesNotExist()
            detailsButton.assertIsDisplayed()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = TABLET, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun backCancelsUnmappedDetailsBeforeClosingTheVisibleChannel() {
        motionScale.scaleFactor = 0f
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val worker = StandardTestDispatcher()
        val connection = FakeConnection()
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(ServerGuide(now).connected())
            showDestination(connection, mappingDispatcher = worker) {}
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            val head = compose.onNodeWithContentDescription("Open Channel One")
            head.performClick()
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            val onNow = compose.onNodeWithText("On now")
            onNow.assertIsDisplayed()
            val first = compose.onNodeWithText("Details")
            val second = compose.onNode(hasText("Weather") and hasClickAction())
            fun openPendingDetails() {
                first.performClick()
                second.performClick()
            }
            openPendingDetails()
            onNow.assertIsDisplayed()
            back()
            onNow.assertIsDisplayed()
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.onNode(hasText("Evening News") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
                .assertIsDisplayed()
            back()
            onNow.assertIsDisplayed()

            openPendingDetails()
            back()
            back()
            worker.scheduler.runCurrent()
            onNow.assertIsDisplayed()
            back()
            head.assertIsDisplayed()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun aMissingProgramClosesDetailsWithoutReopeningOnASubsequentPublication() {
        motionScale.scaleFactor = 0f
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val server = ServerGuide(now)
        val airing = EpgEvent.create(
            EventId(800), server.second.id, Instant.parse("2027-01-15T15:00:00Z"),
            Instant.parse("2027-01-15T16:00:00Z"), title = "Evening News",
        )
        val replacement = EpgEvent.create(
            EventId(801), server.second.id, Instant.parse("2027-01-15T17:00:00Z"),
            Instant.parse("2027-01-15T18:00:00Z"), title = "Evening News",
        )
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(server.connected(epg = EpgSnapshot.create(server.snapshot.events + airing)))
            val guide = showDestination(connection) {}
            compose.runOnIdle { guide.pageStack.openDetails(server.snapshot.events.first().id.value.toString()) }
            compose.onNodeWithContentDescription("Back").assertIsDisplayed()
            compose.onNodeWithText("Other airings of Evening News").assertExists()
            compose.runOnIdle { connection.session.publish(server.connected()) }
            compose.onNodeWithText("Other airings of Evening News").assertDoesNotExist()
            compose.runOnIdle {
                connection.session.publish(server.connected(epg = EpgSnapshot.create(server.snapshot.events + replacement)))
            }
            val nextAiring = compose.onNode(hasText("Channel Two") and hasClickAction())
            nextAiring.performScrollTo().performClick()
            val secondPageChannel = compose.onNode(hasText("Channel Two") and !hasClickAction())
            secondPageChannel.assertExists()
            compose.onNodeWithText(compose.activity.getString(R.string.channels_show_in_guide))
                .performScrollTo().performClick()
            val programRow = compose.onNode(hasText("Evening News") and hasClickAction())
            programRow.performClick()
            compose.onNode(hasText("Channel One") and hasClickAction()).assertExists()
            compose.runOnIdle { connection.session.publish(server.connected()) }
            compose.onNodeWithText("No schedule").assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(server.connected(epg = EpgSnapshot.create(server.snapshot.events + replacement)))
            }
            programRow.assertIsDisplayed()
            back()
            compose.runOnIdle { connection.session.publish(server.connected()) }
            compose.onNodeWithText("About Evening News").assertExists()
            compose.onNodeWithContentDescription("Back").assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(server.connected(epg = EpgSnapshot.create(server.snapshot.events + replacement)))
            }
            compose.onNodeWithText("About Evening News").assertExists()
            secondPageChannel.assertDoesNotExist()
            compose.runOnIdle {
                connection.session.publish(server.connected(epg = EpgSnapshot.create(server.snapshot.events.drop(1))))
            }
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
            compose.runOnIdle { connection.session.publish(server.connected()) }
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h558dp-port-xhdpi")
    fun predictiveBackPreviewsTheGuideWithoutReportingItsNavigationBar() {
        motionScale.scaleFactor = 0f
        val base = overviewFixture(upright = true)
        val firstChannel = base.channels.first().let { ch ->
            ch.copy(programs = ch.programs.dropLast(1) + ch.programs.last().copy(id = "ridge-last", title = "Late Horizon"))
        }
        val fixture = base.copy(channels = listOf(firstChannel) + base.channels.drop(1))
        val program = firstChannel.programs.last()
        val page = glassHarborDetails().copy(id = program.id, title = program.title)
        show(fixture, detailsFixture = listOf(page), inShell = true)
        val dispatcher = compose.activity.onBackPressedDispatcher
        val bar = compose.onNode(hasText("Guide") and hasClickAction())
        val list = compose.onNode(
            hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        )
        list.performScrollToIndex(firstChannel.programs.lastIndex)
        compose.onNodeWithText(program.title).performSemanticsAction(SemanticsActions.OnClick)
        val detailsButton = compose.onNodeWithText("Details")
        detailsButton.performScrollTo()
        fun position() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        val scrolled = position()
        assertTrue(scrolled > 0f)
        detailsButton.performSemanticsAction(SemanticsActions.OnClick)
        bar.assertDoesNotExist()
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        list.assertExists()
        bar.assertDoesNotExist()
        assertEquals("Scroll during predictive preview", scrolled, position(), 0f)
        back()
        bar.assertIsDisplayed()
        assertEquals(scrolled, position(), 0f)
    }

    @Test
    fun aNewSessionGetsCoverageWhileAnOldRequestIsStillSuspended() {
        val connection = FakeConnection()
        val server = ServerGuide(Instant.parse("2027-01-15T08:00:00Z"))
        val release = CompletableDeferred<Unit>()
        var admitted = 0
        var cancelled = false
        try {
            connection.session.publish(server.connected())
            showDestination(connection) {
                if (++admitted == 1) {
                    try {
                        release.await()
                    } finally {
                        cancelled = !currentCoroutineContext().isActive
                    }
                }
            }
            compose.runOnIdle {
                assertEquals(1, admitted)
                connection.session.replaceGeneration(server.connected())
            }
            compose.runOnIdle {
                assertEquals("Replacement session acquires the same window", 2, admitted)
                assertTrue("Old request was cancelled", cancelled)
            }
        } finally {
            release.complete(Unit)
            connection.close()
        }
    }

    @Test
    @Config(
        qualifiers = "en-rUS-w1024dp-h558dp-land-xhdpi",
        instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"],
    )
    fun channelDayTabAndPreviouslyOpenedDayDoNotWaitForMapping() {
        val connection = FakeConnection()
        val noon = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(noon)
        val tomorrow = EpgEvent.create(
            EventId(800), fixture.first.id, Instant.parse("2027-01-16T12:00:00Z"),
            Instant.parse("2027-01-16T13:00:00Z"), title = "Saturday programme",
        )
        val channels = connection.channels()
        val worker = StandardTestDispatcher()
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        var active by mutableStateOf(true)
        var passes = 0
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                passes++
                worker.dispatch(context, block)
            }
        }
        val saved24Hour = AppClock.systemUses24Hour
        fun finishMapping() {
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.waitForIdle()
        }
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(noon.toEpochMilliseconds()))
            compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
            connection.session.publish(fixture.connected(epg = EpgSnapshot.create(fixture.snapshot.events + tomorrow)))
            showChannelDestination(
                connection, fixture.first.id, mappingDispatcher = dispatcher, channels = channels,
                lifecycleOwner = owner, active = { active },
            )
            finishMapping()
            compose.onNodeWithText("Evening News").assertIsDisplayed()
            compose.onNodeWithText("Tomorrow").performClick()
            compose.onNodeWithText("Tomorrow").assertIsSelected()
            finishMapping()
            compose.onNodeWithText("Saturday programme").assertIsDisplayed()
            val revised = EpgSnapshot.create(fixture.refreshedEpg("Revised Friday programme").events + tomorrow)
            compose.runOnIdle { connection.session.publish(fixture.connected(epg = revised)) }
            compose.onNodeWithText("Today").performClick()
            val returned = compose.onNodeWithText("Evening News").isDisplayed()
            assertTrue("Today returns before the worker runs", returned)
            finishMapping()
            compose.onNodeWithText("Revised Friday programme").assertIsDisplayed()
            val previousPasses = passes
            compose.runOnIdle { active = false }
            compose.runOnIdle { connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Behind Details"))) }
            finishMapping()
            assertEquals("A covered channel page does not map", previousPasses, passes)
            compose.runOnIdle {
                owner.lifecycle.currentState = Lifecycle.State.CREATED
                active = true
                connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Latest programme")))
            }
            finishMapping()
            assertEquals("A stopped channel page does not map", previousPasses, passes)
            compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
            finishMapping()
            compose.onNodeWithText("Latest programme").assertIsDisplayed()
            compose.runOnIdle { channels.selectTag(fixture.news.id) }
            assertFalse("The previous tag's rows are not reused",
                compose.onNodeWithText("Latest programme").isDisplayed())
            finishMapping()
            compose.onNodeWithText("Latest programme").assertIsDisplayed()
            compose.runOnIdle { AppClock.systemUses24Hour = !AppClock.systemUses24Hour }
            assertFalse("A format change waits for reformatted rows",
                compose.onNodeWithText("Latest programme").isDisplayed())
            finishMapping()
            compose.onNodeWithText("Latest programme").assertIsDisplayed()
        } finally {
            AppClock.systemUses24Hour = saved24Hour
            connection.close()
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun channelPageDoesNotShowYesterdaysRowsUnderTodaysTab() {
        val connection = FakeConnection()
        val savedZone = TimeZone.getDefault()
        val before = Instant.parse("2027-01-15T23:59:28Z")
        val boundary = Instant.parse("2027-01-15T23:59:30Z")
        val worker = StandardTestDispatcher()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertTrue(SystemClock.setCurrentTimeMillis(before.toEpochMilliseconds()))
            val fixture = ServerGuide(Instant.parse("2027-01-15T23:29:30Z"))
            connection.session.publish(fixture.connected())
            showChannelDestination(connection, fixture.first.id, mappingDispatcher = worker)
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Evening News").assertIsDisplayed()
            assertTrue(SystemClock.setCurrentTimeMillis(boundary.toEpochMilliseconds()))
            compose.mainClock.advanceTimeBy(2_032)
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Details").performClick()
            assertEquals("On now opens the programme starting at :30", listOf("2"), details)
            assertTrue(SystemClock.setCurrentTimeMillis(boundary.toEpochMilliseconds() + 31_000))
            compose.mainClock.advanceTimeBy(30_032)
            assertEquals("Yesterday's day must not survive midnight while mapping is held",
                false, compose.onNodeWithText("Weather").isDisplayed())
        } finally {
            TimeZone.setDefault(savedZone)
            connection.close()
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun channelPageKeepsAnUncoveredDayUntilCoverageSettles() {
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(now)
        val zone = ZoneId.systemDefault()
        val tomorrow = GuideClock(now.epochSeconds, zone).today.plusDays(1)
        val start = Instant.fromEpochSeconds(tomorrow.atStartOfDay(zone).toEpochSecond())
        val future = EpgEvent.create(
            EventId(800), fixture.first.id, Instant.fromEpochSeconds(start.epochSeconds + 20 * 3600),
            Instant.fromEpochSeconds(start.epochSeconds + 21 * 3600),
            title = "Kept day programme",
        )
        val earlier = (0L until 20).map { hour ->
            val second = start.epochSeconds + hour * 3600
            EpgEvent.create(
                EventId(810 + hour), fixture.first.id, Instant.fromEpochSeconds(second),
                Instant.fromEpochSeconds(second + 3600), title = "Earlier programme $hour",
            )
        }
        var release = CompletableDeferred<Unit>()
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(fixture.connected())
            showChannelDestination(
                connection, fixture.first.id, initialDay = tomorrow, initialProgramId = future.id.value.toString(),
            ) { release.await() }
            val loading = compose.onNodeWithContentDescription(compose.activity.getString(SharedR.string.epg_loading))
            loading.assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(fixture.connected(epg = EpgSnapshot.create(fixture.snapshot.events + earlier)))
            }
            compose.onNodeWithText("Tomorrow").assertIsSelected()
            compose.onNodeWithText("Earlier programme 0").assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(
                    fixture.connected(epg = EpgSnapshot.create(fixture.snapshot.events + earlier + future)),
                )
            }
            assertTrue("The target is revealed when it arrives during coverage",
                compose.onNodeWithText(future.title!!).isDisplayed())
            compose.runOnIdle { release.complete(Unit) }
            compose.runOnIdle {
                release = CompletableDeferred()
                connection.session.replaceGeneration(fixture.connected())
            }
            loading.assertIsDisplayed()
            compose.onNodeWithText(future.title!!).assertDoesNotExist()
            compose.runOnIdle { release.complete(Unit) }
            compose.onNodeWithText("Today").assertIsSelected()
            compose.onNodeWithText("Weather").assertIsDisplayed()
            compose.runOnIdle {
                connection.session.publish(fixture.connected(epg = EpgSnapshot.create(fixture.snapshot.events + future)))
            }
            compose.onNodeWithText("Today").assertIsSelected()
        } finally {
            release.complete(Unit)
            connection.close()
        }
    }

    @Test
    @Config(qualifiers = PHONE, instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun showInGuideRevealsTheFutureProgramAndDetailsOverItsChannelOmitsTheAction() {
        motionScale.scaleFactor = 0f
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(now)
        val zone = ZoneId.systemDefault()
        val tomorrow = GuideClock(now.epochSeconds, zone).today.plusDays(1)
        val start = tomorrow.atStartOfDay(zone).toEpochSecond()
        val tomorrowEvents = (1..24).map { index ->
            EpgEvent.create(
                EventId(800L + index), fixture.first.id, Instant.fromEpochSeconds(start + index * 3600L),
                Instant.fromEpochSeconds(start + index * 3600L + 1800), title = "Tomorrow programme $index",
            )
        }
        val target = tomorrowEvents[19]
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            connection.session.publish(fixture.connected(epg = EpgSnapshot.create(fixture.snapshot.events + tomorrowEvents)))
            val guide = showDestination(connection) {}
            compose.runOnIdle { guide.pageStack.openDetails(target.id.value.toString()) }
            val show = compose.onNodeWithText(compose.activity.getString(R.string.channels_show_in_guide))
            show.performScrollTo().performClick()
            val resources = compose.activity.resources
            val locale = resources.configuration.locales[0]
            val weekdayDay = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEd"), locale)
            compose.onNodeWithText(resources.getString(SharedR.string.channel_schedule_today)).assertIsDisplayed()
            compose.onNodeWithText(resources.getString(SharedR.string.channel_schedule_tomorrow)).assertIsSelected()
            compose.onNodeWithText(weekdayDay.format(tomorrow.plusDays(1))).assertIsDisplayed()
            compose.onNodeWithText(target.title!!).assertIsDisplayed().performClick()
            show.assertDoesNotExist()
            back()
            compose.onNodeWithText(target.title!!).assertIsDisplayed()
            back()
            show.assertExists()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun guideDoesNotServeRowsFromThePreviousTagOrGenerationWhileMappingIsHeld() {
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:00Z")
        val worker = StandardTestDispatcher()
        try {
            assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
            val fixture = ServerGuide(now)
            connection.session.publish(fixture.connected())
            val channelObservation = MutableStateFlow(connection.session.observation.value)
            val channelSession = object : TvheadendSession by connection.session {
                override val observation = channelObservation
            }
            val channels = ChannelsViewModel(
                channelSession, connection.channelTagSettings(), connection.owner.liveProfile,
            )
            showDestination(connection, mappingDispatcher = worker, channels = channels) {}
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Evening News").assertIsDisplayed()
            compose.onNodeWithText("All channels").performClick()
            compose.onNodeWithText("News", substring = false).performClick()
            val hiddenAfterTag = !compose.onNodeWithText("Evening News").isDisplayed()
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Evening News").assertIsDisplayed()
            compose.runOnIdle {
                connection.session.replaceGeneration(fixture.connected(epg = fixture.refreshedEpg("Reconnected News")))
            }
            val hiddenAfterReconnect = !compose.onNodeWithText("Evening News").isDisplayed()
            assertEquals("Previous tag and generation rows are hidden",
                listOf(true, true), listOf(hiddenAfterTag, hiddenAfterReconnect))
            worker.scheduler.runCurrent()
            assertFalse("The new guide must wait for its own channel scope",
                compose.onNodeWithText("Reconnected News").isDisplayed())
            compose.runOnIdle { channelObservation.value = connection.session.observation.value }
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.onNodeWithText("Reconnected News").assertIsDisplayed()
        } finally {
            connection.close()
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun coverageFollowsLocalMidnightWithoutWaitingForUtcMidnight() {
        val savedZone = TimeZone.getDefault()
        val connection = FakeConnection()
        val before = Instant.parse("2027-01-15T22:59:58Z")
        val windows = mutableListOf<Instant>()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Vienna"))
            assertTrue(SystemClock.setCurrentTimeMillis(before.toEpochMilliseconds()))
            connection.session.publish(ServerGuide(before).connected())
            showDestination(connection) { windows += it }
            compose.runOnIdle { assertEquals(listOf(Instant.parse("2027-01-15T23:00:00Z")), windows) }
            assertTrue(SystemClock.setCurrentTimeMillis(before.toEpochMilliseconds() + 5_000))
            compose.mainClock.advanceTimeBy(5_016)
            compose.runOnIdle {
                assertEquals("Coverage and the shown local day roll together", Instant.parse("2027-01-16T23:00:00Z"), windows.last())
            }
        } finally {
            connection.close()
            TimeZone.setDefault(savedZone)
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun unchangedGuideMapsOnceWithinAMinuteAndUpdatesAtTheBoundary() {
        val connection = FakeConnection()
        val noon = Instant.parse("2027-01-15T12:00:00Z")
        val before = noon.toEpochMilliseconds() + 29 * 60_000 + 50_000
        withMappingTrace {
            try {
                val guide = ServerGuide(noon)
                connection.session.publish(guide.connected())
                assertTrue(SystemClock.setCurrentTimeMillis(before))
                showDestination(connection) {}
                compose.onNodeWithText("Evening News").assertIsDisplayed()
                assertTrue(SystemClock.setCurrentTimeMillis(before + 5_000))
                compose.mainClock.advanceTimeBy(5_016)
                compose.runOnIdle { assertEquals("No remap within the same minute", 1, guideMappings()) }
                val entries = guide.withRecordingSize(512)
                compose.runOnIdle { connection.session.publish(guide.connected(entries = entries)) }
                compose.runOnIdle { assertEquals("Recording size does not change the Guide", 1, guideMappings()) }
                compose.runOnIdle { connection.session.publish(guide.connected(entries, epg = guide.refreshedEpg())) }
                compose.runOnIdle { assertEquals("No remap for an event outside the shown window", 1, guideMappings()) }
                compose.runOnIdle {
                    connection.session.publish(guide.connected(entries, epg = guide.refreshedEpg("Updated News")))
                }
                compose.onNodeWithText("Updated News").assertIsDisplayed()
                compose.runOnIdle { assertEquals("One mapping for one visible publication", 2, guideMappings()) }
                assertTrue(SystemClock.setCurrentTimeMillis(before + 10_000))
                compose.mainClock.advanceTimeBy(5_016)
                compose.onNodeWithText("Weather").assertIsDisplayed()
                compose.onAllNodesWithText("Updated News").assertCountEquals(0)
                compose.runOnIdle { assertEquals("The minute wakes the mapper", 3, guideMappings()) }
            } finally {
                connection.close()
            }
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun guideRestoresItsPlaceAndLetsAnExpiredDayFallBackToToday() {
        val now = Instant.parse("2027-01-15T12:00:00Z")
        assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
        val connection = FakeConnection()
        val fixture = ServerGuide(now)
        val zone = ZoneId.systemDefault()
        val today = GuideClock(now.epochSeconds, zone).today
        val tomorrow = today.plusDays(1)
        val missingDay = today.plusDays(90)
        val tomorrowThrough = Instant.fromEpochSeconds(tomorrow.plusDays(1).atStartOfDay(zone).toEpochSecond())
        val missingThrough = Instant.fromEpochSeconds(missingDay.plusDays(1).atStartOfDay(zone).toEpochSecond())
        val start = Instant.fromEpochSeconds(tomorrow.atStartOfDay(zone).toEpochSecond())
        val future = EpgEvent.create(EventId(800), fixture.second.id, start,
            Instant.fromEpochSeconds(start.epochSeconds + 3600), title = "Kept day programme")
        val current = EpgEvent.create(EventId(801), fixture.second.id, now, fixture.snapshot.events.first().stop,
            title = "Current day programme")
        val firstSnapshot = fixture.connected(epg = EpgSnapshot.create(listOf(current)))
        val refilled = fixture.connected(epg = EpgSnapshot.create(listOf(current, future)))
        var release = CompletableDeferred<Unit>()
        val requestedWindows = mutableListOf<Instant>()
        val session = connection.withCoverage { through ->
            requestedWindows += through
            if (through == tomorrowThrough || through == missingThrough) release.await()
        }
        val factory = viewModelFactory {
            initializer {
                GuideViewModel(
                    session, createSavedStateHandle(), EmptyCoroutineContext, mappingDispatcher = Dispatchers.Main.immediate,
                )
            }
        }
        val kept = GuideSelection(day = tomorrow)
        try {
            motionScale.scaleFactor = 0f
            val savedState = Bundle()
            Robolectric.buildActivity(ComponentActivity::class.java).create().use { original ->
                val guide = ViewModelProvider.create(original.get(), factory)[GuideViewModel::class]
                guide.selectDay(tomorrow)
                guide.selectJump(1L)
                guide.pageStack.openChannel(fixture.second.id.value.toString(), tomorrow)
                guide.pageStack.openDetails(fixture.snapshot.events.first().id.value.toString())
                original.saveInstanceState(savedState)
            }
            Robolectric.buildActivity(ComponentActivity::class.java).create(savedState).use { restored ->
                val guide = ViewModelProvider.create(restored.get(), factory)[GuideViewModel::class]
                assertEquals(
                    "A fresh Guide restores the day, but not the jump",
                    kept,
                    guide.selection.value,
                )
                assertTrue("A fresh Guide does not restore its page stack", guide.pageStack.pages.isEmpty())
                connection.session.publish(firstSnapshot)
                val channels = connection.channels()
                val presentation = connection.presentation()
                compose.setContent {
                    MaterialTheme(colorScheme = TouchDarkColors) {
                        val dvr = viewModel { DvrControls(connection.session, connection.noticeCenter) }
                        DestinationFrame(initialDestination = Destination.Guide) {
                            GuideDestination(
                                guide, channels, presentation, listOf(Destination.Guide), playingId = null,
                                onWatch = null, dvr = dvr, onOpenConnections = {}, onSignIn = {},
                            )
                        }
                    }
                }
                compose.runOnIdle {
                    assertEquals(
                        "The Guide must not forget a kept day while coverage is pending",
                        kept,
                        guide.selection.value,
                    )
                    assertEquals(tomorrowThrough, requestedWindows.last())
                }
                val loading = compose.onNodeWithContentDescription(compose.activity.getString(SharedR.string.epg_loading))
                loading.assertIsDisplayed()
                compose.onNodeWithText(current.title!!).assertDoesNotExist()
                compose.runOnIdle {
                    connection.session.publish(refilled)
                    release.complete(Unit)
                }
                val keptDayLabel = compose.activity.getString(SharedR.string.channel_schedule_tomorrow)
                compose.onNodeWithText(keptDayLabel).assertIsDisplayed()
                compose.onNode(isSelectable() and hasText(fixture.second.name!!)).performClick()
                compose.onNodeWithText(future.title!!).assertIsDisplayed()
                compose.runOnIdle { assertEquals(kept, guide.selection.value) }

                compose.runOnIdle {
                    release = CompletableDeferred()
                    if (missingDay != tomorrow) guide.selectDay(missingDay)
                    connection.session.replaceGeneration(firstSnapshot)
                }
                loading.assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals("The replacement session is still loading the kept day",
                        kept.copy(day = missingDay), guide.selection.value)
                }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
                compose.onNodeWithText("Today").assertIsDisplayed()
                compose.onNodeWithText(current.title!!).assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals(
                        "The day is forgotten once coverage settles without it", kept.copy(day = null), guide.selection.value,
                    )
                    assertEquals("Do not retry an unreachable day", 1, requestedWindows.count { it == missingThrough })
                    guide.selectDay(today.minusDays(1))
                }
                compose.onNodeWithText(current.title!!).assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals("An expired day is forgotten", kept.copy(day = null), guide.selection.value)
                }
            }
        } finally {
            release.complete(Unit)
            connection.close()
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun returningToGuideShowsTheLastMappingWithoutDoingItAgain() {
        val connection = FakeConnection()
        val noon = Instant.parse("2027-01-15T12:00:00Z")
        var shown by mutableStateOf(true)
        withMappingTrace {
            try {
                assertTrue(SystemClock.setCurrentTimeMillis(noon.toEpochMilliseconds()))
                connection.session.publish(ServerGuide(noon).connected())
                showDestination(connection, shown = { shown }) {}
                compose.onNodeWithText("Evening News").assertIsDisplayed()
                compose.runOnIdle { shown = false }
                compose.onAllNodesWithText("Evening News").assertCountEquals(0)
                compose.runOnIdle { shown = true }
                compose.onNodeWithText("Evening News").assertIsDisplayed()
                compose.runOnIdle { assertEquals("Re-entry reuses the previous mapping", 1, guideMappings()) }
            } finally {
                connection.close()
            }
        }
    }

    private fun withMappingTrace(test: () -> Unit) {
        val info = compose.activity.applicationInfo
        val original = info.flags
        info.flags = original or ApplicationInfo.FLAG_DEBUGGABLE
        ShadowLog.clear()
        try {
            test()
        } finally {
            info.flags = original
        }
    }

    @Test
    @Config(instrumentedPackages = ["at.bernhardberger.tvhplayer.ui.common.TimeConverterKt"])
    fun aStoppedGuideMapsOnlyTheLatestInputsWhenItStartsAgain() {
        val connection = FakeConnection()
        val now = Instant.parse("2027-01-15T12:00:55Z")
        val fixture = ServerGuide(now)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        var shown by mutableStateOf(true)
        val worker = StandardTestDispatcher()
        var dispatchedPass: Job? = null
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchedPass = context[Job]
                worker.dispatch(context, block)
            }
        }
        fun finishMapping() {
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.waitForIdle()
        }
        withMappingTrace {
            try {
                assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds()))
                compose.runOnIdle {
                    owner.lifecycle.currentState = Lifecycle.State.STARTED
                    connection.session.publish(fixture.connected())
                }
                val guide = showDestination(
                    connection, shown = { shown }, mappingDispatcher = dispatcher, lifecycleOwner = owner,
                ) {}
                finishMapping()
                compose.onNodeWithText("Evening News").assertIsDisplayed()
                assertEquals(1, guideMappings())
                val previous = guide.mapped.value
                val publishedPass = dispatchedPass
                compose.runOnIdle {
                    connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Interrupted News")))
                }
                val interrupted = compose.runOnIdle {
                    // Main is suspended in this pass while its worker is held on virtual time.
                    val pass = checkNotNull(dispatchedPass)
                    assertTrue("The new pass reached the worker dispatcher", pass !== publishedPass && pass.isActive)
                    owner.lifecycle.currentState = Lifecycle.State.CREATED
                    connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Missed News")))
                    pass
                }
                finishMapping()
                assertTrue("Stopping cancels the dispatched pass", interrupted.isCancelled)
                assertTrue("Stopping keeps the last published result", previous === guide.mapped.value)
                assertTrue(SystemClock.setCurrentTimeMillis(now.toEpochMilliseconds() + 5_000))
                compose.mainClock.advanceTimeBy(5_016)
                compose.runOnIdle {
                    connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Latest News")))
                }
                finishMapping()
                compose.runOnIdle {
                    assertEquals("A stopped Guide must not map on the minute tick", 1, guideMappings())
                    assertTrue("No abandoned result was published", previous === guide.mapped.value)
                    owner.lifecycle.currentState = Lifecycle.State.STARTED
                }
                finishMapping()
                compose.onNodeWithText("Latest News").assertIsDisplayed()
                assertEquals("Resume maps the latest data and minute together", 2, guideMappings())
                compose.runOnIdle { shown = false }
                compose.onAllNodesWithText("Latest News").assertCountEquals(0)
                compose.runOnIdle {
                    connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("New News")))
                }
                compose.runOnIdle {
                    assertEquals("A hidden Guide does not map a new publication", 2, guideMappings())
                    shown = true
                }
                finishMapping()
                compose.onNodeWithText("New News").assertIsDisplayed()
                assertEquals("Re-entry maps the latest publication once", 3, guideMappings())
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun aNewGuideInputSupersedesARequestInTheSameUiTurn() {
        val connection = FakeConnection()
        val noon = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(noon)
        val viewModel = connection.guide()
        val channels = connection.channels()
        val context = compose.activity
        withMappingTrace {
            try {
                compose.runOnIdle { connection.session.publish(fixture.connected()) }
                compose.runOnIdle {
                    fun request(observation: at.bernhardberger.tvheadend.sdk.core.SessionObservation) =
                        viewModel.map(
                            context,
                            GuideMappingInput(
                                channels.scope.value, ConnectionUiState.Ready, false, observation,
                                GuideSelection(), GuideClock(noon.epochSeconds, ZoneOffset.UTC),
                                Configuration(context.resources.configuration), true, null, null,
                            ),
                        )

                    request(connection.session.observation.value)
                    connection.session.publish(fixture.connected(epg = fixture.refreshedEpg("Updated News")))
                    request(connection.session.observation.value)
                }
                compose.runOnIdle {
                    assertEquals("Only the latest queued Guide input maps", 1, guideMappings())
                    assertEquals("Updated News", viewModel.mapped.value?.state?.channels?.first()?.programs?.first()?.title)
                }
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun anInFlightFirstGuideCanPublishWhileEpgUpdatesAreQueued() {
        val connection = FakeConnection()
        val noon = Instant.parse("2027-01-15T12:00:00Z")
        val fixture = ServerGuide(noon)
        val worker = StandardTestDispatcher()
        val viewModel = GuideViewModel(
            connection.session, SavedStateHandle(), EmptyCoroutineContext, mappingDispatcher = worker,
        )
        val channels = connection.channels()
        val context = compose.activity
        val receiver = CoroutineScope(Dispatchers.Unconfined)
        val shown = mutableListOf<String>()
        try {
            receiver.launch {
                viewModel.mapped.collect {
                    it?.state?.channels?.firstOrNull()?.programs?.firstOrNull()?.title?.let(shown::add)
                }
            }
            compose.runOnIdle { connection.session.publish(fixture.connected()) }
            val scope = channels.scope.value
            fun input(title: String): GuideMappingInput {
                connection.session.publish(fixture.connected(epg = fixture.refreshedEpg(title)))
                return GuideMappingInput(
                    scope, ConnectionUiState.Ready, false, connection.session.observation.value,
                    GuideSelection(), GuideClock(noon.epochSeconds, ZoneOffset.UTC),
                    Configuration(context.resources.configuration), true, null, null,
                )
            }
            val first = input("First available guide")
            val intermediate = input("Intermediate guide")
            val latest = input("Latest guide")
            assertEquals(listOf("epg"), intermediate.changesFrom(first))
            assertEquals(listOf("epg"), latest.changesFrom(intermediate))
            compose.runOnIdle { viewModel.map(context, first) }
            compose.runOnIdle {
                viewModel.map(context, intermediate)
                viewModel.map(context, latest)
            }
            worker.scheduler.runCurrent()
            compose.waitForIdle()
            worker.scheduler.runCurrent()
            compose.runOnIdle {
                assertEquals(listOf("First available guide", "Latest guide"), shown)
            }
        } finally {
            receiver.cancel()
            connection.close()
        }
    }

    private fun guideMappings() =
        ShadowLog.getLogsForTag("TouchArtwork").count { it.msg.startsWith("mapped Guide ") }

    private fun showDestination(
        connection: FakeConnection,
        shown: () -> Boolean = { true },
        mappingDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        lifecycleOwner: LifecycleOwner? = null,
        channels: ChannelsViewModel = connection.channels(),
        destinations: List<Destination> = listOf(Destination.Guide),
        onCoverage: suspend (Instant) -> Unit,
    ): GuideViewModel {
        val session = connection.withCoverage(onCoverage)
        val guide = GuideViewModel(
            session, SavedStateHandle(), EmptyCoroutineContext, mappingDispatcher = mappingDispatcher,
        )
        val presentation = connection.presentation()
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                val dvr = viewModel { DvrControls(session, connection.noticeCenter) }
                CompositionLocalProvider(LocalLifecycleOwner provides (lifecycleOwner ?: LocalLifecycleOwner.current)) {
                    if (shown()) DestinationFrame(initialDestination = Destination.Guide) { destination ->
                        if (destination != Destination.Guide) return@DestinationFrame
                        GuideDestination(
                            guide, channels, presentation, destinations, playingId = null, onWatch = null,
                            dvr = dvr, onOpenConnections = {}, onSignIn = {},
                        )
                    }
                }
            }
        }
        return guide
    }

    private fun FakeConnection.withCoverage(onCoverage: suspend (Instant) -> Unit): TvheadendSession =
        object : TvheadendSession by session {
            override val epgRepository = object : EpgRepository by session.epgRepository {
                override suspend fun acquireCoverageBatch(
                    currentSession: CurrentSessionObservation,
                    channelIds: List<ChannelId>,
                    through: Instant,
                ) = session.epgRepository.acquireCoverageBatch(currentSession, channelIds, through).also {
                    onCoverage(through)
                }
            }
        }

    private fun show(
        fixture: GuideState,
        channel: String? = null,
        open: String? = null,
        detailsId: String? = null,
        taps: MutableSharedFlow<Destination> = MutableSharedFlow(),
        state: () -> GuideState = { fixture },
        onOverviewViewport: ((List<String>) -> Unit)? = null,
        detailsFixture: List<ProgramDetails> = emptyList(),
        extraDetails: ProgramDetails? = null,
        inShell: Boolean = false,
        channelFixture: ChannelPageState? = null,
        over: @Composable () -> Unit = {},
    ) {
        val stack = ProgramPageStack()
        channel?.let { stack.openChannel(it) }
        detailsId?.let(stack::openDetails)
        val openDetails: (String?) -> Unit = {
            details += it
            it?.let(stack::openDetails)
        }
        var selectedDay by mutableStateOf<Int?>(null)
        val pageActions = channelPageActions()
        val actions = GuideActions(
            onWatch = { watched += it },
            onRecord = {},
            onRecordOptions = {},
            onDetails = openDetails,
            onAiring = extraDetails?.let { openDetails },
            onDay = {
                selectedDays += it
                selectedDay = it
            },
            onJump = {},
            onTag = {},
            onCancel = { cancelled += it },
            onStop = { stopped += it },
            onOverviewViewport = onOverviewViewport,
            onChannel = { stack.openChannel(it) },
        )
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                val current = state()
                val pages = detailsFixture + glassHarborDetails() + listOfNotNull(extraDetails)
                DestinationFrame(initialDestination = Destination.Guide) {
                    val screen: @Composable () -> Unit = {
                        GuideScreen(
                            current.copy(selectedDay = selectedDay ?: current.selectedDay), actions,
                            details = stack.pages.filterIsInstance<GuidePageKey.Details>().mapNotNull { key ->
                                pages.firstOrNull { it.id == key.programId }?.let { key to it }
                            }.toMap(),
                            initiallyOpen = open, pageStack = stack,
                            channelPage = { entry, _, back ->
                                val page = channelFixture ?: channelPageFixture(
                                    byChannelFixture().channels.first { it.id == entry.channelId }, LocalContext.current,
                                )
                                ChannelPageContent(page, back, openDetails, {}, pageActions)
                            },
                        )
                    }
                    if (inShell) screen()
                    else CompositionLocalProvider(LocalDestinationReselections provides taps, content = screen)
                }
                over()
            }
        }
    }

    private fun channelRows() = compose.onNode(hasTestTag("channel-program-rows"))

    private fun channelPageActions() = GuideActions(
        onWatch = null, onRecord = {}, onRecordOptions = null, onDay = {}, onJump = {}, onTag = {},
        onCancel = { cancelled += it }, onStop = { stopped += it },
    )

    private fun showChannelFixture(fixture: ChannelPageState, inPane: Boolean) {
        var selected by mutableStateOf(fixture.selectedDay)
        val actions = channelPageActions()
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                val margin = if (inPane) WideBrowseMargin else CompactBrowseMargin
                CompositionLocalProvider(LocalBrowseMargin provides margin) {
                    ChannelPageContent(
                        fixture.copy(selectedDay = selected), {}, { details += it }, {
                            selectedDays += fixture.days.keys.indexOf(it)
                            selected = it
                        }, actions, inPane = inPane,
                    )
                }
            }
        }
    }

    private fun showChannelDestination(
        connection: FakeConnection,
        id: ChannelId,
        mappingDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        initialDay: LocalDate? = null,
        initialProgramId: String? = null,
        channels: ChannelsViewModel = connection.channels(),
        lifecycleOwner: LifecycleOwner? = null,
        active: () -> Boolean = { true },
        onWatch: ((String, BrowseContextAction, String?) -> Unit)? = null,
        onCoverage: suspend (Instant) -> Unit = {},
    ) {
        val session = connection.withCoverage(onCoverage)
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                CompositionLocalProvider(LocalLifecycleOwner provides (lifecycleOwner ?: LocalLifecycleOwner.current)) {
                    ChannelPage(
                        session, channels, id.value.toString(), {}, { details += it }, {}, {}, {},
                        initialDay = initialDay, initialProgramId = initialProgramId, active = active(),
                        mappingDispatcher = mappingDispatcher, acquisitionContext = EmptyCoroutineContext,
                        onWatch = onWatch,
                    )
                }
            }
        }
    }

    /** A line of parts too narrow for all of them drops whole parts from its end; none is cut by an ellipsis. */
    private fun assertPartLinesWhole() {
        val lines = compose.onAllNodes(hasText(" • ", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue(lines.isNotEmpty())
        lines.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse(layout.layoutInput.text.text, (0 until layout.lineCount).any(layout::isLineEllipsized))
        }
    }

    /** Ridge Light's "13m left • Documentary" is too wide for its narrow row: the genre stands last and goes. */
    private fun assertTimeLeftStays() {
        compose.onAllNodesWithText("13m left", useUnmergedTree = true).onFirst().assertIsDisplayed()
        compose.onAllNodes(hasText("13m left • Documentary"), useUnmergedTree = true).assertCountEquals(0)
    }

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun capture(name: String, canvas: TouchCanvas) = compose.captureTouch(GROUP, name, canvas)

    private companion object {
        const val GROUP = "slice4"
        const val TABLET = "en-rUS-w1280dp-h800dp-land-xhdpi"
        const val UPRIGHT = "en-rUS-w800dp-h1280dp-port-xhdpi"
        const val PHONE = "en-rUS-w412dp-h892dp-port-xhdpi"
        const val COASTAL_MILES_SYNOPSIS_START = "Along the northern coast road"
    }
}
