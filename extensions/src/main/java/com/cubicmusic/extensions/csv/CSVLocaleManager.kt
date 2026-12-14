package com.cubicmusic.extensions.csv

import com.cubicmusic.extensions.CsvFormatType

enum class CanonicalCsvColumn {
    PLAYLIST_BROWSE_ID,
    PLAYLIST_NAME,
    MEDIA_ID,
    TITLE,
    ARTISTS,
    ALBUM,
    DURATION,
    THUMBNAIL_URL,
    ARTIST_IDS,
}

/**
 * Built-in multilingual CSV header normalizer supporting:
 * 1. Native Cubic CSV (`PlaylistBrowseId,PlaylistName,MediaId,Title,Artists,Duration,ThumbnailUrl`)
 * 2. Extended Native Cubic CSV (with Album, Artwork, ArtistIds)
 * 3. Spotify Export CSV (`Track URI,Track Name,Artist Name(s),Album Name,Duration (ms)...`)
 * 4. Exportify CSV (`Track Name,Artist Name(s),Album Name,Track Duration (ms)...`)
 * Across English, Spanish, French, German, Italian, Portuguese, Polish, Turkish, Japanese, Korean, and Chinese headers.
 */
object CSVLocaleManager {

    private val headerAliases: Map<CanonicalCsvColumn, Set<String>> = mapOf(
        CanonicalCsvColumn.PLAYLIST_BROWSE_ID to setOf(
            "playlistbrowseid", "playlist_browse_id", "playlistid", "playlist id", "id playlist",
        ),
        CanonicalCsvColumn.PLAYLIST_NAME to setOf(
            "playlistname", "playlist_name", "playlist", "playlist title", "nombre de lista",
            "nom de la playlist", "wiedergabeliste", "プレイリスト", "재생목록", "播放列表",
        ),
        CanonicalCsvColumn.MEDIA_ID to setOf(
            "mediaid", "media_id", "videoid", "video_id", "track uri", "track_uri", "spotify uri", "id",
        ),
        CanonicalCsvColumn.TITLE to setOf(
            "title", "track name", "track_name", "song", "song name", "song title", "name",
            "título", "titulo", "nombre de la canción", "titre", "titel", "titolo", "nome da música",
            "tytuł", "şarkı adı", "曲名", "タイトル", "곡명", "제목", "歌曲名称", "标题",
        ),
        CanonicalCsvColumn.ARTISTS to setOf(
            "artists", "artist", "artist name", "artist name(s)", "artist_name", "artist names",
            "artista", "artistas", "artiste", "artistes", "künstler", "interpret", "wykonawca",
            "sanatçı", "アーティスト", "아티스트", "가수", "艺术家", "歌手",
        ),
        CanonicalCsvColumn.ALBUM to setOf(
            "album", "album name", "album_name", "álbum", "álbumes", "アルバム", "앨범", "专辑",
        ),
        CanonicalCsvColumn.DURATION to setOf(
            "duration", "duration (ms)", "track duration (ms)", "duration_ms", "length", "duración",
            "durée", "dauer", "durata", "duração", "czas trwania", "süre", "再生時間", "길이", "时长",
        ),
        CanonicalCsvColumn.THUMBNAIL_URL to setOf(
            "thumbnailurl", "thumbnail_url", "thumbnail", "artwork", "artwork_url", "cover",
            "cover_url", "album image url", "image url", "portada", "pochette",
        ),
        CanonicalCsvColumn.ARTIST_IDS to setOf(
            "artistids", "artist_ids", "artist uri(s)", "artist_uri",
        ),
    )

    fun normalizeHeaderName(rawHeader: String): String {
        return rawHeader
            .removePrefix("\uFEFF")
            .trim()
            .trim('"')
            .lowercase()
            .replace(Regex("\\s+"), " ")
    }

