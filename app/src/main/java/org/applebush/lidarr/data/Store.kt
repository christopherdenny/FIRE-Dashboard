package org.applebush.lidarr.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Connection settings. None of these touch disk in plaintext. */
data class Config(
    val baseUrl: String,
    val apiKey: String,
    val cfClientId: String = "",
    val cfClientSecret: String = "",
)

/**
 * Everything the app keeps. Connection settings are AES-256-GCM encrypted under a non-exportable
 * Android Keystore key, so a copy of the app's data folder is useless off this device.
 * Plain preferences hold only view choices.
 */
class Store(context: Context) {
    private val app = context.applicationContext
    private val enc: SharedPreferences = app.getSharedPreferences("enc", Context.MODE_PRIVATE)
    private val plain: SharedPreferences = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    fun config(): Config? {
        val url = getSecret(K_URL) ?: return null
        val key = getSecret(K_KEY) ?: return null
        return Config(url, key, getSecret(K_CF_ID) ?: "", getSecret(K_CF_SECRET) ?: "")
    }

    fun saveConfig(c: Config) {
        putSecret(K_URL, c.baseUrl)
        putSecret(K_KEY, c.apiKey)
        putSecret(K_CF_ID, c.cfClientId.ifBlank { null })
        putSecret(K_CF_SECRET, c.cfClientSecret.ifBlank { null })
    }

    fun clearAll() {
        enc.edit().clear().apply()
        plain.edit().clear().apply()
    }

    var librarySort: String?
        get() = plain.getString("library_sort", null)
        set(v) { plain.edit().putString("library_sort", v).apply() }

    // ---------------------------------------------------------------- crypto
    private fun key(): SecretKey = synchronized(LOCK) {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        gen.generateKey()
    }

    private fun putSecret(name: String, value: String?) {
        if (value == null) {
            enc.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val blob = byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        enc.edit().putString(name, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    private fun getSecret(name: String): String? {
        val b64 = enc.getString(name, null) ?: return null
        return try {
            val blob = Base64.decode(b64, Base64.NO_WRAP)
            val ivEnd = 1 + blob[0].toInt()
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(1, ivEnd)))
            String(cipher.doFinal(blob.copyOfRange(ivEnd, blob.size)), Charsets.UTF_8)
        } catch (e: Exception) {
            null   // key gone (app data restored elsewhere, lock-screen reset): treat as signed out
        }
    }

    private companion object {
        val LOCK = Any()
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "applebush_lidarr_v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val K_URL = "url"
        const val K_KEY = "api_key"
        const val K_CF_ID = "cf_id"
        const val K_CF_SECRET = "cf_secret"
    }
}
