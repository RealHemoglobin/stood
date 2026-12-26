package com.quantizity.stoodKeyboard.data.tts

import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class NeuTtsModelStorageTest {

    @TempDir
    lateinit var tempDir: File

    private class FakeAssetSource(
        private val files: Map<String, ByteArray> = emptyMap(),
        private val listings: Map<String, List<String>> = emptyMap(),
    ) : NeuTtsAssetSource {
        override fun list(path: String): List<String> = listings[path].orEmpty()

        override fun open(path: String): InputStream =
            files[path]?.let { ByteArrayInputStream(it) }
                ?: throw IOException("Asset not found: $path")
    }

    @Test
    fun `returns Missing when files are absent in filesDir and assets`() {
        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = FakeAssetSource(),
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.Missing)
        val missing = result as ModelAssetsResult.Missing
        assertEquals(File(tempDir, "neutts").absolutePath, missing.expectedDir.absolutePath)
        assertTrue(missing.missingFiles.contains(NeuTtsModelStorage.BACKBONE_FILE_NAME))
        assertTrue(missing.missingFiles.contains(NeuTtsModelStorage.DECODER_FILE_NAME))
        assertTrue(missing.missingFiles.contains("neutts-data/"))
        assertTrue(missing.missingFiles.contains("voices/*.mtv"))
    }

    @Test
    fun `returns Ready when all required files already exist in filesDir`() {
        val neuttsDir = File(tempDir, "neutts").apply { mkdirs() }
        File(neuttsDir, NeuTtsModelStorage.BACKBONE_FILE_NAME).writeBytes(byteArrayOf(1, 2, 3))
        File(neuttsDir, NeuTtsModelStorage.DECODER_FILE_NAME).writeBytes(byteArrayOf(4, 5, 6))
        File(neuttsDir, "neutts-data").apply { mkdirs() }.let {
            File(it, "words.txt").writeText("hola")
        }
        File(neuttsDir, "voices").apply { mkdirs() }.let {
            File(it, "carmen.mtv").writeBytes(byteArrayOf(7, 8))
        }

        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = FakeAssetSource(),
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.Ready)
        val paths = (result as ModelAssetsResult.Ready).paths
        assertEquals("carmen.mtv", paths.resolveVoice("es")?.first?.name)
    }

    @Test
    fun `extracts missing assets from asset source into filesDir`() {
        val assetSource = FakeAssetSource(
            files = mapOf(
                "neutts/${NeuTtsModelStorage.BACKBONE_FILE_NAME}" to byteArrayOf(10, 20),
                "neutts/${NeuTtsModelStorage.DECODER_FILE_NAME}" to byteArrayOf(30, 40),
                "neutts/neutts-data/sub/table.bin" to byteArrayOf(50),
                "neutts/voices/carmen.mtv" to byteArrayOf(60, 70),
            ),
            listings = mapOf(
                "neutts/neutts-data" to listOf("sub"),
                "neutts/neutts-data/sub" to listOf("table.bin"),
                "neutts/voices" to listOf("carmen.mtv"),
            ),
        )

        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = assetSource,
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.Ready)
        val paths = (result as ModelAssetsResult.Ready).paths
        assertTrue(paths.backboneFile.isFile && paths.backboneFile.length() == 2L)
        assertTrue(paths.decoderFile.isFile && paths.decoderFile.length() == 2L)
        assertTrue(File(paths.dataDir, "sub/table.bin").isFile)
        assertTrue(File(paths.voicesDir, "carmen.mtv").isFile)
        assertEquals(null, paths.encoderFile)
    }

    @Test
    fun `extracts optional voice encoder when available in assets`() {
        val assetSource = FakeAssetSource(
            files = mapOf(
                "neutts/${NeuTtsModelStorage.BACKBONE_FILE_NAME}" to byteArrayOf(10, 20),
                "neutts/${NeuTtsModelStorage.DECODER_FILE_NAME}" to byteArrayOf(30, 40),
                "neutts/${NeuTtsModelStorage.VOICE_ENCODER_FILE_NAME}" to byteArrayOf(90, 91, 92),
                "neutts/neutts-data/sub/table.bin" to byteArrayOf(50),
                "neutts/voices/carmen.mtv" to byteArrayOf(60, 70),
            ),
            listings = mapOf(
                "neutts/neutts-data" to listOf("sub"),
                "neutts/neutts-data/sub" to listOf("table.bin"),
                "neutts/voices" to listOf("carmen.mtv"),
            ),
        )

        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = assetSource,
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.Ready)
        val paths = (result as ModelAssetsResult.Ready).paths
        assertTrue(paths.encoderFile?.isFile == true)
        assertEquals(3L, paths.encoderFile?.length())
        assertEquals(paths.encoderFile?.absolutePath, storage.resolveEncoderFile()?.absolutePath)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun `returns InsufficientStorage when free space is below threshold`() {
        val lowSpaceChecker = object : StorageSpaceChecker {
            override fun getAvailableBytes(): Long = 50L * 1024L * 1024L
        }
        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = FakeAssetSource(),
            storageSpaceChecker = lowSpaceChecker,
            minExtractionBytes = 200L * 1024L * 1024L,
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.InsufficientStorage)
        val insufficient = result as ModelAssetsResult.InsufficientStorage
        assertEquals(200L * 1024L * 1024L, insufficient.requiredBytes)
        assertEquals(50L * 1024L * 1024L, insufficient.availableBytes)
    }

    @Test
    fun `verifyIntegrity validates SHA256SUMS and repairs corrupted file`() {
        val goodBackbone = byteArrayOf(1, 2, 3, 4, 5)
        val goodDecoder = byteArrayOf(9, 8, 7, 6)
        val checksums = buildString {
            appendLine("${sha256(goodBackbone)}  ${NeuTtsModelStorage.BACKBONE_FILE_NAME}")
            appendLine("${sha256(goodDecoder)}  ${NeuTtsModelStorage.DECODER_FILE_NAME}")
        }.toByteArray()

        val neuttsDir = File(tempDir, "neutts").apply { mkdirs() }
        // Corrupt backbone, valid decoder
        File(neuttsDir, NeuTtsModelStorage.BACKBONE_FILE_NAME).writeBytes(byteArrayOf(0, 0, 0))
        File(neuttsDir, NeuTtsModelStorage.DECODER_FILE_NAME).writeBytes(goodDecoder)

        val assetSource = FakeAssetSource(
            files = mapOf(
                "neutts/${NeuTtsModelStorage.SHA256SUMS_FILE_NAME}" to checksums,
                "neutts/${NeuTtsModelStorage.BACKBONE_FILE_NAME}" to goodBackbone,
                "neutts/${NeuTtsModelStorage.DECODER_FILE_NAME}" to goodDecoder,
            ),
        )
        val generousSpace = object : StorageSpaceChecker {
            override fun getAvailableBytes(): Long = 1024L * 1024L * 1024L
        }

        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = assetSource,
            storageSpaceChecker = generousSpace,
        )

        val integrity = storage.verifyIntegrity()
        assertTrue(integrity is ModelIntegrityResult.Verified)
        val verified = integrity as ModelIntegrityResult.Verified
        assertEquals(2, verified.checkedFilesCount)
        assertEquals(listOf(NeuTtsModelStorage.BACKBONE_FILE_NAME), verified.repairedFiles)
        assertEquals(
            goodBackbone.toList(),
            File(neuttsDir, NeuTtsModelStorage.BACKBONE_FILE_NAME).readBytes().toList(),
        )
        assertFalse(File(neuttsDir, "${NeuTtsModelStorage.BACKBONE_FILE_NAME}.tmp").exists())
    }

    @Test
    fun `cleans up tmp file when asset stream fails with IOException`() {
        val failingSource = object : NeuTtsAssetSource {
            override fun list(path: String): List<String> = emptyList()
            override fun open(path: String): InputStream = object : InputStream() {
                private var count = 0
                override fun read(): Int {
                    if (count++ < 4) return 42
                    throw IOException("No space left on device (ENOSPC)")
                }
            }
        }
        val generousSpace = object : StorageSpaceChecker {
            override fun getAvailableBytes(): Long = 1024L * 1024L * 1024L
        }

        val storage = NeuTtsModelStorage(
            baseFilesDir = tempDir,
            assetSource = failingSource,
            storageSpaceChecker = generousSpace,
        )

        val result = storage.ensureAssets()
        assertTrue(result is ModelAssetsResult.Missing)
        val neuttsDir = File(tempDir, "neutts")
        val tmpFiles = neuttsDir.listFiles()?.filter { it.name.endsWith(".tmp") }.orEmpty()
        assertTrue(tmpFiles.isEmpty())
    }
}
