package com.example.integration.seams

import android.os.Build
import com.example.core.common.SeamsCapabilityStatus
import com.example.core.common.VaultOperationResult

/**
 * Independent integration interface for Samsung SEAMS (SE for Android Management Service).
 *
 * Custom SEAMS security domains interact with SELinux kernel policies and cannot be
 * independently created by unapproved consumer third-party apps.
 */
interface SeamsService {
    fun inspectSeamsAvailability(isKpeLicensedAndEnrolled: Boolean): SeamsCapabilityStatus
    fun requestCustomSecurityDomainStatus(): VaultOperationResult
}

class RealSeamsService : SeamsService {

    override fun inspectSeamsAvailability(isKpeLicensedAndEnrolled: Boolean): SeamsCapabilityStatus {
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        val seamsClassPresent = try {
            Class.forName(SEAMS_POLICY_CLASS)
            true
        } catch (_: Throwable) {
            false
        }

        val onboardingSteps = listOf(
            "1. Join the Samsung Knox Partner Program / SEAP (seap.samsung.com / docs.samsungknox.com).",
            "2. Submit security architecture and SELinux isolation domain requirements to Samsung Knox Partner Engineering.",
            "3. Obtain official Knox SDK (knoxsdk.jar) and KPE Premium / custom SEAMS domain authorization.",
            "4. Register signing certificates and validate policy compatibility (firmware/FOTA alignment if custom SELinux domains are required).",
            "5. Provision target devices under authorized Enterprise Profile Owner or Device Owner management."
        )

        val summary = when {
            !isSamsung -> "Unavailable — SEAMS is exclusive to Samsung Knox firmware."
            !seamsClassPresent -> "Samsung Partner Approval Required — com.samsung.android.knox.seams.SEAMSPolicy is not linked and custom security domains require Samsung authorization."
            !isKpeLicensedAndEnrolled -> "Authorization Required — SEAMS APIs require active KPE licensing, enterprise ownership, and Samsung security-domain approval."
            else -> "SEAMS class detected; custom third-party SELinux domain registration still requires explicit Samsung Partner approval."
        }

        return SeamsCapabilityStatus(
            seamsClassPresent = seamsClassPresent,
            isAuthorizedForCustomDomain = false,
            statusSummary = summary,
            onboardingRequirements = onboardingSteps
        )
    }

    override fun requestCustomSecurityDomainStatus(): VaultOperationResult {
        return VaultOperationResult.ActionRequired(
            title = "Samsung SEAMS Approval Required",
            guidance = "Standard third-party applications cannot self-register a SEAMS SELinux security domain. Use Android Enterprise Managed Profile + KPE for immediately supported isolation, or complete Samsung Knox Partner Program onboarding for custom SEAMS domains."
        )
    }

    companion object {
        private const val SEAMS_POLICY_CLASS = "com.samsung.android.knox.seams.SEAMSPolicy"
    }
}
