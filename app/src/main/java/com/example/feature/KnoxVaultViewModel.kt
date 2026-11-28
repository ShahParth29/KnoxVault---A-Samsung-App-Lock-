package com.example.feature

import android.app.Application
import android.content.Intent
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppFilterCategory
import com.example.core.common.AppProtectionStatus
import com.example.core.common.AutoLockTimeout
import com.example.core.common.DeviceCompatibilityReport
import com.example.core.common.InstalledAppInfo
import com.example.core.common.ProtectedAppItem
import com.example.core.common.SecurityAuditItem
import com.example.core.common.VaultOperationResult
import com.example.core.database.KnoxVaultDatabase
import com.example.core.database.ProtectedAppEntity
import com.example.core.datastore.EncryptedSecurityPreferences
import com.example.core.datastore.VaultSecurityConfig
import com.example.core.security.KeystoreCryptoManager
import com.example.data.repository.KnoxVaultRepository
import com.example.integration.applock.AppLockMonitorState
import com.example.integration.applock.AppLockRuntimeState
import com.example.integration.applock.NotificationDiagnosticEntry
import com.example.integration.applock.NotificationDiagnosticsLogger
import com.example.integration.applock.RealAppLockGuardController
import com.example.integration.biometric.BiometricAuthService
import com.example.integration.biometric.RealBiometricAuthService
import com.example.integration.enterprise.RealEnterpriseProfileService
import com.example.integration.knox.RealKnoxContainerService
import com.example.integration.seams.RealSeamsService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class KnoxVaultUiState(
    val isInitialized: Boolean = false,
    val isVaultUnlocked: Boolean = false,
    val securityConfig: VaultSecurityConfig = VaultSecurityConfig(),
    val compatibility: DeviceCompatibilityReport? = null,
    val monitorState: AppLockMonitorState = AppLockMonitorState.Stopped,
    val deviceOwnerSetupCommand: String = "",
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val protectedApps: List<ProtectedAppItem> = emptyList(),
    val auditEvents: List<SecurityAuditItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: AppFilterCategory = AppFilterCategory.ALL,
    val isRefreshing: Boolean = false,
    val authFeedbackError: String? = null,
    val snackbarMessage: String? = null,
    val activeBanner: VaultOperationResult? = null,
    val isListenerConnected: Boolean = false,
    val isAccessibilityConnected: Boolean = false,
    val diagnosticLogcatEnabled: Boolean = true,
    val diagnosticEntries: List<NotificationDiagnosticEntry> = emptyList()
) {
    val filteredInstalledApps: List<InstalledAppInfo>
        get() {
            val query = searchQuery.trim().lowercase()
            return installedApps.filter { app ->
                val matchesSearch = query.isEmpty() ||
                    app.appName.lowercase().contains(query) ||
                    app.packageName.lowercase().contains(query)
                val matchesFilter = when (selectedFilter) {
                    AppFilterCategory.ALL -> true
                    AppFilterCategory.SOCIAL_MESSAGING -> app.isSocialOrMessaging
                    AppFilterCategory.LOCKED -> app.isTrackedInVault
                    AppFilterCategory.UNLOCKED -> !app.isTrackedInVault &&
                        app.protectionStatus != AppProtectionStatus.UNSUPPORTED_APPLICATION
                    AppFilterCategory.UNSUPPORTED -> app.protectionStatus == AppProtectionStatus.UNSUPPORTED_APPLICATION
                }
                matchesSearch && matchesFilter
            }
        }
}

class KnoxVaultViewModel(application: Application) : AndroidViewModel(application) {

    private val cryptoManager = KeystoreCryptoManager(application)
    private val securityPrefs = EncryptedSecurityPreferences(application, cryptoManager)
    private val database = KnoxVaultDatabase.getInstance(application)
    private val appLockGuard = RealAppLockGuardController(application)
    private val enterpriseService = RealEnterpriseProfileService(application)
    private val knoxService = RealKnoxContainerService(application)
    private val seamsService = RealSeamsService()
    private val biometricService: BiometricAuthService = RealBiometricAuthService(application)

    private val repository = KnoxVaultRepository(
        protectedAppDao = database.protectedAppDao(),
        auditDao = database.securityAuditDao(),
        securityPrefs = securityPrefs,
        cryptoManager = cryptoManager,
        appLockGuard = appLockGuard,
        enterpriseService = enterpriseService,
        knoxService = knoxService,
        seamsService = seamsService,
        biometricService = biometricService
    )

