package at.bernhardberger.tvhplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

@Serializable
internal sealed interface AppNavKey : NavKey

internal enum class AppDestination {
    HOME,
    CHANNELS,
    GUIDE,
    RECORDINGS,
    SWITCH_PROFILE,
    SETTINGS,
    LIVE_PLAYER,
    RECORDING_PLAYER,
}

@Serializable
internal data object HomeKey : AppNavKey

@Serializable
internal data object ChannelsKey : AppNavKey

@Serializable
internal data object GuideKey : AppNavKey

@Serializable
internal data object RecordingsKey : AppNavKey

@Serializable
internal data object ProfileChooserKey : AppNavKey

@Serializable
internal data class SettingsKey(
    val section: SettingsSection = SettingsSection.GENERAL,
    val openConnectionSetup: Boolean = false,
) : AppNavKey

@Serializable
internal data class LivePlayerKey(
    val channelId: Long,
    val channelName: String,
) : AppNavKey {
    init {
        require(channelId > 0) { "Live player channel ID must be positive" }
    }
}

@Serializable
internal data class RecordingPlayerKey(
    val recordingId: Long,
    val start: RecordingStartMode = RecordingStartMode.RESUME,
) : AppNavKey {
    init {
        require(recordingId > 0) { "Recording player ID must be positive" }
    }
}

@Serializable
internal enum class SettingsSection {
    GENERAL,
    PROFILES,
    CHANNEL_TAGS,
    CONNECTION,
    PLAYER,
    AUDIO,
    APPLIANCE,
}

@Serializable
internal enum class RecordingStartMode {
    RESUME,
    START_OVER,
}

internal val AppNavKey.destination: AppDestination
    get() = when (this) {
        HomeKey -> AppDestination.HOME
        ChannelsKey -> AppDestination.CHANNELS
        GuideKey -> AppDestination.GUIDE
        RecordingsKey -> AppDestination.RECORDINGS
        ProfileChooserKey -> AppDestination.SWITCH_PROFILE
        is SettingsKey -> AppDestination.SETTINGS
        is LivePlayerKey -> AppDestination.LIVE_PLAYER
        is RecordingPlayerKey -> AppDestination.RECORDING_PLAYER
    }

@Composable
internal fun rememberAppNavBackStack(vararg elements: AppNavKey): NavBackStack<AppNavKey> =
    rememberSerializable(serializer = serializer()) {
        NavBackStack(*elements)
    }

internal fun MutableList<AppNavKey>.navigateTopLevel(destination: AppNavKey) {
    require(!destination.isTransientDestination())
    removeAll(AppNavKey::isTransientDestination)
    remove(destination)
    add(destination)
}

/**
 * Back from a player pops to the page below it; Back from any other top-level destination selects
 * Home rather than a previously visited sibling, whose entry (and its state) stays in the stack.
 * False on Home itself or an empty stack.
 */
internal fun MutableList<AppNavKey>.navigateBackTowardHome(): Boolean = when {
    isEmpty() -> false
    lastOrNull()?.isTransientDestination() == true -> popNavigation()
    lastOrNull() == HomeKey -> false
    else -> {
        navigateTopLevel(HomeKey)
        true
    }
}

internal fun MutableList<AppNavKey>.pushTransient(destination: AppNavKey) {
    require(destination.isTransientDestination())
    if (lastOrNull() != destination) add(destination)
}

internal fun MutableList<AppNavKey>.replaceRoot(destination: AppNavKey) {
    clear()
    add(destination)
}

internal fun MutableList<AppNavKey>.popNavigation(): Boolean {
    if (size <= 1) return false
    removeAt(lastIndex)
    return true
}

internal fun List<AppNavKey>.lastSettingsSection(): SettingsSection? =
    filterIsInstance<SettingsKey>().lastOrNull()?.section

internal fun List<AppNavKey>.hasTransientDestinationBelowTop(): Boolean =
    dropLast(1).any(AppNavKey::isTransientDestination)

internal fun AppNavKey.isTransientDestination(): Boolean = when (this) {
    ProfileChooserKey,
    is LivePlayerKey,
    is RecordingPlayerKey -> true
    HomeKey,
    ChannelsKey,
    GuideKey,
    RecordingsKey,
    is SettingsKey -> false
}
