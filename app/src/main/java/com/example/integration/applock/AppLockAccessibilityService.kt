package com.example.integration.applock

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationManagerCompat
import com.example.core.database.KnoxVaultDatabase
import com.example.core.security.SecondaryUserGuard
import com.example.feature.applock.AppLockGateActivity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * OS-bound AccessibilityService that powers KnoxVault App Lock with zero foreground-service
 * notification and survives closing KnoxVault from Recent Apps.
 *
 * Privacy guarantee: `canRetrieveWindowContent` is `false` — KnoxVault never reads on-screen text
 * or user inputs; it only observes top-level window package transitions to launch the Lock Gate.
 */
class AppLockAccessibilityService : AccessibilityService() {

    @VisibleForTesting
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    @VisibleForTesting
    internal var databaseProvider: (Context) -> KnoxVaultDatabase = { ctx ->
        KnoxVaultDatabase.getInstance(ctx)
    }

    @VisibleForTesting
    internal var launchLockGateOverride: ((String) -> Unit)? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var roomJob: Job? = null
    private var isScreenReceiverRegistered = false

    @Volatile
    private var cachedImePackages: Set<String> = emptySet()

    @Volatile
    private var lastImeRefreshMillis: Long = 0L

    @Volatile
    private var lastObservedAppPackage: String? = null

