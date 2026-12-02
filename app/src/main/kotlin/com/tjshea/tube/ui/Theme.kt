package com.tjshea.tube.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Red = Color(0xFFE53935)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF6B63), onPrimary = Color(0xFF3A0100),
    background = Color(0xFF0F0F10), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF0F0F10), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF232326), onSurfaceVariant = Color(0xFFB8B8BD),
    surfaceContainer = Color(0xFF1A1A1C), surfaceContainerHigh = Color(0xFF232326),
    error = Color(0xFFFFB4AB),
)
private val Light = lightColorScheme(
    primary = Red, onPrimary = Color.White,
    background = Color(0xFFFAFAFA), surface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFEBEBEE), surfaceContainer = Color(0xFFF1F1F3),
)

/** Static colour scheme: dynamic colour needs Android 12+, the tablet runs Android 10. */
@Composable
fun TubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
