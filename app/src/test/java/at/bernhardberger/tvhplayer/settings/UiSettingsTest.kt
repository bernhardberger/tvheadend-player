package at.bernhardberger.tvhplayer.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.testing.FakeServerProfileStore
import at.bernhardberger.tvheadend.sdk.testing.FakeTvheadendSession
import at.bernhardberger.tvhplayer.core.DvrArchiveGrouping
import at.bernhardberger.tvhplayer.core.DvrArchiveShow
import at.bernhardberger.tvhplayer.core.DvrArchiveSort
import at.bernhardberger.tvhplayer.core.DvrArchiveView
import at.bernhardberger.tvhplayer.core.HomeSectionKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiSettingsTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun modeChangesAffectOnlyTheNamedProfile() = kotlinx.coroutines.test.runTest {
        val data = InMemoryPreferencesDataStore(preferencesOf(
            booleanPreferencesKey("simpleMode") to true,
            booleanPreferencesKey("autoStartPlayback") to true,
            booleanPreferencesKey("showChannelNumbers") to false,
            booleanPreferencesKey("homeSectionON_NOW") to false,
            stringPreferencesKey("channelsLayout") to "GRID",
            booleanPreferencesKey("channelsProgramArtGRID") to true,
            booleanPreferencesKey("channelsChannelNamesGRID") to true,
            stringPreferencesKey("guideRowDensity") to "REGULAR",
            booleanPreferencesKey("guideHeadline") to false,
            booleanPreferencesKey("guideGenreColors") to false,
            stringPreferencesKey("recordingsGrouping") to "CHANNELS",
            stringPreferencesKey("recordingsSort") to "OLDEST",
            stringPreferencesKey("recordingsShow") to "UNWATCHED",
            booleanPreferencesKey("recordingsRecordingNowFolder") to false,
        ))
        val owner = AppProfileOwner(FakeTvheadendSession(), FakeServerProfileStore(), PlayerSettingsStore(data),
            StandardTestDispatcher(testScheduler), { ServerProfileEditReadResult.Missing })
        backgroundScope.launch { owner.run() }
        runCurrent()
        val store = UiSettingsStore(data)
        val takenOver = store.settings.first()
        assertTrue(takenOver.simpleMode)
        assertTrue(takenOver.autoStartPlayback)
        assertFalse(takenOver.showChannelNumbers)
        assertEquals(setOf(HomeSectionKind.ON_NOW), takenOver.hiddenHomeSections)
        assertEquals(ChannelsLayout.GRID, takenOver.channelsView.layout)
        assertTrue(takenOver.channelsView.showsProgramArt)
        assertTrue(takenOver.channelsView.showsChannelNames)
        assertEquals(GuideView(GuideRows.REGULAR, headline = false, genreColors = false), takenOver.guideView)
        assertEquals(DvrArchiveView(
            DvrArchiveGrouping.CHANNELS, DvrArchiveSort.OLDEST, DvrArchiveShow.UNWATCHED, recordingNowFolder = false,
        ), takenOver.recordingsView)

        val active = stringPreferencesKey("activeUserProfileId")
        val records = stringPreferencesKey("userProfiles")
        val firstUserId = checkNotNull(data.data.first()[active])
        data.edit { prefs ->
            val first = kotlinx.serialization.json.Json.decodeFromString<List<UserProfile>>(checkNotNull(prefs[records])).single()
            prefs[records] = kotlinx.serialization.json.Json.encodeToString(
                listOf(first, first.copy(id = "another-user", mode = UserProfileMode.FULL)),
            )
        }
        data.edit { it.setUserProfileMode(firstUserId, UserProfileMode.FULL) }
        data.edit { it.setUserProfileMode(firstUserId, UserProfileMode.SIMPLE) }
        assertEquals(UserProfileMode.SIMPLE, data.data.first().userProfileMode())
        store.setAutoStartPlayback(true)
        data.edit { it[active] = "another-user" }
        assertFalse(store.settings.first().simpleMode)
        assertFalse(store.settings.first().autoStartPlayback)
        data.edit { it.setUserProfileMode("another-user", UserProfileMode.SIMPLE) }
        data.edit { it[active] = firstUserId }
        data.edit { it.setUserProfileMode(firstUserId, UserProfileMode.FULL) }
        assertEquals(UserProfileMode.FULL, data.data.first().userProfileMode())
        assertTrue(store.settings.first().autoStartPlayback)
        data.edit { it[active] = "another-user" }
        assertTrue(store.settings.first().simpleMode)
    }

    @Test fun updateHintExpiresExactlyFourteenDaysAfterUpdate() {
        val updated = 1_000L
        val expiry = updated + 14L * 24 * 60 * 60 * 1000
        assertTrue(whatsNewHintShown(9, 10, updated, updated))
        assertTrue(whatsNewHintShown(9, 10, updated, expiry - 1))
        assertFalse(whatsNewHintShown(9, 10, updated, expiry))
        assertFalse(whatsNewHintShown(9, 10, updated, expiry + 1))
        assertFalse(whatsNewHintShown(10, 10, updated, updated))
        assertFalse(whatsNewHintShown(11, 10, updated, updated))
        assertFalse(whatsNewHintShown(null, 10, updated, updated))
        assertFalse(whatsNewHintShown(9, 10, null, updated))
        assertFalse(whatsNewHintShown(9, 10, updated, updated - 1))
    }
    @Test fun storedWhatsNewMarkerIsHiddenUntilLoadedAndForCurrentOrNewerVersions() {
        assertFalse(hasUnseenWhatsNew(null, 10))
        assertTrue(hasUnseenWhatsNew(9, 10))
        assertFalse(hasUnseenWhatsNew(10, 10))
        assertFalse(hasUnseenWhatsNew(11, 10))
    }

    @Test fun whatsNewPolicyDistinguishesFreshInstallUpdateAndSeenVersions() {
        assertFalse(whatsNewUnseen(null, 10, 100, 100))
        assertTrue(whatsNewUnseen(null, 10, 100, 200))
        assertTrue(whatsNewUnseen(9, 10, 100, 200))
        assertFalse(whatsNewUnseen(10, 10, 100, 200))
        assertFalse(whatsNewUnseen(11, 10, 100, 200))
    }

    @Test fun whatsNewInitializationAndOpeningPersistAppWide() = kotlinx.coroutines.test.runTest {
        val fresh = UiSettingsStore(InMemoryPreferencesDataStore())
        fresh.initializeWhatsNew(10, 100, 100)
        assertEquals(10, fresh.settings.first().whatsNewSeenVersion)
        assertFalse(whatsNewHintShown(fresh.settings.first().whatsNewSeenVersion, 10, 100, 200))
        val data = InMemoryPreferencesDataStore()
        val updated = UiSettingsStore(data)
        updated.initializeWhatsNew(10, 100, 200)
        assertEquals(0, updated.settings.first().whatsNewSeenVersion)
        updated.markWhatsNewSeen(10)
        val recreated = UiSettingsStore(data)
        recreated.initializeWhatsNew(11, 100, 300)
        assertEquals(10, recreated.settings.first().whatsNewSeenVersion)
        assertTrue(whatsNewUnseen(recreated.settings.first().whatsNewSeenVersion, 11, 100, 300))
    }

    @Test fun homeSectionsDefaultVisibleAndPersistIndependently() = kotlinx.coroutines.test.runTest {
        val data = InMemoryPreferencesDataStore(testUserPreferences())
        val store = UiSettingsStore(data)
        assertTrue(store.settings.first().hiddenHomeSections.isEmpty())
        val hidden = setOf(at.bernhardberger.tvhplayer.core.HomeSectionKind.RECENT_CHANNELS,
            at.bernhardberger.tvhplayer.core.HomeSectionKind.ON_NOW)
        hidden.forEach { store.setHomeSectionVisible(it, false) }
        assertEquals(hidden, UiSettingsStore(data).settings.first().hiddenHomeSections)
        hidden.forEach { store.setHomeSectionVisible(it, true) }
        assertTrue(UiSettingsStore(data).settings.first().hiddenHomeSections.isEmpty())
    }

    @Test fun delayedHomeSectionWritesDoNotOverwriteOtherVisibilityChanges() = kotlinx.coroutines.test.runTest {
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val data = InMemoryPreferencesDataStore(testUserPreferences(), beforeUpdate = { release.await() })
        val store = UiSettingsStore(data)
        val first = launch { store.setHomeSectionVisible(at.bernhardberger.tvhplayer.core.HomeSectionKind.RECENT_CHANNELS, false) }
        val second = launch { store.setHomeSectionVisible(at.bernhardberger.tvhplayer.core.HomeSectionKind.ON_NOW, false) }
        runCurrent()
        assertTrue(store.settings.first().hiddenHomeSections.isEmpty())
        release.complete(Unit)
        first.join(); second.join()
        assertEquals(setOf(at.bernhardberger.tvhplayer.core.HomeSectionKind.RECENT_CHANNELS,
            at.bernhardberger.tvhplayer.core.HomeSectionKind.ON_NOW), store.settings.first().hiddenHomeSections)
    }

    @Test fun guideSelectionPersistsIndependentlyOfViewOptions() = kotlinx.coroutines.test.runTest {
        val data = InMemoryPreferencesDataStore(testUserPreferences())
        val store = UiSettingsStore(data)
        assertEquals(GuideProgramSelection.SHOW_DETAILS, store.settings.first().guideProgramSelection)
        store.setGuideProgramSelection(GuideProgramSelection.START_WATCHING)
        store.setGuideView(GuideView(headline = false))
        val reopened = UiSettingsStore(data)
        assertEquals(GuideProgramSelection.START_WATCHING, reopened.settings.first().guideProgramSelection)
        reopened.setGuideProgramSelection(GuideProgramSelection.SHOW_DETAILS)
        assertEquals(GuideProgramSelection.SHOW_DETAILS, store.settings.first().guideProgramSelection)
        assertFalse(store.settings.first().guideView.headline)
    }

    @Test fun channelNumbersDefaultToOnAndPersistAcrossStoreRecreation() = kotlinx.coroutines.test.runTest {
        val data = InMemoryPreferencesDataStore(testUserPreferences())
        val store = UiSettingsStore(data)
        assertTrue(UiSettings().showChannelNumbers)
        assertTrue(store.settings.first().showChannelNumbers)
        store.setShowChannelNumbers(false)
        assertFalse(UiSettingsStore(data).settings.first().showChannelNumbers)
        store.setShowChannelNumbers(true)
        assertTrue(UiSettingsStore(data).settings.first().showChannelNumbers)
    }

    @Test
    fun playbackAutoStart_isDisabledWhenNoPreferenceHasBeenSaved() {
        assertFalse(resolvePlaybackAutoStart(null))
    }

    @Test
    fun playbackAutoStart_respectsSavedPreference() {
        assertFalse(resolvePlaybackAutoStart(false))
        assertTrue(resolvePlaybackAutoStart(true))
    }
}
