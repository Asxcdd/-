package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.AppThemePreset

private val EmeraldCyberColorScheme = darkColorScheme(
    primary = Cyan400,
    onPrimary = Slate950,
    primaryContainer = Cyan950,
    onPrimaryContainer = Cyan400,
    secondary = Emerald400,
    onSecondary = Slate950,
    secondaryContainer = Emerald950,
    onSecondaryContainer = Emerald400,
    tertiary = Amber400,
    onTertiary = Slate950,
    tertiaryContainer = Amber950,
    onTertiaryContainer = Amber400,
    error = Coral400,
    onError = Slate950,
    errorContainer = Coral950,
    onErrorContainer = Coral400,
    background = Slate950,
    onBackground = Slate50,
    surface = Slate900,
    onSurface = Slate50,
    surfaceVariant = Slate850,
    onSurfaceVariant = Slate400,
    surfaceContainerLow = Slate900,
    surfaceContainer = Slate850,
    surfaceContainerHigh = Slate800,
    outline = Slate700,
    outlineVariant = Slate800
)

private val AuroraVioletColorScheme = darkColorScheme(
    primary = VioletPrimary,
    onPrimary = VioletBg,
    primaryContainer = VioletPrimaryContainer,
    onPrimaryContainer = VioletPrimary,
    secondary = VioletSecondary,
    onSecondary = VioletBg,
    secondaryContainer = VioletSecondaryContainer,
    onSecondaryContainer = VioletSecondary,
    tertiary = VioletTertiary,
    onTertiary = VioletBg,
    tertiaryContainer = VioletTertiaryContainer,
    onTertiaryContainer = VioletTertiary,
    error = Coral400,
    onError = VioletBg,
    errorContainer = Coral950,
    onErrorContainer = Coral400,
    background = VioletBg,
    onBackground = Slate50,
    surface = VioletSurface,
    onSurface = Slate50,
    surfaceVariant = VioletSurfaceVariant,
    onSurfaceVariant = VioletMutedText,
    surfaceContainerLow = VioletSurface,
    surfaceContainer = VioletSurfaceVariant,
    surfaceContainerHigh = VioletSurfaceHigh,
    outline = VioletOutline,
    outlineVariant = VioletSurfaceHigh
)

private val SunsetAmberColorScheme = darkColorScheme(
    primary = SunsetPrimary,
    onPrimary = SunsetBg,
    primaryContainer = SunsetPrimaryContainer,
    onPrimaryContainer = SunsetPrimary,
    secondary = SunsetSecondary,
    onSecondary = SunsetBg,
    secondaryContainer = SunsetSecondaryContainer,
    onSecondaryContainer = SunsetSecondary,
    tertiary = SunsetTertiary,
    onTertiary = SunsetBg,
    tertiaryContainer = SunsetTertiaryContainer,
    onTertiaryContainer = SunsetTertiary,
    error = Coral400,
    onError = SunsetBg,
    errorContainer = Coral950,
    onErrorContainer = Coral400,
    background = SunsetBg,
    onBackground = Slate50,
    surface = SunsetSurface,
    onSurface = Slate50,
    surfaceVariant = SunsetSurfaceVariant,
    onSurfaceVariant = SunsetMutedText,
    surfaceContainerLow = SunsetSurface,
    surfaceContainer = SunsetSurfaceVariant,
    surfaceContainerHigh = SunsetSurfaceHigh,
    outline = SunsetOutline,
    outlineVariant = SunsetSurfaceHigh
)

private val CrispDaylightColorScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = Color.White,
    primaryContainer = DaylightPrimaryContainer,
    onPrimaryContainer = Cyan950,
    secondary = DaylightSecondary,
    onSecondary = Color.White,
    secondaryContainer = DaylightSecondaryContainer,
    onSecondaryContainer = Emerald950,
    tertiary = DaylightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = DaylightTertiaryContainer,
    onTertiaryContainer = Amber950,
    error = Coral500,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Coral950,
    background = DaylightBg,
    onBackground = DaylightText,
    surface = DaylightSurface,
    onSurface = DaylightText,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightMutedText,
    surfaceContainerLow = DaylightBg,
    surfaceContainer = DaylightSurfaceVariant,
    surfaceContainerHigh = DaylightSurfaceHigh,
    outline = DaylightOutline,
    outlineVariant = DaylightSurfaceVariant
)

