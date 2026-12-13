package com.rk.sshmanager

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpProgressMonitor
import com.rk.extension.ExtensionContext
import com.rk.extension.api.BaseTask
import com.rk.extension.api.TaskRegistry
import com.rk.utils.toast
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class SortOrder(val label: String) {
    NAME("name"),
    SIZE("size"),
    DATE("date"),
}

data class Clipboard(val paths: List<String>, val cut: Boolean)

/** A file or folder picked on the phone. */
data class LocalItem(val uri: Uri, val name: String, val isDirectory: Boolean, val tree: Uri? = null)

/**
 * One upload, download or delete. It is a Xed [BaseTask], so it also shows in Xed's floating task view while the SFTP
 * screen is closed. Stopping the task cancels the transfer.
 */
class Transfer(val title: String) :
    BaseTask(id = "ssh-transfer-${UUID.randomUUID()}", label = title, icon = { HostIcon("folder", SshIcons.Folder) }) {
    var detail: String
        get() = latestLine
        set(value) {
            latestLine = value
        }

    var done by mutableLongStateOf(0L)
    var total by mutableLongStateOf(0L)
    @Volatile var cancelled = false
        private set

    init {
        detail = "Waiting"
    }

    override fun stop() {
        cancelled = true
    }

    /** Xed shows [progress] as a bar, or as a spinner while it is null. */
    private fun updateProgress() {
        progress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }

    fun checkCancelled() {
        if (cancelled) throw CancellationException("Cancelled")
    }

    fun monitor(): SftpProgressMonitor =
        object : SftpProgressMonitor {
            private var bytes = 0L
            private var shown = 0L

            override fun init(op: Int, src: String?, dest: String?, max: Long) {
                total = max
                done = 0
                updateProgress()
            }

            override fun count(count: Long): Boolean {
                bytes += count
                if (bytes - shown > 128 * 1024 || bytes == total) {
                    shown = bytes
                    done = bytes
                    updateProgress()
                }
                return !cancelled
            }

            override fun end() {}
        }
}

/** Browser state for one server. It outlives the screen, so reopening returns to the same folder. */
class SftpSession(private val ext: ExtensionContext, val client: SftpClient) {
    var path by mutableStateOf("")
    var home = "/"
        private set

    var entries by mutableStateOf(emptyList<RemoteEntry>())
        private set

    var busy by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** Set when the user must type a secret or confirm a host key before continuing. */
    var secretPrompt by mutableStateOf<NeedSecret?>(null)
    var hostPrompt by mutableStateOf<UntrustedHost?>(null)

    var showHidden by mutableStateOf(false)
    var sort by mutableStateOf(SortOrder.NAME)
    var selected by mutableStateOf(emptySet<String>())
    var clipboard by mutableStateOf<Clipboard?>(null)
    val transfers = mutableStateListOf<Transfer>()

    private val transferLock = Mutex()

