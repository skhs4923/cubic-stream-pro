package com.example.data

import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.SongEntity

/**
 * Auto-generated personalized Spotify-style Daily Mix built from Room listening history & library tracks.
 */
data class DailyMix(
    val id: String,
    val number: Int,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
    val coverArtworkUri: String?,
    val tracks: List<AudioTrack>,
)

object DailyMixGenerator {

    private val MIX_ACCENTS = listOf(
        0xFF1DB954L, // Spotify Green
        0xFFE91E63L, // Vibrant Magenta
        0xFF2196F3L, // Electric Blue
        0xFFFF9800L, // Warm Amber
    )

    /**
     * Generates up to [maxMixes] personalized Daily Mixes grouped by the user's top artists
     * (weighted by recent Room listening history + song play counts + favorites).
     */
    fun buildDailyMixes(
        allSongs: List<SongEntity>,
        recentHistory: List<ListeningEventEntity>,
        excludedMediaIds: Set<String> = emptySet(),
        maxMixes: Int = 4,
    ): List<DailyMix> {
        val eligibleSongs = if (excludedMediaIds.isEmpty()) {
            allSongs
        } else {
            allSongs.filter { it.mediaId !in excludedMediaIds }
        }
        val eligibleHistory = if (excludedMediaIds.isEmpty()) {
            recentHistory
        } else {
            recentHistory.filter { it.mediaId !in excludedMediaIds }
        }
        if (eligibleSongs.isEmpty()) return emptyList()

        val songsById = eligibleSongs.associateBy { it.mediaId }

        // Score artists by recent listening history + total play counts + favorite weight
        val artistScores = linkedMapOf<String, Int>()
        eligibleHistory.forEachIndexed { idx, event ->
            val artist = event.artistName.ifBlank { songsById[event.mediaId]?.artist.orEmpty() }.trim()
            if (artist.isNotBlank() && !artist.equals("Unknown Artist", ignoreCase = true)) {
                val recencyBoost = (30 - idx).coerceAtLeast(2)
                artistScores[artist] = (artistScores[artist] ?: 0) + recencyBoost
            }
        }
        eligibleSongs.forEach { song ->
            val artist = song.artist.trim()
            if (artist.isNotBlank() && !artist.equals("Unknown Artist", ignoreCase = true)) {
                val baseScore = (song.playCount * 4) + (if (song.isFavorite) 6 else 1)
                artistScores[artist] = (artistScores[artist] ?: 0) + baseScore
            }
        }

        val songsByArtist = eligibleSongs
            .groupBy { it.artist.trim().ifBlank { "Unknown Artist" } }
            .mapValues { (_, list) ->
                list.sortedWith(
                    compareByDescending<SongEntity> { it.isFavorite }
                        .thenByDescending { it.playCount }
                        .thenByDescending { it.lastPlayedAtMs ?: 0L },
                )
            }

        val rankedArtists = artistScores.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .filter { songsByArtist[it]?.isNotEmpty() == true }

        val mixes = mutableListOf<DailyMix>()
        val usedMediaIds = mutableSetOf<String>()

        // Build primary artist-clustered Daily Mixes
        if (rankedArtists.isNotEmpty()) {
            val bucketCount = minOf(maxMixes, rankedArtists.size)
            val buckets = List(bucketCount) { mutableListOf<String>() }
            rankedArtists.forEachIndexed { idx, artist ->
                buckets[idx % bucketCount].add(artist)
            }

            buckets.forEachIndexed { idx, artistsInMix ->
                val mixSongs = artistsInMix
                    .flatMap { artist -> songsByArtist[artist].orEmpty() }
                    .distinctBy { it.mediaId }
                    .take(20)
                if (mixSongs.isNotEmpty()) {
                    mixSongs.forEach { usedMediaIds.add(it.mediaId) }
                    val mixNumber = idx + 1
                    val artistSummary = artistsInMix.take(3).joinToString(", ") +
                        if (artistsInMix.size > 3) " and more" else ""
                    mixes.add(
                        DailyMix(
                            id = "daily_mix_$mixNumber",
                            number = mixNumber,
                            title = "Daily Mix $mixNumber",
                            subtitle = artistSummary,
                            accentHex = MIX_ACCENTS[idx % MIX_ACCENTS.size],
                            coverArtworkUri = mixSongs.firstNotNullOfOrNull { it.toAudioTrack().artworkUri },
                            tracks = mixSongs.map(SongEntity::toAudioTrack),
                        ),
                    )
                }
            }
        }

        // Fallback mix when library only has unknown-artist or untagged tracks
        if (mixes.isEmpty()) {
            val sortedSongs = eligibleSongs.sortedWith(
                compareByDescending<SongEntity> { it.playCount }
                    .thenByDescending { it.isFavorite }
                    .thenByDescending { it.lastPlayedAtMs ?: 0L },
            ).take(20)
            if (sortedSongs.isNotEmpty()) {
                mixes.add(
                    DailyMix(
                        id = "daily_mix_1",
                        number = 1,
                        title = "Daily Mix 1",
                        subtitle = sortedSongs.map { it.artist }.distinct().take(3).joinToString(", "),
                        accentHex = MIX_ACCENTS[0],
                        coverArtworkUri = sortedSongs.firstNotNullOfOrNull { it.toAudioTrack().artworkUri },
                        tracks = sortedSongs.map(SongEntity::toAudioTrack),
                    ),
                )
            }
        }

        return mixes
    }

    /**
     * Extracts deduplicated chronological "Jump Back In" tracks from Room listening history.
     */
    fun buildJumpBackInTracks(
        allSongs: List<SongEntity>,
        recentHistory: List<ListeningEventEntity>,
        excludedMediaIds: Set<String> = emptySet(),
        limit: Int = 12,
    ): List<AudioTrack> {
        val eligibleSongs = if (excludedMediaIds.isEmpty()) {
            allSongs
        } else {
            allSongs.filter { it.mediaId !in excludedMediaIds }
        }
        val eligibleHistory = if (excludedMediaIds.isEmpty()) {
            recentHistory
        } else {
            recentHistory.filter { it.mediaId !in excludedMediaIds }
        }
        val songsById = eligibleSongs.associateBy { it.mediaId }
        val fromHistory = eligibleHistory
            .mapNotNull { event -> songsById[event.mediaId]?.toAudioTrack() }
            .distinctBy { it.mediaId }
            .take(limit)
        if (fromHistory.isNotEmpty()) return fromHistory

        return eligibleSongs
            .filter { it.lastPlayedAtMs != null || it.playCount > 0 }
            .sortedWith(
                compareByDescending<SongEntity> { it.lastPlayedAtMs ?: 0L }
                    .thenByDescending { it.playCount },
            )
            .take(limit)
            .map(SongEntity::toAudioTrack)
    }
}
