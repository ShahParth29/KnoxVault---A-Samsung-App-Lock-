package com.example.integration.applock

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import com.example.core.common.AppLockGuardStatus

/**
 * Controller abstraction for AppLock Guard powered by the OS-bound [AppLockAccessibilityService]
 * (zero persistent background notification, survives Recent Apps closure).
 */
interface AppLockGuardController {
    fun inspectGuardStatus(): AppLockGuardStatus

    fun buildAccessibilitySettingsIntent(): Intent = Intent()

    fun buildOverlayPermissionSettingsIntent(): Intent

    fun buildNotificationSettingsIntent(): Intent

    fun buildNotificationListenerSettingsIntent(): Intent

    fun buildAppInfoSettingsIntent(): Intent = Intent()

    fun buildWorkProfileSettingsIntent(): Intent

    fun syncMonitorService(lockedPackages: Set<String>)

    fun grantSessionUnlock(packageName: String)

    fun revokeSessionUnlock(packageName: String)

    fun revokeAllSessionUnlocks()

    fun isTemporarilyUnlocked(packageName: String): Boolean

    fun clearHiddenNotifications(packageName: String? = null)

    fun ensureNotificationListenerBound() {}

    fun requestActiveNotificationRedaction() {}

    fun requestNotificationDiagnosticDump() {}

    fun syncNotificationPrivacyPrefs(hideEnabled: Boolean, blockCompletely: Boolean) {}
}

