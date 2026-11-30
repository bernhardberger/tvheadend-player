@file:Suppress("MagicNumber", "LongParameterList", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.channels.ChannelRow
import at.bernhardberger.tvhplayer.touch.ui.CompactBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.WideBrowseMargin
import at.bernhardberger.tvhplayer.touch.ui.rememberStandalonePicture
import at.bernhardberger.tvhplayer.presentation.R as SharedR

internal const val DRAG_ALPHA = .38f

/** The open menu or sheet and what its lists report back; shared by the player's two faces. */
internal class PanelHost(
    val panel: PlayerPanel?,
    val onPanel: (PlayerPanel?) -> Unit,
    val onChoice: (PlayerChoice) -> Unit,
)

@Composable
internal fun LandscapePlayerContent(
    state: PlayerFaceState,
    layout: PlayerLayout,
    preview: Long?,
    onAction: (PlayerAction) -> Unit,
    panels: PanelHost,
    onPreviewChange: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier,
    notice: LandscapeNoticeAnchor,
) {
    val tablet = layout == PlayerLayout.Tablet
    val dragging = preview != null
    val footerMargin = if (tablet) 40.dp else 48.dp
    val trackBottom = if (tablet) 44.dp else 38.dp
    val programGap = if (tablet) 26.dp else 25.dp
    val footerHeight = landscapeFooterHeight(tablet, state)
    Box(modifier.fillMaxWidth().then(footerHeight)) {
        val programBottom = trackBottom + programGap
        DragFadeLayer(
            shown = !dragging,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = footerMargin)
                .padding(bottom = programBottom),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (tablet) 24.dp else 16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val programSlot = Modifier.weight(1f).noticeSlot(notice, tablet, programBottom)
                LandscapeProgram(state, layout, programSlot)
                Column(
                    Modifier.offset(y = if (tablet) 8.dp else 4.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(if (tablet) 6.dp else 2.dp),
                ) {
                    val menuOpen = panels.panel?.atButton(layout) == true
                    if (state.status == LivePlayerStatus.Playing) {
                        DragFadeLayer(shown = !menuOpen) {
                            when (state) {
                                is LivePlayerState -> LiveOffer(
                                    state.timeline, state.offered, preview?.let { (it / 1_000).toInt() },
                                    onAction, layout,
                                )
                                is RecordingPlayerState -> RecordingAdAction(state, dragging, panels.onChoice, Modifier)
                            }
                        }
                    }
                    PlayerActionRow(state, layout, dragging, panels, Modifier.offset(x = 8.dp))
                }
            }
        }
        LandscapeTimeline(state, layout, preview, onPreviewChange, onSeek, trackBottom, footerMargin)
    }
}

private fun Modifier.noticeSlot(anchor: LandscapeNoticeAnchor, tablet: Boolean, programBottom: Dp) =
    layout { measurable, constraints ->
        val program = measurable.measure(constraints)
        anchor.programWidth.intValue = program.width
        anchor.programInset.intValue = programBottom.roundToPx() +
            if (tablet) program.height + 8.dp.roundToPx() else 0
        layout(program.width, program.height) {
            if (tablet || anchor.messageHeight.intValue == 0) program.placeRelative(0, 0)
        }
    }

private fun landscapeFooterHeight(tablet: Boolean, state: PlayerFaceState): Modifier = when {
    tablet -> Modifier.height(210.dp)
    // Grow upward from the same bottom anchor rather than compressing the program slot.
    state is RecordingPlayerState -> Modifier.heightIn(min = 152.dp)
    else -> Modifier.height(152.dp)
}

