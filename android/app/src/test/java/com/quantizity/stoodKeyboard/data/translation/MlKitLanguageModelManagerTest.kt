package com.quantizity.stoodKeyboard.data.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalCoroutinesApi::class)
class MlKitLanguageModelManagerTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `refreshDownloadedModels updates packs and calculates storage`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val modelDir = File(tempDir, "com.google.mlkit.translate.models").apply { mkdirs() }
        File(modelDir, "es.bin").writeBytes(ByteArray(1024))
        File(modelDir, "en.bin").writeBytes(ByteArray(2048))

        val gateway = mockk<MlKitRemoteModelGateway> {
            coEvery { getDownloadedLanguageCodes() } returns setOf("es", "en", "ru")
        }
        val calculator = DirectoryModelStorageCalculator { listOf(modelDir) }
        val manager = MlKitLanguageModelManager(gateway, calculator, dispatcher)

        manager.refreshDownloadedModels()

        val packs = manager.languagePacks.value
        assertEquals(9, packs.size)
        assertEquals(LanguagePackStatus.DOWNLOADED, packs.first { it.language == SupportedLanguage.ES }.status)
        assertEquals(LanguagePackStatus.DOWNLOADED, packs.first { it.language == SupportedLanguage.EN }.status)
        assertEquals(LanguagePackStatus.NOT_DOWNLOADED, packs.first { it.language == SupportedLanguage.FR }.status)
        assertEquals(3072L, manager.totalStorageBytes.value)
    }

    @Test
    fun `downloadModel transitions states and forwards requireWifi`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val downloadGate = CompletableDeferred<Unit>()
        var downloaded = mutableSetOf<String>()

        val gateway = mockk<MlKitRemoteModelGateway> {
            coEvery { getDownloadedLanguageCodes() } answers { downloaded.toSet() }
            coEvery { downloadLanguage("fr", true) } coAnswers {
                downloadGate.await()
                downloaded.add("fr")
            }
        }
        val calculator = ModelStorageCalculator { langs -> langs.size * 30_000_000L }
        val manager = MlKitLanguageModelManager(gateway, calculator, dispatcher)

        val job = launch {
            val result = manager.downloadModel(SupportedLanguage.FR, requireWifi = true)
            assertTrue(result.isSuccess)
        }
        advanceUntilIdle()

        val downloadingPack = manager.languagePacks.value.first { it.language == SupportedLanguage.FR }
        assertEquals(LanguagePackStatus.DOWNLOADING, downloadingPack.status)

        // Duplicate download request while already downloading should be ignored
        val duplicateResult = manager.downloadModel(SupportedLanguage.FR, requireWifi = true)
        assertTrue(duplicateResult.isSuccess)

        downloadGate.complete(Unit)
        advanceUntilIdle()
        job.join()

        val downloadedPack = manager.languagePacks.value.first { it.language == SupportedLanguage.FR }
        assertEquals(LanguagePackStatus.DOWNLOADED, downloadedPack.status)
        assertEquals(30_000_000L, manager.totalStorageBytes.value)
        coVerify(exactly = 1) { gateway.downloadLanguage("fr", true) }
    }

    @Test
    fun `downloadModel failure reverts status to NOT_DOWNLOADED`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gateway = mockk<MlKitRemoteModelGateway> {
            coEvery { getDownloadedLanguageCodes() } returns emptySet()
            coEvery { downloadLanguage("de", false) } throws RuntimeException("Network unavailable")
        }
        val manager = MlKitLanguageModelManager(gateway, { 0L }, dispatcher)

        val result = manager.downloadModel(SupportedLanguage.DE, requireWifi = false)

        assertTrue(result.isFailure)
        val pack = manager.languagePacks.value.first { it.language == SupportedLanguage.DE }
        assertEquals(LanguagePackStatus.NOT_DOWNLOADED, pack.status)
    }

    @Test
    fun `deleteModel removes language and refreshes storage`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val downloaded = mutableSetOf("es", "it")
        val gateway = mockk<MlKitRemoteModelGateway> {
            coEvery { getDownloadedLanguageCodes() } answers { downloaded.toSet() }
            coEvery { deleteLanguage("it") } answers { downloaded.remove("it") }
        }
        val calculator = ModelStorageCalculator { langs -> langs.size * 100L }
        val manager = MlKitLanguageModelManager(gateway, calculator, dispatcher)

        manager.refreshDownloadedModels()
        assertEquals(200L, manager.totalStorageBytes.value)

        val result = manager.deleteModel(SupportedLanguage.IT)

        assertTrue(result.isSuccess)
        assertEquals(LanguagePackStatus.NOT_DOWNLOADED, manager.languagePacks.value.first { it.language == SupportedLanguage.IT }.status)
        assertEquals(LanguagePackStatus.DOWNLOADED, manager.languagePacks.value.first { it.language == SupportedLanguage.ES }.status)
        assertEquals(100L, manager.totalStorageBytes.value)
    }

    @Test
    fun `cancelDownload resets downloading status to NOT_DOWNLOADED immediately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val downloadGate = CompletableDeferred<Unit>()
        val gateway = mockk<MlKitRemoteModelGateway> {
            coEvery { getDownloadedLanguageCodes() } returns emptySet()
            coEvery { downloadLanguage("ja", true) } coAnswers { downloadGate.await() }
        }
        val manager = MlKitLanguageModelManager(gateway, { 0L }, dispatcher)

        val job = launch {
            manager.downloadModel(SupportedLanguage.JA, requireWifi = true)
        }
        advanceUntilIdle()
        assertEquals(
            LanguagePackStatus.DOWNLOADING,
            manager.languagePacks.value.first { it.language == SupportedLanguage.JA }.status,
        )

        manager.cancelDownload(SupportedLanguage.JA)
        assertEquals(
            LanguagePackStatus.NOT_DOWNLOADED,
            manager.languagePacks.value.first { it.language == SupportedLanguage.JA }.status,
        )

        job.cancel()
        advanceUntilIdle()
    }
}
