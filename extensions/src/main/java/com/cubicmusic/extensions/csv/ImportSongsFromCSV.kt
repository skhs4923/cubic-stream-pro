package com.cubicmusic.extensions.csv

import com.cubicmusic.extensions.CsvFormatType
import com.cubicmusic.extensions.CsvImportRow
import com.cubicmusic.innertube.InnertubeHttpClient
import com.cubicmusic.innertube.InnertubeTrack
import com.cubicmusic.innertube.SearchFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import timber.log.Timber
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class CsvImportProgress(
    val playlistName: String,
    val detectedFormat: CsvFormatType,
    val totalRows: Int,
    val processedRows: Int,
    val matchedCount: Int,
    val failedCount: Int,
    val currentTrackTitle: String,
    val isCompleted: Boolean,
    val matchedTracks: List<InnertubeTrack> = emptyList(),
    val resolvedViaFallbackCount: Int = 0,
) {
    val resolvedViaFallback: Boolean
        get() = resolvedViaFallbackCount > 0

    val progressFraction: Float
        get() = if (totalRows <= 0) 1f else (processedRows.toFloat() / totalRows.toFloat()).coerceIn(0f, 1f)
}

/**
 * Parses Native Cubic, Extended Cubic, Spotify, and Exportify CSV files via [CSVLocaleManager]
 * and matches each row via Innertube first with automatic Omada search fallback.
 */
