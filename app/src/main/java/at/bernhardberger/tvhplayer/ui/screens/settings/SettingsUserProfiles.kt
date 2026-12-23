package at.bernhardberger.tvhplayer.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.UserProfile
import at.bernhardberger.tvhplayer.settings.UserProfileMode
import at.bernhardberger.tvhplayer.settings.UserProfiles
import at.bernhardberger.tvhplayer.ui.SettingsSection
import at.bernhardberger.tvhplayer.ui.components.ConfirmationChoice
import at.bernhardberger.tvhplayer.ui.components.ConfirmationDialog
import at.bernhardberger.tvhplayer.ui.components.ConfirmationSubject
import at.bernhardberger.tvhplayer.ui.components.depth.DepthLevel
import at.bernhardberger.tvhplayer.ui.components.depth.DepthNavigationState
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

private const val ADD = "user-profile-add"
private const val START_WITH = "user-profile-start-with"
internal fun userProfileRowId(id: String) = "user-profile:$id"

@Composable
private fun modeLabel(mode: UserProfileMode) = stringResource(when (mode) {
    UserProfileMode.FULL -> R.string.settings_profiles_mode_full
    UserProfileMode.SIMPLE -> R.string.settings_profiles_mode_simple
})

@Composable
internal fun settingsUserProfileLevels(
    profiles: UserProfiles,
    switching: Boolean,
    onUse: (String) -> Unit,
    onEditName: (String) -> Unit,
    onEditMode: (String, UserProfileMode) -> Unit,
    onPauseAndRewind: (String, Boolean) -> Unit,
    onGuide: (String, Boolean) -> Unit,
    onRecordings: (String, Boolean) -> Unit,
    onRemove: (String) -> Unit,
    onStartWith: (String?, Boolean) -> Unit,
): List<DepthLevel> {
    val title = stringResource(R.string.settings_profiles)
    val activeLabel = stringResource(R.string.settings_profiles_active)
    val lastUsed = stringResource(R.string.settings_profiles_last_used)
    val ask = stringResource(R.string.settings_profiles_ask_at_startup)
    val showAsk = profiles.askAtStartup && profiles.profiles.size > 1
    val startWith = stringResource(R.string.settings_profiles_start_with)
    val mode = stringResource(R.string.settings_profiles_mode)
    return buildList {
        add(settingsLevel(SettingsSection.PROFILES.name, title, buildList {
            profiles.profiles.forEach { profile ->
                val row = userProfileRowId(profile.id)
                val active = profile.id == profiles.active?.id
                val modeInfo =
                    if (active) stringResource(R.string.settings_profiles_in_use_mode, modeLabel(profile.mode))
                    else modeLabel(profile.mode)
                val info = if (profile.currentConnectionId == null)
                    stringResource(R.string.settings_profiles_no_connection, modeInfo) else modeInfo
                add(settingsRow(row, profile.name, info, child = row, icon = AppR.drawable.ic_person,
                    accessibilityLabel = if (active) "${profile.name}, $info" else null,
                    announcement = activeLabel.takeIf { active }))
            }
            add(settingsRow(ADD, stringResource(R.string.settings_profiles_add), icon = AppR.drawable.ic_add,
                supporting = if (profiles.active?.currentConnectionId == null)
                    stringResource(R.string.settings_profiles_add_needs_connection) else null,
                enabled = profiles.active?.currentConnectionId != null, onClick = { onEditName(ADD) }))
            add(settingsRow(START_WITH, startWith, if (showAsk) ask else
                profiles.profiles.firstOrNull { it.id == profiles.startWithId }?.name ?: lastUsed,
                child = START_WITH, icon = AppR.drawable.ic_schedule))
        }, initialItemId = profiles.active?.id?.let(::userProfileRowId)))
        add(settingsLevel(START_WITH, startWith,
            buildList {
                add(settingsRow("last-used", lastUsed, selected = !showAsk && profiles.startWithId == null,
                    onClick = { onStartWith(null, false) }))
                if (profiles.profiles.size > 1) add(settingsRow("ask", ask, selected = showAsk,
                    onClick = { onStartWith(null, true) }))
            } + profiles.profiles.map { profile ->
                settingsRow(userProfileRowId(profile.id), profile.name, selected = profile.id == profiles.startWithId,
                    onClick = { onStartWith(profile.id, false) })
            }, initialItemId = if (showAsk) "ask" else profiles.startWithId?.let(::userProfileRowId) ?: "last-used"))
        profiles.profiles.forEach { profile ->
            val page = userProfileRowId(profile.id)
            val modeLevel = "$page:mode"
            val active = profile.id == profiles.active?.id
            add(settingsLevel(page, profile.name, buildList {
                if (!active) add(settingsRow("use-profile", stringResource(R.string.settings_profiles_use),
                    icon = AppR.drawable.ic_check_circle_outlined, busy = switching,
                    onClick = { if (!switching) onUse(profile.id) }))
                add(settingsRow("profile-name", stringResource(R.string.settings_profiles_name), profile.name,
                    icon = AppR.drawable.ic_edit, onClick = { onEditName(profile.id) }))
                add(settingsRow(
                    "profile-mode", mode, modeLabel(profile.mode), child = modeLevel, icon = AppR.drawable.ic_tune))
                if (profile.mode == UserProfileMode.SIMPLE) {
                    add(settingsRow(
                        "profile-pause-and-rewind", stringResource(R.string.settings_profiles_pause_and_rewind),
                        supporting = stringResource(R.string.settings_profiles_pause_and_rewind_description),
                        icon = AppR.drawable.ic_pause,
                        checked = profile.pauseAndRewind,
                        onClick = { onPauseAndRewind(profile.id, !profile.pauseAndRewind) }))
                    add(settingsRow("profile-guide", stringResource(R.string.nav_epg),
                        supporting = stringResource(R.string.settings_profiles_guide_description),
                        icon = AppR.drawable.ic_event,
                        checked = profile.guide, onClick = { onGuide(profile.id, !profile.guide) }))
                    add(settingsRow("profile-recordings", stringResource(R.string.nav_recordings),
                        supporting = stringResource(R.string.settings_profiles_recordings_description),
                        icon = AppR.drawable.ic_video_library,
                        checked = profile.recordings, onClick = { onRecordings(profile.id, !profile.recordings) }))
                }
                if (!active && profiles.profiles.size > 1)
                    add(settingsRow("remove-profile", stringResource(R.string.settings_profiles_remove),
                        icon = AppR.drawable.ic_delete_outlined, onClick = { onRemove(profile.id) }))
            }))
            add(settingsLevel(modeLevel, mode, UserProfileMode.entries.map { choice ->
                val description = stringResource(when (choice) {
                    UserProfileMode.FULL -> R.string.settings_profiles_mode_full_description
                    UserProfileMode.SIMPLE -> R.string.settings_profiles_mode_simple_description
                })
                settingsRow(choice.name, modeLabel(choice), description, selected = choice == profile.mode,
                    onClick = { onEditMode(profile.id, choice) })
            }, initialItemId = profile.mode.name))
        }
    }
}

