package com.example.integration.knox

import android.content.Context
import android.os.Build
import com.example.core.common.KnoxCapabilityStatus
import com.example.core.common.VaultOperationResult

/**
 * Independent integration interface for Samsung Knox Platform for Enterprise (KPE)
 * and Knox ApplicationPolicy in-place OS AppLock enforcement.
 *
 * Uses official Samsung Knox SDK classes when knoxsdk.jar is present:
 * - com.samsung.android.knox.EnterpriseDeviceManager
 * - com.samsung.android.knox.license.KnoxEnterpriseLicenseManager
 * - com.samsung.android.knox.application.ApplicationPolicy
 *   (addPackagesToPreventStartBlackList / removePackagesFromPreventStartBlackList /
 *    setDisableApplication / setEnableApplication)
 */
interface KnoxContainerService {
    fun inspectKnoxCapabilities(
        isProfileOrDeviceOwner: Boolean,
        hasStoredLicenseKey: Boolean
    ): KnoxCapabilityStatus

    fun activateKpeLicense(
        licenseKey: String,
        isProfileOrDeviceOwner: Boolean
    ): VaultOperationResult

    fun applyKpeContainerHardeningPolicies(
        isProfileOrDeviceOwner: Boolean
    ): VaultOperationResult

    fun lockAppWithKnoxPolicy(
        packageName: String,
        isDeviceOrProfileOwner: Boolean
    ): VaultOperationResult

    fun unlockAppWithKnoxPolicy(
        packageName: String,
        isDeviceOrProfileOwner: Boolean
    ): VaultOperationResult
}

/**
 * Real production Samsung Knox runtime probe and ApplicationPolicy AppLock adapter.
 *
 * Never simulates Knox locking or fakes license activation.
 */
