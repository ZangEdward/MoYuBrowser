package com.moyu.browser.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Primary,
    onPrimary = OnPrimary,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Secondary,
    background = Background,
    onBackground = OnSurface,
    surface = Surface,
    onSurface = OnSurface,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = OnSurfaceVariant,
    outline = Outline
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color(0xFF003366),
    primaryContainer = Color(0xFF124477),
    onPrimaryContainer = Color(0xFFCBE3FC),
    secondary = Color(0xFF9DBCF0),
    background = Color(0xFF1B1B1F),
    onBackground = Color(0xFFF3F3F5),
    surface = Color(0xFF29292E),
    onSurface = Color(0xFFF3F3F5),
    surfaceVariant = Color(0xFF35353B),
    onSurfaceVariant = Color(0xFFB8B9C0),
    outline = Color(0xFF4A4A52)
)

@Composable
fun MoYuBrowserTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        content = content
    )
}
