package com.example.core.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.AppLockGuardStatus
import com.example.core.common.AppProtectionStatus
import com.example.core.common.DiagnosticStatus
import com.example.core.common.VaultOperationResult
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusWarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Clean native One UI background using MaterialTheme colorScheme (supports Dark OLED & Light mode).
 */
@Composable
fun Modifier.obsidianAmbientBackground(): Modifier =
    this.background(MaterialTheme.colorScheme.background)

/**
 * Crisp geometric vector production brand logo for KnoxVault.
 */
@Composable
fun KnoxVaultLogo(
    size: Dp = 72.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.ic_knoxvault_logo),
        contentDescription = "KnoxVault logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.26f))
    )
}

/**
 * Authentic Samsung One UI grouped surface block:
 * elevated surface on theme background, rounded 24.dp corners, zero harsh borders.
 */
@Composable
fun VaultCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun VaultSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 14.dp, bottom = 8.dp, top = 4.dp)
    )
}

@Composable
fun VaultSectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    status: DiagnosticStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg, icon) = when (status) {
        DiagnosticStatus.VERIFIED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.tertiary,
            Icons.Rounded.CheckCircle
        )
        DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED -> Triple(
            StatusWarningAmber.copy(alpha = 0.16f),
            StatusWarningAmber,
            Icons.Rounded.Warning
        )
        DiagnosticStatus.UNAVAILABLE -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            Icons.Rounded.Error
        )
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AppProtectionStatusPill(
    status: AppProtectionStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (status) {
        AppProtectionStatus.KNOX_LOCKED,
        AppProtectionStatus.OS_SUSPENDED_LOCKED,
        AppProtectionStatus.APPLOCK_GUARD_LOCKED ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.tertiary
        AppProtectionStatus.TEMP_UNLOCKED,
        AppProtectionStatus.INSTALLED_IN_PROTECTED_ENV ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.secondary
        AppProtectionStatus.PENDING_GUARD_PERMISSIONS ->
            StatusWarningAmber.copy(alpha = 0.16f) to StatusWarningAmber
        AppProtectionStatus.UNLOCKED_PERSONAL ->
            MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        AppProtectionStatus.UNSUPPORTED_APPLICATION ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DiagnosticRow(
    label: String,
    value: String,
    status: DiagnosticStatus,
    detail: String? = null,
    modifier: Modifier = Modifier
) {
    val dotColor = when (status) {
        DiagnosticStatus.VERIFIED -> MaterialTheme.colorScheme.tertiary
        DiagnosticStatus.PARTIAL_OR_ACTION_REQUIRED -> StatusWarningAmber
        DiagnosticStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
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
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!detail.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 17.dp)
            )
        }
    }
}

private object AppIconBitmapCache {
    val cache = LruCache<String, ImageBitmap>(80)
}

@Composable
fun InstalledAppIcon(
    packageName: String,
    contentDescription: String,
    size: Dp = 42.dp
) {
    val context = LocalContext.current
    val bitmap: ImageBitmap? by produceState<ImageBitmap?>(
        initialValue = AppIconBitmapCache.cache.get(packageName),
        key1 = packageName
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                try {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    drawableToImageBitmap(drawable).also {
                        AppIconBitmapCache.cache.put(packageName, it)
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    Crossfade(
        targetState = bitmap,
        animationSpec = tween(durationMillis = 140),
        label = "installed_app_icon"
    ) { loadedBitmap ->
        if (loadedBitmap != null) {
            Image(
                bitmap = loadedBitmap,
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(12.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Apps,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(size * 0.52f)
                )
            }
        }
    }
}

private fun drawableToImageBitmap(drawable: Drawable): ImageBitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        val bmp = drawable.bitmap
        return if (bmp.width <= 96 && bmp.height <= 96) {
            bmp.asImageBitmap()
        } else {
            Bitmap.createScaledBitmap(bmp, 96, 96, true).asImageBitmap()
        }
    }
    val width = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(96) ?: 96
    val height = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(96) ?: 96
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap.asImageBitmap()
}

@Composable
fun EmptyVaultState(
    icon: ImageVector = Icons.Rounded.Shield,
    title: String,
    description: String,
    action: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    VaultCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (action != null) {
                Spacer(modifier = Modifier.height(16.dp))
                action()
            }
        }
    }
}

