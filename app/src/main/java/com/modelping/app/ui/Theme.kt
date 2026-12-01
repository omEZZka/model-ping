package com.modelping.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF3563E9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE6FF),
    onPrimaryContainer = Color(0xFF122A6B),
    secondary = Color(0xFF0F766E),
    surface = Color(0xFFF6F8FA),
    onSurface = Color(0xFF17202F),
    surfaceVariant = Color(0xFFE8EDF4),
    onSurfaceVariant = Color(0xFF52637A),
    error = Color(0xFFC6262E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9DB8FF),
    onPrimary = Color(0xFF0A1B44),
    primaryContainer = Color(0xFF1A2F66),
    onPrimaryContainer = Color(0xFFDDE6FF),
    secondary = Color(0xFF5EEAD4),
    surface = Color(0xFF10151F),
    onSurface = Color(0xFFE7EDF6),
    surfaceVariant = Color(0xFF222C3C),
    onSurfaceVariant = Color(0xFFA7B5C8),
    error = Color(0xFFFF8A86),
)

@Composable
fun ModelPingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
