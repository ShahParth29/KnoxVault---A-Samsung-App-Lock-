package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end Compose + Robolectric Critical User Journey test for MainActivity.
 * Verifies zero crashes across cold launch, onboarding, PIN encryption, Apps switch list,
 * Locked Apps tab, Settings tab (including Notification Privacy & About KnoxVault),
 * Vault Lock Gate, and PIN unlock.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityCujRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `full onboarding apps list settings about and lock gate flow runs without crashing`() {
        // 1. Welcome screen -> Continue to Security Setup
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("welcome_get_started_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("welcome_get_started_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 2. Security Setup -> Configure Vault PIN
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("setup_pin_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("setup_pin_input").performScrollTo().performTextInput("492817")
        composeRule.onNodeWithTag("setup_pin_confirm_input").performScrollTo().performTextInput("492817")
        composeRule.onNodeWithTag("setup_save_pin_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("setup_complete_button") and isEnabled())
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("setup_complete_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // 3. Lands directly on clean Apps list screen -> verify header & search bar
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("apps_list_lazy_column").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("apps_list_lazy_column").performScrollToKey("search_bar")
        composeRule.onNodeWithTag("app_selection_search_input").assertIsDisplayed()

        // 4. Traverse Locked, Settings -> About shortcut, and bottom navbar About tab (no active Snackbar)
        composeRule.onNodeWithTag("nav_protected").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_security").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_notif_diagnostics_row").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_notif_diagnostics_row").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("notif_diag_scan_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("notif_diag_scan_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("notif_diag_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_about_row").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_about_row").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_upi_id_text").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("nav_apps").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_about").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_upi_id_text").fetchSemanticsNodes().isNotEmpty()
        }

        // 5. Verify AboutScreen developer details, UPI ID, dynamic optional amount, No-UPI informative Dialog, com.knoxvault.app package
        composeRule.onNodeWithText("Parth Shah").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ShahParth29").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("@ps._.2909").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("spidey.parth@ptyes").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_donate_amount_input").performScrollTo().performTextInput("50")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_copyright_text").performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_donate_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_no_upi_close_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_no_upi_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("about_no_upi_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("com.knoxvault.app").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_copyright_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_copy_upi_button").performScrollTo().performClick()

        // Navigate to Settings -> verify Notification Privacy & Complete Block toggles (top section, unobstructed)
        composeRule.onNodeWithTag("nav_security").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_block_notifications_switch").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_block_notifications_switch").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_hide_notifications_switch").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_apps").performClick()
        composeRule.waitForIdle()

        // 6. Lock Vault from Apps header -> Verify Lock Gate -> Unlock with PIN
        composeRule.onNodeWithTag("apps_list_lazy_column").performScrollToKey("header")
        composeRule.onNodeWithTag("apps_lock_vault_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("lock_gate_pin_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("lock_gate_pin_input").performTextInput("492817")
        composeRule.onNodeWithTag("lock_gate_unlock_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("apps_list_lazy_column").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
