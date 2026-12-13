package com.rk.sshmanager

import com.rk.file.sandboxDir
import com.rk.file.sandboxHomeDir
import java.io.File

object KeyFiles {
    const val MAX_KEY_BYTES = 64 * 1024

    /** Line endings and surrounding blanks differ between key files, and OpenSSH and JSch both want a clean block. */
    fun normalize(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n"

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
