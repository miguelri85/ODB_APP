package com.elmscanner.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Good = Color(0xFF2E9E5B)
val Warn = Color(0xFFE6A100)
val Bad = Color(0xFFD84040)
val InfoBlue = Color(0xFF3A8DDE)

private val Dark = darkColorScheme(
    primary = Color(0xFF4FC3F7),
    onPrimary = Color(0xFF00222F),
    secondary = Color(0xFFFF8A50),
    background = Color(0xFF101418),
    surface = Color(0xFF161B21),
    surfaceVariant = Color(0xFF222932),
    onSurfaceVariant = Color(0xFFB8C2CC),
)

private val Light = lightColorScheme(
    primary = Color(0xFF0277BD),
    secondary = Color(0xFFE64A19),
)

@Composable
fun ElmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
