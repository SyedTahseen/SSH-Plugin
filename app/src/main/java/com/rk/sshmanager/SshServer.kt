package com.rk.sshmanager

import java.util.UUID

enum class AuthType {
    PASSWORD,
    KEY,
}

data class SshServer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val auth: AuthType = AuthType.PASSWORD,
    val password: String = "",
    val keyText: String = "",
    val keyPath: String = "",
    val passphrase: String = "",
    val keyFileCopy: String = "",
    val tags: List<String> = emptyList(),
) {
    val sessionId: String
        get() = "ssh: $name"

    val address: String
        get() = if (port == 22) "$username@$host" else "$username@$host:$port"
}
