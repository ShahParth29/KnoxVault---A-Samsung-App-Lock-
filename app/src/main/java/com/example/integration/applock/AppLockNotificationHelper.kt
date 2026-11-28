package com.example.integration.applock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.feature.applock.AppLockGateActivity
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages privacy-masked replacement notifications when a locked app receives a notification
 * while Notification Hiding is active, styled cleanly like standard OS notifications without
 * bulky custom branding or message-content leaks.
 */
object AppLockNotificationHelper {

    private const val CHANNEL_ID = "knoxvault_hidden_notifications_default"
    private const val LEGACY_CHANNEL_ID = "knoxvault_hidden_notifications"
    const val MASKED_NOTIFICATION_ID = 5200

    private val activeKeysByPackage = ConcurrentHashMap<String, MutableSet<String>>()
    private val summaryOnlyPackages = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun shouldRedactNotification(
        targetPackage: String?,
        ownPackage: String,
        isOngoing: Boolean,
        flags: Int,
        category: String?,
        hideEnabled: Boolean = AppLockRuntimeState.isHideNotificationsEnabled(),
        lockedPackages: Set<String> = AppLockRuntimeState.getLockedPackages(),
        isTemporarilyUnlocked: Boolean = targetPackage != null && AppLockRuntimeState.isTemporarilyUnlocked(targetPackage)
    ): Boolean {
        if (!hideEnabled || targetPackage.isNullOrBlank()) return false
        if (targetPackage == ownPackage) return false
        if (targetPackage !in lockedPackages) return false
        if (isTemporarilyUnlocked) return false
        if (isOngoing) return false
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) return false
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return false
        if (category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_TRANSPORT) return false
        return true
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                nm.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "App Notifications (Hidden)",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Standard notification alerts with private content hidden for locked apps."
                        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    }
                    nm.createNotificationChannel(channel)
                }
            } catch (_: Throwable) {
                // Non-fatal
            }
        }
    }

    data class RedactedNotificationFields(
        val title: String,
        val content: String,
        val tickerText: String
    )

    /**
     * Redacts sensitive title, content, big/messaging extras, publicVersion, and tickerText
     * directly on an intercepted [Notification] from a protected app.
     */
    fun redactNotificationInPlace(
        context: Context,
        notification: Notification,
        packageName: String,
        count: Int = 1
    ): RedactedNotificationFields {
        val safeTitle = resolveAppLabel(context, packageName).ifBlank { "Protected app" }
        val safeContent = if (count <= 1) "New notification" else "$count new notifications"
        val safeTicker = "$safeTitle: $safeContent"

        notification.tickerText = safeTicker
        notification.visibility = Notification.VISIBILITY_PRIVATE
        notification.publicVersion = null

        val extras = notification.extras ?: android.os.Bundle().also { notification.extras = it }
        extras.remove(Notification.EXTRA_TITLE_BIG)
        extras.remove(Notification.EXTRA_BIG_TEXT)
        extras.remove(Notification.EXTRA_SUB_TEXT)
        extras.remove(Notification.EXTRA_SUMMARY_TEXT)
        extras.remove(Notification.EXTRA_INFO_TEXT)
        extras.remove(Notification.EXTRA_TEXT_LINES)
        extras.remove(Notification.EXTRA_TEMPLATE)
        @Suppress("DEPRECATION")
        extras.remove(Notification.EXTRA_PICTURE)
        extras.remove(Notification.EXTRA_CONVERSATION_TITLE)
        extras.remove(Notification.EXTRA_MESSAGES)
        extras.remove(Notification.EXTRA_REMOTE_INPUT_HISTORY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            extras.remove(Notification.EXTRA_HISTORIC_MESSAGES)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            extras.remove(Notification.EXTRA_PEOPLE_LIST)
        }
        extras.putString(Notification.EXTRA_TITLE, safeTitle)
        extras.putString(Notification.EXTRA_TEXT, safeContent)

        return RedactedNotificationFields(
            title = safeTitle,
            content = safeContent,
            tickerText = safeTicker
        )
    }

    fun postMaskedNotification(
        context: Context,
        packageName: String,
        sbnKey: String? = null,
        isGroupSummary: Boolean = false,
        @Suppress("UNUSED_PARAMETER") sourceSmallIcon: Icon? = null,
        sourceAccentColor: Int = Notification.COLOR_DEFAULT
    ) {
        try {
            ensureChannel(context)
            val appName = resolveAppLabel(context, packageName)
            val keys = activeKeysByPackage.computeIfAbsent(packageName) {
                Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
            }

            val normalizedKey = sbnKey ?: "anon_${System.nanoTime()}"
            val alreadyKnownKey: Boolean
            if (isGroupSummary) {
                if (keys.isNotEmpty()) {
                    // Real child notifications already tracked for this package; skip re-posting/re-buzzing
                    return
                }
                val alreadyPending = !summaryOnlyPackages.add(packageName)
                alreadyKnownKey = alreadyPending
            } else {
                summaryOnlyPackages.remove(packageName)
                alreadyKnownKey = !keys.add(normalizedKey)
            }

            val count = keys.size.coerceAtLeast(1)
            val bodyText = if (count <= 1) {
                "New notification"
            } else {
                "$count new notifications"
            }
            val redactedTicker = "$appName: $bodyText"

            val unlockIntent = Intent(context, AppLockGateActivity::class.java).apply {
                putExtra(AppLockGateActivity.EXTRA_LOCKED_PACKAGE, packageName)
                putExtra(AppLockGateActivity.EXTRA_LAUNCH_AFTER_UNLOCK, true)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }

            val contentIntent = PendingIntent.getActivity(
                context,
                packageName.hashCode(),
                unlockIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val publicVersion = buildPlatformNotification(
                context = context,
                title = appName,
                text = bodyText,
                ticker = redactedTicker,
                accentColor = sourceAccentColor,
                count = count,
                silentUpdate = alreadyKnownKey || count > 1,
                contentIntent = null,
                publicVersion = null
            )
            val maskedNotification = buildPlatformNotification(
                context = context,
                title = appName,
                text = bodyText,
                ticker = redactedTicker,
                accentColor = sourceAccentColor,
                count = count,
                silentUpdate = alreadyKnownKey || count > 1,
                contentIntent = contentIntent,
                publicVersion = publicVersion
            )
            nm?.notify(packageName, MASKED_NOTIFICATION_ID, maskedNotification)
        } catch (_: Throwable) {
            // Never crash notification listener process
        }
    }

    fun onMaskedNotificationRemoved(packageName: String) {
        activeKeysByPackage.remove(packageName)
        summaryOnlyPackages.remove(packageName)
    }

    fun onSourceNotificationRemoved(packageName: String?, sbnKey: String?) {
        if (packageName.isNullOrBlank() || sbnKey.isNullOrBlank()) return
        activeKeysByPackage[packageName]?.remove(sbnKey)
    }

    private fun buildPlatformNotification(
        context: Context,
        title: String,
        text: String,
        ticker: String,
        accentColor: Int,
        count: Int,
        silentUpdate: Boolean,
        contentIntent: PendingIntent?,
        publicVersion: Notification?
    ): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_knoxvault_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setTicker(ticker)
            .setNumber(count)
            .setAutoCancel(true)
            .setOnlyAlertOnce(silentUpdate)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (accentColor != Notification.COLOR_DEFAULT && accentColor != 0) {
            builder.setColor(accentColor)
        }
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }
        if (publicVersion != null) {
            builder.setPublicVersion(publicVersion)
        }
        return builder.build()
    }

    fun clearHiddenNotification(context: Context, packageName: String) {
        activeKeysByPackage.remove(packageName)
        summaryOnlyPackages.remove(packageName)
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(packageName, MASKED_NOTIFICATION_ID)
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun clearAllHiddenNotifications(context: Context) {
        val packages = (activeKeysByPackage.keys + summaryOnlyPackages).toSet()
        activeKeysByPackage.clear()
        summaryOnlyPackages.clear()
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            packages.forEach { pkg ->
                nm?.cancel(pkg, MASKED_NOTIFICATION_ID)
            }
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    private fun resolveAppLabel(context: Context, packageName: String): String {
        return try {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Throwable) {
            packageName
        }
    }
}
