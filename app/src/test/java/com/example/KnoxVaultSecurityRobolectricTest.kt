package com.example

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.fragment.app.FragmentActivity
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ActiveSecurityEnvironment
import com.example.core.common.AppLockGuardStatus
import com.example.core.common.AppProtectionStatus
import com.example.core.common.BiometricCapabilityStatus
import com.example.core.common.EnterpriseProfileStatus
import com.example.core.common.KnoxCapabilityStatus
import com.example.core.common.SeamsCapabilityStatus
import com.example.core.common.VaultOperationResult
import com.example.core.database.KnoxVaultDatabase
import com.example.core.database.ProtectedAppEntity
import com.example.core.datastore.EncryptedSecurityPreferences
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.SecondaryUserGuard
import com.example.data.repository.KnoxVaultRepository
import android.view.accessibility.AccessibilityEvent
import com.example.integration.applock.AppLockAccessibilityService
import com.example.integration.applock.AppLockGuardController
import com.example.integration.applock.AppLockNotificationHelper
import com.example.integration.applock.AppLockNotificationListenerService
import com.example.integration.applock.AppLockRuntimeState
import com.example.integration.applock.LockedNotificationFastStore
import com.example.integration.applock.NotificationDiagnosticsLogger
import com.example.integration.biometric.BiometricAuthService
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertNotEquals
import org.robolectric.Robolectric
import com.example.integration.enterprise.DiscoveredDeviceApp
import com.example.integration.enterprise.EnterpriseProfileService
import com.example.integration.enterprise.RealEnterpriseProfileService
import com.example.integration.knox.KnoxContainerService
import com.example.integration.knox.RealKnoxContainerService
import com.example.integration.seams.RealSeamsService
import com.example.integration.seams.SeamsService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Automated JVM / Robolectric security validation suite for KnoxVault Hybrid AppLock.
 *
 * Tests:
 * 1. Real Knox/SEAMS/Enterprise services never fabricate elevated privileges.
 * 2. Tier 1 Personal Phone AppLock Guard (NO Device Owner / NO ADB): locks apps immediately,
 *    unlocks for active session, and immediately re-locks on app exit or screen off.
 * 3. Tier 2 Automatic Upgrade: layers Samsung Knox ApplicationPolicy + Android OS suspension
 *    when Device Owner + KPE are active.
 * 4. PIN-protected Unlock All Apps & Remove Device Owner escape hatch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KnoxVaultSecurityRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: KnoxVaultDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, KnoxVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        AppLockRuntimeState.syncLockedPackages(emptySet())
        AppLockRuntimeState.revokeAllSessionUnlocks()
    }

    @After
    fun tearDown() {
        AppLockRuntimeState.syncLockedPackages(emptySet())
        AppLockRuntimeState.revokeAllSessionUnlocks()
        database.close()
    }

    @Test
    fun `real Knox and SEAMS services never fabricate authorization on standard environment`() {
        val knoxService = RealKnoxContainerService(context)
        val seamsService = RealSeamsService()

        val knoxStatus = knoxService.inspectKnoxCapabilities(
            isProfileOrDeviceOwner = false,
            hasStoredLicenseKey = false
        )
        assertFalse(knoxStatus.kpeLicenseActive)
        assertTrue(knoxStatus.authorizationRequirements.isNotEmpty())

        val lockAttempt = knoxService.lockAppWithKnoxPolicy("com.instagram.android", false)
        assertFalse("Must never claim Knox lock without Samsung KPE & Device Owner", lockAttempt is VaultOperationResult.Success)

        val seamsStatus = seamsService.inspectSeamsAvailability(isKpeLicensedAndEnrolled = false)
        assertFalse(seamsStatus.isAuthorizedForCustomDomain)
    }

    @Test
    fun `real EnterpriseProfileService exposes Device Owner ADB command honestly`() {
        val enterpriseService = RealEnterpriseProfileService(context)
        assertTrue(enterpriseService.getDeviceOwnerSetupCommand().contains("adb shell dpm set-device-owner"))
    }

    @Test
    fun `secondaryUserGuard identifies Samsung Dual Messenger and secondary user paths without blocking User 0`() {
        assertEquals(0, SecondaryUserGuard.parseUserIdFromDataPath("/data/user/0/com.knoxvault.app/files"))
        assertEquals(95, SecondaryUserGuard.parseUserIdFromDataPath("/data/user/95/com.knoxvault.app/files"))
        assertEquals(10, SecondaryUserGuard.parseUserIdFromDataPath("/data/user/10/com.knoxvault.app/files"))
        assertEquals(999, SecondaryUserGuard.parseUserIdFromDataPath("/data/user_de/999/com.knoxvault.app/files"))
        assertFalse(SecondaryUserGuard.isSecondaryOrDualAppUser(context))
    }

    @Test
    fun `tier 1 personal phone AppLock Guard locks immediately without Device Owner and relocks on app exit or screen off`() = runTest {
        val testGuard = TestOnlyFakeAppLockGuardController(guardReady = true)
        val testEnterprise = TestOnlyFakeDeviceOwnerService(
            deviceOwnerActive = false,
            installedApps = setOf("com.instagram.android", "com.whatsapp")
        )
        val testKnox = TestOnlyFakeKnoxAppLockService(kpeActive = false)

        val repo = KnoxVaultRepository(
            protectedAppDao = database.protectedAppDao(),
            auditDao = database.securityAuditDao(),
            securityPrefs = EncryptedSecurityPreferences(context, KeystoreCryptoManager(context)),
            cryptoManager = KeystoreCryptoManager(context),
            appLockGuard = testGuard,
            enterpriseService = testEnterprise,
            knoxService = testKnox,
            seamsService = TestOnlyFakeSeamsService(),
            biometricService = TestOnlyFakeBiometricService()
        )

        // 1. Active environment is APPLOCK_GUARD_ACTIVE (NO Device Owner required!)
        val report = repo.evaluateDeviceCompatibility(recordAudit = false)
        assertEquals(ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE, report.activeEnvironment)

        // 2. Lock Instagram immediately without ADB / Device Owner
        val ig = repo.loadInstalledAppsCatalog(report, emptyList()).first { it.packageName == "com.instagram.android" }
        val lockResult = repo.lockAppInPlace(ig, report)
        assertTrue("Personal phone lock must succeed immediately without Device Owner", lockResult is VaultOperationResult.Success)

        val lockedItems = repo.mapProtectedAppsWithLiveVerification(repo.observeProtectedApps().first(), report)
        assertEquals(1, lockedItems.size)
        assertEquals(AppProtectionStatus.APPLOCK_GUARD_LOCKED, lockedItems.first().protectionStatus)
        assertTrue(lockedItems.first().isOsEnforcedLockActive)
        assertTrue(testGuard.syncedPackages.contains("com.instagram.android"))

        // 3. Runtime state intercepts Instagram before unlock
        AppLockRuntimeState.syncLockedPackages(setOf("com.instagram.android"))
        assertEquals(
            "com.instagram.android",
            AppLockRuntimeState.evaluateForegroundPackage("com.instagram.android", "com.knoxvault.app", nowMillis = 1000L)
        )

        // 4. Unlock & Launch Instagram for active session
        val unlockRes = repo.unlockAndLaunchApp("com.instagram.android", report)
        assertTrue(unlockRes is VaultOperationResult.Success)
        assertTrue(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))
        assertNull(
            AppLockRuntimeState.evaluateForegroundPackage("com.instagram.android", "com.knoxvault.app", nowMillis = 2000L)
        )

        // 5. Leaving Instagram (switching to Home Launcher) immediately re-locks it!
        assertNull(
            AppLockRuntimeState.evaluateForegroundPackage("com.sec.android.app.launcher", "com.knoxvault.app", nowMillis = 3000L)
        )
        assertFalse(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))
        assertEquals(
            "com.instagram.android",
            AppLockRuntimeState.evaluateForegroundPackage("com.instagram.android", "com.knoxvault.app", nowMillis = 4000L)
        )

        // 6. Screen off immediately revokes any active session unlock!
        AppLockRuntimeState.grantSessionUnlock("com.instagram.android")
        assertTrue(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))
        AppLockRuntimeState.revokeAllSessionUnlocks()
        assertFalse(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))
    }

    @Test
    fun `tier 2 auto-upgrades to Knox OS Hard-Lock when Device Owner and KPE are active`() = runTest {
        val testGuard = TestOnlyFakeAppLockGuardController(guardReady = true)
        val testEnterprise = TestOnlyFakeDeviceOwnerService(
            deviceOwnerActive = true,
            installedApps = setOf("com.instagram.android", "com.whatsapp")
        )
        val testKnox = TestOnlyFakeKnoxAppLockService(kpeActive = true)

        val repo = KnoxVaultRepository(
            protectedAppDao = database.protectedAppDao(),
            auditDao = database.securityAuditDao(),
            securityPrefs = EncryptedSecurityPreferences(context, KeystoreCryptoManager(context)),
            cryptoManager = KeystoreCryptoManager(context),
            appLockGuard = testGuard,
            enterpriseService = testEnterprise,
            knoxService = testKnox,
            seamsService = TestOnlyFakeSeamsService(),
            biometricService = TestOnlyFakeBiometricService()
        )

        val report = repo.evaluateDeviceCompatibility(recordAudit = true)
        assertEquals(ActiveSecurityEnvironment.KNOX_OS_APPLOCK, report.activeEnvironment)

        val ig = repo.loadInstalledAppsCatalog(report, emptyList()).first { it.packageName == "com.instagram.android" }
        val lockResult = repo.lockAppInPlace(ig, report)
        assertTrue(lockResult is VaultOperationResult.Success)
        assertTrue(testKnox.knoxBlacklistedPackages.contains("com.instagram.android"))
        assertTrue(testEnterprise.suspendedPackages.contains("com.instagram.android"))

        val launchRes = repo.unlockAndLaunchApp("com.instagram.android", report)
        assertTrue(launchRes is VaultOperationResult.Success)
        assertFalse(testKnox.knoxBlacklistedPackages.contains("com.instagram.android"))
        assertFalse(testEnterprise.suspendedPackages.contains("com.instagram.android"))

        val relockAllRes = repo.relockAllAppsAndVault(report)
        assertTrue(relockAllRes is VaultOperationResult.Success)
        assertTrue(testKnox.knoxBlacklistedPackages.contains("com.instagram.android"))
        assertTrue(testEnterprise.suspendedPackages.contains("com.instagram.android"))

        val removeRes = repo.removeProtectedApp("com.instagram.android", report)
        assertTrue(removeRes is VaultOperationResult.Success)
        assertFalse(testKnox.knoxBlacklistedPackages.contains("com.instagram.android"))
        assertFalse(testEnterprise.suspendedPackages.contains("com.instagram.android"))
    }

    @Test
    fun `unlockAllAndReleaseDeviceOwner requires valid Vault PIN then unlocks all apps and releases Device Owner`() = runTest {
        val testGuard = TestOnlyFakeAppLockGuardController(guardReady = true)
        val testEnterprise = TestOnlyFakeDeviceOwnerService(
            deviceOwnerActive = true,
            installedApps = setOf("com.instagram.android", "com.whatsapp")
        )
        val testKnox = TestOnlyFakeKnoxAppLockService(kpeActive = true)
        val repo = KnoxVaultRepository(
            protectedAppDao = database.protectedAppDao(),
            auditDao = database.securityAuditDao(),
            securityPrefs = EncryptedSecurityPreferences(context, KeystoreCryptoManager(context)),
            cryptoManager = KeystoreCryptoManager(context),
            appLockGuard = testGuard,
            enterpriseService = testEnterprise,
            knoxService = testKnox,
            seamsService = TestOnlyFakeSeamsService(),
            biometricService = TestOnlyFakeBiometricService()
        )

        assertTrue(repo.configureVaultPin("739284") is VaultOperationResult.Success)
        val report = repo.evaluateDeviceCompatibility(recordAudit = false)
        repo.loadInstalledAppsCatalog(report, emptyList()).forEach { app ->
            assertTrue(repo.lockAppInPlace(app, report) is VaultOperationResult.Success)
        }

        // Wrong PIN rejected
        val wrongPinRes = repo.unlockAllAndReleaseDeviceOwner("111222", report)
        assertTrue(wrongPinRes is VaultOperationResult.Failure)
        assertTrue(testEnterprise.deviceOwnerActive)
        assertEquals(2, testEnterprise.suspendedPackages.size)

        // Correct PIN unlocks everything and releases Device Owner
        val releaseRes = repo.unlockAllAndReleaseDeviceOwner("739284", report)
        assertTrue(releaseRes is VaultOperationResult.Success)
        assertFalse(testEnterprise.deviceOwnerActive)
        assertTrue(testEnterprise.suspendedPackages.isEmpty())
        assertTrue(testKnox.knoxBlacklistedPackages.isEmpty())
        assertTrue(testGuard.syncedPackages.isEmpty())
        assertTrue(repo.observeProtectedApps().first().isEmpty())
    }

    @Test
    fun `notificationHelper posts clean masked notification deduplicates group summaries and resets on dismiss`() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowNm = org.robolectric.Shadows.shadowOf(nm)

        AppLockNotificationHelper.clearAllHiddenNotifications(context)

        // 1. First message key -> "New notification"
        AppLockNotificationHelper.postMaskedNotification(
            context = context,
            packageName = "com.instagram.android",
            sbnKey = "0|com.instagram.android|1|dm_1|101",
            isGroupSummary = false
        )
        var posted = shadowNm.getNotification("com.instagram.android", AppLockNotificationHelper.MASKED_NOTIFICATION_ID)
        assertEquals("New notification", posted?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        // 2. Group summary & duplicate update of same key must NOT increment count to 2
        AppLockNotificationHelper.postMaskedNotification(
            context = context,
            packageName = "com.instagram.android",
            sbnKey = "0|com.instagram.android|0|summary|101",
            isGroupSummary = true
        )
        AppLockNotificationHelper.postMaskedNotification(
            context = context,
            packageName = "com.instagram.android",
            sbnKey = "0|com.instagram.android|1|dm_1|101",
            isGroupSummary = false
        )
        posted = shadowNm.getNotification("com.instagram.android", AppLockNotificationHelper.MASKED_NOTIFICATION_ID)
        assertEquals("New notification", posted?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        // 3. Second unique message key -> "2 new notifications"
        AppLockNotificationHelper.postMaskedNotification(
            context = context,
            packageName = "com.instagram.android",
            sbnKey = "0|com.instagram.android|2|dm_2|101",
            isGroupSummary = false
        )
        posted = shadowNm.getNotification("com.instagram.android", AppLockNotificationHelper.MASKED_NOTIFICATION_ID)
        assertEquals("2 new notifications", posted?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())

        // 4. Dismissal resets counter back to 1 on next notification
        AppLockNotificationHelper.onMaskedNotificationRemoved("com.instagram.android")
        AppLockNotificationHelper.postMaskedNotification(
            context = context,
            packageName = "com.instagram.android",
            sbnKey = "0|com.instagram.android|3|dm_3|101",
            isGroupSummary = false
        )
        posted = shadowNm.getNotification("com.instagram.android", AppLockNotificationHelper.MASKED_NOTIFICATION_ID)
        assertEquals("New notification", posted?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        AppLockNotificationHelper.clearAllHiddenNotifications(context)
    }

    @Test
    fun `lockedNotificationFastStore and repository sync hide and block-completely modes synchronously`() = runTest {
        LockedNotificationFastStore.clearAll(context)
        assertFalse(LockedNotificationFastStore.hasSnapshot(context))

        LockedNotificationFastStore.updateAll(
            context = context,
            hideEnabled = true,
            blockCompletely = true,
            packages = setOf("com.instagram.android", "com.whatsapp")
        )
        assertTrue(LockedNotificationFastStore.hasSnapshot(context))
        assertTrue(LockedNotificationFastStore.readHideEnabledSync(context))
        assertTrue(LockedNotificationFastStore.readBlockCompletelySync(context))
        assertEquals(
            setOf("com.instagram.android", "com.whatsapp"),
            LockedNotificationFastStore.readLockedPackagesSync(context)
        )

        val testGuard = TestOnlyFakeAppLockGuardController(guardReady = true)
        val repo = KnoxVaultRepository(
            protectedAppDao = database.protectedAppDao(),
            auditDao = database.securityAuditDao(),
            securityPrefs = EncryptedSecurityPreferences(context, KeystoreCryptoManager(context)),
            cryptoManager = KeystoreCryptoManager(context),
            appLockGuard = testGuard,
            enterpriseService = TestOnlyFakeDeviceOwnerService(false, setOf("com.instagram.android")),
            knoxService = TestOnlyFakeKnoxAppLockService(false),
            seamsService = TestOnlyFakeSeamsService(),
            biometricService = TestOnlyFakeBiometricService()
        )

        repo.setHideLockedNotifications(true)
        repo.setBlockLockedNotifications(true)
        val config = repo.securityConfigFlow.first()
        assertTrue(config.hideLockedNotifications)
        assertTrue(config.blockLockedNotifications)
        assertTrue(testGuard.lastHideEnabled)
        assertTrue(testGuard.lastBlockCompletely)

        LockedNotificationFastStore.clearAll(context)
    }

    @Test
    fun `accessibilityService default guard requires no usage access or background service and logs diagnostics`() {
        val status = AppLockGuardStatus(
            hasAccessibilityAccess = true,
            hasOverlayPermission = false,
            hasNotificationPermission = false,
            isMonitorServiceRunning = true,
            hasNotificationListenerAccess = true
        )
        assertTrue(status.isGuardReady)

        NotificationDiagnosticsLogger.clearEntries()
        NotificationDiagnosticsLogger.logListenerLifecycle(
            event = "TEST_LIFECYCLE",
            detail = "Accessibility bound & listener ready"
        )
        assertEquals(1, NotificationDiagnosticsLogger.entries.value.size)

        val report = NotificationDiagnosticsLogger.buildDiagnosticReportText(
            context = context,
            listenerConnected = true,
            listenerPermissionGranted = true,
            accessibilityConnected = true,
            accessibilityPermissionEnabled = true,
            lockedPackages = setOf("com.instagram.android"),
            hideEnabled = true,
            blockCompletely = false
        )
        assertTrue(report.contains("adb logcat -s ${NotificationDiagnosticsLogger.TAG}"))
        assertTrue(report.contains("com.instagram.android"))

        val notif = Notification.Builder(context, "ig_dm")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Alex")
            .setTicker("Alex: Hey")
            .build()
        val sbn = StatusBarNotification(
            "com.instagram.android",
            "com.instagram.android",
            42,
            "dm_tag",
            101,
            0,
            0,
            notif,
            Process.myUserHandle(),
            123456L
        )
        val formatted = NotificationDiagnosticsLogger.formatIncomingNotificationFields(sbn)
        assertTrue(formatted.contains("packageName=com.instagram.android"))
        assertTrue(formatted.contains("tickerText=Alex: Hey"))
        assertTrue(formatted.contains("extraTitle=Alex"))
        NotificationDiagnosticsLogger.clearEntries()
    }

    @Test
    fun `notificationListenerService intercepts Room protected app and redacts title content and tickerText`() = runTest {
        LockedNotificationFastStore.clearAll(context)
        AppLockNotificationHelper.clearAllHiddenNotifications(context)

        // 1. Mark Instagram as protected in the Room database
        database.protectedAppDao().upsert(
            ProtectedAppEntity(
                packageName = "com.instagram.android",
                appName = "Instagram",
                protectionStatus = AppProtectionStatus.APPLOCK_GUARD_LOCKED.name,
                environmentType = ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE.name,
                addedAtMillis = System.currentTimeMillis()
            )
        )

        val cancelledKeys = mutableListOf<String>()
        val service = Robolectric.buildService(AppLockNotificationListenerService::class.java).get().apply {
            ioDispatcher = Dispatchers.Unconfined
            databaseProvider = { database }
            cancelNotificationOverride = { sbn -> cancelledKeys.add(sbn.key) }
        }
        service.hydratePersistenceOnce()

        // 2. Post sensitive Instagram notification
        val sensitiveNotif = Notification.Builder(context, "ig_dm")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Alex")
            .setContentText("Secret DM body")
            .setStyle(Notification.BigTextStyle().bigText("Secret DM expanded text"))
            .setTicker("Alex: Secret DM body")
            .build()
        @Suppress("DEPRECATION")
        val igSbn = StatusBarNotification(
            "com.instagram.android",
            "com.instagram.android",
            101,
            "dm_1",
            1000,
            0,
            0,
            sensitiveNotif,
            Process.myUserHandle(),
            System.currentTimeMillis()
        )

        service.onNotificationPosted(igSbn)

        // Source notification must be cancelled and its title, content, and ticker redacted
        assertTrue(cancelledKeys.contains(igSbn.key))
        assertNotEquals("Alex", sensitiveNotif.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("New notification", sensitiveNotif.extras.getString(Notification.EXTRA_TEXT))
        assertNull(sensitiveNotif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertFalse(sensitiveNotif.tickerText?.toString().orEmpty().contains("Alex"))
        assertFalse(sensitiveNotif.tickerText?.toString().orEmpty().contains("Secret DM"))

        // Replacement masked notification posted to status bar also redacts title, content, and ticker
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = org.robolectric.Shadows.shadowOf(nm)
            .getNotification("com.instagram.android", AppLockNotificationHelper.MASKED_NOTIFICATION_ID)
        assertNotEquals("Alex", posted?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("New notification", posted?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertTrue(posted?.tickerText?.toString().orEmpty().contains("New notification"))
        assertFalse(posted?.tickerText?.toString().orEmpty().contains("Secret DM"))

        // 3. Unprotected app notification must NOT be intercepted or redacted
        val chromeNotif = Notification.Builder(context, "downloads")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Download complete")
            .setContentText("report.pdf")
            .setTicker("Download complete: report.pdf")
            .build()
        @Suppress("DEPRECATION")
        val chromeSbn = StatusBarNotification(
            "com.android.chrome",
            "com.android.chrome",
            202,
            "dl_1",
            1001,
            0,
            0,
            chromeNotif,
            Process.myUserHandle(),
            System.currentTimeMillis()
        )
        service.onNotificationPosted(chromeSbn)

        assertFalse(cancelledKeys.contains(chromeSbn.key))
        assertEquals("Download complete", chromeNotif.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("report.pdf", chromeNotif.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("Download complete: report.pdf", chromeNotif.tickerText?.toString())

        AppLockNotificationHelper.clearAllHiddenNotifications(context)
        LockedNotificationFastStore.clearAll(context)
    }

    @Test
    fun `accessibilityService monitors Room protected apps with zero background notification and relocks on exit or screen off`() = runTest {
        LockedNotificationFastStore.clearAll(context)
        database.protectedAppDao().upsert(
            ProtectedAppEntity(
                packageName = "com.instagram.android",
                appName = "Instagram",
                protectionStatus = AppProtectionStatus.APPLOCK_GUARD_LOCKED.name,
                environmentType = ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE.name,
                addedAtMillis = System.currentTimeMillis()
            )
        )

        val gateLaunches = mutableListOf<String>()
        val service = Robolectric.buildService(AppLockAccessibilityService::class.java).get().apply {
            ioDispatcher = Dispatchers.Unconfined
            databaseProvider = { database }
            launchLockGateOverride = { pkg -> gateLaunches.add(pkg) }
        }
        service.observeProtectedAppsInRoom()
        AppLockRuntimeState.setAccessibilityConnected(true)
        AppLockRuntimeState.setServiceRunning(true)

        // 1. Opening protected Instagram triggers Lock Gate immediately
        @Suppress("DEPRECATION")
        val openIgEvent = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = "com.instagram.android"
            className = "com.instagram.mainactivity.InstagramMainActivity"
        }
        service.onAccessibilityEvent(openIgEvent)
        assertEquals(listOf("com.instagram.android"), gateLaunches)

        // 2. Grant session unlock -> SystemUI overlay does NOT revoke session
        AppLockRuntimeState.grantSessionUnlock("com.instagram.android")
        @Suppress("DEPRECATION")
        val systemUiEvent = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = "com.android.systemui"
        }
        service.onAccessibilityEvent(systemUiEvent)
        assertTrue(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))

        // 3. Leaving to Home Launcher immediately re-locks Instagram
        @Suppress("DEPRECATION")
        val launcherEvent = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED).apply {
            packageName = "com.sec.android.app.launcher"
        }
        service.onAccessibilityEvent(launcherEvent)
        assertFalse(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))

        // 4. Screen off revokes active unlock, and ACTION_USER_PRESENT re-locks if returning straight to Instagram
        AppLockRuntimeState.grantSessionUnlock("com.instagram.android")
        service.onAccessibilityEvent(openIgEvent)
        service.handleScreenIntentAction(Intent.ACTION_SCREEN_OFF)
        assertFalse(AppLockRuntimeState.isTemporarilyUnlocked("com.instagram.android"))
        service.handleScreenIntentAction(Intent.ACTION_USER_PRESENT)
        assertEquals(2, gateLaunches.size)
        assertEquals("com.instagram.android", gateLaunches.last())

        LockedNotificationFastStore.clearAll(context)
    }
}

private class TestOnlyFakeAppLockGuardController(
    private val guardReady: Boolean
) : AppLockGuardController {
    var syncedPackages: Set<String> = emptySet()
    var lastHideEnabled: Boolean = true
    var lastBlockCompletely: Boolean = false

    override fun inspectGuardStatus() = AppLockGuardStatus(
        hasAccessibilityAccess = guardReady,
        hasOverlayPermission = guardReady,
        hasNotificationPermission = guardReady,
        isMonitorServiceRunning = guardReady && syncedPackages.isNotEmpty()
    )

    override fun buildOverlayPermissionSettingsIntent(): Intent = Intent()

    override fun buildNotificationSettingsIntent(): Intent = Intent()

    override fun buildNotificationListenerSettingsIntent(): Intent = Intent()

    override fun buildWorkProfileSettingsIntent(): Intent = Intent()

    override fun syncMonitorService(lockedPackages: Set<String>) {
        syncedPackages = lockedPackages
        AppLockRuntimeState.syncLockedPackages(lockedPackages)
    }

    override fun grantSessionUnlock(packageName: String) {
        AppLockRuntimeState.grantSessionUnlock(packageName)
    }

    override fun revokeSessionUnlock(packageName: String) {
        AppLockRuntimeState.revokeSessionUnlock(packageName)
    }

    override fun revokeAllSessionUnlocks() {
        AppLockRuntimeState.revokeAllSessionUnlocks()
    }

    override fun isTemporarilyUnlocked(packageName: String): Boolean =
        AppLockRuntimeState.isTemporarilyUnlocked(packageName)

    override fun clearHiddenNotifications(packageName: String?) = Unit

    override fun syncNotificationPrivacyPrefs(hideEnabled: Boolean, blockCompletely: Boolean) {
        lastHideEnabled = hideEnabled
        lastBlockCompletely = blockCompletely
    }
}

private class TestOnlyFakeDeviceOwnerService(
    var deviceOwnerActive: Boolean,
    private val installedApps: Set<String>
) : EnterpriseProfileService {
    val suspendedPackages = mutableSetOf<String>()
    var lastLaunchedPackage: String? = null

    override fun inspectEnterpriseProfileStatus() = EnterpriseProfileStatus(
        managedUsersSupported = true,
        isProfileOwner = false,
        isDeviceOwner = deviceOwnerActive,
        hasActiveManagedProfile = false,
        managedProfileUserId = null,
        isProfileQuietModeLocked = false,
        provisioningGuidance = if (deviceOwnerActive) "Test Device Owner active" else "Not enrolled"
    )

    override fun getDeviceOwnerSetupCommand(): String =
        "adb shell dpm set-device-owner com.example/.KnoxVaultDeviceAdminReceiver"

    override fun discoverApplications(): List<DiscoveredDeviceApp> = installedApps.map { pkg ->
        DiscoveredDeviceApp(
            packageName = pkg,
            appName = if (pkg == "com.instagram.android") "Instagram" else "WhatsApp",
            isSystemApp = false,
            isOsSuspendedNow = suspendedPackages.contains(pkg)
        )
    }

    override fun isPackageOsSuspended(packageName: String): Boolean =
        suspendedPackages.contains(packageName)

    override fun lockAppInPlaceOsLevel(packageName: String): VaultOperationResult {
        if (!deviceOwnerActive) return VaultOperationResult.ActionRequired("DO Required", "Missing DO")
        suspendedPackages.add(packageName)
        return VaultOperationResult.Success("Suspended $packageName")
    }

    override fun unlockAppInPlaceOsLevel(packageName: String): VaultOperationResult {
        suspendedPackages.remove(packageName)
        return VaultOperationResult.Success("Unsuspended $packageName")
    }

    override fun launchAppDirectly(packageName: String): VaultOperationResult {
        lastLaunchedPackage = packageName
        return VaultOperationResult.Success("Launched $packageName")
    }

    override fun lockManagedProfileContainer(): VaultOperationResult =
        VaultOperationResult.Success("Locked")

    override fun clearDeviceOwnerAuthorization(): VaultOperationResult {
        deviceOwnerActive = false
        return VaultOperationResult.Success("Device Owner released.")
    }
}

private class TestOnlyFakeKnoxAppLockService(private val kpeActive: Boolean) : KnoxContainerService {
    val knoxBlacklistedPackages = mutableSetOf<String>()

    override fun inspectKnoxCapabilities(
        isProfileOrDeviceOwner: Boolean,
        hasStoredLicenseKey: Boolean
    ) = KnoxCapabilityStatus(
        isSamsungDevice = true,
        knoxFrameworkDetected = true,
        knoxVersionLabel = "Knox SDK API 37 (Test)",
        knoxSdkJarLinked = true,
        kpeLicenseActive = kpeActive && isProfileOrDeviceOwner,
        kpeLicenseStateDetail = "Test KPE Active",
        authorizationRequirements = emptyList()
    )

    override fun activateKpeLicense(licenseKey: String, isProfileOrDeviceOwner: Boolean) =
        VaultOperationResult.Success("Test activation")

    override fun applyKpeContainerHardeningPolicies(isProfileOrDeviceOwner: Boolean) =
        VaultOperationResult.Success("Test policies applied")

    override fun lockAppWithKnoxPolicy(packageName: String, isDeviceOrProfileOwner: Boolean): VaultOperationResult {
        if (!kpeActive || !isDeviceOrProfileOwner) {
            return VaultOperationResult.ActionRequired("Knox KPE Required", "Missing KPE")
        }
        knoxBlacklistedPackages.add(packageName)
        return VaultOperationResult.Success("Knox locked $packageName")
    }

    override fun unlockAppWithKnoxPolicy(packageName: String, isDeviceOrProfileOwner: Boolean): VaultOperationResult {
        knoxBlacklistedPackages.remove(packageName)
        return VaultOperationResult.Success("Knox unlocked $packageName")
    }
}

private class TestOnlyFakeSeamsService : SeamsService {
    override fun inspectSeamsAvailability(isKpeLicensedAndEnrolled: Boolean) = SeamsCapabilityStatus(
        seamsClassPresent = false,
        isAuthorizedForCustomDomain = false,
        statusSummary = "Samsung Partner Approval Required",
        onboardingRequirements = listOf("Partner approval required")
    )

    override fun requestCustomSecurityDomainStatus() =
        VaultOperationResult.ActionRequired("Approval Required", "Requires SEAP approval")
}

private class TestOnlyFakeBiometricService : BiometricAuthService {
    override fun inspectBiometricCapability() = BiometricCapabilityStatus(
        strongBiometricAvailable = true,
        statusCode = 0,
        statusDetail = "Strong biometric ready"
    )

    override fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        onFallbackToPin: () -> Unit
    ) {
        onSuccess()
    }
}
