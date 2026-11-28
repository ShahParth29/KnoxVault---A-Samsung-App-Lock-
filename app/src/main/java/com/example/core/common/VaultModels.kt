package com.example.core.common

enum class ActiveSecurityEnvironment(
    val displayTitle: String,
    val shortBadge: String,
    val securityModelNote: String
) {
    KNOX_OS_APPLOCK(
        displayTitle = "Samsung Knox OS Hard-Lock + AppLock Guard",
        shortBadge = "Knox Hard-Lock",
        securityModelNote = "Maximum protection active: locks your existing apps with Samsung Knox ApplicationPolicy (Prevent-Start Blacklist), Android OS suspension, and instant Fingerprint/PIN verification."
    ),
    ANDROID_OS_SUSPEND_APPLOCK(
        displayTitle = "Android OS Hard-Lock + AppLock Guard",
        shortBadge = "OS Hard-Lock",
        securityModelNote = "Locks your existing apps at the Android OS suspension level layered with instant Fingerprint/PIN gating. Add a free Samsung KPE key on Galaxy hardware for Knox ApplicationPolicy."
    ),
    APPLOCK_GUARD_ACTIVE(
        displayTitle = "KnoxVault AppLock Guard (Active)",
        shortBadge = "AppLock Active",
        securityModelNote = "OS-bound Accessibility protection is actively locking your existing apps with instant Fingerprint & Keystore PIN gating — survives closing from Recents with zero background notification."
    ),
    ANDROID_ENTERPRISE_PROFILE(
        displayTitle = "Android Enterprise Profile Owner",
        shortBadge = "Profile Mode",
        securityModelNote = "Profile Owner is active. Enable Accessibility service for instant personal-space AppLock Guard."
    ),
    APPLOCK_PERMISSIONS_NEEDED(
        displayTitle = "Enable Accessibility Service for AppLock",
        shortBadge = "Enable Service",
        securityModelNote = "Enable KnoxVault's Accessibility service below (no PC, no ADB, no persistent background notification) so AppLock works even when KnoxVault is closed from Recents."
    )
}

enum class AppProtectionStatus(val label: String) {
    KNOX_LOCKED("Knox locked"),
    OS_SUSPENDED_LOCKED("OS locked"),
    APPLOCK_GUARD_LOCKED("Locked"),
    TEMP_UNLOCKED("Unlocked for session"),
    PENDING_GUARD_PERMISSIONS("Permissions needed"),
    UNLOCKED_PERSONAL("Not locked"),
    INSTALLED_IN_PROTECTED_ENV("Isolated"),
    UNSUPPORTED_APPLICATION("System app")
}

enum class AppFilterCategory(val label: String) {
    ALL("All"),
    SOCIAL_MESSAGING("Social"),
    LOCKED("Locked"),
    UNLOCKED("Unlocked"),
    UNSUPPORTED("System")
}

enum class AutoLockTimeout(val label: String, val durationMillis: Long) {
    IMMEDIATE("Immediately", 0L),
    SECONDS_30("30 seconds", 30_000L),
    MINUTE_1("1 minute", 60_000L),
    MINUTES_5("5 minutes", 300_000L),
    MINUTES_15("15 minutes", 900_000L);

    companion object {
        fun fromMillis(millis: Long): AutoLockTimeout =
            entries.firstOrNull { it.durationMillis == millis } ?: IMMEDIATE
    }
}

enum class DiagnosticStatus {
    VERIFIED,
    PARTIAL_OR_ACTION_REQUIRED,
    UNAVAILABLE
}

enum class AuditSeverity {
    INFO,
    WARNING,
    CRITICAL
}

enum class AuditCategory {
    COMPATIBILITY,
    AUTHENTICATION,
    CONTAINER,
    APP_LIFECYCLE,
    KNOX_LICENSE,
    SEAMS
}

data class AppLockGuardStatus(
    val hasAccessibilityAccess: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val isMonitorServiceRunning: Boolean = false,
    val monitorStateLabel: String = if (isMonitorServiceRunning) "Active" else "Standby",
    val hasNotificationListenerAccess: Boolean = false
) {
    val isGuardReady: Boolean
        get() = hasAccessibilityAccess
}

data class KnoxCapabilityStatus(
    val isSamsungDevice: Boolean,
    val knoxFrameworkDetected: Boolean,
    val knoxVersionLabel: String,
    val knoxSdkJarLinked: Boolean,
    val kpeLicenseActive: Boolean,
    val kpeLicenseStateDetail: String,
    val legacyKnoxWorkspaceDeprecated: Boolean = true,
    val authorizationRequirements: List<String>
)

data class SeamsCapabilityStatus(
    val seamsClassPresent: Boolean,
    val isAuthorizedForCustomDomain: Boolean,
    val statusSummary: String,
    val onboardingRequirements: List<String>
)

data class EnterpriseProfileStatus(
    val managedUsersSupported: Boolean,
    val isProfileOwner: Boolean,
    val isDeviceOwner: Boolean,
    val hasActiveManagedProfile: Boolean,
    val managedProfileUserId: Int?,
    val isProfileQuietModeLocked: Boolean,
    val provisioningGuidance: String
)

data class KeystoreHardwareStatus(
    val keystoreAvailable: Boolean,
    val strongBoxSupported: Boolean,
    val hardwareBackedVerified: Boolean,
    val keyAlgorithmSummary: String
)

data class BiometricCapabilityStatus(
    val strongBiometricAvailable: Boolean,
    val statusCode: Int,
    val statusDetail: String
)

data class DeviceCompatibilityReport(
    val manufacturer: String,
    val model: String,
    val deviceCodeName: String,
    val androidVersionLabel: String,
    val sdkInt: Int,
    val securityPatch: String,
    val abiArchitecture: String,
    val isTargetGalaxyA36Series: Boolean,
    val appLockGuardStatus: AppLockGuardStatus,
    val knoxStatus: KnoxCapabilityStatus,
    val seamsStatus: SeamsCapabilityStatus,
    val enterpriseStatus: EnterpriseProfileStatus,
    val keystoreStatus: KeystoreHardwareStatus,
    val biometricStatus: BiometricCapabilityStatus,
    val activeEnvironment: ActiveSecurityEnvironment,
    val checkedAtMillis: Long
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val isTrackedInVault: Boolean,
    val isOsLockedNow: Boolean,
    val protectionStatus: AppProtectionStatus,
    val isSocialOrMessaging: Boolean,
    val statusExplanation: String
)

data class ProtectedAppItem(
    val packageName: String,
    val appName: String,
    val protectionStatus: AppProtectionStatus,
    val environmentType: ActiveSecurityEnvironment,
    val isOsEnforcedLockActive: Boolean,
    val isTemporarilyUnlocked: Boolean,
    val addedAtMillis: Long,
    val lastLaunchedAtMillis: Long?
)

data class SecurityAuditItem(
    val id: Long,
    val timestampMillis: Long,
    val category: AuditCategory,
    val severity: AuditSeverity,
    val title: String,
    val detail: String
)

sealed interface VaultOperationResult {
    data class Success(val message: String) : VaultOperationResult
    data class ActionRequired(val title: String, val guidance: String) : VaultOperationResult
    data class Failure(val title: String, val reason: String, val recovery: String) : VaultOperationResult
}
