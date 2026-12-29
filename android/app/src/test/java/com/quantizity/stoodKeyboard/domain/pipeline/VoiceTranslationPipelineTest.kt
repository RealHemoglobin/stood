package com.quantizity.stoodKeyboard.domain.pipeline

import com.quantizity.stoodKeyboard.audio.AudioEncoder
import com.quantizity.stoodKeyboard.audio.AudioFileStorage
import com.quantizity.stoodKeyboard.audio.EncodedAudio
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.translation.TranslationResult
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.domain.tts.SynthesisResult
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceTranslationPipelineTest {

    private val profile = VoiceProfile(
        id = "voice-1",
        name = "Mi voz",
        mtvFilePath = "/tmp/voice.mtv",
        languageCode = "es",
        transcript = "Hola",
        durationMs = 6_000L,
        createdAtEpochMs = 1L,
    )

    @Test
    fun `execute runs translating synthesizing encoding in order and prunes old files`() = runTest {
        val outputFile = File("/tmp/stood_en_1.m4a")
        val pcm = ShortArray(12_000) { 5 }
        val stages = mutableListOf<PipelineStage>()

        val translationService = mockk<TranslationService> {
            coEvery {
                translate("Hola mundo", null, SupportedLanguage.EN)
            } returns Result.success(
                TranslationResult(
                    translatedText = "Hello world",
                    sourceLanguage = SupportedLanguage.ES,
                    targetLanguage = SupportedLanguage.EN,
                    wasAutoDetected = true,
                    translationTimeMs = 120L,
                ),
            )
        }
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
            coEvery {
                synthesize("Hello world", SupportedLanguage.EN, profile.toVoiceReference())
            } returns Result.success(
                SynthesisResult(
                    pcm16 = pcm,
                    sampleRateHz = 24_000,
                    synthesisTimeMs = 80L,
                    audioDurationMs = 500L,
                ),
            )
        }
        val encoder = mockk<AudioEncoder> {
            coEvery { encodePcmToM4a(pcm, 24_000, outputFile) } returns Result.success(
                EncodedAudio(
                    file = outputFile,
                    sizeBytes = 4_096L,
                    durationMs = 500L,
                    mimeType = "audio/mp4",
                    encodingTimeMs = 35L,
                ),
            )
        }
        val storage = mockk<AudioFileStorage>(relaxed = true) {
            every { createOutputFile("en", "Hello world") } returns outputFile
        }

        val pipeline = VoiceTranslationPipeline(translationService, ttsEngine, encoder, storage)
        val result = pipeline.execute(
            text = "  Hola mundo  ",
            sourceLanguage = null,
            targetLanguage = SupportedLanguage.EN,
            voiceProfile = profile,
            onStageChanged = { stages += it },
        )

        assertTrue(result.isSuccess)
        val generated = result.getOrThrow()
        assertEquals(
            listOf(PipelineStage.TRANSLATING, PipelineStage.SYNTHESIZING, PipelineStage.ENCODING),
            stages,
        )
        assertEquals("Hola mundo", generated.originalText)
        assertEquals("Hello world", generated.synthesizedText)
        assertEquals(SupportedLanguage.ES, generated.sourceLanguage)
        assertEquals(SupportedLanguage.EN, generated.targetLanguage)
        assertTrue(generated.wasAutoDetected)
        assertTrue(generated.wasTranslated)
        assertEquals(120L, generated.translationTimeMs)
        assertEquals(80L, generated.synthesisTimeMs)
        assertEquals(35L, generated.encodingTimeMs)
        assertEquals(4_096L, generated.fileSizeBytes)
        verify(exactly = 1) { storage.createOutputFile("en", "Hello world") }
        verify(exactly = 1) { storage.pruneOldFiles(excludeFile = outputFile) }
    }

    @Test
    fun `execute skips translation when source and target languages match`() = runTest {
        val outputFile = File("/tmp/stood_es_1.m4a")
        val pcm = ShortArray(240) { 1 }
        val stages = mutableListOf<PipelineStage>()

        val translationService = mockk<TranslationService>()
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
            coEvery {
                synthesize("Hola directo", SupportedLanguage.ES, profile.toVoiceReference())
            } returns Result.success(SynthesisResult(pcm, 24_000, 40L, 100L))
        }
        val encoder = mockk<AudioEncoder> {
            coEvery { encodePcmToM4a(pcm, 24_000, outputFile) } returns Result.success(
                EncodedAudio(outputFile, 2_048L, 100L, "audio/mp4", 15L),
            )
        }
        val storage = mockk<AudioFileStorage>(relaxed = true) {
            every { createOutputFile("es", "Hola directo") } returns outputFile
        }

        val pipeline = VoiceTranslationPipeline(translationService, ttsEngine, encoder, storage)
        val result = pipeline.execute(
            text = "Hola directo",
            sourceLanguage = SupportedLanguage.ES,
            targetLanguage = SupportedLanguage.ES,
            voiceProfile = profile,
            onStageChanged = { stages += it },
        )

        assertTrue(result.isSuccess)
        val generated = result.getOrThrow()
        assertFalse(generated.wasTranslated)
        assertFalse(generated.wasAutoDetected)
        assertEquals(0L, generated.translationTimeMs)
        assertEquals(listOf(PipelineStage.SYNTHESIZING, PipelineStage.ENCODING), stages)
        verify(exactly = 1) { storage.createOutputFile("es", "Hola directo") }
        coVerify(exactly = 0) { translationService.translate(any(), any(), any()) }
    }

    @Test
    fun `execute propagates ModelsNotDownloaded without invoking TTS or encoder`() = runTest {
        val missingError = TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.JA))
        val translationService = mockk<TranslationService> {
            coEvery { translate(any(), any(), any()) } returns Result.failure(missingError)
        }
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        }
        val encoder = mockk<AudioEncoder>()
        val storage = mockk<AudioFileStorage>(relaxed = true)

        val pipeline = VoiceTranslationPipeline(translationService, ttsEngine, encoder, storage)
        val result = pipeline.execute(
            text = "Hola",
            sourceLanguage = SupportedLanguage.ES,
            targetLanguage = SupportedLanguage.JA,
            voiceProfile = null,
        )

        assertTrue(result.isFailure)
        assertEquals(missingError, result.exceptionOrNull())
        coVerify(exactly = 0) { ttsEngine.synthesize(any(), any(), any()) }
        coVerify(exactly = 0) { encoder.encodePcmToM4a(any(), any(), any()) }
    }

    @Test
    fun `execute deletes partial file when encoding fails`() = runTest {
        val outputFile = File("/tmp/stood_en_partial.m4a")
        val pcm = ShortArray(240) { 1 }
        val translationService = mockk<TranslationService> {
            coEvery { translate("Hola", SupportedLanguage.ES, SupportedLanguage.EN) } returns Result.success(
                TranslationResult("Hello", SupportedLanguage.ES, SupportedLanguage.EN, false, 10L),
            )
        }
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
            coEvery { synthesize("Hello", SupportedLanguage.EN, null) } returns Result.success(
                SynthesisResult(pcm, 24_000, 30L, 100L),
            )
        }
        val encoder = mockk<AudioEncoder> {
            coEvery { encodePcmToM4a(pcm, 24_000, outputFile) } returns Result.failure(
                IllegalStateException("Codec failed"),
            )
        }
        val storage = mockk<AudioFileStorage>(relaxed = true) {
            every { createOutputFile("en", "Hello") } returns outputFile
        }

        val pipeline = VoiceTranslationPipeline(translationService, ttsEngine, encoder, storage)
        val result = pipeline.execute(
            text = "Hola",
            sourceLanguage = SupportedLanguage.ES,
            targetLanguage = SupportedLanguage.EN,
            voiceProfile = null,
        )

        assertTrue(result.isFailure)
        verify(exactly = 1) { storage.deleteFile(outputFile) }
        verify(exactly = 0) { storage.pruneOldFiles(any()) }
    }

    @Test
    fun `execute deletes partial file and rethrows CancellationException when cancelled during encoding`() = runTest {
        val outputFile = File("/tmp/stood_en_cancel.m4a")
        val pcm = ShortArray(240) { 1 }
        val translationService = mockk<TranslationService>()
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
            coEvery { synthesize("Hola", SupportedLanguage.ES, null) } returns Result.success(
                SynthesisResult(pcm, 24_000, 30L, 100L),
            )
        }
        val encoder = mockk<AudioEncoder> {
            coEvery { encodePcmToM4a(pcm, 24_000, outputFile) } throws CancellationException("cancelled")
        }
        val storage = mockk<AudioFileStorage>(relaxed = true) {
            every { createOutputFile("es", "Hola") } returns outputFile
        }

        val pipeline = VoiceTranslationPipeline(translationService, ttsEngine, encoder, storage)

        assertThrows<CancellationException> {
            pipeline.execute(
                text = "Hola",
                sourceLanguage = SupportedLanguage.ES,
                targetLanguage = SupportedLanguage.ES,
                voiceProfile = null,
            )
        }
        verify(exactly = 1) { storage.deleteFile(outputFile) }
    }
}
