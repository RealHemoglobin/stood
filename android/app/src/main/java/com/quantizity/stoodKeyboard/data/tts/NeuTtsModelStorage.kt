package com.quantizity.stoodKeyboard.data.tts

import android.content.res.AssetManager
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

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
    val displayName: String = fileName.substringBeforeLast('.').replaceFirstChar { it.uppercaseChar() },
)

data class NeuTtsModelPaths(
    val rootDir: File,
    val backboneFile: File,
    val decoderFile: File,
    val dataDir: File,
    val voicesDir: File,
    val encoderFile: File? = null,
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

    data class InsufficientStorage(
        val requiredBytes: Long,
        val availableBytes: Long,
    ) : ModelAssetsResult
}

sealed interface ModelIntegrityResult {
    data class Verified(
        val checkedFilesCount: Int,
        val repairedFiles: List<String> = emptyList(),
    ) : ModelIntegrityResult

    data class InsufficientStorage(
        val requiredBytes: Long,
        val availableBytes: Long,
    ) : ModelIntegrityResult

    data class Failed(
        val message: String,
        val failedFiles: List<String> = emptyList(),
    ) : ModelIntegrityResult
}

/**
 * Localiza, extrae desde assets/neutts/ (si existen en el APK) y valida en filesDir/neutts/
 * los pesos de neutts-mini-1, neutts-data/ y al menos una voz de referencia .mtv.
 * También comprueba espacio libre y valida hashes SHA-256 mediante `SHA256SUMS`.
 */
