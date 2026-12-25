package com.quantizity.stoodKeyboard.data.repository

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.VoiceCreationResult
import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LocalVoiceProfileRepositoryTest {

    @TempDir
    lateinit var tempDir: File

    private class FakeSerializer : VoiceProfileSerializer {
        override fun encode(records: List<StoredVoiceProfileRecord>): String =
            records.joinToString("\n") { r ->
                listOf(r.id, r.name, r.mtvFileName, r.languageCode, r.transcript, r.durationMs, r.createdAtEpochMs, r.warningsMask, r.source)
                    .joinToString("|")
            }

        override fun decode(json: String): List<StoredVoiceProfileRecord> =
            json.lineSequence()
                .filter { it.isNotBlank() }
                .map { line ->
                    val p = line.split("|")
                    StoredVoiceProfileRecord(
                        id = p[0],
                        name = p[1],
                        mtvFileName = p[2],
                        languageCode = p[3],
                        transcript = p[4],
                        durationMs = p[5].toLong(),
                        createdAtEpochMs = p[6].toLong(),
                        warningsMask = p[7].toInt(),
                        source = p[8],
                    )
                }
                .toList()
    }

    @Test
    fun `create, reload, rename and delete voice profile`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = mockk<TtsEngine>()
        coEvery {
            engine.createVoice(any(), 16_000, "Hola mundo", SupportedLanguage.ES, any())
        } answers {
            val outPath = arg<String>(4)
            File(outPath).writeBytes(byteArrayOf(1, 2, 3, 4))
            Result.success(
                VoiceCreationResult(
                    mtvFilePath = outPath,
                    warnings = setOf(VoiceQualityWarning.SHORT),
                    creationTimeMs = 150L,
                ),
            )
        }

        val repo = LocalVoiceProfileRepository(
            baseFilesDir = tempDir,
            ttsEngine = engine,
            serializer = FakeSerializer(),
            ioDispatcher = dispatcher,
            idGenerator = { "profile-1" },
            clockMs = { 1000L },
        )

        val created = repo.createProfile(
            name = "Mi voz",
            pcm16 = ShortArray(16_000) { 10 },
            sampleRateHz = 16_000,
            durationMs = 1_000L,
            transcript = "Hola mundo",
            language = SupportedLanguage.ES,
            source = VoiceProfileSource.RECORDED,
        ).getOrThrow()

        assertEquals("profile-1", created.id)
        assertEquals("Mi voz", created.name)
        assertEquals(setOf(VoiceQualityWarning.SHORT), created.warnings)
        assertTrue(File(created.mtvFilePath).isFile)

        // Recarga desde disco
        val reloaded = LocalVoiceProfileRepository(
            baseFilesDir = tempDir,
            ttsEngine = engine,
            serializer = FakeSerializer(),
            ioDispatcher = dispatcher,
        )
        assertEquals(1, reloaded.profiles.first().size)
        assertEquals("Mi voz", reloaded.profiles.first().first().name)

        // Renombrar y validar nombre vacío
        assertTrue(reloaded.renameProfile("profile-1", "   ").isFailure)
        assertTrue(reloaded.renameProfile("profile-1", "Voz principal").isSuccess)
        assertEquals("Voz principal", reloaded.profiles.first().first().name)

        // Borrar perfil y verificar eliminación física del .mtv
        assertTrue(reloaded.deleteProfile("profile-1").isSuccess)
        assertTrue(reloaded.profiles.first().isEmpty())
        assertFalse(File(created.mtvFilePath).exists())
    }
}
