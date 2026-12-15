package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SongEntity
import kotlin.math.min

enum class WidgetLayoutMode {
    COMPACT_4X1,
    EXPANDED_4X2,
}

enum class WidgetQuickTileKind {
    LIKED_SONGS,
    SONG_RADIO,
    PLAYLIST,
    ALBUM,
    QUICK_PICKS,
    LIBRARY,
}

data class WidgetQuickTile(
    val kind: WidgetQuickTileKind,
    val title: String,
    val subtitle: String = "",
    val playlistId: Long? = null,
    val albumName: String? = null,
    val artistName: String? = null,
    val artworkUri: String? = null,
)

sealed interface WidgetLaunchCommand {
    data object PlayLikedSongs : WidgetLaunchCommand
    data object PlaySongRadio : WidgetLaunchCommand
    data class PlayPlaylist(val playlistId: Long, val playlistName: String) : WidgetLaunchCommand
    data class PlayAlbum(
        val albumName: String,
        val artistName: String,
        val artworkUri: String?,
    ) : WidgetLaunchCommand
    data object OpenQuickPicks : WidgetLaunchCommand
    data object OpenLibrary : WidgetLaunchCommand
}

object WidgetStyleAndTiles {

    /** Height threshold below which the widget snaps cleanly to the Spotify Compact 4x1 layout. */
    const val COMPACT_HEIGHT_THRESHOLD_DP = 120

    /** Sleek dark charcoal fallback when no track artwork is available. */
    const val DEFAULT_DARK_BG_COLOR: Int = 0xFF181A20.toInt()
    private const val DEEP_BASE_BLEND_COLOR: Int = 0xFF12141A.toInt()

    const val EXTRA_WIDGET_COMMAND = "com.example.widget.EXTRA_WIDGET_COMMAND"
    const val EXTRA_WIDGET_PLAYLIST_ID = "com.example.widget.EXTRA_WIDGET_PLAYLIST_ID"
    const val EXTRA_WIDGET_TITLE = "com.example.widget.EXTRA_WIDGET_TITLE"
    const val EXTRA_WIDGET_ALBUM_NAME = "com.example.widget.EXTRA_WIDGET_ALBUM_NAME"
    const val EXTRA_WIDGET_ARTIST_NAME = "com.example.widget.EXTRA_WIDGET_ARTIST_NAME"
    const val EXTRA_WIDGET_ARTWORK_URI = "com.example.widget.EXTRA_WIDGET_ARTWORK_URI"

    const val CMD_PLAY_LIKED_SONGS = "play_liked_songs"
    const val CMD_PLAY_SONG_RADIO = "play_song_radio"
    const val CMD_PLAY_PLAYLIST = "play_playlist"
    const val CMD_PLAY_ALBUM = "play_album"
    const val CMD_OPEN_QUICK_PICKS = "open_quick_picks"
    const val CMD_OPEN_LIBRARY = "open_library"

    private val GENERIC_ALBUM_NAMES = setOf(
        "",
        "unknown album",
        "single",
        "youtube music",
        "song radio",
        "quick picks",
    )

    /**
     * Determines whether a widget instance should render the Compact (4x1) or Expanded (4x2)
     * layout based on its launcher-reported options bundle.
     */
    fun resolveLayoutMode(
        options: Bundle?,
        defaultCompact: Boolean = false,
    ): WidgetLayoutMode {
        if (options == null) {
            return if (defaultCompact) WidgetLayoutMode.COMPACT_4X1 else WidgetLayoutMode.EXPANDED_4X2
        }

        val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        if (minHeightDp > 0) {
            return if (minHeightDp < COMPACT_HEIGHT_THRESHOLD_DP) {
                WidgetLayoutMode.COMPACT_4X1
            } else {
                WidgetLayoutMode.EXPANDED_4X2
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            val measuredHeight = sizes?.minOfOrNull { it.height }?.toInt() ?: 0
            if (measuredHeight > 0) {
                return if (measuredHeight < COMPACT_HEIGHT_THRESHOLD_DP) {
                    WidgetLayoutMode.COMPACT_4X1
                } else {
                    WidgetLayoutMode.EXPANDED_4X2
                }
            }
        }

        return if (defaultCompact) WidgetLayoutMode.COMPACT_4X1 else WidgetLayoutMode.EXPANDED_4X2
    }

    /**
     * Samples the dominant/muted color from [bitmap] using AndroidX Palette (with a deterministic
     * grid-average fallback) and tones it into a rich, high-contrast Spotify-grade widget surface
     * color so white title text and controls remain legible.
     */
    fun sampleWidgetBackgroundColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || bitmap.isRecycled) {
            return DEFAULT_DARK_BG_COLOR
        }

        val paletteColor = runCatching {
            val palette = Palette.from(bitmap).maximumColorCount(12).generate()
            palette.darkMutedSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: palette.darkVibrantSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
                ?: palette.vibrantSwatch?.rgb
        }.getOrNull()

