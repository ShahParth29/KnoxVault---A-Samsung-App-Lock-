package com.example

import android.app.Application
import com.example.core.security.SecondaryUserGuard

/**
 * Application entry point enforcing single-instance execution in the primary user profile (User 0)
 * and suppressing cloned / Dual Messenger secondary-user copies automatically.
 */
class KnoxVaultApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(this)
    }
}
