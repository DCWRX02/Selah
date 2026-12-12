package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SelahDarkColorScheme = darkColorScheme(
    primary = AntiqueGold,
    onPrimary = DeepBronze,
    primaryContainer = DeepBronze,
    onPrimaryContainer = ChampagneLight,
    secondary = MistySage,
    onSecondary = ObsidianNight,
    secondaryContainer = ElevatedSlate,
    onSecondaryContainer = WarmIvory,
    tertiary = WarmTerracotta,
    onTertiary = ObsidianNight,
    background = ObsidianNight,
    onBackground = WarmIvory,
    surface = MidnightNavy,
    onSurface = WarmIvory,
    surfaceVariant = SlateSanctuary,
    onSurfaceVariant = MutedParchment,
    surfaceContainerLowest = ObsidianNight,
    surfaceContainerLow = MidnightNavy,
    surfaceContainer = SlateSanctuary,
    surfaceContainerHigh = ElevatedSlate,
    surfaceContainerHighest = HairlineSlate,
    outline = HairlineSlate,
    outlineVariant = SlateSanctuary,
    error = SoftErrorRose,
    onError = ObsidianNight,
    errorContainer = DeepErrorContainer,
    onErrorContainer = WarmIvory
)

private val SelahShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SelahTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SelahDarkColorScheme,
        typography = Typography,
        shapes = SelahShapes,
        content = content
    )
}
