package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.R
import com.example.playback.PlaybackServiceBridge
import com.example.playback.YouTubeIFrameFallbackBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Native Android Homescreen AppWidget for Cubic Music.
 * Displays live track artwork, title, artist, active deck badge, and transport controls
 * (Previous / Play-Pause / Next) synced automatically from [com.example.playback.PlayerServiceModern].
 */
class CubicMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        updateAllWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.togglePlayPause()
                } else {
                    PlaybackServiceBridge.dispatch(context.applicationContext) { it.togglePlayPause() }
                }
                requestUpdate(context)
            }
            ACTION_SKIP_NEXT -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToNext()
                } else {
                    PlaybackServiceBridge.dispatch(context.applicationContext) { it.skipToNext() }
                }
                requestUpdate(context)
            }
            ACTION_SKIP_PREV -> {
                if (YouTubeIFrameFallbackBridge.state.value.isActive) {
                    YouTubeIFrameFallbackBridge.skipToPrevious()
                } else {
                    PlaybackServiceBridge.dispatch(context.applicationContext) { it.skipToPrevious() }
                }
                requestUpdate(context)
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.widget.ACTION_TOGGLE_PLAY_PAUSE"
        const val ACTION_SKIP_NEXT = "com.example.widget.ACTION_SKIP_NEXT"
        const val ACTION_SKIP_PREV = "com.example.widget.ACTION_SKIP_PREV"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun requestUpdate(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(
                    ComponentName(appContext, CubicMusicWidgetProvider::class.java),
                )
                if (ids.isNotEmpty()) {
                    updateAllWidgets(appContext, manager, ids)
                }
            }.onFailure { Timber.d(it, "Widget update skipped") }
        }

        private fun updateAllWidgets(
            context: Context,
            manager: AppWidgetManager,
            widgetIds: IntArray,
        ) {
            val ytState = YouTubeIFrameFallbackBridge.state.value
            val exoState = PlaybackServiceBridge.playbackState.value

            val activeTrack = if (ytState.isActive && ytState.track != null) ytState.track else exoState.currentTrack
            val isPlaying = if (ytState.isActive && ytState.track != null) ytState.isPlaying else exoState.isPlaying
            val deckLabel = if (ytState.isActive && ytState.track != null) "YT IFRAME" else exoState.activeDeckLabel.uppercase()

            val title = activeTrack?.title ?: context.getString(R.string.widget_default_title)
            val artist = activeTrack?.artist ?: context.getString(R.string.widget_default_subtitle)
            val badge = if (activeTrack != null) "CUBIC • $deckLabel" else context.getString(R.string.widget_default_badge)

            widgetIds.forEach { widgetId ->
                val views = buildRemoteViews(context, title, artist, badge, isPlaying, artworkBitmap = null)
                manager.updateAppWidget(widgetId, views)
            }

            val artUri = activeTrack?.artworkUri
            if (!artUri.isNullOrBlank()) {
                widgetScope.launch {
                    val bitmap = loadArtworkBitmap(context, artUri)
                    if (bitmap != null) {
                        widgetIds.forEach { widgetId ->
                            val views = buildRemoteViews(context, title, artist, badge, isPlaying, artworkBitmap = bitmap)
                            manager.updateAppWidget(widgetId, views)
                        }
                    }
                }
            }
        }

        private fun buildRemoteViews(
            context: Context,
            title: String,
            artist: String,
            badge: String,
            isPlaying: Boolean,
            artworkBitmap: Bitmap?,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_cubic_music)
            views.setTextViewText(R.id.widget_badge, badge)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )

            if (artworkBitmap != null) {
                views.setImageViewBitmap(R.id.widget_artwork, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_widget_music)
            }

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)
            views.setOnClickPendingIntent(R.id.widget_btn_prev, actionPendingIntent(context, ACTION_SKIP_PREV, 101))
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, actionPendingIntent(context, ACTION_TOGGLE_PLAY_PAUSE, 102))
            views.setOnClickPendingIntent(R.id.widget_btn_next, actionPendingIntent(context, ACTION_SKIP_NEXT, 103))

            return views
        }

        private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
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

        private suspend fun loadArtworkBitmap(context: Context, uri: String): Bitmap? {
            return runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(uri)
                    .size(144)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(req) as? SuccessResult ?: return null
                (result.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }
    }
}
