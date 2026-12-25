package com.quantizity.stoodKeyboard.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SupportedLanguageTest {

    @Test
    fun `contains all 9 neutts-mini-1 language codes from tech stack`() {
        val expectedCodes = setOf("en", "es", "fr", "de", "pt", "it", "zh", "ja", "ko")
        val actualCodes = SupportedLanguage.entries.map { it.code }.toSet()

        assertEquals(expectedCodes, actualCodes)
    }

    @Test
    fun `fromCode resolves case-insensitively and returns null for unknown code`() {
        assertEquals(SupportedLanguage.ES, SupportedLanguage.fromCode("ES"))
        assertEquals(SupportedLanguage.JA, SupportedLanguage.fromCode("ja"))
        assertNull(SupportedLanguage.fromCode("xx"))
    }
}