        val rawColor = paletteColor ?: computeAverageRgb(bitmap) ?: return DEFAULT_DARK_BG_COLOR
        return toneForWidgetSurface(rawColor)
    }

    /**
     * Clamps lightness and saturation and blends [rawColor] slightly with deep obsidian so bright
     * or neon album covers still yield a sleek, high-contrast card surface.
     */
    fun toneForWidgetSurface(rawColor: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rawColor, hsl)
        // Keep hue, moderate saturation, and constrain lightness to a rich dark band [0.16..0.32]
        hsl[1] = hsl[1].coerceIn(0.18f, 0.58f)
        hsl[2] = hsl[2].coerceIn(0.16f, 0.30f)
        val toned = ColorUtils.HSLToColor(hsl)
        val blended = ColorUtils.blendARGB(toned, DEEP_BASE_BLEND_COLOR, 0.28f)
        return Color.argb(
            0xFF,
            Color.red(blended),
            Color.green(blended),
            Color.blue(blended),
        )
    }

    private fun computeAverageRgb(bitmap: Bitmap): Int? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val stepX = (w / 8).coerceAtLeast(1)
        val stepY = (h / 8).coerceAtLeast(1)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.alpha(pixel) > 40) {
                    rSum += Color.red(pixel)
                    gSum += Color.green(pixel)
                    bSum += Color.blue(pixel)
                    count++
                }
                x += stepX
            }
            y += stepY
        }
        if (count == 0L) return null
        return Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    }

    /**
     * Center-crops [source] into a square bitmap of [targetSizePx] with smooth rounded corners so
     * album art and quick-access tiles have consistent rounded geometry across API 24-36.
     */
    fun createRoundedSquareBitmap(
        source: Bitmap,
        targetSizePx: Int = 144,
        cornerRadiusRatio: Float = 0.16f,
    ): Bitmap {
        val size = targetSizePx.coerceAtLeast(32)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val minDim = min(source.width, source.height).coerceAtLeast(1)
        val scale = size.toFloat() / minDim.toFloat()
        val dx = (size - source.width * scale) * 0.5f
        val dy = (size - source.height * scale) * 0.5f
        val matrix = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        val shader = android.graphics.BitmapShader(
            source,
            android.graphics.Shader.TileMode.CLAMP,
            android.graphics.Shader.TileMode.CLAMP,
        ).apply {
            setLocalMatrix(matrix)
        }
        paint.shader = shader

        val radius = size * cornerRadiusRatio
        val rectF = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawRoundRect(rectF, radius, radius, paint)
        return output
    }

    /**
     * Resolves the 2 dynamic quick-access collection tiles (slots 3 & 4 of the Expanded 4x2 widget)
     * from Room playlists and recent albums, gracefully falling back to Quick Picks / Your Library.
     */
    suspend fun resolveRecentCollectionTiles(db: CubicMusicDatabase): List<WidgetQuickTile> {
        val playlists = runCatching { db.playlistDao().getAllPlaylistsSnapshot() }.getOrDefault(emptyList())
        val mappings = runCatching { db.playlistDao().getAllMappingsSnapshot() }.getOrDefault(emptyList())
        val songs = runCatching { db.songDao().getAllSongsSnapshot() }.getOrDefault(emptyList())
        return buildRecentCollectionTiles(playlists = playlists, mappings = mappings, songs = songs)
    }

    fun buildRecentCollectionTiles(
        playlists: List<PlaylistEntity>,
        mappings: List<com.example.data.db.entities.PlaylistSongCrossRef>,
        songs: List<SongEntity>,
    ): List<WidgetQuickTile> {
        val songsById = songs.associateBy { it.mediaId }
        val mappingsByPlaylist = mappings.groupBy { it.playlistId }
        val result = mutableListOf<WidgetQuickTile>()

        // 1) Prioritize pinned / most recently updated playlists that have at least one song (or any playlist)
        val sortedPlaylists = playlists.sortedWith(
            compareByDescending<PlaylistEntity> { it.isPinned }
                .thenByDescending { mappingsByPlaylist[it.playlistId]?.isNotEmpty() == true }
                .thenByDescending { it.updatedAtMs },
        )

        for (pl in sortedPlaylists) {
            if (result.size >= 2) break
            val firstSongArt = mappingsByPlaylist[pl.playlistId]
                ?.sortedBy { it.position }
                ?.firstNotNullOfOrNull { ref ->
                    val s = songsById[ref.mediaId]
                    s?.customArtworkPath?.takeIf { it.isNotBlank() } ?: s?.artworkUri
                }
            val artwork = pl.artworkPath?.takeIf { it.isNotBlank() } ?: firstSongArt
            result += WidgetQuickTile(
                kind = WidgetQuickTileKind.PLAYLIST,
                title = pl.name.ifBlank { "Playlist" },
                subtitle = "Playlist",
                playlistId = pl.playlistId,
                artworkUri = artwork,
            )
        }

        // 2) Fill remaining slots with recent Albums from library songs
        if (result.size < 2) {
            val existingTitles = result.map { it.title.lowercase() }.toMutableSet()
            val recentAlbums = songs
                .filter { it.album.trim().lowercase() !in GENERIC_ALBUM_NAMES }
                .groupBy { it.album.trim() }
                .entries
                .sortedByDescending { (_, albumSongs) ->
                    albumSongs.maxOfOrNull { it.lastPlayedAtMs ?: (it.dateAddedSec * 1000L) } ?: 0L
                }

            for ((albumName, albumSongs) in recentAlbums) {
                if (result.size >= 2) break
                if (albumName.lowercase() in existingTitles) continue
                val firstSong = albumSongs.firstOrNull() ?: continue
                val artwork = albumSongs.firstNotNullOfOrNull { s ->
                    s.customArtworkPath?.takeIf { it.isNotBlank() } ?: s.artworkUri
                }
                result += WidgetQuickTile(
                    kind = WidgetQuickTileKind.ALBUM,
                    title = albumName,
                    subtitle = firstSong.artist,
                    albumName = albumName,
                    artistName = firstSong.artist,
                    artworkUri = artwork,
                )
                existingTitles += albumName.lowercase()
            }
        }

        // 3) Graceful fallbacks so all 4 tiles are always populated and interactive
        if (result.size < 2) {
            result += WidgetQuickTile(
                kind = WidgetQuickTileKind.QUICK_PICKS,
                title = "Quick Picks",
                subtitle = "Discover",
            )
        }
        if (result.size < 2) {
            result += WidgetQuickTile(
                kind = WidgetQuickTileKind.LIBRARY,
                title = "Your Library",
                subtitle = "Library",
            )
        }

        return result.take(2)
    }

    fun applyTileExtras(intent: Intent, tile: WidgetQuickTile): Intent {
        when (tile.kind) {
            WidgetQuickTileKind.LIKED_SONGS -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_PLAY_LIKED_SONGS)
            }
            WidgetQuickTileKind.SONG_RADIO -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_PLAY_SONG_RADIO)
            }
            WidgetQuickTileKind.PLAYLIST -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_PLAY_PLAYLIST)
                tile.playlistId?.let { intent.putExtra(EXTRA_WIDGET_PLAYLIST_ID, it) }
                intent.putExtra(EXTRA_WIDGET_TITLE, tile.title)
            }
            WidgetQuickTileKind.ALBUM -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_PLAY_ALBUM)
                intent.putExtra(EXTRA_WIDGET_ALBUM_NAME, tile.albumName ?: tile.title)
                intent.putExtra(EXTRA_WIDGET_ARTIST_NAME, tile.artistName.orEmpty())
                tile.artworkUri?.let { intent.putExtra(EXTRA_WIDGET_ARTWORK_URI, it) }
            }
            WidgetQuickTileKind.QUICK_PICKS -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_OPEN_QUICK_PICKS)
            }
            WidgetQuickTileKind.LIBRARY -> {
                intent.putExtra(EXTRA_WIDGET_COMMAND, CMD_OPEN_LIBRARY)
            }
        }
        return intent
    }

    fun parseLaunchCommand(intent: Intent?): WidgetLaunchCommand? {
        val cmd = intent?.getStringExtra(EXTRA_WIDGET_COMMAND) ?: return null
        return when (cmd) {
            CMD_PLAY_LIKED_SONGS -> WidgetLaunchCommand.PlayLikedSongs
            CMD_PLAY_SONG_RADIO -> WidgetLaunchCommand.PlaySongRadio
            CMD_PLAY_PLAYLIST -> {
                val id = intent.getLongExtra(EXTRA_WIDGET_PLAYLIST_ID, -1L)
                if (id > 0L) {
                    WidgetLaunchCommand.PlayPlaylist(
                        playlistId = id,
                        playlistName = intent.getStringExtra(EXTRA_WIDGET_TITLE).orEmpty().ifBlank { "Playlist" },
                    )
                } else {
                    WidgetLaunchCommand.OpenLibrary
                }
            }
            CMD_PLAY_ALBUM -> {
                val album = intent.getStringExtra(EXTRA_WIDGET_ALBUM_NAME).orEmpty().trim()
                if (album.isNotEmpty()) {
                    WidgetLaunchCommand.PlayAlbum(
                        albumName = album,
                        artistName = intent.getStringExtra(EXTRA_WIDGET_ARTIST_NAME).orEmpty(),
                        artworkUri = intent.getStringExtra(EXTRA_WIDGET_ARTWORK_URI),
                    )
                } else {
                    WidgetLaunchCommand.OpenLibrary
                }
            }
            CMD_OPEN_QUICK_PICKS -> WidgetLaunchCommand.OpenQuickPicks
            CMD_OPEN_LIBRARY -> WidgetLaunchCommand.OpenLibrary
            else -> null
        }
    }
}
