package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val PRSocialColorScheme = darkColorScheme(
    primary = PrOrangePrimary,
    onPrimary = Color(0xFF0B0D12),
    secondary = PrOrangeAccent,
    onSecondary = TextPrimary,
    error = BlockedRose,
    onError = TextPrimary,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = TextMuted,
    outline = ObsidianBorder
)

@Composable
fun PRWorkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PRSocialColorScheme,
        typography = PRWorkTypography,
        content = content
    )
}
