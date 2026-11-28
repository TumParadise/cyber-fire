package com.cyberfile.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = SoftBlue,
    onPrimaryContainer = PrimaryBlue,
    secondary = AccentBlue,
    background = PageBg,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    onSurfaceVariant = Muted,
    outlineVariant = Line,
    outline = Muted,
    surfaceVariant = SoftBlue,
    surfaceTint = PrimaryBlue,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = PageBg,
    secondaryContainer = SoftBlue,
    onSecondaryContainer = Ink
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color(0xFF0B1F33),
    primaryContainer = DarkSoftBlue,
    onPrimaryContainer = DarkPrimary,
    secondary = AccentBlue,
    background = DarkBg,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    onSurfaceVariant = DarkMuted,
    outlineVariant = DarkLine,
    outline = DarkMuted,
    surfaceVariant = DarkSoftBlue,
    surfaceTint = DarkPrimary,
    surfaceContainerLowest = DarkSurface,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurface,
    surfaceContainerHighest = DarkLine,
    secondaryContainer = DarkSoftBlue,
    onSecondaryContainer = DarkInk
)

@Composable
fun CyberFileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = CyberFileTypography,
        content = content
    )
}
