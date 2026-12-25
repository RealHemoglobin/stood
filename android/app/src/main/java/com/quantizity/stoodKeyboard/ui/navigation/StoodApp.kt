package com.quantizity.stoodKeyboard.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.quantizity.stoodKeyboard.di.AppContainer
import com.quantizity.stoodKeyboard.ui.screens.home.HomeScreen
import com.quantizity.stoodKeyboard.ui.screens.home.HomeViewModel
import com.quantizity.stoodKeyboard.ui.screens.languages.LanguagesScreen
import com.quantizity.stoodKeyboard.ui.screens.languages.LanguagesViewModel
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceProfilesScreen
import com.quantizity.stoodKeyboard.ui.screens.profiles.VoiceProfilesViewModel
import com.quantizity.stoodKeyboard.ui.screens.settings.SettingsScreen
import com.quantizity.stoodKeyboard.ui.screens.settings.SettingsViewModel

@Composable
fun StoodApp(
    appContainer: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(appContainer.settingsRepository),
    )
    val settings by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            ttsEngine = appContainer.ttsEngine,
            audioFilePlayer = appContainer.audioFilePlayer,
            voiceTranslationPipeline = appContainer.voiceTranslationPipeline,
            voiceProfileRepository = appContainer.voiceProfileRepository,
            settingsRepository = appContainer.settingsRepository,
            builtInProfilesProvider = appContainer::loadBuiltInVoiceProfiles,
        ),
    )
    val homeUiState by homeViewModel.uiState.collectAsStateWithLifecycle()
    val voiceProfilesViewModel: VoiceProfilesViewModel = viewModel(
        factory = VoiceProfilesViewModel.factory(
            voiceProfileRepository = appContainer.voiceProfileRepository,
            settingsRepository = appContainer.settingsRepository,
            ttsEngine = appContainer.ttsEngine,
            audioPlayer = appContainer.audioPlayer,
            audioRecorder = appContainer.audioRecorder,
            audioFileDecoder = appContainer.audioFileDecoder,
            builtInProfilesProvider = appContainer::loadBuiltInVoiceProfiles,
        ),
    )
    val voiceProfilesUiState by voiceProfilesViewModel.uiState.collectAsStateWithLifecycle()
    val languagesViewModel: LanguagesViewModel = viewModel(
        factory = LanguagesViewModel.factory(
            languageModelManager = appContainer.languageModelManager,
            translationService = appContainer.translationService,
            settingsRepository = appContainer.settingsRepository,
        ),
    )
    val languagesUiState by languagesViewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        bottomBar = {
            NavigationBar {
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
                        icon = { Icon(imageVector = destination.icon, contentDescription = label) },
                        label = { Text(text = label) },
                    )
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
                )
            }
        }
    }
}
