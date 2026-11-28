package com.cyberfile.app.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.cyberfile.app.R

sealed class BottomNavItem(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    data object Home : BottomNavItem("home", R.string.nav_home, Icons.Filled.Home)
    data object Files : BottomNavItem("files", R.string.nav_files, Icons.Filled.Folder)
    data object Settings : BottomNavItem("settings", R.string.nav_settings, Icons.Filled.Settings)

    companion object {
        // Must stay lazy: an eager list can capture a still-uninitialized object (null) and crash at launch.
        val items: List<BottomNavItem> by lazy { listOf(Home, Files, Settings) }
    }
}
