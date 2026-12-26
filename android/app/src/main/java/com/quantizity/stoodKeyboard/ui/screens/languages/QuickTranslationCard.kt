package com.quantizity.stoodKeyboard.ui.screens.languages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes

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
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LanguageDropdownSelector(
                    label = stringResource(R.string.languages_source_label),
                    selectedText = uiState.sourceLanguage?.let { stringResource(it.displayNameRes()) }
                        ?: stringResource(R.string.languages_auto_detect),
                    includeAutoDetect = true,
                    onSelect = onSourceLanguageSelect,
                    modifier = Modifier.weight(1f),
                )

                IconButton(
                    onClick = onSwapLanguages,
                    enabled = uiState.sourceLanguage != null || uiState.detectedSourceLanguage != null,
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.languages_swap_cd),
                    )
                }

                LanguageDropdownSelector(
                    label = stringResource(R.string.languages_target_label),
                    selectedText = stringResource(uiState.targetLanguage.displayNameRes()),
                    includeAutoDetect = false,
                    onSelect = { selected ->
                        if (selected != null) onTargetLanguageSelect(selected)
                    },
                    modifier = Modifier.weight(1f),
                )
            }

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
                    modifier = Modifier.weight(1f),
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
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.languages_result_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = MaterialTheme.shapes.small,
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

@Composable
private fun LanguageDropdownSelector(
    label: String,
    selectedText: String,
    includeAutoDetect: Boolean,
    onSelect: (SupportedLanguage?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = selectedText,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (includeAutoDetect) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.languages_auto_detect)) },
                    onClick = {
                        expanded = false
                        onSelect(null)
                    },
                )
                HorizontalDivider()
            }
            SupportedLanguage.entries.forEach { language ->
                DropdownMenuItem(
                    text = {
                        Text("${stringResource(language.displayNameRes())} (${language.code.uppercase()})")
                    },
                    onClick = {
                        expanded = false
                        onSelect(language)
                    },
                )
            }
        }
    }
}
