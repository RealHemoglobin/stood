package com.quantizity.stoodKeyboard.audio

import java.io.File

/**
 * Contrato de gestión de archivos temporales de audio (.m4a) listos para compartir.
 */
interface AudioFileStorage {
    fun createOutputFile(
        targetLanguageCode: String,
        suggestedText: String = "",
    ): File
    fun pruneOldFiles(excludeFile: File? = null)
    fun deleteFile(file: File): Boolean
}

/**
 * Almacena archivos `.m4a` en `cacheDir/shared_audio/` con nombres legibles derivados
 * del texto sintetizado y mantiene un límite acotado para no romper envíos en curso
 * hacia apps de terceros ni acumular archivos obsoletos.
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

    override fun createOutputFile(
        targetLanguageCode: String,
        suggestedText: String,
    ): File {
        if (!sharedDir.exists()) {
            sharedDir.mkdirs()
        }
        val baseName = buildFriendlyBaseName(suggestedText)
        var candidate = File(sharedDir, "$baseName.$M4A_EXTENSION")
        var suffix = 2
        while (candidate.exists()) {
            candidate = File(sharedDir, "$baseName ($suffix).$M4A_EXTENSION")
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
        const val FALLBACK_BASE_NAME = "Audio"
        const val DEFAULT_MAX_FILENAME_LENGTH = 40
        const val DEFAULT_MAX_RETAINED_FILES = 5
        const val DEFAULT_MAX_FILE_AGE_MS = 24L * 60L * 60L * 1_000L

        private val FORBIDDEN_FILENAME_CHARS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

        /**
         * Deriva un nombre de archivo legible y seguro a partir del inicio de [text],
         * conservando letras/dígitos Unicode y espacios simples, sin cortar palabras
         * cuando sea posible y devolviendo [FALLBACK_BASE_NAME] si no queda contenido válido.
         */
        fun buildFriendlyBaseName(
            text: String,
            maxLength: Int = DEFAULT_MAX_FILENAME_LENGTH,
        ): String {
            require(maxLength >= 1) { "maxLength debe ser >= 1." }

            val cleanedBuilder = StringBuilder(text.length)
            for (ch in text.trim()) {
                when {
                    ch.isLetterOrDigit() || ch.category == CharCategory.NON_SPACING_MARK -> {
                        cleanedBuilder.append(ch)
                    }
                    ch == '-' -> {
                        cleanedBuilder.append(ch)
                    }
                    ch.isISOControl() || ch.isWhitespace() || ch in FORBIDDEN_FILENAME_CHARS -> {
                        cleanedBuilder.append(' ')
                    }
                    else -> {
                        cleanedBuilder.append(' ')
                    }
                }
            }

            val normalized = cleanedBuilder
                .toString()
                .split(' ')
                .mapNotNull { rawToken ->
                    val token = rawToken
                        .replace(Regex("-+"), "-")
                        .trim('-')
                    token.takeIf { part -> part.any(Char::isLetterOrDigit) }
                }
                .joinToString(" ")

            if (normalized.isEmpty()) {
                return FALLBACK_BASE_NAME
            }

            val truncated = if (normalized.length <= maxLength) {
                normalized
            } else {
                val slice = normalized.substring(0, maxLength)
                val endsAtWordBoundary = normalized[maxLength] == ' '
                val lastSpace = slice.lastIndexOf(' ')
                val candidate = if (!endsAtWordBoundary && lastSpace > 0) {
                    slice.substring(0, lastSpace)
                } else {
                    slice
                }
                val withoutTrailingHighSurrogate = if (candidate.isNotEmpty() && candidate.last().isHighSurrogate()) {
                    candidate.dropLast(1)
                } else {
                    candidate
                }
                withoutTrailingHighSurrogate.trimEnd(' ', '-')
            }

            return if (truncated.any(Char::isLetterOrDigit)) truncated else FALLBACK_BASE_NAME
        }
    }
}
