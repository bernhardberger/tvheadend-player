@file:Suppress("MagicNumber", "TooManyFunctions")

package at.bernhardberger.tvhplayer.touch.player

import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.ui.ProgramRecordControl

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.guide.ChannelDay
import at.bernhardberger.tvhplayer.touch.guide.DayBar
import at.bernhardberger.tvhplayer.touch.guide.DayLoading
import at.bernhardberger.tvhplayer.touch.guide.GuideActions
import at.bernhardberger.tvhplayer.touch.guide.GuideAvailability
import at.bernhardberger.tvhplayer.touch.guide.GuideFirstLoad
import at.bernhardberger.tvhplayer.touch.guide.GuideLayout
import at.bernhardberger.tvhplayer.touch.guide.GuideOfflineBanner
import at.bernhardberger.tvhplayer.touch.guide.GuideProgram
import at.bernhardberger.tvhplayer.touch.guide.NoSchedule
import at.bernhardberger.tvhplayer.touch.guide.OnNowBadge
import at.bernhardberger.tvhplayer.touch.guide.ProgramDetails
import at.bernhardberger.tvhplayer.touch.guide.ProgramDetailsColumn
import at.bernhardberger.tvhplayer.touch.guide.ScheduledIcon
import at.bernhardberger.tvhplayer.touch.ui.ListFailure
import at.bernhardberger.tvhplayer.touch.ui.ListMessage
import at.bernhardberger.tvhplayer.touch.ui.MessageKind
import at.bernhardberger.tvhplayer.touch.ui.PartsLine
import at.bernhardberger.tvhplayer.touch.ui.channelLogoSlot
import at.bernhardberger.tvhplayer.ui.TvRecordingColor

/** The Info sheet's pages, hoisted in the player. */
internal class InfoPage(val stack: InfoStack, val onStack: (InfoStack) -> Unit) {
    /** Details of [id] over the current page, reported so the caller can load them. */
    fun openDetails(id: String, onPanel: (PlayerPanel?) -> Unit, onChoice: (PlayerChoice) -> Unit) {
        onStack(stack.push(id).copy(followWatching = false))
        onPanel(PlayerPanel.InfoDetails)
        onChoice(PlayerChoice.Details(id))
    }

    /** One page back: the previous Details, or the root page after the first. */
    fun back(onPanel: (PlayerPanel?) -> Unit) {
        val previous = stack.back()
        onStack(previous)
        if (previous.details.isEmpty()) onPanel(if (previous.fromSchedule) PlayerPanel.Schedule else PlayerPanel.Info)
    }
}

/** Inline channel schedule & drill-in details rendered beneath the upright live player. */
@Composable
internal fun InlineChannelInfo(
    state: LivePlayerState,
    info: InfoPage,
    onChoice: (PlayerChoice) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detailId = info.stack.shown
    val inDetails = detailId != null
    BackHandler(enabled = inDetails) { info.back {} }
    Column(modifier.fillMaxWidth().testTag("player-inline-info")) {
        if (inDetails) {
            InlineDetailsHeader(state, detailId) { info.back {} }
            key(state.channel.id) {
                InfoBody(PlayerPanel.InfoDetails, state.schedule, info, {}, onChoice, detailId, onRetry)
            }
        } else {
            key(state.channel.id) {
                InlineScheduleBody(state.schedule, info, onChoice, onRetry)
            }
        }
    }
}

