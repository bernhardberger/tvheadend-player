@file:Suppress("LongMethod", "LongParameterList")

package at.bernhardberger.tvhplayer.touch.settings

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvheadend.sdk.core.ChannelTag
import at.bernhardberger.tvheadend.sdk.core.ServerProfileAuthenticationMode
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileSummary
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.serverProfileAddress
import at.bernhardberger.tvhplayer.settings.serverProfileDisplayName
import at.bernhardberger.tvhplayer.touch.connect.ActiveConnectionUiState
import at.bernhardberger.tvhplayer.touch.connect.ConnectViewModel
import at.bernhardberger.tvhplayer.touch.connect.ConnectionStatus
import at.bernhardberger.tvhplayer.touch.connect.EditConnectionFlow
import at.bernhardberger.tvhplayer.touch.connect.FirstRunFlow
import at.bernhardberger.tvhplayer.touch.connect.connectionStatus
import at.bernhardberger.tvhplayer.touch.ui.BottomWindowNotices
import at.bernhardberger.tvhplayer.touch.ui.ConnectionHealth
import at.bernhardberger.tvhplayer.ui.screens.settings.rememberSavedConnectionRestore
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import at.bernhardberger.tvhplayer.viewmodels.ChannelScopeState
import at.bernhardberger.tvhplayer.viewmodels.ChannelsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SettingsPageHost(
    session: TvheadendSession,
    owner: AppProfileOwner,
    connect: ConnectViewModel,
    connection: AppConnectionViewModel,
    channels: ChannelsViewModel,
    notices: NoticeCenter,
    playerSettings: PlayerSettingsStore?,
    onClearCache: (suspend () -> Unit)?,
    initialCategory: SettingsCategory?,
    directSection: Boolean,
    signIn: Boolean,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val profile by owner.serverProfile.collectAsStateWithLifecycle()
    val profiles by owner.profiles.collectAsStateWithLifecycle()
    val presentation by connection.uiState.collectAsStateWithLifecycle()
    val streamProfilesResult by owner.streamProfiles.collectAsStateWithLifecycle()
    val selectedStreamProfileId by owner.selectedStreamProfileId.collectAsStateWithLifecycle()
    val observation by channels.observation.collectAsStateWithLifecycle()
    val scopeState by channels.scope.collectAsStateWithLifecycle()
    val tagsFailed by channels.settingsFailure.collectAsStateWithLifecycle()
    val cacheStats by session.cache.statistics.collectAsStateWithLifecycle()
    val storedPlayer = playerSettings
        ?.playerSettings
        ?.collectAsStateWithLifecycle(initialValue = PlayerSettings())
        ?.value
        ?: PlayerSettings()
    val coroutineScope = rememberCoroutineScope()
    var clearingCache by remember { mutableStateOf(false) }

    val list = profiles as? ServerProfileListResult.Available
    val activeProfile = list?.profiles?.firstOrNull { it.id == list.activeId }
    val status = connectionStatus(profile, presentation)
    val context = LocalContext.current
    val uiState = SettingsUiState(
        servers = SettingsServersState(
            active = activeProfile?.toActiveUiState(status),
            saved = list?.profiles.orEmpty().map {
                SettingsSavedServer(
                    id = it.id,
                    name = serverProfileDisplayName(it),
                    address = serverProfileAddress(it),
                    active = it.id == list?.activeId,
                )
            },
            removing = connect.removing,
        ),
        player = storedPlayer,
        streamProfiles = (streamProfilesResult as? StreamProfilesResult.Available)?.profiles.orEmpty(),
        selectedStreamProfileId = selectedStreamProfileId,
        tags = buildTagsState(
            allLabel = stringResource(SharedR.string.all_channels),
            tags = observation.channelCatalogForDisplay?.tags.orEmpty(),
            scope = scopeState,
            failed = tagsFailed,
        ),
        cacheBytes = cacheStats.metadataBytes + cacheStats.artworkBytes,
        clearingCache = clearingCache,
        about = SettingsAboutState(
            versionName = rememberAppVersion(context),
            serverSummary = serverSummary(observation.sessionState),
        ),
    )

    var editing by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val clearCacheAction: () -> Unit = {
        if (!clearingCache) {
            clearingCache = true
            val noticeContext = notices.context()
            coroutineScope.launch {
                val ok = try {
                    onClearCache?.invoke() ?: session.cache.clear()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                } finally {
                    clearingCache = false
                }
                notices.post(Notice.CacheClear(success = ok), noticeContext)
            }
        }
    }
    val actions = SettingsActions(
        onBack = onBack,
        onEditServer = { if (!connect.removing) editing = true },
        onRemoveServer = { if (activeProfile != null) connect.remove(activeProfile.id) },
        onReconnectServer = { connection.reconnectNow() },
        onSwitchServer = { connect.switchActive(it) },
        onAddServer = { if (!connect.removing) adding = true },
        onSelectStreamProfile = { id -> coroutineScope.launch { owner.selectStreamProfile(id) } },
        onVideoScaling = { preset -> coroutineScope.launch { playerSettings?.setVideoScaling(preset) } },
        onDeinterlacing = { mode -> coroutineScope.launch { playerSettings?.setDeinterlacing(mode) } },
        onTimeshift = { enabled -> coroutineScope.launch { playerSettings?.setTimeshiftEnabled(enabled) } },
        onStartupBuffer = { ms -> coroutineScope.launch { playerSettings?.setStartupBufferMillis(ms) } },
        onAudioLanguages = { langs -> coroutineScope.launch { playerSettings?.setAudioLanguages(langs) } },
        onAudioFormat = { fmt -> coroutineScope.launch { playerSettings?.setAudioFormat(fmt) } },
        onAudioDescription = { enabled -> coroutineScope.launch { playerSettings?.setAudioDescription(enabled) } },
        onSubtitleLanguage = { lang -> coroutineScope.launch { playerSettings?.setSubtitleLanguage(lang) } },
        onAdBreakMode = { mode -> coroutineScope.launch { playerSettings?.setAdBreakMode(mode) } },
        onSkipLanding = { landing -> coroutineScope.launch { playerSettings?.setSkipLanding(landing) } },
        onSkipCuts = { enabled -> coroutineScope.launch { playerSettings?.setSkipCuts(enabled) } },
        onOfferProgramStart = { enabled -> coroutineScope.launch { playerSettings?.setOfferProgramStart(enabled) } },
        onClearCache = clearCacheAction,
        onToggleTag = { id -> channels.toggleScopeVisibility(id) },
        onSelectDefaultTag = { id -> channels.selectTag(id) },
        onRetryTags = { channels.retrySettings() },
    )

    SettingsScreen(uiState, actions, initialCategory, directSection)
    SettingsServerFlows(
        session = session,
        owner = owner,
        connect = connect,
        activeProfile = activeProfile,
        listed = list != null,
        editing = editing,
        adding = adding,
        signIn = signIn,
        onStopAdding = { adding = false },
        onStopEditing = { editing = false },
        onSaved = {
            editing = false
            onSaved()
        },
        onBack = onBack,
    )
}

