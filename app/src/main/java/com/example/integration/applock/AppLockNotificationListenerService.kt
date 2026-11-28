package com.example.integration.applock

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.annotation.VisibleForTesting
import com.example.core.database.KnoxVaultDatabase
import com.example.core.datastore.EncryptedSecurityPreferences
import com.example.core.datastore.VaultSecurityConfig
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.SecondaryUserGuard
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Real Android NotificationListenerService that intercepts notifications for apps marked as
 * protected in the Room database (`protected_apps`), synchronously redacting their title,
 * content, and tickerText and cancelling the unredacted notification before it remains on
 * the status bar.
 */
class AppLockNotificationListenerService : NotificationListenerService() {

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    internal var databaseProvider: (Context) -> KnoxVaultDatabase = { ctx ->
        KnoxVaultDatabase.getInstance(ctx)
    }

    @VisibleForTesting
    internal var cancelNotificationOverride: ((StatusBarNotification) -> Unit)? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var collectorJob: Job? = null
    private var sweepJob: Job? = null
    private var dumpJob: Job? = null

    @Volatile
    private var hasHydratedFromPersistence = false

    @Volatile
    private var localHideEnabled = true

    @Volatile
    private var localBlockCompletely = false

    @Volatile
    private var localLockedPackages: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        if (SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(applicationContext)) return
        AppLockNotificationHelper.ensureChannel(applicationContext)
        if (LockedNotificationFastStore.hasSnapshot(applicationContext)) {
            localHideEnabled = LockedNotificationFastStore.readHideEnabledSync(applicationContext)
            localBlockCompletely = LockedNotificationFastStore.readBlockCompletelySync(applicationContext)
            localLockedPackages = LockedNotificationFastStore.readLockedPackagesSync(applicationContext)
            hasHydratedFromPersistence = true
        }
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "LISTENER_CREATE",
            detail = "hasSnapshot=$hasHydratedFromPersistence hide=$localHideEnabled block=$localBlockCompletely locked=${localLockedPackages.size}"
        )
        startObservingProtectedAppsAndPrefs()
        startObservingSweepRequests()
        startObservingDiagnosticDumpRequests()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(applicationContext)) return
        AppLockRuntimeState.setNotificationListenerConnected(true)
        AppLockNotificationHelper.ensureChannel(applicationContext)
        startObservingProtectedAppsAndPrefs()
        startObservingSweepRequests()
        startObservingDiagnosticDumpRequests()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "LISTENER_CONNECTED",
            detail = "NotificationListenerService bound by OS; activeNotifications=${runCatching { activeNotifications?.size }.getOrNull()}"
        )
        serviceScope.launch {
            if (!hasHydratedFromPersistence) {
                hydratePersistenceOnce()
            }
            if (localHideEnabled && localLockedPackages.isNotEmpty()) {
                redactActiveNotificationsSafely()
            }
        }
    }

    override fun onListenerDisconnected() {
        AppLockRuntimeState.setNotificationListenerConnected(false)
        collectorJob?.cancel()
        collectorJob = null
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "LISTENER_DISCONNECTED",
            detail = "NotificationListenerService disconnected from OS.",
            isProblem = true
        )
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        NotificationDiagnosticsLogger.logIncomingNotificationFields(sbn)
        if (sbn.packageName == packageName) return
        if (SecondaryUserGuard.isSecondaryOrDualAppUser(applicationContext)) return
        val notification = sbn.notification ?: return

        if (hasHydratedFromPersistence || LockedNotificationFastStore.hasSnapshot(applicationContext)) {
            if (!hasHydratedFromPersistence) {
                localHideEnabled = LockedNotificationFastStore.readHideEnabledSync(applicationContext)
                localBlockCompletely = LockedNotificationFastStore.readBlockCompletelySync(applicationContext)
                localLockedPackages = LockedNotificationFastStore.readLockedPackagesSync(applicationContext)
                hasHydratedFromPersistence = true
                // Also reconcile asynchronously against Room in the background without blocking main thread
                serviceScope.launch(ioDispatcher) { hydratePersistenceOnce() }
            }
            processNotification(sbn, notification, eventType = "POSTED")
            return
        }

        // Cold-start fallback before fast cache exists: hydrate from Room on IO and immediately redact
        serviceScope.launch(ioDispatcher) {
            hydratePersistenceOnce()
            processNotification(sbn, notification, eventType = "POSTED_ROOM_SYNC")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName &&
            sbn.id == AppLockNotificationHelper.MASKED_NOTIFICATION_ID &&
            !sbn.tag.isNullOrBlank()
        ) {
            AppLockNotificationHelper.onMaskedNotificationRemoved(sbn.tag)
        } else if (sbn.packageName != packageName) {
            AppLockNotificationHelper.onSourceNotificationRemoved(sbn.packageName, sbn.key)
            if (sbn.packageName in LockedNotificationFastStore.readLockedPackagesSync(applicationContext)) {
                NotificationDiagnosticsLogger.logListenerLifecycle(
                    event = "SOURCE_REMOVED",
                    detail = "pkg=${sbn.packageName} id=${sbn.id} key=${sbn.key}"
                )
            }
        }
    }

    override fun onDestroy() {
        AppLockRuntimeState.setNotificationListenerConnected(false)
        collectorJob?.cancel()
        sweepJob?.cancel()
        dumpJob?.cancel()
        serviceScope.cancel()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "LISTENER_DESTROY",
            detail = "AppLockNotificationListenerService destroyed."
        )
        super.onDestroy()
    }

    private fun startObservingProtectedAppsAndPrefs() {
        if (collectorJob?.isActive == true) return
        collectorJob = serviceScope.launch(ioDispatcher) {
            val crypto = KeystoreCryptoManager(applicationContext)
            val prefs = EncryptedSecurityPreferences(applicationContext, crypto)
            val dao = databaseProvider(applicationContext).protectedAppDao()

            combine(
                prefs.configFlow.catch { emit(VaultSecurityConfig()) },
                dao.observeProtectedApps().catch { emit(emptyList()) }
            ) { config, entities ->
                Triple(
                    config.hideLockedNotifications,
                    config.blockLockedNotifications,
                    entities.map { it.packageName }.toSet()
                )
            }.collectLatest { (hideEnabled, blockCompletely, lockedPackages) ->
                localHideEnabled = hideEnabled
                localBlockCompletely = blockCompletely
                localLockedPackages = lockedPackages
                hasHydratedFromPersistence = true

                LockedNotificationFastStore.updateAll(
                    context = applicationContext,
                    hideEnabled = hideEnabled,
                    blockCompletely = blockCompletely,
                    packages = lockedPackages
                )
                AppLockRuntimeState.syncLockedPackages(packages = lockedPackages)

                if (AppLockRuntimeState.isHideNotificationsEnabled() != hideEnabled) {
                    AppLockRuntimeState.setHideLockedNotifications(hideEnabled)
                }

                if (hideEnabled && lockedPackages.isNotEmpty()) {
                    redactActiveNotificationsSafely()
                } else if (!hideEnabled) {
                    AppLockNotificationHelper.clearAllHiddenNotifications(applicationContext)
                }
            }
        }
    }

    private fun startObservingSweepRequests() {
        if (sweepJob?.isActive == true) return
        sweepJob = serviceScope.launch {
            AppLockRuntimeState.redactionSweepRequests.collectLatest {
                if (!hasHydratedFromPersistence) {
                    hydratePersistenceOnce()
                } else {
                    localHideEnabled = LockedNotificationFastStore.readHideEnabledSync(applicationContext)
                    localBlockCompletely = LockedNotificationFastStore.readBlockCompletelySync(applicationContext)
                    localLockedPackages = LockedNotificationFastStore.readLockedPackagesSync(applicationContext)
                }
                if (localHideEnabled && localLockedPackages.isNotEmpty()) {
                    redactActiveNotificationsSafely()
                }
            }
        }
    }

    private fun startObservingDiagnosticDumpRequests() {
        if (dumpJob?.isActive == true) return
        dumpJob = serviceScope.launch {
            AppLockRuntimeState.diagnosticDumpRequests.collectLatest {
                if (!hasHydratedFromPersistence) {
                    hydratePersistenceOnce()
                }
                val current = try {
                    activeNotifications
                } catch (t: Throwable) {
                    NotificationDiagnosticsLogger.logListenerLifecycle(
                        event = "ACTIVE_DUMP_ERROR",
                        detail = "activeNotifications failed: ${t.javaClass.simpleName}: ${t.message}",
                        isProblem = true
                    )
                    null
                }
                if (current == null) {
                    NotificationDiagnosticsLogger.logListenerLifecycle(
                        event = "ACTIVE_DUMP",
                        detail = "activeNotifications returned null (connected=${AppLockRuntimeState.isNotificationListenerConnected.value})",
                        isProblem = true
                    )
                } else {
                    NotificationDiagnosticsLogger.logListenerLifecycle(
                        event = "ACTIVE_DUMP_START",
                        detail = "Inspecting ${current.size} active notification(s) across all apps"
                    )
                    current.forEach { sbn ->
                        if (sbn != null && sbn.packageName != packageName) {
                            val notification = sbn.notification
                            if (notification != null) {
                                processNotification(sbn, notification, eventType = "ACTIVE_DUMP")
                            }
                        }
                    }
                }
            }
        }
    }

    @VisibleForTesting
    internal suspend fun hydratePersistenceOnce() = withContext(ioDispatcher) {
        try {
            val crypto = KeystoreCryptoManager(applicationContext)
            val prefs = EncryptedSecurityPreferences(applicationContext, crypto)
            val dao = databaseProvider(applicationContext).protectedAppDao()
            val config = prefs.configFlow.first()
            val locked = dao.getAllProtectedPackageNames().toSet()
            localHideEnabled = config.hideLockedNotifications
            localBlockCompletely = config.blockLockedNotifications
            localLockedPackages = locked
            LockedNotificationFastStore.updateAll(
                context = applicationContext,
                hideEnabled = config.hideLockedNotifications,
                blockCompletely = config.blockLockedNotifications,
                packages = locked
            )
            AppLockRuntimeState.syncLockedPackages(packages = locked)
            AppLockRuntimeState.setHideLockedNotifications(config.hideLockedNotifications)
            hasHydratedFromPersistence = true
        } catch (_: Throwable) {
            // Safe fallback
        }
    }

    private fun processNotification(
        sbn: StatusBarNotification,
        notification: Notification,
        eventType: String
    ) {
        val targetPackage = sbn.packageName
        val hasSnapshot = LockedNotificationFastStore.hasSnapshot(applicationContext)
        val effectiveHide = if (hasSnapshot) {
            LockedNotificationFastStore.readHideEnabledSync(applicationContext)
        } else {
            localHideEnabled
        }
        val effectiveBlockCompletely = if (hasSnapshot) {
            LockedNotificationFastStore.readBlockCompletelySync(applicationContext)
        } else {
            localBlockCompletely
        }
        val effectiveLocked = buildSet {
            addAll(localLockedPackages)
            if (hasSnapshot) addAll(LockedNotificationFastStore.readLockedPackagesSync(applicationContext))
            addAll(AppLockRuntimeState.getLockedPackages())
        }

        val isLockedMatch = !targetPackage.isNullOrBlank() && targetPackage in effectiveLocked
        val guardRunning = AppLockRuntimeState.isServiceRunning.value ||
            AppLockRuntimeState.isAccessibilityConnected.value
        val tempUnlocked = guardRunning &&
            !targetPackage.isNullOrBlank() &&
            AppLockRuntimeState.isTemporarilyUnlocked(targetPackage)

        val shouldHide = AppLockNotificationHelper.shouldRedactNotification(
            targetPackage = targetPackage,
            ownPackage = packageName,
            isOngoing = sbn.isOngoing,
            flags = notification.flags,
            category = notification.category,
            hideEnabled = effectiveHide,
            lockedPackages = effectiveLocked,
            isTemporarilyUnlocked = tempUnlocked
        )

        if (!shouldHide) {
            val skipReason = when {
                !effectiveHide -> "hide_disabled"
                !isLockedMatch -> "package_not_locked"
                tempUnlocked -> "session_temporarily_unlocked"
                sbn.isOngoing -> "sbn_isOngoing"
                (notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 -> "flag_foreground_service"
                (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 -> "flag_ongoing_event"
                notification.category == Notification.CATEGORY_CALL -> "category_call"
                notification.category == Notification.CATEGORY_TRANSPORT -> "category_transport"
                else -> "unknown"
            }
            NotificationDiagnosticsLogger.logStatusBarNotification(
                eventType = eventType,
                sbn = sbn,
                evaluation = NotificationRedactionEvaluation(
                    hasSnapshot = hasSnapshot,
                    hideEnabled = effectiveHide,
                    blockCompletely = effectiveBlockCompletely,
                    isLockedPackage = isLockedMatch,
                    isServiceRunning = guardRunning,
                    isTemporarilyUnlocked = tempUnlocked,
                    shouldRedact = false,
                    skipReason = skipReason,
                    actionTaken = "IGNORED($skipReason)"
                )
            )
            return
        }

        // 1. Redact content, title, and tickerText immediately on the intercepted notification
        AppLockNotificationHelper.redactNotificationInPlace(
            context = applicationContext,
            notification = notification,
            packageName = targetPackage
        )

        // 2. Synchronously cancel the source notification so unredacted details never stay on the status bar
        val cancelError = cancelOriginalNotificationSafely(sbn)

        if (effectiveBlockCompletely) {
            AppLockNotificationHelper.clearHiddenNotification(applicationContext, targetPackage)
            NotificationDiagnosticsLogger.logStatusBarNotification(
                eventType = eventType,
                sbn = sbn,
                evaluation = NotificationRedactionEvaluation(
                    hasSnapshot = hasSnapshot,
                    hideEnabled = effectiveHide,
                    blockCompletely = true,
                    isLockedPackage = isLockedMatch,
                    isServiceRunning = guardRunning,
                    isTemporarilyUnlocked = tempUnlocked,
                    shouldRedact = true,
                    skipReason = null,
                    actionTaken = if (cancelError == null) "CANCELLED_AND_BLOCKED" else "CANCEL_FAILED_BLOCK_MODE",
                    errorDetail = cancelError
                )
            )
            return
        }

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val sourceColor = notification.color
        AppLockNotificationHelper.postMaskedNotification(
            context = applicationContext,
            packageName = targetPackage,
            sbnKey = sbn.key,
            isGroupSummary = isGroupSummary,
            sourceAccentColor = sourceColor
        )
        NotificationDiagnosticsLogger.logStatusBarNotification(
            eventType = eventType,
            sbn = sbn,
            evaluation = NotificationRedactionEvaluation(
                hasSnapshot = hasSnapshot,
                hideEnabled = effectiveHide,
                blockCompletely = false,
                isLockedPackage = isLockedMatch,
                isServiceRunning = guardRunning,
                isTemporarilyUnlocked = tempUnlocked,
                shouldRedact = true,
                skipReason = null,
                actionTaken = if (cancelError == null) {
                    "CANCELLED_AND_MASKED(summary=$isGroupSummary)"
                } else {
                    "CANCEL_FAILED_BUT_MASKED"
                },
                errorDetail = cancelError
            )
        )
    }

    private fun redactActiveNotificationsSafely() {
        val current = try {
            activeNotifications
        } catch (_: Throwable) {
            null
        } ?: return

        current.forEach { sbn ->
            if (sbn == null || sbn.packageName == packageName) return@forEach
            val notification = sbn.notification ?: return@forEach
            processNotification(sbn, notification, eventType = "SWEEP")
        }
    }

    private fun cancelOriginalNotificationSafely(sbn: StatusBarNotification): String? {
        val override = cancelNotificationOverride
        if (override != null) {
            return try {
                override(sbn)
                null
            } catch (t: Throwable) {
                "${t.javaClass.simpleName}:${t.message}"
            }
        }
        return try {
            cancelNotification(sbn.key)
            null
        } catch (primaryErr: Throwable) {
            try {
                @Suppress("DEPRECATION")
                cancelNotification(sbn.packageName, sbn.tag, sbn.id)
                null
            } catch (fallbackErr: Throwable) {
                "primary=${primaryErr.javaClass.simpleName}:${primaryErr.message}; fallback=${fallbackErr.javaClass.simpleName}:${fallbackErr.message}"
            }
        }
    }
}
