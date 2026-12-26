package com.quantizity.stoodKeyboard

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import com.quantizity.stoodKeyboard.ui.components.LanguagePairBar
import com.quantizity.stoodKeyboard.ui.screens.settings.SettingsScreen
import com.quantizity.stoodKeyboard.ui.theme.StoodTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppNavigationAndAccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun languagePairBar_opensPickerSheet_andExposesSwapDescription() {
        var selectedTarget = SupportedLanguage.EN
        var swapCount = 0

        composeRule.setContent {
            StoodTheme(themeMode = ThemeMode.LIGHT) {
                LanguagePairBar(
                    sourceLanguage = SupportedLanguage.ES,
                    targetLanguage = selectedTarget,
                    canSwap = true,
                    onSourceLanguageSelected = {},
                    onTargetLanguageSelected = { selectedTarget = it },
                    onSwapLanguages = { swapCount++ },
                )
            }
        }

        val swapCd = context.getString(R.string.home_swap_languages_cd)
        composeRule.onNodeWithContentDescription(swapCd).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(swapCd).performClick()
        assertEquals(1, swapCount)

        // Open target language picker sheet
        composeRule.onNodeWithText(context.getString(SupportedLanguage.EN.displayNameRes())).performClick()
        composeRule.onNodeWithText(context.getString(R.string.lang_picker_target_title)).assertIsDisplayed()

        // Close sheet via accessible close icon button
        composeRule.onNodeWithContentDescription(context.getString(R.string.common_close_cd)).performClick()
    }

    @Test
    fun settingsScreen_exposesHeadingSemantics_andThemeSelection() {
        var selectedTheme = ThemeMode.SYSTEM

        composeRule.setContent {
            StoodTheme(themeMode = selectedTheme) {
                SettingsScreen(
                    settings = AppSettings(themeMode = selectedTheme),
                    onThemeModeSelected = { selectedTheme = it },
                )
            }
        }

        val headingNodes = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
        ).fetchSemanticsNodes()
        assertTrue("Expected at least one heading semantics node on SettingsScreen", headingNodes.isNotEmpty())

        composeRule.onNodeWithText(context.getString(R.string.settings_theme_dark)).performClick()
        assertEquals(ThemeMode.DARK, selectedTheme)
    }
}
