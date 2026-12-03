package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val AuraDawDarkScheme = darkColorScheme(
    primary = StudioCyan,
    onPrimary = Color.White,
    primaryContainer = StudioCyanDim,
    onPrimaryContainer = Color(0xFFD6EAFF),
    secondary = StudioAapPurple,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2E1A3D),
    onSecondaryContainer = Color(0xFFF3D9FF),
    tertiary = StudioLoopIndigo,
    onTertiary = Color(0xFF1F1700),
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioGraphite,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioPanel,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioGraphite,
    surfaceContainer = StudioPanel,
    surfaceContainerHigh = StudioPanelHigh,
    surfaceContainerHighest = StudioPanelHighest,
    outline = StudioBorder,
    outlineVariant = StudioGridLine,
    error = StudioDangerRed,
    onError = Color.White
)

private val AuraDawShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(18.dp)
)

@Composable
fun AuraDawTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AuraDawDarkScheme,
        typography = AuraDawTypography,
        shapes = AuraDawShapes,
        content = content
    )
}
