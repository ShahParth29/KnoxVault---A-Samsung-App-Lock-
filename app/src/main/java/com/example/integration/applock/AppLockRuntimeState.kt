package com.example.integration.applock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide, thread-safe coordinator bridging Room/Repository, AppLockAccessibilityService,
 * AppLockGateActivity, and the explicit AppLockServiceStateMachine.
 */
object AppLockRuntimeState {

    val stateMachine = AppLockServiceStateMachine()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _hideLockedNotifications = MutableStateFlow(true)
    val hideLockedNotifications: StateFlow<Boolean> = _hideLockedNotifications.asStateFlow()

    private val _isNotificationListenerConnected = MutableStateFlow(false)
    val isNotificationListenerConnected: StateFlow<Boolean> = _isNotificationListenerConnected.asStateFlow()

    private val _isAccessibilityConnected = MutableStateFlow(false)
    val isAccessibilityConnected: StateFlow<Boolean> = _isAccessibilityConnected.asStateFlow()

    private val _redactionSweepRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val redactionSweepRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _redactionSweepRequests

    private val _diagnosticDumpRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val diagnosticDumpRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _diagnosticDumpRequests

    val monitorState: StateFlow<AppLockMonitorState> = stateMachine.state

    fun setHideLockedNotifications(enabled: Boolean) {
        _hideLockedNotifications.value = enabled
        if (enabled) {
            requestActiveNotificationRedaction()
        }
    }

    fun isHideNotificationsEnabled(): Boolean = _hideLockedNotifications.value

    fun setNotificationListenerConnected(connected: Boolean) {
        _isNotificationListenerConnected.value = connected
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _isAccessibilityConnected.value = connected
    }

    fun requestActiveNotificationRedaction() {
        _redactionSweepRequests.tryEmit(Unit)
    }

    fun requestDiagnosticDump() {
        _diagnosticDumpRequests.tryEmit(Unit)
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            stateMachine.dispatch(AppLockServiceEvent.StopRequested)
        }
    }

    fun getLockedPackages(): Set<String> = stateMachine.lockedPackagesSnapshot()

    fun syncLockedPackages(
        packages: Set<String>,
        hasRequiredPermissions: Boolean = true,
        isScreenInteractive: Boolean = true
    ): List<AppLockSideEffect> {
        return stateMachine.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = packages,
                hasRequiredPermissions = hasRequiredPermissions,
                isScreenInteractive = isScreenInteractive
            )
        )
    }

    fun grantSessionUnlock(packageName: String) {
        stateMachine.dispatch(AppLockServiceEvent.SessionUnlocked(packageName))
    }

    fun revokeSessionUnlock(packageName: String) {
        if (stateMachine.isTemporarilyUnlocked(packageName)) {
            stateMachine.dispatch(
                AppLockServiceEvent.LockAllRequested(
                    hasRequiredPermissions = true,
                    isScreenInteractive = true
                )
            )
            requestActiveNotificationRedaction()
        }
    }

    fun revokeAllSessionUnlocks(
        hasRequiredPermissions: Boolean = true,
        isScreenInteractive: Boolean = true
    ) {
        stateMachine.dispatch(
            AppLockServiceEvent.LockAllRequested(
                hasRequiredPermissions = hasRequiredPermissions,
                isScreenInteractive = isScreenInteractive
            )
        )
        requestActiveNotificationRedaction()
    }

    fun notifyGateDismissed(
        hasRequiredPermissions: Boolean = true,
        isScreenInteractive: Boolean = true
    ) {
        stateMachine.dispatch(
            AppLockServiceEvent.GateDismissed(
                hasRequiredPermissions = hasRequiredPermissions,
                isScreenInteractive = isScreenInteractive
            )
        )
    }

    fun isTemporarilyUnlocked(packageName: String): Boolean =
        stateMachine.isTemporarilyUnlocked(packageName)

    /**
     * Evaluates a newly observed foreground package via the state machine and returns the
     * target package name if the Lock Gate should be launched now.
     */
    fun evaluateForegroundPackage(
        foregroundPackage: String,
        ownPackageName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String? {
        val effects = stateMachine.dispatch(
            AppLockServiceEvent.ForegroundAppObserved(
                packageName = foregroundPackage,
                ownPackageName = ownPackageName,
                nowMillis = nowMillis
            )
        )
        return effects.filterIsInstance<AppLockSideEffect.LaunchLockGate>()
            .firstOrNull()
            ?.packageName
    }
}