@Composable
private fun BoxScope.LandscapeTimeline(
    state: PlayerFaceState,
    layout: PlayerLayout,
    preview: Long?,
    onPreviewChange: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    trackBottom: Dp,
    footerMargin: Dp,
) {
    val clockModifier = Modifier.padding(horizontal = footerMargin).padding(bottom = trackBottom - 26.dp)
    val track = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = footerMargin)
        .padding(bottom = trackBottom - 24.dp).height(48.dp)
    when (state) {
        is LivePlayerState -> {
            // Clocks follow the programme, not each position sample.
            val program by remember(state.timeline) {
                derivedStateOf { state.timeline.value?.let { it.programStart to it.duration } }
            }
            program?.let { (start, duration) ->
                ClockText(playerClock(start, 0), clockModifier.align(Alignment.BottomStart))
                Row(
                    clockModifier.align(Alignment.BottomEnd),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LandscapeBehindLive(
                        state.timeline, state.offered, preview?.let { (it / 1_000).toInt() },
                        state.status == LivePlayerStatus.Playing,
                    )
                    ClockText(playerClock(start, duration), Modifier)
                }
                FaceTimeline(state, layout, true, preview, onPreviewChange, onSeek, track)
            }
        }
        is RecordingPlayerState -> if (state.durationMs > 0) {
            RecordingClock(state, preview, clockModifier.align(Alignment.BottomStart))
            ClockText(formatPlaybackDuration(state.durationMs), clockModifier.align(Alignment.BottomEnd))
            FaceTimeline(state, layout, true, preview, onPreviewChange, onSeek, track)
        }
    }
}

@Composable
private fun LandscapeProgram(state: PlayerFaceState, layout: PlayerLayout, modifier: Modifier) {
    val channel = state.channel
    val tablet = layout == PlayerLayout.Tablet
    Row(
        modifier.testTag("player-program"),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tablet) {
            val artwork = when (state) {
                is LivePlayerState -> rememberStandalonePicture(channel.details?.artwork, channel.details?.artworkModel)
                is RecordingPlayerState -> rememberStandalonePicture(state.artwork, state.artworkModel)
            }
            artwork?.let {
                Image(
                    it, null, Modifier.size(176.dp, 99.dp)
                        .testTag("player-program-artwork")
                        .clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop,
                )
            }
        }
        Column {
            if (state is RecordingPlayerState) {
                val type = MaterialTheme.typography
                ProgramLine(recordedDate(state))
                ProgramTitle(state.title, layout)
                state.episode?.let { ProgramLine(it, style = if (tablet) type.bodyLarge else type.bodyMedium) }
            } else {
                LiveProgramLines(channel, layout)
            }
        }
    }
}

@Composable
private fun LiveProgramLines(channel: ChannelRow, layout: PlayerLayout) {
    val type = MaterialTheme.typography
    channel.details?.metadata?.let { ProgramLine(it) }
    ProgramTitle(channel.now?.title, layout)
    val tablet = layout == PlayerLayout.Tablet
    channel.details?.episode?.let { ProgramLine(it, style = if (tablet) type.bodyLarge else type.bodyMedium) }
    if (tablet) {
        // The line reads "<start> <title>"; without a known start it is left out.
        val next = channel.next
        val start = next?.start
        if (next != null && start != null) {
            ProgramLine(stringResource(R.string.player_next_program, start, next.title))
        }
    }
}

