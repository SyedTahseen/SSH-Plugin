package com.rk.sshmanager

import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rk.components.SingleInputDialog
import com.rk.components.StateScreen
import com.rk.extension.ExtensionContext
import com.rk.filetree.FileNameIcon
import com.rk.theme.XedTheme
import com.rk.utils.toast
import java.util.Date
import kotlinx.coroutines.launch

class SftpScreen(private val context: ExtensionContext, private val server: SshServer) : SshScreen() {

    private val session = SftpSessions.of(context, server)

    private lateinit var pickFiles: ActivityResultLauncher<Array<String>>
    private lateinit var pickUploadFolder: ActivityResultLauncher<Uri?>
    private lateinit var pickDownloadFolder: ActivityResultLauncher<Uri?>
    private lateinit var createDownload: ActivityResultLauncher<String>

    private var pendingDownload = emptyList<RemoteEntry>()
    private var uploadDir = "/"

    private var pendingUpload by mutableStateOf<List<LocalItem>?>(null)
    private var pendingDelete by mutableStateOf<List<RemoteEntry>?>(null)
    private var input by mutableStateOf<InputRequest?>(null)

    private class InputRequest(
        val title: String,
        val label: String = title,
        val initial: String = "",
        val secret: Boolean = false,
        val message: String? = null,
        val onCancel: () -> Unit = {},
        val onConfirm: (String) -> Unit,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pickFiles =
            registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                if (uris.isNotEmpty()) confirmUpload(uris.map { host.contentResolver.localFile(it) })
            }
        pickUploadFolder =
            registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) confirmUpload(listOf(host.contentResolver.localFolder(uri)))
            }
        pickDownloadFolder =
            registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) session.downloadInto(pendingDownload, uri)
            }
        createDownload =
            registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                val entry = pendingDownload.singleOrNull()
                if (uri != null && entry != null) session.download(entry, uri)
            }

        setContent { XedTheme { Content() } }
        session.open()
    }

    override fun onDestroy() {
        // Transfers keep running in the background. Otherwise close the connection.
        if (session.transfers.isEmpty()) SftpSessions.close(session)
    }

    private fun confirmUpload(items: List<LocalItem>) {
        val taken = session.entries.map { it.name }.toSet()
        if (items.any { it.name in taken }) pendingUpload = items else session.upload(items, uploadDir)
    }

    private fun download(entries: List<RemoteEntry>) {
        if (entries.isEmpty()) return
        pendingDownload = entries
        val single = entries.singleOrNull()
        if (single != null && !single.isDirectory) createDownload.launch(single.name) else pickDownloadFolder.launch(null)
    }

    /** Puts the selection on the clipboard for a later paste. */
    private fun stash(items: List<RemoteEntry>, cut: Boolean) {
        session.clipboard = Clipboard(items.map { it.path }, cut)
        session.selected = emptySet()
    }

    private fun edit(entry: RemoteEntry) {
        lifecycleScope.launch {
            runCatching { RemoteEditor.open(context, host, session, entry) }.onFailure { session.report(it) }
        }
    }

    private fun askName(title: String, initial: String = "", onName: (String) -> Unit) {
        input =
            InputRequest(title = title, label = S.name, initial = initial) { value ->
                val name = value.trim()
                if (isSafeName(name)) onName(name) else toast("Enter a name without \"/\"")
            }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content() {
        val entries = session.visibleEntries()
        val selecting = session.selected.isNotEmpty()
        val chosen = session.entries.filter { it.path in session.selected }

        BackHandler {
            when {
                selecting -> session.selected = emptySet()
                session.path.isNotEmpty() && session.path != "/" && session.path != session.home -> session.up()
                else -> finish()
            }
        }

        LaunchedEffect(session.secretPrompt) {
            val need = session.secretPrompt ?: return@LaunchedEffect
            val what = if (need.passphrase) "Key passphrase" else S.password
            input =
                InputRequest(
                    title = what,
                    secret = true,
                    message = if (need.wrong) "That did not work. Try again." else server.address,
                    onCancel = {
                        session.secretPrompt = null
                        finish()
                    },
                ) {
                    session.secretPrompt = null
                    session.client.typedSecret = it
                    session.open()
                }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (selecting) "${session.selected.size} selected" else server.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { if (selecting) session.selected = emptySet() else finish() }) {
                            if (selecting) HostIcon("close", Icons.Default.Close, contentDescription = S.close)
                            else Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = S.close)
                        }
                    },
                    actions = {
                        if (!selecting) {
                            IconButton(onClick = { session.open() }) {
                                HostIcon("refresh", Icons.Default.Refresh, contentDescription = S.reload)
                            }
                            MainMenu()
                        }
                    },
                )
            },
            bottomBar = { BottomBar(chosen, entries) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                PathBar()
                if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                session.error?.let {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton(onClick = { session.open() }) { Text(S.retry) }
                    }
                }
                if (entries.isEmpty() && !session.busy && session.error == null) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        StateScreen(painter = hostPainter("folder", SshIcons.Folder), text = S.empty)
                    }
                } else {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(entries, key = { it.path }) { EntryRow(it) }
                    }
                }
            }
        }

        Dialogs()
    }

    @Composable
    private fun PathBar() {
        val scroll = rememberScrollState()
        LaunchedEffect(session.path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.up() }, enabled = session.path.length > 1) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Parent folder")
            }
            IconButton(onClick = { session.open(session.home) }) {
                Icon(Icons.Default.Home, contentDescription = "Home folder")
            }
            Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { session.open("/") }) { Text("/") }
                var built = ""
                session.path.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    built += "/$part"
                    val target = built
                    TextButton(onClick = { session.open(target) }) { Text(part) }
                }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun EntryRow(entry: RemoteEntry) {
        val selecting = session.selected.isNotEmpty()
        val checked = entry.path in session.selected

        fun toggle() {
            session.selected = if (checked) session.selected - entry.path else session.selected + entry.path
        }

        val dateFormat = remember { DateFormat.getDateFormat(host) }
        val date = if (entry.modified > 0) dateFormat.format(Date(entry.modified)) else ""
        val details =
            listOfNotNull(
                    if (entry.isLink) "link" else null,
                    if (entry.isDirectory) null else Formatter.formatShortFileSize(host, entry.size),
                    date,
                    entry.permissions.toString(8).padStart(3, '0'),
                )
                .filter { it.isNotEmpty() }
                .joinToString("  ·  ")

        ListItem(
            modifier =
                Modifier.combinedClickable(
                    onLongClick = { toggle() },
                    onClick = {
                        when {
                            selecting -> toggle()
                            entry.isDirectory -> session.open(entry.path)
                            else -> edit(entry)
                        }
                    },
                ),
            leadingContent = {
                if (selecting) Checkbox(checked = checked, onCheckedChange = { toggle() })
                else
                    Box(Modifier.alpha(if (entry.name.startsWith(".")) 0.5f else 1f)) {
                        FileNameIcon(fileName = entry.name, isDirectory = entry.isDirectory)
                    }
            },
            headlineContent = { Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text(details, maxLines = 1) },
            trailingContent = { if (!selecting) EntryMenu(entry) },
        )
    }

    @Composable
    private fun EntryMenu(entry: RemoteEntry) {
        var open by remember { mutableStateOf(false) }
        val clipboard: ClipboardManager = LocalClipboardManager.current

        @Composable fun item(label: String, action: () -> Unit) = MenuItem(label, { open = false }, action = action)

        Box {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = S.more)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (!entry.isDirectory) item("Edit in Xed") { edit(entry) }
                item(S.download) { download(listOf(entry)) }
                item("Select") { session.selected = setOf(entry.path) }
                item(S.rename) { askName(S.rename, entry.name) { session.rename(entry, it) } }
                item(S.copy) { session.clipboard = Clipboard(listOf(entry.path), cut = false) }
                item(S.cut) { session.clipboard = Clipboard(listOf(entry.path), cut = true) }
                item(S.permissions) {
                    input =
                        InputRequest(
                            title = S.permissions,
                            label = "Octal, e.g. 644",
                            initial = entry.permissions.toString(8).padStart(3, '0'),
                        ) {
                            val mode = it.trim().toIntOrNull(8)
                            if (mode != null && mode in 0..4095) session.setPermissions(entry, mode)
                            else toast("Enter a value such as 644 or 755")
                        }
                }
                item("Copy path") { clipboard.setText(AnnotatedString(entry.path)) }
                item(S.delete) { pendingDelete = listOf(entry) }
            }
        }
    }

    @Composable
    private fun MainMenu() {
        var open by remember { mutableStateOf(false) }

        @Composable fun item(label: String, action: () -> Unit) = MenuItem(label, { open = false }, action = action)

        Box {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = S.more)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                item(S.newFile) { askName(S.newFile) { session.createFile(it) } }
                item(S.newFolder) { askName(S.newFolder) { session.createFolder(it) } }
                item("Upload files") {
                    uploadDir = session.path
                    pickFiles.launch(arrayOf("*/*"))
                }
                item("Upload folder") {
                    uploadDir = session.path
                    pickUploadFolder.launch(null)
                }
                item("Go to path") {
                    input = InputRequest(title = "Go to path", label = S.path, initial = session.path) { session.open(it.trim()) }
                }
                item(S.showHidden + if (session.showHidden) "  ✓" else "") {
                    session.showHidden = !session.showHidden
                    session.selected = emptySet()
                }
                SortOrder.entries.forEach { order ->
                    val mark = if (session.sort == order) "  ✓" else ""
                    val label =
                        when (order) {
                            SortOrder.NAME -> S.sortName
                            SortOrder.SIZE -> S.sortSize
                            SortOrder.DATE -> S.sortDate
                        }
                    item("$label$mark") { session.sort = order }
                }
            }
        }
    }

    @Composable
    private fun BottomBar(chosen: List<RemoteEntry>, visible: List<RemoteEntry>) {
        val clip = session.clipboard

        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            session.transfers.forEach { job ->
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(job.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(job.detail, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                        if (job.total > 0) {
                            LinearProgressIndicator(
                                progress = { (job.done.toFloat() / job.total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                    TextButton(onClick = { job.stop() }) { Text(S.cancel) }
                }
            }

            if (chosen.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = { session.selected = visible.map { it.path }.toSet() }) { Text(S.selectAll) }
                    TextButton(onClick = { stash(chosen, cut = false) }) { Text(S.copy) }
                    TextButton(onClick = { stash(chosen, cut = true) }) { Text(S.cut) }
                    TextButton(onClick = { download(chosen) }) { Text(S.download) }
                    TextButton(onClick = { pendingDelete = chosen }) { Text(S.delete) }
                }
            } else if (clip != null) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val verb = if (clip.cut) "Move" else S.copy
                    Text("$verb ${clip.paths.size} item(s)", modifier = Modifier.weight(1f))
                    TextButton(onClick = { session.clipboard = null }) { Text(S.cancel) }
                    TextButton(onClick = { session.paste() }) { Text(S.paste) }
                }
            }
        }
    }

    @Composable
    private fun Dialogs() {
        input?.let { request ->
            var value by remember(request) { mutableStateOf(request.initial) }
            val cancel = {
                input = null
                request.onCancel()
            }
            val confirm = {
                input = null
                request.onConfirm(value)
            }
            if (request.secret) {
                val focus = remember(request) { FocusRequester() }
                AlertDialog(
                    onDismissRequest = cancel,
                    title = { Text(request.title) },
                    text = {
                        Column {
                            request.message?.let { Text(it) }
                            OutlinedTextField(
                                value = value,
                                onValueChange = { value = it },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            )
                        }
                        LaunchedEffect(request) { focus.requestFocus() }
                    },
                    confirmButton = { TextButton(onClick = { confirm() }) { Text(S.ok) } },
                    dismissButton = { TextButton(onClick = cancel) { Text(S.cancel) } },
                )
            } else {
                // Xed's own input dialog, the same one its file tree uses for rename and new file.
                SingleInputDialog(
                    title = request.title,
                    inputLabel = request.label,
                    inputValue = request.initial,
                    onInputValueChange = { value = it },
                    onConfirm = { confirm() },
                    onDismiss = { cancel() },
                    message = request.message?.let { text -> { Text(text) } },
                    confirmText = S.ok,
                )
            }
        }

        session.hostPrompt?.let { prompt ->
            val seen = prompt.seen
            val leave = {
                session.hostPrompt = null
                finish()
            }
            ConfirmDialog(
                title = if (seen.changed) "${S.warning}: host key changed" else "Trust this server?",
                confirmText = if (seen.changed) "Replace and connect" else "Trust",
                onConfirm = {
                    session.hostPrompt = null
                    runCatching { HostKeys.trust(seen) }.onFailure { session.report(it) }
                    session.open()
                },
                onDismiss = {},
                onCancel = leave,
            ) {
                val warning =
                    if (seen.changed) {
                        "The key is different from the one you trusted before. This can mean the server was " +
                            "reinstalled, or that someone is intercepting the connection."
                    } else {
                        "Check that this fingerprint matches your server."
                    }
                Text("$warning\n\n${seen.host}\n${seen.fingerprint}")
            }
        }

        pendingDelete?.let { targets ->
            val single = targets.singleOrNull()
            ConfirmDialog(
                title = S.delete,
                confirmText = S.delete,
                destructive = true,
                onConfirm = {
                    pendingDelete = null
                    session.delete(targets)
                },
                onDismiss = { pendingDelete = null },
            ) {
                Column {
                    Text(if (single != null) S.askDeleteOne(single.name) else S.askDeleteMany(targets.size))
                    if (targets.any { it.isDirectory }) {
                        Text("Folders are deleted together with everything inside them.")
                    }
                }
            }
        }

        pendingUpload?.let { items ->
            val taken = session.entries.map { it.name }.toSet()
            ConfirmDialog(
                title = "Replace existing files?",
                confirmText = S.replace,
                dismissText = "Skip existing",
                onConfirm = {
                    pendingUpload = null
                    session.upload(items, uploadDir)
                },
                onDismiss = { pendingUpload = null },
                onCancel = {
                    pendingUpload = null
                    val fresh = items.filterNot { it.name in taken }
                    if (fresh.isNotEmpty()) session.upload(fresh, uploadDir)
                },
            ) {
                Text("Some names already exist here. Folders are merged and matching files replaced.")
            }
        }
    }
}
