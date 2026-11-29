package at.bernhardberger.tvhplayer.touch.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.core.BrowseContextAction
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R

private val MenuGap = 4.dp
private const val EXPANDED_ROTATION = 180f

/** Keeps the watch actions in the order their shared policy supplied. */
internal fun watchWays(actions: List<BrowseContextAction>): List<BrowseContextAction> =
    actions.filter { it.watchLabel() != null }

/**
 * Renders the ordered result of [watchWays] as an inline filled M3 button when there is one path,
 * or an Expressive [SplitButtonLayout] opening an anchored [DropdownMenuPopup] for extra paths.
 */
@Composable
internal fun WatchButton(
    ways: List<BrowseContextAction>,
    subject: Any?,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    onWatch: (BrowseContextAction) -> Unit,
) {
    if (ways.isEmpty()) return
    val onlyWay = ways.singleOrNull()
    if (onlyWay != null) {
        val label = stringResource(checkNotNull(onlyWay.watchLabel()))
        Button(
            onClick = { if (active) onWatch(onlyWay) },
            modifier = modifier.semantics { contentDescription = label },
        ) {
            Icon(
                painterResource(onlyWay.watchIcon()),
                contentDescription = null,
                Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(label, maxLines = 1)
        }
    } else {
        WatchMenu(ways, subject, modifier, active, onWatch)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchMenu(
    ways: List<BrowseContextAction>,
    subject: Any?,
    modifier: Modifier,
    active: Boolean,
    onWatch: (BrowseContextAction) -> Unit,
) {
    val primary = ways.first()
    val primaryLabel = stringResource(checkNotNull(primary.watchLabel()))
    var expanded by remember(subject, active) { mutableStateOf(false) }
    var focusedInMenu by remember(subject, active) { mutableStateOf(false) }
    val toggleFocus = remember { FocusRequester() }
    val close = {
        if (focusedInMenu) toggleFocus.requestFocus()
        expanded = false
    }
    BackHandler(enabled = active && expanded, onBack = close)
    SplitButtonLayout(
        modifier = modifier,
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = {
                    if (active) {
                        expanded = false
                        onWatch(primary)
                    }
                },
                modifier = Modifier.semantics { contentDescription = primaryLabel },
            ) {
                Icon(painterResource(primary.watchIcon()), null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(primaryLabel, maxLines = 1)
            }
        },
        trailingButton = {
            WatchTrailingButton(
                expanded = expanded,
                toggleFocus = toggleFocus,
                onToggle = { if (expanded) close() else if (active) expanded = true },
            ) {
                WatchOptionsPopup(
                    expanded = expanded,
                    extras = ways.drop(1),
                    onFocusChanged = { focusedInMenu = it },
                    onSelect = { action ->
                        if (active && expanded) {
                            expanded = false
                            onWatch(action)
                        }
                    },
                    onDismiss = close,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchTrailingButton(
    expanded: Boolean,
    toggleFocus: FocusRequester,
    onToggle: () -> Unit,
    popup: @Composable () -> Unit,
) {
    val optionsName = stringResource(R.string.watch_options)
    val stateLabel = stringResource(
        if (expanded) R.string.watch_options_expanded else R.string.watch_options_collapsed,
    )
    Box {
        SplitButtonDefaults.TrailingButton(
            checked = false,
            onCheckedChange = { onToggle() },
            modifier = Modifier
                .focusRequester(toggleFocus)
                .semantics {
                    contentDescription = optionsName
                    stateDescription = stateLabel
                },
        ) {
            Icon(
                painterResource(R.drawable.channels_expand),
                contentDescription = null,
                Modifier
                    .size(SplitButtonDefaults.TrailingIconSize)
                    .rotate(if (expanded) EXPANDED_ROTATION else 0f),
            )
        }
        popup()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WatchOptionsPopup(
    expanded: Boolean,
    extras: List<BrowseContextAction>,
    onFocusChanged: (Boolean) -> Unit,
    onSelect: (BrowseContextAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gapPx = with(LocalDensity.current) { MenuGap.roundToPx() }
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = rememberTrailingMenuPositionProvider(gapPx),
    ) {
        DropdownMenuGroup(
            MenuDefaults.groupShape(0, 1),
            modifier = Modifier.onFocusChanged { onFocusChanged(it.hasFocus) },
            containerColor = colors.surfaceContainer,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            extras.forEachIndexed { index, action ->
                DropdownMenuItem(
                    onClick = { onSelect(action) },
                    text = { WatchLabel(action) },
                    leadingIcon = {
                        Icon(painterResource(action.watchIcon()), null, Modifier.size(ButtonDefaults.IconSize))
                    },
                    shape = MenuDefaults.itemShape(index, extras.size).shape,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberTrailingMenuPositionProvider(gapPx: Int): DropdownMenuPopupPositionProvider =
    remember(gapPx) {
        object : DropdownMenuPopupPositionProvider {
            override var transformOrigin: TransformOrigin = TransformOrigin(1f, 0f)

            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val ltr = layoutDirection == LayoutDirection.Ltr
                val preferredX = if (ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
                val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val x = preferredX.coerceIn(0, maxX)
                val below = anchorBounds.bottom + gapPx
                val above = anchorBounds.top - gapPx - popupContentSize.height
                val opensBelow = below + popupContentSize.height <= windowSize.height || above < 0
                val preferredY = if (opensBelow) below else above
                val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
                transformOrigin = TransformOrigin(if (ltr) 1f else 0f, if (opensBelow) 0f else 1f)
                return IntOffset(x, preferredY.coerceIn(0, maxY))
            }
        }
    }

@Composable
private fun WatchLabel(action: BrowseContextAction) {
    Text(stringResource(checkNotNull(action.watchLabel())), maxLines = 1)
}

@StringRes
private fun BrowseContextAction.watchLabel(): Int? = when (this) {
    BrowseContextAction.CONTINUE_WATCHING -> SharedR.string.player_continue_watching
    BrowseContextAction.WATCH_LIVE -> SharedR.string.context_watch_live
    BrowseContextAction.WATCH -> SharedR.string.context_watch
    BrowseContextAction.START_OVER -> SharedR.string.context_start_over
    BrowseContextAction.PLAY -> SharedR.string.play_recording
    BrowseContextAction.RESUME -> SharedR.string.context_resume
    else -> null
}

private fun BrowseContextAction.watchIcon(): Int = when (this) {
    BrowseContextAction.WATCH_LIVE -> R.drawable.watch_live
    BrowseContextAction.START_OVER -> R.drawable.watch_replay
    else -> R.drawable.channels_play
}
