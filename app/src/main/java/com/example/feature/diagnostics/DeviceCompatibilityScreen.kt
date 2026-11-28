package com.example.feature.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.ActiveSecurityEnvironment
import com.example.core.common.DeviceCompatibilityReport
import com.example.core.common.DiagnosticStatus
import com.example.core.ui.DiagnosticRow
import com.example.core.ui.StatusPill
import com.example.core.ui.VaultCard
import com.example.core.ui.VaultSectionHeader
import com.example.core.ui.obsidianAmbientBackground

/**
 * Screen 2: Device Compatibility — live, unsimulated Samsung Knox, SEAMS,
 * Android Enterprise, Keystore, and Biometric hardware diagnostics.
 */
@Composable
fun DeviceCompatibilityScreen(
    report: DeviceCompatibilityReport?,
    isRefreshing: Boolean,
    showContinueAction: Boolean,
    onBack: (() -> Unit)? = null,
    onRefresh: () -> Unit,
    onContinueToSetup: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .obsidianAmbientBackground()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("compat_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Device Compatibility",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Live hardware, Knox, and Enterprise telemetry",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    modifier = Modifier.testTag("compat_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Re-run diagnostics",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (report == null) {
                VaultCard {
                    Text(
                        text = "Inspecting device hardware, Knox services, and enterprise enrollment...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // Active Security Environment Summary
                VaultCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VaultSectionHeader(
                            title = "Active Security Model",
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = report.activeEnvironment.shortBadge,
                            status = when (report.activeEnvironment) {
                                ActiveSecurityEnvironment.KNOX_OS_APPLOCK,
                                ActiveSecurityEnvironment.ANDROID_OS_SUSPEND_APPLOCK,
                                ActiveSecurityEnvironment.APPLOCK_GUARD_ACTIVE,
                                ActiveSecurityEnvironment.ANDROID_ENTERPRISE_PROFILE -> DiagnosticStatus.VERIFIED
                                ActiveSecurityEnvironment.APPLOCK_PERMISSIONS_NEEDED -> DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = report.activeEnvironment.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = report.activeEnvironment.securityModelNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Tier 1 Personal Phone AppLock Guard Status
                VaultCard {
                    VaultSectionHeader(
                        title = "AppLock Guard (Zero-Background Mode)",
                        subtitle = "OS-bound Accessibility & Notification Listener — survives closing from Recents"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DiagnosticRow(
                        label = "Accessibility Service",
                        value = if (report.appLockGuardStatus.hasAccessibilityAccess) "Active" else "Not Enabled",
                        status = if (report.appLockGuardStatus.hasAccessibilityAccess) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = "Detects foreground app transitions without running a persistent background notification."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Notification Access",
                        value = if (report.appLockGuardStatus.hasNotificationListenerAccess) "Granted" else "Not Granted",
                        status = if (report.appLockGuardStatus.hasNotificationListenerAccess) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = "Captures and hides or blocks notifications for locked apps."
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Display Over Other Apps",
                        value = if (report.appLockGuardStatus.hasOverlayPermission) "Granted" else "Optional",
                        status = if (report.appLockGuardStatus.hasOverlayPermission) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = "Optional fallback layer ensuring instant Biometric + Vault PIN gate display."
                    )
                }

                // Hardware & OS Identity
                VaultCard {
                    VaultSectionHeader(
                        title = "Hardware & OS Platform",
                        subtitle = "Target reference: Samsung Galaxy A36 5G (SM-A366 / ARM64)"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DiagnosticRow(
                        label = "Samsung Device",
                        value = if (report.knoxStatus.isSamsungDevice) "Detected" else report.manufacturer,
                        status = if (report.knoxStatus.isSamsungDevice) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.UNAVAILABLE
                        },
                        detail = if (report.isTargetGalaxyA36Series) {
                            "Matched primary target device: Galaxy A36 5G (${report.model})."
                        } else {
                            "Running on ${report.manufacturer} ${report.model} (${report.abiArchitecture})."
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Android Version",
                        value = report.androidVersionLabel,
                        status = if (report.sdkInt >= 29) DiagnosticStatus.VERIFIED else DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED,
                        detail = "Security patch: ${report.securityPatch} • ABI: ${report.abiArchitecture}"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Hardware Keystore",
                        value = when {
                            report.keystoreStatus.strongBoxSupported -> "StrongBox"
                            report.keystoreStatus.hardwareBackedVerified -> "Hardware TEE"
                            report.keystoreStatus.keystoreAvailable -> "Software KS"
                            else -> "Unavailable"
                        },
                        status = when {
                            report.keystoreStatus.hardwareBackedVerified -> DiagnosticStatus.VERIFIED
                            report.keystoreStatus.keystoreAvailable -> DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                            else -> DiagnosticStatus.UNAVAILABLE
                        },
                        detail = report.keystoreStatus.keyAlgorithmSummary
                    )
                }

                // Samsung Knox & KPE Status
                VaultCard {
                    VaultSectionHeader(
                        title = "Samsung Knox & KPE Integration",
                        subtitle = "Legacy Knox Workspace deprecated; KPE enhances Managed Profiles"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DiagnosticRow(
                        label = "Knox Availability",
                        value = if (report.knoxStatus.knoxFrameworkDetected) "Detected" else "Not Detected",
                        status = if (report.knoxStatus.knoxFrameworkDetected) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.UNAVAILABLE
                        },
                        detail = report.knoxStatus.knoxVersionLabel
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Knox SDK (knoxsdk.jar)",
                        value = if (report.knoxStatus.knoxSdkJarLinked) "Linked" else "Not Bundled",
                        status = if (report.knoxStatus.knoxSdkJarLinked) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = if (report.knoxStatus.knoxSdkJarLinked) {
                            "com.samsung.android.knox.* runtime classes resolved."
                        } else {
                            "Drop official knoxsdk.jar from docs.samsungknox.com into app/libs/ to enable direct KPE calls."
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "KPE License Status",
                        value = if (report.knoxStatus.kpeLicenseActive) "Active" else "Not Active",
                        status = if (report.knoxStatus.kpeLicenseActive) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = report.knoxStatus.kpeLicenseStateDetail
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "SEAMS Security Domain",
                        value = if (report.seamsStatus.isAuthorizedForCustomDomain) "Authorized" else "Approval Req.",
                        status = DiagnosticStatus.UNAVAILABLE,
                        detail = report.seamsStatus.statusSummary
                    )
                }

                // Android Enterprise Container Status
                VaultCard {
                    VaultSectionHeader(
                        title = "Android Enterprise Container",
                        subtitle = "Official OS user-ID isolation (separate from Secure Folder)"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DiagnosticRow(
                        label = "Container Support",
                        value = if (report.enterpriseStatus.managedUsersSupported) "Supported" else "Unsupported",
                        status = if (report.enterpriseStatus.managedUsersSupported) {
                            DiagnosticStatus.VERIFIED
                        } else {
                            DiagnosticStatus.UNAVAILABLE
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Enterprise Enrollment",
                        value = when {
                            report.enterpriseStatus.isDeviceOwner -> "Device Owner"
                            report.enterpriseStatus.isProfileOwner -> "Profile Owner"
                            report.enterpriseStatus.hasActiveManagedProfile -> "Other DPC"
                            else -> "Not Enrolled"
                        },
                        status = when {
                            report.enterpriseStatus.isProfileOwner || report.enterpriseStatus.isDeviceOwner ->
                                DiagnosticStatus.VERIFIED
                            report.enterpriseStatus.managedUsersSupported ->
                                DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                            else -> DiagnosticStatus.UNAVAILABLE
                        },
                        detail = report.enterpriseStatus.provisioningGuidance
                    )
                }

                if (report.knoxStatus.authorizationRequirements.isNotEmpty()) {
                    VaultCard {
                        VaultSectionHeader(
                            title = "Required Authorizations",
                            subtitle = "Steps needed to unlock full KPE + Managed Profile isolation"
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            report.knoxStatus.authorizationRequirements.forEachIndexed { idx, req ->
                                Text(
                                    text = "${idx + 1}. $req",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (showContinueAction && onContinueToSetup != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onContinueToSetup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("compat_continue_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = "Continue to Security Setup",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
