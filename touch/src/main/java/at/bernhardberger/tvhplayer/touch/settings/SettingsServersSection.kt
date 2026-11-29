package at.bernhardberger.tvhplayer.touch.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.connect.ActiveConnectionUiState
import at.bernhardberger.tvhplayer.touch.connect.ConnectionDetails
import at.bernhardberger.tvhplayer.touch.connect.ConnectionStatus
import at.bernhardberger.tvhplayer.touch.connect.RemoveConnectionDialog
import at.bernhardberger.tvhplayer.touch.connect.StatusLine
import at.bernhardberger.tvhplayer.touch.ui.touchSegmentedItemColors

@Composable
internal fun SettingsServersSection(
    servers: SettingsServersState,
    actions: SettingsActions,
) {
    val active = servers.active
    var confirmRemove by rememberSaveable(active?.copy(status = ConnectionStatus.Connected)) {
        mutableStateOf(false)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (active != null) {
            SettingsSectionLabel(stringResource(SharedR.string.server_in_use))
            HeroServerCard(
                active = active,
                onEdit = { actions.onEditServer(active) },
                onReconnect = actions.onReconnectServer,
                onRemove = { confirmRemove = true },
            )
        }
        val additionalServers = servers.saved.filter { !it.active }
        if (additionalServers.isNotEmpty() || servers.saved.size > 1) {
            SettingsSectionLabel(stringResource(R.string.settings_servers_saved))
            SavedServersList(servers.saved, servers.removing, actions.onSwitchServer)
        }
        actions.onAddServer?.let { addServer ->
            Button(
                onClick = addServer,
                enabled = !servers.removing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.settings_servers_add))
            }
        }
    }
    if (active != null && confirmRemove) {
        RemoveConnectionDialog(
            name = active.name,
            onCancel = { confirmRemove = false },
            onRemove = {
                confirmRemove = false
                actions.onRemoveServer(active)
            },
        )
    }
}

@Composable
private fun HeroServerCard(
    active: ActiveConnectionUiState,
    onEdit: () -> Unit,
    onReconnect: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                painterResource(R.drawable.connect_server_outline),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(active.name, style = MaterialTheme.typography.titleMedium)
                ConnectionDetails(
                    active.address,
                    stringResource(R.string.connect_port_detail, active.port),
                    active.username.ifBlank { stringResource(SharedR.string.server_no_sign_in) },
                )
                StatusLine(active.status)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(onClick = onEdit) {
                Icon(painterResource(R.drawable.connect_edit_outline), null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(SharedR.string.setup_connection), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (active.status.kind != ConnectionStatus.Kind.Connected) {
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onReconnect) {
                    Icon(painterResource(R.drawable.connect_refresh_outline), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.settings_servers_reconnect), maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRemove) {
                Icon(
                    painterResource(R.drawable.connect_delete_outline),
                    stringResource(SharedR.string.server_remove),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SavedServersList(
    servers: List<SettingsSavedServer>,
    removing: Boolean,
    onSwitch: (at.bernhardberger.tvheadend.sdk.core.ServerProfileId) -> Unit,
) {
    val colors = touchSegmentedItemColors()
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        servers.forEachIndexed { index, server ->
            SegmentedListItem(
                selected = server.active,
                onClick = { if (!server.active) onSwitch(server.id) },
                enabled = !removing,
                shapes = ListItemDefaults.segmentedShapes(index, servers.size),
                colors = colors,
                leadingContent = { RadioButton(selected = server.active, onClick = null) },
                supportingContent = { Text(server.address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = if (server.active) {
                    {
                        Text(
                            stringResource(R.string.settings_servers_active),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                } else null,
            ) {
                Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun SettingsSectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
