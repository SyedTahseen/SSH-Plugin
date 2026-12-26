package com.rk.sshmanager

import android.os.Bundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.mohamedrejeb.compose.dnd.reorder.ReorderContainer
import com.mohamedrejeb.compose.dnd.reorder.ReorderableItem
import com.mohamedrejeb.compose.dnd.reorder.rememberReorderState
import com.rk.components.InfoBlock
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.base.PreferenceLayout
import com.rk.components.compose.preferences.base.PreferenceTemplate
import com.rk.extension.ExtensionContext
import com.rk.theme.XedTheme
import kotlinx.coroutines.delay

class ServersScreen(private val context: ExtensionContext) : SshScreen() {
    private var pendingDelete by mutableStateOf<SshServer?>(null)

    private var activeIds by mutableStateOf(emptySet<String>())

    private var sftpIds by mutableStateOf(emptySet<String>())

    private fun disconnect(server: SshServer) {
        TerminalBridge.terminate(context.appContext, server.sessionId)
        SftpSessions.disconnect(server.id)
        SshLauncher.stateFile(context, server).delete()
        activeIds = activeIds - server.id
        sftpIds = sftpIds - server.id
    }

    private fun refreshActive() {
        val servers = ServerStore.servers.toList()
        sftpIds = servers.filter { SftpSessions.has(it.id) }.map { it.id }.toSet()
        TerminalBridge.runningSessions(context.appContext, servers.map { it.sessionId }) { running ->
            activeIds =
                servers
                    .filter { it.sessionId in running && SshLauncher.stateFile(context, it).exists() }
                    .map { it.id }
                    .toSet()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XedTheme { Content() } }
    }

    override fun onResume() = ServerStore.reload()

    private fun move(id: String, targetId: String) {
        runCatching { ServerStore.move(id, targetId) }
            .onFailure { context.logError("Could not reorder the servers: ${it.message}") }
    }

    private fun addServer() = context.startScreen(ServerEditorScreen(context, serverId = null))

    private fun browseFiles(server: SshServer) = context.startScreen(SftpScreen(context, server))

    private fun editServer(server: SshServer) = context.startScreen(ServerEditorScreen(context, server.id))

    @Composable
    private fun Content() {
        val servers = ServerStore.servers

        LaunchedEffect(Unit) {
            host.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    refreshActive()
                    delay(2_000)
                }
            }
        }

        PreferenceLayout(
            label = "SSH Servers",
            fab = {
                FloatingActionButton(onClick = { addServer() }) {
                    Icon(Icons.Default.Add, contentDescription = "Add server")
                }
            },
        ) {
            if (servers.isEmpty()) {
                InfoBlock(
                    icon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                    text = "No servers yet. Save a server once, then open an SSH session to it with a single tap.",
                    onClick = { addServer() },
                )
            } else {
                val reorderState = rememberReorderState<SshServer>(dragAfterLongPress = true)

                ReorderContainer(state = reorderState) {
                    PreferenceGroup {
                        servers.forEach { server ->
                            key(server.id) {
                                ReorderableItem(
                                    state = reorderState,
                                    key = server.id,
                                    data = server,
                                    onDragEnter = { dragged -> move(dragged.data.id, server.id) },
                                    draggableContent = {
                                        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp) {
                                            ServerRow(server)
                                        }
                                    },
                                ) {
                                    ServerRow(server)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(72.dp))
            }
        }

        pendingDelete?.let { target ->
            ConfirmDialog(
                title = S.delete,
                confirmText = S.delete,
                destructive = true,
                onConfirm = {
                    runCatching { ServerStore.delete(target.id) }
                        .onSuccess {
                            SftpSessions.remove(target.id)
                            RemoteEditor.forget(context, target.id)
                        }
                        .onFailure { context.logError("Could not delete ${target.name}: ${it.message}") }
                    pendingDelete = null
                },
                onDismiss = { pendingDelete = null },
            ) {
                Text("\"${target.name}\" and its saved password or key will be removed from this device.")
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun TagPills(tags: List<String>) {
        FlowRow(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tags.forEach { tag ->
                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        tag,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    @Composable
    private fun ServerRow(server: SshServer) {
        PreferenceTemplate(
            modifier = Modifier.clickable { SshLauncher.connect(context, host, server) },
            title = { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            description = {
                Column {
                    Text(server.address, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (server.tags.isNotEmpty()) TagPills(server.tags)
                }
            },
            startWidget = {
                Box {
                    HostIcon("server", SshIcons.Server)
                    if (server.id in activeIds) {
                        Box(
                            Modifier.align(Alignment.BottomEnd)
                                .size(10.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                                .semantics { contentDescription = "Connected" }
                        )
                    }
                }
            },
            endWidget = {
                var menuOpen by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { browseFiles(server) }) {
                        HostIcon("folder", SshIcons.Folder, contentDescription = "Files on ${server.name}")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = S.more)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (server.id in activeIds || server.id in sftpIds) {
                                MenuItem(S.close, { menuOpen = false }, Icons.Outlined.Close) { disconnect(server) }
                            }
                            MenuItem("Edit", { menuOpen = false }, Icons.Outlined.Edit) { editServer(server) }
                            MenuItem(S.delete, { menuOpen = false }, Icons.Outlined.Delete) { pendingDelete = server }
                        }
                    }
                }
            },
        )
    }
}
