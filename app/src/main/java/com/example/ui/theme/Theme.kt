package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val XmarketsLightColorScheme = lightColorScheme(
    primary = VioletPulse,
    onPrimary = PureWhite,
    primaryContainer = DeepPurpleContainer,
    onPrimaryContainer = SoftLavender,
    inversePrimary = RoyalPurple,
    secondary = NeonCyan,
    onSecondary = PureWhite,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanMist,
    tertiary = AmberSignal,
    onTertiary = PureWhite,
    background = VoidBlack,
    onBackground = PureMist,
    surface = MidnightSurface,
    onSurface = PureMist,
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = MidnightSurface,
    surfaceContainerLow = MidnightSurface,
    surfaceContainer = MidnightSurfaceVariant,
    surfaceContainerHigh = MidnightCardElevated,
    surfaceContainerHighest = MidnightOutline,
    outline = MidnightOutline,
    outlineVariant = DimSlate.copy(alpha = 0.25f),
    error = CrimsonAlert,
    onError = PureWhite,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonInk
)

private val XmarketsShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun XmarketsTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = XmarketsLightColorScheme,
        typography = XmarketsTypography,
        shapes = XmarketsShapes,
        content = content
    )
}
