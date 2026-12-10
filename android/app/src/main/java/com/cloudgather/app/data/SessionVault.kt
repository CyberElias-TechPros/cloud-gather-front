package com.cloudgather.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted preference store backed by a non-exportable Android Keystore key.
 *
 * Nothing is written in plaintext, `allowBackup=false` keeps it off cloud
 * backups, and if the Keystore entry is invalidated (device lock change,
 * factory reset, restore to a new device) the value is discarded so the user
 * simply signs in again — there is no plaintext fallback.
 */
class SessionVault(context: Context, prefsName: String = "secure_session") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val lock = Any()
    private val keyAlias = if (prefsName == "secure_session") "cloudgather.session" else "cloudgather.$prefsName"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
        }.generateKey()
    }

    fun put(name: String, value: String) = synchronized(lock) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString(name, encoded).commit()) { "Could not save secure session" }
    }

    fun get(name: String): String? = synchronized(lock) {
        val encoded = prefs.getString(name, null) ?: return@synchronized null
        try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            }
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(name).commit()
            null // Keystore invalidation requires a fresh sign-in, never plaintext fallback.
        }
    }

    fun remove(name: String) {
        synchronized(lock) { prefs.edit().remove(name).commit() }
    }

    /** Marks a token revoked without touching the rest of the vault. */
    fun clearSession() {
        remove("token")
        remove("owner")
        remove("expires_at")
    }

    fun clear() {
        synchronized(lock) { prefs.edit().clear().commit() }
    }

    val token: String? get() = get("token")
    val owner: String? get() = get("owner")
    val expiresAt: String? get() = get("expires_at")

    /** Installs a session payload from the API (`{token, expires_at, user}`). */
    fun adopt(payload: org.json.JSONObject, userId: String) {
        put("owner", userId)
        put("token", payload.optString("token"))
        payload.optString("expires_at").takeIf { it.isNotBlank() }?.let { put("expires_at", it) }
    }
}
