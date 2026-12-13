package com.rk.sshmanager

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isLink: Boolean,
    val size: Long,
    val modified: Long,
    val permissions: Int,
)

class NeedSecret(val passphrase: Boolean, val wrong: Boolean) :
    Exception(if (passphrase) "Key passphrase required" else "Password required")

class UntrustedHost(val seen: SeenHostKey) : Exception("The server's host key is not trusted")

/** JSch expands * and ? in most remote paths. Escape them so a file named "*" stays one file. */
fun literal(path: String): String = path.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")

fun joinPath(dir: String, name: String): String = if (dir.endsWith("/")) "$dir$name" else "$dir/$name"

fun parentPath(path: String): String = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }

/** Rejects names that could escape the folder they are written into. */
fun isSafeName(name: String): Boolean = name.isNotEmpty() && name != "." && name != ".." && '/' !in name

private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

class SftpClient(val server: SshServer) {
    /** Password or passphrase typed by the user. Kept in memory only. */
    @Volatile var typedSecret: String? = null

    private var session: Session? = null
    private var channel: ChannelSftp? = null
    private val mutex = Mutex()

    /** Runs [block] on the shared browsing channel. */
    suspend fun <T> browse(block: (ChannelSftp) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            val current = channel?.takeIf { it.isConnected && !it.isClosed } ?: openChannel().also { channel = it }
            try {
                block(current)
            } catch (e: SftpException) {
                // Anything but an ordinary file error may mean the channel is broken, so reopen it next time.
                if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE && e.id != ChannelSftp.SSH_FX_PERMISSION_DENIED) {
                    current.disconnect()
                }
                throw e
            }
        }
    }

    /** A separate channel, so long transfers do not block browsing. The caller disconnects it. */
    fun openChannel(): ChannelSftp {
        val sftp = connectedSession().openChannel("sftp") as ChannelSftp
        sftp.connect(TIMEOUT_MS)
        return sftp
    }

    @Synchronized
    private fun connectedSession(): Session {
        session?.takeIf { it.isConnected }?.let {
            return it
        }

        val jsch = JSch()
        val hostKeys = HostKeys.Repository()
        jsch.hostKeyRepository = hostKeys

        val usesKey = server.auth == AuthType.KEY
        var password: String? = null
        if (usesKey) {
            addKey(jsch)
        } else {
            password = typedSecret ?: server.password.takeIf { it.isNotEmpty() }
            if (password == null) throw NeedSecret(passphrase = false, wrong = false)
        }

        val next = jsch.getSession(server.username, server.host, server.port)
        next.setConfig("StrictHostKeyChecking", "yes")
        next.setConfig("PreferredAuthentications", if (usesKey) "publickey" else "password,keyboard-interactive")
        if (password != null) next.setPassword(password)

        try {
            next.setServerAliveInterval(30_000)
            next.serverAliveCountMax = 4
            next.connect(TIMEOUT_MS)
        } catch (e: Exception) {
            next.disconnect()
            hostKeys.rejected?.let { throw UntrustedHost(it) }
            if (!usesKey && e.message.orEmpty().contains("Auth", ignoreCase = true)) {
                typedSecret = null
                throw NeedSecret(passphrase = false, wrong = true)
            }
            throw e
        }
        session = next
        return next
    }

    private fun addKey(jsch: JSch) {
        val text = server.keyText.ifBlank { KeyFiles.read(server.keyPath) ?: server.keyFileCopy }
        if (text.isBlank()) error("Private key not found: ${server.keyPath}")
        val bytes = KeyFiles.normalize(text).toByteArray()

        val passphrase = typedSecret ?: server.passphrase.takeIf { it.isNotEmpty() }
        val pair = KeyPair.load(jsch, bytes, null)
        try {
            if (pair.isEncrypted) {
                if (passphrase == null) throw NeedSecret(passphrase = true, wrong = false)
                if (!pair.decrypt(passphrase.toByteArray())) {
                    typedSecret = null
                    throw NeedSecret(passphrase = true, wrong = true)
                }
            }
        } finally {
            pair.dispose()
        }
        jsch.addIdentity(server.name, bytes, null, passphrase?.toByteArray())
    }

    /** SFTP has no copy operation, so this runs `cp` on the server. */
    suspend fun copy(source: String, target: String) =
        withContext(Dispatchers.IO) {
            val exec = connectedSession().openChannel("exec") as ChannelExec
            val errors = ByteArrayOutputStream()
            exec.setCommand("cp -R -p -- ${shellQuote(source)} ${shellQuote(target)}")
            exec.setErrStream(errors)
            val output = exec.inputStream
            exec.connect(TIMEOUT_MS)
            try {
                val buffer = ByteArray(1024)
                while (output.read(buffer) >= 0) Unit
                while (!exec.isClosed) Thread.sleep(50)
                if (exec.exitStatus != 0) {
                    error(errors.toString().trim().ifEmpty { "Copy failed. The server may not allow commands." })
                }
            } finally {
                exec.disconnect()
            }
        }

    @Synchronized
    fun disconnect() {
        channel?.disconnect()
        channel = null
        session?.disconnect()
        session = null
    }

    companion object {
        private const val TIMEOUT_MS = 15_000

        init {
            // Android lacks these algorithms in its own crypto APIs, so use Bouncy Castle.
            JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
            JSch.setConfig("ssh-ed448", "com.jcraft.jsch.bc.SignatureEd448")
            JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
            JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
            JSch.setConfig("chacha20-poly1305@openssh.com", "com.jcraft.jsch.bc.ChaCha20Poly1305")
        }
    }
}

fun ChannelSftp.entries(dir: String): List<RemoteEntry> {
    val found = mutableListOf<Pair<String, SftpATTRS>>()
    ls(
        literal(dir),
        ChannelSftp.LsEntrySelector { entry ->
            if (isSafeName(entry.getFilename())) found += entry.getFilename() to entry.getAttrs()
            ChannelSftp.LsEntrySelector.CONTINUE
        },
    )
    return found.map { (name, attrs) ->
        val path = joinPath(dir, name)
        // A link needs a second request to learn whether it points to a folder.
        val target = if (attrs.isLink) runCatching { stat(literal(path)) }.getOrNull() else attrs
        RemoteEntry(
            name = name,
            path = path,
            isDirectory = target?.isDir == true,
            isLink = attrs.isLink,
            size = (target ?: attrs).getSize(),
            modified = attrs.getMTime() * 1000L,
            permissions = attrs.getPermissions() and 4095,
        )
    }
}

/** Returns null only when nothing exists at [path]. */
fun ChannelSftp.attributes(path: String): SftpATTRS? =
    try {
        lstat(literal(path))
    } catch (e: SftpException) {
        if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e
        null
    }

/** Deletes a file or a whole folder. Links are removed, never followed. */
fun ChannelSftp.deleteTree(path: String, checkCancelled: () -> Unit) {
    checkCancelled()
    val attrs = lstat(literal(path))
    if (attrs.isDir && !attrs.isLink) {
        entries(path).forEach { deleteTree(it.path, checkCancelled) }
        rmdir(literal(path))
    } else {
        rm(literal(path))
    }
}
