package com.darkkaiser.kotoba.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.darkkaiser.kotoba.core.model.FontStyle
import com.darkkaiser.kotoba.core.model.ThemeMode

@Immutable
data class KotobaExtendedColors(
    val success: Color,
    val successContainer: Color,
    val error: Color,
    val errorContainer: Color,
    val jlptN5: Color,
    val jlptN4: Color,
    val jlptN3: Color,
    val jlptN2: Color,
    val jlptN1: Color,
    val jlptNone: Color
)

private val LightExtendedColors = KotobaExtendedColors(
    success = SuccessLight,
    successContainer = SuccessContainerLight,
    error = ErrorLight,
    errorContainer = ErrorContainerLight,
    jlptN5 = JlptN5Color,
    jlptN4 = JlptN4Color,
    jlptN3 = JlptN3Color,
    jlptN2 = JlptN2Color,
    jlptN1 = JlptN1Color,
    jlptNone = JlptNoneColor
)

private val DarkExtendedColors = KotobaExtendedColors(
    success = SuccessDark,
    successContainer = SuccessContainerDark,
    error = ErrorDark,
    errorContainer = ErrorContainerDark,
    jlptN5 = JlptN5ColorDark,
    jlptN4 = JlptN4ColorDark,
    jlptN3 = JlptN3ColorDark,
    jlptN2 = JlptN2ColorDark,
    jlptN1 = JlptN1ColorDark,
    jlptNone = JlptNoneColorDark
)

val LocalKotobaColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = IndigoLightPrimary,
    onPrimary = IndigoLightOnPrimary,
    primaryContainer = IndigoLightPrimaryContainer,
    onPrimaryContainer = IndigoLightOnPrimaryContainer,
    secondary = AkaneLightSecondary,
    onSecondary = AkaneLightOnSecondary,
    secondaryContainer = AkaneLightSecondaryContainer,
    onSecondaryContainer = AkaneLightOnSecondaryContainer,
    tertiary = PineLightTertiary,
    onTertiary = PineLightOnTertiary,
    tertiaryContainer = PineLightTertiaryContainer,
    onTertiaryContainer = PineLightOnTertiaryContainer,
    background = WashiLightBackground,
    onBackground = WashiLightOnBackground,
    surface = WashiLightSurface,
    onSurface = WashiLightOnSurface,
    surfaceVariant = WashiLightSurfaceVariant,
    onSurfaceVariant = WashiLightOnSurfaceVariant,
    surfaceContainer = WashiLightSurfaceContainer,
    surfaceContainerHigh = WashiLightSurfaceContainerHigh,
    outline = WashiLightOutline,
    outlineVariant = WashiLightOutlineVariant,
    error = ErrorLight,
    errorContainer = ErrorContainerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = IndigoDarkPrimary,
    onPrimary = IndigoDarkOnPrimary,
    primaryContainer = IndigoDarkPrimaryContainer,
    onPrimaryContainer = IndigoDarkOnPrimaryContainer,
    secondary = AkaneDarkSecondary,
    onSecondary = AkaneDarkOnSecondary,
    secondaryContainer = AkaneDarkSecondaryContainer,
    onSecondaryContainer = AkaneDarkOnSecondaryContainer,
    tertiary = PineDarkTertiary,
    onTertiary = PineDarkOnTertiary,
    tertiaryContainer = PineDarkTertiaryContainer,
    onTertiaryContainer = PineDarkOnTertiaryContainer,
    background = SlateDarkBackground,
    onBackground = SlateDarkOnBackground,
    surface = SlateDarkSurface,
    onSurface = SlateDarkOnSurface,
    surfaceVariant = SlateDarkSurfaceVariant,
    onSurfaceVariant = SlateDarkOnSurfaceVariant,
    surfaceContainer = SlateDarkSurfaceContainer,
    surfaceContainerHigh = SlateDarkSurfaceContainerHigh,
    outline = SlateDarkOutline,
    outlineVariant = SlateDarkOutlineVariant,
    error = ErrorDark,
    errorContainer = ErrorContainerDark
)

val LocalJapaneseFontFamily = staticCompositionLocalOf { FontFamily.SansSerif }

@Composable
fun KotobaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    fontStyle: FontStyle = FontStyle.SANS,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val jpFont = when (fontStyle) {
        FontStyle.SANS -> FontFamily.SansSerif
        FontStyle.SERIF -> FontFamily.Serif
    }

    CompositionLocalProvider(
        LocalJapaneseFontFamily provides jpFont,
        LocalKotobaColors provides if (useDarkTheme) DarkExtendedColors else LightExtendedColors
    ) {
        MaterialTheme(
            colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
            typography = Typography(),
            content = content
        )
    }
}
