package com.rk.sshmanager

import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.rk.components.compose.preferences.base.PreferenceGroup
import com.rk.components.compose.preferences.base.PreferenceLayout
import com.rk.extension.ExtensionContext
import com.rk.theme.XedTheme
import com.rk.utils.toast
import java.util.UUID

class ServerEditorScreen(private val context: ExtensionContext, private val serverId: String?) : SshScreen() {
    private var keyPicker: ActivityResultLauncher<Array<String>>? = null

    private var importedKey by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServerStore.reload()

        keyPicker =
            registerForActivityResult(
                ActivityResultContracts.OpenDocument(),
                ActivityResultCallback<Uri?> { uri -> if (uri != null) importKey(uri) },
            )

        setContent { XedTheme { Form() } }
    }

    private fun importKey(uri: Uri) {
        runCatching {
                val bytes =
                    host.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open the file")
                require(bytes.size <= KeyFiles.MAX_KEY_BYTES) { "That file is too large to be a private key" }
                String(bytes, Charsets.UTF_8)
            }
            .onSuccess { text ->
                if ("PRIVATE KEY" in text) {
                    importedKey = text
                } else {
                    toast("That does not look like a private key")
                }
            }
            .onFailure { toast(it.message ?: "Could not read the file") }
    }

    @Composable
    private fun Form() {
        val existing = remember { serverId?.let { ServerStore.get(it) } }

        var name by remember { mutableStateOf(existing?.name ?: "") }
        var hostName by remember { mutableStateOf(existing?.host ?: "") }
        var port by remember { mutableStateOf((existing?.port ?: 22).toString()) }
        var username by remember { mutableStateOf(existing?.username ?: "") }
        var auth by remember { mutableStateOf(existing?.auth ?: AuthType.PASSWORD) }
        var password by remember { mutableStateOf(existing?.password ?: "") }
        var keyText by remember { mutableStateOf(existing?.keyText ?: "") }
        var keyPath by remember { mutableStateOf(existing?.keyPath ?: "") }
        var passphrase by remember { mutableStateOf(existing?.passphrase ?: "") }
        var tags by remember { mutableStateOf(existing?.tags ?: emptyList()) }
        var newTag by remember { mutableStateOf("") }
        var showSecrets by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(importedKey) {
            importedKey?.let {
                keyText = it
                importedKey = null
            }
        }

        fun addTags() {
            val typed =
                newTag
                    .split(',')
                    .map { it.trim().removePrefix("#").trim() }
                    .filter { it.isNotEmpty() }
            tags = (tags + typed).distinctBy { it.lowercase() }
            newTag = ""
        }

        fun save() {
            addTags()

            val trimmedName = name.trim()
            val trimmedHost = hostName.trim()
            val trimmedUser = username.trim()
            val portNumber = port.trim().toIntOrNull()

            error =
                when {
                    trimmedName.isEmpty() -> S.nameEmpty
                    ServerStore.nameTaken(trimmedName, existing?.id) -> "Another server already uses that name."
                    trimmedHost.isEmpty() -> S.invalidAddress
                    trimmedHost.any { it.isWhitespace() || it == '@' } || trimmedHost.startsWith("-") ->
                        S.invalidAddress
                    portNumber == null || portNumber !in 1..65535 -> S.invalidPort
                    trimmedUser.isEmpty() -> "Enter a user name."
                    trimmedUser.any { it.isWhitespace() } || trimmedUser.startsWith("-") -> S.invalidCharacters
                    auth == AuthType.KEY && keyText.isBlank() && keyPath.isBlank() ->
                        "Import or paste a private key, or give the path of one."
                    auth == AuthType.KEY && keyText.isNotBlank() && "PRIVATE KEY" !in keyText ->
                        "That does not look like a private key."
                    else -> null
                }
            if (error != null || portNumber == null) return

            val server =
                SshServer(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = trimmedName,
                    host = trimmedHost,
                    port = portNumber,
                    username = trimmedUser,
                    auth = auth,
                    password = if (auth == AuthType.PASSWORD) password else "",
                    keyText = if (auth == AuthType.KEY) keyText else "",
                    keyPath = if (auth == AuthType.KEY) keyPath.trim() else "",
                    passphrase = if (auth == AuthType.KEY) passphrase else "",
                    tags = tags,
                )

            runCatching { ServerStore.upsert(server) }
                .onSuccess { finish() }
                .onFailure { error = "Could not save: ${it.message}" }
        }

        PreferenceLayout(
            label = if (existing == null) "Add server" else "Edit server",
            actions = { TextButton(onClick = { save() }) { Text(S.save) } },
        ) {
            PreferenceGroup(heading = "Server") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Field(name, { name = it }, S.name, placeholder = "My VPS", capitalize = true)
                    Field(hostName, { hostName = it }, "Host", placeholder = "example.com or 192.168.1.10", uri = true)
                    Field(port, { port = it }, HostRes.string("port_number", "Port"), number = true)
                    Field(username, { username = it }, S.username, placeholder = "root")
                }
            }

            PreferenceGroup(heading = "Tags") {
                TagPicker(
                    tags = tags,
                    onRemove = { tag -> tags = tags - tag },
                    newTag = newTag,
                    onNewTagChange = { newTag = it },
                    onAdd = { addTags() },
                )
            }

            PreferenceGroup(heading = "Authentication") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = auth == AuthType.PASSWORD,
                            onClick = { auth = AuthType.PASSWORD },
                            label = { Text(S.password) },
                        )
                        FilterChip(
                            selected = auth == AuthType.KEY,
                            onClick = { auth = AuthType.KEY },
                            label = { Text("Private key") },
                        )
                    }

                    if (auth == AuthType.PASSWORD) {
                        SecretField(
                            value = password,
                            onChange = { password = it },
                            label = S.password,
                            supporting = "Leave empty to be asked every time you connect.",
                            visible = showSecrets,
                            onToggle = { showSecrets = !showSecrets },
                        )
                    } else {
                        OutlinedButton(
                            onClick = { keyPicker?.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Import key file")
                        }
                        OutlinedTextField(
                            value = keyText,
                            onValueChange = { keyText = it },
                            label = { Text("Private key") },
                            placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                            supportingText = { Text("Import a file or paste it here. It is saved with your other server details in Xed's settings.") },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            minLines = 4,
                            maxLines = 8,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Field(
                            keyPath,
                            { keyPath = it },
                            "…or path of a key inside the terminal",
                            placeholder = "~/.ssh/id_ed25519",
                            enabled = keyText.isBlank(),
                        )
                        SecretField(
                            value = passphrase,
                            onChange = { passphrase = it },
                            label = "Key passphrase (optional)",
                            supporting = null,
                            visible = showSecrets,
                            onToggle = { showSecrets = !showSecrets },
                        )
                    }
                }
            }

            error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun TagPicker(
        tags: List<String>,
        onRemove: (String) -> Unit,
        newTag: String,
        onNewTagChange: (String) -> Unit,
        onAdd: () -> Unit,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag ->
                        InputChip(
                            selected = false,
                            onClick = { onRemove(tag) },
                            label = { Text(tag) },
                            shape = CircleShape,
                            trailingIcon = {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Remove $tag",
                                    modifier = Modifier.size(InputChipDefaults.IconSize),
                                )
                            },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = newTag,
                onValueChange = onNewTagChange,
                label = { Text("New tag") },
                placeholder = { Text("production, web") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                trailingIcon = {
                    TextButton(onClick = onAdd, enabled = newTag.isNotBlank()) {
                        Text(HostRes.string("add", "Add"))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    @Composable
    private fun Field(
        value: String,
        onChange: (String) -> Unit,
        label: String,
        placeholder: String? = null,
        uri: Boolean = false,
        number: Boolean = false,
        capitalize: Boolean = false,
        enabled: Boolean = true,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            singleLine = true,
            enabled = enabled,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = if (capitalize) KeyboardCapitalization.Words else KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType =
                        when {
                            number -> KeyboardType.Number
                            uri -> KeyboardType.Uri
                            else -> KeyboardType.Text
                        },
                ),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    @Composable
    private fun SecretField(
        value: String,
        onChange: (String) -> Unit,
        label: String,
        supporting: String?,
        visible: Boolean,
        onToggle: () -> Unit,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            supportingText = supporting?.let { { Text(it) } },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (visible) KeyboardType.Text else KeyboardType.Password,
                    autoCorrectEnabled = false,
                ),
            trailingIcon = { TextButton(onClick = onToggle) { Text(if (visible) "Hide" else "Show") } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
