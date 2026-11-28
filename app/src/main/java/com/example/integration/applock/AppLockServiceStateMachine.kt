package com.example.integration.applock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Explicit finite state machine governing KnoxVault AppLock enforcement via
 * [AppLockAccessibilityService].
 *
 * Guarantees deterministic, persisted state transitions across:
 *  - OS-bound AccessibilityService reconnections (surviving Recents swipe-away)
 *  - Room ProtectedAppDao live Flow updates
 *  - Screen OFF / ON / USER_PRESENT lifecycle events
 *  - Accessibility permission grants & revocations
 *  - Active foreground app observation, Gate launch debouncing, and immediate re-lock on exit
 */
sealed interface AppLockMonitorState {
    val label: String

    data object Stopped : AppLockMonitorState {
        override val label: String = "Stopped"
    }

    data object Rehydrating : AppLockMonitorState {
        override val label: String = "Starting"
    }

    data class AwaitingPermissions(val lockedCount: Int) : AppLockMonitorState {
        override val label: String = "Permissions needed"
    }

    data object IdleNoLockedApps : AppLockMonitorState {
        override val label: String = "Standby"
    }

    data class MonitoringActive(
        val lockedCount: Int,
        val activeUnlockedPackage: String? = null
    ) : AppLockMonitorState {
        override val label: String = "Active"
    }

    data class PausedScreenOff(val lockedCount: Int) : AppLockMonitorState {
        override val label: String = "Paused (screen off)"
    }

    data class GateActive(
        val targetPackage: String,
        val lockedCount: Int
    ) : AppLockMonitorState {
        override val label: String = "Verifying"
    }
}

sealed interface AppLockServiceEvent {
    data class StartRequested(
        val isScreenInteractive: Boolean,
        val hasRequiredPermissions: Boolean
    ) : AppLockServiceEvent

    data class LockedPackagesChanged(
        val packages: Set<String>,
        val hasRequiredPermissions: Boolean,
        val isScreenInteractive: Boolean
    ) : AppLockServiceEvent

    data class PermissionsEvaluated(
        val hasRequiredPermissions: Boolean,
        val isScreenInteractive: Boolean
    ) : AppLockServiceEvent

    data object ScreenTurnedOff : AppLockServiceEvent

    data class ScreenTurnedOn(
        val hasRequiredPermissions: Boolean
    ) : AppLockServiceEvent

    data class ForegroundAppObserved(
        val packageName: String,
        val ownPackageName: String,
        val nowMillis: Long = System.currentTimeMillis()
    ) : AppLockServiceEvent

    data class SessionUnlocked(
        val packageName: String
    ) : AppLockServiceEvent

    data class GateDismissed(
        val hasRequiredPermissions: Boolean,
        val isScreenInteractive: Boolean
    ) : AppLockServiceEvent

    data class LockAllRequested(
        val hasRequiredPermissions: Boolean,
        val isScreenInteractive: Boolean
    ) : AppLockServiceEvent

    data object StopRequested : AppLockServiceEvent
}

sealed interface AppLockSideEffect {
    data class LaunchLockGate(val packageName: String) : AppLockSideEffect
    data class UpdateNotification(val state: AppLockMonitorState) : AppLockSideEffect
    data object StopService : AppLockSideEffect
}

