package com.rk.sshmanager

import android.app.Activity
import android.content.Intent
import com.rk.activities.main.MainActivity
import com.rk.events.EditorTabEvent
import com.rk.events.EventSubscription
import com.rk.events.Events
import com.rk.extension.ExtensionContext
import com.rk.file.FileWrapper
import com.rk.utils.dialog
import com.rk.utils.toast
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Edits server files in Xed's editor. A file is downloaded to edit/<serverId>/files/<remote path> and uploaded again
 * when saved. The server and remote path come from the local path, so restored tabs keep working after a restart.
 */
object RemoteEditor {
    private const val MAX_EDIT_BYTES = 5L * 1024 * 1024
    private val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

    private var subscription: EventSubscription? = null
    private val uploadLock = Mutex()

    private fun root(ext: ExtensionContext) = File(ext.appContext.filesDir, "ssh-manager/edit")

    private fun localFile(ext: ExtensionContext, serverId: String, path: String) =
        File(root(ext), "$serverId/files/${path.trimStart('/')}")

    /** Remembers what the server file looked like at the last sync. */
    private fun metaFile(ext: ExtensionContext, serverId: String, path: String) =
        File(root(ext), "$serverId/meta/${path.trimStart('/')}")

    fun start(ext: ExtensionContext) {
        subscription =
            Events.subscribe<EditorTabEvent.Saved> { event ->
                val prefix = root(ext).absolutePath + "/"
                val local = event.file.getAbsolutePath()
                if (!local.startsWith(prefix)) return@subscribe
                val serverId = local.removePrefix(prefix).substringBefore('/')
                val marker = "$prefix$serverId/files/"
                if (!local.startsWith(marker)) return@subscribe
                val remote = "/" + local.removePrefix(marker)
                ext.scope.launch(Dispatchers.Main) { upload(ext, serverId, remote, event.quickSave) }
            }
    }

    fun stop() {
        subscription?.unsubscribe()
        subscription = null
    }

    fun forget(ext: ExtensionContext, serverId: String) {
        File(root(ext), serverId).deleteRecursively()
    }

    /** Removes every downloaded copy. The plugin keeps them outside its own folder, so Xed will not clean them up. */
    fun forgetAll(ext: ExtensionContext) {
        root(ext).deleteRecursively()
    }

    suspend fun open(ext: ExtensionContext, activity: Activity, session: SftpSession, entry: RemoteEntry) {
        val main = MainActivity.instance ?: error("Open the Xed editor first")
        if (entry.size > MAX_EDIT_BYTES) error("This file is too large to edit. Download it instead.")

        val id = session.client.server.id
        val local = localFile(ext, id, entry.path)
        val meta = metaFile(ext, id, entry.path)

        val unsynced =
            withContext(Dispatchers.IO) {
                local.isFile && meta.isFile && meta.readText().substringAfterLast(' ') != sha(local)
            }
        val keepLocal =
            unsynced &&
                confirm(
                    activity,
                    "Changes not uploaded",
                    "Your copy of ${entry.name} has changes that are not on the server.",
                    yes = "Keep my copy",
                    no = "Discard",
                )

        if (!keepLocal) {
            session.client.browse { sftp ->
                local.parentFile?.mkdirs()
                val temp = File.createTempFile("download", null, ext.appContext.cacheDir)
                try {
                    temp.outputStream().use { sftp.get(literal(entry.path), it) }
                    val image = entry.name.substringAfterLast('.').lowercase() in IMAGES
                    if (!image && temp.inputStream().use { isBinary(it.readNBytesCompat(8000)) }) {
                        error("This looks like a binary file. Download it instead.")
                    }
                    temp.copyTo(local, overwrite = true)
                    val attrs = sftp.stat(literal(entry.path))
                    writeMeta(meta, attrs.getMTime(), attrs.getSize(), sha(local))
                } finally {
                    temp.delete()
                }
            }
        }

        main.viewModel.editorManager.openFile(FileWrapper(local), projectRoot = null, switchToTab = true)
        activity.startActivity(
            Intent(activity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    private suspend fun upload(ext: ExtensionContext, serverId: String, path: String, quiet: Boolean): Unit =
        uploadLock.withLock {
            val name = path.substringAfterLast('/')
            try {
                val server = ServerStore.get(serverId) ?: error("This server was deleted")
                val session = SftpSessions.of(ext, server)
                val local = localFile(ext, serverId, path)
                val meta = metaFile(ext, serverId, path)

                val changedOnServer =
                    session.client.browse { sftp ->
                        val known = meta.takeIf { it.isFile }?.readText()?.split(' ')
                        val now = runCatching { sftp.stat(literal(path)) }.getOrNull()
                        known != null &&
                            now != null &&
                            (known.getOrNull(0) != now.getMTime().toString() ||
                                known.getOrNull(1) != now.getSize().toString())
                    }
                if (changedOnServer) {
                    val activity = MainActivity.instance ?: error("$name changed on the server")
                    val overwrite =
                        confirm(
                            activity,
                            "File changed on server",
                            "$name was changed on ${server.name} after you opened it. Overwrite it?",
                            yes = S.overwrite,
                            no = S.cancel,
                        )
                    if (!overwrite) return@withLock
                }

                session.client.browse { sftp ->
                    val hash = sha(local)
                    local.inputStream().use { sftp.put(it, literal(path)) }
                    val attrs = sftp.stat(literal(path))
                    writeMeta(meta, attrs.getMTime(), attrs.getSize(), hash)
                }
                if (!quiet) toast("Uploaded $name to ${server.name}")
            } catch (t: Throwable) {
                val hint =
                    if (t is NeedSecret || t is UntrustedHost) "Open this server's files to sign in, then save again."
                    else "${t.message}. Save again to retry."
                toast("$name was not uploaded. $hint")
                ext.logError("Upload of $path failed: ${t.message}")
            }
        }

    private fun writeMeta(meta: File, mtime: Int, size: Long, hash: String) {
        meta.parentFile?.mkdirs()
        meta.writeText("$mtime $size $hash")
    }

    private fun sha(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var total = 0
        while (total < limit) {
            val read = read(buffer, total, limit - total)
            if (read < 0) break
            total += read
        }
        return buffer.copyOf(total)
    }

    private fun isBinary(head: ByteArray): Boolean {
        val utf16 =
            head.size >= 2 &&
                ((head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte()) ||
                    (head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte()))
        return !utf16 && head.any { it == 0.toByte() }
    }

    /** Uses Xed's own dialog so it matches the rest of the app. */
    private suspend fun confirm(activity: Activity, title: String, message: String, yes: String, no: String): Boolean =
        suspendCancellableCoroutine { continuation ->
            // Xed only toasts the message when the activity is going away, so nobody could answer.
            if (activity.isFinishing || activity.isDestroyed) {
                continuation.resume(false)
                return@suspendCancellableCoroutine
            }
            dialog(
                activity = activity,
                title = title,
                msg = message,
                okText = yes,
                cancelText = no,
                onOk = { if (continuation.isActive) continuation.resume(true) },
                onCancel = { if (continuation.isActive) continuation.resume(false) },
                cancelable = false,
            )
        }
}
