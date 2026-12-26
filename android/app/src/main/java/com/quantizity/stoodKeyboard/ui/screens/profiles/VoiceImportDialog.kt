package com.quantizity.stoodKeyboard.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.ui.common.asString
import java.util.Locale

@Composable
fun VoiceImportDialog(
    state: ImportDraftState,
    isPlaying: Boolean,
    onLanguageSelected: (SupportedLanguage) -> Unit,
    onTranscriptChanged: (String) -> Unit,
    onNameChanged: (String) -> Unit,
    onPreview: () -> Unit,
    onStopPlayback: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onDismiss() },
        title = { Text(text = stringResource(R.string.profiles_import_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.isDecoding) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.profiles_import_decoding),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else if (state.decodedAudio != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(
                                R.string.profiles_import_file_info,
                                state.decodedAudio.displayName ?: stringResource(R.string.profiles_import_unnamed_file),
                                formatDurationSeconds(state.decodedAudio.durationMs),
                                state.decodedAudio.sampleRateHz,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = if (isPlaying) onStopPlayback else onPreview,
                            enabled = !state.isSaving,
                        ) {
                            Text(
                                text = stringResource(
                                    if (isPlaying) R.string.home_tts_stop else R.string.profiles_preview,
                                ),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.profiles_import_language_label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SupportedLanguage.entries) { language ->
                            FilterChip(
                                selected = state.language == language,
                                onClick = { onLanguageSelected(language) },
                                enabled = !state.isSaving,
                                label = { Text(language.code.uppercase(Locale.ROOT)) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.transcript,
                        onValueChange = onTranscriptChanged,
                        enabled = !state.isSaving,
                        label = { Text(stringResource(R.string.profiles_import_transcript_label)) },
                        placeholder = { Text(stringResource(R.string.profiles_import_transcript_placeholder)) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                    )

                    OutlinedTextField(
                        value = state.profileName,
                        onValueChange = onNameChanged,
                        enabled = !state.isSaving,
                        label = { Text(stringResource(R.string.profiles_name_label)) },
                        placeholder = { Text(stringResource(R.string.profiles_name_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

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
