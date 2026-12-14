package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val StudyMcpColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnAccentDark,
    primaryContainer = SlateSurfaceVariant,
    onPrimaryContainer = ElectricCyan,
    secondary = EmeraldMint,
    onSecondary = OnAccentDark,
    secondaryContainer = SlateSurfaceVariant,
    onSecondaryContainer = EmeraldMint,
    tertiary = VioletAccent,
    onTertiary = OnAccentDark,
    background = DeepNavyBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = SlateBorder,
    error = CoralRed,
    onError = OnAccentDark,
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = StudyMcpColorScheme,
        typography = Typography,
        content = content,
    )
}
