@file:Suppress("LongParameterList", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemShapes
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.channels.ChannelsLayout
import at.bernhardberger.tvhplayer.touch.channels.ChannelsState
import at.bernhardberger.tvhplayer.touch.channels.TagFilter
import at.bernhardberger.tvhplayer.touch.ui.SideSheetStyle
import at.bernhardberger.tvhplayer.touch.ui.TouchSideSheet
import at.bernhardberger.tvhplayer.touch.ui.labelRes
import at.bernhardberger.tvhplayer.touch.ui.summaryRes
import at.bernhardberger.tvhplayer.presentation.R as SharedR

/** Menus open at their button on tablet; phone landscape and upright phone use sheets where dropdowns won't fit. */
internal fun PlayerPanel.atButton(layout: PlayerLayout) =
    menu && (layout == PlayerLayout.Tablet || layout == PlayerLayout.Upright)

private val PlayerPanel.title: Int
    get() = when (this) {
        PlayerPanel.Audio -> R.string.player_audio
        PlayerPanel.Subtitles -> R.string.player_subtitles
        PlayerPanel.Channels -> R.string.player_channels
        PlayerPanel.Info, PlayerPanel.InfoDetails -> R.string.player_info
        PlayerPanel.Schedule -> SharedR.string.channel_schedule
        PlayerPanel.Options -> R.string.player_settings
        PlayerPanel.DisplayMode -> R.string.player_display_mode
        PlayerPanel.Scaling -> R.string.player_video_scaling
        PlayerPanel.Profile -> R.string.player_stream_profile
        PlayerPanel.Stats -> R.string.player_stats
        PlayerPanel.Markers -> R.string.player_markers
        PlayerPanel.AdBreaks -> SharedR.string.ad_breaks_setting
    }

/** The space between a menu and its button. */
private val MenuGap = 8.dp

// BottomSheetDefaults.DragHandle: a 4 dp handle with 22 dp above and below it.
private val DragHandleHeight = 48.dp

/** An Audio or Subtitles menu, opening above the button it belongs to. */
@Composable
internal fun PlayerMenu(expanded: Boolean, entries: List<PanelEntry>, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
            MenuAnchorPosition.Above, DpOffset(0.dp, -MenuGap),
        ),
    ) {
        DropdownMenuGroup(
            MenuDefaults.groupShape(0, 1),
            containerColor = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            entries.forEachIndexed { index, entry ->
                val shapes = MenuDefaults.itemShape(index, entries.size)
                val detail: (@Composable () -> Unit)? = entry.detail?.let { { Text(it) } }
                val selected = entry.selected
                if (selected == null) {
                    DropdownMenuItem(
                        onClick = entry.onClick, text = { Text(entry.label) }, shape = shapes.shape,
                        supportingText = detail,
                    )
                } else {
                    SelectableMenuItem(entry, selected, shapes, detail, colors)
                }
            }
        }
    }
}

@Composable
private fun SelectableMenuItem(
    entry: PanelEntry,
    selected: Boolean,
    shapes: MenuItemShapes,
    detail: (@Composable () -> Unit)?,
    colors: ColorScheme,
) {
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = entry.onClick,
        text = { Text(entry.label) },
        shapes = shapes,
        selectedLeadingIcon = { Icon(painterResource(R.drawable.channels_check), null) },
        supportingText = detail,
        // Stock tertiaryContainer is orange, reserved here for where the viewer is.
        colors = MenuDefaults.selectableItemColors(
            selectedContainerColor = colors.secondaryContainer,
            selectedTextColor = colors.onSecondaryContainer,
            selectedLeadingIconColor = colors.onSecondaryContainer,
            selectedTrailingContentColor = colors.onSecondaryContainer,
        ),
    )
}

/**
 * The sheets over the player: Channels and Playback options as side sheets that leave the picture
 * clear, and on the upright phone every list, Playback options included, as a bottom sheet.
 */