    private val _uiState = MutableStateFlow(
        KnoxVaultUiState(deviceOwnerSetupCommand = repository.getDeviceOwnerSetupCommand())
    )
    val uiState: StateFlow<KnoxVaultUiState> = _uiState.asStateFlow()

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, throwable ->
        _uiState.update {
            it.copy(
                isInitialized = true,
                isRefreshing = false,
                snackbarMessage = "Unexpected error (${throwable.javaClass.simpleName}). Try refreshing."
            )
        }
    }

    private fun safeLaunch(block: suspend CoroutineScope.() -> Unit) {
        viewModelScope.launch(coroutineErrorHandler, block = block)
    }

    private var lastBackgroundTimestampMillis: Long = 0L
    private var latestTrackedEntities: List<ProtectedAppEntity> = emptyList()

    init {
        observePersistenceStreams()
        refreshAllDiagnosticsAndApps(recordAudit = true)
    }

    private fun observePersistenceStreams() {
        safeLaunch {
            AppLockRuntimeState.monitorState.collectLatest { state ->
                _uiState.update { it.copy(monitorState = state) }
            }
        }

        safeLaunch {
            AppLockRuntimeState.isNotificationListenerConnected.collectLatest { connected ->
                _uiState.update { it.copy(isListenerConnected = connected) }
            }
        }

        safeLaunch {
            AppLockRuntimeState.isAccessibilityConnected.collectLatest { connected ->
                _uiState.update { it.copy(isAccessibilityConnected = connected) }
            }
        }

        safeLaunch {
            NotificationDiagnosticsLogger.logcatEnabled.collectLatest { enabled ->
                _uiState.update { it.copy(diagnosticLogcatEnabled = enabled) }
            }
        }

        safeLaunch {
            NotificationDiagnosticsLogger.entries.collectLatest { entries ->
                _uiState.update { it.copy(diagnosticEntries = entries) }
            }
        }

        safeLaunch {
            repository.securityConfigFlow
                .catch { emit(VaultSecurityConfig()) }
                .collectLatest { config ->
                    appLockGuard.syncNotificationPrivacyPrefs(
                        hideEnabled = config.hideLockedNotifications,
                        blockCompletely = config.blockLockedNotifications
                    )
                    _uiState.update { current ->
                        current.copy(
                            isInitialized = true,
                            securityConfig = config,
                            isVaultUnlocked = if (!config.onboardingCompleted) true else current.isVaultUnlocked
                        )
                    }
                }
        }

        safeLaunch {
            repository.auditEventsFlow
                .catch { emit(emptyList()) }
                .collectLatest { events ->
                    _uiState.update { it.copy(auditEvents = events) }
                }
        }

        safeLaunch {
            repository.observeProtectedApps()
                .catch { emit(emptyList()) }
                .collectLatest { entities ->
                    latestTrackedEntities = entities
                    repository.syncGuardMonitor(entities)
                    val compat = _uiState.value.compatibility
                    if (compat != null) {
                        val mappedProtected = repository.mapProtectedAppsWithLiveVerification(entities, compat)
                        val catalog = repository.loadInstalledAppsCatalog(compat, entities)
                        _uiState.update {
                            it.copy(
                                protectedApps = mappedProtected,
                                installedApps = catalog
                            )
                        }
                    }
                }
        }
    }

    fun refreshAllDiagnosticsAndApps(recordAudit: Boolean = true) {
        safeLaunch {
            _uiState.update { it.copy(isRefreshing = true) }
            repository.syncGuardMonitor(latestTrackedEntities)
            val report = repository.evaluateDeviceCompatibility(recordAudit = recordAudit)
            val catalog = repository.loadInstalledAppsCatalog(report, latestTrackedEntities, forceRefresh = true)
            val protectedList = repository.mapProtectedAppsWithLiveVerification(latestTrackedEntities, report)
            _uiState.update {
                it.copy(
                    compatibility = report,
                    installedApps = catalog,
                    protectedApps = protectedList,
                    isRefreshing = false
                )
            }
        }
    }

    fun getAccessibilitySettingsIntent(): Intent =
        repository.getAccessibilitySettingsIntent()

    fun getOverlayPermissionSettingsIntent(): Intent =
        repository.getOverlayPermissionSettingsIntent()

    fun getNotificationSettingsIntent(): Intent =
        repository.getNotificationSettingsIntent()

    fun getNotificationListenerSettingsIntent(): Intent =
        repository.getNotificationListenerSettingsIntent()

    fun getAppInfoSettingsIntent(): Intent =
        repository.getAppInfoSettingsIntent()

    fun getWorkProfileSettingsIntent(): Intent =
        repository.getWorkProfileSettingsIntent()

    fun triggerNotificationDiagnosticScan() {
        repository.requestNotificationDiagnosticDump()
        refreshAllDiagnosticsAndApps(recordAudit = false)
        _uiState.update {
            it.copy(snackbarMessage = "Active notifications scanned & logged to Logcat (${NotificationDiagnosticsLogger.TAG})")
        }
    }

    fun toggleDiagnosticLogcat(enabled: Boolean) {
        NotificationDiagnosticsLogger.setLogcatEnabled(enabled)
    }

    fun clearNotificationDiagnostics() {
        NotificationDiagnosticsLogger.clearEntries()
    }

    fun buildNotificationDiagnosticReport(): String {
        val state = _uiState.value
        val guard = state.compatibility?.appLockGuardStatus
        return NotificationDiagnosticsLogger.buildDiagnosticReportText(
            context = getApplication(),
            listenerConnected = state.isListenerConnected,
            listenerPermissionGranted = guard?.hasNotificationListenerAccess == true,
            accessibilityConnected = state.isAccessibilityConnected,
            accessibilityPermissionEnabled = guard?.hasAccessibilityAccess == true,
            lockedPackages = state.protectedApps.map { it.packageName }.toSet(),
            hideEnabled = state.securityConfig.hideLockedNotifications,
            blockCompletely = state.securityConfig.blockLockedNotifications
        )
    }

    fun onAppBackgrounded() {
        lastBackgroundTimestampMillis = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        if (!AppLockRuntimeState.isServiceRunning.value) {
            AppLockRuntimeState.revokeAllSessionUnlocks(
                hasRequiredPermissions = false,
                isScreenInteractive = true
            )
        }
        val state = _uiState.value
        if (!state.securityConfig.onboardingCompleted || !state.securityConfig.hasPinConfigured) return
        if (lastBackgroundTimestampMillis == 0L) return

        val elapsed = System.currentTimeMillis() - lastBackgroundTimestampMillis
        val timeoutMillis = state.securityConfig.autoLockTimeout.durationMillis
        if (elapsed >= timeoutMillis) {
            safeLaunch {
                repository.relockAllAppsAndVault(state.compatibility)
                _uiState.update { it.copy(isVaultUnlocked = false, authFeedbackError = null) }
            }
        }
        refreshAllDiagnosticsAndApps(recordAudit = false)
    }

    fun configurePin(pin: String, showSnackbar: Boolean = true, onConfigured: () -> Unit = {}) {
        safeLaunch {
            val result = repository.configureVaultPin(pin)
            if (result is VaultOperationResult.Success) {
                if (showSnackbar) {
                    _uiState.update { it.copy(snackbarMessage = "Vault PIN saved") }
                }
                onConfigured()
            } else {
                _uiState.update { it.copy(activeBanner = result) }
            }
        }
    }

    fun unlockWithPin(pin: String) {
        safeLaunch {
            val result = repository.verifyVaultPin(pin)
            when (result) {
                is VaultOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isVaultUnlocked = true,
                            authFeedbackError = null
                        )
                    }
                }
                is VaultOperationResult.Failure -> {
                    _uiState.update { it.copy(authFeedbackError = result.reason) }
                }
                is VaultOperationResult.ActionRequired -> {
                    _uiState.update { it.copy(authFeedbackError = result.guidance) }
                }
            }
        }
    }

    fun resetVaultSetup() {
        safeLaunch {
            repository.resetLocalVaultSetup()
            _uiState.update {
                it.copy(
                    isVaultUnlocked = true,
                    authFeedbackError = null,
                    snackbarMessage = "Vault PIN cleared. Set a new PIN."
                )
            }
        }
    }

    fun triggerBiometricUnlock(activity: FragmentActivity) {
        biometricService.authenticate(
            activity = activity,
            onSuccess = {
                safeLaunch {
                    repository.recordBiometricUnlockSuccess()
                    _uiState.update {
                        it.copy(
                            isVaultUnlocked = true,
                            authFeedbackError = null
                        )
                    }
                }
            },
            onFailure = { reason ->
                safeLaunch {
                    repository.recordBiometricFailure(reason)
                    _uiState.update { it.copy(authFeedbackError = reason) }
                }
            },
            onFallbackToPin = {
                _uiState.update { it.copy(authFeedbackError = null) }
            }
        )
    }

    fun toggleBiometricEnabled(enabled: Boolean) {
        safeLaunch {
            val bioCap = _uiState.value.compatibility?.biometricStatus
            if (enabled && bioCap?.strongBiometricAvailable != true) {
                _uiState.update {
                    it.copy(
                        snackbarMessage = bioCap?.statusDetail
                            ?: "Enroll a fingerprint in Android Settings first."
                    )
                }
                return@safeLaunch
            }
            repository.setBiometricEnabled(enabled)
        }
    }

    fun toggleHideLockedNotifications(enabled: Boolean) {
        safeLaunch {
            repository.setHideLockedNotifications(enabled)
            val hasAccess = _uiState.value.compatibility?.appLockGuardStatus?.hasNotificationListenerAccess == true
            val blockCompletely = _uiState.value.securityConfig.blockLockedNotifications
            val msg = when {
                enabled && hasAccess && blockCompletely -> "Locked app notifications blocked"
                enabled && hasAccess -> "Locked app notification content hidden"
                enabled -> "Allow Notification access to hide or block locked notifications"
                else -> "Notification hiding turned off"
            }
            _uiState.update { it.copy(snackbarMessage = msg) }
        }
    }

    fun toggleBlockLockedNotifications(blockCompletely: Boolean) {
        safeLaunch {
            repository.setBlockLockedNotifications(blockCompletely)
            val hasAccess = _uiState.value.compatibility?.appLockGuardStatus?.hasNotificationListenerAccess == true
            val msg = when {
                !hasAccess -> "Allow Notification access to apply notification blocking"
                blockCompletely -> "Locked app notifications will be blocked completely"
                else -> "Locked app notifications will show with content hidden"
            }
            _uiState.update { it.copy(snackbarMessage = msg) }
        }
    }

    fun updateAutoLockTimeout(timeout: AutoLockTimeout) {
        safeLaunch {
            repository.setAutoLockTimeout(timeout)
            _uiState.update { it.copy(snackbarMessage = "Auto-lock set to ${timeout.label}") }
        }
    }

    fun completeOnboardingSetup(onCompleted: () -> Unit = {}) {
        safeLaunch {
            repository.completeOnboarding()
            _uiState.update { current ->
                current.copy(
                    securityConfig = current.securityConfig.copy(onboardingCompleted = true),
                    isVaultUnlocked = true
                )
            }
            onCompleted()
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateFilterCategory(category: AppFilterCategory) {
        _uiState.update { it.copy(selectedFilter = category) }
    }

    /**
     * Direct Switch toggle handler backed by Room ProtectedAppDao.
     * Uses lightweight Snackbar feedback instead of blocking modal popups.
     */
    fun toggleAppProtection(app: InstalledAppInfo, enabled: Boolean) {
        if (app.protectionStatus == AppProtectionStatus.UNSUPPORTED_APPLICATION) {
            _uiState.update {
                it.copy(snackbarMessage = "${app.appName} is a system package and cannot be locked.")
            }
            return
        }
        val compat = _uiState.value.compatibility ?: return
        safeLaunch {
            if (enabled) {
                val result = repository.lockAppInPlace(app, compat)
                val msg = when (result) {
                    is VaultOperationResult.Success -> "${app.appName} locked"
                    is VaultOperationResult.ActionRequired -> "${app.appName} added — allow permissions above to enforce lock"
                    is VaultOperationResult.Failure -> result.reason
                }
                _uiState.update { it.copy(snackbarMessage = msg) }
            } else {
                repository.removeProtectedApp(app.packageName, compat)
                _uiState.update { it.copy(snackbarMessage = "${app.appName} unlocked") }
            }
        }
    }

    fun lockAppInPlace(app: InstalledAppInfo) {
        toggleAppProtection(app, true)
    }

    fun unlockAndLaunchProtectedApp(packageName: String) {
        val compat = _uiState.value.compatibility ?: return
        safeLaunch {
            val result = repository.unlockAndLaunchApp(packageName, compat)
            if (result is VaultOperationResult.Failure) {
                _uiState.update { it.copy(snackbarMessage = result.reason) }
            }
        }
    }

    fun relockSingleProtectedApp(packageName: String) {
        val compat = _uiState.value.compatibility ?: return
        safeLaunch {
            repository.relockSingleApp(packageName, compat)
            _uiState.update { it.copy(snackbarMessage = "App re-locked") }
        }
    }

    fun removeProtectedApp(packageName: String) {
        safeLaunch {
            repository.removeProtectedApp(packageName, _uiState.value.compatibility)
            _uiState.update { it.copy(snackbarMessage = "App unlocked") }
        }
    }

    fun lockVaultAndContainer() {
        safeLaunch {
            repository.relockAllAppsAndVault(_uiState.value.compatibility)
            _uiState.update {
                it.copy(
                    isVaultUnlocked = if (it.securityConfig.hasPinConfigured) false else it.isVaultUnlocked,
                    snackbarMessage = "All locked apps secured"
                )
            }
        }
    }

    fun activateKpeLicense(licenseKey: String) {
        val compat = _uiState.value.compatibility ?: return
        safeLaunch {
            val result = repository.activateKpeLicense(licenseKey, compat)
            _uiState.update { it.copy(activeBanner = result) }
            refreshAllDiagnosticsAndApps(recordAudit = false)
        }
    }

    fun unlockAllAndRemoveDeviceOwner(pin: String) {
        safeLaunch {
            val result = repository.unlockAllAndReleaseDeviceOwner(pin, _uiState.value.compatibility)
            _uiState.update { it.copy(activeBanner = result) }
            refreshAllDiagnosticsAndApps(recordAudit = true)
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(activeBanner = null) }
    }

    fun showSnackbarMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun dismissSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
