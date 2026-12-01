package at.bernhardberger.tvhplayer.ui.screens

import android.app.Application
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import at.bernhardberger.tvhplayer.testutil.pressKey
import at.bernhardberger.tvhplayer.testutil.setContentWithArtworkSampling
import at.bernhardberger.tvhplayer.stores.ChannelAccentStore
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import coil3.SingletonImageLoader
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvheadend.sdk.core.ArtworkId
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.CapabilityAccess
import at.bernhardberger.tvheadend.sdk.core.Channel
import at.bernhardberger.tvheadend.sdk.core.ChannelCatalog
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelRepositoryState
import at.bernhardberger.tvheadend.sdk.core.ChannelTag
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.DvrRepositoryState
import at.bernhardberger.tvheadend.sdk.core.DvrSnapshot
import at.bernhardberger.tvheadend.sdk.core.EpgCoverage
import at.bernhardberger.tvheadend.sdk.core.EpgEvent
import at.bernhardberger.tvheadend.sdk.core.EpgEpisode
import at.bernhardberger.tvheadend.sdk.core.EpgRating
import at.bernhardberger.tvheadend.sdk.core.EpgRepositoryState
import at.bernhardberger.tvheadend.sdk.core.EpgSnapshot
import at.bernhardberger.tvheadend.sdk.core.EventId
import at.bernhardberger.tvheadend.sdk.core.ServerCapabilities
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.TagScopeFallback
import at.bernhardberger.tvhplayer.core.ChannelScopeVisibility
import at.bernhardberger.tvhplayer.images.ChannelAccents
import at.bernhardberger.tvhplayer.settings.ChannelsView
import at.bernhardberger.tvhplayer.testutil.FixtureArt
import at.bernhardberger.tvhplayer.testutil.ImageLoaderRule
import at.bernhardberger.tvhplayer.ui.AppDestination
import at.bernhardberger.tvhplayer.ui.ChannelsKey
import at.bernhardberger.tvhplayer.ui.GuideKey
import at.bernhardberger.tvhplayer.ui.HomeKey
import at.bernhardberger.tvhplayer.ui.SIDEBAR_SCENE_DESTINATION
import at.bernhardberger.tvhplayer.ui.appDestinationContentTransform
import at.bernhardberger.tvhplayer.ui.navigateTopLevel
import at.bernhardberger.tvhplayer.ui.rememberAppNavBackStack
import at.bernhardberger.tvhplayer.ui.rememberSidebarGuideSceneStrategy
import at.bernhardberger.tvhplayer.ui.LocalWarmPlayback
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import at.bernhardberger.tvhplayer.ui.components.SideRail
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.playback.AppPlaybackTarget
import at.bernhardberger.tvhplayer.ui.components.ChannelPlaybackIndicator
import at.bernhardberger.tvhplayer.ui.components.LiveViewerPosition
import at.bernhardberger.tvhplayer.ui.components.LocalLivePosition
import at.bernhardberger.tvhplayer.ui.components.LocalChannelAccents
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingChannel
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingIndicator
import at.bernhardberger.tvhplayer.ui.components.LocalWatchingTarget
import at.bernhardberger.tvhplayer.ui.components.ProvideArtworkSession
import at.bernhardberger.tvhplayer.ui.components.railNowPlaying
import at.bernhardberger.tvhplayer.viewmodels.resolveChannelScopeState
import coil3.ImageLoader
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Production Channels inside the production rail over the fictional fixture line-up.
 * Channels 8-18 are picon-only: no EPG. Channel 2 carries the long German name and title;
 * channel 6 has EPG without art. The view lives here as the app keeps it, so View options apply.
 */
