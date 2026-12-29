package com.quantizity.stoodKeyboard.ui.screens.languages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import com.quantizity.stoodKeyboard.ui.components.IsoCodeBadge
import com.quantizity.stoodKeyboard.ui.components.StoodCard
import com.quantizity.stoodKeyboard.ui.components.StoodSectionHeader
import java.util.Locale

@Composable
fun LanguagesScreen(
    uiState: LanguagesUiState,
    onDownloadLanguage: (SupportedLanguage) -> Unit,
    onCancelDownload: (SupportedLanguage) -> Unit = {},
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
    val packStatuses = remember(uiState.languagePacks) {
        uiState.languagePacks.associate { it.language to it.status }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.languages_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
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
                packStatuses = packStatuses,
                onInputTextChange = onInputTextChange,
                onSourceLanguageSelect = onSourceLanguageSelect,
                onTargetLanguageSelect = onTargetLanguageSelect,
                onSwapLanguages = onSwapLanguages,
                onTranslateClick = onTranslateClick,
                onClearTranslation = onClearTranslation,
            )
        }

        item {
            StoodSectionHeader(title = stringResource(R.string.languages_packs_section_title))
        }

        items(uiState.languagePacks, key = { it.language.code }) { pack ->
            LanguagePackRow(
                pack = pack,
                onDownloadClick = { onDownloadLanguage(pack.language) },
                onCancelDownloadClick = { onCancelDownload(pack.language) },
                onDeleteClick = { onRequestDeleteLanguage(pack.language) },
            )
        }
    }

    uiState.pendingDeleteLanguage?.let { language ->
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = MaterialTheme.shapes.extraLarge,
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
                Button(
                    onClick = onConfirmDeleteLanguage,
                    shape = MaterialTheme.shapes.medium,
                ) {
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
    val progress = if (uiState.totalCount > 0) {
        uiState.downloadedCount.toFloat() / uiState.totalCount.toFloat()
    } else {
        0f
    }

    StoodCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
    ) {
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
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.languages_summary_downloaded,
                            uiState.downloadedCount,
                            uiState.totalCount,
                        ),
                        style = MaterialTheme.typography.titleLarge,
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
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.languages_refresh_button),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )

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
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(R.string.languages_mobile_data_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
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
    onCancelDownloadClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    StoodCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IsoCodeBadge(
                    code = pack.language.code,
                    selected = pack.status == LanguagePackStatus.DOWNLOADED,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = stringResource(pack.language.displayNameRes()),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when (pack.status) {
                    LanguagePackStatus.NOT_DOWNLOADED -> {
                        Button(
                            onClick = onDownloadClick,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(
                                text = stringResource(R.string.languages_action_download),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    LanguagePackStatus.DOWNLOADING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                            )
                            OutlinedButton(
                                onClick = onCancelDownloadClick,
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Text(
                                    text = stringResource(R.string.profiles_cancel),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    LanguagePackStatus.DOWNLOADED -> {
                        OutlinedButton(
                            onClick = onDeleteClick,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(
                                text = stringResource(R.string.languages_action_delete),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (pack.status == LanguagePackStatus.DOWNLOADING) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                )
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
    StoodCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
        contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        },
        borderColor = if (isError) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)
        },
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
