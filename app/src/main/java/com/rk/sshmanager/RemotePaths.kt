package com.rk.sshmanager

fun literal(path: String): String = path.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?")

fun joinPath(dir: String, name: String): String = if (dir.endsWith("/")) "$dir$name" else "$dir/$name"

fun parentPath(path: String): String = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }

fun isSafeName(name: String): Boolean = name.isNotEmpty() && name != "." && name != ".." && '/' !in name

fun absolutePath(path: String, home: String): String {
    val typed = path.trim()
    val full =
        when {
            typed.isEmpty() || typed == "~" -> home
            typed.startsWith("~/") -> "$home/${typed.substring(2)}"
            typed.startsWith("/") -> typed
            else -> "$home/$typed"
        }
    val parts = ArrayDeque<String>()
    for (part in full.split('/')) {
        when (part) {
            "",
            "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts.addLast(part)
        }
    }
    return "/" + parts.joinToString("/")
}
