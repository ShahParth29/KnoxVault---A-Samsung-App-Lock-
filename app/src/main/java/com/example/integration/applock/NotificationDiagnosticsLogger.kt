package com.example.integration.applock

import android.app.Notification
import android.content.Context
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class NotificationDiagnosticEntry(
    val id: Long,
    val timestampMillis: Long,
    val eventType: String,
    val packageName: String,
    val summary: String,
    val detail: String,
    val actionTaken: String,
    val isProblem: Boolean = false
)

data class NotificationRedactionEvaluation(
    val hasSnapshot: Boolean,
    val hideEnabled: Boolean,
    val blockCompletely: Boolean,
    val isLockedPackage: Boolean,
    val isServiceRunning: Boolean,
    val isTemporarilyUnlocked: Boolean,
    val shouldRedact: Boolean,
    val skipReason: String?,
    val actionTaken: String,
    val errorDetail: String? = null
)

/**
 * Runtime Logcat & in-app diagnostic inspector for NotificationListenerService and
 * AccessibilityService App Lock enforcement.
 *
 * Logs full StatusBarNotification structural details to Logcat under tag [TAG] ("KnoxVaultNotifDiag")
 * so developers can diagnose capture, channel, flag, extras, and cancellation behavior at runtime.
 */
object NotificationDiagnosticsLogger {

    const val TAG = "KnoxVaultNotifDiag"
    private const val MAX_HISTORY_SIZE = 120

    private val idCounter = AtomicLong(1L)
    private val lock = Any()

    private val _entries = MutableStateFlow<List<NotificationDiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<NotificationDiagnosticEntry>> = _entries.asStateFlow()

    private val _logcatEnabled = MutableStateFlow(true)
    val logcatEnabled: StateFlow<Boolean> = _logcatEnabled.asStateFlow()

    fun setLogcatEnabled(enabled: Boolean) {
        _logcatEnabled.value = enabled
        Log.i(TAG, "Verbose notification diagnostic Logcat logging=${if (enabled) "ENABLED" else "PAUSED"}")
    }

    fun logListenerLifecycle(event: String, detail: String, isProblem: Boolean = false) {
        if (_logcatEnabled.value) {
            if (isProblem) {
                Log.w(TAG, "[$event] $detail")
            } else {
                Log.i(TAG, "[$event] $detail")
            }
        }
        appendEntry(
            NotificationDiagnosticEntry(
                id = idCounter.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                eventType = event,
                packageName = "com.knoxvault.app",
                summary = event,
                detail = detail,
                actionTaken = if (isProblem) "Attention" else "OK",
                isProblem = isProblem
            )
        )
    }

    /**
     * Logs the exact packageName, tickerText, and extras.getString(Notification.EXTRA_TITLE)
     * for every incoming notification in onNotificationPosted before any filter runs.
     */
    fun logIncomingNotificationFields(sbn: StatusBarNotification) {
        if (!_logcatEnabled.value) return
        val line = formatIncomingNotificationFields(sbn)
        Log.i(TAG, line)
    }

    fun formatIncomingNotificationFields(sbn: StatusBarNotification): String {
        val notification = sbn.notification
        val extras = notification?.extras
        val pkg = sbn.packageName ?: "null"
        val ticker = runCatching { notification?.tickerText?.toString() }.getOrNull()
        val extraTitleString = runCatching { extras?.getString(Notification.EXTRA_TITLE) }.getOrNull()
        val extraTitleCharSeq = if (extraTitleString == null) {
            runCatching { extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() }.getOrNull()
        } else {
            null
        }
        return buildString {
            append("[INCOMING] packageName=$pkg ")
            append("tickerText=${ticker ?: "null"} ")
            append("extraTitle=${extraTitleString ?: "null"}")
            if (extraTitleString == null && extraTitleCharSeq != null) {
                append(" extraTitleCharSeq=$extraTitleCharSeq")
            }
        }
    }