@Composable
fun VaultOperationResultDialog(
    result: VaultOperationResult,
    onDismiss: () -> Unit,
    deviceOwnerCommand: String? = null,
    onRecheckAuthorization: (() -> Unit)? = null
) {
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val (title, body, tint, icon) = when (result) {
        is VaultOperationResult.Success ->
            Quadruple("Done", result.message, MaterialTheme.colorScheme.tertiary, Icons.Rounded.CheckCircle)
        is VaultOperationResult.ActionRequired ->
            Quadruple(result.title, result.guidance, StatusWarningAmber, Icons.Rounded.Info)
        is VaultOperationResult.Failure ->
            Quadruple(result.title, "${result.reason}\n\n${result.recovery}", MaterialTheme.colorScheme.error, Icons.Rounded.Error)
    }

    val isDeviceOwnerPrompt = result is VaultOperationResult.ActionRequired &&
        !deviceOwnerCommand.isNullOrBlank() &&
        (result.title.contains("Device Owner", ignoreCase = true) ||
            result.guidance.contains("Device Owner", ignoreCase = true))

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(26.dp)
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            if (isDeviceOwnerPrompt && !deviceOwnerCommand.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(deviceOwnerCommand))
                        onRecheckAuthorization?.invoke()
                        onDismiss()
                    }
                ) {
                    Text("Copy command", color = MaterialTheme.colorScheme.primary)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("OK", color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        dismissButton = if (isDeviceOwnerPrompt) {
            {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else null
    )
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/**
 * Clean native One UI grouped permissions card.
 * Tapping any row opens the corresponding Android Settings page directly.
 */
@Composable
fun AppLockGuardReadinessCard(
    guardStatus: AppLockGuardStatus?,
    onGrantAccessibilityAccess: () -> Unit,
    onGrantOverlayPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onGrantNotificationListenerAccess: (() -> Unit)? = null,
    onOpenAppInfoSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val hasAccessibility = guardStatus?.hasAccessibilityAccess == true
    val hasOverlay = guardStatus?.hasOverlayPermission == true
    val hasNotifications = guardStatus?.hasNotificationPermission == true
    val hasListener = guardStatus?.hasNotificationListenerAccess == true

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PermissionRow(
                title = "Accessibility service",
                subtitle = if (hasAccessibility) {
                    "Active even when KnoxVault is closed from Recents"
                } else {
                    "Required for instant lock without a background notification"
                },
                granted = hasAccessibility,
                testTag = "guard_accessibility_button",
                onClick = onGrantAccessibilityAccess
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline,
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 18.dp)
            )
            PermissionRow(
                title = "Appear on top",
                subtitle = "Optional reliability layer for instant lock screen overlay",
                granted = hasOverlay,
                testTag = "guard_overlay_permission_button",
                onClick = onGrantOverlayPermission
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outline,
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 18.dp)
            )
            PermissionRow(
                title = "Notifications",
                subtitle = "Show hidden alert placeholders for locked apps",
                granted = hasNotifications,
                testTag = "guard_notification_permission_button",
                onClick = onRequestNotificationPermission
            )
            if (onGrantNotificationListenerAccess != null) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                PermissionRow(
                    title = "Notification access",
                    subtitle = if (hasListener) {
                        "Hide or block locked app notifications"
                    } else {
                        "Required to intercept & hide Instagram/WhatsApp notifications"
                    },
                    granted = hasListener,
                    testTag = "guard_notification_listener_button",
                    onClick = onGrantNotificationListenerAccess
                )
            }
            if ((!hasAccessibility || (onGrantNotificationListenerAccess != null && !hasListener)) && onOpenAppInfoSettings != null) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    thickness = 0.5.dp,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAppInfoSettings)
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                        .testTag("guard_app_info_restricted_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Grayed out or Restricted setting?",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = StatusWarningAmber
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Open App info → tap ⋮ (top right) → Allow restricted settings",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "App info",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (granted) {
            Text(
                text = "Allowed",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Allow",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