class ImportSongsFromCSV(
    private val innertubeClient: InnertubeHttpClient,
) {
    private data class MatchedCsvTrack(
        val track: InnertubeTrack,
        val resolvedViaFallback: Boolean,
    )

    fun parseCsvStream(
        inputStream: InputStream,
        defaultPlaylistName: String = "Imported CSV Playlist",
    ): Pair<CsvFormatType, List<CsvImportRow>> {
        val rawCsv = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).readText()
        if (rawCsv.isBlank()) {
            return CsvFormatType.CUBIC_NATIVE to emptyList()
        }

        val delimiter = CSVLocaleManager.detectDelimiter(rawCsv)
        val records = CSVLocaleManager.parseCsvRecords(rawCsv, delimiter)
        if (records.isEmpty()) {
            return CsvFormatType.CUBIC_NATIVE to emptyList()
        }

        val rawHeaders = records.first()
        val columnMap = CSVLocaleManager.mapHeaders(rawHeaders)
        val format = CSVLocaleManager.detectFormat(rawHeaders, columnMap)
        val durationColIdx = columnMap[CanonicalCsvColumn.DURATION]
        val isMillisecondsColumn = durationColIdx?.let { idx ->
            CSVLocaleManager.isMillisecondsDurationHeader(rawHeaders.getOrNull(idx))
        } ?: false

        val rows = mutableListOf<CsvImportRow>()
        for (i in 1 until records.size) {
            val cols = records[i]
            val title = columnMap[CanonicalCsvColumn.TITLE]?.let { cols.getOrNull(it) }.orEmpty().trim()
            if (title.isEmpty()) continue

            val artists = columnMap[CanonicalCsvColumn.ARTISTS]?.let { cols.getOrNull(it) }.orEmpty().trim()
            val album = columnMap[CanonicalCsvColumn.ALBUM]?.let { cols.getOrNull(it) }?.takeIf { it.isNotBlank() }
            val rawMediaId = columnMap[CanonicalCsvColumn.MEDIA_ID]?.let { cols.getOrNull(it) }?.takeIf { it.isNotBlank() }
            val playlistBrowseId = columnMap[CanonicalCsvColumn.PLAYLIST_BROWSE_ID]?.let { cols.getOrNull(it) }?.takeIf { it.isNotBlank() }
            val playlistName = columnMap[CanonicalCsvColumn.PLAYLIST_NAME]?.let { cols.getOrNull(it) }
                ?.takeIf { it.isNotBlank() } ?: defaultPlaylistName
            val durationMs = CSVLocaleManager.parseDurationToMs(
                raw = durationColIdx?.let { cols.getOrNull(it) },
                isMillisecondsColumn = isMillisecondsColumn,
            )
            val thumb = columnMap[CanonicalCsvColumn.THUMBNAIL_URL]?.let { cols.getOrNull(it) }?.takeIf { it.isNotBlank() }

            // Only treat mediaId as a direct YouTube ID if it is not a spotify:track URI
            val normalizedYoutubeId = rawMediaId?.takeUnless { it.startsWith("spotify:", ignoreCase = true) }

            rows += CsvImportRow(
                playlistBrowseId = playlistBrowseId,
                playlistName = playlistName,
                mediaId = normalizedYoutubeId,
                title = title,
                artists = artists.ifBlank { "Unknown Artist" },
                album = album,
                durationMs = durationMs,
                thumbnailUrl = thumb,
                detectedFormat = format,
            )
        }

        return format to rows
    }

    /**
     * Streams live [CsvImportProgress] updates as each row is matched via Innertube (or Omada fallback).
     */
    fun matchRowsFlow(
        format: CsvFormatType,
        rows: List<CsvImportRow>,
        fallbackPlaylistName: String,
    ): Flow<CsvImportProgress> = flow {
        val playlistName = rows.firstOrNull()?.playlistName?.takeIf { it.isNotBlank() } ?: fallbackPlaylistName
        if (rows.isEmpty()) {
            emit(
                CsvImportProgress(
                    playlistName = playlistName,
                    detectedFormat = format,
                    totalRows = 0,
                    processedRows = 0,
                    matchedCount = 0,
                    failedCount = 0,
                    currentTrackTitle = "No valid rows found in CSV",
                    isCompleted = true,
                ),
            )
            return@flow
        }

        val matched = mutableListOf<InnertubeTrack>()
        var failed = 0
        var fallbackCount = 0

        rows.forEachIndexed { index, row ->
            emit(
                CsvImportProgress(
                    playlistName = playlistName,
                    detectedFormat = format,
                    totalRows = rows.size,
                    processedRows = index,
                    matchedCount = matched.size,
                    failedCount = failed,
                    currentTrackTitle = "${row.title} — ${row.artists}",
                    isCompleted = false,
                    resolvedViaFallbackCount = fallbackCount,
                ),
            )

            val resolved = matchSingleRow(row)
            if (resolved != null) {
                matched += resolved.track
                if (resolved.resolvedViaFallback) {
                    fallbackCount++
                }
            } else {
                failed++
            }
        }

        val summarySuffix = if (fallbackCount > 0) ", $fallbackCount via fallback" else ""
        emit(
            CsvImportProgress(
                playlistName = playlistName,
                detectedFormat = format,
                totalRows = rows.size,
                processedRows = rows.size,
                matchedCount = matched.size,
                failedCount = failed,
                currentTrackTitle = "Import complete (${matched.size}/${rows.size} matched$summarySuffix)",
                isCompleted = true,
                matchedTracks = matched.distinctBy { it.mediaId },
                resolvedViaFallbackCount = fallbackCount,
            ),
        )
    }.flowOn(Dispatchers.IO)

    private suspend fun matchSingleRow(row: CsvImportRow): MatchedCsvTrack? {
        // 1. Direct valid 11-char YouTube mediaId from native Cubic CSV
        val directId = row.mediaId?.trim()
        if (directId != null && directId.length == 11 && directId.matches(Regex("^[A-Za-z0-9_-]{11}$"))) {
            return MatchedCsvTrack(
                track = InnertubeTrack(
                    mediaId = directId,
                    title = row.title,
                    artists = row.artists.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() },
                    album = row.album,
                    durationMs = row.durationMs ?: 0L,
                    thumbnailUrl = row.thumbnailUrl,
                ),
                resolvedViaFallback = false,
            )
        }

        // 2. Match via Innertube search first (InnertubeHttpClient automatically falls back to Omada)
        val searchQuery = "${row.title} ${row.artists}".trim()
        return try {
            val result = innertubeClient.search(searchQuery, SearchFilter.SONGS)
            val best = result.tracks.firstOrNull() ?: return null
            MatchedCsvTrack(
                track = best.copy(
                    album = best.album ?: row.album,
                    thumbnailUrl = best.thumbnailUrl ?: row.thumbnailUrl,
                ),
                resolvedViaFallback = result.resolvedViaFallback,
            )
        } catch (t: Throwable) {
            Timber.w(t, "CSV row match failed for %s", searchQuery)
            null
        }
    }
}
