package at.bernhardberger.tvhplayer.ui.components

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.core.ArtworkId
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ProgrammeImage
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.ServerProfile
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.AppArtworkSource
import at.bernhardberger.tvhplayer.core.ProgrammePicture
import at.bernhardberger.tvhplayer.images.ArtworkLogoCorner
import at.bernhardberger.tvhplayer.core.programmeArtwork
import at.bernhardberger.tvhplayer.core.programmeArtworkModel
import at.bernhardberger.tvhplayer.core.programmeBackdrop
import at.bernhardberger.tvhplayer.core.programmeStill
import at.bernhardberger.tvhplayer.core.recordingArtwork
import at.bernhardberger.tvhplayer.core.recordingBackdrop
import at.bernhardberger.tvhplayer.core.recordingStill
import at.bernhardberger.tvhplayer.ui.screens.ProgrammeContextMenu
import at.bernhardberger.tvhplayer.ui.screens.ChannelsImmersiveBackground
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.BrowseMotionPolicy
import at.bernhardberger.tvhplayer.ui.LocalWarmPlayback
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.RemoteArtworkUrl
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.testutil.setContentWithArtworkSampling
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import coil3.request.ErrorResult
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app's artwork context follows the session, not the observation: guide updates leave logos
 * alone, and before Ready so do updates of the same profile.
 */
