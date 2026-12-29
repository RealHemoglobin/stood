package com.quantizity.stoodKeyboard.domain.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import kotlinx.coroutines.flow.StateFlow

interface LanguageModelManager {
    val languagePacks: StateFlow<List<LanguagePackInfo>>
    val totalStorageBytes: StateFlow<Long>

    suspend fun refreshDownloadedModels()
    suspend fun downloadModel(language: SupportedLanguage, requireWifi: Boolean): Result<Unit>
    fun cancelDownload(language: SupportedLanguage) {}
    suspend fun deleteModel(language: SupportedLanguage): Result<Unit>
    suspend fun getDownloadedLanguages(): Set<SupportedLanguage>
}
