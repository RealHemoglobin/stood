package com.quantizity.stoodKeyboard.ui.screens.languages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.displayNameUiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LanguagesUiState(
    val languagePacks: List<LanguagePackInfo> = SupportedLanguage.entries.map {
        LanguagePackInfo(language = it, status = LanguagePackStatus.NOT_DOWNLOADED)
    },
    val totalStorageBytes: Long = 0L,
    val allowMobileDataForModels: Boolean = false,
    val isRefreshing: Boolean = false,
    val modelActionError: UiText? = null,
    val modelActionSuccess: UiText? = null,
    val pendingDeleteLanguage: SupportedLanguage? = null,
    // Prueba rápida de traducción
    val sourceLanguage: SupportedLanguage? = null, // null = detección automática
    val targetLanguage: SupportedLanguage = SupportedLanguage.EN,
    val inputText: String = "",
    val translatedText: String? = null,
    val detectedSourceLanguage: SupportedLanguage? = null,
    val wasAutoDetected: Boolean = false,
    val translationTimeMs: Long? = null,
    val isTranslating: Boolean = false,
    val translationError: TranslationErrorUi? = null,
) {
    val downloadedCount: Int
        get() = languagePacks.count { it.status == LanguagePackStatus.DOWNLOADED }

    val totalCount: Int
        get() = languagePacks.size

    val estimatedTotalMb: Int
        get() = languagePacks
            .filter { it.status == LanguagePackStatus.DOWNLOADED }
            .sumOf { it.estimatedSizeMb }
}

sealed interface TranslationErrorUi {
    data class ModelsNotDownloaded(val missingLanguages: Set<SupportedLanguage>) : TranslationErrorUi
    data object LanguageNotDetected : TranslationErrorUi
    data class UnsupportedDetectedLanguage(val languageTag: String) : TranslationErrorUi
    data object EmptyText : TranslationErrorUi
    data class Generic(val message: UiText) : TranslationErrorUi
}

