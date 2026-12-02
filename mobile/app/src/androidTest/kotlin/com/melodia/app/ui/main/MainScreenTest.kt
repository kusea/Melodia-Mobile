package com.melodia.app.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.melodia.app.R
import com.melodia.app.presentation.auth.AuthScreen
import com.melodia.app.presentation.auth.OnboardingScreen
import com.melodia.app.presentation.theme.MelodiaTheme
import org.junit.Rule
import org.junit.Test

/** Instrumented Compose UI smoke tests for Melodia entry flows. */
class MainScreenTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onboardingScreen_displaysSlideAndInvokesCompleteOnSkip() {
        var completed = false
        composeTestRule.setContent {
            MelodiaTheme(darkTheme = true) {
                OnboardingScreen(onComplete = { completed = true })
            }
        }

        val skipText = composeTestRule.activity.getString(R.string.onboarding_skip)
        composeTestRule.onNodeWithText(skipText).assertIsDisplayed().performClick()
        assert(completed)
    }

    @Test
    fun authScreen_togglesPasswordVisibilityAndSignUpMode() {
        composeTestRule.setContent {
            MelodiaTheme(darkTheme = true) {
                AuthScreen(
                    onLoginSubmit = { _, _ -> },
                    onRegisterSubmit = { _, _, _, _ -> },
                    onGuestLogin = {}
                )
            }
        }

        val showCd = composeTestRule.activity.getString(R.string.auth_show_password_cd)
        val hideCd = composeTestRule.activity.getString(R.string.auth_hide_password_cd)
        composeTestRule.onNodeWithContentDescription(showCd).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithContentDescription(hideCd).assertIsDisplayed()

        val signUpLabel = composeTestRule.activity.getString(R.string.sign_up)
        composeTestRule.onNodeWithText(signUpLabel).performClick()
        val createTitle = composeTestRule.activity.getString(R.string.auth_create_account_title)
        composeTestRule.onNodeWithText(createTitle).assertIsDisplayed()
    }
}
