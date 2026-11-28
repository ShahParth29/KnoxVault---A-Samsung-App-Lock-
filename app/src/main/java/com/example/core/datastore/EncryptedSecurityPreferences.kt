package com.example.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.common.AutoLockTimeout
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.PinSecurityManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.knoxVaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "knoxvault_secure_prefs"
)

data class VaultSecurityConfig(
    val onboardingCompleted: Boolean = false,
    val hasPinConfigured: Boolean = false,
    val biometricEnabled: Boolean = false,
    val hideLockedNotifications: Boolean = true,
    val blockLockedNotifications: Boolean = false,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.MINUTE_1,
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
    val hasEncryptedKpeLicenseStored: Boolean = false,
    val lastAuthTimestampMillis: Long = 0L
)

class EncryptedSecurityPreferences(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ENCRYPTED_PIN_HASH = stringPreferencesKey("enc_pin_hash_v1")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val HIDE_LOCKED_NOTIFICATIONS = booleanPreferencesKey("hide_locked_notifications")
        val BLOCK_LOCKED_NOTIFICATIONS = booleanPreferencesKey("block_locked_notifications")
        val AUTO_LOCK_MILLIS = longPreferencesKey("auto_lock_millis")
        val FAILED_ATTEMPTS = intPreferencesKey("failed_attempts")
        val LOCKOUT_UNTIL_MILLIS = longPreferencesKey("lockout_until_millis")
        val ENCRYPTED_KPE_LICENSE = stringPreferencesKey("enc_kpe_license_v1")
        val LAST_AUTH_MILLIS = longPreferencesKey("last_auth_millis")
    }

    private val safePreferencesFlow: Flow<Preferences> = context.knoxVaultDataStore.data
        .catch { emit(emptyPreferences()) }

    val configFlow: Flow<VaultSecurityConfig> = safePreferencesFlow.map { prefs ->
        VaultSecurityConfig(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            hasPinConfigured = !prefs[Keys.ENCRYPTED_PIN_HASH].isNullOrBlank(),
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            hideLockedNotifications = prefs[Keys.HIDE_LOCKED_NOTIFICATIONS] ?: true,
            blockLockedNotifications = prefs[Keys.BLOCK_LOCKED_NOTIFICATIONS] ?: false,
            autoLockTimeout = AutoLockTimeout.fromMillis(
                prefs[Keys.AUTO_LOCK_MILLIS] ?: AutoLockTimeout.MINUTE_1.durationMillis
            ),
            failedAttempts = prefs[Keys.FAILED_ATTEMPTS] ?: 0,
            lockoutUntilMillis = prefs[Keys.LOCKOUT_UNTIL_MILLIS] ?: 0L,
            hasEncryptedKpeLicenseStored = !prefs[Keys.ENCRYPTED_KPE_LICENSE].isNullOrBlank(),
            lastAuthTimestampMillis = prefs[Keys.LAST_AUTH_MILLIS] ?: 0L
        )
    }

    suspend fun savePinHash(derivedHash: PinSecurityManager.DerivedPinHash) {
        val encrypted = cryptoManager.encrypt(derivedHash.serialize())
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_PIN_HASH] = encrypted
            prefs[Keys.FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL_MILLIS] = 0L
        }
    }

    suspend fun readPinHash(): PinSecurityManager.DerivedPinHash? {
        val encrypted = safePreferencesFlow.first()[Keys.ENCRYPTED_PIN_HASH] ?: return null
        val decrypted = cryptoManager.decrypt(encrypted) ?: return null
        return PinSecurityManager.DerivedPinHash.deserialize(decrypted)
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.BIOMETRIC_ENABLED] = enabled
        }
    }

    suspend fun setHideLockedNotifications(enabled: Boolean) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.HIDE_LOCKED_NOTIFICATIONS] = enabled
        }
    }

    suspend fun setBlockLockedNotifications(blockCompletely: Boolean) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.BLOCK_LOCKED_NOTIFICATIONS] = blockCompletely
        }
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.AUTO_LOCK_MILLIS] = timeout.durationMillis
        }
    }

    suspend fun recordFailedAttempt(nowMillis: Long): Pair<Int, Long> {
        var newCount = 0
        var lockoutUntil = 0L
        context.knoxVaultDataStore.edit { prefs ->
            newCount = (prefs[Keys.FAILED_ATTEMPTS] ?: 0) + 1
            val duration = PinSecurityManager.computeLockoutDurationMillis(newCount)
            lockoutUntil = if (duration > 0L) nowMillis + duration else 0L
            prefs[Keys.FAILED_ATTEMPTS] = newCount
            prefs[Keys.LOCKOUT_UNTIL_MILLIS] = lockoutUntil
        }
        return newCount to lockoutUntil
    }

    suspend fun recordSuccessfulAuth(nowMillis: Long) {
        context.knoxVaultDataStore.edit { prefs ->
            prefs[Keys.FAILED_ATTEMPTS] = 0
            prefs[Keys.LOCKOUT_UNTIL_MILLIS] = 0L
            prefs[Keys.LAST_AUTH_MILLIS] = nowMillis
        }
    }

    suspend fun saveKpeLicenseKey(rawLicenseKey: String) {
        val trimmed = rawLicenseKey.trim()
        context.knoxVaultDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.ENCRYPTED_KPE_LICENSE)
            } else {
                prefs[Keys.ENCRYPTED_KPE_LICENSE] = cryptoManager.encrypt(trimmed)
            }
        }
    }

    suspend fun readKpeLicenseKey(): String? {
        val encrypted = safePreferencesFlow.first()[Keys.ENCRYPTED_KPE_LICENSE] ?: return null
        return cryptoManager.decrypt(encrypted)
    }

    suspend fun resetLocalVaultConfig() {
        context.knoxVaultDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}
