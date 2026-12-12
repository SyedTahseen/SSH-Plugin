package com.rk.sshmanager

import androidx.compose.runtime.Composable
import com.rk.commands.CommandProvider
import com.rk.commands.ToolbarConfiguration
import com.rk.extension.ExtensionAPI
import com.rk.extension.ExtensionContext

class SshManagerPlugin(context: ExtensionContext) : ExtensionAPI(context) {
    private val serversCommand = SshServersCommand(context)
    private val addCommand = AddSshServerCommand(context)
    private val connectCommand = ConnectSshServerCommand(context)

    override fun onLoad() {
        ServerStore.init(context)

        CommandProvider.registerCommand(serversCommand)
        CommandProvider.registerCommand(addCommand)
        CommandProvider.registerCommand(connectCommand)

        setToolbarButton(ToolbarPref.isEnabled(context))
    }

    override fun onDispose() {
        setToolbarButton(false)
        CommandProvider.unregisterCommand(connectCommand)
        CommandProvider.unregisterCommand(addCommand)
        CommandProvider.unregisterCommand(serversCommand)
        ServerStore.release()
    }

    @Composable
    override fun SettingsContent() {
        SshSettings(context, onToolbarChange = ::setToolbarButton)
    }

    private fun setToolbarButton(visible: Boolean) {
        if (visible) {
            ToolbarConfiguration.addGlobalToolbarCommand(serversCommand, index = 2)
        } else {
            ToolbarConfiguration.removeGlobalToolbarCommand(serversCommand)
        }
    }
}
