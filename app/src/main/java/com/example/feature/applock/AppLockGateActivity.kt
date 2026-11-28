package com.example.feature.applock

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.example.core.common.AuditCategory
import com.example.core.common.AuditSeverity
import com.example.core.common.VaultOperationResult
import com.example.core.database.KnoxVaultDatabase
import com.example.core.datastore.EncryptedSecurityPreferences
import com.example.core.security.KeystoreCryptoManager
import com.example.core.security.SecondaryUserGuard
import com.example.core.ui.InstalledAppIcon
import com.example.core.ui.obsidianAmbientBackground
import com.example.data.repository.KnoxVaultRepository
import com.example.integration.applock.AppLockNotificationHelper
import com.example.integration.applock.AppLockRuntimeState
import com.example.integration.applock.RealAppLockGuardController
import com.example.integration.biometric.RealBiometricAuthService
import com.example.integration.enterprise.RealEnterpriseProfileService
import com.example.integration.knox.RealKnoxContainerService
import com.example.integration.seams.RealSeamsService
import com.example.ui.theme.KnoxVaultTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Full-screen Biometric + Numeric PIN Lock Gate launched automatically by
 * AppLockAccessibilityService whenever a protected app is opened.
 */
class AppLockGateActivity : FragmentActivity() {

    private lateinit var repository: KnoxVaultRepository
    private lateinit var biometricService: RealBiometricAuthService
    private var targetPackageName by mutableStateOf("")
    private var targetAppLabel by mutableStateOf("")
    private var launchAfterUnlock by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SecondaryUserGuard.disableComponentsInSecondaryUserIfNeeded(this)) {
            finishAndRemoveTask()
            return
        }
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()

        val rawPackage = intent?.getStringExtra(EXTRA_LOCKED_PACKAGE).orEmpty()
        if (!isValidPackageName(rawPackage)) {
            navigateHomeAndFinish()
            return
        }
        targetPackageName = rawPackage
        targetAppLabel = resolveAppLabel(rawPackage)
        launchAfterUnlock = intent?.getBooleanExtra(EXTRA_LAUNCH_AFTER_UNLOCK, false) == true

        val cryptoManager = KeystoreCryptoManager(applicationContext)
        val prefs = EncryptedSecurityPreferences(applicationContext, cryptoManager)
        val db = KnoxVaultDatabase.getInstance(applicationContext)
        biometricService = RealBiometricAuthService(applicationContext)

        repository = KnoxVaultRepository(
            protectedAppDao = db.protectedAppDao(),
            auditDao = db.securityAuditDao(),
            securityPrefs = prefs,
            cryptoManager = cryptoManager,
            appLockGuard = RealAppLockGuardController(applicationContext),
            enterpriseService = RealEnterpriseProfileService(applicationContext),
            knoxService = RealKnoxContainerService(applicationContext),
            seamsService = RealSeamsService(),
            biometricService = biometricService
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    navigateHomeAndFinish()
                }
            }
        )

        setContent {
            KnoxVaultTheme {
                AppLockGateContent(
                    appName = targetAppLabel,
                    packageName = targetPackageName,
                    repository = repository,
                    biometricService = biometricService,
                    activity = this,
                    onUnlocked = { onAuthenticationSucceeded() },
                    onCancelToHome = { navigateHomeAndFinish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pkg = intent.getStringExtra(EXTRA_LOCKED_PACKAGE).orEmpty()
        if (isValidPackageName(pkg)) {
            targetPackageName = pkg
            targetAppLabel = resolveAppLabel(pkg)
            launchAfterUnlock = intent.getBooleanExtra(EXTRA_LAUNCH_AFTER_UNLOCK, false)
        }
    }

    private fun onAuthenticationSucceeded() {
        val unlockedPkg = targetPackageName
        val shouldLaunchTarget = launchAfterUnlock
        AppLockRuntimeState.grantSessionUnlock(unlockedPkg)
        AppLockNotificationHelper.clearHiddenNotification(applicationContext, unlockedPkg)
        lifecycleScope.launch {
            repository.logAudit(
                category = AuditCategory.AUTHENTICATION,
                severity = AuditSeverity.INFO,
                title = "Unlocked $targetAppLabel",
                detail = "Session unlock granted for $unlockedPkg."
            )
            if (shouldLaunchTarget) {
                try {
                    packageManager.getLaunchIntentForPackage(unlockedPkg)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }?.let { startActivity(it) }
                } catch (_: Throwable) {
                    // Safe fallback
                }
            }
            finish()
        }
    }

    private fun navigateHomeAndFinish() {
        AppLockRuntimeState.notifyGateDismissed()
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(homeIntent)
        } catch (_: Throwable) {
            // Safe fallback
        }
        finish()
    }

    private fun resolveAppLabel(packageName: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString().ifBlank { packageName }
        } catch (_: Throwable) {
            packageName
        }
    }

    private fun isValidPackageName(packageName: String): Boolean =
        packageName.length in 3..150 && packageName.matches(Regex("^[a-zA-Z0-9._]+$"))

    companion object {
        const val EXTRA_LOCKED_PACKAGE = "com.example.extra.LOCKED_PACKAGE"
        const val EXTRA_LAUNCH_AFTER_UNLOCK = "com.example.extra.LAUNCH_AFTER_UNLOCK"
    }
}

