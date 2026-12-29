package app.zoro.agent

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.zoro.agent.actuator.PermissionStatusSnapshot
import app.zoro.agent.data.defaultProviderConfigs
import app.zoro.agent.ui.screens.OnboardingScreen
import app.zoro.agent.ui.theme.ZoroTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Android instrumentation UI test for main screens (runs on connected device or emulator).
 */
class ZoroMainScreensInstrumentationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingShowsIntroAndAllowsSkip() {
        var skipped = false
        composeRule.setContent {
            ZoroTheme {
                OnboardingScreen(
                    permissions = PermissionStatusSnapshot(false, false, false, false, false),
                    providers = defaultProviderConfigs(),
                    activeProviderId = "openai",
                    onGrantAccessibility = {},
                    onGrantOverlay = {},
                    onGrantScreenshot = {},
                    onGrantNotifications = {},
                    onGrantMic = {},
                    onSaveEndpoint = { _, _ -> },
                    onTryFirstTask = {},
                    onFinish = { skipped = true }
                )
            }
        }
        composeRule.onNodeWithText("I can use your phone for you.").assertIsDisplayed()
        composeRule.onNodeWithText("Skip").performClick()
        assertTrue(skipped)
    }
}
