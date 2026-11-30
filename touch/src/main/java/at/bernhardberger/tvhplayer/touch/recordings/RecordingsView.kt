package at.bernhardberger.tvhplayer.touch.recordings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.LocalBrowseMargin

enum class RecordingsView { Library, Scheduled, Rules }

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
    ButtonGroup(
        modifier = Modifier.fillMaxWidth().padding(start = start, end = keyline).selectableGroup(),
        expandedRatio = 0f,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        overflowIndicator = {},
    ) {
        RecordingsView.entries.forEach { item ->
            customItem(buttonGroupContent = {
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
            }, menuContent = {})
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
