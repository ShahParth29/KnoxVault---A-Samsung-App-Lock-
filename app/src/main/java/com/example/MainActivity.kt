package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.security.SecondaryUserGuard
import com.example.core.ui.VaultOperationResultDialog
import com.example.core.ui.obsidianAmbientBackground
import com.example.feature.KnoxVaultViewModel
import com.example.feature.about.AboutScreen
import com.example.feature.appselection.AppSelectionScreen
import com.example.feature.diagnostics.DeviceCompatibilityScreen
import com.example.feature.diagnostics.NotificationDiagnosticsScreen
import com.example.feature.onboarding.SecuritySetupScreen
import com.example.feature.onboarding.VaultLockGateScreen
import com.example.feature.onboarding.WelcomeScreen
import com.example.feature.protectedapps.ProtectedAppsScreen
import com.example.feature.securitysettings.SecuritySettingsScreen
import com.example.ui.theme.KnoxVaultTheme

object KnoxVaultRoutes {
    const val WELCOME = "welcome"
    const val SECURITY_SETUP = "security_setup"
    const val APP_SELECTION = "app_selection"
    const val PROTECTED_APPS = "protected_apps"
    const val SECURITY_SETTINGS = "security_settings"
    const val COMPATIBILITY_DETAIL = "compatibility_detail"
    const val NOTIFICATION_DIAGNOSTICS = "notification_diagnostics"
    const val ABOUT = "about"
}

