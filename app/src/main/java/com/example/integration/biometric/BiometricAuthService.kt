package com.example.integration.biometric

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.core.common.BiometricCapabilityStatus

/**
 * Independent biometric authentication integration using Android BiometricPrompt (Class 3 Strong).
 *
 * Strictly verifies user presence for KnoxVault management access — never conflated
 * with OS container lock enforcement.
 */
interface BiometricAuthService {
    fun inspectBiometricCapability(): BiometricCapabilityStatus

    fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        onFallbackToPin: () -> Unit
    )
}

class RealBiometricAuthService(
    private val context: Context
) : BiometricAuthService {

    override fun inspectBiometricCapability(): BiometricCapabilityStatus {
        return try {
            val manager = BiometricManager.from(context)
            val status = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            val detail = when (status) {
                BiometricManager.BIOMETRIC_SUCCESS ->
                    "Class 3 Strong Biometric (Fingerprint / Strong sensor) enrolled and ready."
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Biometric hardware detected, but no fingerprint/strong biometric is enrolled in Android Settings."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                    "No Class 3 Strong biometric sensor detected on this device; Vault PIN fallback active."
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    "Biometric sensor is currently unavailable; try again or use Vault PIN."
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ->
                    "Security update required before biometric hardware can be used."
                else ->
                    "Biometric authentication unavailable (status code $status); Vault PIN remains active."
            }
            BiometricCapabilityStatus(
                strongBiometricAvailable = status == BiometricManager.BIOMETRIC_SUCCESS,
                statusCode = status,
                statusDetail = detail
            )
        } catch (t: Throwable) {
            BiometricCapabilityStatus(
                strongBiometricAvailable = false,
                statusCode = BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
                statusDetail = "Biometric check failed safely (${t.javaClass.simpleName}); Vault PIN remains active."
            )
        }
    }

    override fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        onFallbackToPin: () -> Unit
    ) {
        val capability = inspectBiometricCapability()
        if (!capability.strongBiometricAvailable) {
            onFailure(capability.statusDetail)
            return
        }

        if (activity.isFinishing || activity.isDestroyed) {
            onFailure("Activity unavailable for biometric prompt. Use your Vault PIN.")
            return
        }

        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        when (errorCode) {
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onFallbackToPin()
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_CANCELED -> onFailure("Biometric authentication canceled.")
                            BiometricPrompt.ERROR_LOCKOUT,
                            BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                                onFailure("Biometric sensor temporarily locked. Use your Vault PIN.")
                            else -> onFailure(errString.toString())
                        }
                    }

                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                    }
                }
            )

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.biometric_prompt_title))
                .setSubtitle(activity.getString(R.string.biometric_prompt_subtitle))
                .setNegativeButtonText(activity.getString(R.string.biometric_prompt_negative))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setConfirmationRequired(true)
                .build()

            prompt.authenticate(promptInfo)
        } catch (t: Throwable) {
            onFailure("Biometric prompt could not open (${t.javaClass.simpleName}). Use your Vault PIN instead.")
        }
    }
}