@Composable
internal fun PlayerSheets(
    panel: PlayerPanel?,
    state: PlayerFaceState,
    layout: PlayerLayout,
    onPanel: (PlayerPanel?) -> Unit,
    onAction: (PlayerAction) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    info: InfoPage,
    phoneSheetHeight: Dp,
    onSeek: (Long) -> Unit,
    sheetSession: Int = 0,
    onClosing: () -> Unit = {},
    onDismissSession: (Int) -> Unit = { onPanel(null) },
) {
    if (panel == null || panel.atButton(layout)) return
    val close = { onDismissSession(sheetSession) }
    val inlineInfo = hasInlineInfo(state, layout)
    val (title, leading) = sheetHead(panel, state, info)
    val back = sheetBack(panel, info, onPanel, inlineInfo)
    val done: () -> Unit = if (panel.optionsPage) ({ onPanel(PlayerPanel.Options) }) else close
    val pageKey = pageKeyFor(panel, info)
    val scheduleAction: (@Composable () -> Unit)? =
        if (panel == PlayerPanel.Info && state is LivePlayerState && !inlineInfo) {
            {
                IconButton(onClick = { onPanel(PlayerPanel.Schedule) }) {
                    Icon(
                        painterResource(R.drawable.calendar_month_outline),
                        stringResource(SharedR.string.channel_schedule),
                    )
                }
            }
        } else null
    val body: @Composable ColumnScope.(SheetPageKey) -> Unit = { shown ->
        SheetBody(shown.panel, state, onPanel, onAction, onChoice, onChannel, info, done, onSeek, shown.detailId)
    }
    when {
        layout == PlayerLayout.Phone && panel.isDialogPanel -> PlayerFullScreenInfo(
            title = title, back = back, leading = leading, onDismiss = close,
        ) {
            SheetTransition(pageKey, Modifier.weight(1f).fillMaxWidth(), fullHeight = true, body)
        }
        layout == PlayerLayout.Phone -> PlayerBottomSheet(title, back, leading, close, phoneSheetHeight) {
            SheetTransition(pageKey, Modifier.weight(1f, fill = false).fillMaxWidth(), fullHeight = false, body)
        }
        panel.isDialogPanel -> PlayerInfoDialog(
            title = title, layout = layout, back = back, leading = leading, trailing = scheduleAction,
            onDismiss = close,
        ) {
            SheetTransition(pageKey, Modifier.weight(1f).fillMaxWidth(), fullHeight = true, body)
        }
        else -> PlayerDockedSheet(
            sheetSession, panel, state, layout, title, back, leading, close, onClosing, onChoice, pageKey, body,
        )
    }
}

private val PlayerPanel.isDialogPanel: Boolean
    get() = this == PlayerPanel.Info || this == PlayerPanel.InfoDetails

private fun sheetBack(
    panel: PlayerPanel,
    info: InfoPage,
    onPanel: (PlayerPanel?) -> Unit,
    inlineInfo: Boolean,
): (() -> Unit)? = when {
    panel == PlayerPanel.InfoDetails && inlineInfo ->
        if (info.stack.details.size > 1) ({ info.back(onPanel) }) else null
    panel == PlayerPanel.InfoDetails -> ({ info.back(onPanel) })
    else -> panel.parent?.let { p -> { onPanel(p) } }
}

@Composable
private fun PlayerDockedSheet(
    sheetSession: Int,
    panel: PlayerPanel,
    state: PlayerFaceState,
    layout: PlayerLayout,
    title: String,
    back: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    close: () -> Unit,
    onClosing: () -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    pageKey: SheetPageKey,
    body: @Composable ColumnScope.(SheetPageKey) -> Unit,
) {
    val compact = panel.optionsPage && layout != PlayerLayout.PhoneLandscape
    val style = if (compact) SideSheetStyle.Compact else SideSheetStyle.Docked
    val fullHeight = layout != PlayerLayout.Phone && !compact
    key(sheetSession) {
        TouchSideSheet(
            onDismissRequest = close, title = title, onBack = back, onClosing = onClosing, scrim = false,
            style = style, leading = leading,
            actions = {
                if (panel == PlayerPanel.Channels && state is LivePlayerState) {
                    ChannelSheetTagFilter(state.channels, onChoice)
                }
            },
        ) {
            val slot = if (fullHeight) Modifier.weight(1f).fillMaxWidth() else Modifier.fillMaxWidth()
            SheetTransition(pageKey, slot, fullHeight = fullHeight, body)
        }
    }
}

@Composable
private fun PlayerFullScreenInfo(
    title: String,
    back: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BackHandler { (back ?: onDismiss)() }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("player-info-dialog")
            .semantics {
                paneTitle = title
                isTraversalGroup = true
            },
        color = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = back ?: onDismiss) {
                    Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
                }
                leading?.let { Box(Modifier.padding(start = 4.dp, end = 12.dp)) { it() } }
                Text(
                    title,
                    Modifier.weight(1f).padding(start = if (leading != null) 0.dp else 4.dp)
                        .semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = INFO_DIALOG_BORDER_ALPHA))
            content()
        }
    }
}

