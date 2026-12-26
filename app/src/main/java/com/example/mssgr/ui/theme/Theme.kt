package com.example.mssgr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    background = Color(0xFF0A1C1B),
    surface = Color(0xFF142D2A),
    surfaceVariant = Color(0xFF25403C),
    primary = Color(0xFF8DE0A6),
    onPrimary = Color(0xFF09241E),
    secondary = Color(0xFF8DE0A6),
    onSecondary = Color(0xFF09241E),
    tertiary = Color(0xFF8DE0A6),
    onTertiary = Color(0xFF09241E),
    onBackground = Color(0xFFF2F2F2),
    onSurface = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFFC1D5CD),
    primaryContainer = Color(0xFF205940),
    onPrimaryContainer = Color(0xFFDBFFEA),
    surfaceContainerHigh = Color(0xFF1D3834),
    surfaceContainer = Color(0xFF19332F),
    error = Color(0xFFFFAAA4)
)

private val LightColorScheme = lightColorScheme(
    background = Color(0xFFE7F2ED),
    surface = Color(0xFFF9FFFB),
    surfaceVariant = Color(0xFFDAEAE2),
    primary = Color(0xFF11633F),
    onPrimary = Color.White,
    secondary = Color(0xFF11633F),
    onSecondary = Color.White,
    tertiary = Color(0xFF11633F),
    onTertiary = Color.White,
    onBackground = Color(0xFF102D26),
    onSurface = Color(0xFF102D26),
    onSurfaceVariant = Color(0xFF435F55),
    primaryContainer = Color(0xFFB9F3CF),
    onPrimaryContainer = Color(0xFF092E20),
    surfaceContainerHigh = Color(0xFFF0FBF5),
    surfaceContainer = Color(0xFFE9F6EE),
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
