package com.example.feature.protectedapps

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.ProtectedAppItem
import com.example.core.ui.EmptyVaultState
import com.example.core.ui.InstalledAppIcon
import com.example.core.ui.VaultSectionLabel
import com.example.feature.KnoxVaultUiState
import com.example.ui.theme.StatusWarningAmber

/**
 * Locked Apps tab: focused native list of currently protected apps persisted in Room,
 * with direct Open, Re-lock, Unlock (remove), and Lock All controls.
 */
@Composable
fun ProtectedAppsScreen(
    uiState: KnoxVaultUiState,
    onAddApps: () -> Unit,
    onUnlockAndLaunch: (String) -> Unit,
    onRelockApp: (String) -> Unit,
    onRemoveProtectedApp: (String) -> Unit,
    onLockAllNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lockedApps = uiState.protectedApps

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        ) {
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
                            text = "Locked Apps",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (lockedApps.isEmpty()) {
                                "No apps locked"
                            } else {
                                "Re-locks automatically on exit or screen off"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (lockedApps.isNotEmpty()) {
                        TextButton(
                            onClick = onLockAllNow,
                            modifier = Modifier.testTag("protected_lock_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lock all", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (lockedApps.isEmpty()) {
                item(key = "empty") {
                    EmptyVaultState(
                        icon = Icons.Rounded.Shield,
                        title = "No locked apps yet",
                        description = "Turn on the switch next to any app in the Apps tab to require your fingerprint or PIN.",
                        action = {
                            Button(
                                onClick = onAddApps,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .height(46.dp)
                                    .testTag("protected_apps_empty_add_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Choose apps")
                            }
                        }
                    )
                }
            } else {
                item(key = "section_label") {
                    VaultSectionLabel(text = "Protected (${lockedApps.size})")
                }
                itemsIndexed(
                    items = lockedApps,
                    key = { _, item -> item.packageName }
                ) { index, item ->
                    val isFirst = index == 0
                    val isLast = index == lockedApps.lastIndex
                    val shape = when {
                        isFirst && isLast -> RoundedCornerShape(24.dp)
                        isFirst -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                        isLast -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
                        else -> RoundedCornerShape(0.dp)
                    }
                    ProtectedAppListRow(
                        item = item,
                        shape = shape,
                        showDivider = !isLast,
                        onUnlockAndOpen = { onUnlockAndLaunch(item.packageName) },
                        onRelock = { onRelockApp(item.packageName) },
                        onRemove = { onRemoveProtectedApp(item.packageName) },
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
private fun ProtectedAppListRow(
    item: ProtectedAppItem,
    shape: RoundedCornerShape,
    showDivider: Boolean,
    onUnlockAndOpen: () -> Unit,
    onRelock: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColor = when {
        item.isTemporarilyUnlocked -> MaterialTheme.colorScheme.secondary
        item.isOsEnforcedLockActive -> MaterialTheme.colorScheme.tertiary
        else -> StatusWarningAmber
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            .testTag("protected_card_${item.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InstalledAppIcon(
                packageName = item.packageName,
                contentDescription = "${item.appName} icon",
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = item.protectionStatus.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.isTemporarilyUnlocked) {
                TextButton(
                    onClick = onRelock,
                    modifier = Modifier.testTag("relock_protected_${item.packageName}")
                ) {
                    Text("Lock", color = MaterialTheme.colorScheme.primary)
                }
            } else {
                TextButton(
                    onClick = onUnlockAndOpen,
                    modifier = Modifier.testTag("launch_protected_${item.packageName}")
                ) {
                    Text("Open", color = MaterialTheme.colorScheme.primary)
                }
            }
            TextButton(
                onClick = onRemove,
                modifier = Modifier.testTag("remove_protected_${item.packageName}")
            ) {
                Text("Unlock", color = MaterialTheme.colorScheme.error)
            }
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
