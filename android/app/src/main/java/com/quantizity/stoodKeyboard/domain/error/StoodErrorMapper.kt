package com.quantizity.stoodKeyboard.domain.error

import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.displayNameUiText
import java.io.IOException

enum class ErrorRecoveryAction {
    NONE,
    RETRY,
    OPEN_LANGUAGES,
    OPEN_APP,
    REPAIR_MODEL,
}

data class UserFacingError(
    val message: UiText,
    val action: ErrorRecoveryAction = ErrorRecoveryAction.NONE,
)

/**
 * Mapeador centralizado de errores técnicos (espacio insuficiente, OOM, modelos faltantes,
 * red/Wi-Fi o disco lleno) hacia recursos localizables con una acción de recuperación sugerida.
 */
object StoodErrorMapper {

    fun mapEngineState(state: TtsEngineState): UserFacingError = when (state) {
        is TtsEngineState.MissingAssets -> UserFacingError(
            message = UiText.of(R.string.error_model_missing),
            action = ErrorRecoveryAction.REPAIR_MODEL,
        )
        is TtsEngineState.Error -> when (state.kind) {
            TtsErrorKind.INSUFFICIENT_STORAGE -> {
                val msg = if (state.requiredBytes != null && state.availableBytes != null) {
                    val req = InsufficientStorageException.formatMb(state.requiredBytes)
                    val avail = InsufficientStorageException.formatMb(state.availableBytes)
                    UiText.of(R.string.error_storage_insufficient_detail, avail, req)
                } else {
                    state.message.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                        ?: UiText.of(R.string.error_storage_insufficient_model)
                }
                UserFacingError(message = msg, action = ErrorRecoveryAction.RETRY)
            }
            TtsErrorKind.OUT_OF_MEMORY -> UserFacingError(
                message = UiText.of(R.string.error_out_of_memory),
                action = ErrorRecoveryAction.RETRY,
            )
            TtsErrorKind.CORRUPTED_MODEL -> UserFacingError(
                message = state.message.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                    ?: UiText.of(R.string.error_model_corrupted),
                action = ErrorRecoveryAction.REPAIR_MODEL,
            )
            TtsErrorKind.GENERIC -> UserFacingError(
                message = state.message.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                    ?: UiText.of(R.string.error_engine_start_failed),
                action = ErrorRecoveryAction.RETRY,
            )
        }
        else -> UserFacingError(
            message = UiText.of(R.string.error_engine_not_ready),
            action = ErrorRecoveryAction.OPEN_APP,
        )
    }

    fun mapThrowable(
        error: Throwable,
        requireWifi: Boolean = false,
        defaultMessage: UiText = UiText.of(R.string.error_generic_unexpected),
    ): UserFacingError = when {
        error is InsufficientStorageException -> UserFacingError(
            message = UiText.of(
                R.string.error_storage_insufficient_required,
                InsufficientStorageException.formatMb(error.requiredBytes),
                InsufficientStorageException.formatMb(error.availableBytes),
            ),
            action = ErrorRecoveryAction.RETRY,
        )
        error is OutOfMemoryError -> UserFacingError(
            message = UiText.of(R.string.error_out_of_memory_operation),
            action = ErrorRecoveryAction.RETRY,
        )
        error is TranslationException.ModelsNotDownloaded -> {
            val names = UiText.Joined(error.missingLanguages.map { it.displayNameUiText() })
            UserFacingError(
                message = UiText.of(R.string.error_missing_language_pack, names),
                action = ErrorRecoveryAction.OPEN_LANGUAGES,
            )
        }
        error is TranslationException.EmptyText -> UserFacingError(
            message = UiText.of(R.string.error_empty_text),
            action = ErrorRecoveryAction.NONE,
        )
        error is TranslationException.LanguageNotDetected -> UserFacingError(
            message = UiText.of(R.string.error_language_not_detected),
            action = ErrorRecoveryAction.NONE,
        )
        error is TranslationException.UnsupportedDetectedLanguage -> UserFacingError(
            message = UiText.of(R.string.error_unsupported_detected_language, error.languageTag),
            action = ErrorRecoveryAction.NONE,
        )
        isNoSpaceIoException(error) -> UserFacingError(
            message = UiText.of(R.string.error_no_space_left),
            action = ErrorRecoveryAction.RETRY,
        )
        isNetworkOrWifiMessage(error.message) -> UserFacingError(
            message = if (requireWifi) {
                UiText.of(R.string.error_wifi_unavailable)
            } else {
                UiText.of(R.string.error_network_unavailable)
            },
            action = ErrorRecoveryAction.RETRY,
        )
        else -> UserFacingError(
            message = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                ?: defaultMessage,
            action = ErrorRecoveryAction.RETRY,
        )
    }

    private fun isNoSpaceIoException(error: Throwable): Boolean {
        if (error !is IOException && error.cause !is IOException) return false
        val text = ((error.message ?: "") + " " + (error.cause?.message ?: "")).lowercase()
        return text.contains("enospc") || text.contains("no space left") || text.contains("espacio")
    }

    private fun isNetworkOrWifiMessage(message: String?): Boolean {
        val lower = message?.lowercase().orEmpty()
        return lower.contains("network") ||
            lower.contains("wi-fi") ||
            lower.contains("wifi") ||
            lower.contains("internet") ||
            lower.contains("connect") ||
            lower.contains("offline")
    }
}
