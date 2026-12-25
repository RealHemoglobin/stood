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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import java.util.Locale

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onInputTextChanged: (String) -> Unit,
    onLanguageSelected: (SupportedLanguage) -> Unit,
    onSynthesizeAndPlay: () -> Unit,
    onStopPlayback: () -> Unit,
    onRetryInit: () -> Unit,
    modifier: Modifier = Modifier,
) {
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

        item {
            EngineStatusCard(
                engineState = uiState.engineState,
                onRetryInit = onRetryInit,
            )
        }

        if (uiState.activeVoiceProfile != null) {
            item {
                val activeProfile = uiState.activeVoiceProfile
                val voiceLabel = if (activeProfile.isBuiltIn) {
                    stringResource(R.string.home_active_voice_built_in, activeProfile.name)
                } else {
                    stringResource(R.string.home_active_voice_user, activeProfile.name)
                }
                Text(
                    text = voiceLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.home_tts_language_label),
                    style = MaterialTheme.typography.titleSmall,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SupportedLanguage.entries) { language ->
                        FilterChip(
                            selected = uiState.selectedLanguage == language,
                            onClick = { onLanguageSelected(language) },
                            label = { Text("${language.displayNameEs} (${language.code})") },
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = uiState.inputText,
                onValueChange = onInputTextChanged,
                label = { Text(stringResource(R.string.home_tts_input_label)) },
                placeholder = { Text(stringResource(R.string.home_tts_input_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSynthesizeAndPlay,
                    enabled = uiState.canSynthesize,
                    modifier = Modifier.weight(1f),
                ) {
                    if (uiState.engineState is TtsEngineState.Synthesizing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text(text = stringResource(R.string.home_tts_synthesizing))
                    } else {
                        Text(text = stringResource(R.string.home_tts_synthesize_play))
                    }
                }

                if (uiState.isPlaying) {
                    OutlinedButton(onClick = onStopPlayback) {
                        Text(text = stringResource(R.string.home_tts_stop))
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
                    Text(
                        text = uiState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }

        if (uiState.lastSynthesisTimeMs != null && uiState.lastAudioDurationMs != null) {
            item {
                MetricsCard(
                    synthesisTimeMs = uiState.lastSynthesisTimeMs,
                    audioDurationMs = uiState.lastAudioDurationMs,
                    rtf = uiState.rtf,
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
                    engineState is TtsEngineState.LoadingModel ||
                    engineState is TtsEngineState.Synthesizing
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

@Composable
private fun MetricsCard(
    synthesisTimeMs: Long,
    audioDurationMs: Long,
    rtf: Float?,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.home_metrics_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.home_metrics_latency, synthesisTimeMs),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.home_metrics_duration, audioDurationMs),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (rtf != null) {
                Text(
                    text = stringResource(
                        R.string.home_metrics_rtf,
                        String.format(Locale.US, "%.2f", rtf),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
