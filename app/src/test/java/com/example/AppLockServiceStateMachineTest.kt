package com.example

import com.example.integration.applock.AppLockMonitorState
import com.example.integration.applock.AppLockServiceEvent
import com.example.integration.applock.AppLockServiceStateMachine
import com.example.integration.applock.AppLockSideEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic unit test suite for AppLockServiceStateMachine covering START_STICKY
 * Room rehydration, permission gating, screen-off pause & unlock revocation,
 * foreground interception with debouncing, app-exit immediate re-lock, and clean stop.
 */
class AppLockServiceStateMachineTest {

    private val ownPkg = "com.knoxvault.app"

    @Test
    fun `start requested enters Rehydrating then transitions to MonitoringActive when Room emits locked apps`() {
        val sm = AppLockServiceStateMachine()
        assertEquals(AppLockMonitorState.Stopped, sm.currentState())

        val startEffects = sm.dispatch(
            AppLockServiceEvent.StartRequested(
                isScreenInteractive = true,
                hasRequiredPermissions = true
            )
        )
        assertEquals(AppLockMonitorState.Rehydrating, sm.currentState())
        assertTrue(startEffects.any { it is AppLockSideEffect.UpdateNotification })

        val roomEffects = sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = setOf("com.instagram.android", "com.whatsapp"),
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )
        val state = sm.currentState()
        assertTrue(state is AppLockMonitorState.MonitoringActive)
        assertEquals(2, (state as AppLockMonitorState.MonitoringActive).lockedCount)
        assertTrue(roomEffects.any { it is AppLockSideEffect.UpdateNotification })
    }

    @Test
    fun `missing permissions holds in AwaitingPermissions and auto-recovers once granted`() {
        val sm = AppLockServiceStateMachine()
        sm.dispatch(AppLockServiceEvent.StartRequested(isScreenInteractive = true, hasRequiredPermissions = false))
        sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = setOf("com.instagram.android"),
                hasRequiredPermissions = false,
                isScreenInteractive = true
            )
        )
        assertEquals(AppLockMonitorState.AwaitingPermissions(1), sm.currentState())

        val recovered = sm.dispatch(
            AppLockServiceEvent.PermissionsEvaluated(
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )
        assertEquals(AppLockMonitorState.MonitoringActive(1, null), sm.currentState())
        assertTrue(recovered.any { it is AppLockSideEffect.UpdateNotification })
    }

    @Test
    fun `foreground locked app triggers debounced GateActive and immediate relock on app exit`() {
        val sm = AppLockServiceStateMachine(gateDebounceMillis = 650L)
        sm.dispatch(AppLockServiceEvent.StartRequested(isScreenInteractive = true, hasRequiredPermissions = true))
        sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = setOf("com.instagram.android"),
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )

        // First observation launches gate
        val firstEffects = sm.dispatch(
            AppLockServiceEvent.ForegroundAppObserved("com.instagram.android", ownPkg, nowMillis = 1000L)
        )
        assertEquals(AppLockMonitorState.GateActive("com.instagram.android", 1), sm.currentState())
        assertTrue(firstEffects.contains(AppLockSideEffect.LaunchLockGate("com.instagram.android")))

        // Rapid duplicate observation within debounce window does NOT re-launch gate
        val dupEffects = sm.dispatch(
            AppLockServiceEvent.ForegroundAppObserved("com.instagram.android", ownPkg, nowMillis = 1200L)
        )
        assertTrue(dupEffects.isEmpty())

        // Session unlocked -> allowed while inside Instagram
        sm.dispatch(AppLockServiceEvent.SessionUnlocked("com.instagram.android"))
        assertTrue(sm.isTemporarilyUnlocked("com.instagram.android"))
        assertEquals(AppLockMonitorState.MonitoringActive(1, "com.instagram.android"), sm.currentState())

        val allowedEffects = sm.dispatch(
            AppLockServiceEvent.ForegroundAppObserved("com.instagram.android", ownPkg, nowMillis = 2000L)
        )
        assertTrue(allowedEffects.isEmpty())

        // Leaving Instagram for Home Launcher immediately revokes unlock
        sm.dispatch(
            AppLockServiceEvent.ForegroundAppObserved("com.sec.android.app.launcher", ownPkg, nowMillis = 3000L)
        )
        assertFalse(sm.isTemporarilyUnlocked("com.instagram.android"))

        // Returning to Instagram triggers lock gate immediately
        val relockEffects = sm.dispatch(
            AppLockServiceEvent.ForegroundAppObserved("com.instagram.android", ownPkg, nowMillis = 4000L)
        )
        assertTrue(relockEffects.contains(AppLockSideEffect.LaunchLockGate("com.instagram.android")))
    }

    @Test
    fun `screen off pauses polling and revokes unlocks then screen on resumes monitoring`() {
        val sm = AppLockServiceStateMachine()
        sm.dispatch(AppLockServiceEvent.StartRequested(isScreenInteractive = true, hasRequiredPermissions = true))
        sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = setOf("com.whatsapp"),
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )
        sm.dispatch(AppLockServiceEvent.SessionUnlocked("com.whatsapp"))
        assertTrue(sm.isTemporarilyUnlocked("com.whatsapp"))

        sm.dispatch(AppLockServiceEvent.ScreenTurnedOff)
        assertEquals(AppLockMonitorState.PausedScreenOff(1), sm.currentState())
        assertFalse(sm.isTemporarilyUnlocked("com.whatsapp"))

        sm.dispatch(AppLockServiceEvent.ScreenTurnedOn(hasRequiredPermissions = true))
        assertEquals(AppLockMonitorState.MonitoringActive(1, null), sm.currentState())
    }

    @Test
    fun `removing last locked app transitions to IdleNoLockedApps and requests StopService`() {
        val sm = AppLockServiceStateMachine()
        sm.dispatch(AppLockServiceEvent.StartRequested(isScreenInteractive = true, hasRequiredPermissions = true))
        sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = setOf("com.whatsapp"),
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )

        val emptyEffects = sm.dispatch(
            AppLockServiceEvent.LockedPackagesChanged(
                packages = emptySet(),
                hasRequiredPermissions = true,
                isScreenInteractive = true
            )
        )
        assertEquals(AppLockMonitorState.IdleNoLockedApps, sm.currentState())
        assertTrue(emptyEffects.contains(AppLockSideEffect.StopService))
    }
}
