package com.quantizity.stoodKeyboard.ui.screens.languages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import com.quantizity.stoodKeyboard.ui.components.LanguagePairBar
import com.quantizity.stoodKeyboard.ui.components.StoodCard

@Composable
fun QuickTranslationCard(
    uiState: LanguagesUiState,
    onInputTextChange: (String) -> Unit,
    onSourceLanguageSelect: (SupportedLanguage?) -> Unit,
    onTargetLanguageSelect: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onTranslateClick: () -> Unit,
    onClearTranslation: () -> Unit,
    modifier: Modifier = Modifier,
    packStatuses: Map<SupportedLanguage, LanguagePackStatus> = emptyMap(),
) {
    StoodCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.languages_quick_test_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.languages_quick_test_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            LanguagePairBar(
                sourceLanguage = uiState.sourceLanguage,
                targetLanguage = uiState.targetLanguage,
                canSwap = uiState.sourceLanguage != null || uiState.detectedSourceLanguage != null,
                wrapInCard = false,
                packStatuses = packStatuses,
                onSourceLanguageSelected = onSourceLanguageSelect,
                onTargetLanguageSelected = onTargetLanguageSelect,
                onSwapLanguages = onSwapLanguages,
            )

            OutlinedTextField(
                value = uiState.inputText,
                onValueChange = onInputTextChange,
                label = { Text(stringResource(R.string.languages_input_label)) },
                placeholder = { Text(stringResource(R.string.languages_input_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onTranslateClick,
                    enabled = !uiState.isTranslating && uiState.inputText.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                ) {
                    if (uiState.isTranslating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(text = stringResource(R.string.languages_translate_button))
                    }
                }
                if (uiState.inputText.isNotEmpty() || uiState.translatedText != null) {
                    TextButton(onClick = onClearTranslation) {
                        Text(text = stringResource(R.string.languages_clear_button))
                    }
                }
            }

            uiState.translationError?.let { error ->
                val context = LocalContext.current
                val errorText = when (error) {
                    is TranslationErrorUi.ModelsNotDownloaded -> stringResource(
                        R.string.languages_error_models_missing,
                        error.missingLanguages.joinToString {
                            "${context.getString(it.displayNameRes())} (${it.code.uppercase()})"
                        },
                    )
                    TranslationErrorUi.LanguageNotDetected ->
                        stringResource(R.string.languages_error_not_detected)
                    is TranslationErrorUi.UnsupportedDetectedLanguage -> stringResource(
                        R.string.languages_error_unsupported_detected,
                        error.languageTag,
                    )
                    TranslationErrorUi.EmptyText ->
                        stringResource(R.string.languages_error_empty_text)
                    is TranslationErrorUi.Generic -> error.message.asString()
                }
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            uiState.translatedText?.let { translated ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.languages_result_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = translated,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val detected = uiState.detectedSourceLanguage
                        if (uiState.wasAutoDetected && detected != null) {
                            Text(
                                text = stringResource(
                                    R.string.languages_detected_badge,
                                    stringResource(detected.displayNameRes()),
                                    detected.code.uppercase(),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        uiState.translationTimeMs?.let { elapsed ->
                            Text(
                                text = stringResource(R.string.languages_latency_ms, elapsed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
