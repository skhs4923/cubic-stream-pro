package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.trackPreferencesDataStore by preferencesDataStore(name = "cubic_track_preferences")

data class PlaylistFolder(
    val id: String,
    val name: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class PlaylistFoldersState(
    val folders: List<PlaylistFolder> = emptyList(),
    val playlistToFolderId: Map<Long, String> = emptyMap(),
) {
    fun folderForPlaylist(playlistId: Long): PlaylistFolder? {
        val folderId = playlistToFolderId[playlistId] ?: return null
        return folders.firstOrNull { it.id == folderId }
    }

    fun playlistIdsInFolder(folderId: String): Set<Long> =
        playlistToFolderId.entries.filter { it.value == folderId }.mapTo(LinkedHashSet()) { it.key }
}

/**
 * Durable DataStore persistence for:
 * - Per-playlist hidden tracks (`playlistId -> Set<mediaId>`)
 * - Taste-profile excluded tracks (`Set<mediaId>`)
 * - Playlist Folders (`List<PlaylistFolder>` + `playlistId -> folderId` assignments)
 */
class TrackPreferencesRepository(private val context: Context) {

    val hiddenPlaylistTracksFlow: Flow<Map<Long, Set<String>>> =
        context.trackPreferencesDataStore.data.map { prefs ->
            decodeHiddenEntries(prefs[KEY_HIDDEN_PLAYLIST_TRACKS].orEmpty())
        }

    val excludedTasteProfileIdsFlow: Flow<Set<String>> =
        context.trackPreferencesDataStore.data.map { prefs ->
            prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS].orEmpty()
        }

    val playlistFoldersFlow: Flow<PlaylistFoldersState> =
        context.trackPreferencesDataStore.data.map { prefs ->
            val folders = decodeFolders(prefs[KEY_PLAYLIST_FOLDERS].orEmpty())
            val validFolderIds = folders.mapTo(HashSet()) { it.id }
            val assignments = decodeFolderAssignments(prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS].orEmpty())
                .filterValues { it in validFolderIds }
            PlaylistFoldersState(
                folders = folders,
                playlistToFolderId = assignments,
            )
        }

    suspend fun toggleHideInPlaylist(playlistId: Long, mediaId: String): Boolean {
        if (mediaId.isBlank()) return false
        val encoded = encodeHiddenEntry(playlistId, mediaId)
        var nowHidden = false
        context.trackPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_HIDDEN_PLAYLIST_TRACKS].orEmpty().toMutableSet()
            if (encoded in current) {
                current.remove(encoded)
                nowHidden = false
            } else {
                current.add(encoded)
                nowHidden = true
            }
            prefs[KEY_HIDDEN_PLAYLIST_TRACKS] = current
        }
        return nowHidden
    }

    suspend fun setHiddenInPlaylist(playlistId: Long, mediaId: String, hidden: Boolean) {
        if (mediaId.isBlank()) return
        val encoded = encodeHiddenEntry(playlistId, mediaId)
        context.trackPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_HIDDEN_PLAYLIST_TRACKS].orEmpty().toMutableSet()
            if (hidden) current.add(encoded) else current.remove(encoded)
            prefs[KEY_HIDDEN_PLAYLIST_TRACKS] = current
        }
    }

    suspend fun toggleExcludeFromTasteProfile(mediaId: String): Boolean {
        if (mediaId.isBlank()) return false
        var nowExcluded = false
        context.trackPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS].orEmpty().toMutableSet()
            if (mediaId in current) {
                current.remove(mediaId)
                nowExcluded = false
            } else {
                current.add(mediaId)
                nowExcluded = true
            }
            prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS] = current
        }
        return nowExcluded
    }

    suspend fun setExcludedFromTasteProfile(mediaId: String, excluded: Boolean) {
        if (mediaId.isBlank()) return
        context.trackPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS].orEmpty().toMutableSet()
            if (excluded) current.add(mediaId) else current.remove(mediaId)
            prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS] = current
        }
    }

    suspend fun createPlaylistFolder(name: String): PlaylistFolder? {
        val cleanName = sanitizeFolderName(name)
        if (cleanName.isEmpty()) return null
        val folder = PlaylistFolder(
            id = "fld_${UUID.randomUUID().toString().replace("-", "").take(10)}",
            name = cleanName,
            createdAtMs = System.currentTimeMillis(),
        )
        context.trackPreferencesDataStore.edit { prefs ->
            val current = prefs[KEY_PLAYLIST_FOLDERS].orEmpty().toMutableSet()
            current.add(encodeFolder(folder))
            prefs[KEY_PLAYLIST_FOLDERS] = current
        }
        return folder
    }

    suspend fun renamePlaylistFolder(folderId: String, newName: String): Boolean {
        val cleanName = sanitizeFolderName(newName)
        if (folderId.isBlank() || cleanName.isEmpty()) return false
        var updated = false
        context.trackPreferencesDataStore.edit { prefs ->
            val existing = decodeFolders(prefs[KEY_PLAYLIST_FOLDERS].orEmpty())
            val next = existing.map { folder ->
                if (folder.id == folderId) {
                    updated = true
                    folder.copy(name = cleanName)
                } else {
                    folder
                }
            }
            prefs[KEY_PLAYLIST_FOLDERS] = next.mapTo(LinkedHashSet(), ::encodeFolder)
        }
        return updated
    }

    suspend fun deletePlaylistFolder(folderId: String) {
        if (folderId.isBlank()) return
        context.trackPreferencesDataStore.edit { prefs ->
            val nextFolders = decodeFolders(prefs[KEY_PLAYLIST_FOLDERS].orEmpty())
                .filterNot { it.id == folderId }
            prefs[KEY_PLAYLIST_FOLDERS] = nextFolders.mapTo(LinkedHashSet(), ::encodeFolder)

            val nextAssignments = decodeFolderAssignments(prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS].orEmpty())
                .filterValues { it != folderId }
            prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS] = nextAssignments
                .mapTo(LinkedHashSet()) { (plId, fId) -> encodeFolderAssignment(plId, fId) }
        }
    }

    suspend fun movePlaylistToFolder(playlistId: Long, folderId: String?) {
        if (playlistId <= 0L) return
        context.trackPreferencesDataStore.edit { prefs ->
            val current = decodeFolderAssignments(prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS].orEmpty())
                .toMutableMap()
            if (folderId.isNullOrBlank()) {
                current.remove(playlistId)
            } else {
                current[playlistId] = folderId
            }
            prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS] = current
                .mapTo(LinkedHashSet()) { (plId, fId) -> encodeFolderAssignment(plId, fId) }
        }
    }

    suspend fun removePlaylistFromAllFolders(playlistId: Long) {
        movePlaylistToFolder(playlistId, null)
    }

    suspend fun replaceHiddenTracksForPlaylist(playlistId: Long, mediaIds: Set<String>) {
        if (playlistId <= 0L) return
        context.trackPreferencesDataStore.edit { prefs ->
            val current = decodeHiddenEntries(prefs[KEY_HIDDEN_PLAYLIST_TRACKS].orEmpty())
                .toMutableMap()
            val cleaned = mediaIds.filter { it.isNotBlank() }.toSet()
            if (cleaned.isEmpty()) {
                current.remove(playlistId)
            } else {
                current[playlistId] = cleaned
            }
            val encoded = linkedSetOf<String>()
            current.forEach { (plId, ids) ->
                ids.forEach { id -> encoded.add(encodeHiddenEntry(plId, id)) }
            }
            prefs[KEY_HIDDEN_PLAYLIST_TRACKS] = encoded
        }
    }

    suspend fun replaceExcludedTasteProfileIds(mediaIds: Set<String>) {
        context.trackPreferencesDataStore.edit { prefs ->
            prefs[KEY_EXCLUDED_TASTE_PROFILE_IDS] = mediaIds.filter { it.isNotBlank() }.toSet()
        }
    }

    suspend fun syncRemoteFolders(remoteFolders: List<PlaylistFolder>) {
        context.trackPreferencesDataStore.edit { prefs ->
            val sanitized = remoteFolders
                .mapNotNull { folder ->
                    val id = folder.id.trim()
                    val name = sanitizeFolderName(folder.name)
                    if (id.isEmpty() || name.isEmpty()) null
                    else folder.copy(id = id, name = name)
                }
                .distinctBy { it.id }
            prefs[KEY_PLAYLIST_FOLDERS] = sanitized.mapTo(LinkedHashSet(), ::encodeFolder)
            val validIds = sanitized.mapTo(HashSet()) { it.id }
            val nextAssignments = decodeFolderAssignments(prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS].orEmpty())
                .filterValues { it in validIds }
            prefs[KEY_PLAYLIST_FOLDER_ASSIGNMENTS] = nextAssignments
                .mapTo(LinkedHashSet()) { (plId, fId) -> encodeFolderAssignment(plId, fId) }
        }
    }

    suspend fun upsertPlaylistFolderWithId(folder: PlaylistFolder) {
        val id = folder.id.trim()
        val cleanName = sanitizeFolderName(folder.name)
        if (id.isEmpty() || cleanName.isEmpty()) return
        context.trackPreferencesDataStore.edit { prefs ->
            val existing = decodeFolders(prefs[KEY_PLAYLIST_FOLDERS].orEmpty())
                .filterNot { it.id == id }
            val next = existing + folder.copy(id = id, name = cleanName)
            prefs[KEY_PLAYLIST_FOLDERS] = next.mapTo(LinkedHashSet(), ::encodeFolder)
        }
    }

    companion object {
        private val KEY_HIDDEN_PLAYLIST_TRACKS = stringSetPreferencesKey("hidden_playlist_tracks")
        private val KEY_EXCLUDED_TASTE_PROFILE_IDS = stringSetPreferencesKey("excluded_taste_profile_ids")
        private val KEY_PLAYLIST_FOLDERS = stringSetPreferencesKey("playlist_folders_v1")
        private val KEY_PLAYLIST_FOLDER_ASSIGNMENTS = stringSetPreferencesKey("playlist_folder_assignments_v1")

        internal fun sanitizeFolderName(raw: String): String =
            raw.trim().replace("|", "/").replace("\n", " ").take(64)

        internal fun encodeHiddenEntry(playlistId: Long, mediaId: String): String = "$playlistId:$mediaId"

        internal fun decodeHiddenEntries(entries: Set<String>): Map<Long, Set<String>> {
            val map = linkedMapOf<Long, MutableSet<String>>()
            entries.forEach { raw ->
                val sep = raw.indexOf(':')
                if (sep > 0 && sep < raw.lastIndex) {
                    val plId = raw.substring(0, sep).toLongOrNull() ?: return@forEach
                    val mediaId = raw.substring(sep + 1)
                    if (mediaId.isNotBlank()) {
                        map.getOrPut(plId) { linkedSetOf() }.add(mediaId)
                    }
                }
            }
            return map.mapValues { it.value.toSet() }
        }

        internal fun encodeFolder(folder: PlaylistFolder): String =
            "${folder.id}|${folder.createdAtMs}|${sanitizeFolderName(folder.name)}"

        internal fun decodeFolders(entries: Set<String>): List<PlaylistFolder> {
            return entries.mapNotNull { raw ->
                val first = raw.indexOf('|')
                val second = if (first > 0) raw.indexOf('|', first + 1) else -1
                if (first <= 0 || second <= first + 1 || second >= raw.lastIndex) return@mapNotNull null
                val id = raw.substring(0, first)
                val createdAt = raw.substring(first + 1, second).toLongOrNull() ?: 0L
                val name = raw.substring(second + 1).trim()
                if (id.isBlank() || name.isBlank()) return@mapNotNull null
                PlaylistFolder(id = id, name = name, createdAtMs = createdAt)
            }.sortedWith(compareBy<PlaylistFolder> { it.name.lowercase() }.thenBy { it.createdAtMs })
        }

        internal fun encodeFolderAssignment(playlistId: Long, folderId: String): String = "$playlistId:$folderId"

        internal fun decodeFolderAssignments(entries: Set<String>): Map<Long, String> {
            val map = linkedMapOf<Long, String>()
            entries.forEach { raw ->
                val sep = raw.indexOf(':')
                if (sep > 0 && sep < raw.lastIndex) {
                    val plId = raw.substring(0, sep).toLongOrNull() ?: return@forEach
                    val folderId = raw.substring(sep + 1).trim()
                    if (folderId.isNotBlank()) {
                        map[plId] = folderId
                    }
                }
            }
            return map
        }
    }
}
