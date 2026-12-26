package com.quantizity.stoodKeyboard

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class LocalizationInstrumentedTest {

    private val baseContext = InstrumentationRegistry.getInstrumentation().targetContext

    private fun stringForLocale(locale: Locale, resId: Int): String {
        val config = Configuration(baseContext.resources.configuration).apply {
            setLocale(locale)
        }
        return baseContext.createConfigurationContext(config).getString(resId)
    }

    @Test
    fun allSupportedLocales_resolveNonEmptyStrings() {
        val supportedLocales = listOf(
            Locale.ENGLISH,
            Locale("es"),
            Locale.FRENCH,
            Locale("pt", "PT"),
            Locale.GERMAN,
            Locale.SIMPLIFIED_CHINESE,
            Locale.KOREAN,
            Locale.JAPANESE,
        )

        val englishHomeTitle = stringForLocale(Locale.ENGLISH, R.string.home_title)
        for (locale in supportedLocales) {
            val homeTitle = stringForLocale(locale, R.string.home_title)
            val swapCd = stringForLocale(locale, R.string.home_swap_languages_cd)
            assertFalse("home_title empty for $locale", homeTitle.isBlank())
            assertFalse("home_swap_languages_cd empty for $locale", swapCd.isBlank())
        }

        val spanishSwapCd = stringForLocale(Locale("es"), R.string.home_swap_languages_cd)
        val englishSwapCd = stringForLocale(Locale.ENGLISH, R.string.home_swap_languages_cd)
        assertNotEquals("Spanish and English strings should differ", englishSwapCd, spanishSwapCd)
        assertFalse(englishHomeTitle.isBlank())
    }

    @Test
    fun unsupportedLocale_fallsBackToEnglish() {
        val english = stringForLocale(Locale.ENGLISH, R.string.settings_title)
        val italianFallback = stringForLocale(Locale.ITALIAN, R.string.settings_title)
        assertEquals(english, italianFallback)
    }
}
