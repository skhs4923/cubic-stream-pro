package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Music Stream Pro — Exact Spotify Dark Palette Tokens
val SpotifyCanvas = Color(0xFF121212)
val SpotifyCanvasTop = Color(0xFF1E1E1E)
val SpotifySurfaceCard = Color(0xFF181818)
val SpotifySurfaceElevated = Color(0xFF242424)
val SpotifySurfaceHover = Color(0xFF282828)
val SpotifyGreen = Color(0xFF1DB954)
val SpotifyGreenPressed = Color(0xFF1ED760)
val SpotifyTextPrimary = Color(0xFFFFFFFF)
val SpotifyTextSecondary = Color(0xFFB3B3B3)
val SpotifyTextMuted = Color(0xFF727272)
val SpotifyHairlineBorder = Color.White.copy(alpha = 0.07f)
val SpotifyMiniPlayerBorder = Color.White.copy(alpha = 0.10f)

val SpotifyTopCanvasBrush: Brush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to SpotifyCanvasTop,
        0.28f to SpotifyCanvas,
        1.0f to SpotifyCanvas,
    ),
)

// Backwards-compatible aliases used across screens & theme engine
val ObsidianBackground = SpotifyCanvas
val ObsidianSurfaceLowest = Color(0xFF161616)
val ObsidianSurfaceLow = SpotifySurfaceCard
val ObsidianSurface = SpotifySurfaceCard
val ObsidianSurfaceVariant = SpotifySurfaceHover
val ObsidianSurfaceHigh = SpotifySurfaceElevated
val ObsidianOutline = Color(0xFF3E3E3E)
val ObsidianOutlineVariant = Color(0xFF2A2A2A)

val ElectricCyan = SpotifyGreen
val ElectricCyanContainer = Color(0xFF153823)
val OnElectricCyan = Color(0xFF000000)

val AcousticCoral = Color(0xFFFF4D6D)
val AcousticCoralContainer = Color(0xFF421521)
val OnAcousticCoral = Color(0xFFFFFFFF)

val NeonViolet = Color(0xFFA78BFA)
val NeonVioletContainer = Color(0xFF2E1065)

val TextPrimaryDark = SpotifyTextPrimary
val TextSecondaryDark = SpotifyTextSecondary
val TextMutedDark = SpotifyTextMuted

// Light Studio Palette
val LightBackground = Color(0xFFF6F6F6)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEAEAEA)
val LightPrimary = Color(0xFF169C46)
val LightSecondary = Color(0xFFE11D48)
val LightTertiary = Color(0xFF7C3AED)
val TextPrimaryLight = Color(0xFF121212)
val TextSecondaryLight = Color(0xFF5E5E5E)
