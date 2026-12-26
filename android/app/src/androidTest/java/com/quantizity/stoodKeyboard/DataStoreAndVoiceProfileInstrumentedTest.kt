package com.quantizity.stoodKeyboard

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.data.repository.DataStoreSettingsRepository
import com.quantizity.stoodKeyboard.data.repository.LocalVoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.tts.SynthesisResult
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.VoiceCreationResult
import com.quantizity.stoodKeyboard.domain.tts.VoiceReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DataStoreAndVoiceProfileInstrumentedTest {

    private lateinit var tempDir: File
    private lateinit var dataStoreScope: CoroutineScope

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        tempDir = File(context.cacheDir, "instrumented_test_${UUID.randomUUID()}").apply { mkdirs() }
        dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        tempDir.deleteRecursively()
    }

    @Test
    fun dataStoreSettingsRepository_persistsAllPreferences() = runTest {
        val dataStoreFile = File(tempDir, "test_stood_settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { dataStoreFile },
        )
        val repository = DataStoreSettingsRepository(AppPreferencesDataSource(dataStore))

        repository.setThemeMode(ThemeMode.DARK)
        repository.setActiveVoiceProfileId("voice-123")
        repository.setAllowMobileDataForModels(true)
        repository.setSourceLanguageCode("es")
        repository.setTargetLanguageCode("fr")
        repository.setOnboardingCompleted(true)
        repository.setSwipeTypingEnabled(false)

        val settings = repository.settings.first()
        assertEquals(ThemeMode.DARK, settings.themeMode)
        assertEquals("voice-123", settings.activeVoiceProfileId)
        assertTrue(settings.allowMobileDataForModels)
        assertEquals("es", settings.sourceLanguageCode)
        assertEquals("fr", settings.targetLanguageCode)
        assertTrue(settings.onboardingCompleted)
        assertFalse(settings.swipeTypingEnabled)
    }

    @Test
    fun localVoiceProfileRepository_supportsCreateRenameAndDeleteLifecycle() = runTest {
        val repository = LocalVoiceProfileRepository(
            baseFilesDir = tempDir,
            ttsEngine = FakeTtsEngine(),
        )

        val samplePcm = ShortArray(16_000) { (it % 200).toShort() }
        val created = repository.createProfile(
            name = "Voz Inicial",
            pcm16 = samplePcm,
            sampleRateHz = 16_000,
            durationMs = 1_000L,
            transcript = "Hola mundo de prueba",
            language = SupportedLanguage.ES,
            source = VoiceProfileSource.RECORDED,
        ).getOrThrow()

        assertTrue(File(created.mtvFilePath).exists())
        assertEquals(1, repository.profiles.first().size)

        repository.renameProfile(created.id, "Voz Renombrada").getOrThrow()
        assertEquals("Voz Renombrada", repository.profiles.first().first().name)

        // Verify persistence across repository instances
        val reloaded = LocalVoiceProfileRepository(
            baseFilesDir = tempDir,
            ttsEngine = FakeTtsEngine(),
        )
        val persisted = reloaded.profiles.first()
        assertEquals(1, persisted.size)
        assertEquals("Voz Renombrada", persisted.first().name)

        reloaded.deleteProfile(created.id).getOrThrow()
        assertTrue(reloaded.profiles.first().isEmpty())
        assertFalse(File(created.mtvFilePath).exists())
    }

    private class FakeTtsEngine : TtsEngine {
        override val state: StateFlow<TtsEngineState> = MutableStateFlow(TtsEngineState.Ready)
        override suspend fun initialize() = Unit
        override suspend fun synthesize(
            text: String,
            language: SupportedLanguage,
            voiceReference: VoiceReference?,
        ): Result<SynthesisResult> = Result.failure(UnsupportedOperationException("Not needed"))

        override suspend fun createVoice(
            pcm16: ShortArray,
            sampleRateHz: Int,
            transcript: String,
            language: SupportedLanguage,
            outputFilePath: String,
        ): Result<VoiceCreationResult> = runCatching {
            val file = File(outputFilePath)
            file.parentFile?.mkdirs()
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
            VoiceCreationResult(
                mtvFilePath = file.absolutePath,
                warnings = emptySet(),
                creationTimeMs = 12L,
            )
        }

        override fun isVoiceEncoderAvailable(): Boolean = true
        override fun release() = Unit
    }
}
