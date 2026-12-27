package com.example.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

const val DEFAULT_PIN_ITERATIONS = 100_000
private const val SALT_BYTES = 16
private const val KEY_LENGTH_BITS = 256
private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
private const val MIN_PASSPHRASE_LENGTH = 8
private const val MAX_PASSPHRASE_LENGTH = 128
private val FOUR_DIGIT_PIN_REGEX = Regex("^\\d{4}$")

data class HashedPin(
    val hashBase64: String,
    val saltBase64: String,
    val iterations: Int
)

object PinHasher {
    private val secureRandom = SecureRandom()

    fun isValidPinFormat(pin: String): Boolean = FOUR_DIGIT_PIN_REGEX.matches(pin)

    fun isValidPassphraseFormat(passphrase: String): Boolean =
        passphrase.length in MIN_PASSPHRASE_LENGTH..MAX_PASSPHRASE_LENGTH

    fun hashPin(pin: String, iterations: Int = DEFAULT_PIN_ITERATIONS): HashedPin {
        require(isValidPinFormat(pin)) { "PIN must be exactly 4 digits." }
        return hashSecret(pin, iterations)
    }

    fun verifyPin(
        candidatePin: String,
        expectedHashBase64: String,
        saltBase64: String,
        iterations: Int
    ): Boolean {
        if (!isValidPinFormat(candidatePin)) return false
        return verifySecret(candidatePin, expectedHashBase64, saltBase64, iterations)
    }

    fun hashPassphrase(passphrase: String, iterations: Int = DEFAULT_PIN_ITERATIONS): HashedPin {
        require(isValidPassphraseFormat(passphrase)) {
            "Password must be between $MIN_PASSPHRASE_LENGTH and $MAX_PASSPHRASE_LENGTH characters."
        }
        return hashSecret(passphrase, iterations)
    }

    fun verifyPassphrase(
        candidatePassphrase: String,
        expectedHashBase64: String,
        saltBase64: String,
        iterations: Int
    ): Boolean {
        if (!isValidPassphraseFormat(candidatePassphrase)) return false
        return verifySecret(candidatePassphrase, expectedHashBase64, saltBase64, iterations)
    }

    private fun hashSecret(secret: String, iterations: Int): HashedPin {
        val safeIterations = iterations.coerceIn(100_000, 500_000)
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = derive(secret.toCharArray(), salt, safeIterations)
        return HashedPin(
            hashBase64 = Base64.encodeToString(derived, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            iterations = safeIterations
        )
    }

    private fun verifySecret(
        candidate: String,
        expectedHashBase64: String,
        saltBase64: String,
        iterations: Int
    ): Boolean {
        if (expectedHashBase64.isBlank() || saltBase64.isBlank()) return false
        if (iterations !in 100_000..500_000) return false
        return runCatching {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            if (salt.isEmpty() || expected.isEmpty()) return false
            val actual = derive(candidate.toCharArray(), salt, iterations)
            MessageDigest.isEqual(actual, expected)
        }.getOrDefault(false)
    }

    private fun derive(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}
