package com.rk.sshmanager

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rk.extension.ExtensionContext
import com.rk.extension.api.ExtensionScreen
import com.rk.theme.XedTheme

class ServersScreen(private val context: ExtensionContext) : ExtensionScreen() {

    private var pendingDelete by mutableStateOf<SshServer?>(null)

    private var activeIds by mutableStateOf(emptySet<String>())

    private fun refreshActive() {
        val servers = ServerStore.servers.toList()
        TerminalBridge.runningSessions(context.appContext, servers.map { it.sessionId }) { running ->
            activeIds =
                servers
                    .filter { it.sessionId in running && SshLauncher.stateFile(context, it).exists() }
                    .map { it.id }
                    .toSet()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        host.enableEdgeToEdge()
        ServerStore.reload()
        setContent { XedTheme { Surface(modifier = Modifier.fillMaxSize()) { Content() } } }
    }

    override fun onResume() = ServerStore.reload()

    private fun addServer() = context.startScreen(ServerEditorScreen(context, serverId = null))

    private fun editServer(server: SshServer) = context.startScreen(ServerEditorScreen(context, server.id))

    @OptIn(ExperimentalMaterial3Api::class)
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

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("SSH Servers") },
                    navigationIcon = {
                        IconButton(onClick = { finish() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { addServer() },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Add server") },
                )
            },
        ) { padding ->
            if (servers.isEmpty()) {
                EmptyState(modifier = Modifier.padding(padding))
            } else {
                LazyColumn(
                    modifier = Modifier.padding(padding).fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    items(servers, key = { it.id }) { server ->
                        ServerRow(server)
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }

        pendingDelete?.let { target ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Delete server?") },
                text = { Text("\"${target.name}\" and its saved password or key will be removed from this device.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            runCatching { ServerStore.delete(target.id) }
                                .onFailure { context.logError("Could not delete ${target.name}: ${it.message}") }
                            pendingDelete = null
                        }
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun ServerRow(server: SshServer) {
        ListItem(
            modifier = Modifier.clickable { SshLauncher.connect(context, host, server) },
            headlineContent = { Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(server.address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = {
                Box {
                    Icon(SshIcons.Server, contentDescription = null)
                    if (server.id in activeIds) {
                        Box(
                            Modifier.align(Alignment.BottomEnd)
                                .size(10.dp)
                                .background(Color(0xFF22C55E), CircleShape)
                                .semantics { contentDescription = "Connected" }
                        )
                    }
                }
            },
            trailingContent = {
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options for ${server.name}")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                editServer(server)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                pendingDelete = server
                            },
                        )
                    }
                }
            },
        )
    }

    @Composable
    private fun EmptyState(modifier: Modifier = Modifier) {
        Column(
            modifier = modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(SshIcons.Server, contentDescription = null, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(16.dp))
            Text("No servers yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Save a server once, then open an SSH session to it with a single tap.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = { addServer() }) { Text("Add server") }
        }
    }
}