    fun mapHeaders(rawHeaders: List<String>): Map<CanonicalCsvColumn, Int> {
        val result = mutableMapOf<CanonicalCsvColumn, Int>()
        rawHeaders.forEachIndexed { idx, raw ->
            val norm = normalizeHeaderName(raw)
            val compact = norm.replace("_", "").replace(" ", "")
            for ((canonical, aliases) in headerAliases) {
                if (canonical in result) continue
                if (norm in aliases || compact in aliases.map { it.replace("_", "").replace(" ", "") }) {
                    result[canonical] = idx
                    break
                }
            }
        }
        return result
    }

    fun detectFormat(rawHeaders: List<String>, mapped: Map<CanonicalCsvColumn, Int>): CsvFormatType {
        val normalized = rawHeaders.map(::normalizeHeaderName).toSet()
        return when {
            "track uri" in normalized && "artist name(s)" in normalized -> CsvFormatType.SPOTIFY_EXPORT
            "track duration (ms)" in normalized || "album artist name(s)" in normalized -> CsvFormatType.EXPORTIFY
            CanonicalCsvColumn.PLAYLIST_BROWSE_ID in mapped &&
                (CanonicalCsvColumn.ALBUM in mapped || CanonicalCsvColumn.ARTIST_IDS in mapped) -> CsvFormatType.CUBIC_EXTENDED
            else -> CsvFormatType.CUBIC_NATIVE
        }
    }

    fun detectDelimiter(headerLine: String): Char {
        val commas = headerLine.count { it == ',' }
        val semicolons = headerLine.count { it == ';' }
        val tabs = headerLine.count { it == '\t' }
        return when {
            semicolons > commas && semicolons >= tabs -> ';'
            tabs > commas && tabs > semicolons -> '\t'
            else -> ','
        }
    }

    /**
     * RFC-4180 compliant single-row CSV parser handling quoted values, escaped quotes (`""`), and embedded delimiters.
     */
    fun splitCsvRow(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    cells += current.toString().trim()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
            i++
        }
        cells += current.toString().trim()
        return cells
    }

    /**
     * RFC-4180 multi-line CSV record parser supporting quoted fields with embedded newlines,
     * escaped quotes (`""`), and embedded delimiters.
     */
    fun parseCsvRecords(reader: java.io.Reader, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentCell = StringBuilder()
        var inQuotes = false
        var prevChar = -1

        while (true) {
            val code = reader.read()
            if (code == -1) break
            val ch = code.toChar()
            when {
                ch == '"' -> {
                    if (inQuotes) {
                        reader.mark(1)
                        val next = reader.read()
                        if (next == '"'.code) {
                            currentCell.append('"')
                        } else {
                            if (next != -1) reader.reset()
                            inQuotes = false
                        }
                    } else {
                        inQuotes = true
                    }
                }
                ch == delimiter && !inQuotes -> {
                    currentRow += currentCell.toString().trim()
                    currentCell.setLength(0)
                }
                (ch == '\n' || ch == '\r') && !inQuotes -> {
                    if (ch == '\n' && prevChar == '\r'.code) {
                        prevChar = code
                        continue
                    }
                    currentRow += currentCell.toString().trim()
                    currentCell.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) {
                        records += currentRow.toList()
                    }
                    currentRow.clear()
                }
                else -> currentCell.append(ch)
            }
            prevChar = code
        }

        if (currentCell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow += currentCell.toString().trim()
            if (currentRow.any { it.isNotEmpty() }) {
                records += currentRow.toList()
            }
        }
        return records
    }

    fun parseDurationToMs(raw: String?, isMillisecondsColumn: Boolean? = null): Long? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Milliseconds or plain seconds
        clean.toLongOrNull()?.let { numeric ->
            return when (isMillisecondsColumn) {
                true -> numeric
                false -> numeric * 1000L
                null -> if (numeric >= 30_000L) numeric else numeric * 1000L
            }
        }
        // mm:ss or hh:mm:ss
        val parts = clean.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> null
        }
    }
}
