package com.quantizity.stoodKeyboard.domain.error

import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import com.quantizity.stoodKeyboard.ui.common.UiText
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
        val msg = mapped.message as UiText.StringResource
        assertEquals(R.string.error_storage_insufficient_required, msg.resId)
        assertTrue(msg.args.any { it.toString().contains("200") })
        assertTrue(msg.args.any { it.toString().contains("50") })
    }

    @Test
    fun `maps OutOfMemoryError to retryable memory message`() {
        val mapped = StoodErrorMapper.mapThrowable(OutOfMemoryError("heap"))
        assertEquals(ErrorRecoveryAction.RETRY, mapped.action)
        assertEquals(UiText.of(R.string.error_out_of_memory_operation), mapped.message)
    }

    @Test
    fun `maps ModelsNotDownloaded to OPEN_LANGUAGES action`() {
        val mapped = StoodErrorMapper.mapThrowable(
            TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.FR)),
        )
        assertEquals(ErrorRecoveryAction.OPEN_LANGUAGES, mapped.action)
        val msg = mapped.message as UiText.StringResource
        assertEquals(R.string.error_missing_language_pack, msg.resId)
        val joined = msg.args.first() as UiText.Joined
        assertEquals(listOf(UiText.of(R.string.lang_name_fr)), joined.items)
    }

    @Test
    fun `maps MissingAssets engine state to REPAIR_MODEL action`() {
        val mapped = StoodErrorMapper.mapEngineState(
            TtsEngineState.MissingAssets("/files/neutts", listOf("backbone.gguf")),
        )
        assertEquals(ErrorRecoveryAction.REPAIR_MODEL, mapped.action)
        assertEquals(UiText.of(R.string.error_model_missing), mapped.message)
    }

    @Test
    fun `maps OUT_OF_MEMORY engine error state to RETRY action`() {
        val mapped = StoodErrorMapper.mapEngineState(
            TtsEngineState.Error("OOM", kind = TtsErrorKind.OUT_OF_MEMORY),
        )
        assertEquals(ErrorRecoveryAction.RETRY, mapped.action)
        assertEquals(UiText.of(R.string.error_out_of_memory), mapped.message)
    }
}
