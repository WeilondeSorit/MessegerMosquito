package com.example.mssgr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    background = Color(0xFF2C2C2E),
    surface = Color(0xFF353538),
    surfaceVariant = Color(0xFF45454A),
    primary = Color(0xFF8DE0A6),
    onPrimary = Color(0xFF8DE0A6),
    secondary = Color(0xFF8DE0A6),
    onSecondary = Color(0xFF8DE0A6),
    tertiary = Color(0xFF8DE0A6),
    onTertiary = Color(0xFF8DE0A6),
    onBackground = Color(0xFFF2F2F2),
    onSurface = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFFD4D4D4),
    error = Color(0xFFFF7777)
)

private val LightColorScheme = lightColorScheme(
    background = Color(0xFFE0E0E0),
    surface = Color(0xFFE8E8E8),
    surfaceVariant = Color(0xFFD0D0D0),
    primary = Color(0xFF176B36),
    onPrimary = Color(0xFF176B36),
    secondary = Color(0xFF176B36),
    onSecondary = Color(0xFF176B36),
    tertiary = Color(0xFF176B36),
    onTertiary = Color(0xFF176B36),
    onBackground = Color(0xFF202020),
    onSurface = Color(0xFF202020),
    onSurfaceVariant = Color(0xFF383838),
    error = Color(0xFFB3261E)
)

@Composable
fun MssgrTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content
    )
}