class NeuTtsModelStorage(
    private val baseFilesDir: File,
    private val assetSource: NeuTtsAssetSource,
    private val storageSpaceChecker: StorageSpaceChecker = object : StorageSpaceChecker {
        override fun getAvailableBytes(): Long = baseFilesDir.usableSpace.takeIf { it > 0L } ?: Long.MAX_VALUE
    },
    private val minExtractionBytes: Long = StorageRequirements.MODEL_EXTRACTION_BYTES,
) {
    val modelDir: File
        get() = File(baseFilesDir, NEUTTS_DIR_NAME)

    fun ensureAssets(verifyChecksums: Boolean = false): ModelAssetsResult {
        val targetDir = modelDir
        val backboneFile = File(targetDir, BACKBONE_FILE_NAME)
        val decoderFile = File(targetDir, DECODER_FILE_NAME)
        val encoderFile = File(targetDir, VOICE_ENCODER_FILE_NAME)
        val dataDir = File(targetDir, DATA_DIR_NAME)
        val japaneseDir = File(targetDir, JAPANESE_DIR_NAME)
        val voicesDir = File(targetDir, VOICES_DIR_NAME)

        val needsLargeExtraction = !isNonEmptyFile(backboneFile) ||
            !isNonEmptyFile(decoderFile) ||
            !isNonEmptyDirectory(dataDir)

        if (needsLargeExtraction) {
            val available = storageSpaceChecker.getAvailableBytes()
            if (available < minExtractionBytes) {
                return ModelAssetsResult.InsufficientStorage(
                    requiredBytes = minExtractionBytes,
                    availableBytes = available,
                )
            }
        }

        targetDir.mkdirs()

        extractFileIfMissing("$ASSET_ROOT/$BACKBONE_FILE_NAME", backboneFile)
        extractFileIfMissing("$ASSET_ROOT/$DECODER_FILE_NAME", decoderFile)
        // El encoder de voz es opcional: no bloquea la carga ni la síntesis con voces ya creadas.
        if (isNonEmptyFile(encoderFile) || storageSpaceChecker.hasEnoughSpace(VOICE_ENCODER_ESTIMATED_BYTES)) {
            extractFileIfMissing("$ASSET_ROOT/$VOICE_ENCODER_FILE_NAME", encoderFile)
        }

        if (!isNonEmptyDirectory(dataDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$DATA_DIR_NAME", dataDir)
        }
        if (!isNonEmptyDirectory(japaneseDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$JAPANESE_DIR_NAME", japaneseDir)
        }
        if (!hasAnyMtvVoice(voicesDir)) {
            extractDirectoryRecursively("$ASSET_ROOT/$VOICES_DIR_NAME", voicesDir)
        }

        if (verifyChecksums) {
            when (val integrity = verifyIntegrity()) {
                is ModelIntegrityResult.InsufficientStorage -> {
                    return ModelAssetsResult.InsufficientStorage(
                        requiredBytes = integrity.requiredBytes,
                        availableBytes = integrity.availableBytes,
                    )
                }
                is ModelIntegrityResult.Failed -> {
                    // Continuamos para reportar los archivos faltantes/dañados abajo.
                }
                is ModelIntegrityResult.Verified -> Unit
            }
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
                    encoderFile = encoderFile.takeIf(::isNonEmptyFile),
                ),
            )
        } else {
            ModelAssetsResult.Missing(
                expectedDir = targetDir,
                missingFiles = missing,
            )
        }
    }

    /**
     * Ejecuta una verificación completa (espacio + extracción + SHA256SUMS) y repara
     * automáticamente los archivos dañados o incompletos si están disponibles en assets/.
     */
    fun repairModelAssets(): ModelAssetsResult = ensureAssets(verifyChecksums = true)

    /**
     * Lee `assets/neutts/SHA256SUMS` y verifica el hash SHA-256 de cada archivo extraído en
     * `filesDir/neutts/`. Si algún archivo está corrupto o falta, intenta re-extraerlo desde assets.
     */
    fun verifyIntegrity(): ModelIntegrityResult {
        val checksums = readChecksums()
        if (checksums.isEmpty()) {
            // Si no hay manifiesto SHA256SUMS en assets, no se puede validar por hash.
            return ModelIntegrityResult.Verified(checkedFilesCount = 0)
        }

        val targetDir = modelDir
        targetDir.mkdirs()

        var checked = 0
        val repaired = mutableListOf<String>()
        val failed = mutableListOf<String>()

        for ((relativePath, expectedHash) in checksums) {
            val file = File(targetDir, relativePath)
            checked++

            val actualHash = if (isNonEmptyFile(file)) computeSha256(file) else null
            if (actualHash != null && actualHash.equals(expectedHash, ignoreCase = true)) {
                continue
            }

            // El archivo falta o no coincide con su SHA-256: comprobar espacio y re-extraer.
            val available = storageSpaceChecker.getAvailableBytes()
            val required = if (relativePath.endsWith(".gguf", ignoreCase = true)) {
                minExtractionBytes
            } else {
                SMALL_REPAIR_MIN_BYTES
            }
            if (available < required) {
                return ModelIntegrityResult.InsufficientStorage(
                    requiredBytes = required,
                    availableBytes = available,
                )
            }

            val reextracted = extractFileForce("$ASSET_ROOT/$relativePath", file)
            if (reextracted && isNonEmptyFile(file)) {
                val repairedHash = computeSha256(file)
                if (repairedHash.equals(expectedHash, ignoreCase = true)) {
                    repaired += relativePath
                } else {
                    failed += relativePath
                }
            } else {
                failed += relativePath
            }
        }

        return if (failed.isEmpty()) {
            ModelIntegrityResult.Verified(
                checkedFilesCount = checked,
                repairedFiles = repaired,
            )
        } else {
            ModelIntegrityResult.Failed(
                message = "No se pudo verificar o reparar: ${failed.joinToString(", ")}.",
                failedFiles = failed,
            )
        }
    }

    /**
     * Comprueba si `neutts-voice-encoder-q8_0.gguf` está presente en filesDir/neutts/
     * (intentando extraerlo de assets si aún no existe).
     */
    fun resolveEncoderFile(): File? {
        val encoderFile = File(modelDir, VOICE_ENCODER_FILE_NAME)
        if (!isNonEmptyFile(encoderFile)) {
            if (storageSpaceChecker.hasEnoughSpace(VOICE_ENCODER_ESTIMATED_BYTES)) {
                extractFileIfMissing("$ASSET_ROOT/$VOICE_ENCODER_FILE_NAME", encoderFile)
            }
        }
        return encoderFile.takeIf(::isNonEmptyFile)
    }

    /**
     * Devuelve las voces de ejemplo integradas presentes en filesDir/neutts/voices/.
     */
    fun listBuiltInVoices(): List<Pair<File, ReferenceVoiceSpec>> {
        val voicesDir = File(modelDir, VOICES_DIR_NAME)
        return DEFAULT_VOICES.mapNotNull { spec ->
            val file = File(voicesDir, spec.fileName)
            if (isNonEmptyFile(file)) file to spec else null
        }
    }

    private fun readChecksums(): Map<String, String> {
        val raw = try {
            assetSource.open("$ASSET_ROOT/$SHA256SUMS_FILE_NAME").use { input ->
                input.bufferedReader().readText()
            }
        } catch (_: IOException) {
            return emptyMap()
        }

        val map = linkedMapOf<String, String>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val match = CHECKSUM_LINE_REGEX.matchEntire(trimmed) ?: continue
            val hash = match.groupValues[1]
            val path = match.groupValues[2].removePrefix("./").removePrefix("*")
            if (path.isNotEmpty() && hash.length == 64) {
                map[path] = hash.lowercase()
            }
        }
        return map
    }

    private fun computeSha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString(separator = "") { "%02x".format(it) }
    } catch (_: IOException) {
        null
    }

    private fun extractFileIfMissing(assetPath: String, destination: File): Boolean {
        if (isNonEmptyFile(destination)) return true
        return extractFileForce(assetPath, destination)
    }

    private fun extractFileForce(assetPath: String, destination: File): Boolean {
        val parent = destination.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()

        val temp = File(destination.parentFile, "${destination.name}.tmp")
        return try {
            assetSource.open(assetPath).use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            if (destination.exists()) destination.delete()
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
            }
            true
        } catch (_: IOException) {
            // El fichero puede no estar empaquetado en assets o fallar por espacio/E/S.
            false
        } finally {
            if (temp.exists()) {
                temp.delete()
            }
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
        const val VOICE_ENCODER_FILE_NAME = "neutts-voice-encoder-q8_0.gguf"
        const val DATA_DIR_NAME = "neutts-data"
        const val JAPANESE_DIR_NAME = "japanese"
        const val VOICES_DIR_NAME = "voices"
        const val SHA256SUMS_FILE_NAME = "SHA256SUMS"

        private const val VOICE_ENCODER_ESTIMATED_BYTES = 55L * 1024L * 1024L
        private const val SMALL_REPAIR_MIN_BYTES = 10L * 1024L * 1024L
        private val CHECKSUM_LINE_REGEX = Regex("^([a-fA-F0-9]{64})\\s+(.+)$")

        val DEFAULT_VOICES: List<ReferenceVoiceSpec> = listOf(
            ReferenceVoiceSpec(
                fileName = "carmen.mtv",
                languageCode = "es",
                transcript = "Un ejemplo es visitar, tomar fotografías",
                displayName = "Carmen",
            ),
            ReferenceVoiceSpec(
                fileName = "amelia.mtv",
                languageCode = "en",
                transcript = "It is part of the National Underground Railroad Network",
                displayName = "Amelia",
            ),
        )
    }
}
