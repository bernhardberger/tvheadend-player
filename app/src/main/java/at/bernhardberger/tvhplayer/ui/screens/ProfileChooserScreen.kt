package at.bernhardberger.tvhplayer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.UserProfile
import at.bernhardberger.tvhplayer.settings.UserProfiles
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvServerAvatarColors
import at.bernhardberger.tvhplayer.ui.components.InsetBringIntoViewSpec
import at.bernhardberger.tvhplayer.ui.components.ServerAvatar
import at.bernhardberger.tvhplayer.ui.components.ServerAvatarLook
import at.bernhardberger.tvhplayer.ui.components.firstLetter
import at.bernhardberger.tvhplayer.ui.screens.settings.SettingsSetupFrame
import at.bernhardberger.tvhplayer.ui.screens.settings.UserProfileNameEditor
import kotlin.math.roundToInt

/** The parked avatar picker's horizontal layout, with profile identity and the shared name editor. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProfileChooserScreen(
    profiles: UserProfiles,
    owner: AppProfileOwner,
    onChoose: suspend (String, () -> Boolean) -> Unit,
    onBack: () -> Unit,
    atStartup: Boolean,
    initialFocusEnabled: Boolean = true,
    isCurrent: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var pending by remember { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    var addFocused by rememberSaveable { mutableStateOf(false) }
    val current by rememberUpdatedState(isCurrent)
    LaunchedEffect(pending, isCurrent) {
        val id = pending ?: return@LaunchedEffect
        try {
            if (isCurrent) onChoose(id) { current && pending == id }
        } finally {
            if (pending == id) pending = null
        }
    }
    val dismiss = {
        if (editing) editing = false
        else {
            pending = null
            onBack()
        }
    }
    SettingsSetupFrame(containLeft = false) {
        BackHandler(enabled = isCurrent, onBack = dismiss)
        Box(Modifier.fillMaxSize()
            .then(if (atStartup) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)
            .testTag("profile-chooser")) {
            if (editing) {
                UserProfileNameEditor(owner, null, onBack = { editing = false }) {
                    focusedId = it
                    addFocused = false
                    editing = false
                }
            } else {
                val ids = profiles.profiles.map { it.id }
                val focusers = remember(ids) { ids.associateWith { FocusRequester() } }
                val colorIndices = remember(ids) { avatarColors(ids) }
                val activeLabel = stringResource(
                    if (atStartup) R.string.profile_chooser_last_used else R.string.settings_profiles_active)
                val add = remember { FocusRequester() }
                val canAdd = profiles.active?.currentConnectionId != null
                val addUnavailable = if (canAdd) null
                    else stringResource(R.string.settings_profiles_add_needs_connection)
                val avatar = focusers[focusedId] ?: focusers[profiles.active?.id] ?: focusers.values.firstOrNull()
                LaunchedEffect(initialFocusEnabled, ids, editing) {
                    if (initialFocusEnabled) {
                        withFrameNanos { }
                        if (addFocused && canAdd) add.requestFocus() else avatar?.requestFocus()
                    }
                }
                val direction = LocalLayoutDirection.current
                val start = contentPadding.calculateStartPadding(direction)
                val end = contentPadding.calculateEndPadding(direction)
                // Reserve the same peek inside the chooser even when it opens beside the rail.
                val scrollStart = TvGridHorizontalMargin
                val scrollEnd = TvGridHorizontalMargin
                val scrollInsets = PaddingValues(start = scrollStart, end = scrollEnd)
                Column(
                    Modifier.fillMaxSize().padding(start = (start - scrollStart).coerceAtLeast(0.dp),
                        end = (end - scrollEnd).coerceAtLeast(0.dp),
                        top = contentPadding.calculateTopPadding() + 52.dp,
                        bottom = contentPadding.calculateBottomPadding()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.profile_chooser_title), style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(scrollInsets).semantics { heading() })
                    Spacer(Modifier.height(32.dp))
                    BoxWithConstraints(contentAlignment = Alignment.TopCenter) {
                        val safeWidth = (maxWidth - scrollStart - scrollEnd).coerceAtLeast(0.dp)
                        val overflow = profileAvatarWidth * ids.size > safeWidth
                        // Whole slots in the safe area leave only a neighbour's edge in either inset.
                        val slots = (safeWidth / profileAvatarWidth).roundToInt().coerceAtLeast(1)
                        val slotWidth = if (overflow) safeWidth / slots else profileAvatarWidth
                        val scroll = rememberScrollState()
                        val platform = LocalBringIntoViewSpec.current
                        val density = LocalDensity.current
                        val slotPx = with(density) { slotWidth.roundToPx() }
                        val safePx =
                            with(density) { maxWidth.roundToPx() - scrollStart.roundToPx() - scrollEnd.roundToPx() }
                        val bringIntoView = remember(platform, density, scrollInsets, direction) {
                            with(density) {
                                InsetBringIntoViewSpec(platform, scrollInsets.calculateLeftPadding(direction).toPx(),
                                    scrollInsets.calculateRightPadding(direction).toPx())
                            }
                        }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                            Row(Modifier.horizontalScroll(scroll).focusGroup().padding(scrollInsets)) {
                                profiles.profiles.forEachIndexed { index, profile ->
                                    key(profile.id) {
                                        ProfileAvatarChoice(
                                            profile, activeLabel.takeIf { profile.id == profiles.active?.id },
                                            colorIndices.getValue(profile.id), slotWidth,
                                            showCaption = {
                                                // Leave avatar-only hints at the edges, not clipped labels.
                                                val left = index * slotPx - scroll.value
                                                !overflow || (left >= -1 && left + slotPx <= safePx + 1)
                                            },
                                            onChoose = { if (pending == null) pending = profile.id },
                                            modifier = Modifier.focusRequester(focusers.getValue(profile.id))
                                                .focusProperties { if (canAdd) down = add }
                                                .onFocusChanged {
                                                    if (it.isFocused) { focusedId = profile.id; addFocused = false }
                                                })
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    OutlinedButton(onClick = { if (pending == null) editing = true }, enabled = canAdd,
                        modifier = Modifier.focusRequester(add).focusProperties { avatar?.let { up = it } }
                            .semantics { if (addUnavailable != null) stateDescription = addUnavailable }
                            .onFocusChanged { if (it.isFocused) addFocused = true }.testTag("profile-chooser-add")) {
                        Icon(painterResource(AppR.drawable.ic_add), null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.settings_profiles_add))
                    }
                    if (addUnavailable != null) {
                        Text(addUnavailable, modifier = Modifier.clearAndSetSemantics {},
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (pending != null) {
                        Text(stringResource(R.string.profile_chooser_switching),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private val profileAvatarWidth = 170.dp

// Start with an ID-derived colour and probe in persistent profile order. Appending a
// profile never recolours existing avatars; after the palette fills, avoid adjacent repeats.
private fun avatarColors(ids: List<String>): Map<String, Int> = buildMap {
    val size = TvServerAvatarColors.size
    val used = mutableSetOf<Int>()
    var previous = -1
    ids.forEach { id ->
        var color = Math.floorMod(id.hashCode(), size)
        if (used.size < size) {
            while (color in used) color = (color + 1) % size
        } else if (color == previous) {
            color = (color + 1) % size
        }
        put(id, color)
        used += color
        previous = color
    }
}

@Composable
private fun ProfileAvatarChoice(
    profile: UserProfile, status: String?, colorIndex: Int, width: Dp, showCaption: () -> Boolean,
    onChoose: () -> Unit, modifier: Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val letter = profile.name.firstLetter(LocalConfiguration.current.locales[0])
    val look = ServerAvatarLook(colorIndex, letter)
    Surface(onClick = onChoose, modifier = modifier.width(width)
        .onFocusChanged { focused = it.isFocused }
        .semantics {
            contentDescription = if (status != null) "${profile.name}, $status" else profile.name
            role = Role.Button
        }.testTag("profile-chooser-${profile.id}"),
        shape = ClickableSurfaceDefaults.shape(RectangleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent, focusedContainerColor = Color.Transparent)) {
        Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(170.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val size = if (focused) 152.dp else 120.dp
                ServerAvatar(look, size, Modifier.size(size)
                    .then(if (focused) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    else Modifier))
            }
            Column(Modifier.drawWithContent { if (focused || showCaption()) drawContent() },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(profile.name, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp))
                if (status != null) {
                    Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp, top = 4.dp, end = 8.dp))
                }
            }
        }
    }
}
