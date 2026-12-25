package com.quantizity.stoodKeyboard.data.tts

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class NeuTtsEngineTest {

    private fun fakePaths(): NeuTtsModelPaths {
        val root = File("/tmp/stood-test-neutts")
        val voices = File(root, "voices").apply { mkdirs() }
        val esVoice = File(voices, "carmen.mtv").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        esVoice.deleteOnExit()
        voices.deleteOnExit()
        root.deleteOnExit()
        return NeuTtsModelPaths(
            rootDir = root,
            backboneFile = File(root, NeuTtsModelStorage.BACKBONE_FILE_NAME),
            decoderFile = File(root, NeuTtsModelStorage.DECODER_FILE_NAME),
            dataDir = File(root, "neutts-data"),
            voicesDir = voices,
        )
    }

    @Test
    fun `initialize transitions to MissingAssets when storage reports missing files`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = mockk<NeuTtsModelStorage>()
        every { storage.ensureAssets() } returns ModelAssetsResult.Missing(
            expectedDir = File("/files/neutts"),
            missingFiles = listOf("neutts-backbone-q8_0.gguf"),
        )

        val engine = NeuTtsEngine(
            modelStorage = storage,
            bridgeFactory = { mockk(relaxed = true) },
            ioDispatcher = dispatcher,
            computeDispatcher = dispatcher,
        )

        engine.initialize()
        val state = engine.state.value
        assertTrue(state is TtsEngineState.MissingAssets)
        assertEquals(listOf("neutts-backbone-q8_0.gguf"), (state as TtsEngineState.MissingAssets).missingFiles)
    }

    @Test
    fun `initialize, synthesize and release manage native handle and measure latency`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = mockk<NeuTtsModelStorage>()
        val bridge = mockk<NeuTtsNativeBridge>()
        val paths = fakePaths()
        var currentNano = 1_000_000_000L

        every { storage.ensureAssets() } returns ModelAssetsResult.Ready(paths)
        every {
            bridge.create(
                backbonePath = paths.backboneFile.absolutePath,
                decoderPath = paths.decoderFile.absolutePath,
                dataDir = paths.dataDir.absolutePath,
                threads = 2,
            )
        } returns 42L
        every { bridge.openVoice(42L, any(), any(), "es") } just runs
        every { bridge.synthesize(42L, "Hola mundo", "es") } answers {
            currentNano += 125_000_000L
            ShortArray(24_000) { 100 }
        }
        every { bridge.getSampleRate(42L) } returns 24_000
        every { bridge.destroy(42L) } just runs

        val engine = NeuTtsEngine(
            modelStorage = storage,
            bridgeFactory = { bridge },
            ioDispatcher = dispatcher,
            computeDispatcher = dispatcher,
            nanoTimeProvider = { currentNano },
            threadCount = 2,
        )

        engine.initialize()
        assertEquals(TtsEngineState.Ready, engine.state.value)

        val result = engine.synthesize("Hola mundo", SupportedLanguage.ES)
        assertTrue(result.isSuccess)
        val synthesis = result.getOrThrow()
        assertEquals(125L, synthesis.synthesisTimeMs)
        assertEquals(1_000L, synthesis.audioDurationMs)
        assertEquals(24_000, synthesis.sampleRateHz)
        assertEquals(24_000, synthesis.pcm16.size)
        assertEquals(TtsEngineState.Ready, engine.state.value)

        engine.release()
        assertEquals(TtsEngineState.Uninitialized, engine.state.value)
        verify(exactly = 1) { bridge.destroy(42L) }
    }

    @Test
    fun `initialize transitions to Error when native create throws`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = mockk<NeuTtsModelStorage>()
        val bridge = mockk<NeuTtsNativeBridge>()
        val paths = fakePaths()

        every { storage.ensureAssets() } returns ModelAssetsResult.Ready(paths)
        every { bridge.create(any(), any(), any(), any()) } throws IllegalStateException("modelo corrupto")

        val engine = NeuTtsEngine(
            modelStorage = storage,
            bridgeFactory = { bridge },
            ioDispatcher = dispatcher,
            computeDispatcher = dispatcher,
        )

        engine.initialize()
        val state = engine.state.value
        assertTrue(state is TtsEngineState.Error)
        assertEquals("modelo corrupto", (state as TtsEngineState.Error).message)
    }
}
