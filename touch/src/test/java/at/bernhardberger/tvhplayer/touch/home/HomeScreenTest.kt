package at.bernhardberger.tvhplayer.touch.home

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvheadend.sdk.core.ArtworkId
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.AppArtworkSource
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.images.ChannelAccents
import at.bernhardberger.tvhplayer.stores.ChannelAccentStore
import at.bernhardberger.tvhplayer.touch.recordings.RecordingDay
import at.bernhardberger.tvhplayer.touch.recordings.RecordingLinePart
import at.bernhardberger.tvhplayer.touch.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.touch.testutil.ServerGuide
import at.bernhardberger.tvhplayer.touch.testutil.TouchCanvas
import at.bernhardberger.tvhplayer.touch.testutil.TouchFixtureArt
import at.bernhardberger.tvhplayer.touch.testutil.captureTouch
import at.bernhardberger.tvhplayer.touch.ui.ArtworkModels
import at.bernhardberger.tvhplayer.touch.ui.LocalChannelAccents
import at.bernhardberger.tvhplayer.touch.ui.TouchDarkColors
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import coil3.request.transformations
import java.time.Duration
import java.time.LocalDate
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import at.bernhardberger.tvhplayer.presentation.R as SharedR

/**
 * Review captures of Home against the round 37 drawings, in the fixture pack's line-up. Cards
 * name their art `picon:<channel>`, drawn through the app's picon models, and `art:<name>`; the
 * fake loader runs each request's transformations, so the picture's logo corner and the logo's
 * tone are measured as on a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val images = ImageLoaderRule(Interceptor { chain ->
        val bitmap = fixtureArt(chain.request.data)
        if (bitmap == null) {
            ErrorResult(null, chain.request, IllegalStateException("No fixture art"))
        } else {
            val drawn = chain.request.transformations.fold(bitmap) { image: Bitmap, transform ->
                transform.transform(image, chain.size)
            }
            SuccessResult(drawn.asImage(), chain.request, DataSource.MEMORY)
        }
    })

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-xhdpi")
    fun tablet() {
        val state = mutableStateOf(HomeState(scene()))
        show(state)
        capture("tablet-home", TouchCanvas.TABLET)
        // The links stay their text's size, but take a full touch target.
        val links = compose.onAllNodes(
            hasClickAction() and (hasText(label(SharedR.string.home_all_scheduled)) or
                hasText(label(SharedR.string.home_all_recordings))),
        ).fetchSemanticsNodes()
        val target = with(compose.density) { MinimumTouchTarget.toPx() }
        assertEquals(true, links.isNotEmpty())
        links.forEach { link ->
            assertEquals(true, link.touchBoundsInRoot.height >= target && link.touchBoundsInRoot.width >= target)
        }

        state.value = HomeState(scene(playing = true))
        capture("tablet-home-playing", TouchCanvas.TABLET)

        // No channel has a logo: the contained cards start with the name, the pictures carry it in the logo's place.
        val noLogos = scene().map { row -> row.copy(cards = row.cards.map { it.copy(logoModel = null) }) }
        state.value = HomeState(noLogos)
        capture("tablet-home-no-logo", TouchCanvas.TABLET)
    }

    @Test
    @Config(qualifiers = "en-rUS-w800dp-h1280dp-port-xhdpi")
    fun tabletUpright() {
        show(mutableStateOf(HomeState(scene())))
        capture("tablet-upright-home", TouchCanvas.TABLET_UPRIGHT)
    }

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h892dp-port-xhdpi")
    fun phone() {
        show(mutableStateOf(HomeState(scene(phone = true))))
        capture("phone-home", TouchCanvas.PHONE)
    }

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-xhdpi")
    fun keepsTheTopWhenServerSectionsArriveAboveRecentChannels() {
        val rows = scene()
        val state = mutableStateOf(HomeState(rows.filter { it.kind == HomeSectionKind.RECENT_CHANNELS }))
        show(state)
        val top = compose.onNodeWithText(label(SharedR.string.home_recent_channels))
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top

        compose.runOnIdle { state.value = HomeState(rows) }

        val first = compose.onNodeWithText(label(SharedR.string.home_now_playing))
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertEquals(top, first, 0f)
    }

    private fun show(state: androidx.compose.runtime.State<HomeState>) {
        compose.setContent {
            val rows = state.value.rows.map { row ->
                row.copy(cards = row.cards.map { it.copy(logoModel = it.logoModel?.let(picons::get)) })
            }
            MaterialTheme(colorScheme = TouchDarkColors) {
                // MainActivity's channel accents, sampled from the fixture picons, give the logo tiles their ground.
                CompositionLocalProvider(LocalChannelAccents provides accents) {
                    val actions = HomeActions(onTap = {}, onShowAll = {}, onOpenSettings = {})
                    HomeScreen(state.value.copy(rows = rows), actions)
                }
            }
        }
    }

    /** The fixture picons as the app's own artwork models, so their accents follow the picon rule as on a device. */
    private val session = FakeTvheadendSession(ServerGuide(Instant.fromEpochSeconds(0)).connected())
    private val picons = PICONS.withIndex().associate { (index, name) ->
        "$PICON$name" to checkNotNull(
            ArtworkModels(session).logo(ChannelIcon.ImageCache(ArtworkId(index + 1)), session.observation.value),
        )
    }
    private val accents = ChannelAccents(ChannelAccentStore(), Dispatchers.Unconfined) { _, id ->
        "picon-${id.value}"
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun capture(name: String, canvas: TouchCanvas) = compose.captureTouch("slice4", name, canvas)

    private val decoded = mutableMapOf<String, Bitmap>()

    private fun fixtureArt(model: Any?): Bitmap? {
        val name = when (model) {
            is AppArtworkSource -> PICONS.getOrNull(model.id.value - 1)?.let { "$PICON$it" }
            is String -> model.takeIf { it.startsWith(ART) }
            else -> null
        } ?: return null
        return decoded.getOrPut(name) {
            if (name.startsWith(PICON)) TouchFixtureArt.picon(name.removePrefix(PICON))
            else TouchFixtureArt.art(name.removePrefix(ART))
        }
    }
}

