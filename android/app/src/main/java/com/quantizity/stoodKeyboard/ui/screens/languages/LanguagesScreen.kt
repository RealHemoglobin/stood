package com.quantizity.stoodKeyboard.ui.screens.languages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import java.util.Locale

@Composable
fun LanguagesScreen(
    uiState: LanguagesUiState,
    onDownloadLanguage: (SupportedLanguage) -> Unit,
    onRequestDeleteLanguage: (SupportedLanguage) -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteLanguage: () -> Unit,
    onSetAllowMobileData: (Boolean) -> Unit,
    onRefreshModels: () -> Unit,
    onClearModelFeedback: () -> Unit,
    onInputTextChange: (String) -> Unit,
    onSourceLanguageSelect: (SupportedLanguage?) -> Unit,
    onTargetLanguageSelect: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onTranslateClick: () -> Unit,
    onClearTranslation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                modifier = Modifier.padding(bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.languages_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = stringResource(R.string.languages_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            StorageSummaryCard(
                uiState = uiState,
                onSetAllowMobileData = onSetAllowMobileData,
                onRefreshModels = onRefreshModels,
            )
        }

        uiState.modelActionError?.let { error ->
            item {
                FeedbackBanner(
                    message = error.asString(),
                    isError = true,
                    onDismiss = onClearModelFeedback,
                )
            }
        }

        uiState.modelActionSuccess?.let { message ->
            item {
                FeedbackBanner(
                    message = message.asString(),
                    isError = false,
                    onDismiss = onClearModelFeedback,
                )
            }
        }

        item {
            QuickTranslationCard(
                uiState = uiState,
                onInputTextChange = onInputTextChange,
                onSourceLanguageSelect = onSourceLanguageSelect,
                onTargetLanguageSelect = onTargetLanguageSelect,
                onSwapLanguages = onSwapLanguages,
                onTranslateClick = onTranslateClick,
                onClearTranslation = onClearTranslation,
            )
        }

        item {
            Text(
                text = stringResource(R.string.languages_packs_section_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        items(uiState.languagePacks, key = { it.language.code }) { pack ->
            LanguagePackRow(
                pack = pack,
                onDownloadClick = { onDownloadLanguage(pack.language) },
                onDeleteClick = { onRequestDeleteLanguage(pack.language) },
            )
        }
    }

    uiState.pendingDeleteLanguage?.let { language ->
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            title = { Text(stringResource(R.string.languages_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.languages_delete_body,
                        stringResource(language.displayNameRes()),
                    ),
                )
            },
            confirmButton = {
                Button(onClick = onConfirmDeleteLanguage) {
                    Text(stringResource(R.string.languages_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteDialog) {
                    Text(stringResource(R.string.profiles_cancel))
                }
            },
        )
    }
}

@Composable
private fun StorageSummaryCard(
    uiState: LanguagesUiState,
    onSetAllowMobileData: (Boolean) -> Unit,
    onRefreshModels: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(
                            R.string.languages_summary_downloaded,
                            uiState.downloadedCount,
                            uiState.totalCount,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val storageLabel = if (uiState.totalStorageBytes > 0L) {
                        val mb = uiState.totalStorageBytes / (1024.0 * 1024.0)
                        stringResource(
                            R.string.languages_summary_storage_real,
                            String.format(Locale.US, "%.1f", mb),
                        )
                    } else {
                        stringResource(
                            R.string.languages_summary_storage_estimated,
                            uiState.estimatedTotalMb,
                        )
                    }
                    Text(
                        text = storageLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TextButton(
                    onClick = onRefreshModels,
                    enabled = !uiState.isRefreshing,
                ) {
                    if (uiState.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.languages_refresh_button))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.languages_mobile_data_title),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.languages_mobile_data_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.allowMobileDataForModels,
                    onCheckedChange = onSetAllowMobileData,
                )
            }
        }
    }
}

@Composable
private fun LanguagePackRow(
    pack: LanguagePackInfo,
    onDownloadClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = pack.language.code.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(pack.language.displayNameRes()),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val statusText = when (pack.status) {
                            LanguagePackStatus.DOWNLOADED -> stringResource(R.string.languages_status_downloaded)
                            LanguagePackStatus.DOWNLOADING -> stringResource(R.string.languages_status_downloading)
                            LanguagePackStatus.NOT_DOWNLOADED -> stringResource(R.string.languages_status_not_downloaded)
                        }
                        Text(
                            text = stringResource(
                                R.string.languages_pack_meta,
                                pack.language.nativeName,
                                statusText,
                                pack.estimatedSizeMb,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pack.status == LanguagePackStatus.DOWNLOADED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                when (pack.status) {
                    LanguagePackStatus.NOT_DOWNLOADED -> {
                        Button(onClick = onDownloadClick) {
                            Text(stringResource(R.string.languages_action_download))
                        }
                    }
                    LanguagePackStatus.DOWNLOADING -> {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                    LanguagePackStatus.DOWNLOADED -> {
                        OutlinedButton(onClick = onDeleteClick) {
                            Text(stringResource(R.string.languages_action_delete))
                        }
                    }
                }
            }

            if (pack.status == LanguagePackStatus.DOWNLOADING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun FeedbackBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Surface(
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.profiles_dismiss))
            }
        }
    }
}
