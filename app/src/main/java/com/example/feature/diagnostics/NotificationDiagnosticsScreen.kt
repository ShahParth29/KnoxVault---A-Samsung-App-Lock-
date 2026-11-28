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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.common.DiagnosticStatus
import com.example.core.ui.DiagnosticRow
import com.example.core.ui.EmptyVaultState
import com.example.core.ui.VaultCard
import com.example.core.ui.VaultSectionHeader
import com.example.core.ui.VaultSectionLabel
import com.example.core.ui.obsidianAmbientBackground
import com.example.feature.KnoxVaultUiState
import com.example.integration.applock.NotificationDiagnosticEntry
import com.example.integration.applock.NotificationDiagnosticsLogger
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusWarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Live runtime inspector for NotificationListenerService and AccessibilityService.
 * Logs every intercepted StatusBarNotification structure to Logcat under tag [NotificationDiagnosticsLogger.TAG]
 * and streams captured events in-app for instant verification.
 */
@Composable
fun NotificationDiagnosticsScreen(
    uiState: KnoxVaultUiState,
    onBack: () -> Unit,
    onScanActiveNotifications: () -> Unit,
    onToggleLogcat: (Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onBuildReportText: () -> String,
    onGrantNotificationListenerAccess: () -> Unit,
    onGrantAccessibilityAccess: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    val guard = uiState.compatibility?.appLockGuardStatus
    val hasListenerAccess = guard?.hasNotificationListenerAccess == true
    val hasAccessibility = guard?.hasAccessibilityAccess == true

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
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("notif_diag_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Column {
                        Text(
                            text = "Notification Diagnostics",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Logcat tag: ${NotificationDiagnosticsLogger.TAG}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onClearLogs,
                    modifier = Modifier.testTag("notif_diag_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Clear diagnostic feed",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("notif_diag_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

            item(key = "runtime_health") {
                VaultCard {
                    VaultSectionHeader(
                        title = "Live Listener & Accessibility Health",
                        subtitle = "Both services run OS-bound with zero foreground service notification"
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DiagnosticRow(
                        label = "Accessibility Service",
                        value = when {
                            uiState.isAccessibilityConnected -> "Bound & Active"
                            hasAccessibility -> "Enabled (Binding)"
                            else -> "Disabled"
                        },
                        status = when {
                            uiState.isAccessibilityConnected || hasAccessibility -> DiagnosticStatus.VERIFIED
                            else -> DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                        },
                        detail = if (hasAccessibility) {
                            "Survives closing KnoxVault from Recents."
                        } else {
                            "Enable KnoxVault under Android Accessibility settings."
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Notification Access (OS)",
                        value = if (hasListenerAccess) "Granted" else "Not Granted",
                        status = if (hasListenerAccess) DiagnosticStatus.VERIFIED else DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    DiagnosticRow(
                        label = "Notification Listener Binding",
                        value = if (uiState.isListenerConnected) "Connected" else "Disconnected",
                        status = if (uiState.isListenerConnected) DiagnosticStatus.VERIFIED else DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED,
                        detail = "Locked apps tracked: ${uiState.protectedApps.size} • Hide=${uiState.securityConfig.hideLockedNotifications} • Block=${uiState.securityConfig.blockLockedNotifications}"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Log all notifications to Logcat",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "adb logcat -s ${NotificationDiagnosticsLogger.TAG}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.diagnosticLogcatEnabled,
                            onCheckedChange = onToggleLogcat,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                uncheckedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.testTag("notif_diag_logcat_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onScanActiveNotifications,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("notif_diag_scan_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Scan Active")
                        }

                        OutlinedButton(
                            onClick = {
                                val reportText = onBuildReportText()
                                clipboardManager.setText(AnnotatedString(reportText))
                                onShowMessage("Diagnostic report copied to clipboard")
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("notif_diag_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy Report")
                        }
                    }

                    if (!hasAccessibility || !hasListenerAccess) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!hasAccessibility) {
                                OutlinedButton(
                                    onClick = onGrantAccessibilityAccess,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Accessibility")
                                }
                            }
                            if (!hasListenerAccess) {
                                OutlinedButton(
                                    onClick = onGrantNotificationListenerAccess,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Notif Access")
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenAppInfoSettings,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("App info")
                            }
                        }
                    }
                }
            }

            item(key = "feed_label") {
                VaultSectionLabel(
                    text = "Intercepted StatusBarNotification Feed (${uiState.diagnosticEntries.size})"
                )
            }

            if (uiState.diagnosticEntries.isEmpty()) {
                item(key = "empty_diag") {
                    EmptyVaultState(
                        icon = Icons.Rounded.BugReport,
                        title = "No intercepted events recorded yet",
                        description = "Tap Scan Active above or trigger an Instagram notification to inspect its StatusBarNotification structure both here and in Logcat (${NotificationDiagnosticsLogger.TAG})."
                    )
                }
            } else {
                items(
                    items = uiState.diagnosticEntries,
                    key = { it.id }
                ) { entry ->
                    DiagnosticLogCard(entry = entry)
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
        }
    }
}

@Composable
private fun DiagnosticLogCard(entry: NotificationDiagnosticEntry) {
    val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    val timeText = formatter.format(Date(entry.timestampMillis))
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${entry.eventType} • ${entry.packageName}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (entry.isProblem) StatusWarningAmber else MaterialTheme.colorScheme.primary
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = entry.actionTaken,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = if (entry.isProblem) StatusWarningAmber else MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = entry.detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
