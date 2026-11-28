package com.example

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.feature.about.AboutScreen
import com.example.feature.about.KnoxVaultAboutConstants
import com.example.feature.about.OptionalAmountValidation
import com.example.ui.theme.KnoxVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KnoxVaultAboutDonationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `developer metadata and links match specification`() {
        assertEquals("Parth Shah", KnoxVaultAboutConstants.DEVELOPER_NAME)
        assertEquals("Independent Student Developer", KnoxVaultAboutConstants.DEVELOPER_TITLE)
        assertEquals("https://github.com/ShahParth29", KnoxVaultAboutConstants.GITHUB_URL)
        assertEquals("ShahParth29", KnoxVaultAboutConstants.GITHUB_HANDLE)
        assertEquals("https://www.instagram.com/ps._.2909", KnoxVaultAboutConstants.INSTAGRAM_URL)
        assertEquals("@ps._.2909", KnoxVaultAboutConstants.INSTAGRAM_HANDLE)
        assertEquals("spidey.parth@ptyes", KnoxVaultAboutConstants.UPI_ID)
        assertEquals("© 2026 KnoxVault. All rights reserved.", KnoxVaultAboutConstants.COPYRIGHT_TEXT)
    }

    @Test
    fun `amount sanitization and validation enforce dynamic optional entry`() {
        assertEquals("", KnoxVaultAboutConstants.sanitizeAmountInput(""))
        assertEquals("125.50", KnoxVaultAboutConstants.sanitizeAmountInput("125.50"))
        assertNull(KnoxVaultAboutConstants.sanitizeAmountInput("12.34.5"))
        assertNull(KnoxVaultAboutConstants.sanitizeAmountInput("12.345"))

        assertNull(KnoxVaultAboutConstants.validateDonationAmount(""))
        assertNull(KnoxVaultAboutConstants.validateDonationAmount("0"))
        assertNull(KnoxVaultAboutConstants.validateDonationAmount("0.00"))
        assertNull(KnoxVaultAboutConstants.validateDonationAmount("100001"))
        assertEquals("50", KnoxVaultAboutConstants.validateDonationAmount("50.00"))
        assertEquals("25.5", KnoxVaultAboutConstants.validateDonationAmount("25.50"))

        assertEquals(OptionalAmountValidation.Valid(null), KnoxVaultAboutConstants.validateOptionalDonationAmount(""))
        assertEquals(OptionalAmountValidation.Valid("50"), KnoxVaultAboutConstants.validateOptionalDonationAmount("50.00"))
        assertTrue(KnoxVaultAboutConstants.validateOptionalDonationAmount("0") is OptionalAmountValidation.Invalid)
        assertTrue(KnoxVaultAboutConstants.validateOptionalDonationAmount("100001") is OptionalAmountValidation.Invalid)
    }

    @Test
    fun `buildUpiPaymentUri encodes user entered amount and omits am when blank`() {
        val uri = KnoxVaultAboutConstants.buildUpiPaymentUri("75")
        assertEquals("upi", uri.scheme)
        assertEquals("pay", uri.host)
        assertEquals("spidey.parth@ptyes", uri.getQueryParameter("pa"))
        assertEquals("Parth Shah", uri.getQueryParameter("pn"))
        assertEquals("INR", uri.getQueryParameter("cu"))
        assertEquals("75", uri.getQueryParameter("am"))

        val blankAmountUri = KnoxVaultAboutConstants.buildUpiPaymentUri(null)
        assertEquals("spidey.parth@ptyes", blankAmountUri.getQueryParameter("pa"))
        assertEquals("INR", blankAmountUri.getQueryParameter("cu"))
        assertNull(blankAmountUri.getQueryParameter("am"))
    }

    @Test
    fun `interpretUpiResult only reports success when UPI app returns confirmation`() {
        val cancelled = KnoxVaultAboutConstants.interpretUpiResult(Activity.RESULT_CANCELED, null)
        assertFalse(cancelled.contains("Thank you", ignoreCase = true))

        val failedIntent = Intent().apply { putExtra("Status", "FAILURE") }
        val failed = KnoxVaultAboutConstants.interpretUpiResult(Activity.RESULT_OK, failedIntent)
        assertTrue(failed.contains("not completed", ignoreCase = true))

        val noStatus = KnoxVaultAboutConstants.interpretUpiResult(Activity.RESULT_OK, Intent())
        assertTrue(noStatus.contains("could not be verified", ignoreCase = true))

        val successIntent = Intent().apply {
            putExtra("response", "txnId=123&Status=SUCCESS")
        }
        val succeeded = KnoxVaultAboutConstants.interpretUpiResult(Activity.RESULT_OK, successIntent)
        assertTrue(succeeded.contains("Thank you", ignoreCase = true))
    }

    @Test
    fun `queryInstalledUpiApps verifies exported enabled UPI apps via PackageManager`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val pm = context.packageManager
        assertTrue(KnoxVaultAboutConstants.queryInstalledUpiApps(pm, context.packageName).isEmpty())

        val shadowPm = Shadows.shadowOf(pm)
        val gpayResolve = ResolveInfo().apply {
            nonLocalizedLabel = "Google Pay"
            activityInfo = ActivityInfo().apply {
                packageName = "com.google.android.apps.nbu.paisa.user"
                name = "com.google.android.apps.nbu.paisa.user.UpiPayActivity"
                exported = true
                enabled = true
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.google.android.apps.nbu.paisa.user"
                    enabled = true
                }
            }
        }
        val disabledPhonePe = ResolveInfo().apply {
            nonLocalizedLabel = "PhonePe"
            activityInfo = ActivityInfo().apply {
                packageName = "com.phonepe.app"
                name = "com.phonepe.app.UpiActivity"
                exported = true
                enabled = false
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.phonepe.app"
                    enabled = true
                }
            }
        }

        val probe = Intent(Intent.ACTION_VIEW, KnoxVaultAboutConstants.buildUpiPaymentUri(null))
        @Suppress("DEPRECATION")
        shadowPm.addResolveInfoForIntent(probe, gpayResolve)
        @Suppress("DEPRECATION")
        shadowPm.addResolveInfoForIntent(probe, disabledPhonePe)

        val found = KnoxVaultAboutConstants.queryInstalledUpiApps(pm, context.packageName)
        assertEquals(1, found.size)
        assertEquals("com.google.android.apps.nbu.paisa.user", found.first().packageName)
        assertEquals("Google Pay", found.first().appLabel)
    }

    @Test
    fun `clicking Donate via UPI with no UPI apps installed shows informative dialog`() {
        composeRule.setContent {
            KnoxVaultTheme {
                AboutScreen(onShowMessage = {})
            }
        }
        composeRule.onNodeWithTag("about_donate_amount_input").performScrollTo().performTextInput("50")
        composeRule.onNodeWithTag("about_donate_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_no_upi_close_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("No UPI app found").assertIsDisplayed()
        composeRule.onNodeWithTag("about_no_upi_close_button").performClick()
        composeRule.waitForIdle()
    }
}
