package com.example.core.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Automatically disables duplicate KnoxVault launcher and background components if an installer
 * or OEM dual-app profile (e.g., Samsung Dual Messenger User 95) starts or updates the package
 * inside a secondary user space.
 */
class SecondaryUserCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val safeContext = context ?: return
        SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(safeContext)
    }
}
