package com.rk.sshmanager

import androidx.compose.runtime.mutableStateListOf
import com.rk.extension.ExtensionContext
import com.rk.extension.ExtensionSettings
import org.json.JSONArray
import org.json.JSONObject

object ServerStore {
    private const val KEY = "servers_v1"

    val servers = mutableStateListOf<SshServer>()

    private var settings: ExtensionSettings? = null
    private var owner: ExtensionContext? = null

    fun init(context: ExtensionContext) {
        owner = context
        settings = context.settings
        reload()
    }

    fun reload() {
        val store = settings ?: return
        runCatching {
            val raw = store.getString(KEY, "[]") ?: "[]"
            var lost = false
            val loaded = parse(raw) { lost = true }
            servers.clear()
            servers.addAll(loaded.map(::withKeyCopy))

            val complete = !lost && loaded.size == JSONArray(raw).length()
            if (complete && serialize(servers) != raw) persist(servers)
        }
            .onFailure { owner?.logError("Could not load the saved servers: ${it.message}") }
    }

    private fun withKeyCopy(server: SshServer): SshServer {
        if (server.auth != AuthType.KEY || server.keyText.isNotBlank()) return server.copy(keyFileCopy = "")
        return server.copy(keyFileCopy = KeyFiles.read(server.keyPath) ?: server.keyFileCopy)
    }

    fun release() {
        servers.clear()
        settings = null
        owner = null
    }

    fun get(id: String): SshServer? = servers.firstOrNull { it.id == id }

    fun nameTaken(name: String, exceptId: String?): Boolean =
        servers.any { it.name.equals(name, ignoreCase = true) && it.id != exceptId }

    fun allTags(): List<String> =
        servers.flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    fun upsert(edited: SshServer) {
        val old = get(edited.id)?.takeIf { it.keyPath == edited.keyPath }
        val server = withKeyCopy(edited.copy(keyFileCopy = old?.keyFileCopy.orEmpty()))

        val updated = servers.toMutableList()
        val index = updated.indexOfFirst { it.id == server.id }
        if (index >= 0) updated[index] = server else updated.add(server)

        persist(updated)

        if (index >= 0) servers[index] = server else servers.add(server)
    }

    fun move(id: String, targetId: String) {
        val updated = servers.toMutableList()
        val from = updated.indexOfFirst { it.id == id }
        val to = updated.indexOfFirst { it.id == targetId }
        if (from < 0 || to < 0 || from == to) return
        updated.add(to, updated.removeAt(from))

        persist(updated)

        servers.add(to, servers.removeAt(from))
    }

    fun delete(id: String) {
        val updated = servers.filterNot { it.id == id }
        persist(updated)
        servers.removeAll { it.id == id }
    }

    private fun persist(list: List<SshServer>) {
        val store = settings ?: error("SSH Manager is not loaded")
        store.putString(KEY, serialize(list))
    }

    private fun serialize(list: List<SshServer>): String {
        val array = JSONArray()
        list.forEach { s ->
            array.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("host", s.host)
                    put("port", s.port)
                    put("username", s.username)
                    put("auth", s.auth.name)
                    put("keyPath", s.keyPath)
                    put("password", s.password)
                    put("keyText", s.keyText)
                    put("passphrase", s.passphrase)
                    put("keyFileCopy", s.keyFileCopy)
                    put("tags", JSONArray(s.tags))
                }
            )
        }
        return array.toString()
    }

    private fun parse(json: String, onLost: () -> Unit): List<SshServer> {
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { i ->
            runCatching {
                    val o = array.getJSONObject(i)

                    fun secret(name: String, oldName: String): String {
                        val old = o.optString(oldName)
                        if (old.isEmpty()) return o.optString(name)
                        return Vault.decrypt(old) ?: "".also { onLost() }
                    }

                    SshServer(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        host = o.getString("host"),
                        port = o.optInt("port", 22),
                        username = o.getString("username"),
                        auth = runCatching { AuthType.valueOf(o.optString("auth")) }.getOrDefault(AuthType.PASSWORD),
                        keyPath = o.optString("keyPath"),
                        password = secret("password", "passwordEnc"),
                        keyText = secret("keyText", "keyEnc"),
                        passphrase = secret("passphrase", "passphraseEnc"),
                        keyFileCopy = o.optString("keyFileCopy"),
                        tags =
                            o.optJSONArray("tags")
                                ?.let { list -> (0 until list.length()).map { list.getString(it) } }
                                .orEmpty(),
                    )
                }
                .getOrNull()
        }
    }
}
