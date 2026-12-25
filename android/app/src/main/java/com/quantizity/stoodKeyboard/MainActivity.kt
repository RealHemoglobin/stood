package com.quantizity.stoodKeyboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.ui.navigation.StoodApp
import com.quantizity.stoodKeyboard.ui.theme.StoodTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as StoodApplication).container

        setContent {
            val settings by appContainer.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            StoodTheme(themeMode = settings.themeMode) {
                StoodApp(appContainer = appContainer)
            }
        }
    }
}
