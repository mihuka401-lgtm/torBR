package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val OnionDarkColorScheme = darkColorScheme(
    primary = OnionViolet,
    onPrimary = OnOnionViolet,
    primaryContainer = OnionVioletContainer,
    onPrimaryContainer = OnOnionVioletContainer,
    secondary = EmeraldPulse,
    onSecondary = Color(0xFF042217),
    secondaryContainer = EmeraldContainer,
    onSecondaryContainer = OnEmeraldContainer,
    tertiary = AmberSignal,
    onTertiary = Color(0xFF281700),
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = Color(0xFFFFDE9F),
    error = CoralAlert,
    onError = Color(0xFF2E0209),
    errorContainer = CoralContainer,
    onErrorContainer = Color(0xFFFFD6DC),
    background = ObsidianBackground,
    onBackground = FrostText,
    surface = ObsidianSurface,
    onSurface = FrostText,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = SlateText,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceVariant,
    surfaceContainerHigh = ObsidianSurfaceElevated,
    surfaceContainerHighest = Color(0xFF252E44),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle
)

private val OnionLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = Color(0xFF1F0F5C),
    secondary = LightSecondary,
    onSecondary = Color.White,
    background = LightBackground,
    onBackground = LightText,
    surface = LightSurface,
    onSurface = LightText,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline
)

private val OnionShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun OnionPulseTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) OnionDarkColorScheme else OnionLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = OnionTypography,
        shapes = OnionShapes,
        content = content
    )
}
