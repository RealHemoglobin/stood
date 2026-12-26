package com.quantizity.stoodKeyboard.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.quantizity.stoodKeyboard.R

sealed class StoodDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector? = null,
    @DrawableRes val iconRes: Int? = null,
) {
    data object Home : StoodDestination(
        route = "home",
        labelRes = R.string.nav_home,
        icon = Icons.Filled.Home,
    )

    data object VoiceProfiles : StoodDestination(
        route = "voice_profiles",
        labelRes = R.string.nav_profiles,
        icon = Icons.Filled.Person,
    )

    data object Languages : StoodDestination(
        route = "languages",
        labelRes = R.string.nav_languages,
        iconRes = R.drawable.ic_translate,
    )

    data object Settings : StoodDestination(
        route = "settings",
        labelRes = R.string.nav_settings,
        icon = Icons.Filled.Settings,
    )

    companion object {
        val bottomBarDestinations: List<StoodDestination> = listOf(
            Home,
            VoiceProfiles,
            Languages,
            Settings,
        )
    }
}
