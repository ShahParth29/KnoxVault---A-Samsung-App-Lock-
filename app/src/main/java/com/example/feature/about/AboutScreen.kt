package com.example.feature.about

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.ui.InstalledAppIcon
import com.example.core.ui.KnoxVaultLogo
import com.example.core.ui.VaultCard
import com.example.core.ui.VaultSectionLabel
import com.example.core.ui.obsidianAmbientBackground
import com.example.ui.theme.JetBrainsMonoFamily
import java.math.BigDecimal

data class ResolvedUpiApp(
    val packageName: String,
    val activityName: String,
    val appLabel: String
)

sealed interface OptionalAmountValidation {
    data class Valid(val formattedAmount: String?) : OptionalAmountValidation
    data class Invalid(val errorMessage: String) : OptionalAmountValidation
}

object KnoxVaultAboutConstants {
    const val DEVELOPER_NAME = "Parth Shah"
    const val DEVELOPER_TITLE = "Independent Student Developer"
    const val DEVELOPER_DESCRIPTION =
        "An independent student developer passionate about Android development, technology, and building useful applications."
    const val GITHUB_URL = "https://github.com/ShahParth29"
    const val GITHUB_HANDLE = "ShahParth29"
    const val INSTAGRAM_URL = "https://www.instagram.com/ps._.2909"
    const val INSTAGRAM_HANDLE = "@ps._.2909"
    const val SUPPORT_TITLE = "Support Independent Development"
    const val SUPPORT_DESCRIPTION =
        "KnoxVault is built with passion by an independent student developer. If you find this application useful, you can support its continued development through a voluntary donation."
    const val UPI_ID = "spidey.parth@ptyes"
    const val COPYRIGHT_TEXT = "© 2026 KnoxVault. All rights reserved."

    fun sanitizeAmountInput(raw: String): String? {
        if (raw.isEmpty()) return ""
        val filtered = raw.filter { it.isDigit() || it == '.' }
        if (filtered.count { it == '.' } > 1) return null
        val dotIndex = filtered.indexOf('.')
        if (dotIndex != -1 && filtered.length - dotIndex - 1 > 2) return null
        if (filtered.length > 8) return null
        return filtered
    }

    fun validateDonationAmount(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val decimal = trimmed.toBigDecimalOrNull() ?: return null
        if (decimal <= BigDecimal.ZERO || decimal > BigDecimal("100000")) return null
        return decimal.stripTrailingZeros().toPlainString()
    }

