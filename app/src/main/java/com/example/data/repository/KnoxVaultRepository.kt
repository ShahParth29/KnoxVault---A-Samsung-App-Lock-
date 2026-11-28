package com.example.data.repository

import android.content.Intent
import android.os.Build
import com.example.core.common.ActiveSecurityEnvironment
import com.example.core.common.AppProtectionStatus
import com.example.core.common.AuditCategory
import com.example.core.common.AuditSeverity
import com.example.core.common.AutoLockTimeout
import com.example.core.common.DeviceCompatibilityReport
import com.example.core.common.InstalledAppInfo
import com.example.core.common.ProtectedAppItem
import com.example.core.common.SecurityAuditItem
import com.example.core.common.VaultOperationResult
import com.example.core.database.ProtectedAppDao
import com.example.core.database.ProtectedAppEntity
import com.example.core.database.SecurityAuditDao
import com.example.core.database.SecurityAuditEntity
import com.example.core.datastore.EncryptedSecurityPreferences
import com.example.core.datastore.VaultSecurityConfig
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.PinSecurityManager
import com.example.integration.applock.AppLockGuardController
import com.example.integration.biometric.BiometricAuthService
import com.example.integration.enterprise.EnterpriseProfileService
import com.example.integration.knox.KnoxContainerService
import com.example.integration.seams.SeamsService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single source of truth coordinating:
 *  - Tier 1: Immediate personal-phone AppLock Guard (OS-bound AccessibilityService +
 *            instant Fingerprint/PIN Lock Gate + screen-off & app-exit auto-relock)
 *  - Tier 2: Optional automatic upgrade to Samsung Knox ApplicationPolicy & Android OS
 *            package suspension when Device Owner + KPE are authorized.
 */
