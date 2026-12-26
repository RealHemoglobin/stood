package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioShareHelper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onInputTextChanged: (String) -> Unit,
    onSourceLanguageSelected: (SupportedLanguage?) -> Unit,
    onTargetLanguageSelected: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onVoiceProfileSelected: (VoiceProfile) -> Unit,
    onGenerateAudio: () -> Unit,
    onCancelGeneration: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSeekPlayback: (Long) -> Unit,
    onShareError: (UiText) -> Unit,
    onNavigateToLanguages: () -> Unit,
    onRetryInit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.home_preview_share_chooser)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = stringResource(R.string.home_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (uiState.engineState !is TtsEngineState.Ready && uiState.engineState !is TtsEngineState.Synthesizing) {
            item {
                EngineStatusCard(
                    engineState = uiState.engineState,
                    onRetryInit = onRetryInit,
                )
            }
        }

        item {
            LanguageSelectorSection(
                sourceLanguage = uiState.sourceLanguage,
                targetLanguage = uiState.targetLanguage,
                canSwap = uiState.canSwapLanguages,
                onSourceLanguageSelected = onSourceLanguageSelected,
                onTargetLanguageSelected = onTargetLanguageSelected,
                onSwapLanguages = onSwapLanguages,
            )
        }

        if (uiState.availableProfiles.isNotEmpty()) {
            item {
                VoiceProfileSelectorRow(
                    profiles = uiState.availableProfiles,
                    activeProfile = uiState.activeVoiceProfile,
                    onVoiceProfileSelected = onVoiceProfileSelected,
                )
            }
        }

        item {
            OutlinedTextField(
                value = uiState.inputText,
                onValueChange = onInputTextChanged,
                label = { Text(stringResource(R.string.home_pipeline_input_label)) },
                placeholder = { Text(stringResource(R.string.home_pipeline_input_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !uiState.isGenerating,
                minLines = 3,
                maxLines = 6,
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onGenerateAudio,
                    enabled = uiState.canGenerate,
                    modifier = Modifier.weight(1f),
                ) {
                    if (uiState.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text(text = stageLabel(uiState.currentStage))
                    } else {
                        val buttonText = if (uiState.requiresTranslation) {
                            R.string.home_pipeline_generate_translated
                        } else {
                            R.string.home_pipeline_generate_direct
                        }
                        Text(text = stringResource(buttonText))
                    }
                }

                if (uiState.isGenerating) {
                    OutlinedButton(onClick = onCancelGeneration) {
                        Text(text = stringResource(R.string.home_pipeline_cancel))
                    }
                }
            }
        }

        if (uiState.errorMessage != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = uiState.errorMessage.asString(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (uiState.missingLanguagePacks.isNotEmpty()) {
                            OutlinedButton(onClick = onNavigateToLanguages) {
                                Text(text = stringResource(R.string.home_go_to_languages))
                            }
                        }
                    }
                }
            }
        }

        val generatedAudio = uiState.generatedAudio
        if (generatedAudio != null) {
            item {
                AudioPreviewCard(
                    generatedAudio = generatedAudio,
                    playbackState = uiState.playbackState,
                    isPlaying = uiState.isCurrentAudioPlaying,
                    onTogglePlayback = onTogglePlayback,
                    onSeek = onSeekPlayback,
                    onShareClick = {
                        AudioShareHelper.shareAudio(
                            context = context,
                            audioFile = generatedAudio.audioFile,
                            chooserTitle = chooserTitle,
                        ).onFailure { error ->
                            onShareError(
                                UiText.of(
                                    R.string.home_error_share_failed,
                                    error.message ?: "",
                                ),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun stageLabel(stage: PipelineStage?): String = when (stage) {
    PipelineStage.TRANSLATING -> stringResource(R.string.home_stage_translating)
    PipelineStage.SYNTHESIZING -> stringResource(R.string.home_stage_synthesizing)
    PipelineStage.ENCODING -> stringResource(R.string.home_stage_encoding)
    null -> ""
}

@Composable
private fun LanguageSelectorSection(
    sourceLanguage: SupportedLanguage?,
    targetLanguage: SupportedLanguage,
    canSwap: Boolean,
    onSourceLanguageSelected: (SupportedLanguage?) -> Unit,
    onTargetLanguageSelected: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.home_source_language_label),
                style = MaterialTheme.typography.titleSmall,
            )
            IconButton(
                onClick = onSwapLanguages,
                enabled = canSwap,
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.home_swap_languages_cd),
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = sourceLanguage == null,
                    onClick = { onSourceLanguageSelected(null) },
                    label = { Text(stringResource(R.string.home_auto_detect)) },
                )
            }
            items(SupportedLanguage.entries) { language ->
                FilterChip(
                    selected = sourceLanguage == language,
                    onClick = { onSourceLanguageSelected(language) },
                    label = { Text("${stringResource(language.displayNameRes())} (${language.code})") },
                )
            }
        }

        Text(
            text = stringResource(R.string.home_target_language_label),
            style = MaterialTheme.typography.titleSmall,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SupportedLanguage.entries) { language ->
                FilterChip(
                    selected = targetLanguage == language,
                    onClick = { onTargetLanguageSelected(language) },
                    label = { Text("${stringResource(language.displayNameRes())} (${language.code})") },
                )
            }
        }
    }
}

@Composable
private fun VoiceProfileSelectorRow(
    profiles: List<VoiceProfile>,
    activeProfile: VoiceProfile?,
    onVoiceProfileSelected: (VoiceProfile) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.home_voice_selector_label),
            style = MaterialTheme.typography.titleSmall,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(profiles, key = { it.id }) { profile ->
                val label = if (profile.isBuiltIn) {
                    stringResource(R.string.home_voice_built_in_suffix, profile.name)
                } else {
                    profile.name
                }
                FilterChip(
                    selected = activeProfile?.id == profile.id,
                    onClick = { onVoiceProfileSelected(profile) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun EngineStatusCard(
    engineState: TtsEngineState,
    onRetryInit: () -> Unit,
) {
    val isWarningOrError = engineState is TtsEngineState.MissingAssets || engineState is TtsEngineState.Error
    val containerColor = if (isWarningOrError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isWarningOrError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (engineState is TtsEngineState.PreparingAssets ||
                    engineState is TtsEngineState.LoadingModel
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = contentColor,
                    )
                }
                Text(
                    text = stringResource(R.string.home_engine_card_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            val statusText = when (engineState) {
                TtsEngineState.Uninitialized -> stringResource(R.string.home_engine_uninitialized)
                TtsEngineState.PreparingAssets -> stringResource(R.string.home_engine_preparing)
                TtsEngineState.LoadingModel -> stringResource(R.string.home_engine_loading)
                TtsEngineState.Ready -> stringResource(R.string.home_engine_ready)
                TtsEngineState.Synthesizing -> stringResource(R.string.home_engine_synthesizing)
                is TtsEngineState.MissingAssets -> stringResource(
                    R.string.home_engine_missing_assets,
                    engineState.missingFiles.joinToString(", "),
                    engineState.expectedDir,
                )
                is TtsEngineState.Error -> stringResource(
                    R.string.home_engine_error,
                    engineState.message,
                )
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
            )

            if (isWarningOrError || engineState is TtsEngineState.Uninitialized) {
                OutlinedButton(onClick = onRetryInit) {
                    Text(text = stringResource(R.string.home_engine_retry))
                }
            }
        }
    }
}
