package com.quantizity.stoodKeyboard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.quantizity.stoodKeyboard.domain.model.ThemeMode

private val LightColorScheme = lightColorScheme(
    primary = StoodTealLight,
    onPrimary = StoodOnTealLight,
    primaryContainer = StoodTealContainerLight,
    onPrimaryContainer = StoodOnTealContainerLight,
    secondary = StoodSlateLight,
    onSecondary = StoodOnSlateLight,
    secondaryContainer = StoodSlateContainerLight,
    onSecondaryContainer = StoodOnSlateContainerLight,
    tertiary = StoodOfflineLight,
    onTertiary = StoodOnOfflineLight,
    tertiaryContainer = StoodOfflineContainerLight,
    onTertiaryContainer = StoodOnOfflineContainerLight,
    background = StoodBackgroundLight,
    onBackground = StoodOnBackgroundLight,
    surface = StoodSurfaceLight,
    onSurface = StoodOnSurfaceLight,
    surfaceVariant = StoodSurfaceVariantLight,
    onSurfaceVariant = StoodOnSurfaceVariantLight,
    surfaceContainerLowest = StoodSurfaceContainerLowestLight,
    surfaceContainerLow = StoodSurfaceContainerLowLight,
    surfaceContainer = StoodSurfaceContainerLight,
    surfaceContainerHigh = StoodSurfaceContainerHighLight,
    surfaceContainerHighest = StoodSurfaceContainerHighestLight,
    outline = StoodOutlineLight,
    outlineVariant = StoodOutlineVariantLight,
    error = StoodErrorLight,
    onError = StoodOnErrorLight,
    errorContainer = StoodErrorContainerLight,
    onErrorContainer = StoodOnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = StoodTealDark,
    onPrimary = StoodOnTealDark,
    primaryContainer = StoodTealContainerDark,
    onPrimaryContainer = StoodOnTealContainerDark,
    secondary = StoodSlateDark,
    onSecondary = StoodOnSlateDark,
    secondaryContainer = StoodSlateContainerDark,
    onSecondaryContainer = StoodOnSlateContainerDark,
    tertiary = StoodOfflineDark,
    onTertiary = StoodOnOfflineDark,
    tertiaryContainer = StoodOfflineContainerDark,
    onTertiaryContainer = StoodOnOfflineContainerDark,
    background = StoodBackgroundDark,
    onBackground = StoodOnBackgroundDark,
    surface = StoodSurfaceDark,
    onSurface = StoodOnSurfaceDark,
    surfaceVariant = StoodSurfaceVariantDark,
    onSurfaceVariant = StoodOnSurfaceVariantDark,
    surfaceContainerLowest = StoodSurfaceContainerLowestDark,
    surfaceContainerLow = StoodSurfaceContainerLowDark,
    surfaceContainer = StoodSurfaceContainerDark,
    surfaceContainerHigh = StoodSurfaceContainerHighDark,
    surfaceContainerHighest = StoodSurfaceContainerHighestDark,
    outline = StoodOutlineDark,
    outlineVariant = StoodOutlineVariantDark,
    error = StoodErrorDark,
    onError = StoodOnErrorDark,
    errorContainer = StoodErrorContainerDark,
    onErrorContainer = StoodOnErrorContainerDark,
)

@Composable
fun StoodTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
        typography = StoodTypography,
        shapes = StoodShapes,
        content = content,
    )
}
