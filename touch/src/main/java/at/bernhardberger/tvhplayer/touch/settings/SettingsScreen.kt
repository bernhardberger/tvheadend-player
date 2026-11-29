@file:Suppress("TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.connect.ConnectionIconButton
import at.bernhardberger.tvhplayer.touch.player.label
import at.bernhardberger.tvhplayer.touch.ui.touchSegmentedItemColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    initialCategory: SettingsCategory? = null,
    directSection: Boolean = false,
) {
    val window = currentWindowAdaptiveInfoV2().windowSizeClass
    val wide = window.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND)
    var selectedCategory by rememberSaveable(initialCategory) {
        mutableStateOf(initialCategory ?: SettingsCategory.Servers)
    }
    var openPhoneCategory by rememberSaveable(initialCategory, directSection) {
        mutableStateOf(initialCategory)
    }
    val phoneSubpage = if (wide) null else openPhoneCategory
    BackHandler(enabled = !wide && phoneSubpage != null && !directSection) {
        openPhoneCategory = null
    }
    val scroll = rememberScrollState()
    val topBarColor by animateColorAsState(
        targetValue = if (scroll.canScrollBackward && phoneSubpage != null) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "Settings top bar container",
    )
    val barTitle = phoneSubpage?.let { stringResource(it.pageTitleRes()) }
        ?: stringResource(SharedR.string.nav_settings)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            TopAppBar(
                title = { Text(barTitle, Modifier.semantics { heading() }) },
                navigationIcon = {
                    ConnectionIconButton(
                        R.drawable.connect_back_outline,
                        SharedR.string.back,
                        onClick = {
                            if (phoneSubpage != null && !directSection) {
                                openPhoneCategory = null
                            } else {
                                actions.onBack()
                            }
                        },
                    )
                },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = topBarColor),
            )
            if (wide) {
                WideSettingsBody(selectedCategory, state, actions) { selectedCategory = it }
            } else if (phoneSubpage == null) {
                PhoneSettingsRoot(state) { openPhoneCategory = it }
            } else {
                PhoneSettingsDetail(phoneSubpage, state, actions, scroll)
            }
        }
    }
}

@Composable
private fun WideSettingsBody(
    selected: SettingsCategory,
    state: SettingsUiState,
    actions: SettingsActions,
    onSelect: (SettingsCategory) -> Unit,
) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        LazyColumn(
            Modifier.width(WIDE_LIST_WIDTH).fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CATEGORY_GROUPS.forEach { group ->
                item {
                    CategoryGroupList(group, state, selected = selected, showChevron = false, onClick = onSelect)
                }
            }
        }
        Surface(
            Modifier.weight(1f).fillMaxHeight().padding(bottom = 8.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(
                    stringResource(selected.pageTitleRes()),
                    Modifier.padding(bottom = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                SettingsSectionContent(selected, state, actions)
            }
        }
    }
}

@Composable
private fun PhoneSettingsRoot(
    state: SettingsUiState,
    onOpen: (SettingsCategory) -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CATEGORY_GROUPS.forEach { group ->
                CategoryGroupList(group, state, selected = null, showChevron = true, onClick = onOpen)
            }
        }
    }
}