@Composable
private fun InlineDetailsHeader(state: LivePlayerState, detailId: String, onBack: () -> Unit) {
    val shown = state.schedule?.details?.invoke(detailId)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
        }
        if (shown != null && shown.channel != state.channel.name) {
            infoLogoSlot(shown.channelLogo, shown.logoTint, shown.channelLogoModel)?.let { logo ->
                Column(Modifier.padding(end = 10.dp)) { logo() }
            }
        }
        Text(
            shown?.channel ?: state.channel.name,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ColumnScope.InlineScheduleBody(
    schedule: ChannelSchedule?,
    info: InfoPage,
    onChoice: (PlayerChoice) -> Unit,
    onRetry: () -> Unit,
) {
    if (schedule == null) {
        GuideFirstLoad(GuideLayout.Phone)
        return
    }
    when (val availability = schedule.availability) {
        GuideAvailability.Loading -> GuideFirstLoad(GuideLayout.Phone)
        GuideAvailability.SignInNeeded -> ListMessage(MessageKind.SignInNeeded, onSettings = null)
        is GuideAvailability.Failed -> ListFailure(availability.error, onRetry, onSettings = null)
        GuideAvailability.Offline, GuideAvailability.Current -> {
            if (availability == GuideAvailability.Offline) GuideOfflineBanner(GuideLayout.Phone, onSettings = null)
            InlineDayTabs(schedule.days, schedule.selectedDay) { onChoice(PlayerChoice.Day(it)) }
            InlineScheduleRows(schedule) { info.openDetails(it, {}, onChoice) }
        }
    }
}

@Composable
private fun InlineDayTabs(days: List<String>, selectedDay: Int, onDay: (Int) -> Unit) {
    if (days.isEmpty()) return
    val selected = selectedDay.coerceIn(0, days.lastIndex)
    PrimaryScrollableTabRow(
        selectedTabIndex = selected,
        edgePadding = 4.dp,
        minTabWidth = 48.dp,
        containerColor = Color.Transparent,
    ) {
        days.forEachIndexed { index, label ->
            Tab(
                selected = index == selected,
                onClick = { onDay(index) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(label, maxLines = 1) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColumnScope.InlineScheduleRows(schedule: ChannelSchedule, onDetails: (String) -> Unit) {
    when {
        schedule.dayLoading && schedule.programs.isEmpty() && schedule.availability == GuideAvailability.Current ->
            DayLoading(Modifier.weight(1f))
        schedule.programs.isEmpty() -> NoSchedule(onWatch = null)
        else -> key(schedule.dayDates.getOrNull(schedule.selectedDay) ?: schedule.selectedDay) {
            val programs = schedule.programs
            val startAt = programs.indexOfFirst { it.watching }.coerceAtLeast(0)
            val timeStyle = MaterialTheme.typography.bodyMedium
            val measure = rememberTextMeasurer()
            val timePixels = remember(programs, measure, timeStyle) {
                programs.map { it.start }.distinct().maxOfOrNull {
                    measure.measure(it, style = timeStyle, softWrap = false, maxLines = 1).size.width
                } ?: 0
            }
            val timeWidth = with(LocalDensity.current) { timePixels.toDp() }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = rememberLazyListState(startAt),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(programs, key = { _, program -> program.id }) { index, program ->
                    InlineScheduleRow(program, index, programs.size, timeWidth, onDetails)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InlineScheduleRow(
    program: GuideProgram,
    index: Int,
    count: Int,
    timeWidth: Dp,
    onDetails: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container = if (program.watching) colors.surfaceContainerHigh else colors.surfaceContainer
    ListItem(
        onClick = { onDetails(program.id) },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(containerColor = container),
        leadingContent = {
            Text(
                program.start, Modifier.width(timeWidth),
                style = MaterialTheme.typography.bodyMedium,
                color = if (program.watching) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
            )
        },
        supportingContent = {
            PartsLine(listOfNotNull(program.number, program.episodeName, program.length, program.genre))
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(program.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (program.watching) OnNowBadge()
            if (program.recording) {
                val recording = stringResource(SharedR.string.recordings_recording_now)
                Box(
                    Modifier.size(8.dp).background(TvRecordingColor, CircleShape)
                        .semantics { contentDescription = recording },
                )
            }
            if (program.scheduled) ScheduledIcon(program.ruleSchedule)
        }
    }
}

/**
 * Info: the watched channel's day as the Guide's By channel view shows it, opened on the program being
 * watched, or that program's details in the sheet (section 6). Both use the Guide's compact phone parts,
 * as the drawings do in the tablet's side sheet too. Nothing here plays, so there is no Watch.
 */
@Composable
@Suppress("LongParameterList")
internal fun ColumnScope.InfoBody(
    panel: PlayerPanel,
    schedule: ChannelSchedule?,
    info: InfoPage,
    onPanel: (PlayerPanel?) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
    detailId: String? = info.stack.shown,
    onRetry: () -> Unit,
) {
    if (schedule == null) {
        GuideFirstLoad(GuideLayout.Phone)
        return
    }
    when (val availability = schedule.availability) {
        GuideAvailability.Loading -> GuideFirstLoad(GuideLayout.Phone)
        GuideAvailability.SignInNeeded -> ListMessage(MessageKind.SignInNeeded, onSettings = null)
        is GuideAvailability.Failed -> ListFailure(availability.error, onRetry, onSettings = null)
        GuideAvailability.Offline, GuideAvailability.Current -> {
            if (availability == GuideAvailability.Offline) GuideOfflineBanner(GuideLayout.Phone, onSettings = null)
            InfoSchedule(panel, schedule, info, detailId, onPanel, onChoice)
        }
    }
}

@Composable
private fun ColumnScope.InfoSchedule(
    panel: PlayerPanel,
    schedule: ChannelSchedule,
    info: InfoPage,
    detailId: String?,
    onPanel: (PlayerPanel?) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
) {
    val actions = GuideActions(
        onWatch = null,
        onRecord = { onChoice(PlayerChoice.Record(it, ProgramRecordControl.Record)) },
        onRecordOptions = null,
        onDay = { onChoice(PlayerChoice.Day(it)) },
        onJump = {},
        onTag = {},
        onShowInGuide = null,
        onAiring = { info.openDetails(it, onPanel, onChoice) },
        onCancel = { onChoice(PlayerChoice.Record(it, ProgramRecordControl.Cancel)) },
        onStop = { onChoice(PlayerChoice.Record(it, ProgramRecordControl.Stop)) },
    )
    when (panel) {
        PlayerPanel.Schedule -> InfoDay(schedule, info, actions) { info.openDetails(it, onPanel, onChoice) }
        PlayerPanel.Info -> InfoCurrentProgram(schedule, actions)
        PlayerPanel.InfoDetails -> InfoProgramDetails(detailId?.let(schedule.details), actions)
        else -> Unit
    }
}

@Composable
private fun ColumnScope.InfoCurrentProgram(schedule: ChannelSchedule, actions: GuideActions) {
    val current = schedule.watchingId?.let(schedule.details)
    when {
        current != null -> InfoProgramDetails(current, actions)
        schedule.dayLoading && schedule.availability == GuideAvailability.Current -> DayLoading(Modifier.weight(1f))
        else -> NoSchedule(onWatch = null)
    }
}

@Composable
private fun ColumnScope.InfoProgramDetails(details: ProgramDetails?, actions: GuideActions) {
    if (details == null) {
        NoSchedule(onWatch = null)
        return
    }
    // Each page starts at its top: an airing's Details is a new page, not the last one scrolled.
    key(details.id) {
        ProgramDetailsColumn(
            details, actions,
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            inPlayer = true,
        )
    }
}

@Composable
private fun ColumnScope.InfoDay(
    schedule: ChannelSchedule,
    info: InfoPage,
    actions: GuideActions,
    onDetails: (String) -> Unit,
) {
    DayBar(schedule.days, schedule.selectedDay, schedule.date) { actions.onDay(it) }
    when {
        schedule.dayLoading && schedule.programs.isEmpty() && schedule.availability == GuideAvailability.Current ->
            DayLoading(Modifier.weight(1f))
        schedule.programs.isEmpty() -> NoSchedule(onWatch = null)
        else -> key(schedule.dayDates.getOrNull(schedule.selectedDay) ?: schedule.selectedDay) {
            val open = if (info.stack.followWatching) schedule.watchingId else info.stack.open
            ChannelDay(
                schedule.programs, open, { info.onStack(InfoStack(it)) }, GuideLayout.Phone, actions, onDetails,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                listState = rememberLazyListState(itemIndex(schedule.programs, open)),
                watch = false,
            )
        }
    }
}

/** The sheet head's channel logo, sized as the Guide's channel head draws it. */
internal fun infoLogoSlot(logo: Painter?, tint: Color?, model: Any?): (@Composable () -> Unit)? =
    channelLogoSlot(
        logo, tint, Modifier.size(64.dp, 36.dp).testTag("player-info-logo"), RoundedCornerShape(8.dp), model,
    )

/** [ChannelDay]'s list index of the program [id]: each program is one item, a date heading one more. */
private fun itemIndex(programs: List<GuideProgram>, id: String?): Int {
    val at = programs.indexOfFirst { it.id == id }
    if (at < 0) return 0
    return programs.take(at).sumOf { if (it.section != null) 2 else 1 } + if (programs[at].section != null) 1 else 0
}
