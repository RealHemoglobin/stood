package com.quantizity.stoodKeyboard.di

import android.content.Context
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.data.preferences.stoodSettingsDataStore
import com.quantizity.stoodKeyboard.data.repository.DataStoreSettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository

/**
 * Contenedor de inyección de dependencias manual de la aplicación.
 * Preparado para exponer futuros repositorios y motores (TTS, traducción y audio).
 */
interface AppContainer {
    val settingsRepository: SettingsRepository
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext

    private val preferencesDataSource: AppPreferencesDataSource by lazy {
        AppPreferencesDataSource(appContext.stoodSettingsDataStore)
    }

    override val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(preferencesDataSource)
    }
}
