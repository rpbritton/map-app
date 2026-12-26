package com.rpbritton.mapapp.core.data.overlay

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** In-memory cookie store used by tests and previews. */
class InMemoryCookieStore : CookieStore {
    private val cookies = HashMap<String, String>()

    override fun cookieFor(domain: String): String? = cookies[domain]

    override fun save(domain: String, cookieHeader: String) {
        cookies[domain] = cookieHeader
    }

    override fun clear(domain: String) {
        cookies.remove(domain)
    }
}

/**
 * Encrypts provider session cookies with an Android Keystore AES-GCM key before writing them to
 * SharedPreferences. The key never leaves the Keystore; values are stored as base64(iv || cipher).
 */
class KeystoreCookieStore(context: Context) : CookieStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    override fun cookieFor(domain: String): String? {
        val stored = prefs.getString(prefKey(domain), null) ?: return null
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            require(raw.size > GCM_IV_BYTES)
            val iv = raw.copyOfRange(0, GCM_IV_BYTES)
            val cipherText = raw.copyOfRange(GCM_IV_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    override fun save(domain: String, cookieHeader: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(cookieHeader.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        prefs.edit().putString(prefKey(domain), Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }

    @Synchronized
    override fun clear(domain: String) {
        prefs.edit().remove(prefKey(domain)).apply()
    }

    private fun prefKey(domain: String): String = "cookie_${domain.lowercase()}"

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "overlay_session"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "mapapp_overlay_cookies"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}
