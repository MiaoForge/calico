package com.calicoledger.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = LightSurfaceMuted,
    onPrimaryContainer = LightPrimaryDark,
    secondary = SemanticIncome,
    onSecondary = Color.White,
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceMuted,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorderHairline,
    error = SemanticAlert,
    onError = Color.White,
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color.White,
    primaryContainer = DarkSurfaceMuted,
    onPrimaryContainer = DarkPrimaryLight,
    secondary = SemanticIncome,
    onSecondary = Color.White,
    background = DarkCanvas,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceMuted,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkBorderHairline,
    error = SemanticAlert,
    onError = Color.White,
)

val LocalCalicoColors = staticCompositionLocalOf { LightCalicoColors }

object CalicoTheme {
    val colors: CalicoColors
        @Composable
        @ReadOnlyComposable
        get() = LocalCalicoColors.current
}

@Composable
fun CalicoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val calicoColors = if (darkTheme) DarkCalicoColors else LightCalicoColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalCalicoColors provides calicoColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CalicoTypography,
            content = content,
        )
    }
}
