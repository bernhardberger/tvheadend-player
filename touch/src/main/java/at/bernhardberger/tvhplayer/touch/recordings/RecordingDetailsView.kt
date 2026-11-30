// The pane and the two pages share their private parts; sizes are the drawings' (round 37).
@file:Suppress("MagicNumber", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.recordings

import at.bernhardberger.tvhplayer.touch.ui.PlayingBars

import at.bernhardberger.tvhplayer.touch.ui.ChannelLogoTile
import at.bernhardberger.tvhplayer.touch.ui.rememberStandalonePicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.DetailsBackButton
import at.bernhardberger.tvhplayer.touch.ui.DetailsEpisode
import at.bernhardberger.tvhplayer.touch.ui.DetailsFacts
import at.bernhardberger.tvhplayer.touch.ui.DetailsPictureScrim
import at.bernhardberger.tvhplayer.touch.ui.DetailsSynopsis
import at.bernhardberger.tvhplayer.touch.ui.RecordingRemoveControl
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.touch.ui.watchedProgressColor
import at.bernhardberger.tvhplayer.ui.TvRecordingColor
import at.bernhardberger.tvhplayer.ui.common.formatSpokenDuration
import at.bernhardberger.tvhplayer.presentation.R as SharedR

/** The picked recording beside the tablet's list. */
@Composable
internal fun RecordingPane(item: RecordingItem, clock: RecordingClock, actions: RecordingsActions) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (maxWidth >= WIDE_PANE_WIDTH) 2 else 1
        val pictureBesideHeading = item.schedule == null || maxWidth >= MinScheduleHeadingAlongsideArt
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            if (pictureBesideHeading) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    PaneHeading(item, clock, Modifier.weight(1f))
                    PanePicture(item)
                }
            } else {
                PaneHeading(item, clock)
                PanePicture(item, Modifier.align(Alignment.End).padding(top = 16.dp))
            }
            PaneControls(item, clock, actions)
            DetailsSynopsis(item.details.synopsis, Modifier.padding(top = 20.dp))
            Facts(item.details, columns = columns, keyWidth = 132.dp)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PaneHeading(item: RecordingItem, clock: RecordingClock, modifier: Modifier = Modifier) {
    Column(modifier) {
        PaneChannel(item, whenText(item, clock))
        Title(item, Modifier.padding(top = 16.dp), MaterialTheme.typography.headlineSmall)
        DetailsEpisode(item.episode)
        Facts(item)
    }
}

@Composable
private fun PaneChannel(item: RecordingItem, whenLine: String) {
    BoxWithConstraints {
        val tileWidth = 64.dp
        val gap = if (item.hasLogo) 12.dp else 0.dp
        val style = MaterialTheme.typography.bodyMedium
        val whenFitsBesideLogo = if (item.schedule != null && item.hasLogo) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val available = maxWidth - tileWidth - gap
            // The stock text cannot move from alongside the logo to below it as one line.
            remember(whenLine, style, available, measurer, density) {
                val line = measurer.measure(whenLine, style, maxLines = 1)
                with(density) { line.size.width.toDp() <= available }
            }
        } else true
        val dateAndTime: @Composable () -> Unit = {
            Text(
                whenLine, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (item.schedule != null) 1 else Int.MAX_VALUE,
                overflow = if (item.schedule != null) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelTile(item, Modifier.size(tileWidth, 36.dp))
                Column(Modifier.padding(start = gap)) {
                    item.channel?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                    if (whenFitsBesideLogo) dateAndTime()
                }
            }
            if (!whenFitsBesideLogo) dateAndTime()
        }
    }
}

@Composable
private fun PanePicture(item: RecordingItem, modifier: Modifier = Modifier) {
    rememberStandalonePicture(item.picture, item.pictureModel)?.let {
        Picture(it, modifier.width(240.dp).clip(RoundedCornerShape(16.dp)))
    }
}

@Composable
private fun PaneControls(item: RecordingItem, clock: RecordingClock, actions: RecordingsActions) {
    if (item.schedule != null) {
        ScheduledControls(item.schedule, actions)
    } else {
        Progress(item.state, clock, Modifier.padding(top = 16.dp))
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayButtons(item, actions)
            Spacer(Modifier.weight(1f))
            ItemIcons(item, actions)
        }
    }
}

