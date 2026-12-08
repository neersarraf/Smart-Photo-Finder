package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnElectricCyan,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = OnCyanContainerDark,
    secondary = ArchivalAmber,
    onSecondary = OnArchivalAmber,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = OnAmberContainerDark,
    tertiary = EmeraldSignal,
    onTertiary = OnEmeraldSignal,
    tertiaryContainer = EmeraldContainerDark,
    onTertiaryContainer = OnEmeraldContainerDark,
    background = ObsidianSlate,
    onBackground = SlateTextPrimary,
    surface = DeepGraphite,
    onSurface = SlateTextPrimary,
    surfaceVariant = ElevatedSteel,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerLow = DeepGraphite,
    surfaceContainer = ElevatedSteel,
    surfaceContainerHigh = SteelHighlight,
    outline = HairlineSlate,
    outlineVariant = ElevatedSteel,
    error = ErrorRoseDark,
    onError = OnErrorRoseDark
)

private val LightColorScheme = lightColorScheme(
    primary = PrecisionCerulean,
    onPrimary = OnPrecisionCerulean,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = OnCyanContainerLight,
    secondary = WarmOchre,
    onSecondary = OnWarmOchre,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = OnAmberContainerLight,
    tertiary = DeepEmerald,
    onTertiary = OnDeepEmerald,
    tertiaryContainer = EmeraldContainerLight,
    onTertiaryContainer = OnEmeraldContainerLight,
    background = ArchivalPaper,
    onBackground = InkTextPrimary,
    surface = PureWhite,
    onSurface = InkTextPrimary,
    surfaceVariant = SoftSlateLight,
    onSurfaceVariant = InkTextSecondary,
    surfaceContainerLow = PureWhite,
    surfaceContainer = SoftSlateLight,
    surfaceContainerHigh = BorderLight,
    outline = BorderLight,
    outlineVariant = SoftSlateLight,
    error = ErrorRoseLight,
    onError = PureWhite
)

val SmartPhotoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SmartPhotoFinderTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColorScheme else LightColorScheme,
        typography = SmartPhotoTypography,
        shapes = SmartPhotoShapes,
        content = content
    )
}
