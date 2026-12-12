package com.rk.sshmanager

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.rk.extension.ExtensionContext
import com.rk.extension.api.ExtensionScreen
import com.rk.theme.XedTheme
import java.util.UUID

class ServerEditorScreen(private val context: ExtensionContext, private val serverId: String?) : ExtensionScreen() {

    private var keyPicker: ActivityResultLauncher<Array<String>>? = null

    private var importedKey by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        host.enableEdgeToEdge()

        keyPicker =
            registerForActivityResult(
                ActivityResultContracts.OpenDocument(),
                ActivityResultCallback<Uri?> { uri -> if (uri != null) importKey(uri) },
            )

        setContent { XedTheme { Surface(modifier = Modifier.fillMaxSize()) { Form() } } }
    }

    private fun importKey(uri: Uri) {
        runCatching {
                val bytes =
                    host.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open the file")
                require(bytes.size <= MAX_KEY_BYTES) { "That file is too large to be a private key" }
                String(bytes, Charsets.UTF_8)
            }
            .onSuccess { text ->
                if ("PRIVATE KEY" in text) {
                    importedKey = text
                } else {
                    Toast.makeText(host, "That does not look like a private key", Toast.LENGTH_LONG).show()
                }
            }
            .onFailure { Toast.makeText(host, it.message ?: "Could not read the file", Toast.LENGTH_LONG).show() }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Form() {
        val existing = remember { serverId?.let { ServerStore.get(it) } }

        var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
        var hostName by rememberSaveable { mutableStateOf(existing?.host ?: "") }
        var port by rememberSaveable { mutableStateOf((existing?.port ?: 22).toString()) }
        var username by rememberSaveable { mutableStateOf(existing?.username ?: "") }
        var auth by rememberSaveable { mutableStateOf(existing?.auth ?: AuthType.PASSWORD) }
        var password by rememberSaveable { mutableStateOf(existing?.password ?: "") }
        var keyText by rememberSaveable { mutableStateOf(existing?.keyText ?: "") }
        var keyPath by rememberSaveable { mutableStateOf(existing?.keyPath ?: "") }
        var passphrase by rememberSaveable { mutableStateOf(existing?.passphrase ?: "") }
        var showSecrets by rememberSaveable { mutableStateOf(false) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }

        LaunchedEffect(importedKey) {
            importedKey?.let {
                keyText = it
                importedKey = null
            }
        }

        fun save() {
            val trimmedName = name.trim()
            val trimmedHost = hostName.trim()
            val trimmedUser = username.trim()
            val portNumber = port.trim().toIntOrNull()

            error =
                when {
                    trimmedName.isEmpty() -> "Give the server a name."
                    ServerStore.nameTaken(trimmedName, existing?.id) -> "Another server already uses that name."
                    trimmedHost.isEmpty() -> "Enter a host name or IP address."
                    trimmedHost.any { it.isWhitespace() } || trimmedHost.startsWith("-") -> "That host is not valid."
                    portNumber == null || portNumber !in 1..65535 -> "Port must be between 1 and 65535."
                    trimmedUser.isEmpty() -> "Enter a user name."
                    trimmedUser.any { it.isWhitespace() } || trimmedUser.startsWith("-") -> "That user name is not valid."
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
                )

            runCatching { ServerStore.upsert(server) }
                .onSuccess { finish() }
                .onFailure { error = "Could not save: ${it.message}" }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (existing == null) "Add server" else "Edit server") },
                    navigationIcon = {
                        IconButton(onClick = { finish() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = { TextButton(onClick = { save() }) { Text("Save") } },
                )
            }
        ) { padding ->
            Column(
                modifier =
                    Modifier.padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Field(name, { name = it }, "Name", placeholder = "My VPS", capitalize = true)
                Field(hostName, { hostName = it }, "Host", placeholder = "example.com or 192.168.1.10", uri = true)
                Field(port, { port = it }, "Port", number = true)
                Field(username, { username = it }, "User", placeholder = "root")

                Text("Authentication", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = auth == AuthType.PASSWORD,
                        onClick = { auth = AuthType.PASSWORD },
                        label = { Text("Password") },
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
                        label = "Password",
                        supporting = "Leave empty to be asked every time you connect.",
                        visible = showSecrets,
                        onToggle = { showSecrets = !showSecrets },
                    )
                } else {
                    OutlinedButton(onClick = { keyPicker?.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import key file")
                    }
                    OutlinedTextField(
                        value = keyText,
                        onValueChange = { keyText = it },
                        label = { Text("Private key") },
                        placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                        supportingText = { Text("Import a file or paste it here. Stored encrypted on this device.") },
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

                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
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

    private companion object {
        const val MAX_KEY_BYTES = 64 * 1024
    }
}
