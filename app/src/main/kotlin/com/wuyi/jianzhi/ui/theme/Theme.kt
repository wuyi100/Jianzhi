package com.wuyi.jianzhi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3482FF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE9FF),
    onPrimaryContainer = Color(0xFF0B2E66),
    secondary = Color(0xFF5B6472),
    background = Color(0xFFF5F6F8),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF0F1F4),
    onBackground = Color(0xFF1A1A1C),
    onSurface = Color(0xFF1A1A1C),
    onSurfaceVariant = Color(0xFF6B6E76),
    outline = Color(0xFFD9DBE0),
    error = Color(0xFFD93025),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6EA8FF),
    onPrimary = Color(0xFF06224F),
    primaryContainer = Color(0xFF1E3A66),
    onPrimaryContainer = Color(0xFFDCE9FF),
    secondary = Color(0xFFA8B0BC),
    background = Color(0xFF0F0F10),
    surface = Color(0xFF1C1C1E),
    surfaceVariant = Color(0xFF262629),
    onBackground = Color(0xFFEDEDEF),
    onSurface = Color(0xFFEDEDEF),
    onSurfaceVariant = Color(0xFF9A9DA6),
    outline = Color(0xFF3A3B40),
    error = Color(0xFFFF6B5E),
)

@Composable
fun JianzhiTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
