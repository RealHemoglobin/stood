package com.quantizity.stoodKeyboard.domain.error

import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import java.io.IOException

enum class ErrorRecoveryAction {
    NONE,
    RETRY,
    OPEN_LANGUAGES,
    OPEN_APP,
    REPAIR_MODEL,
}

data class UserFacingError(
    val message: String,
    val action: ErrorRecoveryAction = ErrorRecoveryAction.NONE,
)

/**
 * Mapeador centralizado de errores técnicos (espacio insuficiente, OOM, modelos faltantes,
 * red/Wi-Fi o disco lleno) hacia mensajes claros en español con una acción de recuperación sugerida.
 */
object StoodErrorMapper {

    fun mapEngineState(state: TtsEngineState): UserFacingError = when (state) {
        is TtsEngineState.MissingAssets -> UserFacingError(
            message = "Faltan archivos del modelo de voz. Verifica o repara el modelo desde Ajustes.",
            action = ErrorRecoveryAction.REPAIR_MODEL,
        )
        is TtsEngineState.Error -> when (state.kind) {
            TtsErrorKind.INSUFFICIENT_STORAGE -> {
                val msg = if (state.requiredBytes != null && state.availableBytes != null) {
                    val req = InsufficientStorageException.formatMb(state.requiredBytes)
                    val avail = InsufficientStorageException.formatMb(state.availableBytes)
                    "Espacio insuficiente ($avail MB libres de $req MB requeridos). Libera almacenamiento e inténtalo de nuevo."
                } else {
                    state.message.ifBlank { "Espacio insuficiente para preparar el modelo de voz." }
                }
                UserFacingError(message = msg, action = ErrorRecoveryAction.RETRY)
            }
            TtsErrorKind.OUT_OF_MEMORY -> UserFacingError(
                message = "Memoria insuficiente. Se liberó el motor de voz para recuperar recursos; pulsa Reintentar.",
                action = ErrorRecoveryAction.RETRY,
            )
            TtsErrorKind.CORRUPTED_MODEL -> UserFacingError(
                message = state.message.ifBlank {
                    "Los archivos del modelo parecen dañados. Verifica o repara el modelo."
                },
                action = ErrorRecoveryAction.REPAIR_MODEL,
            )
            TtsErrorKind.GENERIC -> UserFacingError(
                message = state.message.ifBlank { "No se pudo iniciar el motor de voz." },
                action = ErrorRecoveryAction.RETRY,
            )
        }
        else -> UserFacingError(
            message = "El motor de voz aún no está listo.",
            action = ErrorRecoveryAction.OPEN_APP,
        )
    }

    fun mapThrowable(
        error: Throwable,
        requireWifi: Boolean = false,
        defaultMessage: String = "Ha ocurrido un error inesperado.",
    ): UserFacingError = when {
        error is InsufficientStorageException -> UserFacingError(
            message = "Espacio insuficiente: se necesitan ${InsufficientStorageException.formatMb(error.requiredBytes)} MB " +
                "y hay ${InsufficientStorageException.formatMb(error.availableBytes)} MB libres. Libera espacio e inténtalo de nuevo.",
            action = ErrorRecoveryAction.RETRY,
        )
        error is OutOfMemoryError -> UserFacingError(
            message = "Memoria insuficiente para completar la operación. Se liberó el motor de voz; inténtalo de nuevo.",
            action = ErrorRecoveryAction.RETRY,
        )
        error is TranslationException.ModelsNotDownloaded -> {
            val names = error.missingLanguages.joinToString(", ") { it.displayNameEs }
            UserFacingError(
                message = "Falta descargar el paquete de idioma ($names) para traducir offline.",
                action = ErrorRecoveryAction.OPEN_LANGUAGES,
            )
        }
        error is TranslationException.EmptyText -> UserFacingError(
            message = "Escribe un texto antes de continuar.",
            action = ErrorRecoveryAction.NONE,
        )
        error is TranslationException.LanguageNotDetected -> UserFacingError(
            message = "No se pudo detectar el idioma. Selecciona el idioma origen manualmente.",
            action = ErrorRecoveryAction.NONE,
        )
        error is TranslationException.UnsupportedDetectedLanguage -> UserFacingError(
            message = "Idioma detectado no soportado (${error.languageTag}).",
            action = ErrorRecoveryAction.NONE,
        )
        isNoSpaceIoException(error) -> UserFacingError(
            message = "No queda espacio suficiente en el almacenamiento interno. Libera espacio e inténtalo de nuevo.",
            action = ErrorRecoveryAction.RETRY,
        )
        isNetworkOrWifiMessage(error.message) -> UserFacingError(
            message = if (requireWifi) {
                "Sin conexión Wi-Fi disponible. Conéctate a Wi-Fi o activa la descarga con datos móviles."
            } else {
                "No se pudo conectar para descargar el paquete. Comprueba tu conexión a internet."
            },
            action = ErrorRecoveryAction.RETRY,
        )
        else -> UserFacingError(
            message = error.message?.takeIf { it.isNotBlank() } ?: defaultMessage,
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
