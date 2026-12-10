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
    primary = GalleryBlueDark,
    onPrimary = OnGalleryBlueDark,
    primaryContainer = GalleryBlueContainerDark,
    onPrimaryContainer = OnGalleryBlueContainerDark,
    secondary = WarmSandDark,
    onSecondary = OnWarmSandDark,
    secondaryContainer = WarmSandContainerDark,
    onSecondaryContainer = OnWarmSandContainerDark,
    tertiary = CalmSageDark,
    onTertiary = OnCalmSageDark,
    tertiaryContainer = CalmSageContainerDark,
    onTertiaryContainer = OnCalmSageContainerDark,
    background = GalleryBlack,
    onBackground = GalleryTextPrimaryDark,
    surface = GallerySurfaceDark,
    onSurface = GalleryTextPrimaryDark,
    surfaceVariant = GalleryElevatedDark,
    onSurfaceVariant = GalleryTextSecondaryDark,
    surfaceContainerLow = GallerySurfaceDark,
    surfaceContainer = GalleryElevatedDark,
    surfaceContainerHigh = GalleryHighlightDark,
    outline = GalleryOutlineDark,
    outlineVariant = GalleryElevatedDark,
    error = GalleryErrorDark,
    onError = OnGalleryErrorDark,
    errorContainer = GalleryErrorContainerDark,
    onErrorContainer = OnGalleryErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = GalleryBlueLight,
    onPrimary = OnGalleryBlueLight,
    primaryContainer = GalleryBlueContainerLight,
    onPrimaryContainer = OnGalleryBlueContainerLight,
    secondary = WarmSandLight,
    onSecondary = OnWarmSandLight,
    secondaryContainer = WarmSandContainerLight,
    onSecondaryContainer = OnWarmSandContainerLight,
    tertiary = CalmSageLight,
    onTertiary = OnCalmSageLight,
    tertiaryContainer = CalmSageContainerLight,
    onTertiaryContainer = OnCalmSageContainerLight,
    background = GalleryCanvasLight,
    onBackground = GalleryTextPrimaryLight,
    surface = GallerySurfaceLight,
    onSurface = GalleryTextPrimaryLight,
    surfaceVariant = GalleryElevatedLight,
    onSurfaceVariant = GalleryTextSecondaryLight,
    surfaceContainerLow = GallerySurfaceLight,
    surfaceContainer = GalleryElevatedLight,
    surfaceContainerHigh = GalleryHighlightLight,
    outline = GalleryOutlineLight,
    outlineVariant = GalleryElevatedLight,
    error = GalleryErrorLight,
    onError = GallerySurfaceLight,
    errorContainer = GalleryErrorContainerLight,
    onErrorContainer = OnGalleryErrorContainerLight
)

val SmartPhotoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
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