class LanguagesViewModel(
    private val languageModelManager: LanguageModelManager,
    private val translationService: TranslationService,
    private val settingsRepository: SettingsRepository,
    private val storageSpaceChecker: StorageSpaceChecker? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LanguagesUiState(
            languagePacks = languageModelManager.languagePacks.value,
            totalStorageBytes = languageModelManager.totalStorageBytes.value,
        ),
    )
    val uiState: StateFlow<LanguagesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            languageModelManager.languagePacks.collect { packs ->
                _uiState.update { it.copy(languagePacks = packs) }
            }
        }
        viewModelScope.launch {
            languageModelManager.totalStorageBytes.collect { bytes ->
                _uiState.update { it.copy(totalStorageBytes = bytes) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(allowMobileDataForModels = settings.allowMobileDataForModels) }
            }
        }
        refreshModels()
    }

    fun refreshModels() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            languageModelManager.refreshDownloadedModels()
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun downloadLanguage(language: SupportedLanguage) {
        val requireWifi = !_uiState.value.allowMobileDataForModels
        storageSpaceChecker?.let { checker ->
            val available = checker.getAvailableBytes()
            if (available < StorageRequirements.LANGUAGE_MODEL_DOWNLOAD_BYTES) {
                val mapped = StoodErrorMapper.mapThrowable(
                    InsufficientStorageException(StorageRequirements.LANGUAGE_MODEL_DOWNLOAD_BYTES, available),
                )
                _uiState.update { it.copy(modelActionError = mapped.message, modelActionSuccess = null) }
                return
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(modelActionError = null, modelActionSuccess = null) }
            val result = languageModelManager.downloadModel(
                language = language,
                requireWifi = requireWifi,
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            modelActionSuccess = UiText.of(
                                R.string.languages_feedback_downloaded,
                                language.displayNameUiText(),
                            ),
                        )
                    }
                },
                onFailure = { error ->
                    val defaultMsg = if (requireWifi) {
                        UiText.of(R.string.languages_error_download_wifi, language.displayNameUiText())
                    } else {
                        UiText.of(R.string.languages_error_download_network, language.displayNameUiText())
                    }
                    val mapped = StoodErrorMapper.mapThrowable(
                        error = error,
                        requireWifi = requireWifi,
                        defaultMessage = defaultMsg,
                    )
                    _uiState.update { it.copy(modelActionError = mapped.message) }
                },
            )
        }
    }

    fun requestDeleteLanguage(language: SupportedLanguage) {
        _uiState.update { it.copy(pendingDeleteLanguage = language) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(pendingDeleteLanguage = null) }
    }

    fun confirmDeleteLanguage() {
        val language = _uiState.value.pendingDeleteLanguage ?: return
        _uiState.update { it.copy(pendingDeleteLanguage = null, modelActionError = null, modelActionSuccess = null) }
        viewModelScope.launch {
            val result = languageModelManager.deleteModel(language)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            modelActionSuccess = UiText.of(
                                R.string.languages_feedback_deleted,
                                language.displayNameUiText(),
                            ),
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            modelActionError = error.message?.takeIf { m -> m.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.languages_error_delete_failed, language.displayNameUiText()),
                        )
                    }
                },
            )
        }
    }

    fun setAllowMobileData(allow: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAllowMobileDataForModels(allow)
        }
    }

    fun clearModelFeedback() {
        _uiState.update { it.copy(modelActionError = null, modelActionSuccess = null) }
    }

    fun onInputTextChange(text: String) {
        _uiState.update {
            it.copy(
                inputText = text,
                translationError = null,
            )
        }
    }

    fun onSourceLanguageSelect(language: SupportedLanguage?) {
        _uiState.update { current ->
            val adjustedTarget = if (language != null && language == current.targetLanguage) {
                if (language == SupportedLanguage.EN) SupportedLanguage.ES else SupportedLanguage.EN
            } else {
                current.targetLanguage
            }
            current.copy(
                sourceLanguage = language,
                targetLanguage = adjustedTarget,
                translationError = null,
            )
        }
    }

    fun onTargetLanguageSelect(language: SupportedLanguage) {
        _uiState.update { current ->
            current.copy(
                targetLanguage = language,
                translationError = null,
            )
        }
    }

    fun onSwapLanguages() {
        _uiState.update { current ->
            val currentSource = current.sourceLanguage ?: current.detectedSourceLanguage ?: return@update current
            current.copy(
                sourceLanguage = current.targetLanguage,
                targetLanguage = currentSource,
                translationError = null,
            )
        }
    }

    fun onTranslateClick() {
        val state = _uiState.value
        val text = state.inputText.trim()
        if (text.isEmpty()) {
            _uiState.update {
                it.copy(
                    translationError = TranslationErrorUi.EmptyText,
                    translatedText = null,
                    detectedSourceLanguage = null,
                    translationTimeMs = null,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTranslating = true,
                    translationError = null,
                )
            }
            val result = translationService.translate(
                text = text,
                sourceLanguage = state.sourceLanguage,
                targetLanguage = state.targetLanguage,
            )
            result.fold(
                onSuccess = { translation ->
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            translatedText = translation.translatedText,
                            detectedSourceLanguage = translation.sourceLanguage,
                            wasAutoDetected = translation.wasAutoDetected,
                            translationTimeMs = translation.translationTimeMs,
                            translationError = null,
                        )
                    }
                },
                onFailure = { error ->
                    val uiError = when (error) {
                        is TranslationException.ModelsNotDownloaded ->
                            TranslationErrorUi.ModelsNotDownloaded(error.missingLanguages)
                        is TranslationException.LanguageNotDetected ->
                            TranslationErrorUi.LanguageNotDetected
                        is TranslationException.UnsupportedDetectedLanguage ->
                            TranslationErrorUi.UnsupportedDetectedLanguage(error.languageTag)
                        is TranslationException.EmptyText ->
                            TranslationErrorUi.EmptyText
                        else -> TranslationErrorUi.Generic(
                            error.message?.takeIf { m -> m.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.languages_error_translation_failed),
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isTranslating = false,
                            translatedText = null,
                            detectedSourceLanguage = null,
                            translationTimeMs = null,
                            translationError = uiError,
                        )
                    }
                },
            )
        }
    }

    fun onClearTranslation() {
        _uiState.update {
            it.copy(
                inputText = "",
                translatedText = null,
                detectedSourceLanguage = null,
                wasAutoDetected = false,
                translationTimeMs = null,
                translationError = null,
            )
        }
    }

    companion object {
        fun factory(
            languageModelManager: LanguageModelManager,
            translationService: TranslationService,
            settingsRepository: SettingsRepository,
            storageSpaceChecker: StorageSpaceChecker? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return LanguagesViewModel(
                    languageModelManager = languageModelManager,
                    translationService = translationService,
                    settingsRepository = settingsRepository,
                    storageSpaceChecker = storageSpaceChecker,
                ) as T
            }
        }
    }
}
