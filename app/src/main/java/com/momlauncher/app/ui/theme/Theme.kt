package com.momlauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// High-contrast dark theme: pure black background, bright yellow/white text
private val HighContrastDarkColors = darkColorScheme(
    primary = Color(0xFFFFEA00),       // Bright Yellow
    onPrimary = Color(0xFF000000),     // Black text on yellow
    secondary = Color(0xFF00E5FF),     // Bright Cyan
    onSecondary = Color(0xFF000000),
    background = Color(0xFF000000),    // Pure Black
    onBackground = Color(0xFFFFFFFF),  // Pure White
    surface = Color(0xFF1A1A1A),       // Dark Gray cards
    onSurface = Color(0xFFFFFFFF),
    error = Color(0xFFFF5252),
    onError = Color(0xFF000000)
)

// High-contrast light theme: pure white background, pure black text
private val HighContrastLightColors = lightColorScheme(
    primary = Color(0xFF0033CC),       // Deep Blue
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF006600),     // Deep Green
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),    // Pure White
    onBackground = Color(0xFF000000),  // Pure Black
    surface = Color(0xFFEEEEEE),       // Light Gray cards
    onSurface = Color(0xFF000000),
    error = Color(0xFFB00020),
    onError = Color(0xFFFFFFFF)
)

@Composable
fun MomLauncherTheme(
    highContrastDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (highContrastDark) HighContrastDarkColors else HighContrastLightColors
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