@Composable
private fun PlayerInfoDialog(
    title: String,
    layout: PlayerLayout,
    back: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val closeLabel = stringResource(R.string.side_sheet_close)
    val colors = MaterialTheme.colorScheme
    val heightFraction = if (layout == PlayerLayout.PhoneLandscape) 1f else TABLET_INFO_HEIGHT_FRACTION
    BackHandler { (back ?: onDismiss)() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = INFO_DIALOG_SCRIM_ALPHA))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .semantics { onClick(closeLabel) { onDismiss(); true } },
        )
        Surface(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = InfoDialogMaxWidth)
                .heightIn(max = InfoDialogMaxHeight)
                .fillMaxWidth()
                .fillMaxHeight(heightFraction)
                .testTag("player-info-dialog")
                .semantics {
                    paneTitle = title
                    isTraversalGroup = true
                },
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainerHigh,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = INFO_DIALOG_BORDER_ALPHA)),
            shadowElevation = InfoDialogElevation,
        ) {
            Column(Modifier.fillMaxSize()) {
                PlayerInfoDialogHead(title, back, leading, trailing, closeLabel, onDismiss)
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = INFO_DIALOG_BORDER_ALPHA))
                content()
            }
        }
    }
}

@Composable
private fun PlayerInfoDialogHead(
    title: String,
    back: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    trailing: (@Composable () -> Unit)?,
    closeLabel: String,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .padding(start = if (back == null) 24.dp else 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back != null) {
            IconButton(onClick = back) {
                Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
            }
        }
        leading?.let {
            Box(Modifier.padding(start = if (back == null) 0.dp else 4.dp, end = 12.dp)) { it() }
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = if (back == null || leading != null) 0.dp else 4.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.invoke()
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.connect_close_outline), closeLabel)
        }
    }
}

private data class SheetPageKey(val panel: PlayerPanel, val depth: Int, val detailId: String?)

private fun pageKeyFor(panel: PlayerPanel, info: InfoPage): SheetPageKey {
    val depth = when {
        panel == PlayerPanel.InfoDetails -> info.stack.details.size
        panel.optionsPage && panel != PlayerPanel.Options -> 1
        else -> 0
    }
    return SheetPageKey(panel, depth, info.stack.shown.takeIf { panel == PlayerPanel.InfoDetails })
}

@Composable
private fun ChannelSheetTagFilter(channels: ChannelsState, onChoice: (PlayerChoice) -> Unit) {
    val list = channels.displayedList ?: return
    if (list.tags.isNotEmpty()) {
        TagFilter(list, { onChoice(PlayerChoice.ChannelTag(it)) })
    }
}

