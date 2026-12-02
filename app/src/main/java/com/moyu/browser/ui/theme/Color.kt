package com.moyu.browser.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Edge 风格配色：品牌蓝 + 中性灰
val Primary = Color(0xFF0F6CBD)
val OnPrimary = Color.White
val PrimaryContainer = Color(0xFFD9EAFB)
val OnPrimaryContainer = Color(0xFF0A3D6B)

val Secondary = Color(0xFF5B7FA6)
val Background = Color(0xFFF5F6F8)
val Surface = Color(0xFFFFFFFF)
val SurfaceVariant = Color(0xFFEDEFF2)
val OnSurface = Color(0xFF1B1B1F)
val OnSurfaceVariant = Color(0xFF5F6368)
val Success = Color(0xFF2E7D5B)
val Error = Color(0xFFC42B1C)
val Warning = Color(0xFF9A6700)
val Outline = Color(0xFFD8DBE0)

val DarkPrimary = Color(0xFF479EF5)
val DarkSuccess = Color(0xFF66BB9A)
val DarkError = Color(0xFFFF8A80)
val DarkWarning = Color(0xFFFFD180)

@Composable
fun successColor(): Color = if (isSystemInDarkTheme()) DarkSuccess else Success

@Composable
fun errorColor(): Color = if (isSystemInDarkTheme()) DarkError else Error

@Composable
fun warningColor(): Color = if (isSystemInDarkTheme()) DarkWarning else Warning
