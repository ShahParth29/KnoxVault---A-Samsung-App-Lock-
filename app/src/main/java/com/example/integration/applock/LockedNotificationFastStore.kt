package com.example.integration.applock

import android.content.Context

/**
 * Synchronous sub-millisecond fast-path cache backed by SharedPreferences and volatile memory
 * for [AppLockNotificationListenerService].
 *
 * Ensures [AppLockNotificationListenerService.onNotificationPosted] never has to wait on async
 * Room/DataStore coroutine hops before calling cancelNotification(), eliminating race conditions
 * where incoming locked-app notifications briefly flash or remain visible.
 */
object LockedNotificationFastStore {

    private const val PREFS_NAME = "knoxvault_notif_fast_cache"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_HIDE_ENABLED = "hide_enabled"
    private const val KEY_BLOCK_COMPLETELY = "block_completely"
    private const val KEY_LOCKED_PACKAGES = "locked_packages"

    @Volatile
    private var cachedInitialized: Boolean = false

    @Volatile
    private var cachedHideEnabled: Boolean = true

    @Volatile
    private var cachedBlockCompletely: Boolean = false

    @Volatile
    private var cachedLockedPackages: Set<String> = emptySet()

    fun hasSnapshot(context: Context): Boolean {
        if (cachedInitialized) return true
        return try {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val initialized = prefs.getBoolean(KEY_INITIALIZED, false)
            if (initialized) {
                cachedHideEnabled = prefs.getBoolean(KEY_HIDE_ENABLED, true)
                cachedBlockCompletely = prefs.getBoolean(KEY_BLOCK_COMPLETELY, false)
                cachedLockedPackages = prefs.getStringSet(KEY_LOCKED_PACKAGES, emptySet())?.toSet().orEmpty()
                cachedInitialized = true
            }
            initialized
        } catch (_: Throwable) {
            false
        }
    }

    fun readHideEnabledSync(context: Context): Boolean {
        if (!cachedInitialized) hasSnapshot(context)
        return cachedHideEnabled
    }

    fun readBlockCompletelySync(context: Context): Boolean {
        if (!cachedInitialized) hasSnapshot(context)
        return cachedBlockCompletely
    }

    fun readLockedPackagesSync(context: Context): Set<String> {
        if (!cachedInitialized) hasSnapshot(context)
        return cachedLockedPackages
    }

    fun updateHideEnabled(context: Context, enabled: Boolean) {
        cachedHideEnabled = enabled
        cachedInitialized = true
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_HIDE_ENABLED, enabled)
                .apply()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun updateBlockCompletely(context: Context, blockCompletely: Boolean) {
        cachedBlockCompletely = blockCompletely
        cachedInitialized = true
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_BLOCK_COMPLETELY, blockCompletely)
                .apply()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun updateLockedPackages(context: Context, packages: Set<String>) {
        val clean = packages.filter { it.isNotBlank() }.toSet()
        cachedLockedPackages = clean
        cachedInitialized = true
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putStringSet(KEY_LOCKED_PACKAGES, clean)
                .apply()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun updateAll(
        context: Context,
        hideEnabled: Boolean,
        blockCompletely: Boolean,
        packages: Set<String>
    ) {
        val clean = packages.filter { it.isNotBlank() }.toSet()
        cachedHideEnabled = hideEnabled
        cachedBlockCompletely = blockCompletely
        cachedLockedPackages = clean
        cachedInitialized = true
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putBoolean(KEY_HIDE_ENABLED, hideEnabled)
                .putBoolean(KEY_BLOCK_COMPLETELY, blockCompletely)
                .putStringSet(KEY_LOCKED_PACKAGES, clean)
                .apply()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun clearAll(context: Context) {
        cachedHideEnabled = false
        cachedBlockCompletely = false
        cachedLockedPackages = emptySet()
        cachedInitialized = false
        try {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }
}
