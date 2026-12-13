package com.rk.sshmanager

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.normal.Preference
import com.rk.components.compose.preferences.switch.PreferenceSwitch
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

    PreferenceGroup {
        Preference(
            text = { Text("Manage servers") },
            secondaryText = { Text(if (count == 0) "No servers saved yet." else "$count saved server${if (count == 1) "" else "s"}.") },
            onClick = { context.startScreen(ServersScreen(context)) },
        )
        Preference(
            text = { Text("Add server") },
            onClick = { context.startScreen(ServerEditorScreen(context, serverId = null)) },
        )
        PreferenceSwitch(
            checked = showInToolbar,
            onCheckedChange = {
                showInToolbar = it
                ToolbarPref.set(context, it)
                onToolbarChange(it)
            },
            label = "Show button in toolbar",
            description = "The servers are also available from the command palette: SSH Servers, Add SSH server, Connect to SSH server.",
        )
    }
}
