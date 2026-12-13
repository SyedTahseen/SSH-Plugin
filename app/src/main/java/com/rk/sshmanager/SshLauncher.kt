package com.rk.sshmanager

import android.app.Activity
import com.rk.extension.ExtensionContext
import com.rk.utils.toast
import java.io.File
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object SshLauncher {
    private const val SCRIPT_ASSET = "ssh_connect.sh"
    private const val STAGED_KEY_TTL_MS = 60_000L
    private const val KEY_PREFIX = "key-"

    fun connect(context: ExtensionContext, activity: Activity, server: SshServer) {
        runCatching {
                val script = context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }

                TerminalBridge.open(
                    activity = activity,
                    sessionId = server.sessionId,
                    exe = "/bin/bash",
                    args = arrayOf("-c", script),
                    env = { buildEnv(context, server) },
                )
            }
            .onFailure {
                context.logError("Could not start SSH for ${server.name}: ${it.message}")
                toast("Could not start SSH: ${it.message}")
            }
    }

    fun cacheDir(context: ExtensionContext): File = File(context.appContext.cacheDir, "ssh-manager")

    fun stateFile(context: ExtensionContext, server: SshServer): File = File(cacheDir(context), "active-${server.id}")

    fun deleteStaleKeys(context: ExtensionContext) {
        val cutoff = System.currentTimeMillis() - STAGED_KEY_TTL_MS
        cacheDir(context).listFiles()?.forEach {
            if (it.name.startsWith(KEY_PREFIX) && it.lastModified() < cutoff) it.delete()
        }
    }

    private fun buildEnv(context: ExtensionContext, server: SshServer): Array<String> {
        val env = mutableListOf<String>()
        env += "XSSH_STATE=${stateFile(context, server).apply { parentFile?.mkdirs() }.absolutePath}"
        env += "XSSH_HOST=${server.host}"
        env += "XSSH_PORT=${server.port}"
        env += "XSSH_USER=${server.username}"
        env += "XSSH_AUTH=${if (server.auth == AuthType.KEY) "key" else "password"}"

        when (server.auth) {
            AuthType.PASSWORD -> if (server.password.isNotEmpty()) env += "XSSH_SECRET=${server.password}"

            AuthType.KEY -> {
                val key =
                    server.keyText.ifBlank {
                        if (KeyFiles.read(server.keyPath) == null) server.keyFileCopy else ""
                    }
                if (key.isNotBlank()) {
                    env += "XSSH_KEY=${stageKey(context, key).absolutePath}"
                    env += "XSSH_KEY_TEMP=1"
                } else {
                    env += "XSSH_KEY=${server.keyPath}"
                }
                if (server.passphrase.isNotEmpty()) env += "XSSH_SECRET=${server.passphrase}"
            }
        }
        return env.toTypedArray()
    }

    private fun stageKey(context: ExtensionContext, keyText: String): File {
        val dir = cacheDir(context).apply { mkdirs() }
        val file = File(dir, "$KEY_PREFIX${UUID.randomUUID()}")

        file.createNewFile()
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
        file.writeText(KeyFiles.normalize(keyText))

        context.scope.launch {
            delay(STAGED_KEY_TTL_MS)
            file.delete()
        }
        return file
    }
}
