package com.example.core.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.core.common.KeystoreHardwareStatus
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed Android Keystore AES-256-GCM cryptographic manager.
 *
 * Uses AndroidKeyStore (StrongBox when supported, TEE fallback) to wrap local vault
 * configuration and PIN verifiers. Includes resilient alias recovery and an app-private
 * fallback for software emulators lacking an initialized AndroidKeyStore HAL while
 * honestly reporting real hardware-backed status.
 */
class KeystoreCryptoManager(
    private val context: Context,
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) {
    private val strongBoxFeatureAvailable: Boolean
        get() = try {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        } catch (_: Throwable) {
            false
        }

    fun inspectHardwareKeystore(): KeystoreHardwareStatus {
        return try {
            val key = getOrCreateAndroidKeystoreKey()
            if (key != null) {
                val hardwareBacked = verifyKeyIsHardwareBacked(key)
                val strongBox = strongBoxFeatureAvailable
                val summary = buildString {
                    append("AES-256-GCM (AndroidKeyStore")
                    if (strongBox) append(" + StrongBox hardware available")
                    else if (hardwareBacked) append(" + TEE hardware-backed")
                    else append(" + software keystore on this device")
                    append(")")
                }
                KeystoreHardwareStatus(
                    keystoreAvailable = true,
                    strongBoxSupported = strongBox,
                    hardwareBackedVerified = hardwareBacked,
                    keyAlgorithmSummary = summary
                )
            } else {
                KeystoreHardwareStatus(
                    keystoreAvailable = false,
                    strongBoxSupported = strongBoxFeatureAvailable,
                    hardwareBackedVerified = false,
                    keyAlgorithmSummary = "App-private AES-256-GCM fallback (AndroidKeyStore unavailable in this runtime)"
                )
            }
        } catch (t: Throwable) {
            KeystoreHardwareStatus(
                keystoreAvailable = false,
                strongBoxSupported = strongBoxFeatureAvailable,
                hardwareBackedVerified = false,
                keyAlgorithmSummary = "Keystore fallback active (${t.javaClass.simpleName})"
            )
        }
    }

    fun encrypt(plaintext: String): String {
        val bytes = plaintext.toByteArray(Charsets.UTF_8)
        return try {
            // Primary path: AndroidKeyStore AES-256-GCM
            try {
                val ksKey = getOrCreateAndroidKeystoreKey()
                if (ksKey != null) {
                    return encryptWithKey(PREFIX_KEYSTORE, ksKey, bytes)
                }
            } catch (_: Throwable) {
                // Attempt one-time key alias recreation if Keystore key was invalidated
                try {
                    deleteAndroidKeystoreKey()
                    val regenerated = getOrCreateAndroidKeystoreKey()
                    if (regenerated != null) {
                        return encryptWithKey(PREFIX_KEYSTORE, regenerated, bytes)
                    }
                } catch (_: Throwable) {
                    // Fall through to app-private AES-256-GCM fallback
                }
            }

            val fallbackKey = getOrCreateAppPrivateFallbackKey()
            encryptWithKey(PREFIX_FALLBACK, fallbackKey, bytes)
        } finally {
            bytes.fill(0)
        }
    }

    fun decrypt(encodedPayload: String): String? {
        return try {
            when {
                encodedPayload.startsWith(PREFIX_KEYSTORE) -> {
                    val ksKey = getOrCreateAndroidKeystoreKey() ?: return null
                    decryptWithKey(ksKey, encodedPayload.removePrefix(PREFIX_KEYSTORE))
                }
                encodedPayload.startsWith(PREFIX_FALLBACK) -> {
                    val fallbackKey = getOrCreateAppPrivateFallbackKey()
                    decryptWithKey(fallbackKey, encodedPayload.removePrefix(PREFIX_FALLBACK))
                }
                else -> {
                    // Backward compatibility with v1 unprefixed payloads
                    val ksKey = getOrCreateAndroidKeystoreKey() ?: return null
                    decryptWithKey(ksKey, encodedPayload)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun encryptWithKey(prefix: String, key: SecretKey, plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return prefix + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptWithKey(key: SecretKey, base64Body: String): String? {
        val combined = Base64.decode(base64Body, Base64.NO_WRAP)
        if (combined.size < 2) return null
        val ivLength = combined[0].toInt() and 0xFF
        if (ivLength <= 0 || combined.size <= 1 + ivLength) return null
        val iv = combined.copyOfRange(1, 1 + ivLength)
        val ciphertext = combined.copyOfRange(1 + ivLength, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun getOrCreateAndroidKeystoreKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val specBuilder = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)

            if (strongBoxFeatureAvailable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    specBuilder.setIsStrongBoxBacked(true)
                    generator.init(specBuilder.build())
                    return generator.generateKey()
                } catch (_: Throwable) {
                    specBuilder.setIsStrongBoxBacked(false)
                }
            }

            generator.init(specBuilder.build())
            generator.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun deleteAndroidKeystoreKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        } catch (_: Throwable) {
            // Ignore cleanup failure
        }
    }

    private fun getOrCreateAppPrivateFallbackKey(): SecretKey {
        val keyFile = File(context.filesDir, ".knoxvault_local_k.bin")
        val rawBytes = if (keyFile.exists() && keyFile.length() == 32L) {
            keyFile.readBytes()
        } else {
            ByteArray(32).also { generated ->
                SecureRandom().nextBytes(generated)
                keyFile.writeBytes(generated)
                keyFile.setReadable(false, false)
                keyFile.setReadable(true, true)
                keyFile.setWritable(false, false)
                keyFile.setWritable(true, true)
            }
        }
        return SecretKeySpec(rawBytes, "AES")
    }

    private fun verifyKeyIsHardwareBacked(secretKey: SecretKey): Boolean {
        return try {
            val factory = SecretKeyFactory.getInstance(secretKey.algorithm, ANDROID_KEYSTORE)
            val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val level = keyInfo.securityLevel
                level == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    level == KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION")
                keyInfo.isInsideSecureHardware
            }
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "knoxvault_config_aes256_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_KEYSTORE = "ks1:"
        private const val PREFIX_FALLBACK = "fb1:"
    }
}
