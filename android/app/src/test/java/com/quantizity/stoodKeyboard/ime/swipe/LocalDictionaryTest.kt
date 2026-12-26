package com.quantizity.stoodKeyboard.ime.swipe

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import java.io.File
import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalDictionaryTest {

    private fun assetFile(name: String): File {
        val candidates = listOf(
            File("src/main/assets/dictionaries/$name"),
            File("android/app/src/main/assets/dictionaries/$name"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Dictionary asset not found: $name (cwd=${File(".").absolutePath})")
    }

    @Test
    fun `loads bundled Spanish and English dictionaries with expected size and common words`() {
        val esDict = assetFile("es.txt").inputStream().use {
            LocalDictionary.fromInputStream("es", it)
        }
        val enDict = assetFile("en.txt").inputStream().use {
            LocalDictionary.fromInputStream("en", it)
        }

        assertTrue(esDict.size >= 15_000, "Expected >=15k Spanish words, got ${esDict.size}")
        assertTrue(enDict.size >= 15_000, "Expected >=15k English words, got ${enDict.size}")

        val esWords = esDict.entries.mapTo(HashSet()) { it.word }
        assertTrue("hola" in esWords)
        assertTrue("gracias" in esWords)
        assertTrue("mañana" in esWords)
        assertTrue("canción" in esWords)
        assertTrue("teléfono" in esWords)

        val enWords = enDict.entries.mapTo(HashSet()) { it.word }
        assertTrue("hello" in enWords)
        assertTrue("thanks" in enWords)
        assertTrue("keyboard" in enWords)
        assertTrue("voice" in enWords)
        assertTrue("translate" in enWords)
    }

    @Test
    fun `normalizes accents while preserving enye`() {
        assertEquals("cancion", TextNormalizer.normalize("canción"))
        assertEquals("telefono", TextNormalizer.normalize("Teléfono"))
        assertEquals("mañana", TextNormalizer.normalize("mañana"))
        assertEquals("pinguino", TextNormalizer.normalize("pingüino"))
        assertEquals("helo", TextNormalizer.collapseRepeats("hello"))
    }

    @Test
    fun `prefix suggestions return canonical accented Spanish words`() {
        val esDict = assetFile("es.txt").inputStream().use {
            LocalDictionary.fromInputStream("es", it)
        }

        val suggestions = esDict.suggestByPrefix("cancio", maxResults = 4)
        assertFalse(suggestions.isEmpty())
        assertTrue(suggestions.any { it.word == "canción" }, "Got: ${suggestions.map { it.word }}")
        assertTrue(suggestions.all { it.source == SuggestionSource.TYPING_PREFIX })
    }

    @Test
    fun `prefix suggestions work for English words`() {
        val enDict = assetFile("en.txt").inputStream().use {
            LocalDictionary.fromInputStream("en", it)
        }

        val suggestions = enDict.suggestByPrefix("transla", maxResults = 4)
        assertNotNull(suggestions.firstOrNull { it.word.startsWith("transla") })
        assertTrue(suggestions.any { it.word == "translate" }, "Got: ${suggestions.map { it.word }}")
    }

    @Test
    fun `dictionary language resolver honors explicit source, locale fallback, and English default`() {
        assertEquals(
            "es",
            DictionaryLanguageResolver.resolve(
                sourceLanguage = SupportedLanguage.ES,
                deviceLocale = Locale.ENGLISH,
            ),
        )
        assertEquals(
            "en",
            DictionaryLanguageResolver.resolve(
                sourceLanguage = SupportedLanguage.EN,
                deviceLocale = Locale.forLanguageTag("es"),
            ),
        )
        assertEquals(
            "es",
            DictionaryLanguageResolver.resolve(
                sourceLanguage = null,
                deviceLocale = Locale.forLanguageTag("es-ES"),
            ),
        )
        assertEquals(
            "en",
            DictionaryLanguageResolver.resolve(
                sourceLanguage = SupportedLanguage.FR,
                deviceLocale = Locale.FRENCH,
            ),
        )
    }
}
