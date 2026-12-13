package com.rk.sshmanager

import com.rk.commands.ActionContext
import com.rk.commands.Command
import com.rk.commands.GlobalCommand
import com.rk.extension.ExtensionContext
import com.rk.feature.FeatureRegistry
import com.rk.icons.Icon

private fun terminalAvailable(): Boolean = runCatching { FeatureRegistry.isEnabled("feature_terminal") }.getOrDefault(true)

class SshServersCommand(private val ext: ExtensionContext) : GlobalCommand() {
    override val id = "ssh.servers"

    override fun getLabel() = "SSH Servers"

    override fun getIcon(): Icon = hostCommandIcon("server", SshIcons.Server)

    override fun isSupported() = terminalAvailable()

    override fun execute(context: ActionContext) = ext.startScreen(ServersScreen(ext))
}

class AddSshServerCommand(private val ext: ExtensionContext) : GlobalCommand() {
    override val id = "ssh.add_server"

    override fun getLabel() = "Add SSH server"

    override fun getIcon(): Icon = hostCommandIcon("server", SshIcons.Server)

    override fun isSupported() = terminalAvailable()

    override fun execute(context: ActionContext) {
        ServerStore.reload()
        ext.startScreen(ServerEditorScreen(ext, serverId = null))
    }
}

class ConnectSshServerCommand(private val ext: ExtensionContext) : GlobalCommand() {
    override val id = "ssh.connect"

    override fun getLabel() = "Connect to SSH server"

    override fun getIcon(): Icon = hostCommandIcon("server", SshIcons.Server)

    override fun isSupported() = terminalAvailable()

    override val childCommands: List<Command>
        get() = ServerStore.servers.map { ConnectToServerCommand(ext, it) }

    override fun getChildSearchPlaceholder() = "Search servers"

    override fun execute(context: ActionContext) = ext.startScreen(ServersScreen(ext))
}

class BrowseSshFilesCommand(private val ext: ExtensionContext) : GlobalCommand() {
    override val id = "ssh.files"

    override fun getLabel() = "Browse SSH server files (SFTP)"

    override fun getIcon(): Icon = hostCommandIcon("folder", SshIcons.Folder)

    override val childCommands: List<Command>
        get() = ServerStore.servers.map { BrowseServerCommand(ext, it) }

    override fun getChildSearchPlaceholder() = "Search servers"

    override fun execute(context: ActionContext) = ext.startScreen(ServersScreen(ext))
}

private class BrowseServerCommand(private val ext: ExtensionContext, private val server: SshServer) :
    GlobalCommand() {
    override val id = "ssh.files.${server.id}"

    override fun getLabel() = "${server.name}  ·  ${server.address}"

    override fun getIcon(): Icon = hostCommandIcon("folder", SshIcons.Folder)

    override fun execute(context: ActionContext) = ext.startScreen(SftpScreen(ext, server))
}

private class ConnectToServerCommand(private val ext: ExtensionContext, private val server: SshServer) :
    GlobalCommand() {
    override val id = "ssh.connect.${server.id}"

    override fun getLabel() = "${server.name}  ·  ${server.address}"

    override fun getIcon(): Icon = hostCommandIcon("server", SshIcons.Server)

    override fun execute(context: ActionContext) {
        SshLauncher.connect(ext, context.currentActivity, server)
    }
}
