package com.example.integration.enterprise

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context

/**
 * Optional Device Admin / Device Owner receiver for Tier 2 in-place OS suspension
 * and Samsung Knox ApplicationPolicy hard-blocking.
 *
 * Intentionally does NOT provision a secondary Work Profile so KnoxVault remains
 * a single clean application on the user's device.
 */
class KnoxVaultDeviceAdminReceiver : DeviceAdminReceiver() {
    companion object {
        fun getComponentName(context: Context): ComponentName =
            ComponentName(context.applicationContext, KnoxVaultDeviceAdminReceiver::class.java)
    }
}
