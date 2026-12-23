package at.bernhardberger.tvhplayer.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import at.bernhardberger.tvheadend.sdk.core.DvrConfigId
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import at.bernhardberger.tvhplayer.core.DvrArchiveGrouping
import at.bernhardberger.tvhplayer.core.DvrArchiveShow
import at.bernhardberger.tvhplayer.core.DvrArchiveSort
import at.bernhardberger.tvhplayer.core.DvrArchiveView
import at.bernhardberger.tvhplayer.core.HomeSectionKind

enum class GuideProgramSelection { SHOW_DETAILS, START_WATCHING }

data class UiSettings(
    val autoStartPlayback: Boolean = false,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val recordingProfileId: DvrConfigId? = null,
    val channelsView: ChannelsView = ChannelsView(),
    val guideView: GuideView = GuideView(),
    val guideProgramSelection: GuideProgramSelection = GuideProgramSelection.SHOW_DETAILS,
    val showChannelNumbers: Boolean = true,
    val hiddenHomeSections: Set<HomeSectionKind> = emptySet(),
    val whatsNewSeenVersion: Int? = null,
    val recordingsView: DvrArchiveView = DvrArchiveView(),
    /** The refresh rate the app asks the display for outside video; null leaves it to the system. */
    val displayRefreshRate: Float? = null,
    val simpleMode: Boolean = false,
)

fun resolvePlaybackAutoStart(storedValue: Boolean?): Boolean = storedValue ?: false

