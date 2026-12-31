package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val VoxLightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = LightOnAccent,
    primaryContainer = LightAccentSoft,
    onPrimaryContainer = LightAccent,
    secondary = LightOnSurface,
    onSecondary = Color.White,
    secondaryContainer = LightSurfaceVariant,
    onSecondaryContainer = LightOnSurface,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = StatusRed,
    onError = Color.White,
    errorContainer = StatusRedContainerLight,
    onErrorContainer = StatusRed,
)

private val VoxDarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = DarkOnAccent,
    primaryContainer = DarkAccentSoft,
    onPrimaryContainer = DarkAccent,
    secondary = DarkOnSurface,
    onSecondary = DarkBackground,
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = DarkOnSurface,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = StatusRed,
    onError = Color.White,
    errorContainer = StatusRedContainerDark,
    onErrorContainer = Color(0xFFFFB4AB),
)

data class VoxSemanticColors(
    val border: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val switchUncheckedTrack: Color,
    val switchUncheckedBorder: Color,
    val switchUncheckedThumb: Color,
    val isDark: Boolean,
)

val LocalVoxSemanticColors = staticCompositionLocalOf {
    VoxSemanticColors(
        border = LightBorder,
        success = StatusGreen,
        successContainer = StatusGreenContainerLight,
        warning = StatusAmber,
        warningContainer = StatusAmberContainerLight,
        danger = StatusRed,
        dangerContainer = StatusRedContainerLight,
        switchUncheckedTrack = SwitchUncheckedTrackLight,
        switchUncheckedBorder = SwitchUncheckedBorderLight,
        switchUncheckedThumb = SwitchUncheckedThumbLight,
        isDark = false,
    )
}

val VoxShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

enum class ThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    SYSTEM("System"),
}

@Composable
fun VoxFlowTheme(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) VoxDarkColorScheme else VoxLightColorScheme
    val semanticColors = if (darkTheme) {
        VoxSemanticColors(
            border = DarkBorder,
            success = Color(0xFF4ADE80),
            successContainer = StatusGreenContainerDark,
            warning = Color(0xFFFBBF24),
            warningContainer = StatusAmberContainerDark,
            danger = Color(0xFFF87171),
            dangerContainer = StatusRedContainerDark,
            switchUncheckedTrack = SwitchUncheckedTrackDark,
            switchUncheckedBorder = SwitchUncheckedBorderDark,
            switchUncheckedThumb = SwitchUncheckedThumbDark,
            isDark = true,
        )
    } else {
        VoxSemanticColors(
            border = LightBorder,
            success = StatusGreen,
            successContainer = StatusGreenContainerLight,
            warning = StatusAmber,
            warningContainer = StatusAmberContainerLight,
            danger = StatusRed,
            dangerContainer = StatusRedContainerLight,
            switchUncheckedTrack = SwitchUncheckedTrackLight,
            switchUncheckedBorder = SwitchUncheckedBorderLight,
            switchUncheckedThumb = SwitchUncheckedThumbLight,
            isDark = false,
        )
    }

    CompositionLocalProvider(LocalVoxSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VoxFlowTypography,
            shapes = VoxShapes,
            content = content,
        )
    }
}

object VoxTheme {
    val semantic: VoxSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalVoxSemanticColors.current
}
