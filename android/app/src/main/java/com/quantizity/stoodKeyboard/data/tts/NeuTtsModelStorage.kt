package com.quantizity.stoodKeyboard.data.tts

import android.content.res.AssetManager
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Abstracción ligera sobre AssetManager para facilitar pruebas unitarias sin Robolectric.
 */
interface NeuTtsAssetSource {
    fun list(path: String): List<String>
    fun open(path: String): InputStream
}

class AndroidAssetSource(private val assetManager: AssetManager) : NeuTtsAssetSource {
    override fun list(path: String): List<String> =
        try {
            assetManager.list(path)?.toList().orEmpty()
        } catch (_: IOException) {
            emptyList()
        }

    override fun open(path: String): InputStream = assetManager.open(path)
}

data class ReferenceVoiceSpec(
    val fileName: String,
    val languageCode: String,
    val transcript: String,
)

data class NeuTtsModelPaths(
    val rootDir: File,
    val backboneFile: File,
    val decoderFile: File,
    val dataDir: File,
    val voicesDir: File,
) {
    fun resolveVoice(languageCode: String): Pair<File, ReferenceVoiceSpec>? {
        val preferred = NeuTtsModelStorage.DEFAULT_VOICES
            .firstOrNull { it.languageCode.equals(languageCode, ignoreCase = true) }
            ?.let { spec ->
                val file = File(voicesDir, spec.fileName)
                if (file.isFile && file.length() > 0L) file to spec else null
            }
        if (preferred != null) return preferred

        return NeuTtsModelStorage.DEFAULT_VOICES.firstNotNullOfOrNull { spec ->
            val file = File(voicesDir, spec.fileName)
            if (file.isFile && file.length() > 0L) file to spec else null
        }
    }
}

sealed interface ModelAssetsResult {
    data class Ready(val paths: NeuTtsModelPaths) : ModelAssetsResult
    data class Missing(
        val expectedDir: File,
        val missingFiles: List<String>,
    ) : ModelAssetsResult
}

/**
 * Localiza, extrae desde assets/neutts/ (si existen en el APK) y valida en filesDir/neutts/
 * los pesos de neutts-mini-1, neutts-data/ y al menos una voz de referencia .mtv.
 */
class NeuTtsModelStorage(
    private val baseFilesDir: File,
    private val assetSource: NeuTtsAssetSource,
) {
    val modelDir: File
        get() = File(baseFilesDir, NEUTTS_DIR_NAME)

    fun ensureAssets(): ModelAssetsResult {
        val targetDir = modelDir
        val backboneFile = File(targetDir, BACKBONE_FILE_NAME)
        val decoderFile = File(targetDir, DECODER_FILE_NAME)
        val dataDir = File(targetDir, DATA_DIR_NAME)
        val voicesDir = File(targetDir, VOICES_DIR_NAME)

        targetDir.mkdirs()

        extractFileIfMissing("$ASSET_ROOT/$BACKBONE_FILE_NAME", backboneFile)
        extractFileIfMissing("$ASSET_ROOT/$DECODER_FILE_NAME", decoderFile)

        if (!isNonEmptyDirectory(dataDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$DATA_DIR_NAME", dataDir)
        }
        val japaneseDir = File(targetDir, JAPANESE_DIR_NAME)
        if (!isNonEmptyDirectory(japaneseDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$JAPANESE_DIR_NAME", japaneseDir)
        }
        if (!hasAnyMtvVoice(voicesDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$VOICES_DIR_NAME", voicesDir)
        }

        val missing = mutableListOf<String>()
        if (!isNonEmptyFile(backboneFile)) missing += BACKBONE_FILE_NAME
        if (!isNonEmptyFile(decoderFile)) missing += DECODER_FILE_NAME
        if (!isNonEmptyDirectory(dataDir)) missing += "$DATA_DIR_NAME/"
        if (!hasAnyMtvVoice(voicesDir)) missing += "$VOICES_DIR_NAME/*.mtv"

        return if (missing.isEmpty()) {
            ModelAssetsResult.Ready(
                NeuTtsModelPaths(
                    rootDir = targetDir,
                    backboneFile = backboneFile,
                    decoderFile = decoderFile,
                    dataDir = dataDir,
                    voicesDir = voicesDir,
                ),
            )
        } else {
            ModelAssetsResult.Missing(
                expectedDir = targetDir,
                missingFiles = missing,
            )
        }
    }

    private fun extractFileIfMissing(assetPath: String, destination: File) {
        if (isNonEmptyFile(destination)) return
        val parent = destination.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()

        try {
            assetSource.open(assetPath).use { input ->
                val temp = File(destination.parentFile, "${destination.name}.tmp")
                temp.outputStream().use { output -> input.copyTo(output) }
                if (destination.exists()) destination.delete()
                if (!temp.renameTo(destination)) {
                    temp.copyTo(destination, overwrite = true)
                    temp.delete()
                }
            }
        } catch (_: IOException) {
            // El fichero puede no estar empaquetado en assets (p. ej. provisto vía adb push).
        }
    }

    private fun extractDirectoryRecursively(assetPath: String, destinationDir: File) {
        val children = assetSource.list(assetPath)
        if (children.isEmpty()) return
        destinationDir.mkdirs()

        for (child in children) {
            val childAssetPath = "$assetPath/$child"
            val childDest = File(destinationDir, child)
            val grandChildren = assetSource.list(childAssetPath)
            if (grandChildren.isNotEmpty()) {
                extractDirectoryRecursively(childAssetPath, childDest)
            } else {
                extractFileIfMissing(childAssetPath, childDest)
            }
        }
    }

    private fun isNonEmptyFile(file: File): Boolean = file.isFile && file.length() > 0L

    private fun isNonEmptyDirectory(dir: File): Boolean =
        dir.isDirectory && dir.listFiles()?.isNotEmpty() == true

    private fun hasAnyMtvVoice(voicesDir: File): Boolean =
        voicesDir.isDirectory && voicesDir.listFiles()
            ?.any { it.isFile && it.extension.equals("mtv", ignoreCase = true) && it.length() > 0L } == true

    companion object {
        const val ASSET_ROOT = "neutts"
        const val NEUTTS_DIR_NAME = "neutts"
        const val BACKBONE_FILE_NAME = "neutts-backbone-q8_0.gguf"
        const val DECODER_FILE_NAME = "neutts-decoder-q8_0.gguf"
        const val DATA_DIR_NAME = "neutts-data"
        const val JAPANESE_DIR_NAME = "japanese"
        const val VOICES_DIR_NAME = "voices"

        val DEFAULT_VOICES: List<ReferenceVoiceSpec> = listOf(
            ReferenceVoiceSpec(
                fileName = "carmen.mtv",
                languageCode = "es",
                transcript = "Un ejemplo es visitar, tomar fotografías",
            ),
            ReferenceVoiceSpec(
                fileName = "amelia.mtv",
                languageCode = "en",
                transcript = "It is part of the National Underground Railroad Network",
            ),
        )
    }
}
