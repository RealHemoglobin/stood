package com.quantizity.stoodKeyboard.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.data.tts.ModelAssetsResult
import com.quantizity.stoodKeyboard.data.tts.ModelIntegrityResult
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.ui.common.UiText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ModelCheckUiState {
    data object Idle : ModelCheckUiState
    data object Checking : ModelCheckUiState
    data class Verified(val checkedFilesCount: Int, val repairedFilesCount: Int) : ModelCheckUiState
    data class Error(val message: UiText) : ModelCheckUiState
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val modelStorage: NeuTtsModelStorage? = null,
    private val ttsEngine: TtsEngine? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val uiState: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings(),
    )

    private val _modelCheckState = MutableStateFlow<ModelCheckUiState>(ModelCheckUiState.Idle)
    val modelCheckState: StateFlow<ModelCheckUiState> = _modelCheckState.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun setSwipeTypingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSwipeTypingEnabled(enabled)
        }
    }

    fun verifyModelIntegrity() {
        val storage = modelStorage ?: return
        if (_modelCheckState.value is ModelCheckUiState.Checking) return
        viewModelScope.launch {
            _modelCheckState.value = ModelCheckUiState.Checking
            val result = withContext(ioDispatcher) {
                when (val ensured = storage.ensureAssets(verifyChecksums = false)) {
                    is ModelAssetsResult.InsufficientStorage -> ModelCheckUiState.Error(
                        UiText.of(
                            R.string.settings_error_insufficient_space,
                            InsufficientStorageException.formatMb(ensured.availableBytes),
                            InsufficientStorageException.formatMb(ensured.requiredBytes),
                        ),
                    )
                    is ModelAssetsResult.Missing -> ModelCheckUiState.Error(
                        UiText.of(
                            R.string.settings_error_missing_files,
                            ensured.missingFiles.joinToString(", "),
                        ),
                    )
                    is ModelAssetsResult.Ready -> when (val integrity = storage.verifyIntegrity()) {
                        is ModelIntegrityResult.Verified -> {
                            if (integrity.repairedFiles.isNotEmpty()) {
                                runCatching {
                                    ttsEngine?.release()
                                    ttsEngine?.initialize()
                                }
                            }
                            ModelCheckUiState.Verified(
                                checkedFilesCount = integrity.checkedFilesCount,
                                repairedFilesCount = integrity.repairedFiles.size,
                            )
                        }
                        is ModelIntegrityResult.InsufficientStorage -> ModelCheckUiState.Error(
                            UiText.of(
                                R.string.settings_error_insufficient_space,
                                InsufficientStorageException.formatMb(integrity.availableBytes),
                                InsufficientStorageException.formatMb(integrity.requiredBytes),
                            ),
                        )
                        is ModelIntegrityResult.Failed -> ModelCheckUiState.Error(
                            UiText.DynamicString(integrity.message),
                        )
                    }
                }
            }
            _modelCheckState.value = result
        }
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            modelStorage: NeuTtsModelStorage? = null,
            ttsEngine: TtsEngine? = null,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SettingsViewModel(
                        settingsRepository = settingsRepository,
                        modelStorage = modelStorage,
                        ttsEngine = ttsEngine,
                    ) as T
                }
            }
    }
}
