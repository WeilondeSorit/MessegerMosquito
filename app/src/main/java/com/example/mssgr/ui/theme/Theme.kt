package com.example.mssgr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    background = Color(0xFF2C2C2E),
    surface = Color(0xFF2C2C2E),
    primary = Color(0xFFB8C8F5),
    onPrimary = Color(0xFF20283A),
    secondary = Color(0xFF2C2C2E),
    tertiary = Color(0xFF2C2C2E),
    onBackground = Color.White,
    onSurface = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White
)

private val LightColorScheme = lightColorScheme(
    background = Color(0xFFE0E0E0),
    surface = Color(0xFFE0E0E0),
    primary = Color(0xFF345D9B),
    onPrimary = Color.White,
    secondary = Color(0xFFE0E0E0),
    tertiary = Color(0xFFE0E0E0),
    onBackground = Color.Black,
    onSurface = Color.Black,
    onSecondary = Color.Black,
    onTertiary = Color.Black
)

@Composable
fun MssgrTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