/** The picked recording as a page of its own on the upright tablet and the phone. */
@Composable
internal fun RecordingPage(
    item: RecordingItem,
    clock: RecordingClock,
    layout: RecordingsLayout,
    actions: RecordingsActions,
    onBack: () -> Unit,
) {
    when {
        layout.compact -> PhonePage(item, clock, actions, onBack)
        item.schedule != null -> UprightScheduledPage(item, clock, actions, onBack)
        else -> UprightPage(item, clock, actions, onBack)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UprightScheduledPage(
    item: RecordingItem,
    clock: RecordingClock,
    actions: RecordingsActions,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { DetailsBackButton(stringResource(R.string.recordings_back), onBack) },
            title = { Text(stringResource(SharedR.string.recording_state_scheduled)) },
        )
        Box(Modifier.weight(1f).windowInsetsPadding(WindowInsets.navigationBars)) {
            RecordingPane(item, clock, actions)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UprightPage(item: RecordingItem, clock: RecordingClock, actions: RecordingsActions, onBack: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val picture = rememberStandalonePicture(item.picture, item.pictureModel)
        val pictureHeight = maxWidth / PICTURE_RATIO
        Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (picture != null) {
                Box(Modifier.fillMaxWidth().height(pictureHeight)) {
                    Picture(picture, Modifier.fillMaxSize())
                    DetailsPictureScrim(Modifier.fillMaxSize())
                }
            }
            // As drawn, the text starts over the lower quarter of the picture; without one, under the bar.
            val top = if (picture != null) pictureHeight * TITLE_OVER_PICTURE else BAR_HEIGHT + 32.dp
            Column(Modifier.padding(top = top).padding(horizontal = 24.dp)) {
                Column(Modifier.widthIn(max = TEXT_WIDTH)) {
                    Title(item, Modifier, MaterialTheme.typography.displaySmall)
                    DetailsEpisode(item.episode)
                    Facts(item)
                    Progress(item.state, clock, Modifier.padding(top = 16.dp))
                    Row(Modifier.padding(top = 16.dp)) { PlayButtons(item, actions) }
                    DetailsSynopsis(item.details.synopsis, Modifier.padding(top = 20.dp))
                }
                Facts(item.details, columns = 2, keyWidth = 132.dp)
                Spacer(Modifier.height(24.dp))
            }
        }
        TopAppBar(
            navigationIcon = { DetailsBackButton(stringResource(R.string.recordings_back), onBack) },
            title = {
                PageChannel(
                    item, clock, Modifier.size(64.dp, 36.dp), MaterialTheme.typography.titleLarge, withDate = true,
                )
            },
            actions = { ItemIcons(item, actions) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhonePage(item: RecordingItem, clock: RecordingClock, actions: RecordingsActions, onBack: () -> Unit) {
    RecordingsDetailPage(
        onBack,
        title = {
            PageChannel(
                item, clock, Modifier.size(56.dp, 32.dp), MaterialTheme.typography.titleMedium, withDate = false,
            )
        },
        actions = { if (item.schedule == null) ItemIcons(item, actions) },
    ) {
        val picture = rememberStandalonePicture(item.picture, item.pictureModel)
        picture?.let { Picture(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))) }
        RecordingDetailsBody(
            item, whenText(item, clock),
            whenModifier = Modifier.padding(top = if (picture != null) 16.dp else 8.dp),
            beforeSynopsis = {
                if (item.schedule != null) {
                    ScheduledControls(item.schedule, actions)
                } else {
                    Progress(item.state, clock, Modifier.padding(top = 16.dp))
                    Row(Modifier.padding(top = 16.dp)) { PlayButtons(item, actions, compact = true) }
                }
            },
        )
    }
}

@Composable
internal fun RecordingsDetailPage(
    onBack: () -> Unit,
    title: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { DetailsBackButton(stringResource(R.string.recordings_back), onBack) },
            title = title,
            actions = actions,
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp),
            content = content,
        )
    }
}

