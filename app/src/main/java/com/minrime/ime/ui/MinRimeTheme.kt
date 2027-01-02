package com.minrime.ime.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object MinRimeColors {
    val BgKeyboard = Color(0xFF121316)
    val BgToolbar = Color(0xFF171A20)
    val BgPanelCard = Color(0xFF1D2129)
    val KeySurface = Color(0xFF272B34)
    val KeySurfacePressed = Color(0xFF3B4250)
    val KeyFuncSurface = Color(0xFF1F232B)
    val KeyAccentSurface = Color(0xFF2B466D)
    val KeyAccentPressed = Color(0xFF395C8E)
    val KeyEdgeShadow = Color(0xFF0A0B0E)
    val KeySubLabel = Color(0xFF8F98A8)
    val PreviewBubbleBg = Color(0xFF333946)

    // High-contrast dark-mode toggle & active states
    val ToggleActiveBg = Color(0xFF2563EB)
    val ToggleActiveBorder = Color(0xFF93C5FD)
    val ShiftOnceBorder = Color(0xFF60A5FA)
    val ToolbarPillIdle = Color(0xFF222630)
    val IconIdle = Color(0xFFD4DAE6)
    val SwitchOffTrack = Color(0xFF232732)
    val SwitchOffBorder = Color(0xFF5A6478)
    val SwitchOffThumb = Color(0xFFB0B9C9)

    val Accent = Color(0xFF8AB4F8)
    val AccentMuted = Color(0xFF243B5E)
    val TextPrimary = Color(0xFFF0F2F6)
    val TextSecondary = Color(0xFF98A0AE)
    val Divider = Color(0xFF262B35)
    val DangerBg = Color(0xFF4C2327)
    val DangerText = Color(0xFFF5938B)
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
