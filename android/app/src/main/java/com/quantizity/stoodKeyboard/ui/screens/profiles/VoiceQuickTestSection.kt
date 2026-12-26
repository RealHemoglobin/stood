package com.quantizity.stoodKeyboard.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes

@Composable
fun VoiceQuickTestSection(
    profiles: List<VoiceProfile>,
    selectedProfile: VoiceProfile?,
    quickTest: QuickTestState,
    engineState: TtsEngineState,
    isPlaying: Boolean,
    canTest: Boolean,
    onProfileSelected: (String) -> Unit,
    onLanguageSelected: (SupportedLanguage) -> Unit,
    onTextChanged: (String) -> Unit,
    onRunTest: () -> Unit,
    onStopPlayback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.profiles_quick_test_title),
                style = MaterialTheme.typography.titleMedium,
            )

            if (profiles.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(profiles, key = { it.id }) { profile ->
                        FilterChip(
                            selected = selectedProfile?.id == profile.id,
                            onClick = { onProfileSelected(profile.id) },
                            label = { Text(profile.name) },
                        )
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SupportedLanguage.entries) { language ->
                    FilterChip(
                        selected = quickTest.language == language,
                        onClick = { onLanguageSelected(language) },
                        label = { Text("${stringResource(language.displayNameRes())} (${language.code})") },
                    )
                }
            }

            OutlinedTextField(
                value = quickTest.text,
                onValueChange = onTextChanged,
                label = { Text(stringResource(R.string.profiles_quick_test_input_label)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRunTest,
                    enabled = canTest,
                    modifier = Modifier.weight(1f),
                ) {
                    if (engineState is TtsEngineState.Synthesizing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text(text = stringResource(R.string.home_tts_synthesizing))
                    } else {
                        Text(text = stringResource(R.string.profiles_quick_test_button))
                    }
                }

                if (isPlaying) {
                    OutlinedButton(onClick = onStopPlayback) {
                        Text(text = stringResource(R.string.home_tts_stop))
                    }
                }
            }

            if (quickTest.lastSynthesisTimeMs != null && quickTest.lastAudioDurationMs != null) {
                Text(
                    text = stringResource(
                        R.string.profiles_quick_test_metrics,
                        quickTest.lastSynthesisTimeMs,
                        quickTest.lastAudioDurationMs,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (quickTest.errorMessage != null) {
                Text(
                    text = quickTest.errorMessage.asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
