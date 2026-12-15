package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.util.LruCache
import android.widget.RemoteViews
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.R
import com.example.data.db.CubicMusicDatabase
import com.example.playback.PlaybackServiceBridge
import com.example.playback.YouTubeIFrameFallbackBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Spotify-style responsive Android Homescreen AppWidget for Music Stream Pro.
 *
 * - Automatically adapts between Compact (4x1) when height < 120dp and Expanded (4x2) when taller
 *   via [onAppWidgetOptionsChanged].
 * - Dynamically tints its rounded card background from the current track's cached album artwork
 *   with a sleek dark charcoal fallback.
 * - Supports instant transport controls (Previous / Play-Pause / Next) across both Media3 ExoPlayer
 *   and [YouTubeIFrameFallbackBridge], plus 4 clickable quick-access tiles in Expanded mode
 *   (Liked Songs, Song Radio, and 2 recent Playlists/Albums).
 */
open class CubicMusicWidgetProvider(
    private val defaultCompact: Boolean = false,
) : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateWidgetsForProvider(
            context = context,
            manager = appWidgetManager,
            widgetIds = appWidgetIds,
            defaultCompact = defaultCompact,
        )
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidgetsForProvider(
            context = context,
            manager = appWidgetManager,
            widgetIds = intArrayOf(appWidgetId),
            defaultCompact = defaultCompact,
            overrideOptions = mapOf(appWidgetId to newOptions),
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> {
                dispatchTransportAction(context.applicationContext, TransportAction.TOGGLE_PLAY_PAUSE)
                requestUpdate(context)
            }
            ACTION_SKIP_NEXT -> {
                dispatchTransportAction(context.applicationContext, TransportAction.SKIP_NEXT)
                requestUpdate(context)
            }
            ACTION_SKIP_PREV -> {
                dispatchTransportAction(context.applicationContext, TransportAction.SKIP_PREV)
                requestUpdate(context)
            }
        }
    }

    internal enum class TransportAction {
        TOGGLE_PLAY_PAUSE,
        SKIP_NEXT,
        SKIP_PREV,
    }

    companion object {
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.widget.ACTION_TOGGLE_PLAY_PAUSE"
        const val ACTION_SKIP_NEXT = "com.example.widget.ACTION_SKIP_NEXT"
        const val ACTION_SKIP_PREV = "com.example.widget.ACTION_SKIP_PREV"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** In-memory cache of loaded artwork bitmaps & computed tint colors for flicker-free updates. */
        private val rawArtworkCache = object : LruCache<String, Bitmap>(12) {}
        private val roundedArtworkCache = object : LruCache<String, Bitmap>(16) {}
        private val tintColorCache = object : LruCache<String, Int>(24) {}

        @Volatile
        private var cachedRecentTiles: List<WidgetQuickTile> = listOf(
            WidgetQuickTile(WidgetQuickTileKind.QUICK_PICKS, "Quick Picks", "Discover"),
            WidgetQuickTile(WidgetQuickTileKind.LIBRARY, "Your Library", "Library"),
        )

        internal fun dispatchTransportAction(appContext: Context, action: TransportAction) {
            val ytActive = YouTubeIFrameFallbackBridge.state.value.isActive
            if (ytActive) {
                when (action) {
                    TransportAction.TOGGLE_PLAY_PAUSE -> YouTubeIFrameFallbackBridge.togglePlayPause()
                    TransportAction.SKIP_NEXT -> YouTubeIFrameFallbackBridge.skipToNext()
                    TransportAction.SKIP_PREV -> YouTubeIFrameFallbackBridge.skipToPrevious()
                }
            } else {
                PlaybackServiceBridge.dispatch(appContext) { engine ->
                    when (action) {
                        TransportAction.TOGGLE_PLAY_PAUSE -> engine.togglePlayPause()
                        TransportAction.SKIP_NEXT -> engine.skipToNext()
                        TransportAction.SKIP_PREV -> engine.skipToPrevious()
                    }
                }
            }
        }

        fun requestUpdate(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)

                val expandedIds = manager.getAppWidgetIds(
                    ComponentName(appContext, CubicMusicWidgetProvider::class.java),
                )
                if (expandedIds.isNotEmpty()) {
                    updateWidgetsForProvider(
                        context = appContext,
                        manager = manager,
                        widgetIds = expandedIds,
                        defaultCompact = false,
                    )
                }

                val compactIds = manager.getAppWidgetIds(
                    ComponentName(appContext, CubicMusicCompactWidgetProvider::class.java),
                )
                if (compactIds.isNotEmpty()) {
                    updateWidgetsForProvider(
                        context = appContext,
                        manager = manager,
                        widgetIds = compactIds,
                        defaultCompact = true,
                    )
                }
            }.onFailure { Timber.d(it, "Widget update skipped") }
        }

        private fun updateWidgetsForProvider(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray,
            defaultCompact: Boolean,
            overrideOptions: Map<Int, Bundle> = emptyMap(),
        ) {
            val ytState = YouTubeIFrameFallbackBridge.state.value
            val exoState = PlaybackServiceBridge.playbackState.value

            val activeTrack = if (ytState.isActive && ytState.track != null) ytState.track else exoState.currentTrack
            val isPlaying = if (ytState.isActive && ytState.track != null) ytState.isPlaying else exoState.isPlaying

            val title = activeTrack?.title ?: context.getString(R.string.widget_default_title)
            val artist = activeTrack?.artist ?: context.getString(R.string.widget_default_subtitle)
            val artUri = activeTrack?.artworkUri

            val cachedMainBitmap = artUri?.let { roundedArtworkCache.get("main:$it") }
            val cachedTint = artUri?.let { tintColorCache.get(it) } ?: WidgetStyleAndTiles.DEFAULT_DARK_BG_COLOR
            val initialTiles = cachedRecentTiles
            val initialTileBitmaps = initialTiles.map { tile ->
                tile.artworkUri?.let { roundedArtworkCache.get("tile:$it") }
            }

            // 1) Immediate synchronous update with cached artwork/tint so UI responds instantaneously
            val modeById = mutableMapOf<Int, WidgetLayoutMode>()
            var hasExpandedWidget = false
            widgetIds.forEach { widgetId ->
                val options = overrideOptions[widgetId] ?: runCatching {
                    manager.getAppWidgetOptions(widgetId)
                }.getOrNull()
                val mode = WidgetStyleAndTiles.resolveLayoutMode(options, defaultCompact = defaultCompact)
                modeById[widgetId] = mode
                if (mode == WidgetLayoutMode.EXPANDED_4X2) hasExpandedWidget = true

                val views = buildRemoteViews(
                    context = context,
                    mode = mode,
                    title = title,
                    artist = artist,
                    isPlaying = isPlaying,
                    backgroundTintColor = cachedTint,
                    artworkBitmap = cachedMainBitmap,
                    recentTiles = initialTiles,
                    recentTileBitmaps = initialTileBitmaps,
                )
                manager.updateAppWidget(widgetId, views)
            }

            // 2) Asynchronous artwork + palette tint + recent Room collection tiles refresh
            val needsMainArtworkLoad = !artUri.isNullOrBlank() &&
                (cachedMainBitmap == null || tintColorCache.get(artUri) == null)
            if (!needsMainArtworkLoad && !hasExpandedWidget) return

            widgetScope.launch {
                var mainRounded = cachedMainBitmap
                var resolvedTint = cachedTint

                if (!artUri.isNullOrBlank()) {
                    val rawBitmap = rawArtworkCache.get(artUri) ?: loadArtworkBitmap(context, artUri)?.also {
                        rawArtworkCache.put(artUri, it)
                    }
                    if (rawBitmap != null) {
                        resolvedTint = tintColorCache.get(artUri)
                            ?: WidgetStyleAndTiles.sampleWidgetBackgroundColor(rawBitmap).also {
                                tintColorCache.put(artUri, it)
                            }
                        mainRounded = roundedArtworkCache.get("main:$artUri")
                            ?: WidgetStyleAndTiles.createRoundedSquareBitmap(rawBitmap, 144, 0.16f).also {
                                roundedArtworkCache.put("main:$artUri", it)
                            }
                    }
                }

                val freshTiles = if (hasExpandedWidget) {
                    runCatching {
                        val db = CubicMusicDatabase.getInstance(context.applicationContext)
                        WidgetStyleAndTiles.resolveRecentCollectionTiles(db)
                    }.getOrDefault(initialTiles).also { cachedRecentTiles = it }
                } else {
                    initialTiles
                }

                val freshTileBitmaps = if (hasExpandedWidget) {
                    freshTiles.map { tile ->
                        val uri = tile.artworkUri
                        if (uri.isNullOrBlank()) {
                            null
                        } else {
                            roundedArtworkCache.get("tile:$uri") ?: loadArtworkBitmap(context, uri)?.let { bmp ->
                                WidgetStyleAndTiles.createRoundedSquareBitmap(bmp, 112, 0.18f).also { rounded ->
                                    roundedArtworkCache.put("tile:$uri", rounded)
                                }
                            }
                        }
                    }
                } else {
                    emptyList()
                }

                widgetIds.forEach { widgetId ->
                    val mode = modeById[widgetId] ?: WidgetLayoutMode.EXPANDED_4X2
                    val views = buildRemoteViews(
                        context = context,
                        mode = mode,
                        title = title,
                        artist = artist,
                        isPlaying = isPlaying,
                        backgroundTintColor = resolvedTint,
                        artworkBitmap = mainRounded,
                        recentTiles = freshTiles,
                        recentTileBitmaps = freshTileBitmaps,
                    )
                    manager.updateAppWidget(widgetId, views)
                }
            }
        }

        internal fun buildRemoteViews(
            context: Context,
            mode: WidgetLayoutMode,
            title: String,
            artist: String,
            isPlaying: Boolean,
            backgroundTintColor: Int,
            artworkBitmap: Bitmap?,
            recentTiles: List<WidgetQuickTile>,
            recentTileBitmaps: List<Bitmap?>,
        ): RemoteViews {
            val layoutId = when (mode) {
                WidgetLayoutMode.COMPACT_4X1 -> R.layout.widget_cubic_music_compact
                WidgetLayoutMode.EXPANDED_4X2 -> R.layout.widget_cubic_music_expanded
            }
            val views = RemoteViews(context.packageName, layoutId)

            // Dynamic artwork-tinted rounded card background
            views.setImageViewResource(R.id.widget_bg_image, R.drawable.widget_bg_tintable)
            views.setInt(R.id.widget_bg_image, "setColorFilter", backgroundTintColor)

            // Track text & play/pause state
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause_dark else R.drawable.ic_widget_play_dark,
            )

            if (artworkBitmap != null && !artworkBitmap.isRecycled) {
                views.setImageViewBitmap(R.id.widget_artwork, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_widget_music)
            }

            // Root tap opens Music Stream Pro
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val openPending = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            // Playback transport buttons
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                actionPendingIntent(context, ACTION_TOGGLE_PLAY_PAUSE, 102),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                actionPendingIntent(context, ACTION_SKIP_NEXT, 103),
            )

            if (mode == WidgetLayoutMode.EXPANDED_4X2) {
                views.setOnClickPendingIntent(
                    R.id.widget_btn_prev,
                    actionPendingIntent(context, ACTION_SKIP_PREV, 101),
                )

                // Tile 1: Liked Songs
                val likedTile = WidgetQuickTile(
                    kind = WidgetQuickTileKind.LIKED_SONGS,
                    title = context.getString(R.string.widget_tile_liked_songs),
                )
                views.setTextViewText(R.id.widget_tile_1_label, likedTile.title)
                views.setOnClickPendingIntent(R.id.widget_tile_1, tilePendingIntent(context, likedTile, 201))

                // Tile 2: Song Radio
                val radioTile = WidgetQuickTile(
                    kind = WidgetQuickTileKind.SONG_RADIO,
                    title = context.getString(R.string.widget_tile_song_radio),
                )
                views.setTextViewText(R.id.widget_tile_2_label, radioTile.title)
                views.setOnClickPendingIntent(R.id.widget_tile_2, tilePendingIntent(context, radioTile, 202))

                // Tile 3: Recent Playlist / Album #1
                val tile3 = recentTiles.getOrNull(0)
                    ?: WidgetQuickTile(WidgetQuickTileKind.QUICK_PICKS, context.getString(R.string.widget_tile_quick_picks))
                val tile3Bmp = recentTileBitmaps.getOrNull(0)
                views.setTextViewText(R.id.widget_tile_3_label, tile3.title)
                if (tile3Bmp != null && !tile3Bmp.isRecycled) {
                    views.setImageViewBitmap(R.id.widget_tile_3_image, tile3Bmp)
                } else {
                    views.setImageViewResource(R.id.widget_tile_3_image, R.drawable.ic_widget_music)
                }
                views.setOnClickPendingIntent(R.id.widget_tile_3, tilePendingIntent(context, tile3, 203))

                // Tile 4: Recent Playlist / Album #2
                val tile4 = recentTiles.getOrNull(1)
                    ?: WidgetQuickTile(WidgetQuickTileKind.LIBRARY, context.getString(R.string.widget_tile_library))
                val tile4Bmp = recentTileBitmaps.getOrNull(1)
                views.setTextViewText(R.id.widget_tile_4_label, tile4.title)
                if (tile4Bmp != null && !tile4Bmp.isRecycled) {
                    views.setImageViewBitmap(R.id.widget_tile_4_image, tile4Bmp)
                } else {
                    views.setImageViewResource(R.id.widget_tile_4_image, R.drawable.ic_widget_music)
                }
                views.setOnClickPendingIntent(R.id.widget_tile_4, tilePendingIntent(context, tile4, 204))
            }

            return views
        }

        internal fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, CubicMusicWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        internal fun tilePendingIntent(
            context: Context,
            tile: WidgetQuickTile,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = "com.example.widget.TILE_ACTION_$requestCode"
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            WidgetStyleAndTiles.applyTileExtras(intent, tile)
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private suspend fun loadArtworkBitmap(context: Context, uri: String): Bitmap? {
            return runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(uri)
                    .size(160)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(req) as? SuccessResult ?: return null
                (result.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
    }
}

/**
 * Dedicated Compact (4x1) widget picker entry for Music Stream Pro.
 * Defaults to the Compact 4x1 layout and still automatically switches to Expanded 4x2 if resized taller.
 */
class CubicMusicCompactWidgetProvider : CubicMusicWidgetProvider(defaultCompact = true)