private const val PICON = "picon:"
private val MinimumTouchTarget = 48.dp

/** The fixture pack's picons the scene names, in the order of their artwork ids. */
private val PICONS = listOf("harbor-sport", "ridge-earth", "ion-frame", "amber-stage", "kite-kids", "northline-news")
private const val ART = "art:"

/** Round 37's scene: Harbor Sport recording, the evening's bookings, two shows to pick up and more. */
private fun scene(playing: Boolean = false, phone: Boolean = false): List<HomeRow> {
    val now = listOfNotNull(
        channel("ridge-earth", "Ridge Earth", "Ridge Light", left = 17, progress = .64f, playing = true)
            .takeIf { playing },
        HomeCard(
            "recording:harbor", "Harbor Sport",
            listOf(RecordingLinePart.Episode("Harbor Kickoff"), RecordingLinePart.Until("10:15 PM")),
            "Harbor Sport", "${PICON}harbor-sport", progress = .1f, bar = HomeBar.Recording, recording = true,
            tap = HomeTap.Resume("1"),
        ),
    )
    val upcoming = listOf(
        booked("ridge-earth", "Ridge Earth", "Snowline", null, "10:00 PM"),
        booked("ion-frame", "Ion Frame", "Lantern Road", null, "10:05 PM"),
        booked("amber-stage", "Amber Stage", "Glass Harbor", "Mon", "7:50 PM"),
        booked("kite-kids", "Kite Kids", "Paper Kite Tales", "Tue", "8:00 AM"),
    )
    val resume = listOf(
        resume("ridge-earth", "Ridge Earth", "Tide Watch", "still-tide-watch", "S1 E5", 38, .3f),
        resume("harbor-sport", "Harbor Sport", "Harbor Kickoff", "harbor-kickoff", "Westvale – Ridge Town", 52, .5f),
        resume("amber-stage", "Amber Stage", "Glass Harbor", "glass-harbor", "S2 E3", 62, .1f),
        resume("ion-frame", "Ion Frame", "Lantern Road", "lantern-road", null, 91, .05f),
        resume("kite-kids", "Kite Kids", "Little Orbit", "little-orbit", "S1 E9", 6, .8f),
    )
    val recent = listOf(
        channel("amber-stage", "Amber Stage", "Glass Harbor", left = 30, progress = .5f),
        channel("northline-news", "Northline News", "Northline Tonight", left = 13, progress = .78f),
        channel("ion-frame", "Ion Frame", "Ion Wake", left = 41, progress = .3f),
        channel("kite-kids", "Kite Kids", "Paper Kite Tales", left = 22, progress = .55f),
    )
    val recorded = listOf(
        recorded("northline-news", "Northline News", "Northline Tonight", "northline-tonight", RecordingDay.Today),
        recorded("amber-stage", "Amber Stage", "The Kettle Hour", "kettle-hour", RecordingDay.Yesterday),
        recorded("harbor-sport", "Harbor Sport", "River Court", "river-court", RecordingDay.Yesterday),
        recorded("northline-news", "Northline News", "Field Desk", "field-desk", RecordingDay.On(LastMonday, false)),
    )
    return listOf(
        HomeRow(HomeSectionKind.CURRENT_ACTIVITY, HomeRowStyle.Contained, null, now),
        HomeRow(
            HomeSectionKind.UPCOMING, HomeRowStyle.Contained, HomeShowAll.Scheduled,
            if (phone) upcoming.take(PHONE_UPCOMING_LIMIT) else upcoming,
        ),
        HomeRow(HomeSectionKind.CONTINUE_WATCHING, HomeRowStyle.Picture, HomeShowAll.Recordings, resume),
        HomeRow(HomeSectionKind.RECENT_CHANNELS, HomeRowStyle.Contained, null, recent),
        HomeRow(HomeSectionKind.RECENTLY_RECORDED, HomeRowStyle.Picture, HomeShowAll.Recordings, recorded),
    )
}

