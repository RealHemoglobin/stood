package com.quantizity.stoodKeyboard.audio

import java.io.File
import java.util.Locale

/**
 * Contrato de gestión de archivos temporales de audio (.m4a) listos para compartir.
 */
interface AudioFileStorage {
    fun createOutputFile(targetLanguageCode: String): File
    fun pruneOldFiles(excludeFile: File? = null)
    fun deleteFile(file: File): Boolean
}

/**
 * Almacena archivos `.m4a` en `cacheDir/shared_audio/` y mantiene un límite acotado
 * para no romper envíos en curso hacia apps de terceros ni acumular archivos obsoletos.
 */
class SharedAudioStorage(
    baseCacheDir: File,
    private val maxRetainedFiles: Int = DEFAULT_MAX_RETAINED_FILES,
    private val maxFileAgeMs: Long = DEFAULT_MAX_FILE_AGE_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : AudioFileStorage {

    init {
        require(maxRetainedFiles >= 1) { "maxRetainedFiles debe ser >= 1." }
        require(maxFileAgeMs >= 0L) { "maxFileAgeMs debe ser >= 0." }
    }

    val sharedDir: File = File(baseCacheDir, SHARED_DIR_NAME)

    override fun createOutputFile(targetLanguageCode: String): File {
        if (!sharedDir.exists()) {
            sharedDir.mkdirs()
        }
        val safeLang = targetLanguageCode
            .lowercase(Locale.US)
            .filter { it.isLetterOrDigit() }
            .ifEmpty { "audio" }
        val timestamp = clockMs()
        var candidate = File(sharedDir, "stood_${safeLang}_${timestamp}.$M4A_EXTENSION")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(sharedDir, "stood_${safeLang}_${timestamp}_${suffix}.$M4A_EXTENSION")
            suffix++
        }
        return candidate
    }

    override fun pruneOldFiles(excludeFile: File?) {
        if (!sharedDir.exists()) return
        val now = clockMs()
        val excludedPath = excludeFile?.canonicalPath

        val files = sharedDir.listFiles()
            ?.filter { it.isFile && it.extension.equals(M4A_EXTENSION, ignoreCase = true) }
            .orEmpty()

        val sortedNewestFirst = files.sortedWith(
            compareByDescending<File> { it.lastModified() }
                .thenByDescending { it.name },
        )

        var retainedCount = 0
        for (file in sortedNewestFirst) {
            val isExcluded = excludedPath != null && runCatching {
                file.canonicalPath == excludedPath
            }.getOrDefault(false)
            if (isExcluded) {
                retainedCount++
                continue
            }

            val ageMs = (now - file.lastModified()).coerceAtLeast(0L)
            val isExpired = ageMs > maxFileAgeMs
            val exceedsLimit = retainedCount >= maxRetainedFiles

            if (isExpired || exceedsLimit) {
                file.delete()
            } else {
                retainedCount++
            }
        }
    }

    override fun deleteFile(file: File): Boolean =
        if (file.exists()) file.delete() else false

    companion object {
        const val SHARED_DIR_NAME = "shared_audio"
        const val M4A_EXTENSION = "m4a"
        const val DEFAULT_MAX_RETAINED_FILES = 5
        const val DEFAULT_MAX_FILE_AGE_MS = 24L * 60L * 60L * 1_000L
    }
}
