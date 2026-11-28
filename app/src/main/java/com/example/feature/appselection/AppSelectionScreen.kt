package com.example.feature.appselection

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.AppFilterCategory
import com.example.core.common.AppProtectionStatus
import com.example.core.common.InstalledAppInfo
import com.example.core.ui.AppLockGuardReadinessCard
import com.example.core.ui.EmptyVaultState
import com.example.core.ui.InstalledAppIcon
import com.example.core.ui.VaultSectionLabel
import com.example.feature.KnoxVaultUiState
import com.example.integration.applock.AppLockMonitorState
import com.example.ui.theme.StatusActiveEmerald
import com.example.ui.theme.StatusInfoBlue
import com.example.ui.theme.StatusWarningAmber

/**
 * Primary Apps screen: clean native list of all installed applications with direct
 * Switch toggles persisted in Room (ProtectedAppDao) and synced live with AppLockAccessibilityService.
 */
@Composable
fun AppSelectionScreen(
    uiState: KnoxVaultUiState,
    onSearchChange: (String) -> Unit,
    onFilterChange: (AppFilterCategory) -> Unit,
    onToggleAppProtection: (InstalledAppInfo, Boolean) -> Unit,
    onGrantAccessibilityAccess: () -> Unit,
    onGrantOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onGrantNotificationListenerAccess: () -> Unit = {},
    onOpenAppInfoSettings: () -> Unit = {},
    onOpenWorkProfileSettings: () -> Unit,
    onLockVaultNow: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val filteredApps = androidx.compose.runtime.remember(
        uiState.installedApps,
        uiState.searchQuery,
        uiState.selectedFilter
    ) {
        uiState.filteredInstalledApps
    }
    val guardStatus = uiState.compatibility?.appLockGuardStatus
    val needsNotificationAccess = uiState.securityConfig.hideLockedNotifications &&
        guardStatus != null &&
        (!guardStatus.hasNotificationListenerAccess || !guardStatus.hasNotificationPermission)
    val needsGuardPermissions = guardStatus != null && (!guardStatus.isGuardReady || needsNotificationAccess)
    val hasExtraWorkProfile = uiState.compatibility?.enterpriseStatus?.hasActiveManagedProfile == true
    val lockedCount = uiState.protectedApps.size

    val statusDotColor = when {
        needsGuardPermissions -> StatusWarningAmber
        lockedCount > 0 && (uiState.monitorState is AppLockMonitorState.MonitoringActive ||
            uiState.monitorState is AppLockMonitorState.GateActive ||
            guardStatus?.isGuardReady == true) -> StatusActiveEmerald
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusLine = when {
        guardStatus != null && !guardStatus.isGuardReady && lockedCount > 0 ->
            "$lockedCount locked • Enable Accessibility below"
        guardStatus != null && !guardStatus.isGuardReady ->
            "Enable Accessibility service to activate App Lock"
        needsNotificationAccess ->
            "Allow Notification access to hide notifications"
        lockedCount == 0 ->
            "Toggle any app below to lock it"
        else ->
            "$lockedCount app${if (lockedCount == 1) "" else "s"} locked • Active"
    }

    val primaryFilters = listOf(
        AppFilterCategory.ALL,
        AppFilterCategory.LOCKED,
        AppFilterCategory.UNLOCKED,
        AppFilterCategory.SOCIAL_MESSAGING
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag("apps_list_lazy_column"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // Clean native One UI top header
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "App Lock",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Spacer(modifier = Modifier.width(7.dp))
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !uiState.isRefreshing,
                            modifier = Modifier.testTag("apps_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh apps",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = onLockVaultNow,
                            modifier = Modifier.testTag("apps_lock_vault_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Lock all apps and vault",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Inline required permissions card (disappears automatically once granted)
            if (needsGuardPermissions) {
                item(key = "permissions_card") {
                    VaultSectionLabel(text = "Permissions needed")
                    AppLockGuardReadinessCard(
                        guardStatus = guardStatus,
                        onGrantAccessibilityAccess = onGrantAccessibilityAccess,
                        onGrantOverlayPermission = onGrantOverlayPermission,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        onGrantNotificationListenerAccess = onGrantNotificationListenerAccess,
                        onOpenAppInfoSettings = onOpenAppInfoSettings
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // Helpful cleanup shortcut ONLY if an old Android Work Profile still exists on the phone
            if (hasExtraWorkProfile) {
                item(key = "work_profile_cleanup") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WorkOutline,
                                contentDescription = null,
                                tint = StatusWarningAmber,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Work profile icon detected",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Delete your old Work profile in Android Settings to remove the duplicate briefcase icon.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = onOpenWorkProfileSettings) {
                                Text("Settings", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }

            // Pill search field
            item(key = "search_bar") {
                NativeSearchBar(
                    query = uiState.searchQuery,
                    onQueryChange = onSearchChange
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Clean filter chips
            item(key = "filter_chips") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(primaryFilters) { category ->
                        val selected = uiState.selectedFilter == category
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterChange(category) },
                            label = {
                                val countSuffix = when (category) {
                                    AppFilterCategory.LOCKED -> if (lockedCount > 0) " ($lockedCount)" else ""
                                    else -> ""
                                }
                                Text("${category.label}$countSuffix")
                            },
                            shape = RoundedCornerShape(100.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("app_filter_${category.name.lowercase()}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            // Section header
            item(key = "apps_section_label") {
                VaultSectionLabel(
                    text = "Installed apps (${filteredApps.size})"
                )
            }

            if (filteredApps.isEmpty()) {
                item(key = "empty_apps") {
                    EmptyVaultState(
                        icon = Icons.Rounded.Apps,
                        title = "No apps found",
                        description = if (uiState.searchQuery.isNotBlank()) {
                            "No installed apps match \"${uiState.searchQuery}\"."
                        } else {
                            "No applications in this filter."
                        }
                    )
                }
            } else {
                // Grouped One UI list items with seamless rounded top/bottom corners & inset dividers
                itemsIndexed(
                    items = filteredApps,
                    key = { _, app -> app.packageName }
                ) { index, app ->
                    val isFirst = index == 0
                    val isLast = index == filteredApps.lastIndex
                    val itemShape = when {
                        isFirst && isLast -> RoundedCornerShape(24.dp)
                        isFirst -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                        isLast -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                        else -> RoundedCornerShape(0.dp)
                    }

                    AppToggleListRow(
                        app = app,
                        shape = itemShape,
                        showDivider = !isLast,
                        onToggle = { enabled -> onToggleAppProtection(app, enabled) },
                        modifier = Modifier.animateItem(
                            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            fadeOutSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            placementSpec = spring(stiffness = Spring.StiffnessMediumLow)
                        )
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun NativeSearchBar(
    query: String,
    onQueryChange: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = "Search apps",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_selection_search_input")
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppToggleListRow(
    app: InstalledAppInfo,
    shape: RoundedCornerShape,
    showDivider: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isUnsupported = app.protectionStatus == AppProtectionStatus.UNSUPPORTED_APPLICATION
    val isChecked = app.isTrackedInVault

    val subtitleColor = when (app.protectionStatus) {
        AppProtectionStatus.KNOX_LOCKED,
        AppProtectionStatus.OS_SUSPENDED_LOCKED,
        AppProtectionStatus.APPLOCK_GUARD_LOCKED -> MaterialTheme.colorScheme.tertiary
        AppProtectionStatus.TEMP_UNLOCKED -> MaterialTheme.colorScheme.secondary
        AppProtectionStatus.PENDING_GUARD_PERMISSIONS -> StatusWarningAmber
        AppProtectionStatus.UNSUPPORTED_APPLICATION -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val subtitleText = when (app.protectionStatus) {
        AppProtectionStatus.UNLOCKED_PERSONAL -> "Not locked"
        else -> app.protectionStatus.label
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !isUnsupported) {
                    onToggle(!isChecked)
                }
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("app_row_${app.packageName}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InstalledAppIcon(
                packageName = app.packageName,
                contentDescription = "${app.appName} icon",
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = if (isUnsupported) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = isChecked,
                onCheckedChange = { checked -> onToggle(checked) },
                enabled = !isUnsupported,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    uncheckedBorderColor = Color.Transparent,
                    disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.testTag("app_toggle_${app.packageName}")
            )
        }
        if (showDivider) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline,
                thickness = 0.5.dp,
                modifier = Modifier.padding(start = 72.dp, end = 16.dp)
            )
        }
    }
}
