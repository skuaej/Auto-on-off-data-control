package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LinkSwitchDarkScheme = darkColorScheme(
    primary = SignalCyan,
    onPrimary = OnSignalCyan,
    primaryContainer = SignalCyanContainer,
    onPrimaryContainer = OnSignalCyanContainer,
    secondary = VoltMint,
    onSecondary = OnVoltMint,
    secondaryContainer = VoltMintContainer,
    onSecondaryContainer = OnVoltMintContainer,
    tertiary = SignalAmber,
    onTertiary = OnSignalAmber,
    tertiaryContainer = SignalAmberContainer,
    onTertiaryContainer = OnSignalAmberContainer,
    error = SignalCoral,
    onError = OnSignalCoral,
    errorContainer = SignalCoralContainer,
    onErrorContainer = OnSignalCoralContainer,
    background = ObsidianBackground,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

private val LinkSwitchLightScheme = lightColorScheme(
    primary = SignalCyanDark,
    onPrimary = Color.White,
    primaryContainer = SignalCyanLightContainer,
    onPrimaryContainer = OnSignalCyan,
    secondary = VoltMintDark,
    onSecondary = Color.White,
    secondaryContainer = VoltMintLightContainer,
    onSecondaryContainer = OnVoltMint,
    tertiary = SignalAmberDark,
    onTertiary = Color.White,
    tertiaryContainer = SignalAmberLightContainer,
    onTertiaryContainer = OnSignalAmber,
    error = SignalCoral,
    onError = Color.White,
    errorContainer = SignalCoralContainer,
    onErrorContainer = OnSignalCoralContainer,
    background = FrostBackground,
    onBackground = TextPrimaryLight,
    surface = FrostSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = FrostSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = FrostSurface,
    surfaceContainer = FrostSurfaceVariant,
    surfaceContainerHigh = Color(0xFFDDE7F0),
    outline = FrostOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

val LinkSwitchShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LinkSwitchTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Use our intentional high-precision Obsidian/Frost palette for cohesive hardware identity
    val colorScheme = if (darkTheme) LinkSwitchDarkScheme else LinkSwitchLightScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LinkSwitchTypography,
        shapes = LinkSwitchShapes,
        content = content
    )
}