    fun logStatusBarNotification(
        eventType: String,
        sbn: StatusBarNotification,
        evaluation: NotificationRedactionEvaluation
    ) {
        val notification = sbn.notification
        val extras = notification?.extras
        val flags = notification?.flags ?: 0
        val decodedFlags = decodeFlags(flags)
        val tickerText = runCatching { notification?.tickerText?.toString() }.getOrNull() ?: "null"
        val extraTitleString = runCatching { extras?.getString(Notification.EXTRA_TITLE) }.getOrNull()
        val extraTitleFallback = extraTitleString
            ?: runCatching { extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() }.getOrNull()
        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification?.channelId ?: "null"
        } else {
            "pre-O"
        }
        val opPkg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { sbn.opPkg }.getOrDefault("err")
        } else {
            "pre-Q"
        }
        val isGroup = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { sbn.isGroup }.getOrDefault(false)
        } else {
            false
        }
        val groupKey = runCatching { sbn.groupKey }.getOrNull() ?: "null"
        val overrideGroupKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { sbn.overrideGroupKey }.getOrNull() ?: "null"
        } else {
            "pre-N"
        }
        val userStr = runCatching { sbn.user?.toString() }.getOrNull() ?: "null"
        val shortcutId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { notification?.shortcutId }.getOrNull() ?: "null"
        } else {
            "pre-O"
        }
        val hasBubble = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { notification?.bubbleMetadata != null }.getOrDefault(false)
        } else {
            false
        }

        val extrasSummary = inspectExtrasStructure(notification)
        val headerLine = buildString {
            append("[$eventType] packageName=${sbn.packageName} opPkg=$opPkg ")
            append("tickerText=$tickerText ")
            append("extraTitle=${extraTitleString ?: "null"} ")
            if (extraTitleString == null && extraTitleFallback != null) {
                append("extraTitleCharSeq=$extraTitleFallback ")
            }
            append("id=${sbn.id} tag=${sbn.tag ?: "null"} user=$userStr ")
            append("ongoing=${sbn.isOngoing} clearable=${sbn.isClearable} group=$isGroup ")
            append("channel=$channelId cat=${notification?.category ?: "null"} ")
            append("key=${sbn.key}")
        }
        val metaLine = buildString {
            append("  flags=0x${Integer.toHexString(flags)} $decodedFlags ")
            append("vis=${notification?.visibility ?: -99} ")
            append("prio=${notification?.priority ?: -99} ")
            append("num=${notification?.number ?: 0} ")
            append("groupKey=$groupKey overrideGroup=$overrideGroupKey ")
            append("shortcut=$shortcutId bubble=$hasBubble postTime=${sbn.postTime}")
        }
        val evalLine = buildString {
            append("  eval: hasSnapshot=${evaluation.hasSnapshot} ")
            append("hide=${evaluation.hideEnabled} block=${evaluation.blockCompletely} ")
            append("lockedMatch=${evaluation.isLockedPackage} ")
            append("guardActive=${evaluation.isServiceRunning} ")
            append("tempUnlocked=${evaluation.isTemporarilyUnlocked} ")
            append("shouldRedact=${evaluation.shouldRedact} ")
            if (!evaluation.skipReason.isNullOrBlank()) {
                append("skipReason=${evaluation.skipReason} ")
            }
            append("action=${evaluation.actionTaken}")
            if (!evaluation.errorDetail.isNullOrBlank()) {
                append(" error=${evaluation.errorDetail}")
            }
        }

        if (_logcatEnabled.value) {
            if (!evaluation.errorDetail.isNullOrBlank()) {
                Log.e(TAG, headerLine)
                Log.d(TAG, metaLine)
                Log.d(TAG, "  extras: $extrasSummary")
                Log.e(TAG, evalLine)
            } else if (evaluation.isLockedPackage && !evaluation.shouldRedact && !evaluation.isTemporarilyUnlocked) {
                Log.w(TAG, headerLine)
                Log.d(TAG, metaLine)
                Log.d(TAG, "  extras: $extrasSummary")
                Log.w(TAG, evalLine)
            } else {
                Log.i(TAG, headerLine)
                Log.d(TAG, metaLine)
                Log.d(TAG, "  extras: $extrasSummary")
                Log.i(TAG, evalLine)
            }
        }

        val combinedDetail = buildString {
            appendLine(headerLine)
            appendLine(metaLine.trim())
            appendLine("extras: $extrasSummary")
            append(evalLine.trim())
        }

        appendEntry(
            NotificationDiagnosticEntry(
                id = idCounter.getAndIncrement(),
                timestampMillis = System.currentTimeMillis(),
                eventType = eventType,
                packageName = sbn.packageName.orEmpty(),
                summary = "id=${sbn.id} ch=$channelId cat=${notification?.category ?: "none"} $decodedFlags",
                detail = combinedDetail,
                actionTaken = evaluation.actionTaken,
                isProblem = !evaluation.errorDetail.isNullOrBlank() ||
                    (evaluation.isLockedPackage && !evaluation.shouldRedact && !evaluation.isTemporarilyUnlocked)
            )
        )
    }

    fun logAccessibilityTransition(
        eventPackage: String?,
        eventType: Int,
        className: String?,
        outcome: String
    ) {
        if (_logcatEnabled.value) {
            Log.d(
                TAG,
                "[ACCESSIBILITY] pkg=${eventPackage ?: "null"} eventType=$eventType class=${className ?: "null"} -> $outcome"
            )
        }
    }

    fun clearEntries() {
        synchronized(lock) {
            _entries.value = emptyList()
        }
    }

    fun buildDiagnosticReportText(
        context: Context,
        listenerConnected: Boolean,
        listenerPermissionGranted: Boolean,
        accessibilityConnected: Boolean,
        accessibilityPermissionEnabled: Boolean,
        lockedPackages: Set<String>,
        hideEnabled: Boolean,
        blockCompletely: Boolean
    ): String {
        val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        return buildString {
            appendLine("=== KnoxVault Notification & Accessibility Diagnostics ===")
            appendLine("Package: ${context.packageName}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Logcat Filter: adb logcat -s $TAG")
            appendLine("Accessibility Enabled in OS: $accessibilityPermissionEnabled")
            appendLine("Accessibility Service Connected: $accessibilityConnected")
            appendLine("Notification Access Granted: $listenerPermissionGranted")
            appendLine("Notification Listener Connected: $listenerConnected")
            appendLine("FastStore Snapshot Present: ${LockedNotificationFastStore.hasSnapshot(context)}")
            appendLine("Hide Locked Notifications: $hideEnabled | Block Completely: $blockCompletely")
            appendLine("Locked Packages (${lockedPackages.size}): ${lockedPackages.joinToString(", ").ifBlank { "none" }}")
            appendLine()
            appendLine("--- Recent Intercepted Events (${_entries.value.size}) ---")
            _entries.value.take(40).forEach { entry ->
                appendLine("[${formatter.format(Date(entry.timestampMillis))}] ${entry.eventType} (${entry.packageName}) -> ${entry.actionTaken}")
                appendLine(entry.detail)
                appendLine()
            }
        }
    }

    private fun inspectExtrasStructure(notification: Notification?): String {
        val extras = notification?.extras ?: return "null"
        return try {
            val keys = extras.keySet()?.sorted().orEmpty()
            if (keys.isEmpty()) return "[]"
            keys.joinToString(prefix = "[", postfix = "]") { key ->
                val rawValue = try {
                    @Suppress("DEPRECATION")
                    extras.get(key)
                } catch (_: Throwable) {
                    return@joinToString "$key=<UnreadableParcelable>"
                }
                when (rawValue) {
                    null -> "$key=null"
                    is CharSequence -> "$key=${rawValue.javaClass.simpleName}(len=${rawValue.length})"
                    is Array<*> -> "$key=Array(${rawValue.size})"
                    is Collection<*> -> "$key=Collection(${rawValue.size})"
                    is Number, is Boolean -> "$key=$rawValue"
                    else -> "$key=${rawValue.javaClass.simpleName}"
                }
            }
        } catch (t: Throwable) {
            "<extras-inspection-error:${t.javaClass.simpleName}>"
        }
    }

    private fun decodeFlags(flags: Int): List<String> {
        val list = mutableListOf<String>()
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) list.add("ONGOING_EVENT")
        if ((flags and Notification.FLAG_NO_CLEAR) != 0) list.add("NO_CLEAR")
        if ((flags and Notification.FLAG_FOREGROUND_SERVICE) != 0) list.add("FOREGROUND_SERVICE")
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) list.add("GROUP_SUMMARY")
        if ((flags and Notification.FLAG_AUTO_CANCEL) != 0) list.add("AUTO_CANCEL")
        if ((flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0) list.add("ONLY_ALERT_ONCE")
        if ((flags and Notification.FLAG_LOCAL_ONLY) != 0) list.add("LOCAL_ONLY")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (flags and Notification.FLAG_BUBBLE) != 0) {
            list.add("BUBBLE")
        }
        return list
    }

    private fun appendEntry(entry: NotificationDiagnosticEntry) {
        synchronized(lock) {
            val updated = listOf(entry) + _entries.value
            _entries.value = if (updated.size > MAX_HISTORY_SIZE) {
                updated.take(MAX_HISTORY_SIZE)
            } else {
                updated
            }
        }
    }
}