@Composable
private fun SheetTransition(
    pageKey: SheetPageKey,
    modifier: Modifier,
    fullHeight: Boolean,
    content: @Composable ColumnScope.(SheetPageKey) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val effects = motion.defaultEffectsSpec<Float>()
    val slide = motion.defaultSpatialSpec<IntOffset>()
    val reduced = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    AnimatedContent(
        targetState = pageKey,
        modifier = modifier,
        transitionSpec = {
            if (reduced) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else when {
                targetState.depth > initialState.depth ->
                    (slideInHorizontally(slide) { it / SLIDE_IN_DIVISOR } + fadeIn(effects)) togetherWith
                        (slideOutHorizontally(slide) { -it / SLIDE_OUT_DIVISOR } + fadeOut(effects))
                targetState.depth < initialState.depth ->
                    (slideInHorizontally(slide) { -it / SLIDE_IN_DIVISOR } + fadeIn(effects)) togetherWith
                        (slideOutHorizontally(slide) { it / SLIDE_OUT_DIVISOR } + fadeOut(effects))
                else -> fadeIn(effects) togetherWith fadeOut(effects)
            }.using(SizeTransform(clip = false))
        },
        label = "Player sheet page",
    ) { shown ->
        Column(if (fullHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            content(shown)
        }
    }
}

/**
 * Info's title and leading logo follow the watched channel's day or the channel of the Details shown.
 * An airing may be on another channel.
 */
@Composable
private fun sheetHead(
    panel: PlayerPanel,
    state: PlayerFaceState,
    info: InfoPage,
): Pair<String, (@Composable () -> Unit)?> {
    val shown = info.stack.shown?.takeIf { panel == PlayerPanel.InfoDetails }?.let { id ->
        when (state) {
            is LivePlayerState -> state.schedule?.details?.invoke(id)
            is RecordingPlayerState -> state.info?.airingDetails?.get(id)
        }
    }
    return when {
        shown != null -> shown.channel to infoLogoSlot(shown.channelLogo, shown.logoTint, shown.channelLogoModel)
        panel.button == PlayerPanel.Info || panel == PlayerPanel.Schedule ->
            state.channel.run { name to infoLogoSlot(logo, logoTint, logoModel) }
        else -> stringResource(panel.title) to null
    }
}

// The page a sheet's Back returns to: the Playback options rows (Info's pages keep their own stack).
private val PlayerPanel.parent: PlayerPanel?
    get() = if (optionsPage && this != PlayerPanel.Options) PlayerPanel.Options else null

@Composable
private fun ColumnScope.SheetBody(
    panel: PlayerPanel,
    state: PlayerFaceState,
    onPanel: (PlayerPanel?) -> Unit,
    onAction: (PlayerAction) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    onChannel: (String) -> Unit,
    info: InfoPage,
    done: () -> Unit,
    onSeek: (Long) -> Unit,
    detailId: String? = info.stack.shown,
) {
    when (panel) {
        PlayerPanel.Channels -> if (state is LivePlayerState) Box(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            PlayerChannelsContent(
                state.channels, ChannelsLayout.Phone, onChannel, { onChoice(PlayerChoice.ChannelTag(it)) },
                { onAction(PlayerAction.RetryChannels) },
            )
        }
        PlayerPanel.Options -> OptionRows(state, onPanel)
        PlayerPanel.Scaling -> ScalingSheetBody(state.options, onChoice)
        PlayerPanel.Info, PlayerPanel.InfoDetails, PlayerPanel.Schedule -> when (state) {
            is LivePlayerState -> key(state.channel.id) {
                InfoBody(panel, state.schedule, info, onPanel, onChoice, detailId) {
                    onAction(PlayerAction.RetryChannels)
                }
            }
            is RecordingPlayerState -> state.info?.let { RecordingInfo(it, panel, info, onPanel, onChoice) }
        }
        PlayerPanel.Markers -> if (state is RecordingPlayerState) {
            RecordingMarkerRows(state, recordingMarkerTap(state, onSeek, onChoice), Modifier.weight(1f))
        }
        else -> EntryRows(panelEntries(panel, state, onChoice, done))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerBottomSheet(
    title: String,
    back: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    onClose: () -> Unit,
    maxHeight: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = SHEET_SCRIM_ALPHA),
        // The content pads for the navigation bar itself, inside its height limit.
        contentWindowInsets = { WindowInsets(0) },
    ) {
        if (back != null) BackHandler(onBack = back)
        // The limit sits on the content: on the sheet's own modifier it also bounds the sheet's anchors.
        Column(
            Modifier.heightIn(max = maxHeight - DragHandleHeight).semantics { paneTitle = title }
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (back != null) {
                    IconButton(onClick = back) {
                        Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
                    }
                }
                leading?.let {
                    Box(Modifier.padding(start = if (back == null) 8.dp else 4.dp, end = 12.dp)) { it() }
                }
                val start = when {
                    leading != null -> 0.dp
                    back == null -> 8.dp
                    else -> 4.dp
                }
                Text(
                    title,
                    Modifier.weight(1f).padding(start = start).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OptionRows(state: PlayerFaceState, onPanel: (PlayerPanel?) -> Unit) {
    val options = state.options
    val profile = options.profilePick?.let { options.profiles.getOrNull(it) }
    val scalingSummary = options.scalingPick?.let { stringResource(it.labelRes) }
        ?: stringResource(R.string.player_option_default, stringResource(options.scalingDefault.labelRes))
    val rows = listOfNotNull(
        Triple(R.string.player_display_mode, stringResource(options.displayMode.label), PlayerPanel.DisplayMode),
        Triple(R.string.player_video_scaling, scalingSummary, PlayerPanel.Scaling),
        if (state is RecordingPlayerState) {
            if (state.hasAdBreakOptions) {
                val selected = state.adBreakPick?.let { stringResource(it.label) } ?: adBreakDefault(state)
                Triple(SharedR.string.ad_breaks_setting, selected, PlayerPanel.AdBreaks)
            } else null
        } else options.profiles.takeIf { it.isNotEmpty() }?.let {
            Triple(
                R.string.player_stream_profile,
                profile?.let { profileName(it) }
                    ?: stringResource(R.string.player_option_default, defaultProfileName(options)),
                PlayerPanel.Profile,
            )
        },
        options.stats?.let { Triple(R.string.player_stats, stringResource(it.label), PlayerPanel.Stats) },
    )
    val colors = playerSegmentedItemColors()
    Rows {
        rows.forEachIndexed { index, (label, value, target) ->
            Segment(index, rows.size) {
                ListItem(
                    onClick = { onPanel(target) },
                    supportingContent = { Text(value) },
                    trailingContent = { Icon(painterResource(R.drawable.connect_next_outline), null) },
                    shapes = ListItemDefaults.segmentedShapes(index, rows.size),
                    colors = colors,
                ) { Text(stringResource(label)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScalingSheetBody(options: PlaybackOptions, onChoice: (PlayerChoice) -> Unit) {
    val colors = playerSegmentedItemColors()
    val entries = listOf<VideoScalingPreset?>(null) + VideoScalingPreset.entries
    val compareEnabled = options.effectiveScaling != VideoScalingPreset.DEVICE
    Rows {
        entries.forEachIndexed { index, preset ->
            val selected = preset == options.scalingPick
            val label = preset?.let { stringResource(it.labelRes) } ?: stringResource(
                R.string.player_option_default,
                stringResource(options.scalingDefault.labelRes),
            )
            val detail = preset?.let { stringResource(it.summaryRes) }
            Segment(index, entries.size) {
                ListItem(
                    selected = selected,
                    onClick = { onChoice(PlayerChoice.Scaling(preset)) },
                    leadingContent = { RadioButton(selected = selected, onClick = null) },
                    supportingContent = detail?.let { { Text(it) } },
                    shapes = ListItemDefaults.segmentedShapes(index, entries.size),
                    colors = colors,
                ) { Text(label) }
            }
        }
        Spacer(Modifier.height(12.dp))
        ListItem(
            checked = options.splitCompare,
            onCheckedChange = { onChoice(PlayerChoice.SplitCompare(it)) },
            enabled = compareEnabled,
            supportingContent = {
                Text(
                    stringResource(
                        if (compareEnabled) R.string.player_scaling_compare_summary
                        else R.string.player_scaling_compare_disabled,
                    ),
                )
            },
            trailingContent = {
                Switch(
                    checked = options.splitCompare,
                    onCheckedChange = { onChoice(PlayerChoice.SplitCompare(it)) },
                    enabled = compareEnabled,
                )
            },
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            colors = colors,
        ) { Text(stringResource(R.string.player_scaling_compare)) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EntryRows(entries: List<PanelEntry>) {
    val colors = playerSegmentedItemColors()
    Rows {
        entries.forEachIndexed { index, entry ->
            val selected = entry.selected
            val shapes = ListItemDefaults.segmentedShapes(index, entries.size)
            val detail: (@Composable () -> Unit)? = entry.detail?.let { { Text(it) } }
            Segment(index, entries.size) {
                if (selected == null) {
                    ListItem(
                        onClick = entry.onClick, supportingContent = detail, shapes = shapes,
                        colors = colors,
                    ) { Text(entry.label) }
                } else {
                    ListItem(
                        selected = selected, onClick = entry.onClick,
                        leadingContent = { RadioButton(selected = selected, onClick = null) },
                        supportingContent = detail, shapes = shapes, colors = colors,
                    ) { Text(entry.label) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun playerSegmentedItemColors(
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
) = ListItemDefaults.segmentedColors(
    containerColor = container,
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

@Composable
private fun Rows(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Segment(index: Int, count: Int, content: @Composable () -> Unit) {
    Box(Modifier.padding(bottom = if (index < count - 1) ListItemDefaults.SegmentedGap else 0.dp)) { content() }
}

private const val SHEET_SCRIM_ALPHA = 0.56f
private const val INFO_DIALOG_SCRIM_ALPHA = 0.65f
private const val INFO_DIALOG_BORDER_ALPHA = 0.55f
private const val TABLET_INFO_HEIGHT_FRACTION = 0.86f
private val InfoDialogMaxWidth = 760.dp
private val InfoDialogMaxHeight = 820.dp
private val InfoDialogElevation = 12.dp
private const val SLIDE_IN_DIVISOR = 4
private const val SLIDE_OUT_DIVISOR = 8
