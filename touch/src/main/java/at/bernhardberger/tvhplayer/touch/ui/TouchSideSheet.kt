package at.bernhardberger.tvhplayer.touch.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import at.bernhardberger.tvhplayer.touch.R
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class SideSheetValue { Hidden, Expanded }

internal enum class SideSheetStyle { Modal, Docked, Compact }

/**
 * Side sheet in three M3 variants: detached [SideSheetStyle.Modal] (standard large-screen sheet
 * over dimmed browse grids), right-docked [SideSheetStyle.Docked] (scrollable player lists over
 * video), and height-wrapped [SideSheetStyle.Compact] (short player pickers on tablet).
 */
@Composable
internal fun TouchSideSheet(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onClosing: () -> Unit = {},
    scrim: Boolean = true,
    style: SideSheetStyle = if (scrim) SideSheetStyle.Modal else SideSheetStyle.Docked,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    if (scrim) {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            val window = (LocalView.current.parent as DialogWindowProvider).window
            // Keep the animated Compose scrim, not a second dim layer from the window.
            SideEffect { window.setDimAmount(0f) }
            SideSheetContent(
                onDismissRequest, title, modifier, onBack, onClosing, true, style, leading, actions, content,
            )
        }
    } else {
        SideSheetContent(
            onDismissRequest, title, modifier, onBack, onClosing, false, style, leading, actions, content,
        )
    }
}

@Composable
private fun SideSheetContent(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier,
    onBack: (() -> Unit)?,
    onClosing: () -> Unit,
    scrim: Boolean,
    style: SideSheetStyle,
    leading: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val state = remember { AnchoredDraggableState(SideSheetValue.Hidden) }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismissRequest)
    val latestOnClosing by rememberUpdatedState(onClosing)
    val focus = remember { FocusRequester() }
    var closing by remember { mutableStateOf(false) }
    var hideLaunched by remember { mutableStateOf(false) }
    var backProgress by remember { mutableFloatStateOf(0f) }
    val hide: () -> Unit = {
        if (!closing) {
            closing = true
            hideLaunched = true
            latestOnClosing()
            scope.launch {
                try {
                    state.animateTo(SideSheetValue.Hidden, motion.fastSpatialSpec())
                } finally {
                    if (scope.isActive) dismiss()
                }
            }
        }
    }
    val closeLabel = stringResource(R.string.side_sheet_close)
    SheetBack(onBack, { backProgress = it }, hide)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val chrome = sideSheetChrome(style, maxWidth, maxHeight)
        val hiddenOffset = with(density) { chrome.travel.toPx() }
        SheetEffects(
            state, hiddenOffset, motion.defaultSpatialSpec(), focus,
            isClosing = { closing },
            isHideLaunched = { hideLaunched },
            onSwipeDismiss = {
                if (!closing) {
                    closing = true
                    latestOnClosing()
                }
                dismiss()
            },
        )
        val shown = { (1f - state.offset / hiddenOffset).takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0f }
        if (scrim || !closing) Scrim(scrim, !closing, shown, closeLabel, hide)
        SheetSurface(
            chrome, state, hiddenOffset, { backProgress }, rtl, motion.fastSpatialSpec(),
            hideLaunched, scrim, focus, title, onBack, leading, closeLabel, hide, actions, content,
        )
    }
}

@Composable
private fun BoxScope.SheetSurface(
    chrome: SideSheetChrome,
    state: AnchoredDraggableState<SideSheetValue>,
    hiddenOffset: Float,
    backProgress: () -> Float,
    rtl: Boolean,
    flingSpec: FiniteAnimationSpec<Float>,
    hideLaunched: Boolean,
    scrim: Boolean,
    focus: FocusRequester,
    title: String,
    onBack: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    closeLabel: String,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fling = AnchoredDraggableDefaults.flingBehavior(state, animationSpec = flingSpec)
    Surface(
        Modifier.align(Alignment.TopEnd)
            .then(chrome.container)
            .sheetMotion(state, hiddenOffset, backProgress, rtl, fling, enabled = !hideLaunched)
            .sheetSemantics(title, closeLabel, onClose)
            .then(if (scrim) Modifier else Modifier.focusRequester(focus))
            .focusGroup(),
        shape = chrome.shape,
        color = chrome.color,
        border = chrome.border,
        shadowElevation = chrome.elevation,
    ) {
        Column(chrome.body) {
            SheetHead(
                title, onBack, leading, closeLabel, onClose, actions,
                if (scrim) Modifier.focusRequester(focus) else Modifier,
            )
            content()
        }
    }
}

@Composable
private fun SheetEffects(
    state: AnchoredDraggableState<SideSheetValue>,
    hiddenOffset: Float,
    openSpec: FiniteAnimationSpec<Float>,
    focus: FocusRequester,
    isClosing: () -> Boolean,
    isHideLaunched: () -> Boolean,
    onSwipeDismiss: () -> Unit,
) {
    LaunchedEffect(hiddenOffset) {
        state.updateAnchors(
            DraggableAnchors {
                SideSheetValue.Hidden at hiddenOffset
                SideSheetValue.Expanded at 0f
            },
        )
    }
    LaunchedEffect(state) {
        snapshotFlow { state.anchors.size }.first { it > 0 }
        if (isClosing()) return@LaunchedEffect
        try {
            state.animateTo(SideSheetValue.Expanded, openSpec)
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
        }
        if (isHideLaunched()) return@LaunchedEffect
        if (!isClosing()) runCatching { focus.requestFocus() }
        snapshotFlow { state.settledValue }.first { it == SideSheetValue.Expanded }
        snapshotFlow { state.settledValue }.first { it == SideSheetValue.Hidden }
        if (!isHideLaunched()) onSwipeDismiss()
    }
}

