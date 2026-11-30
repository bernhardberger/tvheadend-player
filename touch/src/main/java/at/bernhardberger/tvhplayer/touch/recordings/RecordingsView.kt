package at.bernhardberger.tvhplayer.touch.recordings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvhplayer.core.DvrArchiveView
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.LocalBrowseMargin

enum class RecordingsView { Library, Scheduled, Rules }

data class RecordingsRequest(val view: RecordingsView, val entry: DvrEntryId? = null)

@Composable
internal fun ApplyRecordingsRequest(
    request: RecordingsRequest?,
    state: RecordingsState,
    onSelect: (RecordingsView) -> Unit,
    onPath: (List<String>) -> Unit,
    onPick: (String?) -> Unit,
    onHandled: () -> Unit,
) {
    val applied = remember(request) { mutableStateOf(false) }
    LaunchedEffect(request, state.listed) {
        if (request == null || !state.listed || applied.value) return@LaunchedEffect
        applied.value = true
        onSelect(request.view)
        request.entry?.value?.toString()?.let { id ->
            when (request.view) {
                RecordingsView.Library -> {
                    val folder = state.root.pathTo(id)
                    onPath(folder.orEmpty())
                    onPick(id.takeIf { folder != null })
                }
                RecordingsView.Scheduled -> onPick(id.takeIf { state.scheduled?.find(it) != null })
                RecordingsView.Rules -> Unit
            }
        }
        onHandled()
    }
}

@Composable
internal fun ViewOptionsSheetIfOpen(
    page: SheetPage?,
    view: DvrArchiveView,
    layout: RecordingsLayout,
    onPage: (SheetPage?) -> Unit,
    onView: (DvrArchiveView) -> Unit,
) {
    page?.let { ViewOptionsSheet(it, view, !layout.compact, onPage, onView) { onPage(null) } }
}

internal val WideRecordingsStart = 8.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RecordingsSwitcher(
    view: RecordingsView,
    layout: RecordingsLayout,
    state: RecordingsState,
    onSelect: (RecordingsView) -> Unit,
) {
    val keyline = LocalBrowseMargin.current
    val start = if (layout == RecordingsLayout.Wide) WideRecordingsStart else keyline
    // Connected shapes without the stock group's hiding of items it cannot fit at large text scales.
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = start, end = keyline).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        RecordingsView.entries.forEach { item ->
            val checked = view == item
            ToggleButton(
                checked = checked,
                onCheckedChange = { if (it) onSelect(item) },
                modifier = (if (layout.compact) Modifier.weight(1f) else Modifier).semantics {
                    role = Role.RadioButton
                    selected = checked
                },
                shapes = when (item) {
                    RecordingsView.Library -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    RecordingsView.Scheduled -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    RecordingsView.Rules -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
            ) { Text(switcherLabel(item, state)) }
        }
    }
}

@Composable
private fun switcherLabel(view: RecordingsView, state: RecordingsState): String {
    val (labelRes, count) = when (view) {
        RecordingsView.Library -> R.string.recordings_tab_library to null
        RecordingsView.Scheduled -> SharedR.string.recording_state_scheduled to state.scheduled?.recordingCount
        RecordingsView.Rules -> R.string.recordings_tab_rules to state.ruleCount
    }
    val label = stringResource(labelRes)
    return count?.let { stringResource(R.string.recordings_tab_count, label, it) } ?: label
}