private data class MainNavTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val mainTabs = listOf(
    MainNavTab(
        route = KnoxVaultRoutes.APP_SELECTION,
        label = "Apps",
        selectedIcon = Icons.Rounded.Apps,
        unselectedIcon = Icons.Outlined.Apps,
        testTag = "nav_apps"
    ),
    MainNavTab(
        route = KnoxVaultRoutes.PROTECTED_APPS,
        label = "Locked",
        selectedIcon = Icons.Rounded.Lock,
        unselectedIcon = Icons.Outlined.Lock,
        testTag = "nav_protected"
    ),
    MainNavTab(
        route = KnoxVaultRoutes.SECURITY_SETTINGS,
        label = "Settings",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_security"
    ),
    MainNavTab(
        route = KnoxVaultRoutes.ABOUT,
        label = "About",
        selectedIcon = Icons.Rounded.Info,
        unselectedIcon = Icons.Outlined.Info,
        testTag = "nav_about"
    )
)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(this)) {
            Toast.makeText(
                applicationContext,
                "KnoxVault runs on your main profile only. Duplicate icon removed.",
                Toast.LENGTH_SHORT
            ).show()
            finishAndRemoveTask()
            return
        }
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()
        setContent {
            KnoxVaultTheme {
                KnoxVaultAppRoot(activity = this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
private fun KnoxVaultAppRoot(
    activity: FragmentActivity,
    viewModel: KnoxVaultViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Short
        )
        viewModel.dismissSnackbar()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_RESUME -> viewModel.refreshAllDiagnosticsAndApps(recordAudit = false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var hasPromptedNotificationOnce by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            hasPromptedNotificationOnce = true
        }
        viewModel.refreshAllDiagnosticsAndApps(recordAudit = false)
    }

    val openAccessibilitySettings: () -> Unit = {
        try {
            activity.startActivity(viewModel.getAccessibilitySettingsIntent())
        } catch (_: Throwable) {
            viewModel.showSnackbarMessage("Open Android Settings → Accessibility → Installed apps → KnoxVault.")
        }
    }

    val openOverlayPermissionSettings: () -> Unit = {
        try {
            activity.startActivity(viewModel.getOverlayPermissionSettingsIntent())
        } catch (_: Throwable) {
            // Safe fallback
        }
    }

    val openWorkProfileSettings: () -> Unit = {
        try {
            activity.startActivity(viewModel.getWorkProfileSettingsIntent())
        } catch (_: Throwable) {
            // Safe fallback
        }
    }

    val openNotificationListenerSettings: () -> Unit = {
        try {
            activity.startActivity(viewModel.getNotificationListenerSettingsIntent())
        } catch (_: Throwable) {
            viewModel.showSnackbarMessage("Open Android Settings → Notification access to enable KnoxVault.")
        }
    }

    val openAppInfoSettings: () -> Unit = {
        try {
            activity.startActivity(viewModel.getAppInfoSettingsIntent())
        } catch (_: Throwable) {
            viewModel.showSnackbarMessage("Open Android Settings → Apps → KnoxVault → ⋮ → Allow restricted settings.")
        }
    }

    val requestNotificationPermission: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (hasPromptedNotificationOnce) {
                try {
                    activity.startActivity(viewModel.getNotificationSettingsIntent())
                } catch (_: Throwable) {
                    // Safe fallback
                }
            } else {
                hasPromptedNotificationOnce = true
                try {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Throwable) {
                    try {
                        activity.startActivity(viewModel.getNotificationSettingsIntent())
                    } catch (_: Throwable) {
                        // Safe fallback
                    }
                }
            }
        } else {
            try {
                activity.startActivity(viewModel.getNotificationSettingsIntent())
            } catch (_: Throwable) {
                viewModel.refreshAllDiagnosticsAndApps(recordAudit = false)
            }
        }
    }

    if (!uiState.isInitialized) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .obsidianAmbientBackground(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    if (uiState.securityConfig.onboardingCompleted &&
        uiState.securityConfig.hasPinConfigured &&
        !uiState.isVaultUnlocked
    ) {
        VaultLockGateScreen(
            config = uiState.securityConfig,
            biometricAvailable = uiState.compatibility?.biometricStatus?.strongBiometricAvailable == true,
            errorMessage = uiState.authFeedbackError,
            onUnlockWithPin = viewModel::unlockWithPin,
            onTriggerBiometric = { viewModel.triggerBiometricUnlock(activity) },
            onResetVaultSetup = viewModel::resetVaultSetup
        )
        return
    }

    val navController = rememberNavController()
    val startDestination = remember {
        if (uiState.securityConfig.onboardingCompleted) {
            KnoxVaultRoutes.APP_SELECTION
        } else {
            KnoxVaultRoutes.WELCOME
        }
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showMainChrome = currentRoute in mainTabs.map { it.route }

    LaunchedEffect(uiState.securityConfig.onboardingCompleted, currentRoute) {
        if (!uiState.securityConfig.onboardingCompleted && currentRoute in mainTabs.map { it.route }) {
            navController.navigate(KnoxVaultRoutes.SECURITY_SETUP) {
                popUpTo(navController.graph.findStartDestination().id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .obsidianAmbientBackground()
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(16.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            bottomBar = {
                if (showMainChrome && !useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        mainTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showMainChrome && useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.statusBarsPadding()
                    ) {
                        mainTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                val topLevelRoutes = remember { mainTabs.map { it.route }.toSet() }
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    enterTransition = {
                        if (targetState.destination.route in topLevelRoutes &&
                            initialState.destination.route in topLevelRoutes
                        ) {
                            fadeIn(animationSpec = tween(180))
                        } else {
                            slideInHorizontally(animationSpec = tween(220)) { it / 5 } + fadeIn(tween(180))
                        }
                    },
                    exitTransition = {
                        if (targetState.destination.route in topLevelRoutes &&
                            initialState.destination.route in topLevelRoutes
                        ) {
                            fadeOut(animationSpec = tween(140))
                        } else {
                            slideOutHorizontally(animationSpec = tween(200)) { -it / 6 } + fadeOut(tween(140))
                        }
                    },
                    popEnterTransition = {
                        slideInHorizontally(animationSpec = tween(220)) { -it / 6 } + fadeIn(tween(180))
                    },
                    popExitTransition = {
                        slideOutHorizontally(animationSpec = tween(200)) { it / 5 } + fadeOut(tween(140))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    composable(KnoxVaultRoutes.WELCOME) {
                        WelcomeScreen(
                            onGetStarted = {
                                viewModel.refreshAllDiagnosticsAndApps(recordAudit = true)
                                navController.navigate(KnoxVaultRoutes.SECURITY_SETUP)
                            }
                        )
                    }

                    composable(KnoxVaultRoutes.SECURITY_SETUP) {
                        SecuritySetupScreen(
                            config = uiState.securityConfig,
                            compatibility = uiState.compatibility,
                            onBack = { navController.popBackStack() },
                            onSavePin = { pin -> viewModel.configurePin(pin, showSnackbar = false) },
                            onToggleBiometric = viewModel::toggleBiometricEnabled,
                            onGrantAccessibilityAccess = openAccessibilitySettings,
                            onGrantOverlayPermission = openOverlayPermissionSettings,
                            onRequestNotificationPermission = requestNotificationPermission,
                            onGrantNotificationListenerAccess = openNotificationListenerSettings,
                            onOpenAppInfoSettings = openAppInfoSettings,
                            onCompleteSetup = {
                                viewModel.completeOnboardingSetup {
                                    navController.navigate(KnoxVaultRoutes.APP_SELECTION) {
                                        popUpTo(KnoxVaultRoutes.WELCOME) { inclusive = true }
                                    }
                                }
                            }
                        )
                    }

                    composable(KnoxVaultRoutes.APP_SELECTION) {
                        AppSelectionScreen(
                            uiState = uiState,
                            onSearchChange = viewModel::updateSearchQuery,
                            onFilterChange = viewModel::updateFilterCategory,
                            onToggleAppProtection = viewModel::toggleAppProtection,
                            onGrantAccessibilityAccess = openAccessibilitySettings,
                            onGrantOverlayPermission = openOverlayPermissionSettings,
                            onRequestNotificationPermission = requestNotificationPermission,
                            onGrantNotificationListenerAccess = openNotificationListenerSettings,
                            onOpenAppInfoSettings = openAppInfoSettings,
                            onOpenWorkProfileSettings = openWorkProfileSettings,
                            onLockVaultNow = viewModel::lockVaultAndContainer,
                            onRefresh = { viewModel.refreshAllDiagnosticsAndApps(recordAudit = false) }
                        )
                    }

                    composable(KnoxVaultRoutes.PROTECTED_APPS) {
                        ProtectedAppsScreen(
                            uiState = uiState,
                            onAddApps = { navigateToTab(KnoxVaultRoutes.APP_SELECTION) },
                            onUnlockAndLaunch = viewModel::unlockAndLaunchProtectedApp,
                            onRelockApp = viewModel::relockSingleProtectedApp,
                            onRemoveProtectedApp = viewModel::removeProtectedApp,
                            onLockAllNow = viewModel::lockVaultAndContainer
                        )
                    }

                    composable(KnoxVaultRoutes.SECURITY_SETTINGS) {
                        SecuritySettingsScreen(
                            uiState = uiState,
                            onToggleBiometric = viewModel::toggleBiometricEnabled,
                            onToggleHideNotifications = viewModel::toggleHideLockedNotifications,
                            onToggleBlockNotifications = viewModel::toggleBlockLockedNotifications,
                            onUpdatePin = { pin -> viewModel.configurePin(pin) },
                            onUpdateAutoLock = viewModel::updateAutoLockTimeout,
                            onLockContainerNow = viewModel::lockVaultAndContainer,
                            onActivateKpeLicense = viewModel::activateKpeLicense,
                            onOpenDeviceCompatibility = {
                                navController.navigate(KnoxVaultRoutes.COMPATIBILITY_DETAIL)
                            },
                            onOpenNotificationDiagnostics = {
                                navController.navigate(KnoxVaultRoutes.NOTIFICATION_DIAGNOSTICS)
                            },
                            onOpenAbout = {
                                navigateToTab(KnoxVaultRoutes.ABOUT)
                            },
                            onGrantAccessibilityAccess = openAccessibilitySettings,
                            onGrantOverlayPermission = openOverlayPermissionSettings,
                            onRequestNotificationPermission = requestNotificationPermission,
                            onGrantNotificationListenerAccess = openNotificationListenerSettings,
                            onOpenAppInfoSettings = openAppInfoSettings,
                            onOpenWorkProfileSettings = openWorkProfileSettings,
                            onRemoveDeviceOwner = viewModel::unlockAllAndRemoveDeviceOwner
                        )
                    }

                    composable(KnoxVaultRoutes.COMPATIBILITY_DETAIL) {
                        DeviceCompatibilityScreen(
                            report = uiState.compatibility,
                            isRefreshing = uiState.isRefreshing,
                            showContinueAction = false,
                            onBack = { navController.popBackStack() },
                            onRefresh = { viewModel.refreshAllDiagnosticsAndApps(recordAudit = true) }
                        )
                    }

                    composable(KnoxVaultRoutes.NOTIFICATION_DIAGNOSTICS) {
                        NotificationDiagnosticsScreen(
                            uiState = uiState,
                            onBack = { navController.popBackStack() },
                            onScanActiveNotifications = viewModel::triggerNotificationDiagnosticScan,
                            onToggleLogcat = viewModel::toggleDiagnosticLogcat,
                            onClearLogs = viewModel::clearNotificationDiagnostics,
                            onBuildReportText = viewModel::buildNotificationDiagnosticReport,
                            onGrantNotificationListenerAccess = openNotificationListenerSettings,
                            onGrantAccessibilityAccess = openAccessibilitySettings,
                            onOpenAppInfoSettings = openAppInfoSettings,
                            onShowMessage = viewModel::showSnackbarMessage
                        )
                    }

                    composable(KnoxVaultRoutes.ABOUT) {
                        AboutScreen(
                            showBackButton = false,
                            onShowMessage = viewModel::showSnackbarMessage
                        )
                    }
                }
            }
        }
    }

    uiState.activeBanner?.let { bannerResult ->
        VaultOperationResultDialog(
            result = bannerResult,
            onDismiss = viewModel::dismissBanner,
            deviceOwnerCommand = uiState.deviceOwnerSetupCommand,
            onRecheckAuthorization = { viewModel.refreshAllDiagnosticsAndApps(recordAudit = false) }
        )
    }
}