private class SideSheetChrome(
    val travel: Dp,
    val container: Modifier,
    val body: Modifier,
    val shape: Shape,
    val color: Color,
    val border: BorderStroke?,
    val elevation: Dp,
)

@Composable
private fun sideSheetChrome(style: SideSheetStyle, maxWidth: Dp, maxHeight: Dp): SideSheetChrome {
    val colors = MaterialTheme.colorScheme
    val detached = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(Margin)
    val dockedInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
    )
    return when (style) {
        SideSheetStyle.Docked -> {
            val width = min(if (maxHeight < CompactThreshold) CompactMaxWidth else MaxWidth, maxWidth - Margin)
            SideSheetChrome(
                travel = width,
                container = Modifier.width(width).fillMaxHeight(),
                body = Modifier.fillMaxSize().windowInsetsPadding(dockedInsets),
                shape = RoundedCornerShape(topStart = SheetRadius, bottomStart = SheetRadius),
                color = colors.surface,
                border = null,
                elevation = SheetElevation,
            )
        }
        SideSheetStyle.Compact -> {
            val width = min(CompactMaxWidth, maxWidth - Margin * 2)
            SideSheetChrome(
                travel = width + Margin,
                container = detached.width(width).heightIn(max = (maxHeight - Margin * 2).coerceAtLeast(0.dp)),
                body = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(SheetRadius),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = BORDER_ALPHA)),
                elevation = SheetElevation,
            )
        }
        SideSheetStyle.Modal -> {
            val width = min(MaxWidth, maxWidth - Margin * 2)
            SideSheetChrome(
                travel = width + Margin,
                container = detached.width(width).fillMaxHeight(),
                body = Modifier.fillMaxSize(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainerLow,
                border = null,
                elevation = 0.dp,
            )
        }
    }
}

/** System Back steps back inside the sheet when it can, else closes it with the predictive gesture. */
@Composable
private fun SheetBack(onBack: (() -> Unit)?, onProgress: (Float) -> Unit, onClose: () -> Unit) {
    PredictiveBackHandler(enabled = onBack == null) { events ->
        try {
            events.collect { onProgress(it.progress) }
            onClose()
        } catch (cancelled: CancellationException) {
            onProgress(0f)
            throw cancelled
        }
    }
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
}

@Composable
private fun Scrim(
    dim: Boolean,
    interactive: Boolean,
    shown: () -> Float,
    closeLabel: String,
    onClose: () -> Unit,
) {
    val color = if (dim) MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA) else Color.Transparent
    val close = if (interactive) {
        Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose,
            )
            .semantics { onClick(closeLabel) { onClose(); true } }
    } else {
        Modifier
    }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = shown() }
            .background(color)
            .then(if (dim) Modifier.focusProperties { canFocus = false } else Modifier)
            .then(close),
    )
}

/** Where the drag and the slide put the sheet, and ModalBottomSheet's predictive-back shrink. */
private fun Modifier.sheetMotion(
    state: AnchoredDraggableState<SideSheetValue>,
    hiddenOffset: Float,
    backProgress: () -> Float,
    rtl: Boolean,
    fling: TargetedFlingBehavior,
    enabled: Boolean,
) = offset { IntOffset(state.offset.takeIf { !it.isNaN() }?.roundToInt() ?: hiddenOffset.roundToInt(), 0) }
    .predictiveBackShrink(backProgress, rtl)
    .anchoredDraggable(
        state = state, orientation = Orientation.Horizontal, enabled = enabled,
        reverseDirection = rtl, flingBehavior = fling,
    )

private fun Modifier.sheetSemantics(title: String, closeLabel: String, onClose: () -> Unit) = semantics {
    paneTitle = title
    isTraversalGroup = true
    customActions = listOf(CustomAccessibilityAction(closeLabel) { onClose(); true })
}

/** ModalBottomSheet's predictive-back shrink, toward the edge the sheet came from. */
private fun Modifier.predictiveBackShrink(progress: () -> Float, rtl: Boolean) = graphicsLayer {
    val value = progress()
    if (value > 0f && size.width > 0f) {
        scaleX = 1f - BackScaleX.toPx() * value / size.width
        scaleY = 1f - BackScaleY.toPx() * value / size.height
        transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 0.5f)
    }
}

@Composable
private fun SheetHead(
    title: String,
    onBack: (() -> Unit)?,
    leading: (@Composable () -> Unit)?,
    closeLabel: String,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    closeModifier: Modifier,
) {
    // Spec: 24dp start padding, 16dp beside a leading icon, 12dp between the top elements.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.connect_back_outline), stringResource(R.string.side_sheet_back))
            }
        }
        leading?.let {
            Box(Modifier.padding(start = if (onBack == null) 0.dp else 4.dp, end = 12.dp)) { it() }
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = if (onBack == null || leading != null) 0.dp else 4.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        actions()
        IconButton(onClick = onClose, modifier = closeModifier) {
            Icon(painterResource(R.drawable.connect_close_outline), closeLabel)
        }
    }
}

private val MaxWidth = 400.dp
private val CompactMaxWidth = 360.dp
private val CompactThreshold = 600.dp
private val Margin = 16.dp
private val SheetRadius = 24.dp
private val SheetElevation = 8.dp
private val BackScaleX = 48.dp
private val BackScaleY = 24.dp
private const val SCRIM_ALPHA = 0.32f
private const val BORDER_ALPHA = 0.55f
