package com.momlauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// White-on-black high-contrast theme
private val WhiteHighContrastColors = darkColorScheme(
    primary = Color(0xFFFFFFFF),       // Pure White
    onPrimary = Color(0xFF000000),     // Black text on white
    secondary = Color(0xFFFFFFFF),     // Pure White
    onSecondary = Color(0xFF000000),
    background = Color(0xFF000000),    // Pure Black
    onBackground = Color(0xFFFFFFFF),  // Pure White
    surface = Color(0xFF121212),       // Near-black cards
    onSurface = Color(0xFFFFFFFF),
    error = Color(0xFFFF5252),
    onError = Color(0xFF000000)
)

@Composable
fun MomLauncherTheme(
    highContrastDark: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WhiteHighContrastColors,
        content = content
    )
}
