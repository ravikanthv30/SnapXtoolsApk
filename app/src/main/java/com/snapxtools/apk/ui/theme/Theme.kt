package com.snapxtools.apk.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF58A6FF),
    secondary = Color(0xFF2EA043),
    tertiary = Color(0xFFD29922),
    background = Color(0xFF0F1115),
    surface = Color(0xFF171B22),
    surfaceVariant = Color(0xFF1F2530),
    onBackground = Color(0xFFE6EDF3),
    onSurface = Color(0xFFE6EDF3),
    onSurfaceVariant = Color(0xFF9AA6B8),
    outline = Color(0xFF2C3545),
    error = Color(0xFFF85149),
)

@Composable
fun SnapXtoolsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
