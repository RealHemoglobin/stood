package com.quantizity.stoodKeyboard.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import com.quantizity.stoodKeyboard.ui.components.LanguageSelectorButton
import com.quantizity.stoodKeyboard.ui.components.StoodCard
import com.quantizity.stoodKeyboard.ui.components.VoiceProfileSelectorCard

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
    StoodCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.profiles_quick_test_title),
                style = MaterialTheme.typography.titleMedium,
            )

            if (profiles.isNotEmpty()) {
                VoiceProfileSelectorCard(
                    profiles = profiles,
                    activeProfile = selectedProfile,
                    onVoiceProfileSelected = { onProfileSelected(it.id) },
                )
            }

            LanguageSelectorButton(
                label = stringResource(R.string.home_tts_language_label),
                selectedLanguage = quickTest.language,
                includeAutoDetect = false,
                onLanguageSelected = { selected ->
                    if (selected != null) onLanguageSelected(selected)
                },
                modifier = Modifier.fillMaxWidth(),
            )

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
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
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
                    OutlinedButton(
                        onClick = onStopPlayback,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.heightIn(min = 46.dp),
                    ) {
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