class AppLockServiceStateMachine(
    private val gateDebounceMillis: Long = 650L
) {
    private val lock = Any()

    private val _state = MutableStateFlow<AppLockMonitorState>(AppLockMonitorState.Stopped)
    val state: StateFlow<AppLockMonitorState> = _state.asStateFlow()

    private var lockedPackages: Set<String> = emptySet()
    private var activeUnlockedPackage: String? = null
    private var lastGateLaunch: Pair<String, Long>? = null
    private var hasReceivedPackageSnapshot: Boolean = false
    private var isScreenInteractive: Boolean = true
    private var hasRequiredPermissions: Boolean = false

    fun currentState(): AppLockMonitorState = _state.value

    fun lockedPackagesSnapshot(): Set<String> = synchronized(lock) { lockedPackages }

    fun isTemporarilyUnlocked(packageName: String): Boolean = synchronized(lock) {
        activeUnlockedPackage == packageName
    }

    fun dispatch(event: AppLockServiceEvent): List<AppLockSideEffect> = synchronized(lock) {
        val effects = mutableListOf<AppLockSideEffect>()
        val previous = _state.value

        when (event) {
            is AppLockServiceEvent.StartRequested -> {
                isScreenInteractive = event.isScreenInteractive
                hasRequiredPermissions = event.hasRequiredPermissions
                val next = if (!hasReceivedPackageSnapshot) {
                    AppLockMonitorState.Rehydrating
                } else {
                    computeSteadyState()
                }
                _state.value = next
                effects.add(AppLockSideEffect.UpdateNotification(next))
            }

            is AppLockServiceEvent.LockedPackagesChanged -> {
                hasReceivedPackageSnapshot = true
                hasRequiredPermissions = event.hasRequiredPermissions
                isScreenInteractive = event.isScreenInteractive

                val clean = event.packages.filter { it.isNotBlank() }.toSet()
                lockedPackages = clean
                if (activeUnlockedPackage != null && activeUnlockedPackage !in clean) {
                    activeUnlockedPackage = null
                }

                if (clean.isEmpty()) {
                    activeUnlockedPackage = null
                    lastGateLaunch = null
                    _state.value = AppLockMonitorState.IdleNoLockedApps
                    effects.add(AppLockSideEffect.UpdateNotification(AppLockMonitorState.IdleNoLockedApps))
                    effects.add(AppLockSideEffect.StopService)
                } else {
                    val next = computeSteadyState()
                    _state.value = next
                    if (next != previous) {
                        effects.add(AppLockSideEffect.UpdateNotification(next))
                    }
                }
            }

            is AppLockServiceEvent.PermissionsEvaluated -> {
                hasRequiredPermissions = event.hasRequiredPermissions
                isScreenInteractive = event.isScreenInteractive
                if (_state.value != AppLockMonitorState.Stopped && hasReceivedPackageSnapshot) {
                    val next = computeSteadyState()
                    _state.value = next
                    if (next != previous) {
                        effects.add(AppLockSideEffect.UpdateNotification(next))
                    }
                }
            }

            AppLockServiceEvent.ScreenTurnedOff -> {
                isScreenInteractive = false
                activeUnlockedPackage = null
                lastGateLaunch = null
                if (lockedPackages.isNotEmpty() && _state.value != AppLockMonitorState.Stopped) {
                    val next = AppLockMonitorState.PausedScreenOff(lockedPackages.size)
                    _state.value = next
                    if (next != previous) {
                        effects.add(AppLockSideEffect.UpdateNotification(next))
                    }
                }
            }

            is AppLockServiceEvent.ScreenTurnedOn -> {
                isScreenInteractive = true
                hasRequiredPermissions = event.hasRequiredPermissions
                if (_state.value != AppLockMonitorState.Stopped && lockedPackages.isNotEmpty()) {
                    val next = computeSteadyState()
                    _state.value = next
                    if (next != previous) {
                        effects.add(AppLockSideEffect.UpdateNotification(next))
                    }
                }
            }

            is AppLockServiceEvent.ForegroundAppObserved -> {
                val fg = event.packageName
                if (fg.isBlank() || fg == event.ownPackageName || fg in IGNORED_SYSTEM_PACKAGES) {
                    return@synchronized effects
                }

                // Leaving a temporarily unlocked app immediately revokes its session grant
                if (activeUnlockedPackage != null && fg != activeUnlockedPackage) {
                    activeUnlockedPackage = null
                    if (_state.value is AppLockMonitorState.MonitoringActive) {
                        _state.value = AppLockMonitorState.MonitoringActive(
                            lockedCount = lockedPackages.size,
                            activeUnlockedPackage = null
                        )
                    }
                }

                // If user returned to Home or another non-locked app, exit GateActive cleanly
                if (fg !in lockedPackages) {
                    if (_state.value is AppLockMonitorState.GateActive) {
                        val next = computeSteadyState()
                        _state.value = next
                    }
                    return@synchronized effects
                }

                // Foreground app is locked and not currently unlocked for this session
                if (activeUnlockedPackage != fg) {
                    val last = lastGateLaunch
                    if (last != null && last.first == fg && (event.nowMillis - last.second) < gateDebounceMillis) {
                        return@synchronized effects
                    }
                    lastGateLaunch = fg to event.nowMillis
                    val gateState = AppLockMonitorState.GateActive(
                        targetPackage = fg,
                        lockedCount = lockedPackages.size
                    )
                    _state.value = gateState
                    effects.add(AppLockSideEffect.LaunchLockGate(fg))
                }
            }

            is AppLockServiceEvent.SessionUnlocked -> {
                activeUnlockedPackage = event.packageName
                lastGateLaunch = null
                if (lockedPackages.isNotEmpty() && _state.value != AppLockMonitorState.Stopped) {
                    val next = computeSteadyState()
                    _state.value = next
                }
            }

            is AppLockServiceEvent.GateDismissed -> {
                hasRequiredPermissions = event.hasRequiredPermissions
                isScreenInteractive = event.isScreenInteractive
                lastGateLaunch = null
                if (_state.value != AppLockMonitorState.Stopped && lockedPackages.isNotEmpty()) {
                    val next = computeSteadyState()
                    _state.value = next
                }
            }

            is AppLockServiceEvent.LockAllRequested -> {
                activeUnlockedPackage = null
                lastGateLaunch = null
                hasRequiredPermissions = event.hasRequiredPermissions
                isScreenInteractive = event.isScreenInteractive
                if (_state.value != AppLockMonitorState.Stopped) {
                    val next = computeSteadyState()
                    _state.value = next
                    effects.add(AppLockSideEffect.UpdateNotification(next))
                }
            }

            AppLockServiceEvent.StopRequested -> {
                activeUnlockedPackage = null
                lastGateLaunch = null
                hasReceivedPackageSnapshot = false
                _state.value = AppLockMonitorState.Stopped
            }
        }

        effects
    }

    private fun computeSteadyState(): AppLockMonitorState {
        if (lockedPackages.isEmpty()) return AppLockMonitorState.IdleNoLockedApps
        if (!hasRequiredPermissions) return AppLockMonitorState.AwaitingPermissions(lockedPackages.size)
        if (!isScreenInteractive) return AppLockMonitorState.PausedScreenOff(lockedPackages.size)
        return AppLockMonitorState.MonitoringActive(
            lockedCount = lockedPackages.size,
            activeUnlockedPackage = activeUnlockedPackage
        )
    }

    companion object {
        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "com.android.systemui",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller"
        )
    }
}