@Composable
private fun BoxScope.SettingsServerFlows(
    session: TvheadendSession,
    owner: AppProfileOwner,
    connect: ConnectViewModel,
    activeProfile: ServerProfileSummary?,
    listed: Boolean,
    editing: Boolean,
    adding: Boolean,
    signIn: Boolean,
    onStopAdding: () -> Unit,
    onStopEditing: () -> Unit,
    onSaved: () -> Unit,
    onBack: () -> Unit,
) {
    val kept = keptSetupHolder(connect, activeProfile, listed, adding)
    val modal = serverModalMode(connect.removing, adding, editing || signIn, activeProfile != null || kept != null)
    LaunchedEffect(modal) { if (modal == ServerModalMode.None) connect.releaseEditor() }
    val modalLoaded = when (modal) {
        ServerModalMode.Add -> {
            AddServerOverlay(session, owner, connect, onStopAdding)
            true
        }
        ServerModalMode.Edit -> EditServerOverlay(
            session, owner, connect, activeProfile, kept, signIn, onStopEditing, onSaved, onBack,
        )
        ServerModalMode.None -> false
    }
    if (!modalLoaded) BottomWindowNotices()
}

private enum class ServerModalMode { None, Add, Edit }

private fun keptSetupHolder(
    connect: ConnectViewModel,
    activeProfile: ServerProfileSummary?,
    listed: Boolean,
    adding: Boolean,
) = connect.openEditor.takeIf { activeProfile == null && !listed && !adding }

private fun serverModalMode(
    removing: Boolean,
    adding: Boolean,
    editingRequested: Boolean,
    hasTarget: Boolean,
): ServerModalMode = when {
    removing -> ServerModalMode.None
    adding -> ServerModalMode.Add
    editingRequested && hasTarget -> ServerModalMode.Edit
    else -> ServerModalMode.None
}

