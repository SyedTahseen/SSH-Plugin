package com.rk.sshmanager

import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Reads secrets that older versions of this plugin stored encrypted with the Android Keystore. New data is no longer
 * encrypted this way, because a Keystore key cannot be restored from a Xed backup. [ServerStore] rewrites old entries
 * the first time it loads them.
 */
internal object Vault {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "xed_ssh_manager_vault_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    fun decrypt(token: String): String? =
        runCatching {
                val key =
                    KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey
                        ?: return null
                val (iv, data) = token.split(":", limit = 2)
                val b64 = Base64.getDecoder()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, b64.decode(iv)))
                String(cipher.doFinal(b64.decode(data)), Charsets.UTF_8)
            }
            .getOrNull()
}