    @VisibleForTesting
    internal fun handleScreenIntentAction(action: String?) {
        when (action) {
            Intent.ACTION_SCREEN_OFF -> {
                AppLockRuntimeState.stateMachine.dispatch(AppLockServiceEvent.ScreenTurnedOff)
                AppLockRuntimeState.revokeAllSessionUnlocks(
                    hasRequiredPermissions = true,
                    isScreenInteractive = false
                )
                AppLockRuntimeState.requestActiveNotificationRedaction()
            }
            Intent.ACTION_SCREEN_ON -> {
                AppLockRuntimeState.stateMachine.dispatch(
                    AppLockServiceEvent.ScreenTurnedOn(hasRequiredPermissions = true)
                )
                ensureNotificationListenerBoundSafely()
            }
            Intent.ACTION_USER_PRESENT -> {
                AppLockRuntimeState.stateMachine.dispatch(
                    AppLockServiceEvent.ScreenTurnedOn(hasRequiredPermissions = true)
                )
                ensureNotificationListenerBoundSafely()
                val lastPkg = lastObservedAppPackage
                if (!lastPkg.isNullOrBlank() && !isKeyguardLockedSafely()) {
                    val targetToLock = AppLockRuntimeState.evaluateForegroundPackage(
                        foregroundPackage = lastPkg,
                        ownPackageName = packageName
                    )
                    if (targetToLock != null) {
                        NotificationDiagnosticsLogger.logAccessibilityTransition(
                            eventPackage = lastPkg,
                            eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                            className = "ACTION_USER_PRESENT",
                            outcome = "LAUNCH_LOCK_GATE($targetToLock)"
                        )
                        launchLockGate(targetToLock)
                    }
                }
            }
        }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handleScreenIntentAction(intent?.action)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(applicationContext)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                disableSelf()
            }
            return
        }

        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 50L
        }

        // Hydrate fast cache immediately so lock enforcement works right after process death
        val cachedPackages = if (LockedNotificationFastStore.hasSnapshot(applicationContext)) {
            LockedNotificationFastStore.readLockedPackagesSync(applicationContext)
        } else {
            emptySet()
        }
        AppLockRuntimeState.setAccessibilityConnected(true)
        AppLockRuntimeState.setServiceRunning(true)
        AppLockRuntimeState.syncLockedPackages(
            packages = cachedPackages,
            hasRequiredPermissions = true,
            isScreenInteractive = queryIsScreenInteractive()
        )

        registerScreenReceiver()
        observeProtectedAppsInRoom()
        ensureNotificationListenerBoundSafely()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "ACCESSIBILITY_CONNECTED",
            detail = "Zero-background AppLock AccessibilityService bound; cachedLocked=${cachedPackages.size}"
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (SecondaryUserGuard.isSecondaryOrDualAppUser(applicationContext)) return

        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            return
        }

        val eventPackage = event.packageName?.toString()?.trim()
        if (eventPackage.isNullOrBlank()) return

        if (shouldIgnoreTransientWindow(eventPackage, event)) {
            return
        }

        lastObservedAppPackage = eventPackage

        // Ensure runtime fast snapshot is loaded even if Room coroutine hasn't emitted yet
        if (AppLockRuntimeState.getLockedPackages().isEmpty() &&
            LockedNotificationFastStore.hasSnapshot(applicationContext)
        ) {
            val fastPackages = LockedNotificationFastStore.readLockedPackagesSync(applicationContext)
            if (fastPackages.isNotEmpty()) {
                AppLockRuntimeState.syncLockedPackages(
                    packages = fastPackages,
                    hasRequiredPermissions = true,
                    isScreenInteractive = queryIsScreenInteractive()
                )
            }
        }

        val targetToLock = AppLockRuntimeState.evaluateForegroundPackage(
            foregroundPackage = eventPackage,
            ownPackageName = packageName
        )
        if (targetToLock != null) {
            NotificationDiagnosticsLogger.logAccessibilityTransition(
                eventPackage = eventPackage,
                eventType = eventType,
                className = event.className?.toString(),
                outcome = "LAUNCH_LOCK_GATE($targetToLock)"
            )
            launchLockGate(targetToLock)
        }
    }

    override fun onInterrupt() {
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "ACCESSIBILITY_INTERRUPTED",
            detail = "AccessibilityService interrupted by OS.",
            isProblem = true
        )
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AppLockRuntimeState.setAccessibilityConnected(false)
        AppLockRuntimeState.setServiceRunning(false)
        unregisterScreenReceiver()
        roomJob?.cancel()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "ACCESSIBILITY_UNBOUND",
            detail = "AccessibilityService unbound by OS.",
            isProblem = true
        )
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        AppLockRuntimeState.setAccessibilityConnected(false)
        AppLockRuntimeState.setServiceRunning(false)
        unregisterScreenReceiver()
        roomJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    @VisibleForTesting
    internal fun observeProtectedAppsInRoom() {
        roomJob?.cancel()
        roomJob = serviceScope.launch(ioDispatcher) {
            val dao = databaseProvider(applicationContext).protectedAppDao()
            runCatching { dao.getAllProtectedPackageNames().toSet() }
                .getOrNull()
                ?.let { initialPackages ->
                    LockedNotificationFastStore.updateLockedPackages(applicationContext, initialPackages)
                    AppLockRuntimeState.syncLockedPackages(
                        packages = initialPackages,
                        hasRequiredPermissions = true,
                        isScreenInteractive = queryIsScreenInteractive()
                    )
                }
            dao.observeProtectedApps()
                .catch { emit(emptyList()) }
                .collectLatest { entities ->
                    val packages = entities.map { it.packageName }.toSet()
                    LockedNotificationFastStore.updateLockedPackages(applicationContext, packages)
                    AppLockRuntimeState.syncLockedPackages(
                        packages = packages,
                        hasRequiredPermissions = true,
                        isScreenInteractive = queryIsScreenInteractive()
                    )
                }
        }
    }

    private fun shouldIgnoreTransientWindow(packageName: String, event: AccessibilityEvent): Boolean {
        if (packageName == this.packageName) return true
        if (packageName in IGNORED_OVERLAY_PACKAGES) return true

        // Ignore software keyboard / IME windows so typing inside an unlocked app never re-locks it
        refreshImePackagesIfNeeded()
        if (packageName in cachedImePackages) return true

        val className = event.className?.toString().orEmpty()
        if (packageName == "android" && !className.contains("Resolver", ignoreCase = true)) {
            return true
        }
        return false
    }

    private fun refreshImePackagesIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastImeRefreshMillis < 60_000L && cachedImePackages.isNotEmpty()) return
        lastImeRefreshMillis = now
        cachedImePackages = try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet().orEmpty()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    private fun launchLockGate(targetPackageName: String) {
        val override = launchLockGateOverride
        if (override != null) {
            override(targetPackageName)
            return
        }
        try {
            val gateIntent = Intent(applicationContext, AppLockGateActivity::class.java).apply {
                putExtra(AppLockGateActivity.EXTRA_LOCKED_PACKAGE, targetPackageName)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
            startActivity(gateIntent)
        } catch (t: Throwable) {
            NotificationDiagnosticsLogger.logListenerLifecycle(
                event = "LOCK_GATE_LAUNCH_ERROR",
                detail = "Failed launching Lock Gate for $targetPackageName: ${t.javaClass.simpleName}: ${t.message}",
                isProblem = true
            )
        }
    }

    private fun ensureNotificationListenerBoundSafely() {
        try {
            val granted = NotificationManagerCompat
                .getEnabledListenerPackages(applicationContext)
                .contains(packageName)
            if (granted && !AppLockRuntimeState.isNotificationListenerConnected.value) {
                NotificationListenerService.requestRebind(
                    ComponentName(applicationContext, AppLockNotificationListenerService::class.java)
                )
            }
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    private fun registerScreenReceiver() {
        if (isScreenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screenStateReceiver, filter)
            }
            isScreenReceiverRegistered = true
        } catch (_: Throwable) {
            isScreenReceiverRegistered = false
        }
    }

    private fun unregisterScreenReceiver() {
        if (!isScreenReceiverRegistered) return
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: Throwable) {
            // Non-fatal
        } finally {
            isScreenReceiverRegistered = false
        }
    }

    private fun queryIsScreenInteractive(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: true
        } catch (_: Throwable) {
            true
        }
    }

    private fun isKeyguardLockedSafely(): Boolean {
        return try {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.isKeyguardLocked ?: false
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private val IGNORED_OVERLAY_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin",
            "com.android.inputmethod.latin"
        )
    }
}
