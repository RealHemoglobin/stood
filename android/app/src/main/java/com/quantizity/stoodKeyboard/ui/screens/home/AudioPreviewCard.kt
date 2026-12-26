package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioPlaybackState
import com.quantizity.stoodKeyboard.domain.pipeline.GeneratedVoiceAudio
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import java.util.Locale

@Composable
fun AudioPreviewCard(
    generatedAudio: GeneratedVoiceAudio,
    playbackState: AudioPlaybackState,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCurrentTrack = playbackState.filePath == generatedAudio.audioFile.absolutePath
    val totalDurationMs = if (isCurrentTrack && playbackState.durationMs > 0L) {
        playbackState.durationMs
    } else {
        generatedAudio.audioDurationMs
    }
    val currentPositionMs = if (isCurrentTrack) {
        playbackState.positionMs.coerceIn(0L, totalDurationMs.coerceAtLeast(0L))
    } else {
        0L
    }

    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.home_preview_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val sectionLabel = if (generatedAudio.wasTranslated) {
                    stringResource(
                        R.string.home_preview_translated_label,
                        stringResource(generatedAudio.targetLanguage.displayNameRes()),
                    )
                } else {
                    stringResource(
                        R.string.home_preview_direct_label,
                        stringResource(generatedAudio.targetLanguage.displayNameRes()),
                    )
                }
                Text(
                    text = sectionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = generatedAudio.synthesizedText,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (generatedAudio.wasAutoDetected) {
                    AssistChip(
                        onClick = {},
                        enabled = false,
                        label = {
                            Text(
                                text = stringResource(
                                    R.string.home_preview_detected_badge,
                                    stringResource(generatedAudio.sourceLanguage.displayNameRes()),
                                    generatedAudio.sourceLanguage.code,
                                ),
                            )
                        },
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalIconButton(onClick = onTogglePlayback) {
                    if (isPlaying) {
                        Icon(
                            painter = painterResource(R.drawable.ic_pause),
                            contentDescription = stringResource(R.string.home_preview_pause),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.home_preview_play),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    val sliderMax = totalDurationMs.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = currentPositionMs.toFloat().coerceIn(0f, sliderMax),
                        onValueChange = { value -> onSeek(value.toLong()) },
                        valueRange = 0f..sliderMax,
                        enabled = totalDurationMs > 0L,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDuration(currentPositionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatDuration(totalDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home_preview_metrics_size, generatedAudio.fileSizeKb),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val timesText = if (generatedAudio.wasTranslated) {
                    stringResource(
                        R.string.home_preview_metrics_times,
                        generatedAudio.translationTimeMs,
                        generatedAudio.synthesisTimeMs,
                        generatedAudio.encodingTimeMs,
                    )
                } else {
                    stringResource(
                        R.string.home_preview_metrics_times_direct,
                        generatedAudio.synthesisTimeMs,
                        generatedAudio.encodingTimeMs,
                    )
                }
                Text(
                    text = timesText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Button(
                onClick = onShareClick,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(18.dp),
                )
                Text(text = stringResource(R.string.home_preview_share))
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) / 1_000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