internal class ChannelsLayoutFixture(
    private val compose: ComposeContentTestRule,
    private val images: ImageLoaderRule,
    private val accents: ChannelAccents? = null,
) {
    private val testAccents = accents ?: ChannelAccents(ChannelAccentStore(), EmptyCoroutineContext) { _, _ -> null }
    var selected by mutableStateOf<ChannelId?>(null)
    var channelsView by mutableStateOf(ChannelsView())
    var plays = 0
    lateinit var view: View
    var shownObservation by mutableStateOf(SessionObservation.create())
        private set

    fun publishChannelCatalog(catalog: ChannelCatalog, synchronizing: Boolean = false) {
        val previous = shownObservation
        val channels = if (synchronizing) ChannelRepositoryState.Synchronizing(catalog)
            else ChannelRepositoryState.Current(catalog)
        shownObservation = SessionObservation.create(previous.sessionState, channels, previous.epgState, previous.dvrState)
    }

    val context: Application get() = ApplicationProvider.getApplicationContext()
    // This fixture is instrumented: use the same Robolectric wall clock as its guide and screen.
    fun programmeArt(channelId: ChannelId) = shownObservation.eventAt(
        channelId, Instant.fromEpochSeconds(System.currentTimeMillis() / 1000),
    )?.image

    fun show(
        view: ChannelsView,
        imageLoader: ImageLoader? = null,
        tags: Boolean = true,
        manyTags: Boolean = false,
        playerReturn: PlayerReturnFocus? = null,
        scale: Float = 1f,
        warmPlayback: Boolean = false,
        allChannels: Boolean = true,
        emptyGroup: Boolean = false,
        recordingNow: Int? = null,
        scheduledNext: Int? = null,
        video: android.graphics.Bitmap? = null,
        guidePending: Boolean = false,
        firstTitle: String? = null,
        guide: Boolean = false,
        presentation: Boolean = false,
        playingLive: ChannelId? = null,
        channelCount: Int = LINE_UP.size,
        tagNotice: Boolean = false,
        portrait: Boolean = false,
        channelOnlyRecording: Int? = null,
        captureObservation: SessionObservation? = null,
        initialTag: ChannelTagId? = null,
    ) {
        val observation = captureObservation ?: observation(tags, manyTags, emptyGroup, recordingNow, scheduledNext, guidePending, firstTitle,
            presentation, channelCount, portrait, channelOnlyRecording)
        shownObservation = observation
        // All channels is opt-in under Settings: hiding it shows the tags only.
        val visibility = if (allChannels) ChannelScopeVisibility() else ChannelScopeVisibility(
            configured = true, allChannelsVisible = false,
            visibleTagIds = observation.channelCatalogForDisplay?.tags.orEmpty().map { it.id }.toSet(),
        )
        selected = playerReturn?.playingChannelId
        channelsView = view
        images.install((imageLoader ?: SingletonImageLoader.get(context)).newBuilder()
            .coroutineContext(Dispatchers.Main.immediate)
            .fetcherCoroutineContext(Dispatchers.Main.immediate)
            .decoderCoroutineContext(Dispatchers.Main.immediate)
            .build())
        // Live at the live edge, as the runtime reports it while browse keeps the channel warm.
        val nowPlaying = playingLive?.let {
            railNowPlaying(AppPlaybackTarget.Live(it), AppPlaybackState.Playing, observation, null, false)
        }
        val livePosition = mutableStateOf(playingLive?.let { LiveViewerPosition(it, System.currentTimeMillis() / 1000, behindLive = false) })
        compose.setContentWithArtworkSampling {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale),
                LocalChannelAccents provides testAccents,
                LocalWarmPlayback provides warmPlayback,
                LocalWatchingTarget provides nowPlaying?.target,
                LocalWatchingChannel provides playingLive,
                LocalWatchingIndicator provides if (playingLive != null) ChannelPlaybackIndicator.PLAYING else ChannelPlaybackIndicator.NONE,
                LocalLivePosition provides livePosition.takeIf { playingLive != null },
            ) {
                TVHeadendPlayerTheme {
                    this@ChannelsLayoutFixture.view = LocalView.current
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        // A still standing in for the live video behind the screen.
                        video?.let {
                            androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            at.bernhardberger.tvhplayer.ui.WarmPlaybackScrim()
                        }
                        val backStack = rememberAppNavBackStack(ChannelsKey)
                        ProvideArtworkSession(observation.currentSession) {
                        SideRail(
                            rootRoute = AppDestination.HOME, availableDestinations = setOf(AppDestination.HOME, AppDestination.CHANNELS, AppDestination.GUIDE, AppDestination.RECORDINGS, AppDestination.SETTINGS),
                            currentRoute = if (backStack.last() == GuideKey) AppDestination.GUIDE else AppDestination.CHANNELS,
                            onRootBack = {},
                            onNavigate = { route ->
                                if (guide) backStack.navigateTopLevel(if (route == AppDestination.GUIDE) GuideKey else ChannelsKey)
                            },
                            nowPlaying = nowPlaying,
                            livePauseAvailable = true,
                            programmeAt = { channelId, atSec -> observation.eventAt(channelId, Instant.fromEpochSeconds(atSec)) },
                            animateNowPlaying = false,
                            nowSecProvider = { System.currentTimeMillis() / 1000 },
                        ) { padding, drawerActive ->
                            if (!guide) {
                                Channels(padding, !drawerActive, shownObservation, visibility, playerReturn, tagNotice, initialTag)
                            } else {
                                // The app's browse scene: the drawer's focus moves between Channels and a bare Guide.
                                NavDisplay(
                                    backStack = backStack,
                                    onBack = {},
                                    sceneStrategies = listOf(rememberSidebarGuideSceneStrategy(drawerActive, backStack.last())),
                                    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                                    transitionSpec = { appDestinationContentTransform() },
                                    entryProvider = entryProvider {
                                        entry<HomeKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.HOME)) {
                                            Box(Modifier.fillMaxSize())
                                        }
                                        entry<ChannelsKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.CHANNELS)) {
                                            Channels(padding, !drawerActive && backStack.last() == ChannelsKey, shownObservation, visibility, playerReturn, tagNotice, initialTag)
                                        }
                                        entry<GuideKey>(metadata = mapOf(SIDEBAR_SCENE_DESTINATION to AppDestination.GUIDE)) {
                                            Box(Modifier.fillMaxSize().testTag("guide-page"))
                                        }
                                    },
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Channels(
        padding: PaddingValues,
        initialFocusEnabled: Boolean,
        observation: SessionObservation,
        visibility: ChannelScopeVisibility,
        playerReturn: PlayerReturnFocus?,
        tagNotice: Boolean,
        initialTag: ChannelTagId?,
    ) {
        var activeTag by remember { mutableStateOf(initialTag) }
        val scope = resolveChannelScopeState(observation.channelState, activeTag, visibility)
        val playbackChannelId = LocalWatchingChannel.current
        val playbackIndicator = if (playbackChannelId != null) LocalWatchingIndicator.current else ChannelPlaybackIndicator.NONE
        ChannelsScreenContent(
            onRecordKey = { null },
            contentPadding = padding,
            initialFocusEnabled = initialFocusEnabled,
            channelScopeState = scope,
            observation = observation,
            tagNotice = tagNotice || scope.scope.fallback == TagScopeFallback.TAG_UNAVAILABLE,
            selectedId = { selected },
            playingChannelId = playerReturn?.playingChannelId,
            playbackChannelId = playbackChannelId,
            playbackIndicator = playbackIndicator,
            playerReturn = playerReturn,
            view = channelsView,
            onViewChange = { channelsView = it },
            connectionUiState = ConnectionUiState.Ready,
            onSelectChannel = { selected = it },
            onSelectTag = { activeTag = it },
            onDismissTagNotice = {},
            onRetryConnection = {},
            onOpenConnectionSettings = {},
            onPlay = { _, _ -> plays++ },
        )
    }

    /** The fictional fixture pack: picons by channel id, programme art from 101. A channel in [withoutPicon] fails like a missing server image. */
    fun fixtureArt(withoutPicon: Set<Int> = emptySet(), portrait: Boolean = false): ImageLoader = FixtureArt.imageLoader(context, buildMap {
        PICONS.forEachIndexed { index, name ->
            if (index + 1 !in withoutPicon) put(ArtworkId(index + 1), FixtureArt.picon(name))
        }
        ART.forEachIndexed { index, name ->
            put(ArtworkId(101 + index), FixtureArt.art(if (portrait && index == 5) "glass-harbor-poster-2x3" else name))
        }
    })

    fun key(key: Key) {
        compose.pressKey(key)
    }

    fun awaitFocus(target: SemanticsMatcher) {
        compose.mainClock.advanceTimeUntil(10_000) {
            compose.onAllNodes(target and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(target and isFocused()).assertIsFocused().assertIsDisplayed()
    }

    private fun observation(
        tags: Boolean, manyTags: Boolean, emptyGroup: Boolean, recordingNow: Int?, scheduledNext: Int?,
        guidePending: Boolean, firstTitle: String?, presentation: Boolean,
        channelCount: Int, portrait: Boolean, channelOnlyRecording: Int?,
    ): SessionObservation {
        // Longer wall scenes repeat the fictional networks as additional channel numbers,
        // reusing their picons; the extra channels deliberately have no programme data.
        val channels = List(channelCount) { index ->
            val (name, _) = LINE_UP[index % LINE_UP.size]
            Channel.create(
                // The README scene keeps every name short; the long German one is a layout case.
                id = ChannelId(index + 1L), name = if (presentation && index == 1) "Harbor Sport" else name, number = index + 1L,
                icon = ChannelIcon.ImageCache(ArtworkId(index % LINE_UP.size + 1)),
                tagIds = if (manyTags) listOfNotNull(ChannelTagId(1).takeIf { index < 6 }, ChannelTagId(2L + index % (TAG_NAMES.size - 1)))
                    else listOf(ChannelTagId(if (index < 6) 1 else 2)),
            )
        }
        val channelTags = when {
            !tags -> emptyList()
            manyTags -> TAG_NAMES.mapIndexed { index, name ->
                val id = ChannelTagId(index + 1L)
                ChannelTag.create(id, name = name, channelIds = channels.filter { it.tagIds?.contains(id) == true }.map { it.id })
            }
            else -> listOfNotNull(
                ChannelTag.create(ChannelTagId(1), name = "Favorites", channelIds = channels.take(6).map { it.id }),
                ChannelTag.create(ChannelTagId(2), name = "Entertainment", channelIds = channels.drop(6).map { it.id }),
                ChannelTag.create(ChannelTagId(9), name = "Radio", channelIds = emptyList()).takeIf { emptyGroup },
            )
        }
        val now = System.currentTimeMillis() / 1000
        val events = channels.mapIndexedNotNull { index, channel ->
            // The README scene gives picon-only Lantern Hour a programme too, so no visible card is empty.
            val title = "Glass Harbor".takeIf { portrait && index == 5 }
                ?: firstTitle.takeIf { index == 0 } ?: (if (presentation && index == 1) "Harbor Kickoff" else null)
                ?: (if (presentation && index == 7) "Stories by Lamplight" else null)
                ?: LINE_UP.getOrNull(index)?.second ?: return@mapIndexedNotNull null
            // The presentation lineup shares the Guide's 20:15 evening, including the running match.
            val minutes = if (presentation) listOf(-15 to 45, -45 to 90, -15 to 30, -10 to 35,
                -55 to 10, -75 to 15, -75 to 105).getOrNull(index) else null
            val switch = now + (minutes?.second ?: (25 + index * 5)) * 60
            listOf(
                EpgEvent.create(
                    id = EventId(channel.id.value * 100), channelId = channel.id,
                    start = Instant.fromEpochSeconds(now + (minutes?.first ?: -(10 + index * 7)) * 60),
                    stop = Instant.fromEpochSeconds(switch),
                    title = title,
                    // Only the first programme has a subtitle, as EIT supplies one beside the title.
                    subtitle = "Winter on the ridge".takeIf { index == 0 },
                    // A rich XMLTV programme: genre, episode, year and age rating.
                    genre = "Documentary".takeIf { index == 0 },
                    episode = EpgEpisode(null, null, 2, 5, 3, 10, null, null, "S2 E3").takeIf { index == 0 },
                    copyrightYear = 2024L.takeIf { index == 0 },
                    rating = EpgRating(12, "XMLTV:12", null, null, null, null).takeIf { index == 0 },
                    summary = if (portrait && index == 5) "A quiet drama about night-shift workers in a harbour glass workshop."
                        else SYNOPSES.getOrElse(index) { "Short stories read aloud, one each evening." },
                    // The Kettle Hour deliberately has no art: the immersive picon fallback.
                    image = ArtworkId(101 + index).takeIf { (index != 5 || portrait) && index < ART.size },
                    nextEventId = EventId(channel.id.value * 100 + 1),
                ),
                EpgEvent.create(
                    id = EventId(channel.id.value * 100 + 1), channelId = channel.id,
                    start = Instant.fromEpochSeconds(switch),
                    stop = Instant.fromEpochSeconds(switch + 60 * 60),
                    title = if (portrait && index == 5) "The Kettle Hour" else NEXT_TITLES.getOrElse(index) { "Night Readings" },
                ),
            )
        }.flatten()
        return SessionObservation.create(
            sessionState = SessionState.Ready(
                ServerCapabilities.create(streaming = CapabilityAccess.ALLOWED, dvrWrite = CapabilityAccess.ALLOWED),
            ),
            channelState = ChannelRepositoryState.Current(ChannelCatalog.create(channels, channelTags)),
            // A first connection whose guide is still on its way has no snapshot yet.
            epgState = if (guidePending) EpgRepositoryState.Synchronizing(null) else EpgRepositoryState.Current(
                EpgSnapshot.create(
                    events = events,
                    coverages = channels.map {
                        EpgCoverage.create(
                            channelId = it.id,
                            coveredFrom = Instant.fromEpochSeconds(now - 86400),
                            coveredTo = Instant.fromEpochSeconds(now + 7 * 86400),
                        )
                    },
                ),
            ),
            // Channel n's current programme is event n00, its next n01.
            dvrState = DvrRepositoryState.Current(DvrSnapshot.create(entries = listOfNotNull(
                channelOnlyRecording?.let {
                    DvrEntry.create(DvrEntryId(3), channelId = ChannelId(it.toLong()), eventId = EventId(it * 100L + 2),
                        state = DvrEntryState.RECORDING, start = Instant.fromEpochSeconds(now - 3_600),
                        stop = Instant.fromEpochSeconds(now + 600),
                        stopExtraMinutes = 5.minutes)
                },
                recordingNow?.let {
                    DvrEntry.create(DvrEntryId(1), channelId = ChannelId(it.toLong()), eventId = EventId(it * 100L),
                        state = DvrEntryState.RECORDING)
                },
                scheduledNext?.let {
                    DvrEntry.create(DvrEntryId(2), channelId = ChannelId(it.toLong()), eventId = EventId(it * 100L + 1),
                        state = DvrEntryState.SCHEDULED)
                },
            ))),
        )
    }

    companion object {
        /** Channel name to current programme, in fixture-pack line-up order. */
        val LINE_UP = listOf(
            "Ridge Earth" to "Ridge Light",
            "Harbor Sport International Fußballübertragungen HD" to
                "Harbor Kickoff: Harbor FC gegen Amber Town – Live aus dem Flutlichtstadion",
            "Northline News" to "Northline Tonight",
            "Kite Kids" to "Paper Kite Tales",
            "Ion Frame" to "Ion Wake",
            "Amber Stage" to "The Kettle Hour",
            "Harbor Lights" to "Harbor Lights Live",
            "Lantern Hour" to null,
            "Little Orbit" to null,
            "Glass Drama" to null,
            "Northline World" to null,
            "River Court" to null,
            "Landfunk 1" to null,
            "Reedfen 4" to null,
            "Coastal Miles" to null,
            "Roundtable" to null,
            "Foundry Docs" to null,
            "Quiet Hours" to null,
        )

        /** Fixture-pack names, by channel id; programme art follows at 101 + index. */
        val PICONS = listOf(
            "ridge-earth", "harbor-sport", "northline-news", "kite-kids", "ion-frame", "amber-stage",
            "harbor-lights", "lantern-hour", "little-orbit", "glass-drama", "northline-world", "river-court",
            "landfunk-1", "reedfen-4", "coastal-miles", "roundtable", "foundry-docs", "quiet-hours",
        )
        val ART = listOf("ridge-light", "harbor-kickoff", "northline-tonight", "paper-kite-tales", "ion-wake", "kettle-hour", "harbor-lights-live")
        private val SYNOPSES = listOf(
            "Seasonal mountain light, forests and weather moving over a ridge.",
            "Match coverage from a floodlit stadium as Harbor FC meet Amber Town.",
            "Evening studio news from a regional desk with two anchors.",
            "2D animation about a paper kite over painted hills.",
            "Sci-fi anime: a courier rides a magnetic rail through Ion Harbor.",
            "A warm kitchen programme about broths, bread and weeknight pans.",
            "A small-hall concert with a quartet.",
        )
        private val NEXT_TITLES = listOf("Tide Watch", "River Court", "Field Desk", "Little Orbit", "Lantern Road", "Glass Harbor", "Harbor Lights Live")
        private val TAG_NAMES = listOf(
            "Favorites", "Nachrichten und Wetter", "Sport", "Kinder und Familie", "Dokumentationen",
            "Unterhaltung", "Regionalprogramme", "Musik",
        )
    }
}
