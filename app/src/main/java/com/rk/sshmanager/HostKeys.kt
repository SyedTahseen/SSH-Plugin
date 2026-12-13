package com.rk.sshmanager

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import com.rk.extension.ExtensionSettings
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject

/** A server key that the user has not trusted yet. */
data class SeenHostKey(val host: String, val key: String, val fingerprint: String, val changed: Boolean)

/** Trust-on-first-use store for SFTP host keys. */
object HostKeys {
    private const val KEY = "sftp_host_keys_v1"

    private var settings: ExtensionSettings? = null

    fun init(value: ExtensionSettings) {
        settings = value
    }

    fun release() {
        settings = null
    }

    private fun all(): JSONObject {
        val raw = settings?.getString(KEY, "{}") ?: "{}"
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    @Synchronized
    fun trust(seen: SeenHostKey) {
        val store = settings ?: error("SSH Manager is not loaded")
        store.putString(KEY, all().put(seen.host, seen.key).toString())
    }

    /** One repository per connection attempt, so [rejected] always belongs to that attempt. */
    class Repository : HostKeyRepository {
        var rejected: SeenHostKey? = null
            private set

        override fun check(host: String, key: ByteArray): Int {
            val encoded = Base64.getEncoder().encodeToString(key)
            val known = all().optString(host)
            if (known == encoded) return HostKeyRepository.OK

            val hash = MessageDigest.getInstance("SHA-256").digest(key)
            val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
            val changed = known.isNotEmpty()
            rejected = SeenHostKey(host, encoded, fingerprint, changed)
            return if (changed) HostKeyRepository.CHANGED else HostKeyRepository.NOT_INCLUDED
        }

        override fun add(hostkey: HostKey, ui: UserInfo?) {}

        override fun remove(host: String?, type: String?) {}

        override fun remove(host: String?, type: String?, key: ByteArray?) {}

        override fun getKnownHostsRepositoryID(): String = "xed-ssh-manager"

        override fun getHostKey(): Array<HostKey> = emptyArray()

        override fun getHostKey(host: String?, type: String?): Array<HostKey> {
            if (host == null) return emptyArray()
            val known = all().optString(host)
            if (known.isEmpty()) return emptyArray()
            val key = runCatching { HostKey(host, Base64.getDecoder().decode(known)) }.getOrNull()
            return if (key != null && (type == null || key.type == type)) arrayOf(key) else emptyArray()
        }
    }
}
