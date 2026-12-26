package com.quantizity.stoodKeyboard.ime.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.ime.CompositionState
import com.quantizity.stoodKeyboard.ime.KeyboardPanelMode
import com.quantizity.stoodKeyboard.ime.KeyboardVoiceUiState
import com.quantizity.stoodKeyboard.ime.VoicePipelineUiStatus
import com.quantizity.stoodKeyboard.ui.common.asString
import java.util.Locale

private val TOP_BAR_HEIGHT = 46.dp

/**
 * Barra superior compacta de Stood Keyboard.
 * Muestra controles de idioma/perfil/generación, progreso cancelable,
 * mini barra de resultado (Play/Stop, Enviar, Descartar) o error recuperable.
 */
@Composable
fun KeyboardTopBar(
    compositionState: CompositionState,
    voiceUiState: KeyboardVoiceUiState,
    onLanguageChipClick: () -> Unit,
    onProfileChipClick: () -> Unit,
    onGenerateClick: () -> Unit,
    onCancelClick: () -> Unit,
    onTogglePreviewClick: () -> Unit,
    onSendClick: () -> Unit,
    onDiscardClick: () -> Unit,
    onDismissErrorClick: () -> Unit,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(TOP_BAR_HEIGHT),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        when (val status = voiceUiState.pipelineStatus) {
            is VoicePipelineUiStatus.Idle -> IdleTopBarContent(
                compositionState = compositionState,
                voiceUiState = voiceUiState,
                onLanguageChipClick = onLanguageChipClick,
                onProfileChipClick = onProfileChipClick,
                onGenerateClick = onGenerateClick,
                onOpenApp = onOpenApp,
            )

            is VoicePipelineUiStatus.LoadingEngine -> ProgressTopBarContent(
                label = stringResource(R.string.ime_voice_stage_loading),
                onCancelClick = onCancelClick,
            )

            is VoicePipelineUiStatus.Processing -> ProgressTopBarContent(
                label = when (status.stage) {
                    PipelineStage.TRANSLATING -> stringResource(R.string.ime_voice_stage_translating)
                    PipelineStage.SYNTHESIZING -> stringResource(R.string.ime_voice_stage_synthesizing)
                    PipelineStage.ENCODING -> stringResource(R.string.ime_voice_stage_encoding)
                },
                onCancelClick = onCancelClick,
            )

            is VoicePipelineUiStatus.Ready -> ReadyTopBarContent(
                status = status,
                isSending = voiceUiState.isSending,
                onTogglePreviewClick = onTogglePreviewClick,
                onSendClick = onSendClick,
                onDiscardClick = onDiscardClick,
                onDismissSendError = onDismissErrorClick,
            )

            is VoicePipelineUiStatus.Error -> ErrorTopBarContent(
                message = status.message.asString(),
                canOpenApp = status.canOpenApp,
                onOpenApp = onOpenApp,
                onDismissClick = onDismissErrorClick,
            )
        }
    }
}

@Composable
private fun IdleTopBarContent(
    compositionState: CompositionState,
    voiceUiState: KeyboardVoiceUiState,
    onLanguageChipClick: () -> Unit,
    onProfileChipClick: () -> Unit,
    onGenerateClick: () -> Unit,
    onOpenApp: () -> Unit,
) {
    val sourceLabel = voiceUiState.sourceLanguage?.code?.uppercase(Locale.ROOT)
        ?: stringResource(R.string.ime_voice_auto)
    val targetLabel = voiceUiState.targetLanguage.code.uppercase(Locale.ROOT)
    val langPairText = stringResource(R.string.ime_voice_lang_pair, sourceLabel, targetLabel)
    val profileText = voiceUiState.activeVoiceProfile?.name
        ?: stringResource(R.string.ime_voice_default_profile)
    val canGenerate = compositionState.isReadyForVoice && !compositionState.isSensitiveField

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        CompactSelectorChip(
            text = langPairText,
            selected = voiceUiState.panelMode == KeyboardPanelMode.LANGUAGE_PICKER,
            onClick = onLanguageChipClick,
        )

        CompactSelectorChip(
            text = profileText,
            selected = voiceUiState.panelMode == KeyboardPanelMode.VOICE_PROFILE_PICKER,
            onClick = onProfileChipClick,
            modifier = Modifier.weight(1f, fill = false),
        )

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onGenerateClick,
            enabled = canGenerate,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(32.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = stringResource(R.string.ime_voice_generate_cd),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.ime_voice_generate_short),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp),
            )
        }

        IconButton(
            onClick = onOpenApp,
            modifier = Modifier.size(30.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = stringResource(R.string.ime_topbar_open_app),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun CompactSelectorChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val border = if (selected) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        modifier = modifier
            .height(30.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProgressTopBarContent(
    label: String,
    onCancelClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onCancelClick,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            modifier = Modifier.height(30.dp),
        ) {
            Text(
                text = stringResource(R.string.ime_voice_cancel),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReadyTopBarContent(
    status: VoicePipelineUiStatus.Ready,
    isSending: Boolean,
    onTogglePreviewClick: () -> Unit,
    onSendClick: () -> Unit,
    onDiscardClick: () -> Unit,
    onDismissSendError: () -> Unit,
) {
    val durationSec = String.format(Locale.getDefault(), "%.1f", status.audio.audioDurationMs / 1000f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            modifier = Modifier
                .size(32.dp)
                .clickable(enabled = !isSending, onClick = onTogglePreviewClick),
            shape = RoundedCornerShape(8.dp),
            color = if (status.isPlayingPreview) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (status.isPlayingPreview) {
                    Text(
                        text = "■",
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.ime_voice_play_cd),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = status.sendErrorMessage != null, onClick = onDismissSendError),
        ) {
            if (status.sendErrorMessage != null) {
                Text(
                    text = status.sendErrorMessage.asString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = status.audio.synthesizedText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.ime_voice_duration_sec, durationSec),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        Button(
            onClick = onSendClick,
            enabled = !isSending,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(32.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            if (isSending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.ime_voice_send),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }

        IconButton(
            onClick = onDiscardClick,
            enabled = !isSending,
            modifier = Modifier.size(30.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.ime_voice_discard_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun ErrorTopBarContent(
    message: String,
    canOpenApp: Boolean,
    onOpenApp: () -> Unit,
    onDismissClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (canOpenApp) {
            TextButton(
                onClick = onOpenApp,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp),
            ) {
                Text(
                    text = stringResource(R.string.ime_voice_open_app_action),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(
            onClick = onDismissClick,
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.ime_voice_dismiss_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
