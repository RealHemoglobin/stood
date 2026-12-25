package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val engineState: TtsEngineState = TtsEngineState.Uninitialized,
    val inputText: String = DEFAULT_SAMPLE_TEXT,
    val selectedLanguage: SupportedLanguage = SupportedLanguage.ES,
    val isPlaying: Boolean = false,
    val lastSynthesisTimeMs: Long? = null,
    val lastAudioDurationMs: Long? = null,
    val errorMessage: String? = null,
) {
    val canSynthesize: Boolean
        get() = engineState is TtsEngineState.Ready && inputText.isNotBlank()

    val rtf: Float?
        get() {
            val synth = lastSynthesisTimeMs ?: return null
            val duration = lastAudioDurationMs ?: return null
            return if (duration > 0L) synth.toFloat() / duration.toFloat() else null
        }

    companion object {
        const val DEFAULT_SAMPLE_TEXT = "Hola, esta es una prueba local de Stood sin conexión a internet."
    }
}

class HomeViewModel(
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    autoInitialize: Boolean = true,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(engineState = ttsEngine.state.value))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            ttsEngine.state.collect { engineState ->
                _uiState.update { it.copy(engineState = engineState) }
            }
        }
        viewModelScope.launch {
            audioPlayer.isPlaying.collect { playing ->
                _uiState.update { it.copy(isPlaying = playing) }
            }
        }
        if (autoInitialize) {
            initializeEngine()
        }
    }

    fun initializeEngine() {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            ttsEngine.initialize()
        }
    }

    fun onInputTextChanged(text: String) {
        _uiState.update { it.copy(inputText = text, errorMessage = null) }
    }

    fun onLanguageSelected(language: SupportedLanguage) {
        _uiState.update { it.copy(selectedLanguage = language, errorMessage = null) }
    }

    fun synthesizeAndPlay() {
        val current = _uiState.value
        val text = current.inputText.trim()
        if (text.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Escribe un texto antes de sintetizar.") }
            return
        }
        if (current.engineState !is TtsEngineState.Ready) {
            return
        }

        audioPlayer.stop()
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            ttsEngine.synthesize(text = text, language = current.selectedLanguage)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            lastSynthesisTimeMs = result.synthesisTimeMs,
                            lastAudioDurationMs = result.audioDurationMs,
                            errorMessage = null,
                        )
                    }
                    audioPlayer.play(
                        pcm16 = result.pcm16,
                        sampleRateHz = result.sampleRateHz,
                    )
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(errorMessage = error.message ?: "No se pudo sintetizar el audio.")
                    }
                }
        }
    }

    fun stopPlayback() {
        audioPlayer.stop()
    }

    override fun onCleared() {
        audioPlayer.stop()
        super.onCleared()
    }

    companion object {
        fun factory(
            ttsEngine: TtsEngine,
            audioPlayer: AudioPlayer,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return HomeViewModel(
                    ttsEngine = ttsEngine,
                    audioPlayer = audioPlayer,
                ) as T
            }
        }
    }
}