@Composable
private fun AddServerOverlay(
    session: TvheadendSession,
    owner: AppProfileOwner,
    connect: ConnectViewModel,
    onStopAdding: () -> Unit,
) {
    val restoreSaved = rememberSavedConnectionRestore(session, owner)
    val setup = connect.adder(restoreSaved)
    LaunchedEffect(setup, setup.finished) {
        if (setup.finished) {
            connect.releaseEditor()
            onStopAdding()
        }
    }
    FirstRunFlow(
        setup,
        onCancel = {
            if (!setup.saving) {
                connect.releaseEditor()
                onStopAdding()
            }
        },
    )
}

@Composable
private fun EditServerOverlay(
    session: TvheadendSession,
    owner: AppProfileOwner,
    connect: ConnectViewModel,
    activeProfile: ServerProfileSummary?,
    kept: at.bernhardberger.tvhplayer.touch.connect.ConnectionSetupHolder?,
    signIn: Boolean,
    onStopEditing: () -> Unit,
    onSaved: () -> Unit,
    onBack: () -> Unit,
): Boolean {
    val restoreSaved = rememberSavedConnectionRestore(session, owner)
    val setup = if (activeProfile != null) {
        connect.editor(
            activeProfile.id, activeProfile.label.orEmpty(),
            activeProfile.requiresPasswordEntry, restoreSaved,
        )
    } else checkNotNull(kept)
    LaunchedEffect(setup, setup.finished) {
        if (setup.finished) {
            connect.releaseEditor()
            onSaved()
        }
    }
    EditConnectionFlow(
        setup,
        onClose = {
            connect.releaseEditor()
            if (signIn) onBack() else onStopEditing()
        },
        focusPassword = signIn,
    )
    return setup.loaded
}

internal fun connectionHealthFor(status: ConnectionStatus): ConnectionHealth = when (status.kind) {
    ConnectionStatus.Kind.Connected -> ConnectionHealth.Connected
    ConnectionStatus.Kind.Working -> ConnectionHealth.Working
    ConnectionStatus.Kind.Failed -> ConnectionHealth.Failed
}

private val ServerProfileSummary.requiresPasswordEntry: Boolean
    get() = authenticationMode == ServerProfileAuthenticationMode.PASSWORD && !credentialsAvailable

private fun ServerProfileSummary.toActiveUiState(status: ConnectionStatus) = ActiveConnectionUiState(
    name = serverProfileDisplayName(this),
    address = host,
    port = port,
    username = username.takeIf { authenticationMode == ServerProfileAuthenticationMode.PASSWORD }.orEmpty(),
    status = status,
)

private fun buildTagsState(
    allLabel: String,
    tags: List<ChannelTag>,
    scope: ChannelScopeState,
    failed: Boolean,
): SettingsTagsState = when {
    failed -> SettingsTagsState(loaded = scope.settingsLoaded, failed = true)
    !scope.settingsLoaded -> SettingsTagsState(loaded = false)
    else -> {
        val allVisible = scope.visibility.isAllChannelsVisible()
        val visibleCount = tags.count { scope.visibility.isTagVisible(it.id) } + if (allVisible) 1 else 0
        val rows = buildList {
            add(
                SettingsTagRow(
                    id = null,
                    name = allLabel,
                    visible = allVisible,
                    canDisable = !allVisible || visibleCount > 1,
                    isDefault = scope.scope.activeTagId == null,
                ),
            )
            tags.forEach { tag ->
                val visible = scope.visibility.isTagVisible(tag.id)
                add(
                    SettingsTagRow(
                        id = tag.id,
                        name = tag.name.orEmpty(),
                        visible = visible,
                        canDisable = !visible || visibleCount > 1,
                        isDefault = scope.scope.activeTagId == tag.id,
                    ),
                )
            }
        }
        SettingsTagsState(loaded = true, failed = false, rows = rows)
    }
}

@Composable
private fun rememberAppVersion(context: Context): String = remember(context) {
    try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    } catch (_: Exception) {
        ""
    }
}

private fun serverSummary(state: SessionState): String? {
    val ready = state as? SessionState.Ready ?: return null
    return listOfNotNull(ready.capabilities.serverName, ready.capabilities.serverVersion)
        .filter { it.isNotBlank() }
        .joinToString(" • ")
        .ifBlank { null }
}
