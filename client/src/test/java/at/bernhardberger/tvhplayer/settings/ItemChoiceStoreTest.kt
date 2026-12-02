package at.bernhardberger.tvhplayer.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ItemChoiceStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun aChoiceSurvivesClosingAndReopeningTheDiskStore() = runTest {
        val file = File(temporary.root, "choices.preferences_pb")
        val firstJob = SupervisorJob()
        val first = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(firstJob + StandardTestDispatcher(testScheduler)), produceFile = { file },
        )
        val profile = try {
            selectProfile(first).also {
                val connection = PlayerSettingsStore(first).choiceConnection(ServerProfileId.from(it))
                store(first).set(it, 5, AdBreakMode.OFF)
                PlayerSettingsStore(first).subtitleChoices.set(connection, 1, SubtitleChoice.Off)
                PlayerSettingsStore(first).channelStreamProfiles.set(it, 1, "11111111111111111111111111111111")
                val streamProfiles = requireNotNull(first.data.first()[stringPreferencesKey("channel_stream_profiles_v1")])
                assertTrue("the standard profile field holds the connection identity", streamProfiles.contains("\"profile\":\"$it\""))
                assertTrue(streamProfiles.contains("\"streamProfile\":\"11111111111111111111111111111111\""))
                assertFalse(streamProfiles.contains("\"connection\":"))
                PlayerSettingsStore(first).subtitleChoices.set(connection, 2, SubtitleChoice.Track("en", "application/dvbsubs", 0))
                val stored = requireNotNull(first.data.first()[stringPreferencesKey(connection.preferencePrefix + "channel_subtitle_choices_v1")])
                assertTrue(stored.contains("\"type\":\"off\""))
                assertTrue(stored.contains("\"type\":\"track\""))
                assertFalse(stored.contains("at.bernhardberger"))
            }
        } finally {
            firstJob.cancelAndJoin()
        }
        val secondJob = SupervisorJob()
        val second = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(secondJob + StandardTestDispatcher(testScheduler)), produceFile = { file },
        )
        try {
            assertEquals(AdBreakMode.OFF, store(second).read(profile, 5))
            assertEquals("11111111111111111111111111111111", PlayerSettingsStore(second).channelStreamProfiles.read(profile, 1))
            val subtitles = PlayerSettingsStore(second).subtitleChoices
            val connection = PlayerSettingsStore(second).choiceConnection(ServerProfileId.from(profile))
            assertEquals(SubtitleChoice.Off, subtitles.read(connection, 1))
            assertEquals(SubtitleChoice.Track("en", "application/dvbsubs", 0), subtitles.read(connection, 2))
        } finally {
            secondJob.cancelAndJoin()
        }
    }

    @Test
    fun legacyChannelFormatsRemainReadableAndUnknownAudioFieldsMeanNoChoice() = runTest {
        val data = InMemoryPreferencesDataStore()
        val profile = selectProfile(data)
        val settings = PlayerSettingsStore(data)
        val connection = settings.choiceConnection(ServerProfileId.from(profile))
        val audioKey = stringPreferencesKey(connection.preferencePrefix + "explicit_audio_choices_v1")
        data.edit {
            it[stringPreferencesKey("channel_aspect_modes_v1")] =
                """[{"profile":"$profile","channel":5,"mode":"FORCE_16_9"}]"""
            it[audioKey] =
                """[{"channel":1,"choice":{"language":"de","mimeType":"audio/mpeg","roleFlags":0,"channelCount":2,"sampleRate":48000}}]"""
        }
        assertEquals(AspectRatioMode.FORCE_16_9, settings.channelAspects.choices.first()[5])
        val choice = AudioTrackChoice("de", "audio/mpeg", 0, 2, 48000)
        assertEquals(choice, settings.audioChoices.read(connection, 1))
        data.edit {
            it[audioKey] =
                """[{"channel":1,"choice":{"id":"0","language":"de","mimeType":"audio/mpeg","roleFlags":0,"channelCount":2,"sampleRate":48000}}]"""
        }
        assertNull(settings.audioChoices.read(connection, 1))
    }

    @Test
    fun anItemWithoutAChoiceHasNoneAndEachItemKeepsItsOwn() = runTest {
        val data = InMemoryPreferencesDataStore()
        val profile = selectProfile(data)
        val store = store(data)
        assertNull(store.choices.first()[1])

        assertTrue(store.set(profile, 1, AdBreakMode.AUTOMATIC))
        assertTrue(store.set(profile, 2, AdBreakMode.OFF))

        val choices = store.choices.first()
        assertEquals(AdBreakMode.AUTOMATIC, choices[1])
        assertEquals(AdBreakMode.OFF, choices[2])
        assertNull(choices[3])
        assertNull("no item", choices[null])
    }

    @Test
    fun goingBackToTheDefaultForgetsOnlyThatItemsChoice() = runTest {
        val data = InMemoryPreferencesDataStore()
        val profile = selectProfile(data)
        val store = store(data)
        store.set(profile, 1, AdBreakMode.AUTOMATIC)
        store.set(profile, 2, AdBreakMode.OFF)

        assertTrue("forgetting is stored too", store.set(profile, 1, null))

        val choices = store.choices.first()
        assertNull(choices[1])
        assertEquals(AdBreakMode.OFF, choices[2])
    }

    @Test
    fun choicesBelongToTheirServerAndAChoiceForAReplacedServerIsDropped() = runTest {
        val data = InMemoryPreferencesDataStore()
        val original = selectProfile(data)
        val store = store(data)
        store.set(original, 1, AdBreakMode.AUTOMATIC)

        val replacementId = ServerProfileId.generate().also { PlayerSettingsStore(data).useProfile(it) }
        val replacement = replacementId.value
        assertNull(store.choices.first()[1])
        assertEquals("read is independent of the active server", AdBreakMode.AUTOMATIC, store.read(original, 1))
        assertNull(store.read(original, 2))
        assertNull(store.read(replacement, 1))
        assertFalse("captured before the switch", store.set(original, 1, AdBreakMode.OFF))
        assertFalse("forgetting also rejects a replaced server", store.set(original, 1, null))
        assertFalse("no server identity", store.set(null, 1, AdBreakMode.OFF))
        store.set(replacement, 1, AdBreakMode.ASK)
        assertEquals(AdBreakMode.ASK, store.choices.first()[1])
        assertEquals(AdBreakMode.ASK, store.read(replacement, 1))

        val originalId = ServerProfileId.from(original)
        PlayerSettingsStore(data).useProfile(originalId)
        assertEquals(AdBreakMode.AUTOMATIC, store.choices.first()[1])

        // The settings store drops a removed server's recording choices and keeps the others'.
        val settings = PlayerSettingsStore(data)
        val originalChoice = settings.choiceConnection(originalId)
        val replacementChoice = settings.choiceConnection(replacementId)
        settings.recordingAdBreaks.set(original, 7, AdBreakMode.OFF)
        settings.recordingAudioChoices.set(originalChoice, 7, AudioChoice.Automatic)
        settings.recordingSubtitleChoices.set(originalChoice, 7, SubtitleChoice.Off)
        settings.subtitleChoices.set(originalChoice, 1, SubtitleChoice.Off)
        settings.channelStreamProfiles.set(original, 1, "original")
        settings.useProfile(replacementId)
        settings.recordingAdBreaks.set(replacement, 7, AdBreakMode.AUTOMATIC)
        settings.recordingAudioChoices.set(replacementChoice, 7, AudioTrackChoice("en", "audio/mpeg", 0, 2, 48000))
        settings.recordingSubtitleChoices.set(replacementChoice, 7, SubtitleChoice.Default)
        settings.subtitleChoices.set(replacementChoice, 1, SubtitleChoice.Track("en", "text/vtt", 0))
        settings.channelStreamProfiles.set(replacement, 1, "replacement")
        assertEquals(AdBreakMode.AUTOMATIC, settings.recordingAdBreaks.choices.first()[7])
        settings.removeProfile(replacementId)
        assertNull("removed with its server", settings.recordingAdBreaks.choices.first()[7])
        assertNull(settings.recordingAudioChoices.read(replacementChoice, 7))
        assertNull(settings.recordingSubtitleChoices.read(replacementChoice, 7))
        assertNull("subtitles removed with their server", settings.subtitleChoices.read(replacementChoice, 1))
        assertNull(settings.channelStreamProfiles.read(replacement, 1))
        settings.useProfile(originalId)
        assertEquals(AdBreakMode.OFF, settings.recordingAdBreaks.choices.first()[7])
        assertEquals(AudioChoice.Automatic, settings.recordingAudioChoices.read(originalChoice, 7))
        assertEquals(SubtitleChoice.Off, settings.recordingSubtitleChoices.read(originalChoice, 7))
        assertEquals(SubtitleChoice.Off, settings.subtitleChoices.read(originalChoice, 1))
        assertEquals("original", settings.channelStreamProfiles.read(original, 1))
    }

    @Test
    fun anUnreadableStoredValueReadsAsNoChoiceAndIsReplacedByTheNextOne() = runTest {
        for (unreadable in listOf("""[{"profile":"p","item":1,"value":"SOMETIMES"}]""", """[{"profile":"p"}]""", "{}", "[")) {
            val data = InMemoryPreferencesDataStore()
            val profile = selectProfile(data)
            data.edit { it[stringPreferencesKey("choices")] = unreadable }
            val store = store(data)
            assertNull(unreadable, store.choices.first()[1])
            store.set(profile, 1, AdBreakMode.OFF)
            assertEquals(unreadable, AdBreakMode.OFF, store.choices.first()[1])
        }
        // One unreadable entry does not take the readable ones with it.
        val data = InMemoryPreferencesDataStore()
        val profile = selectProfile(data)
        data.edit {
            it[stringPreferencesKey("choices")] =
                """[{"profile":"$profile","item":1,"value":"SOMETIMES"},{"profile":"$profile","item":2,"value":"OFF"}]"""
        }
        val choices = store(data).choices.first()
        assertNull(choices[1])
        assertEquals(AdBreakMode.OFF, choices[2])
    }

    @Test
    fun retentionIsBoundedAndChangingAChoiceKeepsItRecent() = runTest {
        val data = InMemoryPreferencesDataStore()
        val profile = selectProfile(data)
        val store = store(data, maxEntries = 3)
        for (item in 1L..3L) store.set(profile, item, AdBreakMode.AUTOMATIC)
        store.set(profile, 1, AdBreakMode.OFF)
        store.set(profile, 4, AdBreakMode.AUTOMATIC)

        val choices = store.choices.first()
        assertNull("oldest dropped", choices[2])
        assertEquals(AdBreakMode.OFF, choices[1])
        assertEquals(AdBreakMode.AUTOMATIC, choices[4])
    }

    private fun store(data: DataStore<Preferences>, maxEntries: Int = 16) =
        ItemChoiceStore(data, "choices", "item", "value", AdBreakMode.serializer(), maxEntries)

    private suspend fun selectProfile(data: DataStore<Preferences>): String {
        val id = ServerProfileId.generate()
        PlayerSettingsStore(data).useProfile(id)
        return id.value
    }
}