    fun visibleEntries(): List<RemoteEntry> {
        val order: Comparator<RemoteEntry> =
            when (sort) {
                SortOrder.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                SortOrder.SIZE -> compareByDescending { it.size }
                SortOrder.DATE -> compareByDescending { it.modified }
            }
        return entries
            .filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.then(order))
    }

    /** Loads [target], or the current folder. The current folder stays on screen if this fails. */
    fun open(target: String = path) {
        busy = true
        error = null
        ext.scope.launch(Dispatchers.Main) {
            try {
                val (resolved, listed) =
                    client.browse { sftp ->
                        home = sftp.home
                        val dir = target.ifEmpty { home }
                        dir to sftp.entries(dir)
                    }
                if (resolved != path) selected = emptySet()
                path = resolved
                entries = listed
                selected = selected.intersect(listed.map { it.path }.toSet())
            } catch (t: Throwable) {
                report(t)
            } finally {
                busy = false
            }
        }
    }

    fun up() = open(parentPath(path))

    fun report(t: Throwable) {
        when (t) {
            is NeedSecret -> secretPrompt = t
            is UntrustedHost -> hostPrompt = t
            else -> error = t.message ?: t.javaClass.simpleName
        }
    }

    private fun change(block: suspend () -> Unit) {
        busy = true
        ext.scope.launch(Dispatchers.Main) {
            val failure = runCatching { block() }.exceptionOrNull()
            open()
            when (failure) {
                null -> Unit
                is NeedSecret,
                is UntrustedHost -> report(failure)
                else -> toast(failure.message ?: "Operation failed")
            }
        }
    }

    private fun ChannelSftp.requireFree(target: String) {
        if (attributes(target) != null) error("\"${target.substringAfterLast('/')}\" already exists")
    }

    fun createFolder(name: String) = change {
        client.browse {
            val target = joinPath(path, name)
            it.requireFree(target)
            it.mkdir(target) // JSch does not unescape mkdir paths.
        }
    }

    fun createFile(name: String) = change {
        client.browse {
            val target = joinPath(path, name)
            it.requireFree(target)
            it.put(ByteArray(0).inputStream(), literal(target))
        }
    }

    fun rename(entry: RemoteEntry, name: String) = change {
        client.browse {
            val target = joinPath(parentPath(entry.path), name)
            it.requireFree(target)
            it.rename(literal(entry.path), literal(target))
        }
    }

    fun setPermissions(entry: RemoteEntry, mode: Int) = change {
        client.browse { it.chmod(mode, literal(entry.path)) }
    }

    fun paste() {
        val clip = clipboard ?: return
        val dir = path
        clipboard = null
        change {
            for (source in clip.paths) {
                if (dir == source || dir.startsWith("$source/")) error("A folder cannot be pasted into itself")
                val name = source.substringAfterLast('/')
                if (clip.cut) {
                    if (parentPath(source) == dir) continue
                    client.browse {
                        val target = joinPath(dir, name)
                        it.requireFree(target)
                        it.rename(literal(source), literal(target))
                    }
                } else {
                    val target =
                        client.browse {
                            var candidate = joinPath(dir, name)
                            var n = 1
                            while (it.attributes(candidate) != null) {
                                candidate = joinPath(dir, "$name.copy${if (n == 1) "" else n.toString()}")
                                n++
                            }
                            candidate
                        }
                    client.copy(source, target)
                }
            }
        }
    }

    fun delete(targets: List<RemoteEntry>) =
        transfer("Deleting ${describe(targets.map { it.name })}") { sftp, job ->
            targets.forEach { entry ->
                job.detail = entry.name
                sftp.deleteTree(entry.path, job::checkCancelled)
            }
        }

    /** Saves one file to the document the user created. */
    fun download(entry: RemoteEntry, destination: Uri) =
        transfer("Downloading ${entry.name}") { sftp, job -> save(sftp, job, entry, destination) }

    /** Saves files and folders into the folder the user picked. */
    fun downloadInto(targets: List<RemoteEntry>, tree: Uri) =
        transfer("Downloading ${describe(targets.map { it.name })}") { sftp, job ->
            val resolver = ext.appContext.contentResolver
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            var skipped = 0

            fun copy(entry: RemoteEntry, parent: Uri) {
                job.checkCancelled()
                // Following folder links could loop forever.
                if (entry.isDirectory && entry.isLink) {
                    skipped++
                    return
                }
                val mime =
                    if (entry.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                val created =
                    DocumentsContract.createDocument(resolver, parent, mime, entry.name)
                        ?: error("Could not create ${entry.name}")
                if (entry.isDirectory) {
                    sftp.entries(entry.path).forEach { copy(it, created) }
                } else {
                    save(sftp, job, entry, created)
                }
            }

            targets.forEach { copy(it, root) }
            if (skipped > 0) withContext(Dispatchers.Main) { toast("Skipped $skipped linked folder(s)") }
        }

    private fun save(sftp: ChannelSftp, job: Transfer, entry: RemoteEntry, destination: Uri) {
        val resolver = ext.appContext.contentResolver
        job.detail = entry.name
        var complete = false
        try {
            val output = resolver.openOutputStream(destination, "wt") ?: error("Could not write ${entry.name}")
            output.use { sftp.get(literal(entry.path), it, job.monitor()) }
            job.checkCancelled()
            complete = true
        } finally {
            // Do not leave a partial file that looks finished.
            if (!complete) runCatching { DocumentsContract.deleteDocument(resolver, destination) }
        }
    }

    fun upload(items: List<LocalItem>, dir: String) =
        transfer("Uploading ${describe(items.map { it.name })}") { sftp, job ->
            val resolver = ext.appContext.contentResolver

            fun send(item: LocalItem, parent: String) {
                job.checkCancelled()
                if (!isSafeName(item.name)) return
                val target = joinPath(parent, item.name)
                val existing = sftp.attributes(target)
                if (item.isDirectory) {
                    if (existing == null) sftp.mkdir(target)
                    resolver.children(item).forEach { send(it, target) }
                    return
                }
                job.detail = item.name
                val input: InputStream = resolver.openInputStream(item.uri) ?: error("Could not read ${item.name}")
                var complete = false
                try {
                    input.use {
                        sftp.put(it, literal(target), job.monitor().sized(resolver.sizeOf(item.uri)), ChannelSftp.OVERWRITE)
                    }
                    job.checkCancelled()
                    complete = true
                } finally {
                    if (!complete && existing == null) runCatching { sftp.rm(literal(target)) }
                }
            }

            items.forEach { send(it, dir) }
        }

    /** An InputStream upload has no known length, so supply it for the progress bar. */
    private fun SftpProgressMonitor.sized(size: Long): SftpProgressMonitor {
        val inner = this
        return object : SftpProgressMonitor by inner {
            override fun init(op: Int, src: String?, dest: String?, max: Long) = inner.init(op, src, dest, size)
        }
    }

    private fun transfer(title: String, block: suspend (ChannelSftp, Transfer) -> Unit) {
        val job = Transfer(title)
        transfers.add(job)
        TaskRegistry.addTask(job)
        selected = emptySet()
        ext.scope.launch(Dispatchers.Main) {
            var failure: Throwable? = null
            try {
                transferLock.withLock {
                    job.checkCancelled()
                    withContext(Dispatchers.IO) {
                        val sftp = client.openChannel()
                        try {
                            block(sftp, job)
                        } finally {
                            sftp.disconnect()
                        }
                    }
                }
            } catch (t: Throwable) {
                failure = t
            }
            transfers.remove(job)
            job.finish()
            job.dismiss()
            open()
            val message =
                when {
                    job.cancelled -> "Cancelled: $title"
                    failure != null -> "$title failed: ${failure?.message}"
                    else -> "Done: $title"
                }
            toast(message)
        }
    }

    private fun describe(names: List<String>) = names.singleOrNull() ?: "${names.size} items"
}

