package com.quantizity.stoodKeyboard.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreSettingsRepositoryTest {

    @TempDir
    lateinit var tempDir: File

    private fun createRepository(scope: CoroutineScope): DataStoreSettingsRepository {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(tempDir, "stood_settings_test.preferences_pb") },
        )
        return DataStoreSettingsRepository(AppPreferencesDataSource(dataStore))
    }

    @Test
    fun `emits SYSTEM theme mode by default`() = runTest {
        val repository = createRepository(backgroundScope)

        val settings = repository.settings.first()

        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
    }

    @Test
    fun `persists updated theme mode`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        repository.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, repository.settings.first().themeMode)

        repository.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, repository.settings.first().themeMode)
    }

    @Test
    fun `persists and clears active voice profile id`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        assertEquals(null, repository.settings.first().activeVoiceProfileId)
        repository.setActiveVoiceProfileId("profile-abc")
        assertEquals("profile-abc", repository.settings.first().activeVoiceProfileId)

        repository.setActiveVoiceProfileId(null)
        assertEquals(null, repository.settings.first().activeVoiceProfileId)
    }

    @Test
    fun `persists allowMobileDataForModels preference defaulting to false`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        assertEquals(false, repository.settings.first().allowMobileDataForModels)
        repository.setAllowMobileDataForModels(true)
        assertEquals(true, repository.settings.first().allowMobileDataForModels)

        repository.setAllowMobileDataForModels(false)
        assertEquals(false, repository.settings.first().allowMobileDataForModels)
    }

    @Test
    fun `persists source and target language codes defaulting to auto and en`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        val defaults = repository.settings.first()
        assertEquals(null, defaults.sourceLanguageCode)
        assertEquals("en", defaults.targetLanguageCode)

        repository.setSourceLanguageCode("es")
        repository.setTargetLanguageCode("fr")
        val updated = repository.settings.first()
        assertEquals("es", updated.sourceLanguageCode)
        assertEquals("fr", updated.targetLanguageCode)

        repository.setSourceLanguageCode(null)
        assertEquals(null, repository.settings.first().sourceLanguageCode)
    }

    @Test
    fun `persists onboardingCompleted preference defaulting to false`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        assertEquals(false, repository.settings.first().onboardingCompleted)
        repository.setOnboardingCompleted(true)
        assertEquals(true, repository.settings.first().onboardingCompleted)

        repository.setOnboardingCompleted(false)
        assertEquals(false, repository.settings.first().onboardingCompleted)
    }

    @Test
    fun `persists swipeTypingEnabled preference defaulting to true`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(backgroundScope)

        assertEquals(true, repository.settings.first().swipeTypingEnabled)
        repository.setSwipeTypingEnabled(false)
        assertEquals(false, repository.settings.first().swipeTypingEnabled)

        repository.setSwipeTypingEnabled(true)
        assertEquals(true, repository.settings.first().swipeTypingEnabled)
    }
}
