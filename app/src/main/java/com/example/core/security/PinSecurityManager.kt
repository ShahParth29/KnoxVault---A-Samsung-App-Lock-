package com.example.core.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic PIN verifier using PBKDF2-HMAC-SHA256 with per-credential random 256-bit salt
 * and constant-time equality verification. Never stores or logs plaintext PINs.
 */
object PinSecurityManager {
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 32
    private const val MIN_PIN_LENGTH = 6
    private const val MAX_PIN_LENGTH = 16
    const val MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT = 5

    data class PinValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    data class DerivedPinHash(
        val saltBase64: String,
        val hashBase64: String,
        val iterations: Int = ITERATIONS
    ) {
        fun serialize(): String = "$iterations:$saltBase64:$hashBase64"

        companion object {
            fun deserialize(serialized: String): DerivedPinHash? {
                val parts = serialized.split(":")
                if (parts.size != 3) return null
                val iter = parts[0].toIntOrNull() ?: return null
                if (iter < 10_000 || parts[1].isBlank() || parts[2].isBlank()) return null
                return DerivedPinHash(saltBase64 = parts[1], hashBase64 = parts[2], iterations = iter)
            }
        }
    }

    fun validatePinStrength(pin: String): PinValidationResult {
        if (pin.length < MIN_PIN_LENGTH) {
            return PinValidationResult(false, "PIN must be at least $MIN_PIN_LENGTH digits.")
        }
        if (pin.length > MAX_PIN_LENGTH) {
            return PinValidationResult(false, "PIN cannot exceed $MAX_PIN_LENGTH digits.")
        }
        if (!pin.all { it.isDigit() }) {
            return PinValidationResult(false, "PIN must contain numeric digits only.")
        }
        if (pin.toSet().size <= 1) {
            return PinValidationResult(false, "Avoid repeating a single digit (e.g. 000000).")
        }
        val ascending = "01234567890123456789"
        val descending = "98765432109876543210"
        if (ascending.contains(pin) || descending.contains(pin)) {
            return PinValidationResult(false, "Avoid simple sequential PINs (e.g. 123456).")
        }
        return PinValidationResult(true)
    }

    fun derivePinHash(pin: CharArray): DerivedPinHash {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val hash = pbkdf2(pin, salt, ITERATIONS)
        return DerivedPinHash(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            iterations = ITERATIONS
        )
    }

    fun verifyPin(candidatePin: CharArray, stored: DerivedPinHash): Boolean {
        return try {
            val salt = Base64.decode(stored.saltBase64, Base64.NO_WRAP)
            val expectedHash = Base64.decode(stored.hashBase64, Base64.NO_WRAP)
            val actualHash = pbkdf2(candidatePin, salt, stored.iterations)
            MessageDigest.isEqual(expectedHash, actualHash)
        } catch (_: Exception) {
            false
        } finally {
            candidatePin.fill('\u0000')
        }
    }

    /**
     * Exponential cooldown duration after repeated authentication failures.
     */
    fun computeLockoutDurationMillis(failedAttempts: Int): Long {
        if (failedAttempts < MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT) return 0L
        val exponent = (failedAttempts - MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT).coerceAtMost(5)
        return 30_000L * (1L shl exponent) // 30s, 60s, 120s, 240s, 480s, 960s
    }

    private fun pbkdf2(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