object SftpSessions {
    private val sessions = mutableMapOf<String, SftpSession>()

    fun of(ext: ExtensionContext, server: SshServer): SftpSession {
        val existing = sessions[server.id]
        if (existing != null && existing.client.server == server) return existing
        existing?.let { close(it) }
        return SftpSession(ext, SftpClient(server)).also { sessions[server.id] = it }
    }

    fun has(serverId: String): Boolean = serverId in sessions

    /** Cancels running transfers and closes the connection. */
    fun disconnect(serverId: String) {
        sessions[serverId]?.transfers?.toList()?.forEach { it.stop() }
        remove(serverId)
    }

    fun remove(serverId: String) {
        sessions.remove(serverId)?.let { close(it) }
    }

    fun releaseAll() {
        sessions.values.toList().forEach { session ->
            session.transfers.forEach {
                it.stop()
                it.dismiss()
            }
            close(session)
        }
        sessions.clear()
    }

    /** Disconnect off the main thread. A plain thread still runs while the plugin scope shuts down. */
    fun close(session: SftpSession) {
        kotlin.concurrent.thread { runCatching { session.client.disconnect() } }
    }
}

fun ContentResolver.localFile(uri: Uri): LocalItem {
    val name =
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    return LocalItem(uri, name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "upload", false)
}

fun ContentResolver.localFolder(tree: Uri): LocalItem {
    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    return localFile(uri).copy(isDirectory = true, tree = tree)
}

private fun ContentResolver.children(folder: LocalItem): List<LocalItem> {
    val tree = folder.tree ?: return emptyList()
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder.uri))
    val columns =
        arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
    val cursor = query(childrenUri, columns, null, null, null) ?: error("Could not read ${folder.name}")
    return cursor.use {
        buildList {
            while (it.moveToNext()) {
                add(
                    LocalItem(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0)),
                        name = it.getString(1),
                        isDirectory = it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        tree = tree,
                    )
                )
            }
        }
    }
}

private fun ContentResolver.sizeOf(uri: Uri): Long =
    query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
    } ?: 0L