// Keep a typed write per preference so changing one setting never rewrites another.
@Suppress("TooManyFunctions")
class UiSettingsStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)
    private object Keys {
        val AUTO_START_PLAYBACK = booleanPreferencesKey("autoStartPlayback")
        val WHATS_NEW_SEEN_VERSION = intPreferencesKey("whatsNewSeenVersion")
        val CLOCK_FORMAT = stringPreferencesKey("clockFormat")
        val DISPLAY_REFRESH_RATE = stringPreferencesKey("displayRefreshRate")
        val SHOW_CHANNEL_NUMBERS = booleanPreferencesKey("showChannelNumbers")
        val RECORDING_PROFILE = stringPreferencesKey("recordingProfile")
        val CHANNELS_LAYOUT = stringPreferencesKey("channelsLayout")
        fun channelsProgramArt(layout: ChannelsLayout) = booleanPreferencesKey("channelsProgramArt${layout.name}")
        fun channelsChannelNames(layout: ChannelsLayout) = booleanPreferencesKey("channelsChannelNames${layout.name}")
        // "guideRows" stored the retired taller rows and named today's Regular rows DENSE.
        val GUIDE_ROWS = stringPreferencesKey("guideRowDensity")
        val GUIDE_HEADLINE = booleanPreferencesKey("guideHeadline")
        val GUIDE_GENRE_COLORS = booleanPreferencesKey("guideGenreColors")
        val GUIDE_PROGRAM_SELECTION = stringPreferencesKey("guideProgramSelection")
        val RECORDINGS_GROUPING = stringPreferencesKey("recordingsGrouping")
        val RECORDINGS_SORT = stringPreferencesKey("recordingsSort")
        val RECORDINGS_SHOW = stringPreferencesKey("recordingsShow")
        val RECORDINGS_RECORDING_NOW = booleanPreferencesKey("recordingsRecordingNowFolder")
        fun homeSection(kind: HomeSectionKind) = booleanPreferencesKey("homeSection${kind.name}")
    }

    val settings: Flow<UiSettings> = dataStore.data.map { preferences ->
        UiSettings(
            whatsNewSeenVersion = preferences[Keys.WHATS_NEW_SEEN_VERSION],
            recordingsView = DvrArchiveView(
                grouping = DvrArchiveGrouping.entries
                    .firstOrNull { it.name == preferences.userPreference(Keys.RECORDINGS_GROUPING) }
                    ?: DvrArchiveGrouping.FLAT,
                sort = DvrArchiveSort.entries
                    .firstOrNull { it.name == preferences.userPreference(Keys.RECORDINGS_SORT) }
                    ?: DvrArchiveSort.NEWEST,
                show = DvrArchiveShow.entries
                    .firstOrNull { it.name == preferences.userPreference(Keys.RECORDINGS_SHOW) }
                    ?: DvrArchiveShow.ALL,
                recordingNowFolder = preferences.userPreference(Keys.RECORDINGS_RECORDING_NOW) ?: true,
            ),
            autoStartPlayback = resolvePlaybackAutoStart(preferences.userPreference(Keys.AUTO_START_PLAYBACK)),
            simpleMode = preferences.viewingPolicy().simpleMode,
            clockFormat = resolveClockFormat(preferences[Keys.CLOCK_FORMAT]),
            displayRefreshRate = preferences[Keys.DISPLAY_REFRESH_RATE]?.toFloatOrNull()
                ?.takeIf { it.isFinite() && it > 0f },
            showChannelNumbers = preferences.userPreference(Keys.SHOW_CHANNEL_NUMBERS) ?: true,
            guideProgramSelection = GuideProgramSelection.entries.firstOrNull {
                it.name == preferences.userPreference(Keys.GUIDE_PROGRAM_SELECTION)
            } ?: GuideProgramSelection.SHOW_DETAILS,
            hiddenHomeSections = HomeSectionKind.entries.filterTo(mutableSetOf()) {
                preferences.userPreference(Keys.homeSection(it)) == false
            },
            recordingProfileId = preferences[Keys.RECORDING_PROFILE]?.takeIf(String::isNotBlank)?.let(::DvrConfigId),
            channelsView = resolveChannelsView(
                preferences.userPreference(Keys.CHANNELS_LAYOUT),
                { preferences.userPreference(Keys.channelsChannelNames(it)) },
            ) { preferences.userPreference(Keys.channelsProgramArt(it)) },
            guideView = resolveGuideView(
                preferences.userPreference(Keys.GUIDE_ROWS), preferences.userPreference(Keys.GUIDE_HEADLINE),
                preferences.userPreference(Keys.GUIDE_GENRE_COLORS),
            ),
        )
    }

    suspend fun setClockFormat(format: ClockFormat) {
        dataStore.edit { preferences ->
            preferences[Keys.CLOCK_FORMAT] = format.name
        }
    }

    suspend fun initializeWhatsNew(currentVersion: Int, firstInstallTime: Long, lastUpdateTime: Long) {
        dataStore.edit { preferences ->
            if (preferences[Keys.WHATS_NEW_SEEN_VERSION] == null) {
                preferences[Keys.WHATS_NEW_SEEN_VERSION] =
                    if (whatsNewUnseen(null, currentVersion, firstInstallTime, lastUpdateTime)) 0 else currentVersion
            }
        }
    }

    suspend fun markWhatsNewSeen(currentVersion: Int) {
        dataStore.edit { it[Keys.WHATS_NEW_SEEN_VERSION] = currentVersion }
    }

    suspend fun setRecordingsView(view: DvrArchiveView) {
        dataStore.edit {
            it.setUserPreference(Keys.RECORDINGS_GROUPING, view.grouping.name)
            it.setUserPreference(Keys.RECORDINGS_SORT, view.sort.name)
            it.setUserPreference(Keys.RECORDINGS_SHOW, view.show.name)
            it.setUserPreference(Keys.RECORDINGS_RECORDING_NOW, view.recordingNowFolder)
        }
    }

    suspend fun setShowChannelNumbers(show: Boolean) {
        dataStore.edit { it.setUserPreference(Keys.SHOW_CHANNEL_NUMBERS, show) }
    }

    suspend fun setGuideProgramSelection(selection: GuideProgramSelection) {
        dataStore.edit { it.setUserPreference(Keys.GUIDE_PROGRAM_SELECTION, selection.name) }
    }

    suspend fun setHomeSectionVisible(section: HomeSectionKind, visible: Boolean) {
        dataStore.edit { it.setUserPreference(Keys.homeSection(section), visible) }
    }

    suspend fun setChannelsView(view: ChannelsView) {
        dataStore.edit { preferences ->
            preferences.setUserPreference(Keys.CHANNELS_LAYOUT, view.layout.name)
            ChannelsLayout.entries.filter { it.hasArtSwitch }
                .forEach {
                    preferences.setUserPreference(Keys.channelsProgramArt(it), it in view.programArt)
                    preferences.setUserPreference(Keys.channelsChannelNames(it), it in view.channelNames)
                }
        }
    }

    suspend fun setGuideView(view: GuideView) {
        dataStore.edit { preferences ->
            preferences.setUserPreference(Keys.GUIDE_ROWS, view.rows.name)
            preferences.setUserPreference(Keys.GUIDE_HEADLINE, view.headline)
            preferences.setUserPreference(Keys.GUIDE_GENRE_COLORS, view.genreColors)
        }
    }

    suspend fun setDisplayRefreshRate(rate: Float?) {
        dataStore.edit {
            if (rate == null) it.remove(Keys.DISPLAY_REFRESH_RATE) else it[Keys.DISPLAY_REFRESH_RATE] = rate.toString()
        }
    }

    suspend fun setAutoStartPlayback(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences.setUserPreference(Keys.AUTO_START_PLAYBACK, enabled)
        }
    }

    suspend fun setRecordingProfile(id: DvrConfigId) {
        dataStore.edit { it[Keys.RECORDING_PROFILE] = id.value }
    }
}
