package com.rk.sshmanager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rk.extension.ExtensionContext

internal object ToolbarPref {
    private const val KEY = "show_in_toolbar"

    fun isEnabled(context: ExtensionContext): Boolean = context.settings.getBoolean(KEY, true)

    fun set(context: ExtensionContext, enabled: Boolean) = context.settings.putBoolean(KEY, enabled)
}

@Composable
internal fun SshSettings(context: ExtensionContext, onToolbarChange: (Boolean) -> Unit) {
    var showInToolbar by remember { mutableStateOf(ToolbarPref.isEnabled(context)) }
    val count = ServerStore.servers.size

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = if (count == 0) "No servers saved yet." else "$count saved server${if (count == 1) "" else "s"}.",
            style = MaterialTheme.typography.bodyLarge,
        )

        Button(onClick = { context.startScreen(ServersScreen(context)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Manage servers")
        }
        OutlinedButton(
            onClick = { context.startScreen(ServerEditorScreen(context, serverId = null)) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Add server")
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Show button in toolbar", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "The servers are also available from the command palette: SSH Servers, Add SSH server, Connect to SSH server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = showInToolbar,
                onCheckedChange = {
                    showInToolbar = it
                    ToolbarPref.set(context, it)
                    onToolbarChange(it)
                },
            )
        }
    }
}
