@file:Suppress("MagicNumber")

package at.bernhardberger.tvhplayer.touch.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.channels.ChannelList
import at.bernhardberger.tvhplayer.touch.channels.ChannelPlayback
import at.bernhardberger.tvhplayer.touch.channels.ChannelProgram
import at.bernhardberger.tvhplayer.touch.channels.ChannelProgress
import at.bernhardberger.tvhplayer.touch.channels.ChannelRecording
import at.bernhardberger.tvhplayer.touch.channels.ChannelRow
import at.bernhardberger.tvhplayer.touch.channels.RecordingBadge
import at.bernhardberger.tvhplayer.touch.channels.SAVED_ROW_ALPHA
import at.bernhardberger.tvhplayer.touch.ui.ChannelLogoTile
import at.bernhardberger.tvhplayer.touch.ui.LogoShape
import at.bernhardberger.tvhplayer.touch.ui.PlayingBars
import at.bernhardberger.tvhplayer.touch.ui.playingContainerColor

/** Slim 2-line quick-zap rows with flush tile-edge progress bars for the player drawer and side sheet. */
@Composable
internal fun PlayerChannelRows(
    list: ChannelList,
    offline: Boolean,
    onChannel: (String) -> Unit,
    emptyContent: @Composable () -> Unit = {},
) {
    var savedTag by rememberSaveable { mutableStateOf(list.selectedTagId) }
    val scroll = rememberLazyListState()
    val sameTag = savedTag == list.selectedTagId
    SideEffect {
        if (!sameTag) {
            scroll.requestScrollToItem(0)
            savedTag = list.selectedTagId
        }
    }
    if (list.rows.isEmpty()) {
        emptyContent()
        return
    }
    LazyColumn(
        state = scroll,
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        itemsIndexed(list.rows, key = { _, row -> row.id }) { index, row ->
            PlayerChannelRow(
                row = row,
                showLogo = list.hasLogos,
                offline = offline,
                shapes = ListItemDefaults.segmentedShapes(index, list.rows.size),
                onChannel = onChannel,
            )
        }
    }
}

@Composable
private fun PlayerChannelRow(
    row: ChannelRow,
    showLogo: Boolean,
    offline: Boolean,
    shapes: ListItemShapes,
    onChannel: (String) -> Unit,
) {
    val recording = row.recording.takeUnless { offline }
    val playback = row.playback.takeUnless { offline }
    val playing = playback != null
    val container = if (playing) playingContainerColor() else MaterialTheme.colorScheme.surfaceContainer
    val segmented = ListItemDefaults.segmentedColors()
    val watch = stringResource(R.string.channels_watch)
    SegmentedListItem(
        onClick = { onChannel(row.id) },
        shapes = shapes,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (offline) SAVED_ROW_ALPHA else 1f)
            .semantics {
                role = Role.Button
                onClick(label = watch, action = null)
            },
        enabled = !offline,
        leadingContent = if (showLogo) ({ PlayerChannelTile(row, playback, recording) }) else null,
        verticalAlignment = Alignment.CenterVertically,
        colors = ListItemDefaults.segmentedColors(
            containerColor = container,
            disabledContainerColor = container,
            disabledContentColor = segmented.contentColor,
            disabledLeadingContentColor = segmented.leadingContentColor,
            disabledTrailingContentColor = segmented.trailingContentColor,
            disabledSupportingContentColor = segmented.supportingContentColor,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        PlayerChannelText(row, playing, recording)
    }
}

@Composable
private fun PlayerChannelTile(row: ChannelRow, playback: ChannelPlayback?, recording: ChannelRecording?) {
    Box(Modifier.size(TileWidth, TileHeight).clip(LogoShape)) {
        ChannelLogoTile(row.logo, row.logoTint, Modifier.fillMaxSize(), model = row.logoModel)
        ChannelProgress(
            row.now, playback, recording,
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(TileProgressHeight),
            tileEdge = true,
        )
    }
}

@Composable
private fun PlayerChannelText(row: ChannelRow, playing: Boolean, recording: ChannelRecording?) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(MarkGap), verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.name,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (playing) PlayingBars()
            if (recording != null) RecordingBadge(recording, compact = recording == ChannelRecording.Channel)
        }
        PlayerNowLine(row.now)
    }
}

@Composable
private fun PlayerNowLine(program: ChannelProgram?) {
    val style = MaterialTheme.typography.bodyMedium
    val colors = MaterialTheme.colorScheme
    val title = program?.title ?: stringResource(SharedR.string.no_epg)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            Modifier.weight(1f, fill = false),
            style = style,
            color = if (program == null) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        program?.timeLeft?.let {
            Text(
                stringResource(R.string.channels_row_fact, stringResource(R.string.channels_time_left, it)),
                Modifier.padding(start = FactGap),
                style = style,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private val TileWidth = 72.dp
private val TileHeight = 40.dp
private val TileProgressHeight = 3.dp
private val MarkGap = 6.dp
private val FactGap = 5.dp