private val LastMonday = LocalDate.of(2026, 11, 23)

private fun channel(id: String, name: String, title: String, left: Long, progress: Float, playing: Boolean = false) =
    HomeCard(
        "channel:$id", name,
        listOf(RecordingLinePart.Episode(title), RecordingLinePart.Left(Duration.ofMinutes(left))),
        name, "$PICON$id", progress = progress, bar = if (playing) HomeBar.Watched else HomeBar.Live,
        playing = playing, tap = HomeTap.Watch(id),
    )

/** Upcoming's line as the mapper writes it: the time alone today, else the weekday in the same part. */
private fun booked(id: String, name: String, title: String, day: String?, time: String) = HomeCard(
    "upcoming:$title", name,
    listOf(RecordingLinePart.Episode(title), RecordingLinePart.Time(listOfNotNull(day, time).joinToString(" "))),
    name, "$PICON$id", scheduled = true, tap = HomeTap.Open(HomeShowAll.Scheduled, title),
)

private fun resume(
    id: String,
    name: String,
    title: String,
    art: String,
    episode: String?,
    left: Long,
    progress: Float,
) = HomeCard(
    "picture:$title", title,
    listOfNotNull(episode?.let(RecordingLinePart::Episode), RecordingLinePart.Left(Duration.ofMinutes(left))),
    name, "$PICON$id", "$ART$art", progress = progress, bar = HomeBar.Watched,
    tap = HomeTap.Resume(title),
)

private fun recorded(id: String, name: String, title: String, art: String, day: RecordingDay) = HomeCard(
    "picture:$title", title,
    listOf(RecordingLinePart.Episode(name), RecordingLinePart.Day(day), RecordingLinePart.Time("12:15 PM")),
    name, "$PICON$id", "$ART$art", bar = HomeBar.Watched, tap = HomeTap.Open(HomeShowAll.Recordings, title),
)
