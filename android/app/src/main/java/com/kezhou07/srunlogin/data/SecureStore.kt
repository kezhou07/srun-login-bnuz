package com.kezhou07.srunlogin.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.kezhou07.srunlogin.net.PortalUrl
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredState(
    val portal: String = DEFAULT_PORTAL,
    val acId: String = DEFAULT_AC_ID,
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val autoLogin: Boolean = false,
    val lastIp: String = "",
) {
    companion object {
        const val DEFAULT_PORTAL = "https://172.31.8.202"
        const val DEFAULT_AC_ID = "8"
        fun defaults(): StoredState = StoredState()
    }
}

/**
 * Encrypts the whole state (including the password) with an AES-GCM key kept in
 * the Android Keystore. The SharedPreferences file only ever sees ciphertext.
 */
class SecureStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): StoredState {
        val blob = prefs.getString(KEY_STATE, null) ?: return StoredState()
        return try {
            val json = decrypt(blob)
            val obj = JSONObject(json)
            val portal = PortalUrl.normalize(obj.optString("portal"))
                ?: StoredState.DEFAULT_PORTAL
            StoredState(
                portal = portal,
                acId = obj.optString("acId").trim().ifEmpty { StoredState.DEFAULT_AC_ID },
                username = obj.optString("username"),
                password = obj.optString("password"),
                domain = obj.optString("domain"),
                autoLogin = obj.optBoolean("autoLogin", false),
                lastIp = obj.optString("lastIp").trim(),
            )
        } catch (e: Exception) {
            // A key can be invalidated (for example by a device credential
            // change). Unreadable ciphertext is useless; remove it and start
            // clean rather than crashing at startup.
            prefs.edit().remove(KEY_STATE).apply()
            StoredState()
        }
    }

    fun save(state: StoredState): Boolean {
        return try {
            val json = JSONObject()
                .put("portal", state.portal)
                .put("acId", state.acId)
                .put("username", state.username)
                .put("password", state.password)
                .put("domain", state.domain)
                .put("autoLogin", state.autoLogin)
                .put("lastIp", state.lastIp)
                .toString()
            val encrypted = encrypt(json)
            prefs.edit().putString(KEY_STATE, encrypted).commit()
        } catch (e: Exception) {
            false
        }
    }

    fun clear(): Boolean {
        return try {
            prefs.edit().remove(KEY_STATE).commit()
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val combined = Base64.decode(blob, Base64.NO_WRAP)
        if (combined.size <= IV_SIZE) throw IllegalArgumentException("bad ciphertext")
        val iv = combined.copyOfRange(0, IV_SIZE)
        val ciphertext = combined.copyOfRange(IV_SIZE, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS_NAME = "srun_secure"
        private const val KEY_STATE = "encrypted_state_v1"
        private const val KEY_ALIAS = "srun_login_aes_v1"
        private const val IV_SIZE = 12
    }
}
