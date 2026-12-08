package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisHudColorScheme = darkColorScheme(
    primary = ReactorCyan,
    onPrimary = DeepInk,
    primaryContainer = DeepAzureContainer,
    onPrimaryContainer = HologramWhite,
    secondary = PlasmaAzure,
    onSecondary = DeepInk,
    secondaryContainer = CobaltElevated,
    onSecondaryContainer = HologramWhite,
    tertiary = TacticalAmber,
    onTertiary = DeepInk,
    tertiaryContainer = TacticalAmberContainer,
    onTertiaryContainer = TacticalAmber,
    background = VoidAbyss,
    onBackground = HologramWhite,
    surface = DeepSpaceSlate,
    onSurface = HologramWhite,
    surfaceVariant = CobaltGlass,
    onSurfaceVariant = TelemetryMuted,
    outline = HudOutline,
    outlineVariant = HudOutlineBright,
    error = CriticalCrimson,
    onError = VoidAbyss,
    errorContainer = CriticalCrimsonContainer,
    onErrorContainer = CriticalCrimson
)

val JarvisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun JarvisAiTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JarvisHudColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
