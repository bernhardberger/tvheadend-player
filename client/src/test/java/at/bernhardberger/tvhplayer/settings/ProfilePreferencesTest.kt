package at.bernhardberger.tvhplayer.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileWriteResult
import at.bernhardberger.tvheadend.sdk.core.StreamProfile
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvhplayer.stores.LastPlayedChannelStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ProfilePreferencesTest {
    @Test fun firstProfileTakesOverAllMovedKeysExactlyOnce() = runTest {
        val sdk = FakeServerProfileStore()
        val first = (sdk.addAnonymous("first.invalid") as ServerProfileWriteResult.Applied).id
        val second = (sdk.addAnonymous("second.invalid", activate = true) as ServerProfileWriteResult.Applied).id
        val connections = sdk.profiles() as ServerProfileListResult.Available
        val movedBooleans = mapOf(
            "autoStartPlayback" to true, "timeshiftEnabled" to false, "skipCuts" to false,
            "offerProgramStart" to false, "continueAutomatically" to true, "audioDescription" to true,
            "showChannelNumbers" to false, "homeSectionON_NOW" to false, "channelsProgramArtGRID" to true,
            "channelsChannelNamesGRID" to true, "guideHeadline" to false, "guideGenreColors" to false,
            "recordingsRecordingNowFolder" to false,
        )
        val movedStrings = mapOf(
            "adBreakMode" to "AUTOMATIC", "skipLanding" to "FIVE_SECONDS_BEFORE", "audioLanguages" to "en,de",
            "subtitleLanguage" to "de", "channelsLayout" to "GRID", "guideRowDensity" to "REGULAR",
            "guideProgramSelection" to "START_WATCHING",
            "recordingsGrouping" to "CHANNELS", "recordingsSort" to "OLDEST", "recordingsShow" to "UNWATCHED",
        )
        val audio = AudioTrackChoice("en", "audio/mpeg", 0, 2, 48000)
        val tracks = mapOf(
            "explicit_audio_choices_v1" to ("channel" to Json.encodeToString(audio)),
            "channel_subtitle_choices_v1" to ("channel" to Json.encodeToString<SubtitleChoice>(SubtitleChoice.Off)),
            "recording_audio_choices_v1" to ("recording" to Json.encodeToString<AudioChoice>(AudioChoice.Automatic)),
            "recording_subtitle_choices_v1" to ("recording" to Json.encodeToString<SubtitleChoice>(SubtitleChoice.Default)),
        )
        val unchanged = mapOf(
            "audioFormat" to "PREFER_STEREO", "clockFormat" to ClockFormat.SYSTEM.name,
            "server:${first.value}:streamProfile" to "stream", "channel_aspect_modes_v1" to "[]",
            "channel_stream_profiles_v1" to "[]", "recording_ad_break_modes_v1" to "[]",
        )
        val data = InMemoryPreferencesDataStore()
        data.edit { prefs ->
            movedBooleans.forEach { (key, value) -> prefs[booleanPreferencesKey(key)] = value }
            (movedStrings + unchanged).forEach { (key, value) -> prefs[stringPreferencesKey(key)] = value }
            prefs[intPreferencesKey("keepChannelMinutes")] = 60
            listOf(first, second).forEach { id ->
                val prefix = profilePreferencePrefix(id)
                prefs[longPreferencesKey(prefix + "activeTag")] = 3
                prefs[stringSetPreferencesKey(prefix + "visibleScopes")] = setOf(persistedTagScope(ChannelTagId(3)))
                prefs[longPreferencesKey(prefix + "lastChannel")] = 4
                prefs[stringPreferencesKey(prefix + "recentChannels")] = "4,5"
                prefs[stringPreferencesKey(prefix + "recentRecordings")] = "7,8"
            }
            prefs[booleanPreferencesKey("simpleMode")] = true
            prefs[stringPreferencesKey("activeServerProfileId")] = second.value
            tracks.forEach { (key, track) ->
                val (item, choice) = track
                prefs[stringPreferencesKey(key)] = """[{"profile":"${first.value}","$item":1,"choice":$choice},""" +
                    """{"profile":"${second.value}","$item":2,"choice":$choice}]"""
            }
        }
        val before = data.data.first()
        val settings = PlayerSettingsStore(data)
        val profile = settings.userProfiles.initialize(connections, "Default")
        assertEquals("Default", profile.name)
        assertEquals(UserProfileMode.SIMPLE, profile.mode)
        assertEquals(listOf(first.value, second.value), profile.connectionIds)
        assertEquals(second.value, profile.currentConnectionId)
        val after = data.data.first()
        val afterByName = after.asMap().mapKeys { it.key.name }
        before.asMap().forEach { (key, value) ->
            when (key.name) {
                in unchanged -> assertEquals(key.name, value, afterByName[key.name])
                else -> {
                    assertFalse(key.name, key.name in afterByName)
                    if (key.name !in tracks && key.name !in setOf("simpleMode", "activeServerProfileId")) {
                        assertEquals(key.name, value, afterByName["user:${profile.id}:${key.name}"])
                    }
                }
            }
        }
        assertEquals(
            PlayerSettings(
                audioLanguages = listOf("en", "de"), subtitleLanguage = "de",
                audioFormat = AudioFormatPreference.PREFER_STEREO, audioDescription = true,
                timeshiftEnabled = false, keepChannelMinutes = 60, adBreakMode = AdBreakMode.AUTOMATIC,
                skipCuts = false, skipLanding = SkipLanding.FIVE_SECONDS_BEFORE, offerProgramStart = false,
                continueAutomatically = true,
            ),
            settings.playerSettings.first(),
        )
        listOf(first to 1L, second to 2L).forEach { (id, item) ->
            val pair = UserConnection(profile.id, id)
            assertEquals(audio, settings.audioChoices.read(pair, item))
            assertEquals(SubtitleChoice.Off, settings.subtitleChoices.read(pair, item))
            assertEquals(AudioChoice.Automatic, settings.recordingAudioChoices.read(pair, item))
            assertEquals(SubtitleChoice.Default, settings.recordingSubtitleChoices.read(pair, item))
        }
        val tags = ChannelTagSettingsStore(data).settings.first()
        assertEquals(ChannelTagId(3), tags.activeTagId)
        assertEquals(setOf(ChannelTagId(3)), tags.visibility.visibleTagIds)
        val recents = LastPlayedChannelStore(data)
        assertEquals(ChannelId(4), recents.channelId.first())
        assertEquals(listOf(ChannelId(4), ChannelId(5)), recents.recentChannelIds.first())
        assertEquals(listOf(DvrEntryId(7), DvrEntryId(8)), recents.recentRecordingIds.first())
        sdk.setActive(first)
        assertEquals(profile, settings.userProfiles.initialize(sdk.profiles() as ServerProfileListResult.Available, "Other"))
        assertEquals(after, data.data.first())
    }

    @Test fun twoUsersSharingAConnectionKeepSeparateRecentsAndRejectStaleWrites() = runTest {
        val id = ServerProfileId.generate()
        val data = InMemoryPreferencesDataStore()
        val profiles = PlayerSettingsStore(data).userProfiles
        val fresh = profiles.initialize(ServerProfileListResult.Available(emptyList(), null), "Default")
        assertEquals(UserProfileMode.FULL, fresh.mode)
        assertTrue(fresh.connectionIds.isEmpty())
        assertNull(fresh.currentConnectionId)
        val first = checkNotNull(profiles.selectConnection(id))
        val recents = LastPlayedChannelStore(data)
        recents.setChannelId(first, ChannelId(1))
        data.edit { prefs ->
            prefs[userProfilesKey] = kotlinx.serialization.json.Json.encodeToString(
                listOf(checkNotNull(prefs.activeUserProfile()), fresh.copy(id = "another-user",
                    connectionIds = listOf(id.value), currentConnectionId = id.value)),
            )
            prefs[activeUserProfileKey] = "another-user"
        }
        assertTrue(recents.recentChannelIds.first().isEmpty())
        recents.setChannelId(first, ChannelId(2))
        assertTrue(recents.recentChannelIds.first().isEmpty())
        recents.setChannelId(ChannelId(3))
        assertEquals(listOf(ChannelId(3)), recents.recentChannelIds.first())
        data.edit { it[activeUserProfileKey] = first.userId }
        assertEquals(listOf(ChannelId(1)), recents.recentChannelIds.first())
    }

    @Test fun delayedRecentsAndTagWritesCannotLandInTheReplacementProfile() = runTest {
        val data = InMemoryPreferencesDataStore()
        val settings = PlayerSettingsStore(data)
        val recents = LastPlayedChannelStore(data)
        val tags = ChannelTagSettingsStore(data)
        val first = ServerProfileId.generate()
        val second = ServerProfileId.generate()
        val withoutProfile = tags.settings.first()
        settings.useProfile(first)
        val firstChoice = settings.choiceConnection(first)
        recents.setChannelId(ChannelId(1))
        val loaded = tags.settings.first()
        val release = CompletableDeferred<Unit>()
        val pending = async {
            release.await()
            recents.setChannelId(firstChoice, ChannelId(99))
            tags.save(loaded.copy(activeTagId = at.bernhardberger.tvheadend.sdk.core.ChannelTagId(99)))
        }
        settings.useProfile(second)
        recents.setChannelId(ChannelId(2))
        tags.save(tags.settings.first().copy(activeTagId = at.bernhardberger.tvheadend.sdk.core.ChannelTagId(2)))
        release.complete(Unit)
        pending.await()
        tags.save(withoutProfile.copy(activeTagId = at.bernhardberger.tvheadend.sdk.core.ChannelTagId(99)))
        assertEquals(listOf(ChannelId(2)), recents.recentChannelIds.first())
        assertEquals(ChannelId(2), recents.channelId.first())
        assertEquals(at.bernhardberger.tvheadend.sdk.core.ChannelTagId(2), tags.settings.first().activeTagId)
        settings.useProfile(first)
        assertEquals(listOf(ChannelId(1)), recents.recentChannelIds.first())
        assertNull(tags.settings.first().activeTagId)
    }

    @Test fun delayedAudioWriteAfterRemovalDoesNotRecreateRemovedData() = runTest {
        val settings = PlayerSettingsStore(InMemoryPreferencesDataStore())
        val removed = ServerProfileId.generate()
        val remaining = ServerProfileId.generate()
        val audio = AudioTrackChoice("de", "audio/mpeg", 0, 2, 48000)
        settings.useProfile(removed)
        val removedChoice = settings.choiceConnection(removed)
        val remainingChoice = settings.choiceConnection(remaining)
        settings.audioChoices.set(removedChoice, 1, audio)
        val release = CompletableDeferred<Unit>()
        val pending = async {
            release.await()
            settings.audioChoices.set(removedChoice, 1, audio)
        }
        settings.useProfile(remaining)
        settings.removeProfile(removed)
        settings.audioChoices.set(remainingChoice, 1, audio.copy(language = "en"))
        release.complete(Unit)
        pending.await()
        assertNull(settings.audioChoices.read(removedChoice, 1))
        assertEquals(audio.copy(language = "en"), settings.audioChoices.read(remainingChoice, 1))
    }

    @Test fun displayNameUsesLabelOrCompactAccountAtHostWithTheNonDefaultPortOnly() = runTest {
        val store = FakeServerProfileStore()
        store.addAnonymous("first.invalid")
        store.addAnonymous("second.invalid", port = 9983)
        store.addPassword("first.invalid", username = "viewer", password = "synthetic")
        store.addPassword("second.invalid", port = 9983, username = "viewer", password = "synthetic", label = "  Lounge  ")
        store.addPassword("second.invalid", port = 9983, username = "guest", password = "synthetic")
        store.addPassword("fd00::1", port = 9983, username = "lab", password = "synthetic")
        store.addAnonymous("fd00::2")
        val profiles = (store.profiles() as ServerProfileListResult.Available).profiles
        assertEquals(listOf("first.invalid", "second.invalid:9983", "viewer@first.invalid", "Lounge",
            "guest@second.invalid:9983", "lab@[fd00::1]:9983", "[fd00::2]"),
            profiles.map(::serverProfileDisplayName))
        // The compact form ignores the label, for the second line of a labeled connection.
        assertEquals("viewer@second.invalid:9983", serverProfileAddress(profiles[3]))
        assertEquals("viewer@[fd00::9]", compactServerName("[fd00::9]", 9982, "viewer"))
        assertEquals("host.invalid", compactServerName("host.invalid", 9982, " "))
        assertEquals(profiles[0].id, existingServerProfile(profiles, " first.invalid ", 9982, null))
        assertEquals(profiles[2].id, existingServerProfile(profiles, "first.invalid", 9982, "viewer"))
        assertNull(existingServerProfile(profiles, "first.invalid", 9983, "viewer"))
        assertNull(existingServerProfile(profiles, "first.invalid", 9982, "other"))
        store.scriptCredentialsUnavailable(profiles[2].id, forgetUsername = true)
        val unreadable = (store.profiles() as ServerProfileListResult.Available).profiles.filter { it.id == profiles[2].id }
        assertNull(existingServerProfile(unreadable, "first.invalid", 9982, null))
        assertNull(existingServerProfile(unreadable, "first.invalid", 9982, "viewer"))
    }

    @Test fun perProfileDataIsIsolatedRestoredAndRemovalDeletesOnlyRequestedProfile() = runTest {
        val data = InMemoryPreferencesDataStore(preferencesOf(longPreferencesKey("activeChannelTagIdLong") to 99L))
        val settings = PlayerSettingsStore(data)
        val recents = LastPlayedChannelStore(data)
        val tags = ChannelTagSettingsStore(data)
        val first = ServerProfileId.generate()
        val second = ServerProfileId.generate()
        val channel = ChannelId(1)
        val audio = AudioTrackChoice("de", "audio/mpeg", 0, 2, 48000)
        val stream = StreamProfileId("11111111111111111111111111111111")
        val streams = listOf(StreamProfile(stream, "Test", ""))
        settings.useProfile(first)
        val firstChoice = settings.choiceConnection(first)
        val secondChoice = settings.choiceConnection(second)
        assertNull(tags.settings.first().activeTagId)
        recents.setChannelId(channel)
        settings.channelAspects.set(first.value, channel.value, AspectRatioMode.FORCE_4_3)
        settings.audioChoices.set(firstChoice, channel.value, audio)
        settings.setStreamProfile(stream)
        tags.save(tags.settings.first().copy(activeTagId = at.bernhardberger.tvheadend.sdk.core.ChannelTagId(7)))
        settings.useProfile(second)
        assertTrue(recents.recentChannelIds.first().isEmpty())
        assertNull(recents.channelId.first())
        assertNull(tags.settings.first().activeTagId)
        assertEquals(AspectRatioMode.FIT, settings.channelAspects.choices.first()[channel.value] ?: AspectRatioMode.FIT)
        assertNull(settings.audioChoices.read(secondChoice, channel.value))
        assertNull(settings.resolveStreamProfileSelection(streams) { true })
        recents.setChannelId(ChannelId(2))
        settings.channelAspects.set(second.value, channel.value, AspectRatioMode.FORCE_16_9)
        settings.audioChoices.set(secondChoice, channel.value, audio.copy(language = "en"))
        settings.useProfile(first)
        assertEquals(listOf(channel), recents.recentChannelIds.first())
        assertEquals(channel, recents.channelId.first())
        assertEquals(at.bernhardberger.tvheadend.sdk.core.ChannelTagId(7), tags.settings.first().activeTagId)
        assertEquals(AspectRatioMode.FORCE_4_3, settings.channelAspects.choices.first()[channel.value] ?: AspectRatioMode.FIT)
        assertEquals(audio, settings.audioChoices.read(firstChoice, channel.value))
        assertEquals(stream, settings.resolveStreamProfileSelection(streams) { true })
        settings.removeProfile(first)
        assertTrue(recents.recentChannelIds.first().isEmpty())
        assertNull(recents.channelId.first())
        assertNull(tags.settings.first().activeTagId)
        assertEquals(AspectRatioMode.FIT, settings.channelAspects.choices.first()[channel.value] ?: AspectRatioMode.FIT)
        assertNull(settings.audioChoices.read(firstChoice, channel.value))
        assertNull(settings.resolveStreamProfileSelection(streams) { true })
        settings.useProfile(second)
        assertEquals(listOf(ChannelId(2)), recents.recentChannelIds.first())
        assertEquals(AspectRatioMode.FORCE_16_9, settings.channelAspects.choices.first()[channel.value] ?: AspectRatioMode.FIT)
        assertEquals(audio.copy(language = "en"), settings.audioChoices.read(secondChoice, channel.value))
        settings.useProfile(null)
        assertTrue(recents.recentChannelIds.first().isEmpty())
        assertEquals(ItemChoices<AspectRatioMode>(null, emptyMap()), settings.channelAspects.choices.first())
    }

    @Test fun fillingOneProfilesChoiceLimitsDoesNotEvictAnotherProfilesData() = runTest {
        val settings = PlayerSettingsStore(InMemoryPreferencesDataStore())
        val first = ServerProfileId.generate()
        val second = ServerProfileId.generate()
        val audio = AudioTrackChoice("de", "audio/mpeg", 0, 2, 48000)
        settings.useProfile(first)
        val firstChoice = settings.choiceConnection(first)
        val secondChoice = settings.choiceConnection(second)
        settings.channelAspects.set(first.value, 1, AspectRatioMode.FORCE_4_3)
        settings.audioChoices.set(firstChoice, 1, audio)
        settings.useProfile(second)
        for (channel in 1L..257L) {
            settings.channelAspects.set(second.value, channel, AspectRatioMode.FORCE_16_9)
            settings.audioChoices.set(secondChoice, channel, audio)
        }
        assertEquals(AspectRatioMode.FIT, settings.channelAspects.choices.first()[1] ?: AspectRatioMode.FIT)
        assertNull(settings.audioChoices.read(secondChoice, 1))
        settings.useProfile(first)
        assertEquals(AspectRatioMode.FORCE_4_3, settings.channelAspects.choices.first()[1] ?: AspectRatioMode.FIT)
        assertEquals(audio, settings.audioChoices.read(firstChoice, 1))
    }
}
