package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

private val CubicDarkColorScheme = darkColorScheme(
    primary = SpotifyGreen,
    onPrimary = OnElectricCyan,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = SpotifyTextPrimary,
    secondary = AcousticCoral,
    onSecondary = OnAcousticCoral,
    secondaryContainer = AcousticCoralContainer,
    onSecondaryContainer = SpotifyTextPrimary,
    tertiary = NeonViolet,
    tertiaryContainer = NeonVioletContainer,
    background = SpotifyCanvas,
    onBackground = SpotifyTextPrimary,
    surface = SpotifySurfaceCard,
    onSurface = SpotifyTextPrimary,
    surfaceVariant = SpotifySurfaceHover,
    onSurfaceVariant = SpotifyTextSecondary,
    surfaceContainerLowest = ObsidianSurfaceLowest,
    surfaceContainerLow = SpotifySurfaceCard,
    surfaceContainer = SpotifySurfaceCard,
    surfaceContainerHigh = SpotifySurfaceElevated,
    surfaceContainerHighest = SpotifySurfaceHover,
    outline = ObsidianOutline,
    outlineVariant = SpotifyHairlineBorder,
)

private val CubicPitchBlackColorScheme = CubicDarkColorScheme.copy(
    background = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF181818),
    surface = Color(0xFF161616),
    surfaceVariant = Color(0xFF202020),
    surfaceContainerHigh = Color(0xFF262626),
    outlineVariant = Color(0xFF242424),
)

private val CubicLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightSurface,
    primaryContainer = Color(0xFFD8F6E2),
    onPrimaryContainer = TextPrimaryLight,
    secondary = LightSecondary,
    onSecondary = LightSurface,
    secondaryContainer = Color(0xFFFFD9E2),
    onSecondaryContainer = TextPrimaryLight,
    tertiary = LightTertiary,
    tertiaryContainer = Color(0xFFEDE4FF),
    onTertiaryContainer = TextPrimaryLight,
    background = LightBackground,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerHigh = Color(0xFFE5E5E5),
    outline = Color(0xFFD0D0D0),
)

private fun buildArtworkColorScheme(
    artwork: ArtworkPaletteColors,
    darkTheme: Boolean,
): ColorScheme {
    return if (darkTheme) {
        val boostedPrimary = lerp(artwork.primary, Color.White, 0.22f)
        val boostedSecondary = lerp(artwork.secondary, Color.White, 0.18f)
        val darkBg = lerp(ObsidianBackground, artwork.containerTint, 0.14f)
        val darkSurface = lerp(ObsidianSurface, artwork.containerTint, 0.20f)
        val darkSurfaceVariant = lerp(ObsidianSurfaceVariant, artwork.containerTint, 0.24f)
        val primaryContainer = lerp(Color(0xFF1A1A1A), artwork.primary, 0.34f)
        val secondaryContainer = lerp(Color(0xFF1D191E), artwork.secondary, 0.32f)
        darkColorScheme(
            primary = boostedPrimary,
            onPrimary = if (boostedPrimary.luminance() > 0.45f) Color(0xFF000000) else Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = TextPrimaryDark,
            secondary = boostedSecondary,
            onSecondary = if (boostedSecondary.luminance() > 0.45f) Color(0xFF000000) else Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = TextPrimaryDark,
            tertiary = lerp(artwork.tertiary, Color.White, 0.2f),
            tertiaryContainer = lerp(Color(0xFF1E1A26), artwork.tertiary, 0.30f),
            background = darkBg,
            onBackground = TextPrimaryDark,
            surface = darkSurface,
            onSurface = TextPrimaryDark,
            surfaceVariant = darkSurfaceVariant,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLowest = lerp(ObsidianSurfaceLowest, artwork.containerTint, 0.16f),
            surfaceContainerLow = lerp(ObsidianSurfaceLow, artwork.containerTint, 0.18f),
            surfaceContainer = darkSurface,
            surfaceContainerHigh = lerp(ObsidianSurfaceHigh, artwork.containerTint, 0.26f),
            outline = lerp(ObsidianOutline, boostedPrimary, 0.18f),
            outlineVariant = ObsidianOutlineVariant,
        )
    } else {
        val deepPrimary = lerp(artwork.primary, Color(0xFF0B1120), 0.28f)
        val deepSecondary = lerp(artwork.secondary, Color(0xFF1F0B16), 0.22f)
        val lightBg = lerp(LightBackground, artwork.primary, 0.05f)
        lightColorScheme(
            primary = deepPrimary,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, artwork.primary, 0.22f),
            onPrimaryContainer = TextPrimaryLight,
            secondary = deepSecondary,
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, artwork.secondary, 0.20f),
            onSecondaryContainer = TextPrimaryLight,
            tertiary = lerp(artwork.tertiary, Color(0xFF1B1033), 0.25f),
            tertiaryContainer = lerp(Color.White, artwork.tertiary, 0.20f),
            background = lightBg,
            onBackground = TextPrimaryLight,
            surface = Color.White,
            onSurface = TextPrimaryLight,
            surfaceVariant = lerp(LightSurfaceVariant, artwork.primary, 0.08f),
            onSurfaceVariant = TextSecondaryLight,
            surfaceContainerHigh = lerp(Color(0xFFE5ECF7), artwork.primary, 0.12f),
            outline = Color(0xFFCBD5E1),
        )
    }
}

