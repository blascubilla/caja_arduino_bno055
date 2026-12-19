package com.geocota3d.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val scheme = darkColorScheme(
    primary = Color(0xFF58A6FF),
    onPrimary = Color(0xFF00213F),
    secondary = Color(0xFF66BD63),
    tertiary = Color(0xFFF46D43),
    error = Color(0xFFFF7B72),
    background = Color(0xFF0D1117),
    surface = Color(0xFF0D1117),
    surfaceVariant = Color(0xFF161B22),
    surfaceContainer = Color(0xFF161B22),
    surfaceContainerHigh = Color(0xFF1C2128),
    onSurface = Color(0xFFE6EDF3),
    onSurfaceVariant = Color(0xFF8B949E),
    outline = Color(0xFF30363D),
)

@Composable
fun GeoCotaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

object Palette {
    val low = Color(0xFFD7191C)
    val high = Color(0xFF2B83BA)
    val warn = Color(0xFFFF7B00)
    val water = Color(0xFF1E88E5)
    val highlight = Color(0xFFFFEB3B)
}