    fun validateOptionalDonationAmount(input: String): OptionalAmountValidation {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return OptionalAmountValidation.Valid(null)
        }
        val valid = validateDonationAmount(trimmed)
        return if (valid != null) {
            OptionalAmountValidation.Valid(valid)
        } else {
            OptionalAmountValidation.Invalid("Enter a valid amount between ₹1 and ₹100,000, or leave blank.")
        }
    }

    fun buildUpiPaymentUri(formattedAmount: String?): Uri {
        return Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", UPI_ID)
            .appendQueryParameter("pn", DEVELOPER_NAME)
            .appendQueryParameter("tn", "Support KnoxVault Development")
            .appendQueryParameter("cu", "INR")
            .apply {
                if (!formattedAmount.isNullOrBlank()) {
                    appendQueryParameter("am", formattedAmount)
                }
            }
            .build()
    }

    fun interpretUpiResult(resultCode: Int, data: Intent?): String {
        if (resultCode != Activity.RESULT_OK) {
            return "Donation was cancelled or not completed."
        }
        val rawResponse = data?.getStringExtra("response").orEmpty()
        val rawStatus = data?.getStringExtra("Status").orEmpty()
        val combined = "$rawResponse $rawStatus".lowercase()
        return when {
            combined.contains("status=success") || rawStatus.equals("success", ignoreCase = true) ->
                "Thank you for supporting KnoxVault development!"
            combined.contains("submitted") || combined.contains("pending") ->
                "Payment submitted to your UPI app. Check your UPI app for final confirmation."
            combined.contains("failure") || combined.contains("failed") ->
                "Payment was not completed by the UPI app."
            else ->
                "Returned from UPI app. Confirmation could not be verified automatically."
        }
    }
    fun queryInstalledUpiApps(
        packageManager: PackageManager,
        ownPackageName: String,
        upiUri: Uri = buildUpiPaymentUri(null)
    ): List<ResolvedUpiApp> {
        val probeIntent = Intent(Intent.ACTION_VIEW, upiUri)
        val defaultMatches = queryActivitiesCompat(packageManager, probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val allMatches = if (defaultMatches.isNotEmpty()) {
            defaultMatches
        } else {
            queryActivitiesCompat(packageManager, probeIntent, PackageManager.MATCH_ALL)
        }

        return allMatches
            .mapNotNull { info ->
                val activityInfo = info.activityInfo ?: return@mapNotNull null
                if (!activityInfo.exported) return@mapNotNull null
                val appEnabled = activityInfo.applicationInfo?.enabled != false
                if (!activityInfo.enabled || !appEnabled) return@mapNotNull null
                val pkg = activityInfo.packageName ?: return@mapNotNull null
                val cls = activityInfo.name ?: return@mapNotNull null
                if (pkg == ownPackageName) return@mapNotNull null
                val label = runCatching { info.loadLabel(packageManager).toString() }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: pkg
                ResolvedUpiApp(
                    packageName = pkg,
                    activityName = cls,
                    appLabel = label
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.appLabel.lowercase() }
    }

    private fun queryActivitiesCompat(
        pm: PackageManager,
        intent: Intent,
        flag: Int
    ): List<ResolveInfo> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flag.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, flag)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}

private fun queryInstalledUpiApps(context: Context, upiUri: Uri): List<ResolvedUpiApp> =
    KnoxVaultAboutConstants.queryInstalledUpiApps(
        packageManager = context.packageManager,
        ownPackageName = context.packageName,
        upiUri = upiUri
    )

/**
 * Samsung One UI-styled About & Developer screen structured strictly in the requested order:
 * 1. About KnoxVault
 * 2. Developer Profile
 * 3. Connect With Me (GitHub & Instagram)
 * 4. Support Independent Development (Voluntary UPI donation + copy)
 * 5. Application Information
 * 6. Copyright
 */
