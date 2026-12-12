package at.bernhardberger.tvhplayer.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiSettingsTest {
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
        val data = InMemoryPreferencesDataStore()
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
        val data = InMemoryPreferencesDataStore(beforeUpdate = { release.await() })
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
        val data = InMemoryPreferencesDataStore()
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
        val data = InMemoryPreferencesDataStore()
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
