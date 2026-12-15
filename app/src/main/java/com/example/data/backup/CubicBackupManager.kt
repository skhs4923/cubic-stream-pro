package com.example.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.LyricsEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.PlaylistSongCrossRef
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.DspPreferencesRepository
import com.example.playback.DspSettings
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupManifest(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val songCount: Int,
    val playlistCount: Int,
    val historyCount: Int,
    val lyricsCount: Int,
    val payloadSha256: String,
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

data class LibraryBackupPayload(
    val songs: List<SongEntity>,
    val playlists: List<PlaylistEntity>,
    val playlistSongs: List<PlaylistSongCrossRef>,
    val listeningHistory: List<ListeningEventEntity>,
    val lyrics: List<LyricsEntity>,
    val downloads: List<DownloadEntryEntity>,
    val searchHistory: List<SearchHistoryEntity>,
    val dspSettings: DspSettings,
)

sealed interface BackupOperationResult {
    data class ExportSuccess(
        val songCount: Int,
        val playlistCount: Int,
        val historyCount: Int,
        val artworkCount: Int,
    ) : BackupOperationResult

    data class RestoreSuccess(
        val songCount: Int,
        val playlistCount: Int,
        val historyCount: Int,
        val artworkRestoredCount: Int,
    ) : BackupOperationResult

    data class Failure(val reason: String) : BackupOperationResult
}

/**
 * Full database, DSP settings, library, playlists, listening history, lyrics, and custom artwork
 * backup & restore manager operating over zero-permission Storage Access Framework URIs.
 */
class CubicBackupManager(
    private val context: Context,
    private val database: CubicMusicDatabase,
    private val dspPreferencesRepository: DspPreferencesRepository,
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val manifestAdapter = moshi.adapter(BackupManifest::class.java)
    private val payloadAdapter = moshi.adapter(LibraryBackupPayload::class.java)

    suspend fun exportBackupToUri(destinationUri: Uri): BackupOperationResult = withContext(Dispatchers.IO) {
        try {
            val songs = database.songDao().getAllSongsSnapshot()
            val playlists = database.playlistDao().getAllPlaylistsSnapshot()
            val mappings = database.playlistDao().getAllMappingsSnapshot()
            val history = database.historyAndStatsDao().getAllEventsSnapshot()
            val lyrics = database.lyricsDao().getAllLyricsSnapshot()
            val downloads = database.downloadAndCacheDao().getAllDownloadsSnapshot()
            val searchHistory = database.searchAndSessionDao().getAllSearchHistorySnapshot()
            val dsp = dspPreferencesRepository.dspSettingsFlow.first()

            val payload = LibraryBackupPayload(
                songs = songs,
                playlists = playlists,
                playlistSongs = mappings,
                listeningHistory = history,
                lyrics = lyrics,
                downloads = downloads,
                searchHistory = searchHistory,
                dspSettings = dsp,
            )

            val payloadJsonBytes = payloadAdapter.toJson(payload).toByteArray(Charsets.UTF_8)
            val payloadHash = sha256Hex(payloadJsonBytes)

            val manifest = BackupManifest(
                songCount = songs.size,
                playlistCount = playlists.size,
                historyCount = history.size,
                lyricsCount = lyrics.size,
                payloadSha256 = payloadHash,
            )
            val manifestJsonBytes = manifestAdapter.toJson(manifest).toByteArray(Charsets.UTF_8)

            var artworkBundled = 0
            val customArtworkDir = File(context.filesDir, "custom_artwork")
            val importedArtworkDir = File(context.filesDir, "imported_artwork")

            context.contentResolver.openOutputStream(destinationUri)?.use { rawOut ->
                ZipOutputStream(rawOut).use { zip ->
                    zip.putNextEntry(ZipEntry(ENTRY_MANIFEST))
                    zip.write(manifestJsonBytes)
                    zip.closeEntry()

                    zip.putNextEntry(ZipEntry(ENTRY_PAYLOAD))
                    zip.write(payloadJsonBytes)
                    zip.closeEntry()

                    if (customArtworkDir.exists() && customArtworkDir.isDirectory) {
                        customArtworkDir.listFiles()?.filter { it.isFile }?.forEach { artFile ->
                            zip.putNextEntry(ZipEntry("$ARTWORK_PREFIX${artFile.name}"))
                            artFile.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                            artworkBundled++
                        }
                    }

                    if (importedArtworkDir.exists() && importedArtworkDir.isDirectory) {
                        importedArtworkDir.listFiles()?.filter { it.isFile }?.forEach { artFile ->
                            zip.putNextEntry(ZipEntry("$IMPORTED_ARTWORK_PREFIX${artFile.name}"))
                            artFile.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                            artworkBundled++
                        }
                    }
                }
            } ?: return@withContext BackupOperationResult.Failure("Unable to open backup destination stream")

            Timber.i(
                "Exported Music Stream Pro backup (%d songs, %d playlists, %d events, %d covers)",
                songs.size,
                playlists.size,
                history.size,
                artworkBundled,
            )
            BackupOperationResult.ExportSuccess(
                songCount = songs.size,
                playlistCount = playlists.size,
                historyCount = history.size,
                artworkCount = artworkBundled,
            )
        } catch (t: Throwable) {
            Timber.e(t, "Backup export failed")
            BackupOperationResult.Failure(t.localizedMessage ?: "Export failed")
        }
    }

    suspend fun restoreBackupFromUri(sourceUri: Uri): BackupOperationResult = withContext(Dispatchers.IO) {
        try {
            var manifestBytes: ByteArray? = null
            var payloadBytes: ByteArray? = null
            val extractedArtwork = mutableMapOf<String, ByteArray>()
            val extractedImportedArtwork = mutableMapOf<String, ByteArray>()

            context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                ZipInputStream(rawIn).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val bytes = readZipEntryBytes(zip)
                            when {
                                entry.name == ENTRY_MANIFEST -> manifestBytes = bytes
                                entry.name == ENTRY_PAYLOAD -> payloadBytes = bytes
                                entry.name.startsWith(ARTWORK_PREFIX) -> {
                                    val safeFileName = File(entry.name.removePrefix(ARTWORK_PREFIX)).name
                                    if (safeFileName.isNotBlank() && !safeFileName.contains("..")) {
                                        extractedArtwork[safeFileName] = bytes
                                    }
                                }
                                entry.name.startsWith(IMPORTED_ARTWORK_PREFIX) -> {
                                    val safeFileName = File(entry.name.removePrefix(IMPORTED_ARTWORK_PREFIX)).name
                                    if (safeFileName.isNotBlank() && !safeFileName.contains("..")) {
                                        extractedImportedArtwork[safeFileName] = bytes
                                    }
                                }
                            }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: return@withContext BackupOperationResult.Failure("Unable to open backup archive")

            val rawManifest = manifestBytes
                ?: return@withContext BackupOperationResult.Failure("Invalid backup archive: missing manifest.json")
            val rawPayload = payloadBytes
                ?: return@withContext BackupOperationResult.Failure("Invalid backup archive: missing library_snapshot.json")

            val manifest = manifestAdapter.fromJson(rawManifest.toString(Charsets.UTF_8))
                ?: return@withContext BackupOperationResult.Failure("Corrupt backup manifest")

            if (manifest.formatVersion < 1 || manifest.formatVersion > BackupManifest.CURRENT_FORMAT_VERSION) {
                return@withContext BackupOperationResult.Failure(
                    "Unsupported backup format version ${manifest.formatVersion} (supported: 1..${BackupManifest.CURRENT_FORMAT_VERSION})",
                )
            }

            val computedSha = sha256Hex(rawPayload)
            if (manifest.payloadSha256 != computedSha) {
                return@withContext BackupOperationResult.Failure("Backup integrity check failed (SHA-256 mismatch)")
            }

            val payload = payloadAdapter.fromJson(rawPayload.toString(Charsets.UTF_8))
                ?: return@withContext BackupOperationResult.Failure("Failed to parse library backup payload")

            // Unpack custom and imported artwork files into app-internal storage
            val customArtworkDir = File(context.filesDir, "custom_artwork").apply { mkdirs() }
            val importedArtworkDir = File(context.filesDir, "imported_artwork").apply { mkdirs() }
            var restoredArtCount = 0
            extractedArtwork.forEach { (fileName, bytes) ->
                val dest = File(customArtworkDir, fileName)
                FileOutputStream(dest).use { it.write(bytes) }
                restoredArtCount++
            }
            extractedImportedArtwork.forEach { (fileName, bytes) ->
                val dest = File(importedArtworkDir, fileName)
                FileOutputStream(dest).use { it.write(bytes) }
                restoredArtCount++
            }

            // Only restore download rows whose audio files actually exist on disk
            val existingDownloads = payload.downloads.filter { entry ->
                entry.localFilePath.isNotBlank() && File(entry.localFilePath).exists()
            }

            // Atomic database restoration inside a single Room transaction
            database.withTransaction {
                database.playlistDao().clearAllMappings()
                database.playlistDao().clearAllPlaylists()
                database.historyAndStatsDao().clearHistory()
                database.lyricsDao().clearAllLyrics()
                database.downloadAndCacheDao().clearAllDownloads()
                database.searchAndSessionDao().clearAllSearchHistory()
                database.songDao().clearAllSongs()

                if (payload.songs.isNotEmpty()) {
                    database.songDao().upsertAllRaw(payload.songs)
                }
                if (payload.playlists.isNotEmpty()) {
                    database.playlistDao().upsertPlaylistsRaw(payload.playlists)
                }
                if (payload.playlistSongs.isNotEmpty()) {
                    database.playlistDao().insertSongMappingsRaw(payload.playlistSongs)
                }
                if (payload.listeningHistory.isNotEmpty()) {
                    database.historyAndStatsDao().insertEventsRaw(payload.listeningHistory)
                }
                if (payload.lyrics.isNotEmpty()) {
                    database.lyricsDao().upsertLyricsRaw(payload.lyrics)
                }
                if (existingDownloads.isNotEmpty()) {
                    database.downloadAndCacheDao().upsertDownloadsRaw(existingDownloads)
                }
                if (payload.searchHistory.isNotEmpty()) {
                    database.searchAndSessionDao().upsertSearchHistoryRaw(payload.searchHistory)
                }
            }

            dspPreferencesRepository.updateDspSettings(payload.dspSettings)

            Timber.i(
                "Restored Music Stream Pro backup (%d songs, %d playlists, %d events, %d covers)",
                payload.songs.size,
                payload.playlists.size,
                payload.listeningHistory.size,
                restoredArtCount,
            )
            BackupOperationResult.RestoreSuccess(
                songCount = payload.songs.size,
                playlistCount = payload.playlists.size,
                historyCount = payload.listeningHistory.size,
                artworkRestoredCount = restoredArtCount,
            )
        } catch (t: Throwable) {
            Timber.e(t, "Backup restore failed")
            BackupOperationResult.Failure(t.localizedMessage ?: "Restore failed")
        }
    }

    private fun readZipEntryBytes(zip: ZipInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var read = zip.read(buffer)
        while (read != -1) {
            out.write(buffer, 0, read)
            read = zip.read(buffer)
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val ENTRY_MANIFEST = "manifest.json"
        private const val ENTRY_PAYLOAD = "library_snapshot.json"
        private const val ARTWORK_PREFIX = "custom_artwork/"
        private const val IMPORTED_ARTWORK_PREFIX = "imported_artwork/"
        const val DEFAULT_BACKUP_FILENAME = "cubic_music_backup.zip"
    }
}
