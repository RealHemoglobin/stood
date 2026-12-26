package com.quantizity.stoodKeyboard.domain.storage

import java.util.Locale

/**
 * Se lanza cuando el almacenamiento interno disponible es inferior al mínimo requerido
 * para una operación (extracción del modelo, descarga de idioma, grabación o síntesis).
 */
class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long,
    message: String? = null,
) : Exception(
    message ?: "Espacio insuficiente: se requieren ${formatMb(requiredBytes)} MB y hay ${formatMb(availableBytes)} MB disponibles.",
) {
    companion object {
        fun formatMb(bytes: Long): String {
            val mb = (bytes.coerceAtLeast(0L).toDouble()) / (1024.0 * 1024.0)
            return if (mb >= 10.0) {
                String.format(Locale.US, "%.0f", mb)
            } else {
                String.format(Locale.US, "%.1f", mb)
            }
        }
    }
}

/**
 * Umbrales mínimos de espacio libre recomendados por operación.
 */
object StorageRequirements {
    const val MODEL_EXTRACTION_BYTES: Long = 200L * 1024L * 1024L
    const val LANGUAGE_MODEL_DOWNLOAD_BYTES: Long = 60L * 1024L * 1024L
    const val VOICE_RECORDING_BYTES: Long = 25L * 1024L * 1024L
    const val AUDIO_GENERATION_BYTES: Long = 25L * 1024L * 1024L
}

/**
 * Contrato desacoplado y testeable para consultar el espacio libre en disco.
 */
interface StorageSpaceChecker {
    fun getAvailableBytes(): Long

    fun hasEnoughSpace(requiredBytes: Long): Boolean = getAvailableBytes() >= requiredBytes

    fun ensureSpace(requiredBytes: Long) {
        val available = getAvailableBytes()
        if (available < requiredBytes) {
            throw InsufficientStorageException(
                requiredBytes = requiredBytes,
                availableBytes = available,
            )
        }
    }
}
