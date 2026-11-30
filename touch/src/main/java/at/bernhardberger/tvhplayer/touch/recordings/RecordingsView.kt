package at.bernhardberger.tvhplayer.touch.recordings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
    val labels = RecordingsView.entries.map { switcherLabel(it, state) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = start, end = keyline)) {
        val sizing = if (layout.compact) compactSwitcherSizing(labels, constraints.maxWidth) else null
        SwitcherButtons(view, labels, sizing, onSelect)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwitcherButtons(
    view: RecordingsView,
    labels: List<String>,
    sizing: SwitcherSizing?,
    onSelect: (RecordingsView) -> Unit,
) {
    // Keep every button reachable even if the labels alone exceed the viewport at extreme text scales.
    val scroll = if (sizing?.scroll == true) Modifier.horizontalScroll(rememberScrollState()) else Modifier
    Row(
        modifier = Modifier.fillMaxWidth().then(scroll).height(IntrinsicSize.Min).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        RecordingsView.entries.forEachIndexed { index, item ->
            SwitcherButton(item, view == item, labels[index], sizing?.widths?.get(index), sizing?.padding, onSelect)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SwitcherButton(
    item: RecordingsView,
    checked: Boolean,
    label: String,
    width: Dp?,
    padding: PaddingValues?,
    onSelect: (RecordingsView) -> Unit,
) {
    ToggleButton(
        checked = checked,
        onCheckedChange = { if (it) onSelect(item) },
        modifier = Modifier
            .then(if (width == null) Modifier else Modifier.width(width))
            .fillMaxHeight()
            .semantics {
                role = Role.RadioButton
                selected = checked
            },
        shapes = when (item) {
            RecordingsView.Library -> ButtonGroupDefaults.connectedLeadingButtonShapes()
            RecordingsView.Scheduled -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            RecordingsView.Rules -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        },
        contentPadding = padding ?: ToggleButtonDefaults.contentPaddingFor(ToggleButtonDefaults.MinHeight),
    ) { Text(label, softWrap = false, maxLines = 1) }
}

private data class SwitcherSizing(val widths: List<Dp>, val padding: PaddingValues, val scroll: Boolean)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun compactSwitcherSizing(labels: List<String>, width: Int): SwitcherSizing {
    val measurer = rememberTextMeasurer()
    val style = ButtonDefaults.textStyleFor(ToggleButtonDefaults.MinHeight)
    val density = LocalDensity.current
    val normal = ToggleButtonDefaults.contentPaddingFor(ToggleButtonDefaults.MinHeight)
    val small = ButtonDefaults.ExtraSmallContentPadding
    return remember(labels, width, measurer, style, density, normal, small) {
        with(density) {
            val labelWidths = labels.map { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
            val available = width - ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx() * (labels.size - 1)
            val extra = available - labelWidths.sum()
            val maxSide = (extra / (2 * labels.size)).coerceAtLeast(0)
            val normalSide = normal.calculateStartPadding(LayoutDirection.Ltr).roundToPx()
            val smallSide = small.calculateStartPadding(LayoutDirection.Ltr).roundToPx()
            val side = if (normalSide <= maxSide) normalSide else minOf(smallSide, maxSide)
            val padding = PaddingValues(
                start = side.toDp(),
                top = normal.calculateTopPadding(),
                end = side.toDp(),
                bottom = normal.calculateBottomPadding(),
            )
            // Give each label its width first, then divide the spare width equally.
            val spare = extra.coerceAtLeast(0)
            val widths = labelWidths.mapIndexed { index, labelWidth ->
                val remainder = if (index < spare % labels.size) 1 else 0
                (labelWidth + spare / labels.size + remainder).toDp()
            }
            SwitcherSizing(widths, padding, scroll = extra < 0)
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
