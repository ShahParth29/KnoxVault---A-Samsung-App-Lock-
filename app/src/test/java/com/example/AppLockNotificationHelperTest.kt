package com.example

import android.app.Notification
import com.example.integration.applock.AppLockNotificationHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockNotificationHelperTest {

    private val ownPkg = "com.knoxvault.app"
    private val locked = setOf("com.instagram.android", "com.whatsapp")

    @Test
    fun `redacts standard notification from locked app when enabled`() {
        assertTrue(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.instagram.android",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = Notification.FLAG_AUTO_CANCEL,
                category = Notification.CATEGORY_MESSAGE,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
    }

    @Test
    fun `skips redaction when feature disabled or package not locked`() {
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.instagram.android",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = Notification.CATEGORY_MESSAGE,
                hideEnabled = false,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.android.chrome",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = null,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
    }

    @Test
    fun `never redacts own package or temporarily unlocked apps`() {
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = ownPkg,
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = null,
                hideEnabled = true,
                lockedPackages = locked + ownPkg,
                isTemporarilyUnlocked = false
            )
        )
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.whatsapp",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = Notification.CATEGORY_MESSAGE,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = true
            )
        )
    }

    @Test
    fun `preserves ongoing services calls and media transport notifications`() {
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.whatsapp",
                ownPackage = ownPkg,
                isOngoing = true,
                flags = 0,
                category = Notification.CATEGORY_MESSAGE,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.whatsapp",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = Notification.FLAG_FOREGROUND_SERVICE,
                category = null,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.whatsapp",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = Notification.CATEGORY_CALL,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
        assertFalse(
            AppLockNotificationHelper.shouldRedactNotification(
                targetPackage = "com.instagram.android",
                ownPackage = ownPkg,
                isOngoing = false,
                flags = 0,
                category = Notification.CATEGORY_TRANSPORT,
                hideEnabled = true,
                lockedPackages = locked,
                isTemporarilyUnlocked = false
            )
        )
    }
}