@Composable
fun CubicMusicTheme(
    themeSettings: ThemeSettings = ThemeSettings(),
    artworkPalette: ArtworkPaletteColors? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeSettings.brightnessMode) {
        CubicBrightnessMode.DARK -> true
        CubicBrightnessMode.LIGHT -> false
        CubicBrightnessMode.SYSTEM -> systemDark
    }

    val colorScheme = when (themeSettings.paletteMode) {
        CubicThemePaletteMode.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val context = LocalContext.current
                if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (useDark) CubicDarkColorScheme else CubicLightColorScheme
            }
        }
        CubicThemePaletteMode.ARTWORK_DYNAMIC -> {
            if (artworkPalette != null) {
                buildArtworkColorScheme(artworkPalette, useDark)
            } else {
                if (useDark) CubicDarkColorScheme else CubicLightColorScheme
            }
        }
        CubicThemePaletteMode.AMOLED_PITCH_BLACK -> {
            if (useDark) CubicPitchBlackColorScheme else CubicLightColorScheme
        }
        CubicThemePaletteMode.STUDIO_OBSIDIAN -> {
            if (useDark) {
                when (com.example.ui.components.rememberSeasonalEvent()) {
                    com.example.ui.components.SeasonalEvent.WINTER -> {
                        CubicDarkColorScheme.copy(
                            background = Color(0xFF0B1622),
                            surface = Color(0xFF101F2E),
                            surfaceContainerLowest = Color(0xFF071019),
                            surfaceContainerLow = Color(0xFF101F2E),
                            surfaceContainer = Color(0xFF14273A),
                            surfaceContainerHigh = Color(0xFF1C3349),
                            surfaceVariant = Color(0xFF1E3750),
                            outlineVariant = Color(0xFF284866),
                        )
                    }
                    com.example.ui.components.SeasonalEvent.NEW_YEAR -> {
                        CubicDarkColorScheme.copy(
                            background = Color(0xFF0B0A16),
                            surface = Color(0xFF121024),
                            surfaceContainerLowest = Color(0xFF07060F),
                            surfaceContainerLow = Color(0xFF121024),
                            surfaceContainer = Color(0xFF18142E),
                            surfaceContainerHigh = Color(0xFF221C3E),
                            surfaceVariant = Color(0xFF261F46),
                            outlineVariant = Color(0xFF3E3168),
                        )
                    }
                    com.example.ui.components.SeasonalEvent.NONE -> CubicDarkColorScheme
                }
            } else {
                CubicLightColorScheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
