package com.quantizity.stoodKeyboard.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.quantizity.stoodKeyboard.di.AppContainer
import com.quantizity.stoodKeyboard.ime.ImeStatusChecker
import com.quantizity.stoodKeyboard.ui.screens.home.HomeScreen
import com.quantizity.stoodKeyboard.ui.screens.home.HomeViewModel
import com.quantizity.stoodKeyboard.ui.screens.languages.LanguagesScreen
import com.quantizity.stoodKeyboard.ui.screens.languages.LanguagesViewModel
import com.quantizity.stoodKeyboard.ui.screens.onboarding.OnboardingScreen
import com.quantizity.stoodKeyboard.ui.screens.onboarding.OnboardingViewModel
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceProfilesScreen
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceProfilesViewModel
import com.quantizity.stoodKeyboard.ui.screens.settings.SettingsScreen
import com.quantizity.stoodKeyboard.ui.screens.settings.SettingsViewModel

@Composable
fun StoodApp(
    appContainer: AppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val loadedSettings by appContainer.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = null,
    )
    var showOnboardingManually by remember { mutableStateOf(false) }

    val settingsSnapshot = loadedSettings
    if (settingsSnapshot == null) {
        Surface(modifier = modifier.fillMaxSize()) {}
        return
    }

    val voiceProfilesViewModel: VoiceProfilesViewModel = viewModel(
        factory = VoiceProfilesViewModel.factory(
            voiceProfileRepository = appContainer.voiceProfileRepository,
            settingsRepository = appContainer.settingsRepository,
            ttsEngine = appContainer.ttsEngine,
            audioPlayer = appContainer.audioPlayer,
            audioRecorder = appContainer.audioRecorder,
            audioFileDecoder = appContainer.audioFileDecoder,
            builtInProfilesProvider = appContainer::loadBuiltInVoiceProfiles,
            storageSpaceChecker = appContainer.storageSpaceChecker,
            onEngineActivity = appContainer.ttsEngineMemoryManager::notifyEngineActivity,
        ),
    )
    val voiceProfilesUiState by voiceProfilesViewModel.uiState.collectAsStateWithLifecycle()

    val shouldShowOnboarding = !settingsSnapshot.onboardingCompleted || showOnboardingManually
    if (shouldShowOnboarding) {
        val onboardingViewModel: OnboardingViewModel = viewModel(
            factory = OnboardingViewModel.factory(
                settingsRepository = appContainer.settingsRepository,
                modelStorage = appContainer.modelStorage,
                storageSpaceChecker = appContainer.storageSpaceChecker,
                voiceProfileRepository = appContainer.voiceProfileRepository,
                builtInProfilesProvider = appContainer::loadBuiltInVoiceProfiles,
                languageModelManager = appContainer.languageModelManager,
                ttsEngine = appContainer.ttsEngine,
                onCompletedCallback = {
                    showOnboardingManually = false
                },
            ),
        )
        val onboardingUiState by onboardingViewModel.uiState.collectAsStateWithLifecycle()

        OnboardingScreen(
            uiState = onboardingUiState,
            voiceProfilesUiState = voiceProfilesUiState,
            onNextStep = onboardingViewModel::nextStep,
            onPreviousStep = onboardingViewModel::previousStep,
            onSkipStep = onboardingViewModel::skipCurrentStep,
            onVerifyModel = onboardingViewModel::verifyAndPrepareModel,
            onMicrophonePermissionResult = onboardingViewModel::onMicrophonePermissionResult,
            onOpenRecorder = voiceProfilesViewModel::openRecorder,
            onDismissRecorder = voiceProfilesViewModel::dismissRecorder,
            onRecordingLanguageSelected = voiceProfilesViewModel::onRecordingLanguageSelected,
            onRecordingTranscriptChanged = voiceProfilesViewModel::onRecordingTranscriptChanged,
            onRecordingNameChanged = voiceProfilesViewModel::onRecordingNameChanged,
            onStartRecording = voiceProfilesViewModel::startRecording,
            onStopRecording = voiceProfilesViewModel::stopRecording,
            onPreviewRecordedAudio = voiceProfilesViewModel::previewRecordedAudio,
            onSaveRecordedProfile = voiceProfilesViewModel::saveRecordedProfile,
            onImportFileSelected = voiceProfilesViewModel::onImportFileSelected,
            onDismissImportDialog = voiceProfilesViewModel::dismissImportDialog,
            onImportLanguageSelected = voiceProfilesViewModel::onImportLanguageSelected,
            onImportTranscriptChanged = voiceProfilesViewModel::onImportTranscriptChanged,
            onImportNameChanged = voiceProfilesViewModel::onImportNameChanged,
            onPreviewImportedAudio = voiceProfilesViewModel::previewImportedAudio,
            onSaveImportedProfile = voiceProfilesViewModel::saveImportedProfile,
            onStopPlayback = voiceProfilesViewModel::stopPlayback,
            onDownloadLanguage = onboardingViewModel::downloadLanguage,
            onSetAllowMobileData = onboardingViewModel::setAllowMobileData,
            onClearLanguageError = onboardingViewModel::clearLanguageError,
            onRefreshImeStatus = {
                onboardingViewModel.refreshImeStatus(ImeStatusChecker.getStatus(context))
            },
            onFinish = onboardingViewModel::completeOnboarding,
            modifier = modifier,
        )
        return
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            settingsRepository = appContainer.settingsRepository,
            modelStorage = appContainer.modelStorage,
            ttsEngine = appContainer.ttsEngine,
        ),
    )
    val settings by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val modelCheckState by settingsViewModel.modelCheckState.collectAsStateWithLifecycle()
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            ttsEngine = appContainer.ttsEngine,
            audioFilePlayer = appContainer.audioFilePlayer,
            voiceTranslationPipeline = appContainer.voiceTranslationPipeline,
            voiceProfileRepository = appContainer.voiceProfileRepository,
            settingsRepository = appContainer.settingsRepository,
            builtInProfilesProvider = appContainer::loadBuiltInVoiceProfiles,
            storageSpaceChecker = appContainer.storageSpaceChecker,
            onEngineActivity = appContainer.ttsEngineMemoryManager::notifyEngineActivity,
        ),
    )
    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val languagesViewModel: LanguagesViewModel = viewModel(
        factory = LanguagesViewModel.factory(
            languageModelManager = appContainer.languageModelManager,
            translationService = appContainer.translationService,
            settingsRepository = appContainer.settingsRepository,
            storageSpaceChecker = appContainer.storageSpaceChecker,
            networkStatusProvider = appContainer.networkStatusProvider,
        ),
    )
    val languagesUiState by languagesViewModel.uiState.collectAsStateWithLifecycle()

    val languagePackStatuses = remember(languagesUiState.languagePacks) {
        languagesUiState.languagePacks.associate { it.language to it.status }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 0.dp,
                ) {
                    StoodDestination.bottomBarDestinations.forEach { destination ->
                        val selected = currentDestination?.hierarchy?.any {
                            it.route == destination.route
                        } == true
                        val label = stringResource(destination.labelRes)
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                if (destination.icon != null) {
                                    Icon(imageVector = destination.icon, contentDescription = null)
                                } else if (destination.iconRes != null) {
                                    Icon(
                                        painter = painterResource(destination.iconRes),
                                        contentDescription = null,
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = StoodDestination.Home.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(StoodDestination.Home.route) {
                HomeScreen(
                    uiState = homeUiState,
                    languagePackStatuses = languagePackStatuses,
                    onInputTextChanged = homeViewModel::onInputTextChanged,
                    onSourceLanguageSelected = homeViewModel::onSourceLanguageSelected,
                    onTargetLanguageSelected = homeViewModel::onTargetLanguageSelected,
                    onSwapLanguages = homeViewModel::onSwapLanguages,
                    onVoiceProfileSelected = homeViewModel::onVoiceProfileSelected,
                    onGenerateAudio = homeViewModel::generateAudio,
                    onCancelGeneration = homeViewModel::cancelGeneration,
                    onTogglePlayback = homeViewModel::togglePlayback,
                    onSeekPlayback = homeViewModel::seekPlayback,
                    onShareError = homeViewModel::reportShareError,
                    onNavigateToLanguages = {
                        navController.navigate(StoodDestination.Languages.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onRetryInit = homeViewModel::initializeEngine,
                )
            }
            composable(StoodDestination.VoiceProfiles.route) {
                VoiceProfilesScreen(
                    uiState = voiceProfilesUiState,
                    onOpenRecorder = voiceProfilesViewModel::openRecorder,
                    onDismissRecorder = voiceProfilesViewModel::dismissRecorder,
                    onRecordingLanguageSelected = voiceProfilesViewModel::onRecordingLanguageSelected,
                    onRecordingTranscriptChanged = voiceProfilesViewModel::onRecordingTranscriptChanged,
                    onRecordingNameChanged = voiceProfilesViewModel::onRecordingNameChanged,
                    onStartRecording = voiceProfilesViewModel::startRecording,
                    onStopRecording = voiceProfilesViewModel::stopRecording,
                    onPreviewRecordedAudio = voiceProfilesViewModel::previewRecordedAudio,
                    onSaveRecordedProfile = voiceProfilesViewModel::saveRecordedProfile,
                    onImportFileSelected = voiceProfilesViewModel::onImportFileSelected,
                    onDismissImportDialog = voiceProfilesViewModel::dismissImportDialog,
                    onImportLanguageSelected = voiceProfilesViewModel::onImportLanguageSelected,
                    onImportTranscriptChanged = voiceProfilesViewModel::onImportTranscriptChanged,
                    onImportNameChanged = voiceProfilesViewModel::onImportNameChanged,
                    onPreviewImportedAudio = voiceProfilesViewModel::previewImportedAudio,
                    onSaveImportedProfile = voiceProfilesViewModel::saveImportedProfile,
                    onSelectActiveProfile = voiceProfilesViewModel::selectActiveProfile,
                    onRequestRenameProfile = voiceProfilesViewModel::requestRenameProfile,
                    onRenameDraftChanged = voiceProfilesViewModel::onRenameDraftChanged,
                    onDismissRenameDialog = voiceProfilesViewModel::dismissRenameDialog,
                    onConfirmRenameProfile = voiceProfilesViewModel::confirmRenameProfile,
                    onRequestDeleteProfile = voiceProfilesViewModel::requestDeleteProfile,
                    onDismissDeleteDialog = voiceProfilesViewModel::dismissDeleteDialog,
                    onConfirmDeleteProfile = voiceProfilesViewModel::confirmDeleteProfile,
                    onQuickTestProfileSelected = voiceProfilesViewModel::onQuickTestProfileSelected,
                    onQuickTestLanguageSelected = voiceProfilesViewModel::onQuickTestLanguageSelected,
                    onQuickTestTextChanged = voiceProfilesViewModel::onQuickTestTextChanged,
                    onRunQuickTest = voiceProfilesViewModel::runQuickTest,
                    onStopPlayback = voiceProfilesViewModel::stopPlayback,
                    onClearFeedback = voiceProfilesViewModel::clearFeedback,
                )
            }
            composable(StoodDestination.Languages.route) {
                LanguagesScreen(
                    uiState = languagesUiState,
                    onDownloadLanguage = languagesViewModel::downloadLanguage,
                    onCancelDownload = languagesViewModel::cancelDownload,
                    onRequestDeleteLanguage = languagesViewModel::requestDeleteLanguage,
                    onDismissDeleteDialog = languagesViewModel::dismissDeleteDialog,
                    onConfirmDeleteLanguage = languagesViewModel::confirmDeleteLanguage,
                    onSetAllowMobileData = languagesViewModel::setAllowMobileData,
                    onRefreshModels = languagesViewModel::refreshModels,
                    onClearModelFeedback = languagesViewModel::clearModelFeedback,
                    onInputTextChange = languagesViewModel::onInputTextChange,
                    onSourceLanguageSelect = languagesViewModel::onSourceLanguageSelect,
                    onTargetLanguageSelect = languagesViewModel::onTargetLanguageSelect,
                    onSwapLanguages = languagesViewModel::onSwapLanguages,
                    onTranslateClick = languagesViewModel::onTranslateClick,
                    onClearTranslation = languagesViewModel::onClearTranslation,
                )
            }
            composable(StoodDestination.Settings.route) {
                SettingsScreen(
                    settings = settings,
                    onThemeModeSelected = settingsViewModel::setThemeMode,
                    onSwipeTypingToggled = settingsViewModel::setSwipeTypingEnabled,
                    modelCheckState = modelCheckState,
                    onRerunOnboarding = { showOnboardingManually = true },
                    onVerifyModel = settingsViewModel::verifyModelIntegrity,
                )
            }
        }
    }
}
