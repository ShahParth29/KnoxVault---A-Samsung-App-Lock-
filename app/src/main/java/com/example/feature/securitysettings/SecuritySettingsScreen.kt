package com.example.feature.securitysettings

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.common.AutoLockTimeout
import com.example.core.security.PinSecurityManager
import com.example.core.ui.AppLockGuardReadinessCard
import com.example.core.ui.VaultSectionLabel
import com.example.feature.KnoxVaultUiState
import com.example.ui.theme.JetBrainsMonoFamily

/**
 * Settings screen modeled directly after Samsung One UI Settings:
 * clean grouped sections on pure OLED black with subtle inset dividers.
 */
@Composable
fun SecuritySettingsScreen(
    uiState: KnoxVaultUiState,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleHideNotifications: (Boolean) -> Unit,
    onToggleBlockNotifications: (Boolean) -> Unit = {},
    onUpdatePin: (String) -> Unit,
    onUpdateAutoLock: (AutoLockTimeout) -> Unit,
    onLockContainerNow: () -> Unit,
    onActivateKpeLicense: (String) -> Unit,
    onOpenDeviceCompatibility: () -> Unit,
    onOpenNotificationDiagnostics: () -> Unit = {},
    onOpenAbout: () -> Unit,
    onGrantAccessibilityAccess: () -> Unit,
    onGrantOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onGrantNotificationListenerAccess: () -> Unit,
    onOpenAppInfoSettings: () -> Unit = {},
    onOpenWorkProfileSettings: () -> Unit,
    onRemoveDeviceOwner: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showAutoLockDialog by remember { mutableStateOf(false) }
    var showKpeLicenseDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showKeysGuideDialog by remember { mutableStateOf(false) }
    var showDeviceOwnerGuideDialog by remember { mutableStateOf(false) }
    var showRemoveDeviceOwnerDialog by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current

    val compat = uiState.compatibility

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Section 1: Unlock & Lock behavior
            VaultSectionLabel(text = "Lock & unlock")
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleBiometric(!uiState.securityConfig.biometricEnabled) }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Fingerprint unlock",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (uiState.securityConfig.biometricEnabled) "Enabled" else "Use biometrics to unlock apps",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = uiState.securityConfig.biometricEnabled,
                            onCheckedChange = onToggleBiometric,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                uncheckedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.testTag("settings_biometric_switch")
                        )
                    }

                    SettingsInsetDivider()

                    val hideNotifications = uiState.securityConfig.hideLockedNotifications
                    val blockCompletely = uiState.securityConfig.blockLockedNotifications
                    val listenerReady = compat?.appLockGuardStatus?.hasNotificationListenerAccess == true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleHideNotifications(!hideNotifications) }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Hide locked notifications",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when {
                                        hideNotifications && listenerReady && blockCompletely -> "Blocked completely until unlocked"
                                        hideNotifications && listenerReady -> "Content hidden for locked apps"
                                        hideNotifications -> "Tap Notification access below to activate"
                                        else -> "Hide or block alerts for locked apps"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = hideNotifications,
                            onCheckedChange = onToggleHideNotifications,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = Color.Transparent,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                uncheckedBorderColor = Color.Transparent
                            ),
                            modifier = Modifier.testTag("settings_hide_notifications_switch")
                        )
                    }

                    if (hideNotifications) {
                        SettingsInsetDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleBlockNotifications(!blockCompletely) }
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Block,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text = "Block notifications completely",
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (blockCompletely) {
                                            "Dismisses locked alerts silently with zero banner"
                                        } else {
                                            "Off: shows \"New notification\" without message text"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = blockCompletely,
                                onCheckedChange = onToggleBlockNotifications,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = Color.Transparent,
                                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    uncheckedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier.testTag("settings_block_notifications_switch")
                            )
                        }
                    }

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.Pin,
                        title = "Change PIN",
                        subtitle = "6–16 digit Keystore-encrypted PIN",
                        onClick = { showChangePinDialog = true },
                        modifier = Modifier.testTag("settings_change_pin_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.Timer,
                        title = "Vault auto-lock",
                        subtitle = uiState.securityConfig.autoLockTimeout.label,
                        onClick = { showAutoLockDialog = true },
                        modifier = Modifier.testTag("settings_autolock_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.Lock,
                        title = "Lock all apps now",
                        subtitle = "Revoke active unlock sessions and lock KnoxVault",
                        onClick = onLockContainerNow,
                        modifier = Modifier.testTag("settings_lock_container_button")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Section 2: Accessibility Service & Permissions (zero background notification)
            VaultSectionLabel(text = "App Lock Accessibility service (${uiState.monitorState.label})")
            AppLockGuardReadinessCard(
                guardStatus = compat?.appLockGuardStatus,
                onGrantAccessibilityAccess = onGrantAccessibilityAccess,
                onGrantOverlayPermission = onGrantOverlayPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onGrantNotificationListenerAccess = onGrantNotificationListenerAccess,
                onOpenAppInfoSettings = onOpenAppInfoSettings
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Section 3: Optional Knox & Device Owner Hard-Lock
            VaultSectionLabel(text = "Advanced Knox & device management")
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Key,
                        title = "Samsung KPE license key",
                        subtitle = if (compat?.knoxStatus?.kpeLicenseActive == true) {
                            "Active"
                        } else {
                            "Optional enterprise hard-lock key"
                        },
                        onClick = { showKpeLicenseDialog = true },
                        modifier = Modifier.testTag("settings_kpe_license_row")
                    )

                    if (compat?.enterpriseStatus?.isDeviceOwner != true) {
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.AdminPanelSettings,
                            title = "Device Owner setup (ADB)",
                            subtitle = "Optional OS-level package suspension",
                            onClick = { showDeviceOwnerGuideDialog = true },
                            modifier = Modifier.testTag("settings_device_owner_guide_button")
                        )
                    }

                    if (compat?.enterpriseStatus?.hasActiveManagedProfile == true) {
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.WorkOutline,
                            title = "Remove old Work profile icon",
                            subtitle = "Open Android account settings to delete duplicate profile",
                            onClick = onOpenWorkProfileSettings,
                            modifier = Modifier.testTag("settings_work_profile_cleanup_row")
                        )
                    }

                    SettingsInsetDivider()
                    SettingsActionRow(
                        icon = Icons.Rounded.LockOpen,
                        title = "Unlock all & remove Device Owner",
                        subtitle = "Safely release OS restrictions before uninstalling",
                        titleColor = MaterialTheme.colorScheme.error,
                        iconTint = MaterialTheme.colorScheme.error,
                        onClick = { showRemoveDeviceOwnerDialog = true },
                        modifier = Modifier.testTag("settings_remove_device_owner_button")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Section 4: About & Diagnostics
            VaultSectionLabel(text = "Device & about")
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Shield,
                        title = "About KnoxVault",
                        subtitle = "Developer info, GitHub, support & v${BuildConfig.VERSION_NAME}",
                        onClick = onOpenAbout,
                        modifier = Modifier.testTag("settings_about_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.BugReport,
                        title = "Notification & Logcat diagnostics",
                        subtitle = "Inspect captured alerts (${uiState.diagnosticEntries.size}) • Tag: KnoxVaultNotifDiag",
                        onClick = onOpenNotificationDiagnostics,
                        modifier = Modifier.testTag("settings_notif_diagnostics_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.PhonelinkSetup,
                        title = "Device diagnostics",
                        subtitle = compat?.let { "${it.manufacturer} ${it.model} • ${it.androidVersionLabel}" }
                            ?: "Inspect Knox, Keystore, and permissions",
                        onClick = onOpenDeviceCompatibility,
                        modifier = Modifier.testTag("settings_compatibility_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.Info,
                        title = "Setup & keys guide",
                        subtitle = "PIN, permissions, and optional Samsung KPE details",
                        onClick = { showKeysGuideDialog = true },
                        modifier = Modifier.testTag("settings_keys_guide_row")
                    )

                    SettingsInsetDivider()

                    SettingsActionRow(
                        icon = Icons.Rounded.Policy,
                        title = "Privacy & security",
                        subtitle = "100% on-device Room storage • FLAG_SECURE",
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier.testTag("settings_privacy_row")
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onDismiss = { showChangePinDialog = false },
            onSave = { newPin ->
                onUpdatePin(newPin)
                showChangePinDialog = false
            }
        )
    }

    if (showAutoLockDialog) {
        AlertDialog(
            onDismissRequest = { showAutoLockDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Vault auto-lock") },
            text = {
                Column {
                    AutoLockTimeout.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateAutoLock(option)
                                    showAutoLockDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = uiState.securityConfig.autoLockTimeout == option,
                                onClick = {
                                    onUpdateAutoLock(option)
                                    showAutoLockDialog = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(option.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoLockDialog = false }) {
                    Text("Close", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }

    if (showKpeLicenseDialog) {
        KpeLicenseDialog(
            hasStoredKey = uiState.securityConfig.hasEncryptedKpeLicenseStored,
            onDismiss = { showKpeLicenseDialog = false },
            onActivate = { key ->
                onActivateKpeLicense(key)
                showKpeLicenseDialog = false
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Privacy & security") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• All locked app preferences stay locally on your device in Room with backup disabled.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• Your PIN is derived with PBKDF2-HMAC-SHA256 and encrypted using Android Keystore AES-256-GCM.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• FLAG_SECURE blocks screenshots and recent-apps previews.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Close", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }

    if (showKeysGuideDialog) {
        AlertDialog(
            onDismissRequest = { showKeysGuideDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Setup guide") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "1. Standard App Lock (no background notification): Enable KnoxVault's Accessibility service under Android Accessibility settings, then toggle any app in the Apps tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "2. Notification privacy: Enable Hide locked notifications and allow Notification access so locked app alerts stay visible without showing message contents.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "3. Optional Knox KPE: For Device Owner OS-level suspension, run the ADB command once and enter a free key from docs.samsungknox.com.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showKeysGuideDialog = false }) {
                    Text("Done", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }

    if (showDeviceOwnerGuideDialog) {
        val adbCmd = uiState.deviceOwnerSetupCommand
        AlertDialog(
            onDismissRequest = { showDeviceOwnerGuideDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Device Owner setup (optional)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "App Lock already works without Device Owner. If you want Android OS package suspension layered on top, run this command once via ADB:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = adbCmd,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(adbCmd))
                        showDeviceOwnerGuideDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeviceOwnerGuideDialog = false }) {
                    Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showRemoveDeviceOwnerDialog) {
        RemoveDeviceOwnerPinDialog(
            isDeviceOwnerActive = compat?.enterpriseStatus?.isDeviceOwner == true ||
                compat?.enterpriseStatus?.isProfileOwner == true,
            onDismiss = { showRemoveDeviceOwnerDialog = false },
            onConfirmWithPin = { enteredPin ->
                onRemoveDeviceOwner(enteredPin)
                showRemoveDeviceOwnerDialog = false
            }
        )
    }
}

@Composable
private fun SettingsInsetDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline,
        thickness = 0.5.dp,
        modifier = Modifier.padding(start = 54.dp, end = 18.dp)
    )
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    iconTint: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = titleColor
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ChangePinDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var newPin by rememberSaveable { mutableStateOf("") }
    var confirmPin by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Change PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        if (it.length <= 16 && it.all(Char::isDigit)) {
                            newPin = it
                            error = null
                        }
                    },
                    label = { Text("New PIN (6–16 digits)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        if (it.length <= 16 && it.all(Char::isDigit)) {
                            confirmPin = it
                            error = null
                        }
                    },
                    label = { Text("Confirm PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = PinSecurityManager.validatePinStrength(newPin)
                    when {
                        !v.isValid -> error = v.errorMessage
                        newPin != confirmPin -> error = "PINs do not match."
                        else -> onSave(newPin)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun KpeLicenseDialog(
    hasStoredKey: Boolean,
    onDismiss: () -> Unit,
    onActivate: (String) -> Unit
) {
    var keyInput by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Samsung KPE license") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste your KPE license key from docs.samsungknox.com. Stored encrypted in Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (hasStoredKey) {
                    Text(
                        text = "An encrypted key is already saved.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text("License key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onActivate(keyInput) },
                enabled = keyInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Activate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun RemoveDeviceOwnerPinDialog(
    isDeviceOwnerActive: Boolean,
    onDismiss: () -> Unit,
    onConfirmWithPin: (String) -> Unit
) {
    var pinInput by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Unlock all & remove Device Owner") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isDeviceOwnerActive) {
                        "Enter your PIN to unlock every protected app and release Device Owner so KnoxVault can be uninstalled normally."
                    } else {
                        "Device Owner is not active. Enter your PIN to unlock all apps and clear the lock list."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        if (it.length <= 16 && it.all(Char::isDigit)) {
                            pinInput = it
                        }
                    },
                    label = { Text("Vault PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.testTag("remove_do_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmWithPin(pinInput) },
                enabled = pinInput.length >= 6,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("remove_do_confirm_button")
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
