package com.rk.sshmanager

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import com.rk.components.XedDropdownMenuItem
import com.rk.extension.AppResources
import com.rk.extension.ExtensionContext
import com.rk.icons.Icon as XedIconType

/**
 * Looks up Xed-Editor's own strings and drawables by name, so the plugin follows the app's language, icon set and
 * wording. Every lookup has a fallback, so the plugin still works on a Xed build that renamed or removed a resource.
 */
internal object HostRes {
    private var res: AppResources? = null

    fun init(context: ExtensionContext) {
        res = context.appResources
    }

    fun release() {
        res = null
    }

    fun string(name: String, fallback: String): String = runCatching { res?.getString(name) }.getOrNull() ?: fallback

    /** A host string that contains `%s` / `%d` placeholders. */
    fun format(name: String, fallback: String, vararg args: Any?): String =
        runCatching { String.format(string(name, fallback), *args) }.getOrElse { String.format(fallback, *args) }

    fun drawableId(name: String): Int? = runCatching { res?.getDrawableId(name) }.getOrNull()
}

/** Xed strings used by this plugin. Anything Xed does not have stays in the plugin as plain English. */
internal object S {
    val cancel get() = HostRes.string("cancel", "Cancel")
    val ok get() = HostRes.string("ok", "OK")
    val delete get() = HostRes.string("delete", "Delete")
    val rename get() = HostRes.string("rename", "Rename")
    val save get() = HostRes.string("save", "Save")
    val copy get() = HostRes.string("copy", "Copy")
    val cut get() = HostRes.string("cut", "Cut")
    val paste get() = HostRes.string("paste", "Paste")
    val download get() = HostRes.string("download", "Download")
    val close get() = HostRes.string("close", "Close")
    val reload get() = HostRes.string("refresh", "Reload")
    val retry get() = HostRes.string("retry", "Retry")
    val more get() = HostRes.string("more", "More")
    val name get() = HostRes.string("name", "Name")
    val path get() = HostRes.string("path", "Path")
    val username get() = HostRes.string("username", "Username")
    val password get() = HostRes.string("password", "Password")
    val permissions get() = HostRes.string("permissions", "Permissions")
    val newFile get() = HostRes.string("new_file", "New file")
    val newFolder get() = HostRes.string("new_folder", "New folder")
    val selectAll get() = HostRes.string("select_all", "Select all")
    val showHidden get() = HostRes.string("show_hidden_files", "Show hidden files")
    val sortName get() = HostRes.string("sort_by_name", "Sort by name")
    val sortSize get() = HostRes.string("sort_by_size", "Sort by size")
    val sortDate get() = HostRes.string("sort_by_date", "Sort by date")
    val warning get() = HostRes.string("warning", "Warning")
    val overwrite get() = HostRes.string("overwrite", "Overwrite")
    val replace get() = HostRes.string("replace", "Replace")
    val nameEmpty get() = HostRes.string("name_empty_err", "Name cannot be empty")
    val invalidPort get() = HostRes.string("invalid_port", "Invalid port")
    val invalidAddress get() = HostRes.string("invalid_address", "Invalid address")
    val invalidCharacters get() = HostRes.string("invalid_characters", "Invalid characters")
    val empty get() = HostRes.string("empty_err", "Nothing to see here … yet.")

    fun askDeleteOne(name: String) =
        HostRes.format("ask_deletion_one", "Are you sure you want to permanently delete '%s'?", name)

    fun askDeleteMany(count: Int) =
        HostRes.format("ask_deletion_many", "Are you sure you want to permanently delete %d files?", count)
}

/** A Xed drawable by name, or [fallback] when this Xed build does not have it. */
@Composable
internal fun hostPainter(name: String, fallback: ImageVector): Painter {
    val id = HostRes.drawableId(name)
    return if (id != null) painterResource(id) else rememberVectorPainter(fallback)
}

@Composable
internal fun HostIcon(
    name: String,
    fallback: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = LocalContentColor.current,
) {
    Icon(
        painter = hostPainter(name, fallback),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint,
    )
}

/** For command palette and toolbar entries. */
internal fun hostCommandIcon(name: String, fallback: ImageVector): XedIconType =
    HostRes.drawableId(name)?.let { XedIconType.ResourceIcon(it) } ?: XedIconType.VectorIcon(fallback)

/** The one confirmation dialog of this plugin. [destructive] colours the confirm button like a delete action. */
@Composable
internal fun ConfirmDialog(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = S.cancel,
    destructive: Boolean = false,
    onCancel: () -> Unit = onDismiss,
    text: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text,
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors =
                    if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    else ButtonDefaults.textButtonColors(),
            ) {
                Text(confirmText)
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(dismissText) } },
    )
}

/** A Xed dropdown item that closes its menu before running [action]. */
@Composable
internal fun MenuItem(label: String, closeMenu: () -> Unit, icon: ImageVector? = null, action: () -> Unit) {
    XedDropdownMenuItem(
        text = { Text(label) },
        leadingIcon = icon?.let { { Icon(it, contentDescription = null) } },
        onClick = {
            closeMenu()
            action()
        },
    )
}