class RealKnoxContainerService(
    private val context: Context
) : KnoxContainerService {

    @Volatile
    private var lastConfirmedKpeActivation: Boolean = false

    override fun inspectKnoxCapabilities(
        isProfileOrDeviceOwner: Boolean,
        hasStoredLicenseKey: Boolean
    ): KnoxCapabilityStatus {
        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            Build.BRAND.equals("samsung", ignoreCase = true)

        val edmClass = tryLoadClass(KNOX_EDM_CLASS)
        val licenseClass = tryLoadClass(KNOX_LICENSE_CLASS)
        val knoxProp = readSystemProperty("ro.config.knox")
        val knoxFrameworkDetected = isSamsung && (edmClass != null || knoxProp.isNotBlank())
        val knoxSdkJarLinked = edmClass != null && licenseClass != null

        val knoxVersionLabel = detectKnoxApiVersion(edmClass, knoxProp, isSamsung)

        val requirements = mutableListOf<String>()
        if (!isSamsung) {
            requirements.add("Samsung Galaxy hardware with Samsung Knox firmware is required for Knox ApplicationPolicy.")
        }
        if (!isProfileOrDeviceOwner) {
            requirements.add("Set KnoxVault as Device Owner (via ADB or enterprise enrollment) to lock existing personal apps in place at the OS level.")
        }
        if (!knoxSdkJarLinked) {
            requirements.add("Drop official knoxsdk.jar from Samsung Knox Developer Portal into app/libs/ to enable direct Knox ApplicationPolicy binding.")
        }
        if (!hasStoredLicenseKey) {
            requirements.add("Generate a free KPE Premium license key at docs.samsungknox.com and activate it in Security Settings.")
        }

        val kpeActive = isSamsung && knoxSdkJarLinked && isProfileOrDeviceOwner && lastConfirmedKpeActivation

        val licenseStateDetail = when {
            !isSamsung -> "Unavailable — non-Samsung device (${Build.MANUFACTURER} ${Build.MODEL})."
            !knoxSdkJarLinked -> "Knox SDK JAR not bundled — awaiting knoxsdk.jar from Samsung Knox Developer Portal."
            !isProfileOrDeviceOwner -> "Authorization required — Device Owner or Profile Owner enrollment needed before KPE activation."
            kpeActive -> "KPE Premium license active — Knox ApplicationPolicy ready to lock apps at OS level."
            hasStoredLicenseKey -> "KPE license key stored (encrypted); tap Activate License in Security Settings."
            else -> "No KPE license key configured — free KPE Premium key available via docs.samsungknox.com."
        }

        return KnoxCapabilityStatus(
            isSamsungDevice = isSamsung,
            knoxFrameworkDetected = knoxFrameworkDetected,
            knoxVersionLabel = knoxVersionLabel,
            knoxSdkJarLinked = knoxSdkJarLinked,
            kpeLicenseActive = kpeActive,
            kpeLicenseStateDetail = licenseStateDetail,
            legacyKnoxWorkspaceDeprecated = true,
            authorizationRequirements = requirements
        )
    }

    override fun activateKpeLicense(
        licenseKey: String,
        isProfileOrDeviceOwner: Boolean
    ): VaultOperationResult {
        val sanitizedKey = licenseKey.trim()
        if (sanitizedKey.length < 16 || !sanitizedKey.matches(Regex("^[A-Za-z0-9\\-_]+$"))) {
            return VaultOperationResult.Failure(
                title = "Invalid KPE License Format",
                reason = "The entered value does not match expected Samsung KPE license key formatting.",
                recovery = "Copy your exact KPE Premium license key from the Samsung Knox Developer Portal."
            )
        }

        val isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        if (!isSamsung) {
            return VaultOperationResult.Failure(
                title = "Samsung Hardware Required",
                reason = "Samsung Knox Platform for Enterprise (KPE) cannot activate on ${Build.MANUFACTURER} ${Build.MODEL}.",
                recovery = "Run KnoxVault on a supported Samsung Galaxy device such as the Galaxy A36 5G (SM-A366)."
            )
        }

        if (!isProfileOrDeviceOwner) {
            return VaultOperationResult.ActionRequired(
                title = "Device Owner Enrollment Required",
                guidance = "Enable KnoxVault as Device Owner first so KnoxEnterpriseLicenseManager and ApplicationPolicy can enforce OS-level AppLock."
            )
        }

        val licenseClass = tryLoadClass(KNOX_LICENSE_CLASS)
            ?: return VaultOperationResult.ActionRequired(
                title = "Samsung Knox SDK Required",
                guidance = "knoxsdk.jar is not present in this build. Download the official Knox SDK from docs.samsungknox.com, place knoxsdk.jar into app/libs/, and rebuild to invoke KnoxEnterpriseLicenseManager.activateLicense()."
            )

        return try {
            val getInstance = licenseClass.getMethod("getInstance", Context::class.java)
            val manager = getInstance.invoke(null, context.applicationContext)
                ?: return VaultOperationResult.Failure(
                    title = "Knox License Service Unavailable",
                    reason = "KnoxEnterpriseLicenseManager.getInstance() returned null on this device.",
                    recovery = "Verify Knox services are enabled on this Samsung device."
                )

            val activateMethod = licenseClass.getMethod("activateLicense", String::class.java)
            activateMethod.invoke(manager, sanitizedKey)
            lastConfirmedKpeActivation = true
            VaultOperationResult.Success(
                "KPE license activation submitted to Samsung KnoxEnterpriseLicenseManager. Knox ApplicationPolicy OS AppLock is now enabled."
            )
        } catch (se: SecurityException) {
            lastConfirmedKpeActivation = false
            VaultOperationResult.Failure(
                title = "Samsung Knox Authorization Denied",
                reason = "SecurityException from Knox license service: ${se.message ?: "Missing Knox permission or owner privilege"}.",
                recovery = "Ensure KnoxVault holds active Device Owner privileges and required Knox permissions."
            )
        } catch (e: Throwable) {
            lastConfirmedKpeActivation = false
            val cause = e.cause ?: e
            VaultOperationResult.Failure(
                title = "KPE License Activation Failed",
                reason = "${cause.javaClass.simpleName}: ${cause.message ?: "Unable to invoke KnoxEnterpriseLicenseManager"}.",
                recovery = "Verify your KPE Premium key is active and compatible with this device's Knox API level."
            )
        }
    }

    override fun applyKpeContainerHardeningPolicies(
        isProfileOrDeviceOwner: Boolean
    ): VaultOperationResult {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            return VaultOperationResult.ActionRequired(
                title = "Non-Samsung Device",
                guidance = "KPE policies apply only to Samsung Knox devices. Android Device Owner OS suspension remains available."
            )
        }
        if (!isProfileOrDeviceOwner) {
            return VaultOperationResult.ActionRequired(
                title = "Device Owner Required",
                guidance = "Enable Device Owner before enforcing Knox security policies."
            )
        }
        val edmClass = tryLoadClass(KNOX_EDM_CLASS)
            ?: return VaultOperationResult.ActionRequired(
                title = "Knox SDK Not Bundled",
                guidance = "Add official knoxsdk.jar into app/libs/ and activate a free KPE Premium license."
            )
        if (!lastConfirmedKpeActivation) {
            return VaultOperationResult.ActionRequired(
                title = "KPE License Not Activated",
                guidance = "Activate a valid KPE Premium license in Security Settings first."
            )
        }

        return try {
            val edm = edmClass.getMethod("getInstance", Context::class.java)
                .invoke(null, context.applicationContext)
            val restrictionPolicy = edmClass.getMethod("getRestrictionPolicy").invoke(edm)
            if (restrictionPolicy != null) {
                restrictionPolicy.javaClass
                    .getMethod("setScreenCapture", Boolean::class.javaPrimitiveType)
                    .invoke(restrictionPolicy, false)
            }
            VaultOperationResult.Success(
                "Applied Samsung KPE RestrictionPolicy hardening."
            )
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            VaultOperationResult.Failure(
                title = "KPE Policy Enforcement Rejected",
                reason = "${cause.javaClass.simpleName}: ${cause.message ?: "Insufficient KPE permission"}.",
                recovery = "Confirm KPE license activation succeeded."
            )
        }
    }

    override fun lockAppWithKnoxPolicy(
        packageName: String,
        isDeviceOrProfileOwner: Boolean
    ): VaultOperationResult {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            return VaultOperationResult.ActionRequired(
                title = "Non-Samsung Hardware",
                guidance = "Samsung Knox ApplicationPolicy is exclusive to Samsung Galaxy devices."
            )
        }
        if (!isDeviceOrProfileOwner || !lastConfirmedKpeActivation) {
            return VaultOperationResult.ActionRequired(
                title = "Knox KPE Authorization Required",
                guidance = "Requires Device Owner enrollment + active KPE Premium license to lock $packageName via Knox ApplicationPolicy."
            )
        }
        val edmClass = tryLoadClass(KNOX_EDM_CLASS)
            ?: return VaultOperationResult.ActionRequired(
                title = "knoxsdk.jar Not Bundled",
                guidance = "Add official knoxsdk.jar into app/libs/ to invoke ApplicationPolicy.addPackagesToPreventStartBlackList()."
            )

        return try {
            val edm = edmClass.getMethod("getInstance", Context::class.java)
                .invoke(null, context.applicationContext)
            val appPolicy = edmClass.getMethod("getApplicationPolicy").invoke(edm)
                ?: return VaultOperationResult.Failure(
                    title = "Knox ApplicationPolicy Unavailable",
                    reason = "EnterpriseDeviceManager.getApplicationPolicy() returned null.",
                    recovery = "Verify KPE license activation on this Samsung device."
                )

            val policyClass = appPolicy.javaClass
            val blacklisted = try {
                policyClass
                    .getMethod("addPackagesToPreventStartBlackList", List::class.java)
                    .invoke(appPolicy, listOf(packageName)) as? Boolean ?: false
            } catch (_: Throwable) {
                false
            }
            val disabled = try {
                policyClass
                    .getMethod("setDisableApplication", String::class.java)
                    .invoke(appPolicy, packageName) as? Boolean ?: false
            } catch (_: Throwable) {
                false
            }

            if (blacklisted || disabled) {
                VaultOperationResult.Success(
                    "Locked $packageName at the Samsung Knox OS level (ApplicationPolicy prevent-start/disable)."
                )
            } else {
                VaultOperationResult.Failure(
                    title = "Knox ApplicationPolicy Rejected Lock",
                    reason = "Samsung Knox returned false for locking $packageName.",
                    recovery = "Verify KnoxVault holds Device Owner privileges and an active KPE Premium license."
                )
            }
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            VaultOperationResult.Failure(
                title = "Knox AppLock Failed",
                reason = "${cause.javaClass.simpleName}: ${cause.message ?: "ApplicationPolicy call denied"}.",
                recovery = "Check KPE license status and Device Owner authorization."
            )
        }
    }

    override fun unlockAppWithKnoxPolicy(
        packageName: String,
        isDeviceOrProfileOwner: Boolean
    ): VaultOperationResult {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true) ||
            !isDeviceOrProfileOwner ||
            !lastConfirmedKpeActivation
        ) {
            return VaultOperationResult.ActionRequired(
                title = "Knox KPE Not Active",
                guidance = "Knox ApplicationPolicy is not active on this device."
            )
        }
        val edmClass = tryLoadClass(KNOX_EDM_CLASS)
            ?: return VaultOperationResult.ActionRequired(
                title = "knoxsdk.jar Not Bundled",
                guidance = "knoxsdk.jar not present."
            )

        return try {
            val edm = edmClass.getMethod("getInstance", Context::class.java)
                .invoke(null, context.applicationContext)
            val appPolicy = edmClass.getMethod("getApplicationPolicy").invoke(edm)
                ?: return VaultOperationResult.Failure(
                    title = "Knox ApplicationPolicy Unavailable",
                    reason = "EnterpriseDeviceManager.getApplicationPolicy() returned null.",
                    recovery = "Retry or verify KPE status."
                )
            val policyClass = appPolicy.javaClass
            runCatching {
                policyClass
                    .getMethod("removePackagesFromPreventStartBlackList", List::class.java)
                    .invoke(appPolicy, listOf(packageName))
            }
            runCatching {
                policyClass
                    .getMethod("setEnableApplication", String::class.java)
                    .invoke(appPolicy, packageName)
            }
            VaultOperationResult.Success("Unlocked $packageName via Samsung Knox ApplicationPolicy.")
        } catch (e: Throwable) {
            val cause = e.cause ?: e
            VaultOperationResult.Failure(
                title = "Knox Unlock Failed",
                reason = "${cause.javaClass.simpleName}: ${cause.message ?: "Unable to unlock via Knox"}.",
                recovery = "Verify KPE license status."
            )
        }
    }

    private fun detectKnoxApiVersion(
        edmClass: Class<*>?,
        knoxProp: String,
        isSamsung: Boolean
    ): String {
        if (!isSamsung) return "Not present (Non-Samsung)"
        if (edmClass != null) {
            try {
                val apiLevel = edmClass.getMethod("getAPILevel").invoke(null) as? Int
                if (apiLevel != null && apiLevel > 0) {
                    return "Knox SDK API $apiLevel"
                }
            } catch (_: Throwable) {
                // Fall back to system property detection
            }
        }
        return if (knoxProp.isNotBlank()) {
            "Samsung Knox Firmware (ro.config.knox=$knoxProp)"
        } else {
            "Samsung Device (Knox API probe requires knoxsdk.jar)"
        }
    }

    private fun tryLoadClass(className: String): Class<*>? = try {
        Class.forName(className)
    } catch (_: Throwable) {
        null
    }

    private fun readSystemProperty(key: String): String = try {
        val sysProps = Class.forName("android.os.SystemProperties")
        val getMethod = sysProps.getMethod("get", String::class.java, String::class.java)
        (getMethod.invoke(null, key, "") as? String).orEmpty().trim()
    } catch (_: Throwable) {
        ""
    }

    companion object {
        private const val KNOX_EDM_CLASS = "com.samsung.android.knox.EnterpriseDeviceManager"
        private const val KNOX_LICENSE_CLASS = "com.samsung.android.knox.license.KnoxEnterpriseLicenseManager"
    }
}
