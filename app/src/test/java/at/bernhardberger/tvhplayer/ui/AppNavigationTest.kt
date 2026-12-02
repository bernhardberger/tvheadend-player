package at.bernhardberger.tvhplayer.ui

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationTest {
    @Test
    fun inventoryContainsEveryProductionDestinationAndSettingsSection() {
        val keys = setOf<AppNavKey>(
            HomeKey,
            ChannelsKey,
            GuideKey,
            RecordingsKey,
            ProfileChooserKey,
            SettingsKey(SettingsSection.GENERAL),
            LivePlayerKey(channelId = 42, channelName = "News"),
            RecordingPlayerKey(
                recordingId = 7,
                start = RecordingStartMode.START_OVER,
            ),
        )
        assertEquals(AppDestination.entries.toSet(), keys.mapTo(mutableSetOf()) { it.destination })
        assertEquals(
            setOf(
                SettingsSection.GENERAL,
                SettingsSection.PROFILES,
                SettingsSection.CHANNEL_TAGS,
                SettingsSection.CONNECTION,
                SettingsSection.PLAYER,
                SettingsSection.AUDIO,
                SettingsSection.APPLIANCE,
            ),
            SettingsSection.entries.toSet(),
        )
    }

    @Test
    fun parameterizedPlayerKeysRetainTypedState() {
        assertEquals(
            LivePlayerKey(channelId = 42, channelName = "News / HD"),
            LivePlayerKey(channelId = 42, channelName = "News / HD"),
        )
        assertEquals(
            RecordingStartMode.RESUME,
            RecordingPlayerKey(recordingId = 7).start,
        )
    }

    @Test
    fun everyRouteShapeRoundTripsThroughTheNavigationSerializer() {
        val routes = listOf<AppNavKey>(
            HomeKey,
            ChannelsKey,
            GuideKey,
            RecordingsKey,
            ProfileChooserKey,
            SettingsKey(SettingsSection.CONNECTION),
            SettingsKey(SettingsSection.CONNECTION, openConnectionSetup = true),
            SettingsKey(SettingsSection.PROFILES),
            SettingsKey(SettingsSection.PLAYER),
            LivePlayerKey(channelId = 42, channelName = "News / HD"),
            RecordingPlayerKey(recordingId = 7, start = RecordingStartMode.START_OVER),
        )
        val serializer = ListSerializer(AppNavKey.serializer())

        assertEquals(
            routes,
            Json.decodeFromString(serializer, Json.encodeToString(serializer, routes)),
        )
    }

    @Test
    fun invalidPlayerIdentifiersAreRejectedBeforeNavigationOrRestoration() {
        assertThrows(IllegalArgumentException::class.java) {
            LivePlayerKey(channelId = 0, channelName = "Invalid")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RecordingPlayerKey(recordingId = -1)
        }
        val encoded = Json.encodeToString(
            LivePlayerKey.serializer(),
            LivePlayerKey(channelId = 42, channelName = "News"),
        ).replace("\"channelId\":42", "\"channelId\":0")
        assertThrows(IllegalArgumentException::class.java) {
            Json.decodeFromString(LivePlayerKey.serializer(), encoded)
        }
    }

    @Test
    fun topLevelNavigationRetainsSiblingStateWithoutCreatingBackHistory() {
        val stack = mutableListOf<AppNavKey>(
            ChannelsKey,
            GuideKey,
            SettingsKey(SettingsSection.PLAYER),
        )

        stack.navigateTopLevel(GuideKey)

        assertEquals(GuideKey, stack.last())
        assertEquals(1, stack.count { it == GuideKey })
        assertEquals(SettingsSection.PLAYER, stack.lastSettingsSection())
        assertFalse(stack.hasTransientDestinationBelowTop())
    }

    @Test
    fun backFromATopLevelDestinationSelectsHomeAndKeepsSiblings() {
        val stack = mutableListOf<AppNavKey>(HomeKey)
        stack.navigateTopLevel(ChannelsKey)
        stack.navigateTopLevel(GuideKey)

        assertTrue(stack.navigateBackTowardHome())

        assertEquals(listOf(ChannelsKey, GuideKey, HomeKey), stack)
        assertFalse(stack.navigateBackTowardHome())
    }

    @Test
    fun backFromAPlayerReturnsToThePageBelowIt() {
        val stack = mutableListOf<AppNavKey>(HomeKey, GuideKey)
        stack.pushTransient(LivePlayerKey(channelId = 42, channelName = "News"))

        assertTrue(stack.navigateBackTowardHome())

        assertEquals(listOf(HomeKey, GuideKey), stack)
    }

    @Test
    fun topLevelNavigationDiscardsTransientDestinationsBeforeSelectingSibling() {
        val settings = SettingsKey(SettingsSection.PLAYER)
        val stack = mutableListOf<AppNavKey>(
            ChannelsKey,
            settings,
            LivePlayerKey(channelId = 42, channelName = "News"),
            RecordingPlayerKey(recordingId = 7),
        )

        stack.navigateTopLevel(ChannelsKey)

        assertEquals(listOf(settings, ChannelsKey), stack)
        assertFalse(stack.hasTransientDestinationBelowTop())
    }

    @Test
    fun transientDestinationsPushPopAndRootReplacementIsAtomic() {
        val stack = mutableListOf<AppNavKey>(ChannelsKey, GuideKey)
        val player = LivePlayerKey(channelId = 42, channelName = "News")

        stack.pushTransient(player)
        val recording = RecordingPlayerKey(recordingId = 7)
        stack.pushTransient(recording)
        assertTrue(stack.hasTransientDestinationBelowTop())
        assertEquals(recording, stack.removeLast())
        assertEquals(player, stack.removeLast())

        stack.replaceRoot(SettingsKey(SettingsSection.CONNECTION))
        assertEquals(
            listOf(SettingsKey(SettingsSection.CONNECTION)),
            stack,
        )
    }
}
