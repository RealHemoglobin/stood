package com.quantizity.stoodKeyboard.ui.screens.profiles

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import com.quantizity.stoodKeyboard.ui.common.asString
import java.util.Locale

@Composable
fun VoiceProfilesScreen(
    uiState: VoiceProfilesUiState,
    onOpenRecorder: () -> Unit,
    onDismissRecorder: () -> Unit,
    onRecordingLanguageSelected: (SupportedLanguage) -> Unit,
    onRecordingTranscriptChanged: (String) -> Unit,
    onRecordingNameChanged: (String) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onPreviewRecordedAudio: () -> Unit,
    onSaveRecordedProfile: () -> Unit,
    onImportFileSelected: (Uri) -> Unit,
    onDismissImportDialog: () -> Unit,
    onImportLanguageSelected: (SupportedLanguage) -> Unit,
    onImportTranscriptChanged: (String) -> Unit,
    onImportNameChanged: (String) -> Unit,
    onPreviewImportedAudio: () -> Unit,
    onSaveImportedProfile: () -> Unit,
    onSelectActiveProfile: (VoiceProfile) -> Unit,
    onRequestRenameProfile: (VoiceProfile) -> Unit,
    onRenameDraftChanged: (String) -> Unit,
    onDismissRenameDialog: () -> Unit,
    onConfirmRenameProfile: () -> Unit,
    onRequestDeleteProfile: (VoiceProfile) -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteProfile: () -> Unit,
    onQuickTestProfileSelected: (String) -> Unit,
    onQuickTestLanguageSelected: (SupportedLanguage) -> Unit,
    onQuickTestTextChanged: (String) -> Unit,
    onRunQuickTest: () -> Unit,
    onStopPlayback: () -> Unit,
    onClearFeedback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showPermissionDeniedDialog by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onOpenRecorder()
        } else {
            showPermissionDeniedDialog = true
        }
    }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportFileSelected(uri)
        }
    }

    val activeProfileId = uiState.resolvedActiveProfile?.id

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.profiles_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = stringResource(R.string.profiles_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!uiState.isEncoderAvailable) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.profiles_encoder_missing_warning),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val hasPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPermission) {
                            onOpenRecorder()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.profiles_action_record))
                }
                OutlinedButton(
                    onClick = { importDocumentLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.profiles_action_import))
                }
            }
        }

        if (uiState.lastCreatedProfileName != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.profiles_created_success, uiState.lastCreatedProfileName),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearFeedback) {
                                Text(text = stringResource(R.string.profiles_dismiss))
                            }
                        }
                        if (uiState.lastCreatedWarnings.isNotEmpty()) {
                            uiState.lastCreatedWarnings.forEach { warning ->
                                Text(
                                    text = "• ${warningMessage(warning)}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.errorMessage != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(
                        text = uiState.errorMessage.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.profiles_section_user),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        if (uiState.userProfiles.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.profiles_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.profiles_empty_body),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        } else {
            items(uiState.userProfiles, key = { it.id }) { profile ->
                VoiceProfileCard(
                    profile = profile,
                    isActive = profile.id == activeProfileId,
                    onSelect = { onSelectActiveProfile(profile) },
                    onRename = { onRequestRenameProfile(profile) },
                    onDelete = { onRequestDeleteProfile(profile) },
                )
            }
        }

        if (uiState.builtInProfiles.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.profiles_section_built_in),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(uiState.builtInProfiles, key = { it.id }) { profile ->
                VoiceProfileCard(
                    profile = profile,
                    isActive = profile.id == activeProfileId,
                    onSelect = { onSelectActiveProfile(profile) },
                    onRename = null,
                    onDelete = null,
                )
            }
        }

        item {
            VoiceQuickTestSection(
                profiles = uiState.allProfiles,
                selectedProfile = uiState.resolvedQuickTestProfile,
                quickTest = uiState.quickTest,
                engineState = uiState.engineState,
                isPlaying = uiState.isPlayingAudio,
                canTest = uiState.canTestVoice,
                onProfileSelected = onQuickTestProfileSelected,
                onLanguageSelected = onQuickTestLanguageSelected,
                onTextChanged = onQuickTestTextChanged,
                onRunTest = onRunQuickTest,
                onStopPlayback = onStopPlayback,
            )
        }
    }

    if (uiState.recording.isVisible) {
        VoiceRecorderDialog(
            state = uiState.recording,
            isPlaying = uiState.isPlayingAudio,
            onLanguageSelected = onRecordingLanguageSelected,
            onTranscriptChanged = onRecordingTranscriptChanged,
            onNameChanged = onRecordingNameChanged,
            onStartRecording = onStartRecording,
            onStopRecording = onStopRecording,
            onPreview = onPreviewRecordedAudio,
            onStopPlayback = onStopPlayback,
            onSave = onSaveRecordedProfile,
            onDismiss = onDismissRecorder,
        )
    }

    if (uiState.importDraft.isVisible) {
        VoiceImportDialog(
            state = uiState.importDraft,
            isPlaying = uiState.isPlayingAudio,
            onLanguageSelected = onImportLanguageSelected,
            onTranscriptChanged = onImportTranscriptChanged,
            onNameChanged = onImportNameChanged,
            onPreview = onPreviewImportedAudio,
            onStopPlayback = onStopPlayback,
            onSave = onSaveImportedProfile,
            onDismiss = onDismissImportDialog,
        )
    }

    val renameDialog = uiState.renameDialog
    if (renameDialog != null) {
        AlertDialog(
            onDismissRequest = onDismissRenameDialog,
            title = { Text(text = stringResource(R.string.profiles_rename_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameDialog.draftName,
                        onValueChange = onRenameDraftChanged,
                        label = { Text(stringResource(R.string.profiles_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (renameDialog.errorMessage != null) {
                        Text(
                            text = renameDialog.errorMessage.asString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = onConfirmRenameProfile) {
                    Text(text = stringResource(R.string.profiles_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRenameDialog) {
                    Text(text = stringResource(R.string.profiles_cancel))
                }
            },
        )
    }

    val pendingDelete = uiState.pendingDeleteProfile
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            title = { Text(text = stringResource(R.string.profiles_delete_title)) },
            text = {
                Text(text = stringResource(R.string.profiles_delete_body, pendingDelete.name))
            },
            confirmButton = {
                Button(onClick = onConfirmDeleteProfile) {
                    Text(text = stringResource(R.string.profiles_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteDialog) {
                    Text(text = stringResource(R.string.profiles_cancel))
                }
            },
        )
    }

    if (showPermissionDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDeniedDialog = false },
            title = { Text(text = stringResource(R.string.profiles_mic_permission_title)) },
            text = { Text(text = stringResource(R.string.profiles_mic_permission_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionDeniedDialog = false
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(intent)
                    },
                ) {
                    Text(text = stringResource(R.string.profiles_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDeniedDialog = false }) {
                    Text(text = stringResource(R.string.profiles_cancel))
                }
            },
        )
    }
}

@Composable
private fun VoiceProfileCard(
    profile: VoiceProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (isActive) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = stringResource(R.string.profiles_active_badge),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                val sourceLabel = when (profile.source) {
                    VoiceProfileSource.RECORDED -> stringResource(R.string.profiles_source_recorded)
                    VoiceProfileSource.IMPORTED -> stringResource(R.string.profiles_source_imported)
                    VoiceProfileSource.BUILT_IN -> stringResource(R.string.profiles_source_built_in)
                }
                val details = if (profile.durationMs > 0L) {
                    "$sourceLabel · ${profile.languageCode.uppercase(Locale.ROOT)} · ${formatDurationSeconds(profile.durationMs)} s"
                } else {
                    "$sourceLabel · ${profile.languageCode.uppercase(Locale.ROOT)}"
                }
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!isActive) {
                TextButton(onClick = onSelect) {
                    Text(text = stringResource(R.string.profiles_use_default))
                }
            }
            if (onRename != null) {
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.profiles_rename_title),
                    )
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.profiles_delete_title),
                    )
                }
            }
        }
    }
}

@Composable
private fun warningMessage(warning: VoiceQualityWarning): String = when (warning) {
    VoiceQualityWarning.SHORT -> stringResource(R.string.profiles_warn_short)
    VoiceQualityWarning.LONG -> stringResource(R.string.profiles_warn_long)
    VoiceQualityWarning.EDGE_NOISE -> stringResource(R.string.profiles_warn_edge_noise)
    VoiceQualityWarning.TIMING -> stringResource(R.string.profiles_warn_timing)
    VoiceQualityWarning.TRANSCRIPT -> stringResource(R.string.profiles_warn_transcript)
    VoiceQualityWarning.NOISY -> stringResource(R.string.profiles_warn_noisy)
    VoiceQualityWarning.PHONE -> stringResource(R.string.profiles_warn_phone)
    VoiceQualityWarning.ECHO -> stringResource(R.string.profiles_warn_echo)
}
