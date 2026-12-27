package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.AppPath
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "xmarkets_dev_vault_aes_v1"
private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_LENGTH_BITS = 128
private const val PREFS_NAME = "xmarkets_encrypted_vault"

data class DeveloperCredentials(
    val consumerKey: String = "",
    val consumerSecret: String = "",
    val passkey: String = "",
    val bearerToken: String = "",
    val iotApiKey: String = "",
    val iotMsisdn: String = ""
) {
    val hasAnyValue: Boolean
        get() = consumerKey.isNotEmpty() ||
            consumerSecret.isNotEmpty() ||
            passkey.isNotEmpty() ||
            bearerToken.isNotEmpty() ||
            iotApiKey.isNotEmpty() ||
            iotMsisdn.isNotEmpty()
}

data class LocalSecurityState(
    val failedPinAttempts: Int = 0,
    val failedCaptchaAttempts: Int = 0,
    val captchaRequired: Boolean = false,
    val captchaReason: String = "",
    val lockoutUntilMillis: Long = 0L,
    val lockoutReason: String = "",
    val recentTransferTimestamps: List<Long> = emptyList(),
    val cachedPinHash: String = "",
    val cachedPinSalt: String = "",
    val cachedPinIterations: Int = DEFAULT_PIN_ITERATIONS,
    val cachedAppPath: String = AppPath.UNSET.wireName
) {
    val hasCachedPin: Boolean get() = cachedPinHash.isNotBlank() && cachedPinSalt.isNotBlank()
}

/**
 * Encrypts per-user developer Daraja credentials and security-gate counters at rest using
 * AES-256-GCM backed by Android Keystore.
 *
 * Intentionally NOT cleared on Google sign-out so developer keys survive app exits, device
 * restarts, and logout/login cycles until the user explicitly taps "Clear Details".
 */
class DeveloperKeyVault(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun loadCredentials(uid: String): DeveloperCredentials {
        if (uid.isBlank()) return DeveloperCredentials()
        val plaintext = readDecrypted("vault_$uid") ?: return DeveloperCredentials()
        return runCatching {
            val json = JSONObject(plaintext)
            DeveloperCredentials(
                consumerKey = json.optString("consumerKey", ""),
                consumerSecret = json.optString("consumerSecret", ""),
                passkey = json.optString("passkey", ""),
                bearerToken = json.optString("bearerToken", ""),
                iotApiKey = json.optString("iotApiKey", ""),
                iotMsisdn = json.optString("iotMsisdn", "")
            )
        }.getOrDefault(DeveloperCredentials())
    }

    fun saveCredentials(uid: String, creds: DeveloperCredentials): Boolean {
        if (uid.isBlank()) return false
        val json = JSONObject().apply {
            put("consumerKey", creds.consumerKey)
            put("consumerSecret", creds.consumerSecret)
            put("passkey", creds.passkey)
            put("bearerToken", creds.bearerToken)
            put("iotApiKey", creds.iotApiKey)
            put("iotMsisdn", creds.iotMsisdn)
        }.toString()
        return writeEncrypted("vault_$uid", json)
    }

    fun clearCredentials(uid: String) {
        if (uid.isBlank()) return
        synchronized(lock) {
            prefs.edit().remove("vault_$uid").apply()
        }
    }

    fun loadSecurityState(uid: String): LocalSecurityState {
        if (uid.isBlank()) return LocalSecurityState()
        val plaintext = readDecrypted("sec_state_$uid") ?: return LocalSecurityState()
        return runCatching {
            val json = JSONObject(plaintext)
            val arr = json.optJSONArray("recentTransferTimestamps") ?: JSONArray()
            val timestamps = buildList {
                for (i in 0 until arr.length()) {
                    add(arr.optLong(i, 0L))
                }
            }.filter { it > 0L }
            LocalSecurityState(
                failedPinAttempts = json.optInt("failedPinAttempts", 0).coerceAtLeast(0),
                failedCaptchaAttempts = json.optInt("failedCaptchaAttempts", 0).coerceAtLeast(0),
                captchaRequired = json.optBoolean("captchaRequired", false),
                captchaReason = json.optString("captchaReason", ""),
                lockoutUntilMillis = json.optLong("lockoutUntilMillis", 0L).coerceAtLeast(0L),
                lockoutReason = json.optString("lockoutReason", ""),
                recentTransferTimestamps = timestamps,
                cachedPinHash = json.optString("cachedPinHash", ""),
                cachedPinSalt = json.optString("cachedPinSalt", ""),
                cachedPinIterations = json.optInt("cachedPinIterations", DEFAULT_PIN_ITERATIONS),
                cachedAppPath = json.optString("cachedAppPath", AppPath.UNSET.wireName)
            )
        }.getOrDefault(LocalSecurityState())
    }

    fun saveSecurityState(uid: String, state: LocalSecurityState): Boolean {
        if (uid.isBlank()) return false
        val json = JSONObject().apply {
            put("failedPinAttempts", state.failedPinAttempts)
            put("failedCaptchaAttempts", state.failedCaptchaAttempts)
            put("captchaRequired", state.captchaRequired)
            put("captchaReason", state.captchaReason)
            put("lockoutUntilMillis", state.lockoutUntilMillis)
            put("lockoutReason", state.lockoutReason)
            put("recentTransferTimestamps", JSONArray(state.recentTransferTimestamps))
            put("cachedPinHash", state.cachedPinHash)
            put("cachedPinSalt", state.cachedPinSalt)
            put("cachedPinIterations", state.cachedPinIterations)
            put("cachedAppPath", state.cachedAppPath)
        }.toString()
        return writeEncrypted("sec_state_$uid", json)
    }

    private fun writeEncrypted(prefKey: String, plaintext: String): Boolean {
        return synchronized(lock) {
            runCatching {
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = cipher.iv
                val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
                val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) +
                    ":" +
                    Base64.encodeToString(encrypted, Base64.NO_WRAP)
                prefs.edit().putString(prefKey, encoded).apply()
                true
            }.getOrDefault(false)
        }
    }

    private fun readDecrypted(prefKey: String): String? {
        return synchronized(lock) {
            val stored = prefs.getString(prefKey, null) ?: return null
            val parts = stored.split(':')
            if (parts.size != 2) return null
            runCatching {
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            }.getOrNull()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
