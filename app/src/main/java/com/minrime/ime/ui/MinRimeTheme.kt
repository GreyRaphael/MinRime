package com.minrime.ime.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object MinRimeColors {
    val BgKeyboard = Color(0xFF121316)
    val BgToolbar = Color(0xFF17191E)
    val BgPanelCard = Color(0xFF1D2027)
    val KeySurface = Color(0xFF262A32)
    val KeySurfacePressed = Color(0xFF393F4C)
    val KeyFuncSurface = Color(0xFF1E2128)
    val KeyAccentSurface = Color(0xFF2B4366)
    val KeyAccentPressed = Color(0xFF395884)
    val Accent = Color(0xFF8AB4F8)
    val AccentMuted = Color(0xFF233247)
    val TextPrimary = Color(0xFFECEEF2)
    val TextSecondary = Color(0xFF8F96A4)
    val Divider = Color(0xFF252932)
    val DangerBg = Color(0xFF472427)
    val DangerText = Color(0xFFF28B82)
}

private val MinRimeDarkScheme = darkColorScheme(
    primary = MinRimeColors.Accent,
    onPrimary = Color(0xFF0A192F),
    primaryContainer = MinRimeColors.KeyAccentSurface,
    onPrimaryContainer = MinRimeColors.TextPrimary,
    secondary = MinRimeColors.TextSecondary,
    onSecondary = MinRimeColors.BgKeyboard,
    background = MinRimeColors.BgKeyboard,
    onBackground = MinRimeColors.TextPrimary,
    surface = MinRimeColors.BgToolbar,
    onSurface = MinRimeColors.TextPrimary,
    surfaceVariant = MinRimeColors.BgPanelCard,
    onSurfaceVariant = MinRimeColors.TextSecondary,
    outline = MinRimeColors.Divider,
    error = MinRimeColors.DangerText,
    errorContainer = MinRimeColors.DangerBg,
)

@Composable
fun MinRimeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MinRimeDarkScheme,
        content = content,
    )
}
