package com.mimi.app.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MimiDarkColorScheme = darkColorScheme(
    primary = MimiBlue,
    onPrimary = Color.White,
    primaryContainer = MimiViolet,
    onPrimaryContainer = Color.White,
    secondary = MimiCyan,
    onSecondary = Color.Black,
    secondaryContainer = MimiCharcoal,
    onSecondaryContainer = Color.White,
    tertiary = MimiMagenta,
    onTertiary = Color.White,
    background = MimiBlack,
    onBackground = MimiTextPrimary,
    surface = MimiCharcoal,
    onSurface = MimiTextPrimary,
    surfaceVariant = MimiCharcoal,
    onSurfaceVariant = MimiTextSecondary,
    outline = Color(0xFF3A3A3C),
    error = Color(0xFFFF5A5F),
    onError = Color.White,
)

@Composable
fun MimiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MimiDarkColorScheme,
        typography = MimiTypography,
        content = content,
    )
}
