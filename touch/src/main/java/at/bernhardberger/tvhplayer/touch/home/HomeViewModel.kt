package at.bernhardberger.tvhplayer.touch.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi
import at.bernhardberger.tvhplayer.core.HomeInput
import at.bernhardberger.tvhplayer.core.HomePlaying
import at.bernhardberger.tvhplayer.core.HomeSection
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.core.homeSections
import at.bernhardberger.tvhplayer.core.recordingWasRemoved
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlin.time.Instant

/**
 * Home's sections as touch shows them, with the observation and minute they were built from.
 * [awaitsChannels]: channels were watched, but no channel list has been restored or received yet,
 * so their Recent channels cards come with the first one.
 */
internal data class HomeModel(
    val sections: List<HomeSection>,
    val observation: SessionObservation,
    val nowSec: Long,
    val awaitsChannels: Boolean = false,
)

/** The sections touch leaves out: TV's On now, Genres and Expiring soon rows. */
internal val TouchHiddenHomeSections =
    setOf(HomeSectionKind.ON_NOW, HomeSectionKind.GENRES, HomeSectionKind.EXPIRING_SOON)

/** Touch's order: what runs now, what is booked next, then what to pick up again. */
internal val TouchHomeOrder = listOf(
    HomeSectionKind.CURRENT_ACTIVITY,
    HomeSectionKind.UPCOMING,
    HomeSectionKind.CONTINUE_WATCHING,
    HomeSectionKind.RECENT_CHANNELS,
    HomeSectionKind.RECENTLY_RECORDED,
)

/**
 * Home's sections from local data only: the saved recents, the shared channel scope and the
 * session's observation, which shows cached data before the server answers. [state] is null
 * until the scope's settings and the recents have been read once, so the first model is what the
 * app can know at launch; it then follows each change and the minute. It turns null again while
 * the scope still belongs to another session, so no card of the previous server stays tappable.
 */
internal class HomeViewModel(
    channels: ChannelsViewModel,
    lastPlayed: LastPlayedChannelStore,
    nowMillis: () -> Long = System::currentTimeMillis,
    mappingDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val playing = MutableStateFlow<HomePlaying?>(null)

    val state: StateFlow<HomeModel?> =
        homeModels(
            scope = combine(channels.scope, channels.settingsFailure, ::ScopeRead),
            observation = channels.observation,
            recents = combine(lastPlayed.recentChannelIds, lastPlayed.recentRecordingIds, ::Recents),
            playing = playing,
            ticks = minuteTurns(nowMillis),
            nowMillis = nowMillis,
        )
            .flowOn(mappingDispatcher)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What plays now, as the app's player reports it; Right now leads with it. */
    fun setPlaying(value: HomePlaying?) {
        playing.value = value
    }
}

/** One model per change of any input or minute turn, built with the clock read at that moment. */
internal fun homeModels(
    scope: Flow<ScopeRead>,
    observation: Flow<SessionObservation>,
    recents: Flow<Recents>,
    playing: Flow<HomePlaying?>,
    ticks: Flow<Unit>,
    nowMillis: () -> Long,
): Flow<HomeModel?> =
    combine(scope, observation, recents, playing, ticks) { scope, observation, recents, playing, _ ->
        homeModel(scope, observation, recents, playing, nowMillis() / SECOND_MILLIS)
    }.distinctUntilChanged()

internal data class ScopeRead(val scope: ChannelScopeState, val settingsFailed: Boolean)

internal data class Recents(val channels: List<ChannelId>, val recordings: List<DvrEntryId>)

/**
 * The model for one moment, or null while the scope has not been read for [observation]'s
 * session. When the channel settings can't be read, Home goes on without channels.
 */
@OptIn(ExperimentalTvheadendApi::class)
internal fun homeModel(
    read: ScopeRead,
    observation: SessionObservation,
    recents: Recents,
    playing: HomePlaying?,
    nowSec: Long,
): HomeModel? {
    val scope = read.scope
    val scopeCurrent = scope.settingsLoaded && scope.observation?.currentSession === observation.currentSession
    if (!scopeCurrent && !read.settingsFailed) return null
    val channels = if (scopeCurrent) scope.scope.visibleChannels else emptyList()
    val now = Instant.fromEpochSeconds(nowSec)
    // Only the channels Home can show: recents in the scope, and the playing one wherever it is, so
    // Right now finds the watched program's own recording even outside the selected tag.
    val inScope = channels.mapTo(HashSet()) { it.id }
    val shown = recents.channels.filter { it in inScope } +
        listOfNotNull((playing as? HomePlaying.LiveChannel)?.channelId)
    val input = HomeInput(
        channels = channels,
        currentEvents = shown.distinct()
            .mapNotNull { id -> observation.eventAt(id, now)?.let { id to it } }
            .toMap(),
        // Only TV's Genres row reads upcoming programs, and touch leaves it out.
        upcomingEvents = emptyList(),
        recentChannelIds = recents.channels,
        dvrEntries = observation.dvrSnapshotForDisplay?.entries.orEmpty().filterNot(::recordingWasRemoved),
        admission = observation::recordingPlaybackAdmission,
        playing = playing,
        nowSec = nowSec,
        hiddenSections = TouchHiddenHomeSections,
        recentRecordingIds = recents.recordings,
    )
    val sections = homeSections(input, observation).sortedBy { TouchHomeOrder.indexOf(it.kind) }
    // The SDK restores its cached channel list beside connecting, with no sign when it is done.
    val awaitsChannels =
        scopeCurrent && recents.channels.isNotEmpty() && observation.channelCatalogForDisplay == null
    return HomeModel(sections, observation, nowSec, awaitsChannels)
}

private const val MINUTE_MILLIS = 60_000L
private const val SECOND_MILLIS = 1_000L

/** Once at once, then at each minute's turn. */
private fun minuteTurns(nowMillis: () -> Long): Flow<Unit> = flow {
    while (true) {
        emit(Unit)
        delay(MINUTE_MILLIS - nowMillis() % MINUTE_MILLIS)
    }
}
