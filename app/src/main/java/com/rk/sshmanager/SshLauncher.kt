package com.rk.sshmanager

import android.app.Activity
import android.widget.Toast
import com.rk.extension.ExtensionContext
import java.io.File
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object SshLauncher {
    private const val SCRIPT_ASSET = "ssh_connect.sh"
    private const val STAGED_KEY_TTL_MS = 60_000L

    fun connect(context: ExtensionContext, activity: Activity, server: SshServer): Boolean =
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
                Toast.makeText(activity, "Could not start SSH: ${it.message}", Toast.LENGTH_LONG).show()
            }
            .isSuccess

    fun stateFile(context: ExtensionContext, server: SshServer): File =
        File(context.appContext.cacheDir, "ssh-manager/active-${server.id}")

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
        val dir = File(context.appContext.cacheDir, "ssh-manager").apply { mkdirs() }
        val file = File(dir, "key-${UUID.randomUUID()}")

        file.createNewFile()
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
        file.writeText(keyText.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n")

        context.scope.launch {
            delay(STAGED_KEY_TTL_MS)
            file.delete()
        }
        return file
    }
}
