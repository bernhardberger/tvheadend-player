package at.bernhardberger.tvhplayer.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileSummary
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.core.DEFAULT_HTSP_PORT
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.compactServerName
import at.bernhardberger.tvhplayer.settings.serverProfileDisplayName
import at.bernhardberger.tvhplayer.ui.screens.onboarding.SetupMode
import at.bernhardberger.tvhplayer.ui.components.serverAvatarLook
import org.koin.compose.koinInject

@Composable
internal fun AddServer(
    owner: AppProfileOwner,
    interruption: () -> PlaybackInterruption,
    stopPlaying: suspend () -> Unit,
    showExisting: (ServerProfileId) -> Unit,
    onSaved: () -> Unit,
    existingProfile: (String, Int, String, Boolean) -> Boolean,
    onAddName: () -> Unit,
    session: TvheadendSession = koinInject(),
) {
    val restore = rememberSavedConnectionRestore(session, owner)
    val editor = remember(restore) {
        ProfileSetupEditor(owner, target = null, activate = true, restoreActive = restore,
            onAlreadyExists = showExisting)
    }
    SettingsConnection(
        settingsStore = editor,
        session = session,
        restoreSaved = restore,
        mode = SetupMode.ADD,
        onSaved = onSaved,
        interruptsPlayback = { interruption() != PlaybackInterruption.NONE },
        existingProfile = existingProfile,
        onAddName = onAddName,
        beforeTest = { owner.setSetupTrialConnection(true); stopPlaying() },
        sessionLock = owner.connectionChanges,
        connectionGeneration = { owner.configurationGeneration.value },
        confirmSwitch = { form, onSwitch, onKeep ->
            val host = form.host.trim()
            val username = form.username.trim().ifBlank { null }
            val port = form.port.trim().toIntOrNull() ?: DEFAULT_HTSP_PORT
            SwitchServerDialog(
                name = compactServerName(host, port, username),
                look = serverAvatarLook(host, port, null, username),
                detail = serverConfirmationDetail(host, port, username),
                interruption = interruption(),
                onSwitch = onSwitch,
                onKeep = onKeep,
            )
        },
    )
}

@Composable
internal fun EditServer(
    target: ServerProfileSummary,
    mode: SetupMode,
    owner: AppProfileOwner,
    activeId: ServerProfileId?,
    interruption: () -> PlaybackInterruption,
    stopPlaying: suspend () -> Unit,
    showExisting: (ServerProfileId) -> Unit,
    onSaved: () -> Unit,
    existingProfile: (String, Int, String, Boolean) -> Boolean,
    session: TvheadendSession = koinInject(),
) {
    val restore = rememberSavedConnectionRestore(session, owner)
    val active = target.id == activeId
    val editor = remember(target.id, mode, restore) {
        ProfileSetupEditor(owner, target, activate = mode == SetupMode.PASSWORD, restoreActive = restore,
            onAlreadyExists = showExisting)
    }
    val name = serverProfileDisplayName(target)
    SettingsConnection(
        settingsStore = editor,
        session = session,
        restoreSaved = restore,
        mode = mode,
        profileName = name,
        onSaved = onSaved,
        interruptsPlayback = {
            mode == SetupMode.PASSWORD && !active && interruption() != PlaybackInterruption.NONE
        },
        // Testing a server that isn't in use stops playback without asking (owner decision).
        // Checked before the test, so a duplicate stops nothing; the save would refuse it anyway.
        existingProfile = existingProfile,
        beforeTest = { owner.setSetupTrialConnection(true); if (!active) stopPlaying() },
        sessionLock = owner.connectionChanges,
        connectionGeneration = { owner.configurationGeneration.value },
        confirmSwitch = { form, onSwitch, onKeep ->
            val host = form.host.trim()
            val port = form.port.trim().toIntOrNull() ?: DEFAULT_HTSP_PORT
            val username = form.username.trim().ifBlank { null }
            SwitchServerDialog(name, serverAvatarLook(host, port, target.label, username),
                serverConfirmationDetail(host, port, username), interruption(), onSwitch, onKeep)
        },
    )
}