@Composable
fun AboutScreen(
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = false,
    onBack: (() -> Unit)? = null
) {
    if (showBackButton && onBack != null) {
        BackHandler(onBack = onBack)
    }

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var amountInput by rememberSaveable { mutableStateOf("") }
    var amountError by rememberSaveable { mutableStateOf<String?>(null) }
    var donationStatusNote by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerApps by remember { mutableStateOf<List<ResolvedUpiApp>>(emptyList()) }
    var pendingUpiUri by remember { mutableStateOf<Uri?>(null) }
    var showNoUpiDialog by remember { mutableStateOf(false) }

    val upiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val feedback = KnoxVaultAboutConstants.interpretUpiResult(
            resultCode = activityResult.resultCode,
            data = activityResult.data
        )
        donationStatusNote = feedback
        onShowMessage(feedback)
    }

    val openExternalUrl: (String) -> Unit = { url ->
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            onShowMessage("No browser or app installed to open this link.")
        } catch (_: Throwable) {
            onShowMessage("Unable to open link on this device.")
        }
    }

    val launchTargetedUpiApp: (ResolvedUpiApp, Uri) -> Unit = { target, uri ->
        val targetedIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            component = ComponentName(target.packageName, target.activityName)
        }
        try {
            upiLauncher.launch(targetedIntent)
        } catch (_: Throwable) {
            try {
                context.startActivity(targetedIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                donationStatusNote = "Opened ${target.appLabel}. Check your UPI app for payment confirmation."
            } catch (_: Throwable) {
                donationStatusNote =
                    "Could not open ${target.appLabel}. Copy ${KnoxVaultAboutConstants.UPI_ID} to donate manually."
                onShowMessage("Could not open ${target.appLabel}.")
            }
        }
    }

    val triggerUpiDonation: () -> Unit = {
        when (val validation = KnoxVaultAboutConstants.validateOptionalDonationAmount(amountInput)) {
            is OptionalAmountValidation.Invalid -> {
                amountError = validation.errorMessage
            }
            is OptionalAmountValidation.Valid -> {
                amountError = null
                val upiUri = KnoxVaultAboutConstants.buildUpiPaymentUri(validation.formattedAmount)
                val installedUpiApps = queryInstalledUpiApps(context, upiUri)
                when {
                    installedUpiApps.isEmpty() -> {
                        donationStatusNote =
                            "No UPI app detected on this device. Copy ${KnoxVaultAboutConstants.UPI_ID} to donate from any UPI app."
                        showNoUpiDialog = true
                        Toast.makeText(
                            context,
                            "No UPI payment app found on this device.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    installedUpiApps.size == 1 -> {
                        launchTargetedUpiApp(installedUpiApps.first(), upiUri)
                    }
                    else -> {
                        val upiIntent = Intent(Intent.ACTION_VIEW, upiUri)
                        val chooserIntent = Intent.createChooser(upiIntent, "Choose UPI app")
                        val launchedChooser = runCatching {
                            upiLauncher.launch(chooserIntent)
                        }.isSuccess
                        if (!launchedChooser) {
                            val startedDirectChooser = runCatching {
                                context.startActivity(
                                    Intent.createChooser(upiIntent, "Choose UPI app").apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }.isSuccess
                            if (startedDirectChooser) {
                                donationStatusNote =
                                    "Opened UPI app chooser. Check your UPI app for final confirmation."
                            } else {
                                // Guaranteed fallback on devices/OEMs whose system chooser restricts ActivityResult
                                pendingUpiUri = upiUri
                                pickerApps = installedUpiApps
                            }
                        }
                    }
                }
            }
        }
    }

    val containerModifier = if (showBackButton) {
        modifier
            .fillMaxSize()
            .obsidianAmbientBackground()
            .statusBarsPadding()
            .navigationBarsPadding()
    } else {
        modifier.fillMaxSize()
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            // Anchored One UI header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showBackButton && onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("about_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                Text(
                    text = if (showBackButton) "About KnoxVault" else "About",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = if (!showBackButton) Modifier.padding(horizontal = 4.dp, vertical = 4.dp) else Modifier
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 14.dp)
            ) {
                Spacer(modifier = Modifier.height(4.dp))

                // 1. About KnoxVault
                VaultCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        KnoxVaultLogo(size = 76.dp)
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "KnoxVault",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Privacy-focused Android App Lock protecting your existing apps in place with Fingerprint & Keystore PIN verification, notification privacy, and optional Samsung Knox hard-lock.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 2. Developer Profile
                VaultSectionLabel(text = "Developer Profile")
                VaultCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = KnoxVaultAboutConstants.DEVELOPER_NAME,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = KnoxVaultAboutConstants.DEVELOPER_TITLE,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = KnoxVaultAboutConstants.DEVELOPER_DESCRIPTION,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 3. Connect With Me
                VaultSectionLabel(text = "Connect With Me")
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SocialProfileRow(
                            leadingBadge = { GitHubBrandIcon() },
                            platform = "GitHub",
                            handle = KnoxVaultAboutConstants.GITHUB_HANDLE,
                            onClick = { openExternalUrl(KnoxVaultAboutConstants.GITHUB_URL) },
                            modifier = Modifier.testTag("about_github_row")
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline,
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(start = 70.dp, end = 18.dp)
                        )
                        SocialProfileRow(
                            leadingBadge = { InstagramBrandIcon() },
                            platform = "Instagram",
                            handle = KnoxVaultAboutConstants.INSTAGRAM_HANDLE,
                            onClick = { openExternalUrl(KnoxVaultAboutConstants.INSTAGRAM_URL) },
                            modifier = Modifier.testTag("about_instagram_row")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 4. Support Development
                VaultSectionLabel(text = "Support Development")
                VaultCard(
                    modifier = Modifier.animateContentSize(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VolunteerActivism,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = KnoxVaultAboutConstants.SUPPORT_TITLE,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = KnoxVaultAboutConstants.SUPPORT_DESCRIPTION,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Voluntary contribution — every KnoxVault feature is completely free.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "UPI ID",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = KnoxVaultAboutConstants.UPI_ID,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("about_upi_id_text")
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(KnoxVaultAboutConstants.UPI_ID))
                                    onShowMessage("UPI ID copied to clipboard")
                                },
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("about_copy_upi_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy UPI ID")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { raw ->
                            val sanitized = KnoxVaultAboutConstants.sanitizeAmountInput(raw)
                            if (sanitized != null) {
                                amountInput = sanitized
                                amountError = null
                                donationStatusNote = null
                            }
                        },
                        label = { Text("Optional amount (INR)") },
                        placeholder = { Text("Leave blank or enter amount, e.g. 50") },
                        prefix = { Text("₹ ") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = amountError != null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("about_donate_amount_input")
                    )

                    AnimatedVisibility(visible = amountError != null) {
                        Text(
                            text = amountError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    AnimatedVisibility(visible = donationStatusNote != null) {
                        Text(
                            text = donationStatusNote.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = triggerUpiDonation,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("about_donate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Donate via UPI")
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 5. Application Information
                VaultSectionLabel(text = "Application Information")
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        InfoRow(
                            label = "Version",
                            value = "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline,
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                        InfoRow(
                            label = "Package",
                            value = BuildConfig.APPLICATION_ID
                        )
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline,
                            thickness = 0.5.dp,
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                        InfoRow(
                            label = "Device Android",
                            value = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                // 6. Copyright
                Text(
                    text = KnoxVaultAboutConstants.COPYRIGHT_TEXT,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("about_copyright_text")
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (pickerApps.isNotEmpty() && pendingUpiUri != null) {
        val uri = pendingUpiUri!!
        AlertDialog(
            onDismissRequest = {
                pickerApps = emptyList()
                pendingUpiUri = null
            },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Choose UPI app") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    pickerApps.forEachIndexed { idx, app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    pickerApps = emptyList()
                                    pendingUpiUri = null
                                    launchTargetedUpiApp(app, uri)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            InstalledAppIcon(
                                packageName = app.packageName,
                                contentDescription = app.appLabel,
                                size = 36.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = app.appLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < pickerApps.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline,
                                thickness = 0.5.dp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerApps = emptyList()
                        pendingUpiUri = null
                    }
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showNoUpiDialog) {
        AlertDialog(
            onDismissRequest = { showNoUpiDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.AccountBalanceWallet,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("No UPI app found") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "No UPI-compliant payment app (such as Google Pay, PhonePe, Paytm, or BHIM) was detected on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "You can still support KnoxVault manually using UPI ID: ${KnoxVaultAboutConstants.UPI_ID}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(KnoxVaultAboutConstants.UPI_ID))
                        showNoUpiDialog = false
                        onShowMessage("UPI ID copied to clipboard")
                    },
                    modifier = Modifier.testTag("about_no_upi_copy_button")
                ) {
                    Text("Copy UPI ID", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNoUpiDialog = false },
                    modifier = Modifier.testTag("about_no_upi_close_button")
                ) {
                    Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            modifier = Modifier.testTag("about_no_upi_dialog")
        )
    }
}

@Composable
private fun SocialProfileRow(
    leadingBadge: @Composable () -> Unit,
    platform: String,
    handle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leadingBadge()
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = platform,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = handle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = "Open $platform",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GitHubBrandIcon() {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Code,
            contentDescription = "GitHub",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun InstagramBrandIcon() {
    val iconColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(19.dp)) {
            val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawRoundRect(
                color = iconColor,
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                style = stroke
            )
            drawCircle(
                color = iconColor,
                radius = size.minDimension * 0.21f,
                center = center,
                style = stroke
            )
            drawCircle(
                color = iconColor,
                radius = 1.2.dp.toPx(),
                center = Offset(size.width * 0.75f, size.height * 0.26f)
            )
        }
    }
}
