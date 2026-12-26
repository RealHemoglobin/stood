package com.quantizity.stoodKeyboard.domain.error

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StoodErrorMapperTest {

    @Test
    fun `maps InsufficientStorageException with required and available MB`() {
        val error = InsufficientStorageException(
            requiredBytes = 200L * 1024L * 1024L,
            availableBytes = 50L * 1024L * 1024L,
        )

        val mapped = StoodErrorMapper.mapThrowable(error)
        assertEquals(ErrorRecoveryAction.RETRY, mapped.action)
        assertTrue(mapped.message.contains("200"))
        assertTrue(mapped.message.contains("50"))
    }

    @Test
    fun `maps OutOfMemoryError to retryable memory message`() {
        val mapped = StoodErrorMapper.mapThrowable(OutOfMemoryError("heap"))
        assertEquals(ErrorRecoveryAction.RETRY, mapped.action)
        assertTrue(mapped.message.contains("Memoria insuficiente"))
    }

    @Test
    fun `maps ModelsNotDownloaded to OPEN_LANGUAGES action`() {
        val mapped = StoodErrorMapper.mapThrowable(
            TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.FR)),
        )
        assertEquals(ErrorRecoveryAction.OPEN_LANGUAGES, mapped.action)
        assertTrue(mapped.message.contains("Francés"))
    }

    @Test
    fun `maps MissingAssets engine state to REPAIR_MODEL action`() {
        val mapped = StoodErrorMapper.mapEngineState(
            TtsEngineState.MissingAssets("/files/neutts", listOf("backbone.gguf")),
        )
        assertEquals(ErrorRecoveryAction.REPAIR_MODEL, mapped.action)
    }

    @Test
    fun `maps OUT_OF_MEMORY engine error state to RETRY action`() {
        val mapped = StoodErrorMapper.mapEngineState(
            TtsEngineState.Error("OOM", kind = TtsErrorKind.OUT_OF_MEMORY),
        )
        assertEquals(ErrorRecoveryAction.RETRY, mapped.action)
        assertTrue(mapped.message.contains("Memoria insuficiente"))
    }
}
