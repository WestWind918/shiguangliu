package com.eventflow.couple.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredSession(
    val uid: String,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long
)

/**
 * 会话凭据存储：JSON 用 Android Keystore 里的 AES-256-GCM 密钥加密后写入私有 SharedPreferences。
 * 密钥不出 Keystore；不滥用 EncryptedSharedPreferences（已弃用）。
 */
class SecureSessionStore(context: Context) {

    private val prefs = context.getSharedPreferences("eventflow_auth", Context.MODE_PRIVATE)
    private val devicePrefs = context.getSharedPreferences("eventflow_device", Context.MODE_PRIVATE)

    fun deviceId(): String {
        val cached = devicePrefs.getString("device_id", null)
        if (!cached.isNullOrBlank()) return cached
        val created = UUID.randomUUID().toString().replace("-", "")
        devicePrefs.edit().putString("device_id", created).apply()
        return created
    }

    fun save(session: StoredSession) {
        try {
            val plain = JSONObject()
                .put("uid", session.uid)
                .put("email", session.email)
                .put("accessToken", session.accessToken)
                .put("refreshToken", session.refreshToken)
                .put("expiresAt", session.expiresAt)
                .toString()
                .toByteArray(Charsets.UTF_8)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val cipherText = cipher.doFinal(plain)
            val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(cipherText, Base64.NO_WRAP)
            prefs.edit().putString(KEY_BLOB, blob).apply()
        } catch (_: Exception) {
            // 存不进去就让用户重新登录，不把明文落盘
            prefs.edit().remove(KEY_BLOB).apply()
        }
    }

    fun load(): StoredSession? {
        val blob = prefs.getString(KEY_BLOB, null) ?: return null
        return try {
            val parts = blob.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(cipherText), Charsets.UTF_8))
            StoredSession(
                uid = json.getString("uid"),
                email = json.getString("email"),
                accessToken = json.getString("accessToken"),
                refreshToken = json.getString("refreshToken"),
                expiresAt = json.getLong("expiresAt")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY_BLOB).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "eventflow_session_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BLOB = "session_blob"
    }
}