@Composable
private fun AppLockGateContent(
    appName: String,
    packageName: String,
    repository: KnoxVaultRepository,
    biometricService: RealBiometricAuthService,
    activity: FragmentActivity,
    onUnlocked: () -> Unit,
    onCancelToHome: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pinInput by rememberSaveable(packageName) { mutableStateOf("") }
    var errorMessage by rememberSaveable(packageName) { mutableStateOf<String?>(null) }
    var biometricEnabled by remember { mutableStateOf(false) }
    var biometricAvailable by remember { mutableStateOf(false) }
    var autoPrompted by rememberSaveable(packageName) { mutableStateOf(false) }
    var isVerifying by remember { mutableStateOf(false) }

    val triggerBiometric: () -> Unit = {
        biometricService.authenticate(
            activity = activity,
            onSuccess = {
                scope.launch {
                    repository.recordBiometricUnlockSuccess()
                    onUnlocked()
                }
            },
            onFailure = { reason ->
                errorMessage = reason
            },
            onFallbackToPin = {
                errorMessage = null
            }
        )
    }

    LaunchedEffect(Unit) {
        val config = repository.securityConfigFlow.first()
        val bioCap = biometricService.inspectBiometricCapability()
        biometricEnabled = config.biometricEnabled
        biometricAvailable = bioCap.strongBiometricAvailable
        if (config.biometricEnabled && bioCap.strongBiometricAvailable && !autoPrompted) {
            autoPrompted = true
            triggerBiometric()
        }
    }

    val verifyPin: () -> Unit = {
        if (pinInput.length >= 6 && !isVerifying) {
            isVerifying = true
            val candidate = pinInput
            scope.launch {
                val res = repository.verifyVaultPin(candidate)
                isVerifying = false
                when (res) {
                    is VaultOperationResult.Success -> {
                        pinInput = ""
                        errorMessage = null
                        onUnlocked()
                    }
                    is VaultOperationResult.Failure -> {
                        pinInput = ""
                        errorMessage = res.reason
                    }
                    is VaultOperationResult.ActionRequired -> {
                        pinInput = ""
                        errorMessage = res.guidance
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .obsidianAmbientBackground()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 24.dp)
            ) {
                InstalledAppIcon(
                    packageName = packageName,
                    contentDescription = "$appName icon",
                    size = 64.dp
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = appName,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enter PIN to unlock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(26.dp))

                val visibleDots = pinInput.length.coerceAtLeast(6).coerceAtMost(12)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(visibleDots) { idx ->
                        val filled = idx < pinInput.length
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                errorMessage != null && !filled -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                                filled -> MaterialTheme.colorScheme.onBackground
                                else -> MaterialTheme.colorScheme.outline
                            },
                            label = "pin_dot_$idx"
                        )
                        Box(
                            modifier = Modifier
                                .size(if (filled) 12.dp else 10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        text = " ",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                val keypadRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                keypadRows.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        row.forEach { digit ->
                            KeypadDigitButton(
                                digit = digit,
                                onClick = {
                                    if (pinInput.length < 16) {
                                        pinInput += digit
                                        errorMessage = null
                                    }
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    KeypadIconButton(
                        enabled = biometricEnabled && biometricAvailable,
                        contentDescription = "Unlock with fingerprint",
                        testTag = "applock_gate_biometric_button",
                        onClick = triggerBiometric
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = if (biometricEnabled && biometricAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    KeypadDigitButton(
                        digit = "0",
                        onClick = {
                            if (pinInput.length < 16) {
                                pinInput += "0"
                                errorMessage = null
                            }
                        }
                    )

                    KeypadIconButton(
                        enabled = pinInput.isNotEmpty(),
                        contentDescription = "Delete",
                        testTag = "applock_gate_backspace_button",
                        onClick = {
                            if (pinInput.isNotEmpty()) {
                                pinInput = pinInput.dropLast(1)
                                errorMessage = null
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Backspace,
                            contentDescription = null,
                            tint = if (pinInput.isNotEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = verifyPin,
                    enabled = pinInput.length >= 6 && !isVerifying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("applock_gate_unlock_button"),
                    shape = RoundedCornerShape(25.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(if (isVerifying) "Checking..." else "Unlock")
                }

                TextButton(
                    onClick = onCancelToHome,
                    modifier = Modifier.testTag("applock_gate_cancel_home_button")
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .testTag("applock_key_$digit"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = digit,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun KeypadIconButton(
    enabled: Boolean,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(
                if (enabled) MaterialTheme.colorScheme.surfaceContainerHigh
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
            )
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