@Composable
private fun PhoneSettingsDetail(
    category: SettingsCategory,
    state: SettingsUiState,
    actions: SettingsActions,
    scroll: androidx.compose.foundation.ScrollState,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            SettingsSectionContent(category, state, actions)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryGroupList(
    categories: List<SettingsCategory>,
    state: SettingsUiState,
    selected: SettingsCategory?,
    showChevron: Boolean,
    onClick: (SettingsCategory) -> Unit,
) {
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        categories.forEachIndexed { index, category ->
            val summary = categorySummary(category, state)
            SegmentedListItem(
                selected = category == selected,
                onClick = { onClick(category) },
                shapes = ListItemDefaults.segmentedShapes(index, categories.size),
                colors = colors,
                leadingContent = { Icon(painterResource(category.iconRes()), contentDescription = null) },
                supportingContent = { Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = if (showChevron) {
                    { Icon(painterResource(R.drawable.connect_next_outline), contentDescription = null) }
                } else null,
            ) {
                Text(stringResource(category.navTitleRes()), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SettingsSectionContent(
    category: SettingsCategory,
    state: SettingsUiState,
    actions: SettingsActions,
) {
    when (category) {
        SettingsCategory.Servers -> SettingsServersSection(state.servers, actions)
        SettingsCategory.Playback -> SettingsPlaybackSection(state, actions)
        SettingsCategory.Audio -> SettingsAudioSection(state.player, actions)
        SettingsCategory.Recordings -> SettingsRecordingsSection(state, actions)
        SettingsCategory.Tags -> SettingsTagsSection(state.tags, actions)
        SettingsCategory.About -> SettingsAboutSection(state.about)
    }
}

@Composable
private fun categorySummary(category: SettingsCategory, state: SettingsUiState): String = when (category) {
    SettingsCategory.Servers -> state.servers.active?.let {
        "${it.name} · ${stringResource(it.status.text)}"
    } ?: stringResource(R.string.settings_subtitle_servers_none)
    SettingsCategory.Playback -> {
        val profile = state.streamProfiles.firstOrNull { it.id == state.selectedStreamProfileId }?.name
            ?: stringResource(R.string.settings_playback_profile_auto)
        val timeshift = stringResource(
            if (state.player.timeshiftEnabled) R.string.settings_state_on else R.string.settings_state_off,
        )
        stringResource(R.string.settings_summary_playback, profile, timeshift)
    }
    SettingsCategory.Audio -> if (state.player.audioLanguages.isEmpty() && state.player.subtitleLanguage == null) {
        stringResource(R.string.settings_summary_audio_off)
    } else {
        val audio = state.player.audioLanguages.joinToString(", ") { displayLanguageName(it) }
            .ifBlank { stringResource(R.string.settings_audio_format_auto) }
        val sub = state.player.subtitleLanguage?.let(::displayLanguageName)
            ?: stringResource(R.string.settings_subtitles_off)
        stringResource(R.string.settings_summary_audio, audio, sub)
    }
    SettingsCategory.Recordings -> stringResource(state.player.adBreakMode.label)
    SettingsCategory.Tags -> stringResource(
        R.string.settings_summary_tags,
        state.tags.rows.count { it.visible },
    )
    SettingsCategory.About -> state.about.versionName.ifBlank { "GPLv3" }
}

private fun SettingsCategory.navTitleRes(): Int = when (this) {
    SettingsCategory.Servers -> SharedR.string.server_list_title
    SettingsCategory.Playback -> SharedR.string.settings_player
    SettingsCategory.Audio -> SharedR.string.settings_audio_nav
    SettingsCategory.Recordings -> SharedR.string.nav_recordings
    SettingsCategory.Tags -> SharedR.string.settings_channel_tags_nav
    SettingsCategory.About -> SharedR.string.settings_about
}

private fun SettingsCategory.pageTitleRes(): Int = navTitleRes()

private fun SettingsCategory.iconRes(): Int = when (this) {
    SettingsCategory.Servers -> R.drawable.connect_server_outline
    SettingsCategory.Playback -> R.drawable.channels_play
    SettingsCategory.Audio -> R.drawable.player_subtitles
    SettingsCategory.Recordings -> R.drawable.video_library_outline
    SettingsCategory.Tags -> R.drawable.channels_tag
    SettingsCategory.About -> R.drawable.channels_info
}

private val WIDE_LIST_WIDTH = 310.dp
private val CATEGORY_GROUPS = listOf(
    listOf(SettingsCategory.Servers),
    listOf(SettingsCategory.Playback, SettingsCategory.Audio, SettingsCategory.Recordings, SettingsCategory.Tags),
    listOf(SettingsCategory.About),
)
