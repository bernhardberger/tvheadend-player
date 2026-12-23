package at.bernhardberger.tvhplayer.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.DvrConfigId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileWriteResult
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.DvrArchiveGrouping
import at.bernhardberger.tvhplayer.core.DvrArchiveShow
import at.bernhardberger.tvhplayer.core.DvrArchiveSort
import at.bernhardberger.tvhplayer.core.DvrArchiveView
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The update from 0.5.x. settings-0.5.13.preferences_pb was written by 0.5.13's own setters, every
 * setting changed from its default, with two connections (the second one active).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateFrom05Test {
    @get:Rule val folder = TemporaryFolder()

    @Test fun theFirstStartTakesOverConnectionsAndSettingsAndTheSecondChangesNothing() = runTest {
        val sdk = FakeServerProfileStore()
        val first = (sdk.addAnonymous("first.invalid") as ServerProfileWriteResult.Applied).id
        val second = (sdk.addAnonymous("second.invalid", activate = true) as ServerProfileWriteResult.Applied).id
        val stored = storedBy0513()
        val before = stored.withConnections(mapOf(1 to first, 2 to second))
        val data = InMemoryPreferencesDataStore(before)

        val owner = start(data, sdk)
        val profile = owner.userProfiles.first().active!!
        assertEquals(UserProfileMode.FULL, profile.mode)
        assertEquals(listOf(first.value, second.value), profile.connectionIds)
        assertEquals(second.value, profile.currentConnectionId)

        assertEquals(UiSettings(
            autoStartPlayback = true, clockFormat = ClockFormat.TWENTY_FOUR_HOUR,
            recordingProfileId = DvrConfigId("recording-profile"),
            channelsView = ChannelsView(ChannelsLayout.GRID, setOf(ChannelsLayout.GRID), setOf(ChannelsLayout.GRID)),
            guideView = GuideView(GuideRows.DENSE, headline = false, genreColors = false),
            guideProgramSelection = GuideProgramSelection.START_WATCHING, showChannelNumbers = false,
            hiddenHomeSections = setOf(HomeSectionKind.GENRES), whatsNewSeenVersion = 206,
            recordingsView = DvrArchiveView(
                DvrArchiveGrouping.CHANNELS, DvrArchiveSort.OLDEST, DvrArchiveShow.UNWATCHED, recordingNowFolder = false,
            ),
            displayRefreshRate = 50f,
        ), UiSettingsStore(data).settings.first())
        assertEquals(PlayerSettings(
            audioLanguages = listOf("en", "de"), subtitleLanguage = "de", audioDescription = true,
            audioFormat = AudioFormatPreference.PREFER_STEREO, timeshiftEnabled = false,
            keepChannelMinutes = keepChannelMinuteChoices.last(), adBreakMode = AdBreakMode.AUTOMATIC, skipCuts = false,
            skipLanding = SkipLanding.TWO_SECONDS_BEFORE, offerProgramStart = false, continueAutomatically = true,
            frameRateSwitching = FrameRateSwitching.OFF, tunnelingEnabled = true, audioPassthroughEnabled = false,
            warmPlaybackMode = WarmPlaybackMode.AUDIO_ONLY, startupBufferMillis = STARTUP_BUFFER_FIXED_MILLIS.first(),
        ), PlayerSettingsStore(data).playerSettings.first())
        val recents = LastPlayedChannelStore(data)
        assertEquals(listOf(ChannelId(200), ChannelId(201)), recents.recentChannelIds.first())
        assertEquals(listOf(DvrEntryId(2000)), recents.recentRecordingIds.first())
        assertEquals(ChannelTagId(20), ChannelTagSettingsStore(data).settings.first().activeTagId)
        assertEquals("every stored value is still there, moved or in place, besides the retired active-server copy",
            stored.asMap().size - 1 + TRACK_LISTS, data.data.first().asMap().keys.count { it.name !in PROFILE_RECORDS })

        // Each value is in exactly one place, also for the connection that wasn't in use.
        val after = data.data.first().asMap().mapKeys { it.key.name }
        val user = "user:${profile.id}:"
        before.asMap().mapKeys { it.key.name }.filterKeys { it != "activeServerProfileId" && it !in TRACK_KEYS }
            .forEach { (name, value) ->
                val found = listOf(name, user + name).filter { it in after }
                assertEquals("$name is stored once", 1, found.size)
                assertEquals("$name keeps its value", value, after[found.single()])
            }
        listOf(first, second).forEach { connection ->
            listOf("lastChannel", "visibleScopes", "activeTag").forEach { name ->
                assertTrue("$name of $connection moves to the profile", "${user}server:${connection.value}:$name" in after)
            }
        }
        TRACK_KEYS.forEach { assertFalse("$it is retired", it in after) }

        val afterFirstStart = data.data.first()
        start(data, sdk)
        assertEquals(afterFirstStart, data.data.first())
    }

    private suspend fun TestScope.start(data: InMemoryPreferencesDataStore, sdk: FakeServerProfileStore): AppProfileOwner {
        val owner = AppProfileOwner(FakeTvheadendSession(), sdk, PlayerSettingsStore(data),
            StandardTestDispatcher(testScheduler), { ServerProfileEditReadResult.Missing })
        val running = backgroundScope.launch { owner.run() }
        runCurrent()
        running.cancelAndJoin()
        return owner
    }

    private suspend fun storedBy0513(): Preferences {
        val file = File(folder.root, "settings.preferences_pb")
        checkNotNull(javaClass.getResourceAsStream("/settings-0.5.13.preferences_pb")).use { input ->
            file.outputStream().use(input::copyTo)
        }
        val job = Job()
        return PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }.data.first()
            .also { job.cancelAndJoin() }
    }

    /** The fake SDK store draws its own connection ids. */
    private fun Preferences.withConnections(ids: Map<Int, ServerProfileId>): Preferences {
        fun String.mapped() = ids.entries.fold(this) { text, (number, id) ->
            text.replace("00000000-0000-0000-0000-00000000000$number", id.value)
        }
        return emptyPreferences().toMutablePreferences().also { mapped: MutablePreferences ->
            asMap().forEach { (key, value) ->
                @Suppress("UNCHECKED_CAST")
                mapped[stringPreferencesKey(key.name.mapped()) as Preferences.Key<Any>] =
                    if (value is String) value.mapped() else value
            }
        }
    }

    private companion object {
        /** Four per-server lists in one key each become one key per connection. */
        const val TRACK_LISTS = 4
        val TRACK_KEYS = setOf("explicit_audio_choices_v1", "channel_subtitle_choices_v1", "recording_audio_choices_v1",
            "recording_subtitle_choices_v1")
        val PROFILE_RECORDS = setOf("userProfiles", "activeUserProfileId", "fullUserProfileHistory")
    }
}
