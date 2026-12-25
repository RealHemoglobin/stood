package com.quantizity.stoodKeyboard.di

import android.content.Context
import com.quantizity.stoodKeyboard.audio.AndroidAudioPlayer
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.data.preferences.stoodSettingsDataStore
import com.quantizity.stoodKeyboard.data.repository.DataStoreSettingsRepository
import com.quantizity.stoodKeyboard.data.tts.AndroidAssetSource
import com.quantizity.stoodKeyboard.data.tts.NeuTtsEngine
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine

/**
 * Contenedor de inyección de dependencias manual de la aplicación.
 */
interface AppContainer {
    val settingsRepository: SettingsRepository
    val ttsEngine: TtsEngine
    val audioPlayer: AudioPlayer
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext

    private val preferencesDataSource: AppPreferencesDataSource by lazy {
        AppPreferencesDataSource(appContext.stoodSettingsDataStore)
    }

    override val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(preferencesDataSource)
    }

    private val modelStorage: NeuTtsModelStorage by lazy {
        NeuTtsModelStorage(
            baseFilesDir = appContext.filesDir,
            assetSource = AndroidAssetSource(appContext.assets),
        )
    }

    override val ttsEngine: TtsEngine by lazy {
        NeuTtsEngine(modelStorage = modelStorage)
    }

    override val audioPlayer: AudioPlayer by lazy {
        AndroidAudioPlayer()
    }
}
