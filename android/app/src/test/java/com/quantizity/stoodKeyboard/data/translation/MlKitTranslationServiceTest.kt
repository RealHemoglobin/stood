package com.quantizity.stoodKeyboard.data.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MlKitTranslationServiceTest {

    @Test
    fun `translate with manual source language succeeds and reuses translator`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelManager = mockk<LanguageModelManager> {
            coEvery { getDownloadedLanguages() } returns setOf(SupportedLanguage.ES, SupportedLanguage.EN)
        }
        val identifier = mockk<MlKitLanguageIdentifierClient>(relaxed = true)
        val translator = mockk<MlKitTranslatorClient> {
            coEvery { translate("Hola mundo") } returns "Hello world"
            every { close() } just runs
        }
        val factory = mockk<MlKitTranslatorFactory> {
            every { create(SupportedLanguage.ES, SupportedLanguage.EN) } returns translator
        }
        var clock = 100L
        val service = MlKitTranslationService(
            languageModelManager = modelManager,
            languageIdentifierClient = identifier,
            translatorFactory = factory,
            defaultDispatcher = dispatcher,
            elapsedMsProvider = {
                val current = clock
                clock += 42L
                current
            },
        )

        val first = service.translate("Hola mundo", SupportedLanguage.ES, SupportedLanguage.EN)
        val second = service.translate("Hola mundo", SupportedLanguage.ES, SupportedLanguage.EN)

        assertTrue(first.isSuccess)
        val value = first.getOrThrow()
        assertEquals("Hello world", value.translatedText)
        assertEquals(SupportedLanguage.ES, value.sourceLanguage)
        assertEquals(SupportedLanguage.EN, value.targetLanguage)
        assertFalse(value.wasAutoDetected)
        assertEquals(42L, value.translationTimeMs)
        assertTrue(second.isSuccess)

        // Translator cached and reused across calls
        verify(exactly = 1) { factory.create(SupportedLanguage.ES, SupportedLanguage.EN) }

        service.close()
        verify(exactly = 1) { translator.close() }
        verify(exactly = 1) { identifier.close() }
    }

    @Test
    fun `translate with auto detection resolves source language`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelManager = mockk<LanguageModelManager> {
            coEvery { getDownloadedLanguages() } returns setOf(SupportedLanguage.ES, SupportedLanguage.FR)
        }
        val identifier = mockk<MlKitLanguageIdentifierClient> {
            coEvery { identifyLanguage("Buenos días") } returns "es-ES"
            every { close() } just runs
        }
        val translator = mockk<MlKitTranslatorClient> {
            coEvery { translate("Buenos días") } returns "Bonjour"
            every { close() } just runs
        }
        val factory = MlKitTranslatorFactory { _, _ -> translator }
        val service = MlKitTranslationService(modelManager, identifier, factory, dispatcher)

        val result = service.translate("Buenos días", null, SupportedLanguage.FR)

        assertTrue(result.isSuccess)
        val value = result.getOrThrow()
        assertEquals("Bonjour", value.translatedText)
        assertEquals(SupportedLanguage.ES, value.sourceLanguage)
        assertTrue(value.wasAutoDetected)
    }

    @Test
    fun `translate returns original text immediately when source equals target`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelManager = mockk<LanguageModelManager>(relaxed = true)
        val identifier = mockk<MlKitLanguageIdentifierClient>(relaxed = true)
        val factory = mockk<MlKitTranslatorFactory>(relaxed = true)
        val service = MlKitTranslationService(modelManager, identifier, factory, dispatcher)

        val result = service.translate("  Hola  ", SupportedLanguage.ES, SupportedLanguage.ES)

        assertTrue(result.isSuccess)
        val value = result.getOrThrow()
        assertEquals("Hola", value.translatedText)
        assertEquals(0L, value.translationTimeMs)
        verify(exactly = 0) { factory.create(any(), any()) }
    }

    @Test
    fun `translate fails with ModelsNotDownloaded listing exact missing languages`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelManager = mockk<LanguageModelManager> {
            coEvery { getDownloadedLanguages() } returns setOf(SupportedLanguage.ES)
        }
        val service = MlKitTranslationService(
            languageModelManager = modelManager,
            languageIdentifierClient = mockk(relaxed = true),
            translatorFactory = mockk(relaxed = true),
            defaultDispatcher = dispatcher,
        )

        val result = service.translate("Hola", SupportedLanguage.ES, SupportedLanguage.JA)

        assertTrue(result.isFailure)
        val error = result.exceptionOrNull() as TranslationException.ModelsNotDownloaded
        assertEquals(setOf(SupportedLanguage.JA), error.missingLanguages)
    }

    @Test
    fun `detectLanguage fails with LanguageNotDetected for und`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val identifier = mockk<MlKitLanguageIdentifierClient> {
            coEvery { identifyLanguage("???") } returns "und"
            every { close() } just runs
        }
        val service = MlKitTranslationService(
            languageModelManager = mockk(relaxed = true),
            languageIdentifierClient = identifier,
            translatorFactory = mockk(relaxed = true),
            defaultDispatcher = dispatcher,
        )

        val result = service.detectLanguage("???")

        assertTrue(result.isFailure)
        assertEquals(TranslationException.LanguageNotDetected, result.exceptionOrNull())
    }

    @Test
    fun `detectLanguage fails with UnsupportedDetectedLanguage for ru`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val identifier = mockk<MlKitLanguageIdentifierClient> {
            coEvery { identifyLanguage("Привет") } returns "ru"
            every { close() } just runs
        }
        val service = MlKitTranslationService(
            languageModelManager = mockk(relaxed = true),
            languageIdentifierClient = identifier,
            translatorFactory = mockk(relaxed = true),
            defaultDispatcher = dispatcher,
        )

        val result = service.detectLanguage("Привет")

        assertTrue(result.isFailure)
        val error = result.exceptionOrNull() as TranslationException.UnsupportedDetectedLanguage
        assertEquals("ru", error.languageTag)
    }
}
