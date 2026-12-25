package com.quantizity.stoodKeyboard.data.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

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
}
