package com.rk.sshmanager

import com.rk.file.sandboxDir
import com.rk.file.sandboxHomeDir
import java.io.File

object KeyFiles {
    private const val MAX_KEY_BYTES = 64 * 1024

    fun read(path: String): String? {
        if (path.isBlank()) return null
        val home = sandboxHomeDir()
        val prefix = listOf("~/", "\$HOME/", "/root/", "/home/").firstOrNull { path.startsWith(it) }
        val candidates =
            when {
                prefix != null -> listOf(File(home, path.removePrefix(prefix)))
                path.startsWith("/") -> listOf(File(sandboxDir(), path), File(path))
                else -> listOf(File(home, path))
            }
        return runCatching {
                candidates
                    .firstOrNull { it.isFile && it.length() <= MAX_KEY_BYTES }
                    ?.readText()
                    ?.takeIf { "PRIVATE KEY" in it }
            }
            .getOrNull()
    }
}