@Composable
internal fun UserProfileSettings(
    navigation: DepthNavigationState,
    profiles: UserProfiles,
    owner: AppProfileOwner,
    onUse: suspend (String, () -> Boolean) -> Unit,
    isCurrent: Boolean = true,
    content: @Composable (
        levels: List<DepthLevel>, editor: (@Composable () -> Unit)?, closeEditor: () -> Unit,
        dialog: (@Composable () -> Unit)?, closeDialog: () -> Unit,
    ) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPage by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingUse by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val visit = navigation.stack.visit
    val current by androidx.compose.runtime.rememberUpdatedState(isCurrent)
    val closeEditor = { editing = null }
    val closeDialog = { removing = null }
    val switching by owner.switchInProgress.collectAsStateWithLifecycle()
    LaunchedEffect(pendingUse, visit, isCurrent) {
        val request = pendingUse ?: return@LaunchedEffect
        try {
            if (isCurrent && request.second == visit) {
                onUse(request.first) { current && navigation.stack.visit == request.second }
            }
        } finally {
            if (pendingUse == request) pendingUse = null
        }
    }
    val levels = settingsUserProfileLevels(profiles, switching || pendingUse != null, { id ->
        pendingUse = id to navigation.stack.visit
    }, onEditName = { editing = it },
        onEditMode = { id, mode ->
            val visit = navigation.stack.visit
            scope.launch {
                owner.setUserProfileMode(id, mode)
                if (navigation.stack.visit == visit) navigation.pop()
            }
        }, onPauseAndRewind = { id, enabled ->
            scope.launch { owner.setSimpleSwitches(id, pauseAndRewind = enabled) }
        }, onGuide = { id, enabled ->
            scope.launch { owner.setSimpleSwitches(id, guide = enabled) }
        }, onRecordings = { id, enabled ->
            scope.launch { owner.setSimpleSwitches(id, recordings = enabled) }
        }, onRemove = { removing = it }, onStartWith = { id, ask ->
            val visit = navigation.stack.visit
            scope.launch {
                owner.setStartWithUserProfile(id, ask)
                if (navigation.stack.visit == visit) navigation.pop()
            }
        })
    val items = levels.first().rows.map { it.item }
    LaunchedEffect(pendingPage, items) {
        val item = items.firstOrNull { it.id == pendingPage } ?: return@LaunchedEffect
        if (navigation.stack.active.levelId != SettingsSection.PROFILES.name) return@LaunchedEffect
        navigation.update(navigation.stack.focus(item.id, items).enter(item, items))
        pendingPage = null
    }
    val edit = editing
    val edited = profiles.profiles.firstOrNull { it.id == edit }
    val editor: (@Composable () -> Unit)? = if (edit == ADD || edited != null) ({
        UserProfileNameEditor(owner, edited, closeEditor) { id ->
            closeEditor()
            if (edited == null) pendingPage = userProfileRowId(id)
        }
    }) else null
    val target = profiles.profiles.firstOrNull { it.id == removing }
    val dialog: (@Composable () -> Unit)? = target?.let { profile ->
        {
            ConfirmationDialog(
                question = stringResource(R.string.settings_profiles_remove_question),
                subject = ConfirmationSubject.Rule(AppR.drawable.ic_person, profile.name, modeLabel(profile.mode)),
                sentence = stringResource(R.string.settings_profiles_remove_description),
                safe = ConfirmationChoice(
                    stringResource(R.string.settings_profiles_keep), AppR.drawable.ic_close, "keep-user-profile"),
                action = ConfirmationChoice(
                    stringResource(R.string.settings_profiles_remove), AppR.drawable.ic_delete_outlined,
                    "confirm-remove-user-profile"),
                onDismiss = closeDialog,
                onConfirm = {
                    closeDialog()
                    navigation.pop()
                    profiles.active?.let { active ->
                        navigation.update(navigation.stack.focus(userProfileRowId(active.id), items))
                    }
                    scope.launch { owner.removeUserProfile(profile.id) }
                },
            )
        }
    }
    content(levels, editor, closeEditor, dialog, closeDialog)
}

@Composable
internal fun UserProfileNameEditor(
    owner: AppProfileOwner,
    edited: UserProfile?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var error by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    SettingsNameEditor(
        initialName = edited?.name.orEmpty(),
        title =
            stringResource(if (edited == null) R.string.settings_profiles_add else R.string.settings_profiles_rename),
        body = stringResource(R.string.settings_profiles_name_guidance),
        fieldLabel = stringResource(R.string.settings_profiles_name),
        fieldTag = "user-profile-name-field",
        saveTag = "user-profile-name-save",
        error = if (error) stringResource(R.string.settings_profiles_name_invalid) else null,
        onEdit = { error = false },
        onBack = onBack,
        onSave = { name ->
            if (!saving) {
                saving = true
                scope.launch {
                    try {
                        val id = if (edited == null) owner.addUserProfile(name)?.id
                            else edited.id.takeIf { owner.renameUserProfile(it, name) }
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if (id != null) onSaved(id) else error = true
                    } finally {
                        saving = false
                    }
                }
            }
        },
    )
}
