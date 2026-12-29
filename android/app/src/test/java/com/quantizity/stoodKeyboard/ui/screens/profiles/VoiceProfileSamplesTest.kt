package com.quantizity.stoodKeyboard.ui.screens.profiles

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VoiceProfileSamplesTest {

    @Test
    fun `recordingGuideFor provides extended natural guide for all supported languages`() {
        val cjkLanguages = setOf(
            SupportedLanguage.ZH,
            SupportedLanguage.JA,
            SupportedLanguage.KO,
        )

        SupportedLanguage.entries.forEach { language ->
            val guide = VoiceProfileSamples.recordingGuideFor(language).trim()
            assertTrue(guide.isNotEmpty(), "La guía para $language no debe estar vacía")

            if (language in cjkLanguages) {
                assertTrue(
                    guide.length >= 60,
                    "La guía CJK para $language es demasiado corta (${guide.length} chars)",
                )
            } else {
                val wordCount = guide.split(Regex("\\s+")).count { it.isNotBlank() }
                assertTrue(
                    wordCount in 35..50,
                    "La guía para $language debe tener ~35-50 palabras (actual: $wordCount)",
                )
            }
        }
    }
}