data class ThemeSwatchColors(
    val background: Color,
    val surface: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color
)

fun AppThemePreset.swatchColors(): ThemeSwatchColors = when (this) {
    AppThemePreset.EMERALD_CYBER -> ThemeSwatchColors(Slate950, Slate900, Cyan400, Emerald400, Amber400)
    AppThemePreset.AURORA_VIOLET -> ThemeSwatchColors(VioletBg, VioletSurface, VioletPrimary, VioletSecondary, VioletTertiary)
    AppThemePreset.SUNSET_AMBER -> ThemeSwatchColors(SunsetBg, SunsetSurface, SunsetPrimary, SunsetSecondary, SunsetTertiary)
    AppThemePreset.CRISP_DAYLIGHT -> ThemeSwatchColors(DaylightBg, DaylightSurface, DaylightPrimary, DaylightSecondary, DaylightTertiary)
}

fun AppThemePreset.toColorScheme(): ColorScheme = when (this) {
    AppThemePreset.EMERALD_CYBER -> EmeraldCyberColorScheme
    AppThemePreset.AURORA_VIOLET -> AuroraVioletColorScheme
    AppThemePreset.SUNSET_AMBER -> SunsetAmberColorScheme
    AppThemePreset.CRISP_DAYLIGHT -> CrispDaylightColorScheme
}

val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
private fun animateThemeColor(target: Color, label: String): Color {
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 220),
        label = label
    )
    return color
}

@Composable
fun FamilyQuotaTheme(
    themePreset: AppThemePreset = AppThemePreset.EMERALD_CYBER,
    content: @Composable () -> Unit
) {
    val targetScheme = themePreset.toColorScheme()
    val animatedScheme = targetScheme.copy(
        primary = animateThemeColor(targetScheme.primary, "theme_primary"),
        onPrimary = animateThemeColor(targetScheme.onPrimary, "theme_onPrimary"),
        primaryContainer = animateThemeColor(targetScheme.primaryContainer, "theme_primaryContainer"),
        onPrimaryContainer = animateThemeColor(targetScheme.onPrimaryContainer, "theme_onPrimaryContainer"),
        secondary = animateThemeColor(targetScheme.secondary, "theme_secondary"),
        onSecondary = animateThemeColor(targetScheme.onSecondary, "theme_onSecondary"),
        secondaryContainer = animateThemeColor(targetScheme.secondaryContainer, "theme_secondaryContainer"),
        onSecondaryContainer = animateThemeColor(targetScheme.onSecondaryContainer, "theme_onSecondaryContainer"),
        tertiary = animateThemeColor(targetScheme.tertiary, "theme_tertiary"),
        onTertiary = animateThemeColor(targetScheme.onTertiary, "theme_onTertiary"),
        tertiaryContainer = animateThemeColor(targetScheme.tertiaryContainer, "theme_tertiaryContainer"),
        onTertiaryContainer = animateThemeColor(targetScheme.onTertiaryContainer, "theme_onTertiaryContainer"),
        error = animateThemeColor(targetScheme.error, "theme_error"),
        background = animateThemeColor(targetScheme.background, "theme_background"),
        onBackground = animateThemeColor(targetScheme.onBackground, "theme_onBackground"),
        surface = animateThemeColor(targetScheme.surface, "theme_surface"),
        onSurface = animateThemeColor(targetScheme.onSurface, "theme_onSurface"),
        surfaceVariant = animateThemeColor(targetScheme.surfaceVariant, "theme_surfaceVariant"),
        onSurfaceVariant = animateThemeColor(targetScheme.onSurfaceVariant, "theme_onSurfaceVariant"),
        outline = animateThemeColor(targetScheme.outline, "theme_outline"),
        outlineVariant = animateThemeColor(targetScheme.outlineVariant, "theme_outlineVariant")
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