class KnoxVaultRepository(
    private val protectedAppDao: ProtectedAppDao,
    private val auditDao: SecurityAuditDao,
    private val securityPrefs: EncryptedSecurityPreferences,
    private val cryptoManager: KeystoreCryptoManager,
    private val appLockGuard: AppLockGuardController,
    private val enterpriseService: EnterpriseProfileService,
    private val knoxService: KnoxContainerService,
    private val seamsService: SeamsService,
    private val biometricService: BiometricAuthService
) {
    val securityConfigFlow: Flow<VaultSecurityConfig> = securityPrefs.configFlow

    val auditEventsFlow: Flow<List<SecurityAuditItem>> = auditDao.observeRecentEvents().map { list ->
        list.map { entity ->
            SecurityAuditItem(
                id = entity.id,
                timestampMillis = entity.timestampMillis,
                category = runCatching { AuditCategory.valueOf(entity.category) }
                    .getOrDefault(AuditCategory.COMPATIBILITY),
                severity = runCatching { AuditSeverity.valueOf(entity.severity) }
                    .getOrDefault(AuditSeverity.INFO),
                title = entity.title,
                detail = entity.detail
            )
        }
    }

    fun observeProtectedApps(): Flow<List<ProtectedAppEntity>> =
        protectedAppDao.observeProtectedApps()

    fun getDeviceOwnerSetupCommand(): String =
        enterpriseService.getDeviceOwnerSetupCommand()

    fun getAccessibilitySettingsIntent(): Intent =
        appLockGuard.buildAccessibilitySettingsIntent()

    fun getOverlayPermissionSettingsIntent(): Intent =
        appLockGuard.buildOverlayPermissionSettingsIntent()

    fun getNotificationSettingsIntent(): Intent =
        appLockGuard.buildNotificationSettingsIntent()

    fun getNotificationListenerSettingsIntent(): Intent =
        appLockGuard.buildNotificationListenerSettingsIntent()

    fun getAppInfoSettingsIntent(): Intent =
        appLockGuard.buildAppInfoSettingsIntent()

    fun getWorkProfileSettingsIntent(): Intent =
        appLockGuard.buildWorkProfileSettingsIntent()

    fun requestNotificationDiagnosticDump() {
        appLockGuard.requestNotificationDiagnosticDump()
    }

    fun syncGuardMonitor(trackedEntities: List<ProtectedAppEntity>) {
        val packages = trackedEntities.map { it.packageName }.toSet()
        appLockGuard.syncMonitorService(packages)
    }

    suspend fun evaluateDeviceCompatibility(recordAudit: Boolean = true): DeviceCompatibilityReport =
        withContext(Dispatchers.IO) {
            val config = securityPrefs.configFlow.first()
            appLockGuard.syncNotificationPrivacyPrefs(
                hideEnabled = config.hideLockedNotifications,
                blockCompletely = config.blockLockedNotifications
            )
            appLockGuard.ensureNotificationListenerBound()
            val guardStatus = appLockGuard.inspectGuardStatus()
            val enterpriseStatus = enterpriseService.inspectEnterpriseProfileStatus()
            val isOwner = enterpriseStatus.isDeviceOwner || enterpriseStatus.isProfileOwner
            val knoxStatus = knoxService.inspectKnoxCapabilities(
                isProfileOrDeviceOwner = isOwner,
                hasStoredLicenseKey = config.hasEncryptedKpeLicenseStored
            )
            val seamsStatus = seamsService.inspectSeamsAvailability(
                isKpeLicensedAndEnrolled = knoxStatus.kpeLicenseActive && isOwner
            )
            val keystoreStatus = cryptoManager.inspectHardwareKeystore()
            val biometricStatus = biometricService.inspectBiometricCapability()

            val activeEnvironment = when {
                isOwner && knoxStatus.kpeLicenseActive ->
                    ActiveSecurityEnvironment.KNOX_OS_APPLOCK
                enterpriseStatus.isDeviceOwner ->
                    ActiveSecurityEnvironment.ANDROID_OS_SUSPEND_APPLOCK
                guardStatus.isGuardReady ->
                    ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE
                enterpriseStatus.isProfileOwner ->
                    ActiveSecurityEnvironment.ANDROID_ENTERPRISE_PROFILE
                else ->
                    ActiveSecurityEnvironment.APPLOCK_PERMISSIONS_NEEDED
            }

            val model = Build.MODEL.orEmpty().ifBlank { "Unknown" }
            val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Unknown" }
            val isTargetA36 = manufacturer.equals("samsung", ignoreCase = true) &&
                model.startsWith("SM-A366", ignoreCase = true)

            val report = DeviceCompatibilityReport(
                manufacturer = manufacturer,
                model = model,
                deviceCodeName = Build.DEVICE.orEmpty().ifBlank { "Unknown" },
                androidVersionLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                sdkInt = Build.VERSION.SDK_INT,
                securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "Unavailable" },
                abiArchitecture = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "Unknown" },
                isTargetGalaxyA36Series = isTargetA36,
                appLockGuardStatus = guardStatus,
                knoxStatus = knoxStatus,
                seamsStatus = seamsStatus,
                enterpriseStatus = enterpriseStatus,
                keystoreStatus = keystoreStatus,
                biometricStatus = biometricStatus,
                activeEnvironment = activeEnvironment,
                checkedAtMillis = System.currentTimeMillis()
            )

            if (recordAudit) {
                logAudit(
                    category = AuditCategory.COMPATIBILITY,
                    severity = if (activeEnvironment == ActiveSecurityEnvironment.APPLOCK_PERMISSIONS_NEEDED) {
                        AuditSeverity.WARNING
                    } else {
                        AuditSeverity.INFO
                    },
                    title = "Protection diagnostics refreshed",
                    detail = "Engine=${activeEnvironment.shortBadge}, Accessibility=${guardStatus.hasAccessibilityAccess}, Overlay=${guardStatus.hasOverlayPermission}, Listener=${guardStatus.hasNotificationListenerAccess}, DO=${enterpriseStatus.isDeviceOwner}"
                )
            }
            report
        }

    @Volatile
    private var cachedDiscoveredApps: List<com.example.integration.enterprise.DiscoveredDeviceApp>? = null

    suspend fun loadInstalledAppsCatalog(
        compatibility: DeviceCompatibilityReport,
        trackedEntities: List<ProtectedAppEntity>,
        forceRefresh: Boolean = false
    ): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val discovered = if (forceRefresh || cachedDiscoveredApps == null) {
            enterpriseService.discoverApplications().also { cachedDiscoveredApps = it }
        } else {
            cachedDiscoveredApps.orEmpty()
        }
        val trackedMap = trackedEntities.associateBy { it.packageName }
        val isOwner = compatibility.enterpriseStatus.isDeviceOwner || compatibility.enterpriseStatus.isProfileOwner
        val isKnoxActive = compatibility.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK
        val isGuardReady = compatibility.appLockGuardStatus.isGuardReady

        discovered.map { app ->
            val tracked = trackedMap[app.packageName]
            val isUnsupported = UNSUPPORTED_SYSTEM_PACKAGES.contains(app.packageName)
            val isTempUnlocked = tracked != null && (
                appLockGuard.isTemporarilyUnlocked(app.packageName) ||
                    tracked.protectionStatus == AppProtectionStatus.TEMP_UNLOCKED.name
                )

            val status: AppProtectionStatus
            val explanation: String

            when {
                isUnsupported -> {
                    status = AppProtectionStatus.UNSUPPORTED_APPLICATION
                    explanation = "Core Android system package cannot be locked."
                }
                tracked != null && isTempUnlocked -> {
                    status = AppProtectionStatus.TEMP_UNLOCKED
                    explanation = "Unlocked for your active session. Automatically re-locks the instant you leave the app or turn off the screen."
                }
                tracked != null && isKnoxActive -> {
                    status = AppProtectionStatus.KNOX_LOCKED
                    explanation = "Protected by Samsung Knox ApplicationPolicy (Prevent-Start Blacklist) + OS suspension + instant Fingerprint/PIN gate."
                }
                tracked != null && (app.isOsSuspendedNow || isOwner) -> {
                    status = AppProtectionStatus.OS_SUSPENDED_LOCKED
                    explanation = "Protected by Android OS suspension + instant Fingerprint/PIN gate — no dual app created."
                }
                tracked != null && isGuardReady -> {
                    status = AppProtectionStatus.APPLOCK_GUARD_LOCKED
                    explanation = "Actively locked by KnoxVault AppLock Guard. Opening this app immediately prompts Fingerprint or Vault PIN and re-locks on exit or screen off."
                }
                tracked != null -> {
                    status = AppProtectionStatus.PENDING_GUARD_PERMISSIONS
                    explanation = "Saved in your Lock List. Enable KnoxVault's Accessibility service (no PC, no ADB, zero background notification) to activate instant lock-gate protection."
                }
                else -> {
                    status = AppProtectionStatus.UNLOCKED_PERSONAL
                    explanation = "Unlocked existing app. Tap to lock in place with Fingerprint & Vault PIN protection — no dual app created."
                }
            }

            val isActivelyLocked = status == AppProtectionStatus.KNOX_LOCKED ||
                status == AppProtectionStatus.OS_SUSPENDED_LOCKED ||
                status == AppProtectionStatus.APPLOCK_GUARD_LOCKED

            InstalledAppInfo(
                packageName = app.packageName,
                appName = app.appName,
                isSystemApp = app.isSystemApp,
                isTrackedInVault = tracked != null,
                isOsLockedNow = isActivelyLocked,
                protectionStatus = status,
                isSocialOrMessaging = SOCIAL_AND_POPULAR_PACKAGES.contains(app.packageName) ||
                    app.packageName.contains("instagram", ignoreCase = true) ||
                    app.packageName.contains("whatsapp", ignoreCase = true) ||
                    app.packageName.contains("telegram", ignoreCase = true) ||
                    app.packageName.contains("snapchat", ignoreCase = true) ||
                    app.packageName.contains("gallery", ignoreCase = true),
                statusExplanation = explanation
            )
        }
    }

    suspend fun mapProtectedAppsWithLiveVerification(
        entities: List<ProtectedAppEntity>,
        compatibility: DeviceCompatibilityReport
    ): List<ProtectedAppItem> = withContext(Dispatchers.IO) {
        val isOwner = compatibility.enterpriseStatus.isDeviceOwner || compatibility.enterpriseStatus.isProfileOwner
        val isKnoxActive = compatibility.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK
        val isGuardReady = compatibility.appLockGuardStatus.isGuardReady

        entities.map { entity ->
            val isTempUnlocked = appLockGuard.isTemporarilyUnlocked(entity.packageName) ||
                entity.protectionStatus == AppProtectionStatus.TEMP_UNLOCKED.name
            val liveOsSuspended = isOwner && enterpriseService.isPackageOsSuspended(entity.packageName)

            val liveStatus = when {
                isTempUnlocked -> AppProtectionStatus.TEMP_UNLOCKED
                isKnoxActive && isOwner -> AppProtectionStatus.KNOX_LOCKED
                isOwner && liveOsSuspended -> AppProtectionStatus.OS_SUSPENDED_LOCKED
                isOwner -> AppProtectionStatus.OS_SUSPENDED_LOCKED
                isGuardReady -> AppProtectionStatus.APPLOCK_GUARD_LOCKED
                else -> AppProtectionStatus.PENDING_GUARD_PERMISSIONS
            }

            val isActivelyProtected = !isTempUnlocked && (isOwner || isGuardReady)

            ProtectedAppItem(
                packageName = entity.packageName,
                appName = entity.appName,
                protectionStatus = liveStatus,
                environmentType = compatibility.activeEnvironment,
                isOsEnforcedLockActive = isActivelyProtected,
                isTemporarilyUnlocked = isTempUnlocked,
                addedAtMillis = entity.addedAtMillis,
                lastLaunchedAtMillis = entity.lastLaunchedAtMillis
            )
        }
    }

    suspend fun configureVaultPin(pin: String): VaultOperationResult = withContext(Dispatchers.IO) {
        val validation = PinSecurityManager.validatePinStrength(pin)
        if (!validation.isValid) {
            return@withContext VaultOperationResult.Failure(
                title = "Weak PIN Rejected",
                reason = validation.errorMessage ?: "PIN does not meet minimum complexity requirements.",
                recovery = "Choose a non-sequential 6+ digit numeric PIN."
            )
        }
        val chars = pin.toCharArray()
        val derived = try {
            PinSecurityManager.derivePinHash(chars)
        } finally {
            chars.fill('\u0000')
        }
        securityPrefs.savePinHash(derived)
        logAudit(
            category = AuditCategory.AUTHENTICATION,
            severity = AuditSeverity.INFO,
            title = "Vault PIN configured",
            detail = "PBKDF2-HMAC-SHA256 verifier sealed with Android Keystore AES-256-GCM."
        )
        VaultOperationResult.Success("Vault PIN secured with Android Keystore encryption.")
    }

    suspend fun verifyVaultPin(candidatePin: String): VaultOperationResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val config = securityPrefs.configFlow.first()
        if (config.lockoutUntilMillis > now) {
            val remainingSec = ((config.lockoutUntilMillis - now) / 1000L).coerceAtLeast(1L)
            return@withContext VaultOperationResult.Failure(
                title = "Authentication Locked Out",
                reason = "Too many failed attempts. Wait ${remainingSec}s before trying again.",
                recovery = "Wait for cooldown expiry or verify with enrolled biometrics if enabled."
            )
        }

        val stored = securityPrefs.readPinHash()
            ?: return@withContext VaultOperationResult.Failure(
                title = "PIN Not Configured",
                reason = "No stored Vault PIN verifier found.",
                recovery = "Complete Security Setup to configure a Vault PIN."
            )

        val matched = PinSecurityManager.verifyPin(candidatePin.toCharArray(), stored)
        if (matched) {
            securityPrefs.recordSuccessfulAuth(now)
            logAudit(
                category = AuditCategory.AUTHENTICATION,
                severity = AuditSeverity.INFO,
                title = "Vault unlocked via PIN",
                detail = "Cryptographic PIN verified."
            )
            VaultOperationResult.Success("Vault unlocked.")
        } else {
            val (attempts, lockoutUntil) = securityPrefs.recordFailedAttempt(now)
            logAudit(
                category = AuditCategory.AUTHENTICATION,
                severity = if (lockoutUntil > now) AuditSeverity.CRITICAL else AuditSeverity.WARNING,
                title = "Failed PIN authentication attempt",
                detail = "Consecutive failures: $attempts${if (lockoutUntil > now) " (lockout triggered)" else ""}."
            )
            val reason = if (lockoutUntil > now) {
                val secs = ((lockoutUntil - now) / 1000L).coerceAtLeast(1L)
                "Incorrect PIN. Too many attempts — locked for ${secs}s."
            } else {
                val remaining = (PinSecurityManager.MAX_FAILED_ATTEMPTS_BEFORE_LOCKOUT - attempts).coerceAtLeast(1)
                "Incorrect PIN. $remaining attempt(s) remaining before temporary lockout."
            }
            VaultOperationResult.Failure(
                title = "Authentication Failed",
                reason = reason,
                recovery = "Re-enter your Vault PIN carefully."
            )
        }
    }

    suspend fun recordBiometricUnlockSuccess() = withContext(Dispatchers.IO) {
        securityPrefs.recordSuccessfulAuth(System.currentTimeMillis())
        logAudit(
            category = AuditCategory.AUTHENTICATION,
            severity = AuditSeverity.INFO,
            title = "Unlocked via Strong Biometric",
            detail = "Android BiometricPrompt (Class 3 Strong) verified user presence."
        )
    }

    suspend fun recordBiometricFailure(reason: String) = withContext(Dispatchers.IO) {
        logAudit(
            category = AuditCategory.AUTHENTICATION,
            severity = AuditSeverity.WARNING,
            title = "Biometric authentication failed",
            detail = reason.take(140)
        )
    }

    suspend fun setBiometricEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        securityPrefs.setBiometricEnabled(enabled)
        logAudit(
            category = AuditCategory.AUTHENTICATION,
            severity = AuditSeverity.INFO,
            title = if (enabled) "Biometric unlock enabled" else "Biometric unlock disabled",
            detail = "Vault PIN remains configured as cryptographic fallback."
        )
    }

    suspend fun setHideLockedNotifications(enabled: Boolean) = withContext(Dispatchers.IO) {
        securityPrefs.setHideLockedNotifications(enabled)
        val blockCompletely = securityPrefs.configFlow.first().blockLockedNotifications
        appLockGuard.syncNotificationPrivacyPrefs(
            hideEnabled = enabled,
            blockCompletely = blockCompletely
        )
        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.INFO,
            title = if (enabled) "Locked notification hiding enabled" else "Locked notification hiding disabled",
            detail = if (enabled) {
                "Notifications from locked apps will be hidden or blocked while locked."
            } else {
                "Locked app notifications will display normally."
            }
        )
    }

    suspend fun setBlockLockedNotifications(blockCompletely: Boolean) = withContext(Dispatchers.IO) {
        securityPrefs.setBlockLockedNotifications(blockCompletely)
        val hideEnabled = securityPrefs.configFlow.first().hideLockedNotifications
        appLockGuard.syncNotificationPrivacyPrefs(
            hideEnabled = hideEnabled,
            blockCompletely = blockCompletely
        )
        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.INFO,
            title = if (blockCompletely) "Locked notifications set to block completely" else "Locked notifications set to mask content",
            detail = if (blockCompletely) {
                "Locked app notifications are dismissed silently until unlocked."
            } else {
                "Locked app notifications appear with hidden message content."
            }
        )
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) = withContext(Dispatchers.IO) {
        securityPrefs.setAutoLockTimeout(timeout)
        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.INFO,
            title = "Auto-lock timeout updated",
            detail = "Vault background timeout set to ${timeout.label}. Locked apps always re-lock immediately on exit & screen off."
        )
    }

    suspend fun completeOnboarding() = withContext(Dispatchers.IO) {
        securityPrefs.setOnboardingCompleted(true)
        securityPrefs.recordSuccessfulAuth(System.currentTimeMillis())
        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.INFO,
            title = "Initial security setup completed",
            detail = "User entered KnoxVault AppLock command center."
        )
    }

    /**
     * Hybrid in-place locking (no dual apps, NO Device Owner blocker):
     *  - Always persists lock & activates Tier 1 AppLock Guard immediately when the
     *    OS-bound AccessibilityService is enabled (zero background notification).
     *  - Automatically upgrades to Tier 2 Samsung Knox ApplicationPolicy & OS suspension
     *    whenever Device Owner + KPE are present.
     */
    suspend fun lockAppInPlace(
        app: InstalledAppInfo,
        compatibility: DeviceCompatibilityReport
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        if (app.protectionStatus == AppProtectionStatus.UNSUPPORTED_APPLICATION) {
            return@withContext VaultOperationResult.Failure(
                title = "Unsupported System Package",
                reason = "${app.appName} is a critical OS package and cannot be locked.",
                recovery = "Select a user app like Instagram, WhatsApp, Snapchat, Telegram, or Gallery."
            )
        }

        val isOwner = compatibility.enterpriseStatus.isDeviceOwner || compatibility.enterpriseStatus.isProfileOwner
        val isKnoxActive = compatibility.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK
        val guardStatus = appLockGuard.inspectGuardStatus()

        val knoxResult = if (isKnoxActive && isOwner) {
            knoxService.lockAppWithKnoxPolicy(app.packageName, true)
        } else null

        val osResult = if (isOwner) {
            enterpriseService.lockAppInPlaceOsLevel(app.packageName)
        } else null

        appLockGuard.revokeSessionUnlock(app.packageName)

        val finalStatus = when {
            knoxResult is VaultOperationResult.Success -> AppProtectionStatus.KNOX_LOCKED
            osResult is VaultOperationResult.Success -> AppProtectionStatus.OS_SUSPENDED_LOCKED
            guardStatus.isGuardReady -> AppProtectionStatus.APPLOCK_GUARD_LOCKED
            else -> AppProtectionStatus.PENDING_GUARD_PERMISSIONS
        }

        protectedAppDao.upsert(
            ProtectedAppEntity(
                packageName = app.packageName,
                appName = app.appName,
                protectionStatus = finalStatus.name,
                environmentType = compatibility.activeEnvironment.name,
                addedAtMillis = System.currentTimeMillis()
            )
        )

        val allLocked = protectedAppDao.observeProtectedApps().first().map { it.packageName }.toSet()
        appLockGuard.syncMonitorService(allLocked)
        if (securityPrefs.configFlow.first().hideLockedNotifications) {
            appLockGuard.requestActiveNotificationRedaction()
        }

        logAudit(
            category = AuditCategory.APP_LIFECYCLE,
            severity = if (finalStatus == AppProtectionStatus.PENDING_GUARD_PERMISSIONS) {
                AuditSeverity.WARNING
            } else {
                AuditSeverity.INFO
            },
            title = "Locked ${app.appName}",
            detail = "Package=${app.packageName}, Mode=${finalStatus.label}"
        )

        when (finalStatus) {
            AppProtectionStatus.KNOX_LOCKED -> VaultOperationResult.Success(
                "${app.appName} is now locked with Samsung Knox OS Hard-Lock + instant Fingerprint/PIN protection."
            )
            AppProtectionStatus.OS_SUSPENDED_LOCKED -> VaultOperationResult.Success(
                "${app.appName} is now locked with Android OS Suspension + instant Fingerprint/PIN protection."
            )
            AppProtectionStatus.APPLOCK_GUARD_LOCKED -> VaultOperationResult.Success(
                "${app.appName} is now locked! Opening it immediately requires your Fingerprint or Vault PIN and re-locks the instant you exit or turn off the screen."
            )
            else -> VaultOperationResult.ActionRequired(
                title = "Enable Accessibility Service to Activate Lock Gate",
                guidance = "${app.appName} is added to your Lock List! Enable KnoxVault under Android Accessibility settings (takes 10 seconds — no PC, no ADB, zero background notification) so KnoxVault can lock it instantly."
            )
        }
    }

    /**
     * Unlocks a locked app for the current active session (works seamlessly in BOTH
     * Tier 1 AppLock Guard and Tier 2 Knox/OS Hard-Lock) and opens the real app directly.
     */
    suspend fun unlockAndLaunchApp(
        packageName: String,
        compatibility: DeviceCompatibilityReport
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val isOwner = compatibility.enterpriseStatus.isDeviceOwner || compatibility.enterpriseStatus.isProfileOwner

        if (isOwner) {
            if (compatibility.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK) {
                knoxService.unlockAppWithKnoxPolicy(packageName, true)
            }
            val unlockResult = enterpriseService.unlockAppInPlaceOsLevel(packageName)
            if (unlockResult !is VaultOperationResult.Success) {
                return@withContext unlockResult
            }
        }

        // Grant immediate single-session unlock so AppLockAccessibilityService lets the app open cleanly
        appLockGuard.grantSessionUnlock(packageName)

        protectedAppDao.updateStatus(
            packageName = packageName,
            status = AppProtectionStatus.TEMP_UNLOCKED.name,
            environmentType = compatibility.activeEnvironment.name
        )
        protectedAppDao.updateLastLaunched(packageName, System.currentTimeMillis())

        val launchResult = enterpriseService.launchAppDirectly(packageName)
        logAudit(
            category = AuditCategory.APP_LIFECYCLE,
            severity = AuditSeverity.INFO,
            title = "Unlocked & opened app",
            detail = "Package=$packageName unlocked for active session (auto re-locks on exit or screen off)."
        )
        launchResult
    }

    /**
     * Immediately re-locks a specific app across both Tier 1 Guard and Tier 2 Knox/OS.
     */
    suspend fun relockSingleApp(
        packageName: String,
        compatibility: DeviceCompatibilityReport
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val isOwner = compatibility.enterpriseStatus.isDeviceOwner || compatibility.enterpriseStatus.isProfileOwner
        val isKnoxActive = compatibility.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK
        val isGuardReady = appLockGuard.inspectGuardStatus().isGuardReady

        appLockGuard.revokeSessionUnlock(packageName)

        val knoxResult = if (isKnoxActive && isOwner) {
            knoxService.lockAppWithKnoxPolicy(packageName, true)
        } else null
        val osResult = if (isOwner) {
            enterpriseService.lockAppInPlaceOsLevel(packageName)
        } else null

        val newStatus = when {
            knoxResult is VaultOperationResult.Success -> AppProtectionStatus.KNOX_LOCKED
            osResult is VaultOperationResult.Success -> AppProtectionStatus.OS_SUSPENDED_LOCKED
            isGuardReady -> AppProtectionStatus.APPLOCK_GUARD_LOCKED
            else -> AppProtectionStatus.PENDING_GUARD_PERMISSIONS
        }
        protectedAppDao.updateStatus(packageName, newStatus.name, compatibility.activeEnvironment.name)
        appLockGuard.requestActiveNotificationRedaction()
        logAudit(
            category = AuditCategory.APP_LIFECYCLE,
            severity = AuditSeverity.INFO,
            title = "Re-locked app",
            detail = "Package=$packageName set to ${newStatus.label}."
        )
        VaultOperationResult.Success("Re-locked $packageName (${newStatus.label}).")
    }

    /**
     * Immediately re-locks EVERY tracked app across both Tier 1 Guard and Tier 2 Knox/OS,
     * and locks KnoxVault itself.
     */
    suspend fun relockAllAppsAndVault(
        compatibility: DeviceCompatibilityReport?
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val entities = protectedAppDao.observeProtectedApps().first()
        val isOwner = compatibility?.enterpriseStatus?.isDeviceOwner == true ||
            compatibility?.enterpriseStatus?.isProfileOwner == true
        val isKnoxActive = compatibility?.activeEnvironment == ActiveSecurityEnvironment.KNOX_OS_APPLOCK
        val isGuardReady = appLockGuard.inspectGuardStatus().isGuardReady

        appLockGuard.revokeAllSessionUnlocks()

        var lockedCount = 0
        for (entity in entities) {
            if (isOwner) {
                if (isKnoxActive) {
                    knoxService.lockAppWithKnoxPolicy(entity.packageName, true)
                }
                enterpriseService.lockAppInPlaceOsLevel(entity.packageName)
            }
            val targetStatus = when {
                isOwner && isKnoxActive -> AppProtectionStatus.KNOX_LOCKED
                isOwner -> AppProtectionStatus.OS_SUSPENDED_LOCKED
                isGuardReady -> AppProtectionStatus.APPLOCK_GUARD_LOCKED
                else -> AppProtectionStatus.PENDING_GUARD_PERMISSIONS
            }
            protectedAppDao.updateStatus(
                entity.packageName,
                targetStatus.name,
                compatibility?.activeEnvironment?.name ?: ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE.name
            )
            if (targetStatus != AppProtectionStatus.PENDING_GUARD_PERMISSIONS) {
                lockedCount++
            }
        }

        appLockGuard.syncMonitorService(entities.map { it.packageName }.toSet())
        appLockGuard.requestActiveNotificationRedaction()

        val engineLabel = when {
            isOwner && isKnoxActive -> "Samsung Knox OS Hard-Lock"
            isOwner -> "Android OS Hard-Lock"
            isGuardReady -> "KnoxVault AppLock Guard"
            else -> "KnoxVault"
        }

        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.INFO,
            title = "Lock All executed",
            detail = "Re-locked $lockedCount app(s) via $engineLabel."
        )
        VaultOperationResult.Success("Re-locked $lockedCount app(s) via $engineLabel and locked KnoxVault.")
    }

    /**
     * Removes an app from KnoxVault's lock list, ALWAYS unlocking it at both Knox/OS
     * and AppLock Guard levels first so no app is ever stranded.
     */
    suspend fun removeProtectedApp(
        packageName: String,
        compatibility: DeviceCompatibilityReport?
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val isOwner = compatibility?.enterpriseStatus?.isDeviceOwner == true ||
            compatibility?.enterpriseStatus?.isProfileOwner == true
        if (isOwner) {
            knoxService.unlockAppWithKnoxPolicy(packageName, true)
            enterpriseService.unlockAppInPlaceOsLevel(packageName)
        }
        appLockGuard.revokeSessionUnlock(packageName)
        appLockGuard.clearHiddenNotifications(packageName)
        protectedAppDao.deleteByPackageName(packageName)

        val remaining = protectedAppDao.observeProtectedApps().first().map { it.packageName }.toSet()
        appLockGuard.syncMonitorService(remaining)

        logAudit(
            category = AuditCategory.APP_LIFECYCLE,
            severity = AuditSeverity.INFO,
            title = "Removed app from KnoxVault Lock List",
            detail = "Package=$packageName unlocked and removed from AppLock."
        )
        VaultOperationResult.Success("Unlocked $packageName and removed it from KnoxVault AppLock.")
    }

    suspend fun activateKpeLicense(
        rawLicenseKey: String,
        compatibility: DeviceCompatibilityReport
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val isOwner = compatibility.enterpriseStatus.isDeviceOwner ||
            compatibility.enterpriseStatus.isProfileOwner

        val result = knoxService.activateKpeLicense(
            licenseKey = rawLicenseKey,
            isProfileOrDeviceOwner = isOwner
        )
        if (result !is VaultOperationResult.Failure || result.title != "Invalid KPE License Format") {
            securityPrefs.saveKpeLicenseKey(rawLicenseKey)
        }
        if (result is VaultOperationResult.Success) {
            knoxService.applyKpeContainerHardeningPolicies(isOwner)
        }

        logAudit(
            category = AuditCategory.KNOX_LICENSE,
            severity = when (result) {
                is VaultOperationResult.Success -> AuditSeverity.INFO
                is VaultOperationResult.ActionRequired -> AuditSeverity.WARNING
                is VaultOperationResult.Failure -> AuditSeverity.CRITICAL
            },
            title = "KPE license activation attempt",
            detail = when (result) {
                is VaultOperationResult.Success -> "Activation dispatched to Samsung KnoxEnterpriseLicenseManager."
                is VaultOperationResult.ActionRequired -> result.title
                is VaultOperationResult.Failure -> "${result.title}: ${result.reason}"
            }
        )
        result
    }

    suspend fun resetLocalVaultSetup() = withContext(Dispatchers.IO) {
        securityPrefs.resetLocalVaultConfig()
        appLockGuard.syncNotificationPrivacyPrefs(hideEnabled = false, blockCompletely = false)
        appLockGuard.clearHiddenNotifications(null)
        logAudit(
            category = AuditCategory.AUTHENTICATION,
            severity = AuditSeverity.WARNING,
            title = "Local Vault setup reset",
            detail = "Cleared local KnoxVault PIN and preferences."
        )
    }

    /**
     * PIN-protected safe escape hatch for personal devices:
     * 1. Cryptographically verifies the user's Vault PIN.
     * 2. Unlocks EVERY tracked and OS-suspended app at both Knox and Android OS levels.
     * 3. Clears the lock list and stops the Guardian Service.
     * 4. Releases Device Owner authorization so KnoxVault can be uninstalled normally without a factory reset.
     */
    suspend fun unlockAllAndReleaseDeviceOwner(
        candidatePin: String,
        compatibility: DeviceCompatibilityReport?
    ): VaultOperationResult = withContext(Dispatchers.IO) {
        val pinCheck = verifyVaultPin(candidatePin)
        if (pinCheck !is VaultOperationResult.Success) {
            return@withContext pinCheck
        }

        val trackedPackages = protectedAppDao.observeProtectedApps().first().map { it.packageName }
        val suspendedPackages = try {
            enterpriseService.discoverApplications()
                .filter { it.isOsSuspendedNow }
                .map { it.packageName }
        } catch (_: Throwable) {
            emptyList()
        }
        val allPackagesToUnlock = (trackedPackages + suspendedPackages).toSet()

        val isOwner = compatibility?.enterpriseStatus?.isDeviceOwner == true ||
            compatibility?.enterpriseStatus?.isProfileOwner == true ||
            enterpriseService.inspectEnterpriseProfileStatus().let { it.isDeviceOwner || it.isProfileOwner }

        for (pkg in allPackagesToUnlock) {
            if (isOwner) {
                knoxService.unlockAppWithKnoxPolicy(pkg, true)
                enterpriseService.unlockAppInPlaceOsLevel(pkg)
            }
        }

        appLockGuard.revokeAllSessionUnlocks()
        protectedAppDao.deleteAll()
        appLockGuard.syncMonitorService(emptySet())

        val releaseResult = enterpriseService.clearDeviceOwnerAuthorization()

        logAudit(
            category = AuditCategory.CONTAINER,
            severity = AuditSeverity.CRITICAL,
            title = "Device Owner release executed",
            detail = "Unlocked ${allPackagesToUnlock.size} app(s) and requested Device Owner removal."
        )

        if (releaseResult is VaultOperationResult.Success && allPackagesToUnlock.isNotEmpty()) {
            VaultOperationResult.Success(
                "Unlocked ${allPackagesToUnlock.size} app(s) and released Device Owner. ${releaseResult.message}"
            )
        } else {
            releaseResult
        }
    }

    suspend fun logAudit(
        category: AuditCategory,
        severity: AuditSeverity,
        title: String,
        detail: String
    ) {
        try {
            auditDao.insertEvent(
                SecurityAuditEntity(
                    timestampMillis = System.currentTimeMillis(),
                    category = category.name,
                    severity = severity.name,
                    title = title,
                    detail = detail
                )
            )
            auditDao.pruneOldEvents()
        } catch (_: Throwable) {
            // Never crash on audit logging failure
        }
    }

    companion object {
        private val SOCIAL_AND_POPULAR_PACKAGES = setOf(
            "com.instagram.android",
            "com.whatsapp",
            "com.snapchat.android",
            "org.telegram.messenger",
            "com.sec.android.gallery3d",
            "com.google.android.apps.photos",
            "com.facebook.orca",
            "com.discord",
            "org.thoughtcrime.securesms"
        )

        private val UNSUPPORTED_SYSTEM_PACKAGES = setOf(
            "com.android.settings",
            "com.android.systemui",
            "com.android.phone",
            "com.samsung.android.knox.containercore"
        )
    }
}