class RealAppLockGuardController(
    private val context: Context
) : AppLockGuardController {

    override fun inspectGuardStatus(): AppLockGuardStatus {
        val accessibilityEnabled = checkAccessibilityServiceEnabled()
        val accessibilityRunning = accessibilityEnabled || AppLockRuntimeState.isAccessibilityConnected.value
        if (accessibilityEnabled && !AppLockRuntimeState.isServiceRunning.value) {
            AppLockRuntimeState.setServiceRunning(true)
        }
        return AppLockGuardStatus(
            hasAccessibilityAccess = accessibilityEnabled,
            hasOverlayPermission = checkOverlayPermission(),
            hasNotificationPermission = checkNotificationPermission(),
            isMonitorServiceRunning = accessibilityRunning,
            monitorStateLabel = when {
                accessibilityRunning -> AppLockRuntimeState.monitorState.value.label
                else -> "Accessibility off"
            },
            hasNotificationListenerAccess = checkNotificationListenerAccess()
        )
    }

    override fun buildAccessibilitySettingsIntent(): Intent {
        val componentName = ComponentName(context, AppLockAccessibilityService::class.java)
            .flattenToString()
        val detailIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            putExtra(":settings:fragment_args_key", componentName)
            putExtra("componentName", componentName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolve = try {
            context.packageManager.resolveActivity(detailIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        } catch (_: Throwable) {
            false
        }
        return if (canResolve) {
            detailIntent
        } else {
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun buildOverlayPermissionSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun buildNotificationSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun buildNotificationListenerSettingsIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val detailIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, AppLockNotificationListenerService::class.java).flattenToString()
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val canResolveDetail = try {
                context.packageManager.resolveActivity(detailIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
            } catch (_: Throwable) {
                false
            }
            if (canResolveDetail) return detailIntent
        }

        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolve = try {
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
        } catch (_: Throwable) {
            false
        }
        return if (canResolve) {
            intent
        } else {
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun buildAppInfoSettingsIntent(): Intent {
        val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolve = try {
            context.packageManager.resolveActivity(appInfo, PackageManager.MATCH_DEFAULT_ONLY) != null
        } catch (_: Throwable) {
            false
        }
        return if (canResolve) {
            appInfo
        } else {
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun buildWorkProfileSettingsIntent(): Intent {
        val accountsIntent = Intent(Settings.ACTION_SYNC_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolve = try {
            context.packageManager.resolveActivity(accountsIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        } catch (_: Throwable) {
            false
        }
        return if (canResolve) {
            accountsIntent
        } else {
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    override fun syncMonitorService(lockedPackages: Set<String>) {
        val status = inspectGuardStatus()
        LockedNotificationFastStore.updateLockedPackages(context, lockedPackages)
        AppLockRuntimeState.syncLockedPackages(
            packages = lockedPackages,
            hasRequiredPermissions = status.isGuardReady,
            isScreenInteractive = checkIsScreenInteractive()
        )
        // Ensure legacy background foreground service notification is never left running
        stopLegacyBackgroundMonitorIfPresent()
        if (lockedPackages.isNotEmpty() && AppLockRuntimeState.isHideNotificationsEnabled()) {
            ensureNotificationListenerBound()
        }
    }

    override fun grantSessionUnlock(packageName: String) {
        AppLockRuntimeState.grantSessionUnlock(packageName)
        AppLockNotificationHelper.clearHiddenNotification(context, packageName)
    }

    override fun revokeSessionUnlock(packageName: String) {
        AppLockRuntimeState.revokeSessionUnlock(packageName)
        ensureNotificationListenerBound()
    }

    override fun revokeAllSessionUnlocks() {
        AppLockRuntimeState.revokeAllSessionUnlocks(
            hasRequiredPermissions = inspectGuardStatus().isGuardReady,
            isScreenInteractive = checkIsScreenInteractive()
        )
        ensureNotificationListenerBound()
    }

    override fun isTemporarilyUnlocked(packageName: String): Boolean =
        AppLockRuntimeState.isTemporarilyUnlocked(packageName)

    override fun clearHiddenNotifications(packageName: String?) {
        if (packageName == null) {
            AppLockNotificationHelper.clearAllHiddenNotifications(context)
        } else {
            AppLockNotificationHelper.clearHiddenNotification(context, packageName)
        }
    }

    override fun syncNotificationPrivacyPrefs(hideEnabled: Boolean, blockCompletely: Boolean) {
        LockedNotificationFastStore.updateHideEnabled(context, hideEnabled)
        LockedNotificationFastStore.updateBlockCompletely(context, blockCompletely)
        AppLockRuntimeState.setHideLockedNotifications(hideEnabled)
        if (!hideEnabled || blockCompletely) {
            AppLockNotificationHelper.clearAllHiddenNotifications(context)
        }
        if (hideEnabled) {
            requestActiveNotificationRedaction()
        }
    }

    override fun ensureNotificationListenerBound() {
        if (!checkNotificationListenerAccess()) return
        if (AppLockRuntimeState.isNotificationListenerConnected.value) return
        try {
            NotificationListenerService.requestRebind(
                ComponentName(context, AppLockNotificationListenerService::class.java)
            )
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    override fun requestActiveNotificationRedaction() {
        ensureNotificationListenerBound()
        AppLockRuntimeState.requestActiveNotificationRedaction()
    }

    override fun requestNotificationDiagnosticDump() {
        ensureNotificationListenerBound()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "MANUAL_DIAGNOSTIC_SCAN",
            detail = "listenerAccess=${checkNotificationListenerAccess()}, listenerBound=${AppLockRuntimeState.isNotificationListenerConnected.value}, accessibilityEnabled=${checkAccessibilityServiceEnabled()}, accessibilityBound=${AppLockRuntimeState.isAccessibilityConnected.value}, locked=${LockedNotificationFastStore.readLockedPackagesSync(context)}"
        )
        AppLockRuntimeState.requestDiagnosticDump()
    }

    private fun stopLegacyBackgroundMonitorIfPresent() {
        try {
            val legacyIntent = Intent().setClassName(
                context.packageName,
                "com.example.integration.applock.AppLockMonitorService"
            )
            context.stopService(legacyIntent)
        } catch (_: Throwable) {
            // Safe no-op
        }
    }

    private fun checkIsScreenInteractive(): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: true
        } catch (_: Throwable) {
            true
        }
    }

    private fun checkAccessibilityServiceEnabled(): Boolean {
        if (AppLockRuntimeState.isAccessibilityConnected.value) return true
        val targetComponent = ComponentName(context, AppLockAccessibilityService::class.java)
        val flattenedShort = targetComponent.flattenToShortString()
        val flattenedFull = targetComponent.flattenToString()

        try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val enabledServices = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            if (enabledServices != null) {
                val matched = enabledServices.any { info ->
                    val si = info.resolveInfo?.serviceInfo ?: return@any false
                    si.packageName == context.packageName &&
                        si.name == AppLockAccessibilityService::class.java.name
                }
                if (matched) return true
            }
        } catch (_: Throwable) {
            // Fallback to Settings.Secure check
        }

        return try {
            val enabledVal = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledVal)
            while (splitter.hasNext()) {
                val svc = splitter.next()
                if (svc.equals(flattenedShort, ignoreCase = true) ||
                    svc.equals(flattenedFull, ignoreCase = true)
                ) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkOverlayPermission(): Boolean {
        return try {
            Settings.canDrawOverlays(context)
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return try {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkNotificationListenerAccess(): Boolean {
        return try {
            NotificationManagerCompat
                .getEnabledListenerPackages(context)
                .contains(context.packageName)
        } catch (_: Throwable) {
            false
        }
    }
}
