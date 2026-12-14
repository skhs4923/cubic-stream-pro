package com.example.ui.theme

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.palette.graphics.Palette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import timber.log.Timber

private val Context.themeDataStore by preferencesDataStore(name = "cubic_theme_prefs")

enum class CubicThemePaletteMode(val label: String, val subtitle: String) {
    STUDIO_OBSIDIAN("Studio Obsidian", "Signature cyan & coral studio console"),
    ARTWORK_DYNAMIC("Artwork Palette", "Live colors extracted from active cover art"),
    MATERIAL_YOU("Material You", "Android 12+ wallpaper dynamic colors"),
    AMOLED_PITCH_BLACK("Pitch Black", "True #000000 OLED dark surface"),
}

enum class CubicBrightnessMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System"),
}

enum class PlayerSurfaceStyle(val label: String, val subtitle: String) {
    STANDARD("Standard", "Crisp audiophile studio console"),
    LIQUID("Liquid", "Full-bleed flowing artwork glass surface"),
    ALTERNATIVE("Alternative", "Editorial vinyl ring & quick-action dock"),
}

enum class VisualizerStyle(val label: String) {
    SPECTRUM_BARS("Spectrum Bars"),
    MIRROR_WAVE("Mirror Wave"),
    RADIAL_PULSE("Radial Pulse"),
    OFF("Off"),
}

data class ThemeSettings(
    val paletteMode: CubicThemePaletteMode = CubicThemePaletteMode.STUDIO_OBSIDIAN,
    val brightnessMode: CubicBrightnessMode = CubicBrightnessMode.DARK,
    val playerSurfaceStyle: PlayerSurfaceStyle = PlayerSurfaceStyle.STANDARD,
    val visualizerStyle: VisualizerStyle = VisualizerStyle.SPECTRUM_BARS,
    val canvasEnabled: Boolean = true,
    val commentsEnabled: Boolean = true,
)

data class ArtworkPaletteColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val containerTint: Color,
)

class ThemePreferencesRepository(private val context: Context) {

    private val keyPalette = stringPreferencesKey("theme_palette_mode")
    private val keyBrightness = stringPreferencesKey("theme_brightness_mode")
    private val keyPlayerSurface = stringPreferencesKey("player_surface_style")
    private val keyVisualizerStyle = stringPreferencesKey("visualizer_style")
    private val keyCanvasEnabled = booleanPreferencesKey("canvas_background_enabled")
    private val keyCommentsEnabled = booleanPreferencesKey("comments_sheet_enabled")

    val settingsFlow: Flow<ThemeSettings> = context.themeDataStore.data.map { prefs ->
        val palette = prefs[keyPalette]?.let { name ->
            CubicThemePaletteMode.entries.firstOrNull { it.name == name }
        } ?: CubicThemePaletteMode.STUDIO_OBSIDIAN

        val brightness = prefs[keyBrightness]?.let { name ->
            CubicBrightnessMode.entries.firstOrNull { it.name == name }
        } ?: CubicBrightnessMode.DARK

        val surface = prefs[keyPlayerSurface]?.let { name ->
            PlayerSurfaceStyle.entries.firstOrNull { it.name == name }
        } ?: PlayerSurfaceStyle.STANDARD

        val visualizer = prefs[keyVisualizerStyle]?.let { name ->
            VisualizerStyle.entries.firstOrNull { it.name == name }
        } ?: VisualizerStyle.SPECTRUM_BARS

        ThemeSettings(
            paletteMode = palette,
            brightnessMode = brightness,
            playerSurfaceStyle = surface,
            visualizerStyle = visualizer,
            canvasEnabled = prefs[keyCanvasEnabled] ?: true,
            commentsEnabled = prefs[keyCommentsEnabled] ?: true,
        )
    }

    suspend fun updateSettings(settings: ThemeSettings) {
        context.themeDataStore.edit { prefs ->
            prefs[keyPalette] = settings.paletteMode.name
            prefs[keyBrightness] = settings.brightnessMode.name
            prefs[keyPlayerSurface] = settings.playerSurfaceStyle.name
            prefs[keyVisualizerStyle] = settings.visualizerStyle.name
            prefs[keyCanvasEnabled] = settings.canvasEnabled
            prefs[keyCommentsEnabled] = settings.commentsEnabled
        }
    }
}

/**
 * Extracts vibrant & muted swatch colors from any local or remote track artwork URI
 * using Coil + AndroidX Palette for real-time artwork-derived Material 3 theming.
 */
object ArtworkPaletteExtractor {

    suspend fun extract(context: Context, artworkUri: String?): ArtworkPaletteColors? {
        if (artworkUri.isNullOrBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(artworkUri)
                    .size(160)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request) as? SuccessResult ?: return@withContext null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@withContext null

                withContext(Dispatchers.Default) {
                    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                    val primaryArgb = palette.getVibrantColor(
                        palette.getLightVibrantColor(
                            palette.getDominantColor(0xFF38BDF8.toInt()),
                        ),
                    )
                    val secondaryArgb = palette.getMutedColor(
                        palette.getDarkVibrantColor(0xFFF43F5E.toInt()),
                    )
                    val tertiaryArgb = palette.getLightMutedColor(0xFFA78BFA.toInt())
                    val containerArgb = palette.getDarkMutedColor(0xFF141B2D.toInt())

                    ArtworkPaletteColors(
                        primary = Color(primaryArgb),
                        secondary = Color(secondaryArgb),
                        tertiary = Color(tertiaryArgb),
                        containerTint = Color(containerArgb),
                    )
                }
            } catch (t: Throwable) {
                Timber.d(t, "Artwork palette extraction skipped for %s", artworkUri)
                null
            }
        }
    }
}
