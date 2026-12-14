package com.example.playback

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.CubicMusicApplication
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Foreground Service (`dataSync`) that keeps concurrent offline audio & playlist downloads alive
 * with a live system progress notification and Pause/Resume/Cancel notification controls.
 */
class CubicDownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? CubicMusicApplication
        val manager = app?.downloadAndCacheManager

        when (intent?.action) {
            ACTION_PAUSE -> {
                manager?.pauseAllDownloads()
            }
            ACTION_RESUME -> {
                manager?.resumeAllDownloads()
            }
            ACTION_CANCEL_ALL -> {
                manager?.cancelAllDownloads()
                stopSelfSafely()
                return START_NOT_STICKY
            }
        }

        val initialNotification = buildNotification(
            title = getString(R.string.download_notification_title_default),
            subtitle = getString(R.string.download_notification_preparing),
            progress = 0,
            indeterminate = true,
            isPaused = manager?.isPaused?.value == true,
        )
        startForegroundCompat(initialNotification)

        if (manager != null && observerJob == null) {
            observerJob = serviceScope.launch {
                combine(
                    manager.activeDownloads,
                    manager.isPaused,
                    manager.sessionBatchSummary,
                ) { activeMap, paused, batch ->
                    Triple(activeMap, paused, batch)
                }.collect { (activeMap, paused, batch) ->
                    if (activeMap.isEmpty() && !paused) {
                        stopSelfSafely()
                        return@collect
                    }
                    val activeDownloading = activeMap.values.firstOrNull { it.isDownloading }
                        ?: activeMap.values.firstOrNull()
                    val doneCount = batch.completedCount
                    val totalCount = batch.totalCount.coerceAtLeast(doneCount + activeMap.size)
                    val title = if (paused) {
                        "Downloads paused ($doneCount / $totalCount)"
                    } else if (totalCount > 1) {
                        "Downloading $doneCount / $totalCount tracks"
                    } else {
                        "Downloading ${activeDownloading?.title ?: "audio"}"
                    }
                    val pct = activeDownloading?.progressPercent ?: 0
                    val subtitle = when {
                        paused -> "Tap Resume to continue offline downloads"
                        activeDownloading != null -> "${activeDownloading.title} • $pct%"
                        else -> "Queued ${activeMap.size} track(s)…"
                    }
                    val notification = buildNotification(
                        title = title,
                        subtitle = subtitle,
                        progress = if (totalCount > 1) {
                            (((doneCount * 100) + pct) / totalCount.coerceAtLeast(1)).coerceIn(0, 100)
                        } else {
                            pct.coerceIn(0, 100)
                        },
                        indeterminate = !paused && pct == 0 && doneCount == 0,
                        isPaused = paused,
                    )
                    runCatching {
                        NotificationManagerCompat.from(this@CubicDownloadForegroundService)
                            .notify(NOTIFICATION_ID, notification)
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (t: Throwable) {
            Timber.w(t, "Unable to promote download service to foreground (notification permission or OS limit)")
        }
    }

    private fun buildNotification(
        title: String,
        subtitle: String,
        progress: Int,
        indeterminate: Boolean,
        isPaused: Boolean,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CubicDownloadForegroundService::class.java).apply {
                action = if (isPaused) ACTION_RESUME else ACTION_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, CubicDownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CubicMusicApplication.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(!isPaused)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .addAction(
                0,
                if (isPaused) getString(R.string.action_resume) else getString(R.string.action_pause),
                toggleActionIntent,
            )
            .addAction(
                0,
                getString(R.string.action_cancel),
                cancelIntent,
            )
            .build()
    }

    private fun stopSelfSafely() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        observerJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.example.playback.download.START"
        const val ACTION_PAUSE = "com.example.playback.download.PAUSE"
        const val ACTION_RESUME = "com.example.playback.download.RESUME"
        const val ACTION_CANCEL_ALL = "com.example.playback.download.CANCEL_ALL"

        fun start(context: Context) {
            val intent = Intent(context, CubicDownloadForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                Timber.w(err, "Foreground download service start skipped; downloads continue in background scope")
            }
        }
    }
}