@OptIn(ExperimentalTvheadendApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ArtworkContextTest {
    @get:Rule val images = ImageLoaderRule()
    @get:Rule val compose = createComposeRule()
    private val requests = mutableListOf<Any>()
    private val sampleRequests = mutableListOf<Any>()
    private var logoCompositions = 0
    private var observationCompositions = 0
    private val sampleGate = CompletableDeferred<Unit>()

    @After fun releaseSamples() { sampleGate.complete(Unit) }

    @Test fun paneReplacementAndCardLegacyFallbackShowTheirPictures() {
        val failed = ChannelIcon.parse("https://192.0.2.1/programme.png") as ChannelIcon.RemoteUrl
        val legacy = ChannelIcon.parse("https://192.0.2.1/legacy.png") as ChannelIcon.RemoteUrl
        val preferred = ChannelIcon.ImageCache(ArtworkId(2))
        val art = mutableStateOf<ChannelIcon>(failed)
        val selection = mutableStateOf(ProgrammePicture(preferred))
        val reservedCorners = mutableStateOf(emptySet<ArtworkLogoCorner>())
        show(FakeTvheadendSession(observation(ready, 1)), failedModels = setOf(failed.url)) {
            TVHeadendPlayerTheme {
                Column {
                    ProgrammePanePicture(art.value, ChannelIcon.ImageCache(LOGO), ChannelId(1), "pane-logo",
                        Modifier.size(268.dp, 151.dp))
                    val card = rememberProgrammePicture(selection.value)
                    ProgrammeArtwork(failed, ChannelIcon.ImageCache(LOGO), null,
                        Modifier.size(268.dp, 151.dp).testTag("programme-picture"),
                        plateModifier = Modifier.testTag("card-corner-logo"),
                        takenCorners = reservedCorners.value, pictureLoad = card)
                }
            }
        }
        compose.onNodeWithTag("pane-logo").assertExists()
        assertTrue(requests.any { it is AppArtworkSource && it.id == LOGO })
        val corner = compose.onNodeWithTag("card-corner-logo", useUnmergedTree = true)
        corner.assertExists()
        compose.runOnIdle { selection.value = ProgrammePicture(preferred, legacy) }
        corner.assertExists()
        compose.runOnIdle { selection.value = ProgrammePicture(failed) }
        corner.assertDoesNotExist()
        compose.runOnIdle { selection.value = ProgrammePicture(failed, legacy) }
        compose.waitForIdle()
        assertTrue("The card requests the legacy picture after the typed picture fails", legacy.url in requests)
        // The logo belongs in the picture's corner, not in the centered logo-only fallback.
        corner.assertExists()
        compose.runOnIdle {
            reservedCorners.value = ArtworkLogoCorner.entries.toSet() - ArtworkLogoCorner.TOP_END
        }
        val pictureBounds = compose.onNodeWithTag("programme-picture").getUnclippedBoundsInRoot()
        val logoBounds = corner.getUnclippedBoundsInRoot()
        assertTrue("The card moves its logo to the remaining top-end corner",
            logoBounds.left > (pictureBounds.left + pictureBounds.right) / 2 &&
                logoBounds.bottom < (pictureBounds.top + pictureBounds.bottom) / 2)
        compose.runOnIdle { art.value = requireNotNull(ChannelIcon.parse("https://192.0.2.1/replacement.png")) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeUntil { compose.onAllNodesWithTag("pane-logo").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("pane-logo").assertDoesNotExist()
    }

    @Test fun failedImmersivePictureRevealsLegacyOnlyAfterItsImageAndTintAreReady() {
        // The glow/tint can still be baking when the backdrop's virtual load deadline reveals it.
        val revealTimeout = BrowseMotionPolicy.backdropLoadTimeoutMs + BrowseMotionPolicy.backdropSettleMs +
            BrowseMotionPolicy.backdropIntervalMs
        // Let the previous reveal's interval and the logo crossfade elapse, but not the load deadline.
        val readyRevealWindow = BrowseMotionPolicy.backdropIntervalMs + BrowseMotionPolicy.backdropSettleMs
        val failed = ChannelIcon.parse("https://192.0.2.1/programme.png") as ChannelIcon.RemoteUrl
        val legacy = ChannelIcon.parse("https://192.0.2.1/replacement.png") as ChannelIcon.RemoteUrl
        val laterLegacy = ChannelIcon.parse("https://192.0.2.1/later.png") as ChannelIcon.RemoteUrl
        val art = mutableStateOf(ProgrammePicture(failed))
        val renderGate = CompletableDeferred<Unit>()
        val laterRenderGate = CompletableDeferred<Unit>()
        val observation = observation(ready, 1)
        val refreshed = mutableStateOf(observation)
        show(FakeTvheadendSession(observation), failedModels = setOf(failed.url), sampleGate = sampleGate,
            gatedRenders = mapOf(legacy.url to renderGate, laterLegacy.url to laterRenderGate)) {
            TVHeadendPlayerTheme {
                ChannelsImmersiveBackground(listOf(requireNotNull(observation.channel(ChannelId(1)))),
                    { ChannelId(1) }, refreshed.value, { 0L }, 0.dp, 0.dp,
                    modifier = Modifier.size(960.dp, 540.dp), picture = { art.value })
            }
        }
        compose.onNodeWithTag("channels-logo-glow").assertExists()
        compose.mainClock.advanceTimeUntil(timeoutMillis = revealTimeout) {
            compose.onAllNodesWithTag("channels-immersive-picon").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.runOnIdle { art.value = ProgrammePicture(failed, legacy) }
        compose.waitForIdle()
        assertTrue("Immersive requests the legacy picture after the typed picture fails", legacy.url in requests)
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.runOnIdle { renderGate.complete(Unit) }
        compose.mainClock.advanceTimeBy(readyRevealWindow)
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.runOnIdle { sampleGate.complete(Unit) }
        compose.mainClock.advanceTimeUntil(timeoutMillis = revealTimeout) {
            compose.onAllNodesWithTag("channels-immersive-picon").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("channels-logo-glow").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-picon").assertDoesNotExist()
        compose.onNodeWithTag("channels-immersive-art").assertExists()
        assertTrue("Immersive samples the legacy picture", legacy.url in sampleRequests)
        val attempts = requests.count { it == failed.url }
        compose.runOnIdle {
            refreshed.value = observation(ready, 2)
            art.value = ProgrammePicture(failed)
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeUntil(timeoutMillis = revealTimeout) {
            compose.onAllNodesWithTag("channels-immersive-picon").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("Returning to the picture retries its transient failure", requests.count { it == failed.url } > attempts)

        // Reverse the ordering: with tint available first, the logo still waits for the picture.
        compose.runOnIdle { art.value = ProgrammePicture(failed, laterLegacy) }
        compose.mainClock.advanceTimeBy(readyRevealWindow)
        assertTrue("Immersive has requested the later legacy picture and sampled its tint",
            laterLegacy.url in requests && laterLegacy.url in sampleRequests)
        compose.onNodeWithTag("channels-immersive-picon").assertExists()
        compose.runOnIdle { laterRenderGate.complete(Unit) }
        compose.mainClock.advanceTimeUntil(timeoutMillis = revealTimeout) {
            compose.onAllNodesWithTag("channels-immersive-picon").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("channels-immersive-art").assertExists()
    }

    @Test fun immersiveDefaultPicturePrefersTheTypedBackdropAndFallsBackToLegacy() {
        val legacy = ArtworkId(2)
        val backdrop = ArtworkId(3)
        val legacyObservation = observation(ready, 1, image = legacy)
        val typedObservation = observation(ready, 1, image = ArtworkId(4), backdropImage = ProgrammeImage.ImageCache(backdrop))
        val shown = mutableStateOf(typedObservation)
        show(FakeTvheadendSession(typedObservation)) {
            TVHeadendPlayerTheme {
                ChannelsImmersiveBackground(listOf(requireNotNull(typedObservation.channel(ChannelId(1)))),
                    { ChannelId(1) }, shown.value, { 0L }, 0.dp, 0.dp,
                    modifier = Modifier.size(960.dp, 540.dp))
            }
        }
        fun renderedIds() = requests.filterIsInstance<AppArtworkSource>().map { it.id }.toSet()
        val typed = renderedIds()
        compose.runOnIdle {
            requests.clear()
            shown.value = legacyObservation
        }
        compose.waitForIdle()
        val fallback = renderedIds()
        assertEquals("Default immersive render selection (typed, then legacy)", listOf(setOf(backdrop), setOf(legacy)),
            listOf(typed, fallback))
    }

    @Test fun failedTypedDetailsPictureShowsTheLogoAndCanUseNewLegacyArtwork() {
        val remote = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/programme.png"))
        val observation = observation(ready, 1)
        val previous = requireNotNull(observation.event(EventId(1)))
        val legacy = ArtworkId(2)
        val framedLegacy = ArtworkId(3)
        val missingLegacy = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/missing.png"))
        val nextBackdrop = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/next.png"))
        val nextBackdropReady = CompletableDeferred<Unit>()
        val unusedLegacy = ArtworkId(4)
        fun event(image: ArtworkId? = null, backdrop: RemoteArtworkUrl = remote, id: EventId = previous.id) =
            EpgEvent.create(id, previous.channelId, previous.start, previous.stop,
                title = previous.title, image = image, backdropImage = ProgrammeImage.Remote(backdrop))
        val shown = mutableStateOf(event().withRemoteImage(missingLegacy))
        val warm = mutableStateOf(false)
        show(FakeTvheadendSession(observation), failedModels = setOf(remote.url, missingLegacy.url),
            gatedRenders = mapOf(nextBackdrop.url to nextBackdropReady)) {
            TVHeadendPlayerTheme {
                CompositionLocalProvider(LocalWarmPlayback provides warm.value) {
                    ProgrammeDetailsPage(shown.value, null, observation.channel(ChannelId(1)), 0L, emptyList(), {}, {})
                }
            }
        }
        assertTrue("Details renders the typed backdrop", requests.any { it == remote.url })
        assertTrue("Details samples the typed backdrop", sampleRequests.any { it == remote.url })
        assertTrue("Details tries the missing legacy picture", missingLegacy.url in requests)
        compose.onNodeWithTag("details-logo-glow").assertExists()
        compose.onNodeWithTag("details-hero").assertDoesNotExist()
        compose.runOnIdle { shown.value = event() }
        compose.onNodeWithTag("details-logo-glow").assertExists()
        val typedAttempts = requests.count { it == remote.url }
        compose.runOnIdle { shown.value = event(legacy) }
        compose.waitForIdle()
        assertTrue("Details tries a new legacy picture after an earlier terminal failure of the same typed backdrop",
            requests.any { it is AppArtworkSource && it.id == legacy })
        assertTrue("Details samples the legacy picture after the typed backdrop fails",
            sampleRequests.any { it is AppArtworkSource && it.id == legacy })
        compose.onNodeWithTag("details-hero").assertExists()
        compose.onNodeWithTag("details-logo-glow").assertDoesNotExist()
        val browseAttempts = requests.count { it == remote.url }
        compose.runOnIdle {
            shown.value = event()
            warm.value = true
        }
        compose.onNodeWithTag("details-framed-art", useUnmergedTree = true).assertExists()
        val framedAttempts = requests.count { it == remote.url }
        assertTrue("The framed hero tries the typed backdrop", framedAttempts > browseAttempts)
        compose.runOnIdle { shown.value = event(framedLegacy) }
        compose.waitForIdle()
        assertTrue("The framed hero tries the new legacy picture without a fresh error callback",
            requests.any { it is AppArtworkSource && it.id == framedLegacy })
        assertEquals(framedAttempts, requests.count { it == remote.url })
        assertEquals("Browsing carries the failure without retrying the typed backdrop", typedAttempts, browseAttempts)

        compose.runOnIdle { shown.value = event() }
        compose.onNodeWithTag("programme-fallback-mark", useUnmergedTree = true).assertExists()
        compose.runOnIdle {
            requests.clear()
            shown.value = event(unusedLegacy, nextBackdrop, EventId(2))
        }
        compose.waitForIdle()
        assertTrue("The previous hero error must not select the next programme's fallback",
            requests.none { it is AppArtworkSource && it.id == unusedLegacy })
        assertTrue("The framed hero requests the new preferred backdrop", nextBackdrop.url in requests)
        compose.runOnIdle { nextBackdropReady.complete(Unit) }
    }

    @Test fun programmeRemotePictureUsesTheRemoteLogoPath() {
        val remote = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/programme.png"))
        val event = EpgEvent.create(EventId(1), ChannelId(1), Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(3600))
            .withRemoteImage(remote)
        assertEquals(remote.url, programmeArtwork(event)?.let { programmeArtworkModel(it, null) })
        // The SDK makes a cache selector and a remote URL mutually exclusive for one image.
        val cached = EpgEvent.create(event.id, event.channelId, event.start, event.stop, image = LOGO)
        assertEquals(AppArtworkSource(null, LOGO), programmeArtwork(cached)?.let { programmeArtworkModel(it, null) })
        for (legacy in listOf(event, cached)) {
            assertEquals(programmeArtwork(legacy)?.let { ProgrammePicture(it) }, programmeBackdrop(legacy))
            assertEquals(programmeArtwork(legacy)?.let { ProgrammePicture(it) }, programmeStill(legacy))
        }
        // Tvheadend passes XML-escaped ampersands through; the image host needs the real separators.
        val escaped = ChannelIcon.parse("https://192.0.2.1/image.ashx?a=1&amp;b=2&amp;amp;c=3")
        assertEquals("https://192.0.2.1/image.ashx?a=1&b=2&c=3", programmeArtworkModel(requireNotNull(escaped), null))
        val sameModel = EpgEvent.create(event.id, event.channelId, event.start, event.stop,
            backdropImage = ProgrammeImage.Remote(requireNotNull(RemoteArtworkUrl.parse(
                "https://192.0.2.1/image.ashx?a=1&b=2&c=3"))))
            .withRemoteImage(requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/image.ashx?a=1&amp;b=2&amp;amp;c=3")))
        assertNull("The same decoded request is not a fallback", requireNotNull(programmeBackdrop(sameModel)).fallback)
        val observation = observation(ready, guide = 1)
        val still = ArtworkId(2)
        val menuEvent = EpgEvent.create(event.id, event.channelId, event.start, event.stop,
            image = LOGO, stillImage = ProgrammeImage.ImageCache(still))
        val shown = mutableStateOf(menuEvent)
        show(FakeTvheadendSession(observation)) {
            ProgrammeContextMenu(shown.value, null, null, 0, false, observation.currentSession, observation,
                false, { _, _ -> }, {})
        }
        assertEquals(listOf(AppArtworkSource(observation.currentSession, still)), requests)
        compose.runOnIdle {
            requests.clear()
            shown.value = event
        }
        compose.waitForIdle()
        assertTrue("Menu renders a legacy remote picture", requests.singleOrNull() == remote.url)
    }

    @Test fun recordingPictureAndFanartPreferCacheThenRemoteAndKeepTheLogoFallback() {
        val remote = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/recording.png"))
        val fanart = requireNotNull(RemoteArtworkUrl.parse("https://192.0.2.1/fanart.png"))
        val entry = DvrEntry.create(DvrEntryId(1))
        assertNull(recordingArtwork(entry))
        assertEquals(ChannelIcon.parse(remote.url), recordingArtwork(entry.withRemoteImages(remote, fanart)))
        assertEquals(ChannelIcon.parse(fanart.url), recordingArtwork(entry.withRemoteImages(null, fanart)))
        assertEquals(ChannelIcon.ImageCache(LOGO), recordingArtwork(
            DvrEntry.create(entry.id, image = LOGO).withRemoteImages(null, fanart)))
        assertEquals(ChannelIcon.ImageCache(LOGO), recordingArtwork(
            DvrEntry.create(entry.id, fanartImage = LOGO).withRemoteImages(remote, null)))

        for (legacy in listOf(entry, entry.withRemoteImages(null, fanart), DvrEntry.create(entry.id, fanartImage = LOGO))) {
            assertEquals(recordingArtwork(legacy)?.let { ProgrammePicture(it) }, recordingBackdrop(legacy))
            assertEquals(recordingArtwork(legacy)?.let { ProgrammePicture(it) }, recordingStill(legacy))
        }
        val backdrop = ArtworkId(2)
        val typed = DvrEntry.create(entry.id, fanartImage = LOGO,
            backdropImage = ProgrammeImage.ImageCache(backdrop), stillImage = ProgrammeImage.Remote(remote))
        assertEquals(ProgrammePicture(ChannelIcon.ImageCache(backdrop), ChannelIcon.ImageCache(LOGO)), recordingBackdrop(typed))
        assertEquals(ProgrammePicture(requireNotNull(ChannelIcon.parse(remote.url)), ChannelIcon.ImageCache(LOGO)), recordingStill(typed))
        assertEquals(ChannelIcon.ImageCache(LOGO), recordingArtwork(typed))
    }

    @Test fun remoteLogoLoadsBeforeReadyAndKeepsItsModelAtReady() {
        val session = FakeTvheadendSession()
        val icon = ChannelIcon.parse("https://192.0.2.1/logo.png") as ChannelIcon.RemoteUrl
        show(session) { PiconBox(icon, Modifier.size(60.dp, 36.dp), ground = null) }
        assertEquals(listOf(icon.url), requests)
        session.publish(observation(ready, guide = 1))
        compose.waitForIdle()
        assertEquals(listOf(icon.url), requests)
    }

    @Test fun remoteFailureIsFinalBeforeReadyButImageCacheStillWaitsForTheSession() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        images.install(ImageLoader.Builder(app).components {
            add(Interceptor { chain -> ErrorResult(null, chain.request, IllegalStateException("Fixture failure")) })
        }.coroutineContext(Dispatchers.Main.immediate).build())
        var remoteErrors = 0
        var imageCacheErrors = 0
        compose.setContent {
            PiconBox(ChannelIcon.parse("https://192.0.2.1/logo.png"), Modifier.size(60.dp, 36.dp),
                ground = null, onError = { remoteErrors++ })
            PiconBox(ChannelIcon.ImageCache(LOGO), Modifier.size(60.dp, 36.dp),
                ground = null, onError = { imageCacheErrors++ })
        }
        compose.waitForIdle()
        assertEquals(1, remoteErrors)
        assertEquals(0, imageCacheErrors)
    }

    @Test fun aGuideUpdateNeitherRecomposesALogoNorRequestsItAgain() {
        val session = FakeTvheadendSession(observation(ready, guide = 1))
        show(session)
        assertEquals(1, requests.size)
        val logos = logoCompositions
        val seen = observationCompositions

        repeat(3) { session.publish(observation(ready, guide = 2 + it)) }
        compose.waitForIdle()

        assertTrue("the guide updates reached the composition", observationCompositions > seen)
        assertEquals(logos, logoCompositions)
        assertEquals(1, requests.size)
    }

    @Test fun beforeReadyUpdatesOfTheSameProfileNeitherRecomposeALogoNorRequestItAgain() {
        val session = FakeTvheadendSession()
        session.artwork.scriptCached(FIRST)
        session.publish(observation(SessionState.Synchronizing, guide = 1), FIRST)
        show(session)
        assertNull(session.observation.value.currentSession)
        val saved = requests.single() as AppArtworkSource
        assertNotNull("the logo is the saved copy of the observation's profile", saved.saved)
        assertNotNull("whose key names the logo's stored colour", saved.savedKey)
        val logos = logoCompositions
        val seen = observationCompositions

        repeat(3) { session.publish(observation(SessionState.Synchronizing, guide = 2 + it), FIRST) }
        compose.waitForIdle()

        assertTrue("the retained updates reached the composition", observationCompositions > seen)
        assertEquals(logos, logoCompositions)
        assertEquals(listOf<Any>(saved), requests)
    }

    @Test fun beforeReadyAnotherProfilesObservationReplacesTheLogo() {
        val session = FakeTvheadendSession()
        session.artwork.scriptCached(FIRST)
        session.publish(observation(SessionState.Synchronizing, guide = 1), FIRST)
        show(session)
        val first = requests.single() as AppArtworkSource

        session.artwork.scriptCached(SECOND)
        session.publish(observation(SessionState.Synchronizing, guide = 2), SECOND)
        compose.waitForIdle()

        val second = requests.last() as AppArtworkSource
        assertEquals(2, requests.size)
        assertNotNull(second.saved)
        assertNotEquals(first, second)
    }

    @Test fun aNewSessionReachesTheLogo() {
        val session = FakeTvheadendSession(observation(SessionState.Synchronizing, guide = 1))
        show(session)
        val logos = logoCompositions

        session.publish(observation(ready, guide = 2))
        compose.waitForIdle()

        val current = requireNotNull(session.observation.value.currentSession)
        assertTrue(logoCompositions > logos)
        assertEquals(listOf<Any>(AppArtworkSource(null, LOGO), AppArtworkSource(current, LOGO)), requests)
    }

    @Test fun aPinnedObservationShowsItsSavedLogoAgainOnceItsProfileIsActiveAfterAClear() {
        val session = FakeTvheadendSession()
        session.artwork.scriptCached(FIRST)
        session.publish(observation(SessionState.Synchronizing, guide = 1), FIRST)
        val pinned = session.observation.value
        // An explicit retry: the SDK clears the profile's saved logos while disconnected.
        session.artwork.scriptCached(null)
        session.publish(observation(SessionState.Disconnected, guide = 1), FIRST)
        show(session) { ProvideArtworkSession(null, pinned) { Logo() } }
        assertNull("no saved copy while cleared", (requests.single() as AppArtworkSource).saved)

        session.artwork.scriptCached(FIRST)
        session.publish(observation(SessionState.Synchronizing, guide = 2), FIRST)
        compose.waitForIdle()

        assertNotNull("the pinned observation's saved copy is back", (requests.last() as AppArtworkSource).saved)
    }

    private fun show(
        session: FakeTvheadendSession,
        failedModels: Set<Any> = emptySet(),
        sampleGate: CompletableDeferred<Unit>? = null,
        gatedRenders: Map<Any, CompletableDeferred<Unit>> = emptyMap(),
        content: @Composable () -> Unit = {
            ObservationReader(session)
            Logo()
        },
    ) {
        images.install(ImageLoader.Builder(ApplicationProvider.getApplicationContext<Application>())
            .components {
                add(Interceptor { chain ->
                    if (chain.request.memoryCachePolicy.writeEnabled) {
                        requests += chain.request.data
                        gatedRenders[chain.request.data]?.await()
                    } else {
                        sampleGate?.await()
                        sampleRequests += chain.request.data
                    }
                    if (chain.request.data in failedModels) {
                        ErrorResult(null, chain.request, IllegalStateException("Fixture missing image"))
                    } else {
                        SuccessResult(Bitmap.createBitmap(8, 4, Bitmap.Config.ARGB_8888).asImage(), chain.request, DataSource.MEMORY)
                    }
                })
            }
            .coroutineContext(Dispatchers.Main.immediate)
            .diskCache(null)
            .build())
        compose.setContentWithArtworkSampling {
            ProvideAppArtwork(session, content)
        }
        compose.waitForIdle()
    }

    // Reads the artwork session like every logo and picture does.
    @Composable
    private fun Logo() {
        LocalArtworkContext.current.currentSession
        SideEffect { logoCompositions++ }
        PiconBox(ChannelIcon.ImageCache(LOGO), Modifier.size(60.dp, 36.dp))
    }

    // A screen of the app, which follows every observation.
    @Composable
    private fun ObservationReader(session: FakeTvheadendSession) {
        session.observation.collectAsState().value
        SideEffect { observationCompositions++ }
    }

    private fun observation(
        state: SessionState,
        guide: Int,
        image: ArtworkId? = null,
        backdropImage: ProgrammeImage? = null,
    ) = SessionObservation.create(
        sessionState = state,
        channelState = ChannelRepositoryState.Current(ChannelCatalog.create(listOf(Channel.create(ChannelId(1), name = "One", icon = ChannelIcon.ImageCache(LOGO))))),
        epgState = EpgRepositoryState.Current(EpgSnapshot.create(listOf(EpgEvent.create(EventId(guide.toLong()), ChannelId(1),
            Instant.fromEpochSeconds(0), Instant.fromEpochSeconds(3600), title = "Programme $guide",
            image = image, backdropImage = backdropImage)))),
        dvrState = DvrRepositoryState.Current(DvrSnapshot.create()),
    )

    private companion object {
        val LOGO = ArtworkId(1)
        val FIRST = ServerProfile("first.tvheadend.test")
        val SECOND = ServerProfile("second.tvheadend.test")
        val ready = SessionState.Ready(ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED))
    }
}
