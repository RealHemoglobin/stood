package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioShareHelper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.components.LanguagePairBar
import com.quantizity.stoodKeyboard.ui.components.StoodCard
import com.quantizity.stoodKeyboard.ui.components.StoodOfflinePill
import com.quantizity.stoodKeyboard.ui.components.VoiceProfileSelectorCard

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
    languagePackStatuses: Map<SupportedLanguage, LanguagePackStatus> = emptyMap(),
) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.home_preview_share_chooser)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_title),
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StoodOfflinePill(modifier = Modifier.padding(top = 4.dp))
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
            LanguagePairBar(
                sourceLanguage = uiState.sourceLanguage,
                targetLanguage = uiState.targetLanguage,
                canSwap = uiState.canSwapLanguages,
                enabled = !uiState.isGenerating,
                packStatuses = languagePackStatuses,
                onSourceLanguageSelected = onSourceLanguageSelected,
                onTargetLanguageSelected = onTargetLanguageSelected,
                onSwapLanguages = onSwapLanguages,
            )
        }

        if (uiState.availableProfiles.isNotEmpty()) {
            item {
                VoiceProfileSelectorCard(
                    profiles = uiState.availableProfiles,
                    activeProfile = uiState.activeVoiceProfile,
                    enabled = !uiState.isGenerating,
                    onVoiceProfileSelected = onVoiceProfileSelected,
                )
            }
        }

        item {
            StoodCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.home_pipeline_input_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.home_input_char_count, uiState.inputText.length),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = uiState.inputText,
                        onValueChange = onInputTextChanged,
                        placeholder = { Text(stringResource(R.string.home_pipeline_input_placeholder)) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !uiState.isGenerating,
                        minLines = 3,
                        maxLines = 6,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            disabledBorderColor = Color.Transparent,
                            errorBorderColor = Color.Transparent,
                        ),
                    )
                }
            }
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
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp),
                ) {
                    if (uiState.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text(
                            text = stageLabel(uiState.currentStage),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        val buttonText = if (uiState.requiresTranslation) {
                            R.string.home_pipeline_generate_translated
                        } else {
                            R.string.home_pipeline_generate_direct
                        }
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(18.dp),
                        )
                        Text(
                            text = stringResource(buttonText),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (uiState.isGenerating) {
                    OutlinedButton(
                        onClick = onCancelGeneration,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.heightIn(min = 50.dp),
                    ) {
                        Text(text = stringResource(R.string.home_pipeline_cancel))
                    }
                }
            }
        }

        if (uiState.errorMessage != null) {
            item {
                StoodCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.25f),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = uiState.errorMessage.asString(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (uiState.missingLanguagePacks.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onNavigateToLanguages,
                                shape = MaterialTheme.shapes.medium,
                            ) {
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

    StoodCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = containerColor,
        contentColor = contentColor,
        borderColor = if (isWarningOrError) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
        },
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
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
                    style = MaterialTheme.typography.titleSmall,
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
                OutlinedButton(
                    onClick = onRetryInit,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(text = stringResource(R.string.home_engine_retry))
                }
            }
        }
    }
}
