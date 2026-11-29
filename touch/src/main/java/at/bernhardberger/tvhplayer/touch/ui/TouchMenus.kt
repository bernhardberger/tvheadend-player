package at.bernhardberger.tvhplayer.touch.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R

private val MenuGap = 4.dp

/** Segmented card colors stepped above an opaque `surface` sheet backdrop with M3 selection tonal ink. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun touchSegmentedItemColors() = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedLeadingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedTrailingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedSupportingContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

/** Top-bar action button for connection settings across top-level destinations. */
@Composable
internal fun SettingsActionButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            painterResource(R.drawable.channels_settings),
            stringResource(R.string.channels_connection_settings),
        )
    }
}

/** Expressive anchored single-choice menu matching player track popups. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TouchOptionsMenu(
    expanded: Boolean,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
            MenuAnchorPosition.Below,
            DpOffset(0.dp, MenuGap),
        ),
    ) {
        DropdownMenuGroup(
            MenuDefaults.groupShape(0, 1),
            containerColor = colors.surfaceContainer,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            options.forEachIndexed { index, option ->
                val selected = index == selectedIndex
                SelectableDropdownMenuItem(
                    selected = selected,
                    onClick = { onSelect(index) },
                    text = { Text(option, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    shapes = MenuDefaults.itemShape(index, options.size),
                    selectedLeadingIcon = { Icon(painterResource(R.drawable.channels_check), null) },
                    colors = MenuDefaults.selectableItemColors(
                        selectedContainerColor = colors.secondaryContainer,
                        selectedTextColor = colors.onSecondaryContainer,
                        selectedLeadingIconColor = colors.onSecondaryContainer,
                        selectedTrailingContentColor = colors.onSecondaryContainer,
                    ),
                )
            }
        }
    }
}

/** Outlined/tonal Material 3 filter chip opening an Expressive single-choice menu. */
@Composable
internal fun TouchFilterChipMenu(
    @DrawableRes icon: Int,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = selectedIndex > 0,
    chevronTag: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val label = options.getOrElse(selectedIndex) { "" }
    Box(modifier) {
        FilterChip(
            selected = active,
            onClick = { open = true },
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(painterResource(icon), null, Modifier.size(FilterChipDefaults.IconSize)) },
            trailingIcon = {
                val chevron = Modifier.size(FilterChipDefaults.IconSize)
                    .then(if (chevronTag != null) Modifier.testTag(chevronTag) else Modifier)
                Icon(painterResource(R.drawable.channels_expand), null, chevron)
            },
        )
        TouchOptionsMenu(
            expanded = open,
            options = options,
            selectedIndex = selectedIndex,
            onSelect = { index ->
                open = false
                onSelect(index)
            },
            onDismiss = { open = false },
        )
    }
}
