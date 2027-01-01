package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.cubicmusic.extensions.canvas.CanvasResolver
import com.cubicmusic.extensions.csv.ImportSongsFromCSV
import com.cubicmusic.extensions.discord.DiscordRpcClient
import com.cubicmusic.extensions.lyrics.LyricsEngine
import com.cubicmusic.extensions.shazam.ShazamRecognitionEngine
import com.cubicmusic.innertube.InnertubeConfig
import com.cubicmusic.innertube.InnertubeHttpClient
import com.example.data.LocalAudioScanner
import com.example.data.TrackPreferencesRepository
import com.example.data.backup.CubicBackupManager
import com.example.data.cloud.CloudFirebaseBootstrap
import com.example.data.cloud.CloudFirebaseHandles
import com.example.data.cloud.CloudSyncRepository
import com.example.data.db.CubicMusicDatabase
import com.example.data.repository.CubicLibraryRepository
import com.example.data.repository.InnertubeRepository
import com.example.playback.CubicDownloadAndCacheManager
import com.example.playback.DspPreferencesRepository
import com.example.playback.OfflineAndCachePreferences
import com.example.playback.StreamClientPreferences
import com.example.playback.YouTubeIFrameFallbackBridge
import com.example.ui.theme.ThemePreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

class CubicMusicApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var localAudioScanner: LocalAudioScanner
        private set

    lateinit var dspPreferencesRepository: DspPreferencesRepository
        private set

    lateinit var offlineAndCachePreferences: OfflineAndCachePreferences
        private set

    lateinit var streamClientPreferences: StreamClientPreferences
        private set

    lateinit var database: CubicMusicDatabase
        private set

    lateinit var libraryRepository: CubicLibraryRepository
        private set

    lateinit var backupManager: CubicBackupManager
        private set

    lateinit var innertubeHttpClient: InnertubeHttpClient
        private set

    lateinit var innertubeRepository: InnertubeRepository
        private set

    lateinit var downloadAndCacheManager: CubicDownloadAndCacheManager
        private set

    lateinit var lyricsEngine: LyricsEngine
        private set

    lateinit var canvasResolver: CanvasResolver
        private set

    lateinit var csvImporter: ImportSongsFromCSV
        private set

    lateinit var shazamEngine: ShazamRecognitionEngine
        private set

    lateinit var discordRpcClient: DiscordRpcClient
        private set

    lateinit var themePreferencesRepository: ThemePreferencesRepository
        private set

    lateinit var trackPreferencesRepository: TrackPreferencesRepository
        private set

    var cloudFirebaseHandles: CloudFirebaseHandles? = null
        private set

    lateinit var cloudSyncRepository: CloudSyncRepository
        private set

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        com.example.system.BugReporter.install(this)
        createPlaybackNotificationChannel()
        localAudioScanner = LocalAudioScanner(applicationContext)
        dspPreferencesRepository = DspPreferencesRepository(applicationContext)
        offlineAndCachePreferences = OfflineAndCachePreferences(applicationContext)
        streamClientPreferences = StreamClientPreferences(applicationContext)
        database = CubicMusicDatabase.getInstance(applicationContext)
        libraryRepository = CubicLibraryRepository(applicationContext, database)
        backupManager = CubicBackupManager(applicationContext, database, dspPreferencesRepository)
        innertubeHttpClient = InnertubeHttpClient(
            config = InnertubeConfig(),
            omadaBaseUrl = BuildConfig.OMADA_API_BASE_URL,
        )
        innertubeRepository = InnertubeRepository(
            client = innertubeHttpClient,
            db = database,
            streamClientPreferences = streamClientPreferences,
        )
        downloadAndCacheManager = CubicDownloadAndCacheManager(
            context = applicationContext,
            database = database,
            innertubeRepository = innertubeRepository,
        )
        lyricsEngine = LyricsEngine(simpMusicBaseUrl = BuildConfig.SIMPMUSIC_API_BASE_URL)
        canvasResolver = CanvasResolver(cubicCanvasEndpoint = BuildConfig.OMADA_API_BASE_URL)
        csvImporter = ImportSongsFromCSV(innertubeHttpClient)
        shazamEngine = ShazamRecognitionEngine()
        discordRpcClient = DiscordRpcClient()
        themePreferencesRepository = ThemePreferencesRepository(applicationContext)
        trackPreferencesRepository = TrackPreferencesRepository(applicationContext)
        cloudFirebaseHandles = CloudFirebaseBootstrap.initialize(applicationContext)
        cloudSyncRepository = CloudSyncRepository(
            context = applicationContext,
            initialHandles = cloudFirebaseHandles,
            database = database,
            trackPrefs = trackPreferencesRepository,
            dspPrefs = dspPreferencesRepository,
            storagePrefs = offlineAndCachePreferences,
        )
        libraryRepository.onHistoryEventRecorded = { track, listenedMs, playedAtMs ->
            cloudSyncRepository.pushHistoryEvent(track, listenedMs, playedAtMs)
        }

        YouTubeIFrameFallbackBridge.onEmbedRestrictedResolver = { track, triedIds ->
            innertubeHttpClient.findEmbeddableAlternateVideoId(
                title = track.title,
                artist = track.artist,
                excludeIds = triedIds,
            )
        }
        YouTubeIFrameFallbackBridge.onTrackStartedCallback = { track ->
            appScope.launch {
                runCatching { libraryRepository.recordTrackPlayed(track) }
            }
        }

        Timber.i("CubicMusicApplication initialized (Room v3 + Innertube + Media3 + Extensions + Theme + CloudSync)")
    }

    private fun createPlaybackNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val playbackChannel = NotificationChannel(
                PLAYBACK_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val downloadChannel = NotificationChannel(
                DOWNLOAD_CHANNEL_ID,
                getString(R.string.download_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.download_notification_channel_desc)
                setShowBadge(false)
            }
            val updatesChannel = NotificationChannel(
                UPDATES_CHANNEL_ID,
                getString(R.string.update_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.update_notification_channel_desc)
                setShowBadge(true)
            }
            manager.createNotificationChannel(playbackChannel)
            manager.createNotificationChannel(downloadChannel)
            manager.createNotificationChannel(updatesChannel)
        }
    }

    companion object {
        const val PLAYBACK_CHANNEL_ID = "cubic_music_playback"
        const val DOWNLOAD_CHANNEL_ID = "cubic_music_downloads"
        const val UPDATES_CHANNEL_ID = "cubic_music_updates"
    }
}
