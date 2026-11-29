@file:Suppress("MatchingDeclarationName") // SheetPage only names this sheet's pages.

package at.bernhardberger.tvhplayer.touch.recordings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.ui.SideSheetStyle
import at.bernhardberger.tvhplayer.touch.ui.TouchSideSheet
import at.bernhardberger.tvhplayer.touch.ui.touchSegmentedItemColors
import androidx.compose.runtime.rememberCoroutineScope
import at.bernhardberger.tvhplayer.core.DvrArchiveView
import at.bernhardberger.tvhplayer.core.DvrArchiveSort
import at.bernhardberger.tvhplayer.core.DvrArchiveShow
import at.bernhardberger.tvhplayer.core.DvrArchiveGrouping

/** Where the view options sheet stands: its three rows, or the list one of them opened. */
internal enum class SheetPage { Main, GroupBy, Sort, Show }

/**
 * Group by, Sort and Show. A side sheet on the tablet, a bottom sheet on the phone; a row opens
 * its choices inside the sheet, and a choice applies at once and returns to the rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ViewOptionsSheet(
    page: SheetPage,
    view: DvrArchiveView,
    side: Boolean,
    onPage: (SheetPage) -> Unit,
    onView: (DvrArchiveView) -> Unit,
    onClose: () -> Unit,
) {
    val choose: (DvrArchiveView) -> Unit = {
        onView(it)
        onPage(SheetPage.Main)
    }
    val title = stringResource(
        when (page) {
            SheetPage.Main -> R.string.recordings_view_options
            SheetPage.GroupBy -> R.string.recordings_group_by
            SheetPage.Sort -> R.string.recordings_sort
            SheetPage.Show -> R.string.recordings_show
        },
    )
    val back = if (page == SheetPage.Main) null else ({ onPage(SheetPage.Main) })
    if (side) {
        TouchSideSheet(onDismissRequest = onClose, title = title, onBack = back, style = SideSheetStyle.Compact) {
            SheetTransition(page) { shown ->
                SheetBody(shown, view, onPage, choose, Modifier.padding(horizontal = 16.dp))
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = SHEET_SCRIM_ALPHA),
    ) {
        if (back != null) BackHandler(onBack = back)
        Column(Modifier.semantics { paneTitle = title }.windowInsetsPadding(WindowInsets.navigationBars)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (back != null) {
                    IconButton(onClick = back) {
                        Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
                    }
                }
                Text(
                    title,
                    Modifier.weight(1f).padding(start = if (back == null) 8.dp else 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            SheetTransition(page) { shown ->
                SheetBody(shown, view, onPage, choose, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun SheetTransition(page: SheetPage, content: @Composable (SheetPage) -> Unit) {
    val motion = MaterialTheme.motionScheme
    val effects = motion.defaultEffectsSpec<Float>()
    val slide = motion.defaultSpatialSpec<IntOffset>()
    val reduced = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    AnimatedContent(
        targetState = page,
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
        label = "Recordings view options page",
    ) { shown -> content(shown) }
}

private val SheetPage.depth: Int get() = if (this == SheetPage.Main) 0 else 1

private const val SLIDE_IN_DIVISOR = 4
private const val SLIDE_OUT_DIVISOR = 6
private const val SHEET_SCRIM_ALPHA = 0.56f

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SheetBody(
    page: SheetPage,
    view: DvrArchiveView,
    onPage: (SheetPage) -> Unit,
    choose: (DvrArchiveView) -> Unit,
    modifier: Modifier,
) {
    val colors = touchSegmentedItemColors()
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        when (page) {
            SheetPage.Main -> {
                val rows = listOf(
                    Triple(R.string.recordings_group_by, view.grouping.label, SheetPage.GroupBy),
                    Triple(R.string.recordings_sort, view.sort.label, SheetPage.Sort),
                    Triple(R.string.recordings_show, view.show.label, SheetPage.Show),
                )
                rows.forEachIndexed { index, (label, value, target) ->
                    Segment(index, rows.size) {
                        ListItem(
                            onClick = { onPage(target) },
                            supportingContent = { Text(stringResource(value)) },
                            trailingContent = { Icon(painterResource(R.drawable.connect_next_outline), null) },
                            shapes = ListItemDefaults.segmentedShapes(index, rows.size),
                            colors = colors,
                        ) { Text(stringResource(label)) }
                    }
                }
            }
            SheetPage.GroupBy -> Choices(DvrArchiveGrouping.entries, view.grouping, { it.label }, { it.detail }) {
                choose(view.copy(grouping = it))
            }
            SheetPage.Sort -> Choices(DvrArchiveSort.entries, view.sort, { it.label }, { null }) {
                choose(view.copy(sort = it))
            }
            SheetPage.Show -> Choices(DvrArchiveShow.entries, view.show, { it.label }, { it.detail }) {
                choose(view.copy(show = it))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> Choices(options: List<T>, current: T, label: (T) -> Int, detail: (T) -> Int?, onChoose: (T) -> Unit) {
    val colors = touchSegmentedItemColors()
    options.forEachIndexed { index, option ->
        Segment(index, options.size) {
            ListItem(
                selected = option == current,
                onClick = { onChoose(option) },
                leadingContent = { RadioButton(selected = option == current, onClick = null) },
                supportingContent = detail(option)?.let { { Text(stringResource(it)) } },
                shapes = ListItemDefaults.segmentedShapes(index, options.size),
                colors = colors,
            ) { Text(stringResource(label(option))) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Segment(index: Int, count: Int, content: @Composable () -> Unit) {
    Box(Modifier.padding(bottom = if (index < count - 1) ListItemDefaults.SegmentedGap else 0.dp)) { content() }
}

