package at.bernhardberger.tvhplayer.touch.recordings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.core.AutomaticRecordingListItem
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.ScrollToStartOnReselect
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.touch.ui.touchRuleKey
import java.util.Locale

@Composable
internal fun RulesBrowse(
    rules: RecordingRules?,
    clock: RecordingClock,
    layout: RecordingsLayout,
    margin: Modifier,
    picked: AutomaticRecordingListItem?,
    actions: RecordingsActions,
    onPick: (String) -> Unit,
) {
    when {
        rules == null || rules.list.items.isEmpty() ->
            RecordingsMessage(R.drawable.dvr_schedule_rule, SharedR.string.schedule_automatic_empty)
        layout == RecordingsLayout.Wide -> RecordingsListAndPane(margin, list = {
            RulesList(rules, picked?.touchRuleKey, actions, onPick, clock.locale, Modifier.weight(1f))
        }) {
            if (picked == null) {
                RecordingsMessage(R.drawable.dvr_schedule_rule, R.string.recordings_rule_pick)
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
                    RuleDetails(picked, rules, clock, actions)
                }
            }
        }
        else -> RulesList(rules, null, actions, onPick, clock.locale, margin)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RulesList(
    rules: RecordingRules,
    selected: String?,
    actions: RecordingsActions,
    onPick: (String) -> Unit,
    locale: Locale,
    modifier: Modifier,
) {
    val state = rememberLazyListState()
    state.ScrollToStartOnReselect(Destination.Recordings)
    LazyColumn(modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 16.dp)) {
        group(rules.list.items, key = { it.touchRuleKey }) { item, index, count ->
            val context = LocalContext.current
            val name = item.displayName(context)
            ListItem(
                selected = selected == item.touchRuleKey,
                onClick = { onPick(item.touchRuleKey) },
                supportingContent = { Text(item.channelTimeLabel(context, rules.channels, locale)) },
                overlineContent = { Text(ruleUpcomingLabel(item)) },
                trailingContent = { RuleSwitch(item, name, rules.canWrite, actions) },
                shapes = ListItemDefaults.segmentedShapes(index, count),
                colors = rowColors(),
            ) { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
internal fun RulePage(
    item: AutomaticRecordingListItem,
    rules: RecordingRules,
    clock: RecordingClock,
    actions: RecordingsActions,
    onBack: () -> Unit,
) {
    RecordingsDetailPage(
        onBack, title = { Text(stringResource(R.string.recordings_tab_rules)) },
    ) { RuleDetails(item, rules, clock, actions) }
}

@Composable
private fun RuleDetails(
    item: AutomaticRecordingListItem,
    rules: RecordingRules,
    clock: RecordingClock,
    actions: RecordingsActions,
) {
    val context = LocalContext.current
    val name = item.displayName(context)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                joinParts(listOf(stringResource(item.kindLabel()), item.channelLabel(context, rules.channels))),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(SharedR.string.autorec_editor_turned_on), Modifier.weight(1f))
            RuleSwitch(item, name, rules.canWrite, actions)
        }
        Text(stringResource(R.string.recordings_rule_when, item.whenLabel(context, clock.locale)))
        Text(stringResource(SharedR.string.schedule_automatic_keep, item.keepLabel(context)))
        RuleUpcoming(item, rules, clock)
        val delete = actions.onDeleteRule
        if (rules.canWrite && delete != null) {
            FilledTonalButton(
                onClick = { delete(item) },
                enabled = item.touchRuleKey !in actions.pendingRules && !actions.scheduleActionInFlight,
            ) {
                Icon(painterResource(R.drawable.connect_delete_outline), null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.recordings_rule_delete))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RuleUpcoming(item: AutomaticRecordingListItem, rules: RecordingRules, clock: RecordingClock) {
    Text(
        stringResource(SharedR.string.timer_editor_next_recordings),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    val upcoming = item.upcomingEntries.take(RULE_UPCOMING_SHOWN).mapNotNull { rules.upcomingRows[it.id] }
    if (upcoming.isEmpty()) Text(stringResource(SharedR.string.schedule_automatic_nothing))
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        upcoming.forEachIndexed { index, row -> RuleUpcomingRow(row, clock, index, upcoming.size) }
    }
    if (item.upcoming > RULE_UPCOMING_SHOWN) {
        Text(stringResource(SharedR.string.timer_editor_more_removed, item.upcoming - RULE_UPCOMING_SHOWN))
    }
}

@Composable
private fun RuleSwitch(
    item: AutomaticRecordingListItem,
    name: String,
    canWrite: Boolean,
    actions: RecordingsActions,
) {
    val toggle = actions.onToggleRule
    val label = joinParts(listOf(stringResource(SharedR.string.autorec_editor_turned_on), name))
    Switch(
        checked = item.enabled,
        onCheckedChange = { toggle?.invoke(item, it) },
        modifier = Modifier.semantics { contentDescription = label },
        enabled = canWrite && toggle != null && item.touchRuleKey !in actions.pendingRules,
    )
}

@Composable
private fun ruleUpcomingLabel(item: AutomaticRecordingListItem): String =
    if (!item.enabled) stringResource(SharedR.string.schedule_automatic_off)
    else pluralStringResource(SharedR.plurals.schedule_automatic_upcoming, item.upcoming, item.upcoming)
