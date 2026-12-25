package com.quantizity.stoodKeyboard.data.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MlKitLanguageMapperTest {

    @Test
    fun `maps all 9 supported languages bidirectionally`() {
        val expected = mapOf(
            SupportedLanguage.EN to TranslateLanguage.ENGLISH,
            SupportedLanguage.ES to TranslateLanguage.SPANISH,
            SupportedLanguage.FR to TranslateLanguage.FRENCH,
            SupportedLanguage.DE to TranslateLanguage.GERMAN,
            SupportedLanguage.PT to TranslateLanguage.PORTUGUESE,
            SupportedLanguage.IT to TranslateLanguage.ITALIAN,
            SupportedLanguage.ZH to TranslateLanguage.CHINESE,
            SupportedLanguage.JA to TranslateLanguage.JAPANESE,
            SupportedLanguage.KO to TranslateLanguage.KOREAN,
        )

        assertEquals(9, SupportedLanguage.entries.size)
        expected.forEach { (language, mlKitCode) ->
            assertEquals(mlKitCode, MlKitLanguageMapper.toMlKitCode(language))
            assertEquals(language, MlKitLanguageMapper.fromMlKitCode(mlKitCode))
        }
    }

    @Test
    fun `normalizes BCP-47 tags with region or script`() {
        assertEquals(SupportedLanguage.ES, MlKitLanguageMapper.fromMlKitCode("es-ES"))
        assertEquals(SupportedLanguage.ES, MlKitLanguageMapper.fromMlKitCode("es_MX"))
        assertEquals(SupportedLanguage.PT, MlKitLanguageMapper.fromMlKitCode("pt-BR"))
        assertEquals(SupportedLanguage.ZH, MlKitLanguageMapper.fromMlKitCode("zh-Hans"))
        assertEquals(SupportedLanguage.ZH, MlKitLanguageMapper.fromMlKitCode("ZH-TW"))
        assertEquals(SupportedLanguage.EN, MlKitLanguageMapper.fromMlKitCode("  en-US  "))
    }

    @Test
    fun `returns null for undetermined blank or unsupported tags`() {
        assertNull(MlKitLanguageMapper.fromMlKitCode("und"))
        assertNull(MlKitLanguageMapper.fromMlKitCode("UND"))
        assertNull(MlKitLanguageMapper.fromMlKitCode(""))
        assertNull(MlKitLanguageMapper.fromMlKitCode("   "))
        assertNull(MlKitLanguageMapper.fromMlKitCode(null))
        assertNull(MlKitLanguageMapper.fromMlKitCode("ru"))
        assertNull(MlKitLanguageMapper.fromMlKitCode("ar-SA"))
    }
}
