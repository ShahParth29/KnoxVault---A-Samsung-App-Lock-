package com.example.core.security

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserManager
import com.example.MainActivity
import com.example.feature.applock.AppLockGateActivity
import com.example.integration.applock.AppLockAccessibilityService
import com.example.integration.applock.AppLockNotificationListenerService
import com.example.integration.enterprise.KnoxVaultDeviceAdminReceiver

/**
 * Ensures KnoxVault operates strictly as a single application on the primary device user (User 0).
 *
 * When OEM cloning features such as Samsung Dual Messenger (typically User 95), Work Profiles
 * (User 10+), or multi-user installers install the APK into a secondary/cloned user space,
 * Android isolates PackageManager component state per user. Disabling components from inside
 * the secondary user removes the duplicate Dual Messenger / clone launcher icon and stops
 * duplicate services without affecting the primary User 0 installation.
 */
object SecondaryUserGuard {

    private val USER_DATA_PATH_REGEX = Regex(".*/data/user/(\\d+)/.*")
    private val USER_DE_DATA_PATH_REGEX = Regex(".*/data/user_de/(\\d+)/.*")

    fun resolveUserId(context: Context): Int {
        val path = try {
            context.filesDir?.absolutePath.orEmpty()
        } catch (_: Throwable) {
            ""
        }
        val pathUserId = parseUserIdFromDataPath(path)
        if (pathUserId != null) {
            return pathUserId
        }

        val userManager = try {
            context.getSystemService(Context.USER_SERVICE) as? UserManager
        } catch (_: Throwable) {
            null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                if (userManager?.isManagedProfile == true) {
                    return Process.myUserHandle().hashCode().takeIf { it != 0 } ?: 10
                }
            } catch (_: Throwable) {
                // Non-fatal
            }
        }

        return try {
            Process.myUserHandle().hashCode()
        } catch (_: Throwable) {
            0
        }
    }

    fun parseUserIdFromDataPath(filesDirPath: String): Int? =
        USER_DATA_PATH_REGEX.find(filesDirPath)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: USER_DE_DATA_PATH_REGEX.find(filesDirPath)?.groupValues?.getOrNull(1)?.toIntOrNull()

    fun isSecondaryOrDualAppUser(context: Context): Boolean =
        resolveUserId(context) != 0

    fun disableComponentsInSecondaryUserIfNeeded(context: Context): Boolean {
        if (!isSecondaryOrDualAppUser(context)) return false
        disableAllComponentsForCurrentUser(context)
        return true
    }

    fun disableAllComponentsForCurrentUser(context: Context) {
        val pm = context.packageManager ?: return
        val appContext = context.applicationContext ?: context
        val components = listOf(
            ComponentName(appContext, MainActivity::class.java),
            ComponentName(appContext, AppLockGateActivity::class.java),
            ComponentName(appContext, AppLockAccessibilityService::class.java),
            ComponentName(appContext, AppLockNotificationListenerService::class.java),
            ComponentName(appContext, KnoxVaultDeviceAdminReceiver::class.java),
            ComponentName(appContext, SecondaryUserCleanupReceiver::class.java)
        )
        components.forEach { component ->
            try {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            } catch (_: Throwable) {
                // Non-fatal
            }
        }
    }
}
