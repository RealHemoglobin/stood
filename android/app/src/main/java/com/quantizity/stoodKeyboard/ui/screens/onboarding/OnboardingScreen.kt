package com.quantizity.stoodKeyboard.ui.screens.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ime.ImeStatusChecker
import com.quantizity.stoodKeyboard.ui.common.asString
import com.quantizity.stoodKeyboard.ui.common.displayNameRes
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceImportDialog
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceProfilesUiState
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceRecorderDialog

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    voiceProfilesUiState: VoiceProfilesUiState,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onSkipStep: () -> Unit,
    onVerifyModel: () -> Unit,
    onMicrophonePermissionResult: (granted: Boolean, permanentlyDenied: Boolean) -> Unit,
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
    onStopPlayback: () -> Unit,
    onDownloadLanguage: (SupportedLanguage) -> Unit,
    onSetAllowMobileData: (Boolean) -> Unit,
    onClearLanguageError: () -> Unit,
    onRefreshImeStatus: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val activity = context as? androidx.activity.ComponentActivity
        val shouldShowRationale = activity?.shouldShowRequestPermissionRationale(
            Manifest.permission.RECORD_AUDIO,
        ) ?: false
        onMicrophonePermissionResult(
            granted,
            !granted && !shouldShowRationale,
        )
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportFileSelected(uri)
        }
    }

    LaunchedEffect(Unit) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            onMicrophonePermissionResult(true, false)
        }
        onRefreshImeStatus()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    onMicrophonePermissionResult(true, false)
                }
                onRefreshImeStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            OnboardingBottomBar(
                uiState = uiState,
                onBack = onPreviousStep,
                onSkip = onSkipStep,
                onNext = onNextStep,
                onFinish = onFinish,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Indicador de progreso superior
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.onboarding_step_indicator,
                        uiState.currentStep.stepNumber,
                        OnboardingStep.totalSteps,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                LinearProgressIndicator(
                    progress = { uiState.currentStep.stepNumber.toFloat() / OnboardingStep.totalSteps.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            when (uiState.currentStep) {
                OnboardingStep.WELCOME -> WelcomeStepContent()
                OnboardingStep.MODEL_CHECK -> ModelCheckStepContent(
                    modelStatus = uiState.modelStatus,
                    availableStorageBytes = uiState.availableStorageBytes,
                    onRetry = onVerifyModel,
                )
                OnboardingStep.VOICE_PROFILE -> VoiceProfileStepContent(
                    uiState = uiState,
                    onRequestMicPermission = {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onOpenAppSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(intent)
                    },
                    onRecordClick = {
                        if (uiState.hasMicrophonePermission) {
                            onOpenRecorder()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onImportClick = {
                        importFileLauncher.launch(arrayOf("audio/*"))
                    },
                    onUseBuiltInClick = onSkipStep,
                )
                OnboardingStep.LANGUAGES -> LanguagesStepContent(
                    uiState = uiState,
                    onDownloadLanguage = onDownloadLanguage,
                    onSetAllowMobileData = onSetAllowMobileData,
                    onClearError = onClearLanguageError,
                )
                OnboardingStep.KEYBOARD_SETUP -> KeyboardSetupStepContent(
                    uiState = uiState,
                    onOpenImeSettings = { ImeStatusChecker.openInputMethodSettings(context) },
                    onShowImePicker = { ImeStatusChecker.showInputMethodPicker(context) },
                )
            }
        }
    }

    if (voiceProfilesUiState.recording.isVisible) {
        VoiceRecorderDialog(
            state = voiceProfilesUiState.recording,
            isPlaying = voiceProfilesUiState.isPlayingAudio,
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

    if (voiceProfilesUiState.importDraft.isVisible) {
        VoiceImportDialog(
            state = voiceProfilesUiState.importDraft,
            isPlaying = voiceProfilesUiState.isPlayingAudio,
            onLanguageSelected = onImportLanguageSelected,
            onTranscriptChanged = onImportTranscriptChanged,
            onNameChanged = onImportNameChanged,
            onPreview = onPreviewImportedAudio,
            onStopPlayback = onStopPlayback,
            onSave = onSaveImportedProfile,
            onDismiss = onDismissImportDialog,
        )
    }
}

@Composable
private fun OnboardingBottomBar(
    uiState: OnboardingUiState,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!uiState.isFirstStep) {
                TextButton(onClick = onBack) {
                    Text(text = stringResource(R.string.onboarding_back))
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            if (uiState.currentStep.isOptional) {
                TextButton(onClick = onSkip) {
                    Text(text = stringResource(R.string.onboarding_skip))
                }
            }
            Button(
                onClick = if (uiState.isLastStep) onFinish else onNext,
                enabled = uiState.canAdvanceFromCurrentStep && !uiState.isCompleting,
            ) {
                Text(
                    text = if (uiState.isLastStep) {
                        stringResource(R.string.onboarding_finish)
                    } else {
                        stringResource(R.string.onboarding_next)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WelcomeStepContent() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.onboarding_welcome_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureBulletCard(
            icon = Icons.Default.Lock,
            text = stringResource(R.string.onboarding_welcome_bullet_privacy),
        )
        FeatureBulletCard(
            icon = Icons.Default.PlayArrow,
            text = stringResource(R.string.onboarding_welcome_bullet_voice),
        )
        FeatureBulletCard(
            icon = Icons.Default.Info,
            text = stringResource(R.string.onboarding_welcome_bullet_translate),
        )
    }
}

@Composable
private fun FeatureBulletCard(
    icon: ImageVector,
    text: String,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ModelCheckStepContent(
    modelStatus: OnboardingModelStatus,
    availableStorageBytes: Long,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.onboarding_model_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.onboarding_model_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (availableStorageBytes != Long.MAX_VALUE) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.Build, contentDescription = null)
                    Text(
                        text = stringResource(
                            R.string.onboarding_model_storage_available,
                            InsufficientStorageException.formatMb(availableStorageBytes),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (modelStatus) {
                    OnboardingModelStatus.Idle,
                    OnboardingModelStatus.Checking,
                    -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            Text(
                                text = stringResource(R.string.onboarding_model_checking),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    is OnboardingModelStatus.Ready -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = if (modelStatus.repairedFiles.isNotEmpty()) {
                                    stringResource(
                                        R.string.onboarding_model_ready_repaired,
                                        modelStatus.repairedFiles.size,
                                    )
                                } else {
                                    stringResource(
                                        R.string.onboarding_model_ready,
                                        modelStatus.checkedFilesCount,
                                    )
                                },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    is OnboardingModelStatus.InsufficientStorage -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = stringResource(
                                    R.string.onboarding_model_insufficient_space,
                                    InsufficientStorageException.formatMb(modelStatus.requiredBytes),
                                    InsufficientStorageException.formatMb(modelStatus.availableBytes),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Button(onClick = onRetry) {
                            Text(text = stringResource(R.string.onboarding_retry))
                        }
                    }
                    is OnboardingModelStatus.Error -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = modelStatus.message.asString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Button(onClick = onRetry) {
                            Text(text = stringResource(R.string.onboarding_retry))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceProfileStepContent(
    uiState: OnboardingUiState,
    onRequestMicPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRecordClick: () -> Unit,
    onImportClick: () -> Unit,
    onUseBuiltInClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.onboarding_voice_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.onboarding_voice_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (uiState.hasMicrophonePermission) {
                            Icons.Default.CheckCircle
                        } else {
                            Icons.Default.Info
                        },
                        contentDescription = null,
                        tint = if (uiState.hasMicrophonePermission) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = if (uiState.hasMicrophonePermission) {
                            stringResource(R.string.onboarding_voice_mic_granted)
                        } else {
                            stringResource(R.string.onboarding_voice_mic_denied)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                if (!uiState.hasMicrophonePermission) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestMicPermission) {
                            Text(text = stringResource(R.string.onboarding_voice_request_mic))
                        }
                        if (uiState.microphonePermissionPermanentlyDenied) {
                            OutlinedButton(onClick = onOpenAppSettings) {
                                Text(text = stringResource(R.string.onboarding_voice_open_app_settings))
                            }
                        }
                    }
                }
            }
        }

        if (uiState.userProfiles.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = stringResource(
                            R.string.onboarding_voice_existing_count,
                            uiState.userProfiles.size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onRecordClick,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = stringResource(R.string.onboarding_voice_record_action))
            }
            OutlinedButton(
                onClick = onImportClick,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = stringResource(R.string.onboarding_voice_import_action))
            }
        }

        TextButton(onClick = onUseBuiltInClick) {
            Text(text = stringResource(R.string.onboarding_voice_use_builtin))
        }
    }
}

@Composable
private fun LanguagesStepContent(
    uiState: OnboardingUiState,
    onDownloadLanguage: (SupportedLanguage) -> Unit,
    onSetAllowMobileData: (Boolean) -> Unit,
    onClearError: () -> Unit,
) {
    val recommended = uiState.languagePacks.filter { it.language in uiState.recommendedLanguages }
    val others = uiState.languagePacks.filter { it.language !in uiState.recommendedLanguages }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = stringResource(R.string.onboarding_languages_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.onboarding_languages_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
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

        uiState.languageErrorMessage?.let { errorMsg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = errorMsg.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearError) {
                        Text(text = stringResource(R.string.profiles_dismiss))
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.onboarding_languages_recommended),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        recommended.forEach { pack ->
            OnboardingLanguageRow(pack = pack, onDownload = { onDownloadLanguage(pack.language) })
        }

        Text(
            text = stringResource(R.string.onboarding_languages_others),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        others.forEach { pack ->
            OnboardingLanguageRow(pack = pack, onDownload = { onDownloadLanguage(pack.language) })
        }
    }
}

@Composable
private fun OnboardingLanguageRow(
    pack: LanguagePackInfo,
    onDownload: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(pack.language.displayNameRes()),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "~${pack.estimatedSizeMb} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (pack.status) {
                LanguagePackStatus.DOWNLOADED -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_languages_downloaded),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                LanguagePackStatus.DOWNLOADING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.onboarding_languages_downloading),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                LanguagePackStatus.NOT_DOWNLOADED -> {
                    OutlinedButton(onClick = onDownload) {
                        Text(text = stringResource(R.string.onboarding_languages_download))
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyboardSetupStepContent(
    uiState: OnboardingUiState,
    onOpenImeSettings: () -> Unit,
    onShowImePicker: () -> Unit,
) {
    val status = uiState.imeStatus
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = stringResource(R.string.onboarding_keyboard_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.onboarding_keyboard_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (status.isEnabled) Icons.Default.CheckCircle else Icons.Default.Settings,
                        contentDescription = null,
                        tint = if (status.isEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = stringResource(R.string.onboarding_keyboard_step1),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                OutlinedButton(
                    onClick = onOpenImeSettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.settings_keyboard_enable_button))
                }
            }
        }

        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (status.isSelected) Icons.Default.CheckCircle else Icons.Default.Settings,
                        contentDescription = null,
                        tint = if (status.isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = stringResource(R.string.onboarding_keyboard_step2),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Button(
                    onClick = onShowImePicker,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.settings_keyboard_select_button))
                }
            }
        }

        if (status.isEnabled && status.isSelected) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = stringResource(R.string.onboarding_keyboard_all_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}
