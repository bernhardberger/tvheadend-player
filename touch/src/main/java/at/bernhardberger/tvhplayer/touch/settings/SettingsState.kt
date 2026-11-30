package at.bernhardberger.tvhplayer.touch.settings

import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.StreamProfile
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.settings.AudioFormatPreference
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.SkipLanding
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.touch.connect.ActiveConnectionUiState

internal enum class SettingsCategory {
    Servers,
    Playback,
    Audio,
    Recordings,
    Tags,
    About,
}

internal data class SettingsSavedServer(
    val id: ServerProfileId,
    val name: String,
    val address: String,
    val active: Boolean,
)

internal data class SettingsServersState(
    val active: ActiveConnectionUiState? = null,
    val saved: List<SettingsSavedServer> = emptyList(),
    val removing: Boolean = false,
)

internal data class SettingsTagRow(
    val id: ChannelTagId?,
    val name: String,
    val visible: Boolean,
    val canDisable: Boolean,
    val isDefault: Boolean,
)

internal data class SettingsTagsState(
    val loaded: Boolean = true,
    val failed: Boolean = false,
    val rows: List<SettingsTagRow> = emptyList(),
)

internal data class SettingsAboutState(
    val versionName: String,
    val serverSummary: String?,
)

internal data class SettingsUiState(
    val servers: SettingsServersState = SettingsServersState(),
    val player: PlayerSettings = PlayerSettings(),
    val streamProfiles: List<StreamProfile> = emptyList(),
    val selectedStreamProfileId: StreamProfileId? = null,
    val tags: SettingsTagsState = SettingsTagsState(),
    val cacheBytes: Long = 0L,
    val clearingCache: Boolean = false,
    val about: SettingsAboutState = SettingsAboutState(versionName = "", serverSummary = null),
)

internal data class SettingsActions(
    val onBack: () -> Unit = {},
    val onEditServer: (ActiveConnectionUiState) -> Unit = {},
    val onRemoveServer: (ActiveConnectionUiState) -> Unit = {},
    val onReconnectServer: () -> Unit = {},
    val onSwitchServer: (ServerProfileId) -> Unit = {},
    val onAddServer: (() -> Unit)? = null,
    val onSelectStreamProfile: (StreamProfileId?) -> Unit = {},
    val onVideoScaling: (VideoScalingPreset) -> Unit = {},
    val onDeinterlacing: (DeinterlaceMode) -> Unit = {},
    val onTimeshift: (Boolean) -> Unit = {},
    val onStartupBuffer: (Int) -> Unit = {},
    val onAudioLanguages: (List<String>) -> Unit = {},
    val onAudioFormat: (AudioFormatPreference) -> Unit = {},
    val onAudioDescription: (Boolean) -> Unit = {},
    val onSubtitleLanguage: (String?) -> Unit = {},
    val onAdBreakMode: (AdBreakMode) -> Unit = {},
    val onSkipLanding: (SkipLanding) -> Unit = {},
    val onSkipCuts: (Boolean) -> Unit = {},
    val onOfferProgramStart: (Boolean) -> Unit = {},
    val onClearCache: () -> Unit = {},
    val onToggleTag: (ChannelTagId?) -> Unit = {},
    val onSelectDefaultTag: (ChannelTagId?) -> Unit = {},
    val onRetryTags: () -> Unit = {},
)
