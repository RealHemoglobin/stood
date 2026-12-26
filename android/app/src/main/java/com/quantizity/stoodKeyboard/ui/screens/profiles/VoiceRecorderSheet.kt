package com.quantizity.stoodKeyboard.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioConfig
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.components.LanguageSelectorButton
import java.util.Locale

@Composable
fun VoiceRecorderDialog(
    state: RecordingDraftState,
    isPlaying: Boolean,
    onLanguageSelected: (SupportedLanguage) -> Unit,
    onTranscriptChanged: (String) -> Unit,
    onNameChanged: (String) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onPreview: () -> Unit,
    onStopPlayback: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(text = stringResource(R.string.profiles_record_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.profiles_record_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LanguageSelectorButton(
                    label = stringResource(R.string.profiles_import_language_label),
                    selectedLanguage = state.language,
                    includeAutoDetect = false,
                    enabled = !state.isRecording && !state.isSaving,
                    onLanguageSelected = { selected ->
                        if (selected != null) onLanguageSelected(selected)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = state.guideTranscript,
                    onValueChange = onTranscriptChanged,
                    enabled = !state.isRecording && !state.isSaving,
                    label = { Text(stringResource(R.string.profiles_record_guide_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (state.isRecording) {
                                stringResource(R.string.profiles_record_status_recording)
                            } else if (state.recordedAudio != null) {
                                stringResource(
                                    R.string.profiles_record_status_ready,
                                    formatDurationSeconds(state.recordedAudio.durationMs),
                                )
                            } else {
                                stringResource(R.string.profiles_record_status_idle)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.isRecording) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = stringResource(
                                R.string.profiles_record_timer,
                                formatDurationSeconds(
                                    if (state.isRecording) state.elapsedMs else state.recordedAudio?.durationMs ?: 0L,
                                ),
                                formatDurationSeconds(AudioConfig.MAX_RECORDING_DURATION_MS),
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { if (state.isRecording) state.amplitudeLevel else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                        trackColor = MaterialTheme.colorScheme.surfaceContainer,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.isRecording) {
                        Button(
                            onClick = onStopRecording,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.profiles_record_stop))
                        }
                    } else {
                        OutlinedButton(
                            onClick = onStartRecording,
                            enabled = !state.isSaving,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = stringResource(
                                    if (state.recordedAudio == null) {
                                        R.string.profiles_record_start
                                    } else {
                                        R.string.profiles_record_rerecord
                                    },
                                ),
                            )
                        }
                    }

                    if (!state.isRecording && state.recordedAudio != null) {
                        OutlinedButton(
                            onClick = if (isPlaying) onStopPlayback else onPreview,
                            enabled = !state.isSaving,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(
                                text = stringResource(
                                    if (isPlaying) R.string.home_tts_stop else R.string.profiles_preview,
                                ),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.profileName,
                    onValueChange = onNameChanged,
                    enabled = !state.isSaving,
                    label = { Text(stringResource(R.string.profiles_name_label)) },
                    placeholder = { Text(stringResource(R.string.profiles_name_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = state.canSave,
                shape = MaterialTheme.shapes.medium,
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(text = stringResource(R.string.profiles_saving))
                } else {
                    Text(text = stringResource(R.string.profiles_save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSaving,
            ) {
                Text(text = stringResource(R.string.profiles_cancel))
            }
        },
    )
}

internal fun formatDurationSeconds(durationMs: Long): String {
    val totalSeconds = (durationMs / 100L) / 10.0
    return String.format(Locale.US, "%.1f", totalSeconds)
}
