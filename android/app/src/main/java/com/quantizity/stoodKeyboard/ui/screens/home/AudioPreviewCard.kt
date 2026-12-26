package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioPlaybackState
import com.quantizity.stoodKeyboard.domain.pipeline.GeneratedVoiceAudio
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import com.quantizity.stoodKeyboard.ui.components.StoodCard
import com.quantizity.stoodKeyboard.ui.components.StoodStatusBadge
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

    StoodCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_preview_title).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${generatedAudio.fileSizeKb} KB · .m4a",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = sectionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (generatedAudio.wasAutoDetected) {
                        StoodStatusBadge(
                            text = stringResource(
                                R.string.home_preview_detected_badge,
                                stringResource(generatedAudio.sourceLanguage.displayNameRes()),
                                generatedAudio.sourceLanguage.code.uppercase(Locale.ROOT),
                            ),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    text = generatedAudio.synthesizedText,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledIconButton(
                        onClick = onTogglePlayback,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(38.dp),
                    ) {
                        if (isPlaying) {
                            Icon(
                                painter = painterResource(R.drawable.ic_pause),
                                contentDescription = stringResource(R.string.home_preview_pause),
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = stringResource(R.string.home_preview_play),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    val sliderMax = totalDurationMs.coerceAtLeast(1L).toFloat()
                    Slider(
                        value = currentPositionMs.toFloat().coerceIn(0f, sliderMax),
                        onValueChange = { value -> onSeek(value.toLong()) },
                        valueRange = 0f..sliderMax,
                        enabled = totalDurationMs > 0L,
                        modifier = Modifier.weight(1f),
                    )

                    Text(
                        text = "${formatDuration(currentPositionMs)} / ${formatDuration(totalDurationMs)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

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

            OutlinedButton(
                onClick = onShareClick,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp),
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