@Composable
internal fun UprightPlayerContent(
    state: PlayerFaceState,
    layout: PlayerLayout,
    dragging: Boolean,
    onAction: (PlayerAction) -> Unit,
    panels: PanelHost,
    info: InfoPage,
    onChannel: (String) -> Unit,
    onSeek: (Long) -> Unit,
    minimumPeek: Dp,
    onHandleHeight: (Int) -> Unit,
    onActionRowHeight: (Int) -> Unit,
) {
    if (state is LivePlayerState && layout == PlayerLayout.Phone) {
        PhoneChannelSheet(
            state.channels, panels.onChoice, onChannel, { onAction(PlayerAction.RetryChannels) },
            Modifier.fillMaxSize(), minimumPeek, panels.panel != null,
            onHandleHeight = onHandleHeight,
            header = { modifier ->
                UprightProgramActions(
                    state, layout, dragging, panels, modifier, info = info,
                    actionRowMeasurement = Modifier.onSizeChanged { onActionRowHeight(it.height) },
                )
            },
            schedule = { modifier ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                InlineChannelInfo(
                    state, info, panels.onPanel, panels.onChoice, { onAction(PlayerAction.RetryChannels) }, modifier,
                )
            },
        )
        return
    }
    if (state is RecordingPlayerState && layout == PlayerLayout.Phone && state.hasMarkers) {
        PhoneRecordingMarkersSheet(
            state, recordingMarkerTap(state, onSeek, panels.onChoice),
            Modifier.fillMaxSize(), minimumPeek, panels.panel != null,
            onHandleHeight = onHandleHeight,
            header = { modifier ->
                UprightProgramActions(
                    state, layout, dragging, panels, modifier, info = info,
                    actionRowMeasurement = Modifier.onSizeChanged { onActionRowHeight(it.height) },
                )
            },
        )
        return
    }
    Column(Modifier.fillMaxSize()) {
        UprightProgramActions(state, layout, dragging, panels, info = info)
        when (state) {
            is LivePlayerState -> UprightLiveSplitBody(state, panels, info, onChannel, onAction, Modifier.weight(1f))
            is RecordingPlayerState -> if (state.hasMarkers) {
                InlineRecordingMarkers(state, recordingMarkerTap(state, onSeek, panels.onChoice), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun UprightLiveSplitBody(
    state: LivePlayerState,
    panels: PanelHost,
    info: InfoPage,
    onChannel: (String) -> Unit,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val retry = { onAction(PlayerAction.RetryChannels) }
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        Row(
            Modifier.weight(1f).fillMaxWidth()
                .padding(start = WideBrowseMargin - 16.dp, end = WideBrowseMargin, top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            InlineChannelInfo(
                state, info, panels.onPanel, panels.onChoice, retry,
                Modifier.weight(1.05f).fillMaxHeight().windowInsetsPadding(WindowInsets.navigationBars),
            )
            UprightChannelList(
                state.channels, panels.onChoice, onChannel, retry,
                Modifier.weight(0.95f).fillMaxHeight().padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun UprightProgramActions(
    state: PlayerFaceState,
    layout: PlayerLayout,
    dragging: Boolean,
    panels: PanelHost,
    modifier: Modifier = Modifier,
    info: InfoPage? = null,
    actionRowMeasurement: Modifier = Modifier,
) {
    val inset = if (layout == PlayerLayout.Phone) CompactBrowseMargin else WideBrowseMargin
    val inlineInfo = hasInlineInfo(state, layout)
    val teaser = inlineHeaderProgram(state, inlineInfo)
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = inset)
                .padding(top = if (inlineInfo) 12.dp else 16.dp)
                .alpha(if (dragging) DRAG_ALPHA else 1f)
                .testTag("player-program"),
        ) {
            UprightProgramMeta(state, layout, inlineInfo, teaser, info, panels)
        }
        PlayerActionRow(
            state, layout, dragging, panels,
            Modifier.padding(horizontal = inset - 8.dp)
                .padding(top = if (inlineInfo) 6.dp else 14.dp, bottom = if (inlineInfo) 6.dp else 12.dp)
                .then(actionRowMeasurement),
        )
    }
}

private fun inlineHeaderProgram(state: PlayerFaceState, inlineInfo: Boolean) =
    if (inlineInfo) (state as? LivePlayerState)?.schedule?.programs?.firstOrNull { it.watching } else null

@Composable
private fun UprightProgramMeta(
    state: PlayerFaceState,
    layout: PlayerLayout,
    inlineInfo: Boolean,
    teaser: at.bernhardberger.tvhplayer.touch.guide.GuideProgram?,
    info: InfoPage?,
    panels: PanelHost,
) {
    val channel = state.channel
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        val logo = playerChannelLogo(channel, Modifier.size(64.dp, 36.dp))
        logo?.invoke()
        Text(
            channel.name, Modifier.weight(1f).padding(start = if (logo != null) 12.dp else 0.dp, end = 12.dp),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val time = if (state is RecordingPlayerState) {
            recordedDate(state)
        } else channel.now?.timeRange
        time?.let { ProgramLine(it, MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Spacer(Modifier.height(if (inlineInfo) 6.dp else 10.dp))
    val title = if (state is RecordingPlayerState) state.title else channel.now?.title
    val episode = if (state is RecordingPlayerState) state.episode else channel.details?.episode
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        ProgramTitle(title, layout, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        if (teaser != null && info != null) {
            InlineProgramDetailsButton { info.openFreshDetails(teaser.id, panels.onPanel, panels.onChoice) }
        }
    }
    episode?.let { ProgramLine(it, MaterialTheme.colorScheme.onSurfaceVariant) }
    teaser?.synopsis?.let {
        Text(
            it, Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InlineProgramDetailsButton(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = Modifier.heightIn(min = 32.dp),
    ) {
        Text(stringResource(R.string.channels_details), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun PlayerActionRow(
    state: PlayerFaceState,
    layout: PlayerLayout,
    dragging: Boolean,
    panels: PanelHost,
    modifier: Modifier,
) {
    val upright = layout.upright
    val label = upright && (layout != PlayerLayout.Phone || LocalDensity.current.fontScale <= 1.1f)
    val ink = if (upright) MaterialTheme.colorScheme.onSurface else Color.White
    val listening = state.status == LivePlayerStatus.Playing || state.status == LivePlayerStatus.Tuning
    val colors = ButtonDefaults.textButtonColors(
        contentColor = ink, disabledContentColor = if (dragging) ink else ink.copy(alpha = .36f),
    )
    Row(
        modifier.then(if (upright) Modifier.fillMaxWidth() else Modifier)
            .alpha(if (dragging) DRAG_ALPHA else 1f).testTag("player-actions"),
        horizontalArrangement = Arrangement.spacedBy(if (upright) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val menu = MenuButtonStyle(state, layout, label, colors, panels)
        (state as? LivePlayerState)?.liveRecord?.takeIf { PlayerControl.Record in state.offered }?.let { record ->
            RecordAction(
                record, label, !dragging, colors, layout.actionIconSize,
                stopHasLabel = layout == PlayerLayout.Tablet,
            ) {
                panels.onChoice(PlayerChoice.LiveRecord(record))
            }
        }
        MenuButton(menu, R.drawable.player_audio, R.string.player_audio, !dragging && listening, PlayerPanel.Audio)
        MenuButton(
            menu, R.drawable.player_subtitles, R.string.player_subtitles, !dragging && listening,
            PlayerPanel.Subtitles,
        )
        PlayerTrailingActions(state, layout, dragging, colors, panels, menu)
    }
}

@Composable
private fun RowScope.PlayerTrailingActions(
    state: PlayerFaceState,
    layout: PlayerLayout,
    dragging: Boolean,
    colors: ButtonColors,
    panels: PanelHost,
    menu: MenuButtonStyle,
) {
    val upright = layout.upright
    val inlineInfo = hasInlineInfo(state, layout)
    if (upright && !inlineInfo) Spacer(Modifier.weight(1f))
    if (!inlineInfo) {
        MenuButton(menu, R.drawable.channels_info, R.string.player_info, !dragging, PlayerPanel.Info)
        if (state is LivePlayerState) {
            MenuButton(
                menu, R.drawable.calendar_month_outline, SharedR.string.channel_schedule,
                !dragging, PlayerPanel.Schedule,
            )
        }
    }
    if (!upright) {
        Spacer(Modifier.width(4.dp))
        BrowseButton(state, dragging, colors, panels)
    }
}

@Composable
private fun BrowseButton(state: PlayerFaceState, dragging: Boolean, colors: ButtonColors, panels: PanelHost) {
    when (state) {
        is LivePlayerState -> if (PlayerControl.Channels in state.offered) {
            ActionButton(R.drawable.player_channels, R.string.player_channels, true, !dragging, colors, false, {
                panels.onPanel(PlayerPanel.Channels)
            })
        }
        is RecordingPlayerState -> if (state.hasMarkers) {
            ActionButton(R.drawable.player_markers, R.string.player_markers, true, !dragging, colors, false, {
                panels.onPanel(PlayerPanel.Markers)
            })
        }
    }
}

internal val PlayerPanel.control: PlayerControl?
    get() = when (this) {
        PlayerPanel.Audio -> PlayerControl.Audio
        PlayerPanel.Subtitles -> PlayerControl.Subtitles
        PlayerPanel.Channels -> PlayerControl.Channels
        PlayerPanel.Info, PlayerPanel.Schedule -> PlayerControl.Info
        PlayerPanel.Markers -> PlayerControl.Markers
        else -> null
    }

private val PlayerLayout.actionIconSize: Dp
    get() = if (this == PlayerLayout.Tablet) 24.dp else 20.dp

private class MenuButtonStyle(
    val state: PlayerFaceState,
    val layout: PlayerLayout,
    val label: Boolean,
    val colors: ButtonColors,
    val panels: PanelHost,
)

/** Audio, Subtitles or Info: a menu at the button or a sheet, the button showing it open. */
@Composable
private fun MenuButton(
    style: MenuButtonStyle,
    @DrawableRes icon: Int,
    @StringRes name: Int,
    enabled: Boolean,
    target: PlayerPanel,
) {
    if (target.control !in style.state.offered) return
    val panels = style.panels
    val open = panels.panel?.button == target
    val toggle = { panels.onPanel(if (open) null else target) }
    val menu: @Composable () -> Unit = {
        if (target.atButton(style.layout)) {
            val close = { panels.onPanel(null) }
            PlayerMenu(open, panelEntries(target, style.state, panels.onChoice, close), close)
        }
    }
    if (style.label) {
        ActionButton(icon, name, true, enabled, style.colors, open, toggle, menu)
    } else {
        Box {
            val colors = style.colors
            IconToggleButton(
                checked = open, onCheckedChange = { toggle() }, enabled = enabled,
                colors = IconButtonDefaults.iconToggleButtonColors(
                    contentColor = colors.contentColor, disabledContentColor = colors.disabledContentColor,
                    checkedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    checkedContentColor = colors.contentColor,
                ),
            ) {
                Icon(painterResource(icon), stringResource(name), Modifier.size(style.layout.actionIconSize))
            }
            menu()
        }
    }
}

/** [open] marks the button whose menu is showing; [menu] is that menu, anchored to the button. */
@Composable
internal fun ActionButton(
    @DrawableRes icon: Int,
    @StringRes name: Int,
    label: Boolean,
    enabled: Boolean,
    colors: ButtonColors,
    open: Boolean,
    onClick: () -> Unit,
    menu: @Composable () -> Unit = {},
) {
    val description = stringResource(name)
    val openColor = MaterialTheme.colorScheme.surfaceContainerHighest
    Box {
        TextButton(
            onClick = onClick, enabled = enabled,
            colors = if (open) colors.copy(containerColor = openColor) else colors,
            modifier = if (label) Modifier else Modifier.semantics { contentDescription = description },
            contentPadding = PaddingValues(horizontal = if (label) 8.dp else 2.dp),
        ) {
            Icon(painterResource(icon), null, Modifier.size(20.dp))
            if (label) {
                Spacer(Modifier.width(6.dp))
                Text(description, maxLines = 1, style = MaterialTheme.typography.labelLarge)
            }
        }
        menu()
    }
}

@Composable
private fun ProgramTitle(
    title: String?,
    layout: PlayerLayout,
    color: Color = Color.White,
    modifier: Modifier = Modifier,
) {
    title?.let {
        val type = MaterialTheme.typography
        Text(
            it, modifier, color = color,
            style = if (layout == PlayerLayout.Tablet) type.displaySmall else type.headlineSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ClockText(value: String, modifier: Modifier) {
    Text(
        value, modifier, color = Color.White.copy(alpha = .8f), style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
    )
}

@Composable
private fun ProgramLine(
    value: String,
    color: Color = Color.White.copy(alpha = .84f),
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    Text(
        value, color = color, style = style,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}