/** Single-column recording details; the surrounding page owns its artwork and controls. */
@Composable
internal fun RecordingDetailsBody(
    item: RecordingItem,
    whenLine: String,
    whenModifier: Modifier = Modifier,
    beforeSynopsis: (@Composable () -> Unit)? = null,
    afterSynopsis: (@Composable () -> Unit)? = null,
    programmeFacts: List<Pair<String, String>> = emptyList(),
    factsColumns: Int = 1,
    factsKeyWidth: Dp = 116.dp,
) {
    Text(
        whenLine, whenModifier,
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Title(item, Modifier.padding(top = 4.dp), MaterialTheme.typography.headlineMedium)
    DetailsEpisode(item.episode)
    Facts(item)
    beforeSynopsis?.invoke()
    DetailsSynopsis(item.details.synopsis, Modifier.padding(top = 20.dp))
    afterSynopsis?.invoke()
    Facts(item.details, columns = factsColumns, keyWidth = factsKeyWidth, programmeFacts = programmeFacts)
    Spacer(Modifier.height(24.dp))
}

/** The start in full for the pane and the page, "Wed, Nov 11 • 8:30 PM". */
@Composable
private fun whenText(item: RecordingItem, clock: RecordingClock): String =
    item.start?.let {
        val time = scheduleWindow(item, clock) ?: recordingTime(it, clock)
        joinParts(listOf(dayText(recordingDay(it, clock)), time))
    }.orEmpty()

@Composable
private fun PageChannel(
    item: RecordingItem,
    clock: RecordingClock,
    tile: Modifier,
    style: TextStyle,
    withDate: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelTile(item, tile)
        item.channel?.let {
            Text(
                it, Modifier.padding(start = if (item.hasLogo) 12.dp else 0.dp),
                style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (withDate) {
            Text(
                whenText(item, clock),
                Modifier.padding(start = if (item.hasLogo || item.channel != null) 12.dp else 0.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChannelTile(item: RecordingItem, modifier: Modifier) {
    if (!item.hasLogo) return
    ChannelLogoTile(item.channelLogo, item.logoTint, modifier, RoundedCornerShape(8.dp), item.channelLogoModel)
}

@Composable
private fun Picture(picture: Painter, modifier: Modifier) {
    Image(
        picture, null,
        modifier.aspectRatio(PICTURE_RATIO).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .testTag("recording-details-picture"),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun Title(item: RecordingItem, modifier: Modifier, style: TextStyle) {
    if (item.playing) {
        Row(
            modifier.semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(item.title, Modifier.weight(1f, fill = false), style = style)
            PlayingBars()
        }
    } else {
        Text(item.title, modifier.semantics { heading() }, style = style)
    }
}

@Composable
private fun Facts(item: RecordingItem) {
    val facts = listOfNotNull(item.length?.let { durationText(it) }, item.details.size, item.details.genre)
    Text(
        joinParts(facts), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Progress(state: RecordingProgress, clock: RecordingClock, modifier: Modifier) {
    val (progress, label) = when (state) {
        is RecordingProgress.PartlyWatched ->
            state.progress to stringResource(R.string.recordings_time_left, durationText(state.left))
        is RecordingProgress.Recording ->
            state.progress to stringResource(R.string.recordings_until, recordingTime(state.until, clock))
        else -> return
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (state is RecordingProgress.Recording) {
            RecPill()
            Spacer(Modifier.width(12.dp))
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.weight(1f).height(4.dp),
            color = if (state is RecordingProgress.Recording) TvRecordingColor else watchedProgressColor(),
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayButtons(item: RecordingItem, actions: RecordingsActions, compact: Boolean = false) {
    if (!item.playing && item.remove == RecordingRemoveControl.RemoveEntry) {
        actions.onDelete?.let { RecordingActionButton(item.remove) { it(item.id) } }
        return
    }
    val onPlay = actions.onPlay?.takeIf { item.play.isNotEmpty() } ?: return
    val height = if (compact) Modifier.heightIn(min = 48.dp) else Modifier
    val padding = if (compact) ButtonDefaults.SmallContentPadding else ButtonDefaults.ContentPadding
    val buttons: @Composable () -> Unit = {
        item.play.forEach { action ->
            when (action) {
                RecordingPlayAction.StartOver -> FilledTonalButton(
                    onClick = { onPlay(item.id, true) }, modifier = height,
                    contentPadding = padding,
                ) {
                    Text(
                        stringResource(R.string.recordings_watch_from_beginning),
                        maxLines = if (compact) Int.MAX_VALUE else 1,
                        overflow = if (compact) TextOverflow.Clip else TextOverflow.Ellipsis,
                        textAlign = if (compact) TextAlign.Center else null,
                    )
                }
                else -> PrimaryPlayButton(action, height, compact) { onPlay(item.id, false) }
            }
        }
    }
    if (compact) {
        PhonePlayButtonLayout(Modifier.fillMaxWidth(), buttons)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
    }
}

/** Unlike FlowRow's weighted fit check, require the full single-line widths, not word minima. */
@Composable
private fun PhonePlayButtonLayout(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { buttons, constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val primary = buttons.first()
        val secondary = buttons.getOrNull(1)
        val secondaryWidth = secondary?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        val remainder = width - secondaryWidth - gap
        val stack = secondary != null && primary.maxIntrinsicWidth(Constraints.Infinity) > remainder
        val main = primary.measure(Constraints.fixedWidth(if (secondary == null || stack) width else remainder))
        val other = secondary?.measure(Constraints.fixedWidth(if (stack) width else secondaryWidth))
        val height = if (stack) main.height + gap + checkNotNull(other).height
        else maxOf(main.height, other?.height ?: 0)
        layout(width, height) {
            main.placeRelative(0, 0)
            other?.placeRelative(if (stack) 0 else remainder + gap, if (stack) main.height + gap else 0)
        }
    }
}

@Composable
private fun PrimaryPlayButton(
    action: RecordingPlayAction,
    modifier: Modifier,
    compact: Boolean,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, modifier = modifier) {
        Icon(
            painterResource(R.drawable.channels_play), null,
            Modifier.size(ButtonDefaults.IconSize).testTag("recording-play-icon"),
        )
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        val label = when (action) {
            RecordingPlayAction.ContinueWatching -> SharedR.string.player_continue_watching
            is RecordingPlayAction.Resume -> R.string.recordings_resume
            else -> R.string.recordings_watch
        }
        val spoken = (action as? RecordingPlayAction.Resume)?.let {
            val duration = formatSpokenDuration(it.position.inWholeSeconds, LocalContext.current.resources)
            stringResource(SharedR.string.recording_resume_from, duration)
        }
        Text(
            stringResource(label),
            if (spoken == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = spoken },
            maxLines = if (compact) Int.MAX_VALUE else 1,
            textAlign = if (compact) TextAlign.Center else null,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemIcons(item: RecordingItem, actions: RecordingsActions) {
    val remove = item.remove
    when (remove) {
        RecordingRemoveControl.Stop -> actions.onStop?.let { RecordingActionButton(remove) { it(item.id) } }
        RecordingRemoveControl.Delete -> actions.onDelete?.let { delete ->
            val label = stringResource(remove.label)
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                tooltip = { PlainTooltip { Text(label) } },
                state = rememberTooltipState(),
            ) {
                IconButton(onClick = { delete(item.id) }) {
                    Icon(painterResource(remove.icon), label)
                }
            }
        }
        RecordingRemoveControl.RemoveEntry, null -> Unit // Remove entry goes with the labeled actions.
    }
    actions.onMore?.let { onMore ->
        IconButton(onClick = { onMore(item.id) }) {
            Icon(painterResource(R.drawable.recordings_more), stringResource(R.string.recordings_more))
        }
    }
}

@Composable
private fun RecordingActionButton(control: RecordingRemoveControl, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick) {
        Icon(painterResource(control.icon), null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(control.label))
    }
}

@Composable
private fun Facts(
    details: RecordingDetails,
    columns: Int,
    keyWidth: Dp,
    programmeFacts: List<Pair<String, String>> = emptyList(),
) = DetailsFacts(
    stringResource(R.string.recordings_details), programmeFacts + details.facts, columns, keyWidth,
)

private const val PICTURE_RATIO = 16f / 9f
private val TEXT_WIDTH = 576.dp
private val WIDE_PANE_WIDTH = 560.dp
// The 240dp artwork leaves 200dp for the heading and the space between them.
private val MinScheduleHeadingAlongsideArt = 440.dp
private const val TITLE_OVER_PICTURE = 0.75f
private val BAR_HEIGHT = 64.dp
