package com.example.data.cloud

import android.content.Context
import com.example.data.AudioTrack
import com.example.data.PlaylistFolder
import com.example.data.TrackPreferencesRepository
import com.example.data.db.CubicMusicDatabase
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity
import com.example.playback.DspPreferencesRepository
import com.example.playback.OfflineAndCachePreferences
import com.example.playback.PlaybackServiceBridge
import com.example.playback.YouTubeIFrameFallbackBridge
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class CloudSyncStatus {
    NOT_CONFIGURED,
    SIGNED_OUT,
    SIGNING_IN,
    SYNCING,
    SYNCED,
    ERROR,
}

data class CloudSyncState(
    val status: CloudSyncStatus = CloudSyncStatus.SIGNED_OUT,
    val isConfigured: Boolean = false,
    val uid: String? = null,
    val displayName: String? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val lastSyncedAtMs: Long? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastErrorTimestampMs: Long? = null,
    val recommendBrowserSignIn: Boolean = false,
    val syncedPlaylistsCount: Int = 0,
    val syncedLikedCount: Int = 0,
    val syncedFoldersCount: Int = 0,
) {
    val isSignedIn: Boolean
        get() = !uid.isNullOrBlank() &&
            (status == CloudSyncStatus.SYNCED || status == CloudSyncStatus.SYNCING || status == CloudSyncStatus.ERROR)
}

/**
 * Full two-way live Cloud Firestore sync repository targeting Music Stream Pro Web's Firebase
 * project (`tranquil-site-6k4jk`) and Enterprise named database
 * (`ai-studio-b8a27c2d-a579-46aa-bc75-ce34b88703a9`).
 *
 * Synced collections:
 * - `users/{uid}`
 * - `users/{uid}/playlists/{playlistId}`
 * - `users/{uid}/folders/{folderId}`
 * - `users/{uid}/likedSongs/{trackId}` (create / delete only, never update)
 * - `users/{uid}/history/{entryId}`
 * - `users/{uid}/searchHistory/{searchId}`
 */
class CloudSyncRepository(
    private val context: Context,
    initialHandles: CloudFirebaseHandles?,
    private val database: CubicMusicDatabase,
    private val trackPrefs: TrackPreferencesRepository,
    private val dspPrefs: DspPreferencesRepository,
    private val storagePrefs: OfflineAndCachePreferences,
) {
    @Volatile
    private var handles: CloudFirebaseHandles? = initialHandles
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val songDao = database.songDao()
    private val playlistDao = database.playlistDao()
    private val historyDao = database.historyAndStatsDao()
    private val searchDao = database.searchAndSessionDao()

    private val discoverPrefs = context.getSharedPreferences(DISCOVER_PREFS_NAME, Context.MODE_PRIVATE)
    private val lyricsPrefs = context.getSharedPreferences(LYRICS_PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        if (initialHandles == null) {
            CloudSyncState(
                status = CloudSyncStatus.NOT_CONFIGURED,
                isConfigured = false,
                statusMessage = "Set FIREBASE_API_KEY in AI Studio Secrets to enable live cloud sync",
            )
        } else {
            val user = initialHandles.auth.currentUser
            if (user != null) {
                CloudSyncState(
                    status = CloudSyncStatus.SYNCING,
                    isConfigured = true,
                    uid = user.uid,
                    displayName = user.displayName,
                    email = user.email,
                    photoUrl = user.photoUrl?.toString(),
                    statusMessage = "Connecting to Cloud Sync…",
                )
            } else {
                CloudSyncState(
                    status = CloudSyncStatus.SIGNED_OUT,
                    isConfigured = true,
                    statusMessage = "Sign in with Google to sync with Music Stream Pro Web",
                )
            }
        },
    )
    val state: StateFlow<CloudSyncState> = _state.asStateFlow()

    private val _remoteFollowedArtists = MutableStateFlow<Set<String>?>(null)
    val remoteFollowedArtists: StateFlow<Set<String>?> = _remoteFollowedArtists.asStateFlow()

    private val _remoteRomanizeLyrics = MutableStateFlow<Boolean?>(null)
    val remoteRomanizeLyrics: StateFlow<Boolean?> = _remoteRomanizeLyrics.asStateFlow()

    private val applyingRemote = AtomicBoolean(false)
    private val listenerLock = Any()
    private val activeListeners = mutableListOf<ListenerRegistration>()
    @Volatile
    private var attachedUid: String? = null

    private val knownUserProfileExists = AtomicBoolean(false)
    private val knownRemotePlaylistIds = ConcurrentHashMap.newKeySet<String>()
    private val knownRemoteFolderIds = ConcurrentHashMap.newKeySet<String>()
    private val knownRemoteLikedDocIds = ConcurrentHashMap.newKeySet<String>()
    private val syncedLikedMediaIds = ConcurrentHashMap.newKeySet<String>()
    private val knownRemoteSearchIds = ConcurrentHashMap.newKeySet<String>()

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        if (user != null) {
            onUserAuthenticated(user)
        } else {
            detachListeners()
            clearSessionCaches()
            _state.update { current ->
                // Never wipe active sign-in flow or diagnostic error messages on initial/null auth callback
                if (current.status == CloudSyncStatus.SIGNING_IN) {
                    current
                } else if (current.uid != null) {
                    CloudSyncState(
                        status = CloudSyncStatus.SIGNED_OUT,
                        isConfigured = handles != null,
                        statusMessage = "Signed out of Cloud Sync",
                    )
                } else {
                    current.copy(
                        status = if (handles != null) CloudSyncStatus.SIGNED_OUT else CloudSyncStatus.NOT_CONFIGURED,
                        isConfigured = handles != null,
                    )
                }
            }
        }
    }

    init {
        if (initialHandles != null) {
            initialHandles.auth.addAuthStateListener(authStateListener)
            initialHandles.auth.currentUser?.let { existingUser ->
                onUserAuthenticated(existingUser)
            }
        }
    }

    fun saveFirebaseApiKeyAndReinitialize(rawKey: String): Boolean {
        val saved = CloudFirebaseBootstrap.saveRuntimeApiKey(context, rawKey)
        if (saved == null) {
            _state.update {
                it.copy(
                    status = CloudSyncStatus.NOT_CONFIGURED,
                    isConfigured = false,
                    errorMessage = "Please enter a valid Firebase Web API key for project ${CloudFirebaseBootstrap.PROJECT_ID}.",
                    lastErrorTimestampMs = System.currentTimeMillis(),
                )
            }
            return false
        }
        val initialized = CloudFirebaseBootstrap.initialize(context)
        if (initialized == null) {
            _state.update {
                it.copy(
                    status = CloudSyncStatus.NOT_CONFIGURED,
                    isConfigured = false,
                    errorMessage = CloudFirebaseBootstrap.lastInitFailureReason
                        ?: "Failed to initialize Firebase with the provided API key.",
                    lastErrorTimestampMs = System.currentTimeMillis(),
                )
            }
            return false
        }
        handles = initialized
        initialized.auth.addAuthStateListener(authStateListener)
        val existingUser = initialized.auth.currentUser
        if (existingUser != null) {
            onUserAuthenticated(existingUser)
        } else {
            _state.update {
                it.copy(
                    status = CloudSyncStatus.SIGNED_OUT,
                    isConfigured = true,
                    errorMessage = null,
                    statusMessage = "API key saved — tap Sign in with Google",
                )
            }
        }
        return true
    }

    suspend fun signInWithGoogle(activityContext: Context) {
        val h = handles ?: CloudFirebaseBootstrap.initialize(activityContext)?.also { initialized ->
            handles = initialized
            initialized.auth.addAuthStateListener(authStateListener)
        }
        if (h == null) {
            val detail = CloudFirebaseBootstrap.lastInitFailureReason
                ?: "Cloud Sync needs FIREBASE_API_KEY in AI Studio Secrets (or R.string.firebase_web_api_key / google-services.json) for project ${CloudFirebaseBootstrap.PROJECT_ID}."
            _state.update {
                it.copy(
                    status = CloudSyncStatus.NOT_CONFIGURED,
                    isConfigured = false,
                    errorMessage = detail,
                    lastErrorTimestampMs = System.currentTimeMillis(),
                    statusMessage = null,
                )
            }
            return
        }
        if (_state.value.status == CloudSyncStatus.SIGNING_IN) return
        _state.update {
            it.copy(
                status = CloudSyncStatus.SIGNING_IN,
                statusMessage = "Signing in with Google…",
                errorMessage = null,
            )
        }
        withContext(Dispatchers.Main.immediate) {
            when (val result = CloudAuthManager.signInInteractiveWithGoogle(activityContext, h.firebaseApp)) {
                is CloudAuthResult.Success -> {
                    onUserAuthenticated(result.user)
                }
                is CloudAuthResult.Cancelled -> {
                    val user = h.auth.currentUser
                    _state.update {
                        if (user != null) {
                            it.copy(
                                status = CloudSyncStatus.SYNCED,
                                statusMessage = null,
                                errorMessage = null,
                                recommendBrowserSignIn = false,
                            )
                        } else {
                            it.copy(
                                status = CloudSyncStatus.SIGNED_OUT,
                                statusMessage = null,
                                errorMessage = "${result.diagnosticMessage} — Tap \"Continue with Google (Browser)\" below to sign in directly.",
                                lastErrorTimestampMs = System.currentTimeMillis(),
                                recommendBrowserSignIn = true,
                            )
                        }
                    }
                }
                is CloudAuthResult.Error -> {
                    _state.update {
                        it.copy(
                            status = if (h.auth.currentUser != null) CloudSyncStatus.ERROR else CloudSyncStatus.SIGNED_OUT,
                            errorMessage = result.message,
                            lastErrorTimestampMs = System.currentTimeMillis(),
                            recommendBrowserSignIn = true,
                            statusMessage = null,
                        )
                    }
                }
            }
        }
    }

    suspend fun signInWithGoogleBrowser(activityContext: Context) {
        val h = handles ?: CloudFirebaseBootstrap.initialize(activityContext)?.also { initialized ->
            handles = initialized
            initialized.auth.addAuthStateListener(authStateListener)
        }
        if (h == null) {
            val detail = CloudFirebaseBootstrap.lastInitFailureReason
                ?: "Cloud Sync needs FIREBASE_API_KEY in AI Studio Secrets (or R.string.firebase_web_api_key / google-services.json) for project ${CloudFirebaseBootstrap.PROJECT_ID}."
            _state.update {
                it.copy(
                    status = CloudSyncStatus.NOT_CONFIGURED,
                    isConfigured = false,
                    errorMessage = detail,
                    lastErrorTimestampMs = System.currentTimeMillis(),
                    statusMessage = null,
                )
            }
            return
        }
        if (_state.value.status == CloudSyncStatus.SIGNING_IN) return
        _state.update {
            it.copy(
                status = CloudSyncStatus.SIGNING_IN,
                statusMessage = "Opening Google Sign-In in browser…",
                errorMessage = null,
            )
        }
        withContext(Dispatchers.Main.immediate) {
            when (val result = CloudAuthManager.signInWithGoogleBrowserProvider(activityContext, h.firebaseApp)) {
                is CloudAuthResult.Success -> {
                    onUserAuthenticated(result.user)
                }
                is CloudAuthResult.Cancelled -> {
                    val user = h.auth.currentUser
                    _state.update {
                        if (user != null) {
                            it.copy(status = CloudSyncStatus.SYNCED, statusMessage = null, errorMessage = null)
                        } else {
                            it.copy(
                                status = CloudSyncStatus.SIGNED_OUT,
                                statusMessage = null,
                                errorMessage = result.diagnosticMessage,
                                lastErrorTimestampMs = System.currentTimeMillis(),
                                recommendBrowserSignIn = true,
                            )
                        }
                    }
                }
                is CloudAuthResult.Error -> {
                    _state.update {
                        it.copy(
                            status = if (h.auth.currentUser != null) CloudSyncStatus.ERROR else CloudSyncStatus.SIGNED_OUT,
                            errorMessage = result.message,
                            lastErrorTimestampMs = System.currentTimeMillis(),
                            recommendBrowserSignIn = true,
                            statusMessage = null,
                        )
                    }
                }
            }
        }
    }

    suspend fun checkPendingAuthResult(appOrActivityContext: Context) {
        val h = handles ?: CloudFirebaseBootstrap.initialize(appOrActivityContext)?.also { initialized ->
            handles = initialized
            initialized.auth.addAuthStateListener(authStateListener)
        } ?: return
        val existingUser = h.auth.currentUser
        if (existingUser != null && _state.value.uid != existingUser.uid) {
            onUserAuthenticated(existingUser)
            return
        }
        when (val result = CloudAuthManager.consumePendingAuthResult(h.firebaseApp)) {
            is CloudAuthResult.Success -> onUserAuthenticated(result.user)
            is CloudAuthResult.Error -> {
                _state.update {
                    it.copy(
                        status = if (h.auth.currentUser != null) CloudSyncStatus.ERROR else CloudSyncStatus.SIGNED_OUT,
                        errorMessage = result.message,
                        lastErrorTimestampMs = System.currentTimeMillis(),
                        recommendBrowserSignIn = true,
                        statusMessage = null,
                    )
                }
            }
            else -> Unit
        }
    }

    fun signOut(activityContext: Context) {
        val h = handles ?: return
        scope.launch {
            CloudAuthManager.signOut(
                context = activityContext,
                auth = h.auth,
                beforeAuthSignOut = {
                    detachListeners()
                    clearSessionCaches()
                },
            )
            _state.value = CloudSyncState(
                status = CloudSyncStatus.SIGNED_OUT,
                isConfigured = true,
                statusMessage = "Signed out of Cloud Sync",
            )
        }
    }

    fun clearErrorMessage() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun syncNow() {
        val h = handles ?: return
        val user = h.auth.currentUser ?: return
        scope.launch {
            performFullTwoWaySync(user)
        }
    }

    // ---- Granular Live Push Hooks (Android -> Firestore) ----

    fun pushPlaylistById(playlistId: Long) {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            pushSinglePlaylistInternal(h, user.uid, playlistId)
        }
    }

    fun deleteRemotePlaylist(browseIdOrCloudId: String?) {
        if (applyingRemote.get() || browseIdOrCloudId.isNullOrBlank()) return
        val (h, user) = activeSession() ?: return
        val cloudId = browseIdOrCloudId.removePrefix(CloudSyncSchema.CLOUD_BROWSE_ID_PREFIX)
            .let { CloudSyncSchema.sanitizeDocId(it, "pl") }
        scope.launch {
            val path = "users/${user.uid}/playlists/$cloudId"
            try {
                h.firestore.collection("users").document(user.uid)
                    .collection("playlists").document(cloudId)
                    .delete().await()
                knownRemotePlaylistIds.remove(cloudId)
                // Clean up any auto-sharded overflow docs (`${cloudId}__partN`)
                val prefix = "${cloudId.take(115)}__part"
                knownRemotePlaylistIds.filter { it.startsWith(prefix) }.forEach { shardId ->
                    runCatching {
                        h.firestore.collection("users").document(user.uid)
                            .collection("playlists").document(shardId)
                            .delete().await()
                    }
                    knownRemotePlaylistIds.remove(shardId)
                }
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.DELETE, path, h.auth)
            }
        }
    }

    fun pushFolder(folder: PlaylistFolder) {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            pushSingleFolderInternal(h, user.uid, folder)
        }
    }

    fun deleteRemoteFolder(folderId: String) {
        if (applyingRemote.get() || folderId.isBlank()) return
        val (h, user) = activeSession() ?: return
        val safeId = CloudSyncSchema.sanitizeDocId(folderId, "fld")
        scope.launch {
            val path = "users/${user.uid}/folders/$safeId"
            try {
                h.firestore.collection("users").document(user.uid)
                    .collection("folders").document(safeId)
                    .delete().await()
                knownRemoteFolderIds.remove(safeId)
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.DELETE, path, h.auth)
            }
        }
    }

    fun pushLikeState(track: AudioTrack, liked: Boolean) {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            pushLikeStateInternal(h, user.uid, track, liked)
        }
    }

    fun pushLikeStateByMediaId(mediaId: String) {
        if (applyingRemote.get() || mediaId.isBlank()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            val song = songDao.getSongById(mediaId) ?: return@launch
            pushLikeStateInternal(h, user.uid, song.toAudioTrack(), song.isFavorite)
        }
    }

    fun pushBulkLikedTracks(tracks: List<AudioTrack>) {
        if (applyingRemote.get() || tracks.isEmpty()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            tracks.distinctBy { it.mediaId }.forEach { track ->
                pushLikeStateInternal(h, user.uid, track, liked = true)
            }
        }
    }

    fun pushHistoryEvent(
        track: AudioTrack,
        listenedDurationMs: Long,
        playedAtMs: Long = System.currentTimeMillis(),
    ) {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            val (entryId, payload) = CloudSyncSchema.buildHistoryPayload(
                track = track,
                uid = user.uid,
                listenedDurationMs = listenedDurationMs,
                playedAtMs = playedAtMs,
            )
            val path = "users/${user.uid}/history/$entryId"
            try {
                h.firestore.collection("users").document(user.uid)
                    .collection("history").document(entryId)
                    .set(payload).await()
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.CREATE, path, h.auth)
            }
        }
    }

    fun pushSearchQuery(query: String, category: String = "all") {
        if (applyingRemote.get() || query.isBlank()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            val (searchId, payload) = CloudSyncSchema.buildSearchHistoryPayload(
                query = query,
                category = category,
                uid = user.uid,
            )
            val path = "users/${user.uid}/searchHistory/$searchId"
            try {
                val docRef = h.firestore.collection("users").document(user.uid)
                    .collection("searchHistory").document(searchId)
                // searchHistory has `allow update: if false`; delete first if it exists before creating
                val exists = (searchId in knownRemoteSearchIds) ||
                    runCatching { docRef.get().await().exists() }.getOrDefault(false)
                if (exists) {
                    runCatching { docRef.delete().await() }
                }
                docRef.set(payload).await()
                knownRemoteSearchIds.add(searchId)
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.WRITE, path, h.auth)
            }
        }
    }

    fun deleteRemoteSearchQuery(query: String) {
        if (applyingRemote.get() || query.isBlank()) return
        val (h, user) = activeSession() ?: return
        val searchId = CloudSyncSchema.searchDocId(query)
        scope.launch {
            val path = "users/${user.uid}/searchHistory/$searchId"
            try {
                h.firestore.collection("users").document(user.uid)
                    .collection("searchHistory").document(searchId)
                    .delete().await()
                knownRemoteSearchIds.remove(searchId)
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.DELETE, path, h.auth)
            }
        }
    }

    fun clearRemoteSearchHistory() {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            val path = "users/${user.uid}/searchHistory"
            try {
                val docs = h.firestore.collection("users").document(user.uid)
                    .collection("searchHistory")
                    .whereEqualTo("ownerId", user.uid)
                    .get().await().documents
                docs.chunked(400).forEach { chunk ->
                    val batch = h.firestore.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
                knownRemoteSearchIds.clear()
                markSyncedNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.DELETE, path, h.auth)
            }
        }
    }

    fun pushUserProfileAndSettings() {
        if (applyingRemote.get()) return
        val (h, user) = activeSession() ?: return
        scope.launch {
            pushUserProfileInternal(h, user)
        }
    }

    // ---- Internal Sync & Real-Time Listeners ----

    private fun activeSession(): Pair<CloudFirebaseHandles, FirebaseUser>? {
        val h = handles ?: return null
        val user = h.auth.currentUser ?: return null
        return h to user
    }

    private fun onUserAuthenticated(user: FirebaseUser) {
        _state.update {
            it.copy(
                status = CloudSyncStatus.SYNCING,
                isConfigured = true,
                uid = user.uid,
                displayName = user.displayName ?: it.displayName,
                email = user.email ?: it.email,
                photoUrl = user.photoUrl?.toString() ?: it.photoUrl,
                statusMessage = "Syncing with Music Stream Pro Web…",
                errorMessage = null,
            )
        }
        val alreadyAttached = synchronized(listenerLock) { attachedUid == user.uid && activeListeners.isNotEmpty() }
        if (!alreadyAttached) {
            scope.launch {
                performFullTwoWaySync(user)
            }
        }
    }

    private fun attachRealtimeListeners(user: FirebaseUser) {
        val h = handles ?: return
        detachListeners()
        val uid = user.uid
        val userDocRef = h.firestore.collection("users").document(uid)

        synchronized(listenerLock) {
            attachedUid = uid

            // 1. User profile, followed artists, taste exclusions & settings
            activeListeners += userDocRef.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleListenerError("users/$uid", error)
                    return@addSnapshotListener
                }
                if (snapshot != null && snapshot.exists()) {
                    knownUserProfileExists.set(true)
                    scope.launch { applyRemoteUserProfile(snapshot) }
                }
            }

            // 2. Playlists (allow list requires existing().ownerId == request.auth.uid)
            activeListeners += userDocRef.collection("playlists")
                .whereEqualTo("ownerId", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleListenerError("users/$uid/playlists", error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        scope.launch { applyRemotePlaylists(snapshot.documents) }
                    }
                }

            // 3. Folders
            activeListeners += userDocRef.collection("folders")
                .whereEqualTo("ownerId", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleListenerError("users/$uid/folders", error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        scope.launch { applyRemoteFolders(snapshot.documents) }
                    }
                }

            // 4. Liked Songs
            activeListeners += userDocRef.collection("likedSongs")
                .whereEqualTo("ownerId", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleListenerError("users/$uid/likedSongs", error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        scope.launch { applyRemoteLikedSongs(snapshot.documents) }
                    }
                }

            // 5. Listening History (filter ownerId without composite index requirement)
            activeListeners += userDocRef.collection("history")
                .whereEqualTo("ownerId", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleListenerError("users/$uid/history", error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        val sorted = snapshot.documents
                            .sortedByDescending { it.getTimestamp("playedAt")?.toDate()?.time ?: 0L }
                            .take(200)
                        scope.launch { applyRemoteHistory(sorted) }
                    }
                }

            // 6. Search History (filter ownerId without composite index requirement)
            activeListeners += userDocRef.collection("searchHistory")
                .whereEqualTo("ownerId", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleListenerError("users/$uid/searchHistory", error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        val sorted = snapshot.documents
                            .sortedByDescending { it.getTimestamp("searchedAt")?.toDate()?.time ?: 0L }
                            .take(50)
                        scope.launch { applyRemoteSearchHistory(sorted) }
                    }
                }
        }
    }

    private fun detachListeners() {
        synchronized(listenerLock) {
            activeListeners.forEach { reg -> runCatching { reg.remove() } }
            activeListeners.clear()
            attachedUid = null
        }
    }

    private fun clearSessionCaches() {
        knownUserProfileExists.set(false)
        knownRemotePlaylistIds.clear()
        knownRemoteFolderIds.clear()
        knownRemoteLikedDocIds.clear()
        syncedLikedMediaIds.clear()
        knownRemoteSearchIds.clear()
    }

    private fun handleListenerError(path: String, error: Exception) {
        val h = handles ?: return
        CloudFirebaseBootstrap.handleFirestoreError(error, FirestoreOperationType.LIST, path, h.auth)
        _state.update {
            it.copy(
                status = CloudSyncStatus.ERROR,
                errorMessage = "[$path] ${error.localizedMessage ?: "Firestore listener error"}",
            )
        }
    }

    private suspend fun performFullTwoWaySync(user: FirebaseUser) = withContext(Dispatchers.IO) {
        val h = handles ?: return@withContext
        val uid = user.uid
        _state.update {
            it.copy(
                status = CloudSyncStatus.SYNCING,
                statusMessage = "Syncing library & settings…",
                errorMessage = null,
            )
        }

        try {
            val userDocRef = h.firestore.collection("users").document(uid)

            // 1. Ensure parent users/{uid} exists FIRST (subcollection rules require hasParentUser(uid))
            val remoteProfile = userDocRef.get().await()
            if (remoteProfile.exists()) {
                knownUserProfileExists.set(true)
                applyRemoteUserProfile(remoteProfile)
            } else {
                pushUserProfileInternal(h, user)
            }

            // Attach realtime listeners only after parent users/{uid} exists
            val listenersReady = synchronized(listenerLock) { attachedUid == uid && activeListeners.isNotEmpty() }
            if (!listenersReady) {
                attachRealtimeListeners(user)
            }

            val remoteFolders = userDocRef.collection("folders")
                .whereEqualTo("ownerId", uid)
                .get().await().documents
            applyRemoteFolders(remoteFolders)

            val remotePlaylists = userDocRef.collection("playlists")
                .whereEqualTo("ownerId", uid)
                .get().await().documents
            applyRemotePlaylists(remotePlaylists)

            val remoteLiked = userDocRef.collection("likedSongs")
                .whereEqualTo("ownerId", uid)
                .get().await().documents
            applyRemoteLikedSongs(remoteLiked)

            val remoteHistory = userDocRef.collection("history")
                .whereEqualTo("ownerId", uid)
                .get().await().documents
                .sortedByDescending { it.getTimestamp("playedAt")?.toDate()?.time ?: 0L }
                .take(200)
            applyRemoteHistory(remoteHistory)

            val remoteSearches = userDocRef.collection("searchHistory")
                .whereEqualTo("ownerId", uid)
                .get().await().documents
                .sortedByDescending { it.getTimestamp("searchedAt")?.toDate()?.time ?: 0L }
                .take(50)
            applyRemoteSearchHistory(remoteSearches)

            // 2. Push local-only items up to Firestore
            val localFolders = trackPrefs.playlistFoldersFlow.first().folders
            localFolders.forEach { folder ->
                val safeId = CloudSyncSchema.sanitizeDocId(folder.id, "fld")
                if (safeId !in knownRemoteFolderIds) {
                    pushSingleFolderInternal(h, uid, folder)
                }
            }

            val localPlaylists = playlistDao.getAllPlaylistsSnapshot()
            localPlaylists.forEach { playlist ->
                val cloudId = CloudSyncSchema.playlistCloudId(playlist)
                if (cloudId !in knownRemotePlaylistIds) {
                    pushSinglePlaylistInternal(h, uid, playlist.playlistId)
                }
            }

            val localFavorites = songDao.getAllSongsSnapshot().filter { it.isFavorite }
            localFavorites.forEach { song ->
                val docId = CloudSyncSchema.sanitizeDocId(song.mediaId, "trk")
                if (docId !in knownRemoteLikedDocIds) {
                    pushLikeStateInternal(h, uid, song.toAudioTrack(), liked = true)
                }
            }

            val localSearches = searchDao.getAllSearchHistorySnapshot().take(25)
            localSearches.forEach { entry ->
                val searchId = CloudSyncSchema.searchDocId(entry.query)
                if (searchId !in knownRemoteSearchIds) {
                    val (_, payload) = CloudSyncSchema.buildSearchHistoryPayload(entry.query, "all", uid)
                    runCatching {
                        userDocRef.collection("searchHistory").document(searchId).set(payload).await()
                        knownRemoteSearchIds.add(searchId)
                    }
                }
            }

            pushUserProfileInternal(h, user)

            _state.update {
                it.copy(
                    status = CloudSyncStatus.SYNCED,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    statusMessage = "Live synced with Music Stream Pro Web",
                    errorMessage = null,
                    syncedPlaylistsCount = knownRemotePlaylistIds.size,
                    syncedLikedCount = knownRemoteLikedDocIds.size,
                    syncedFoldersCount = knownRemoteFolderIds.size,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.GET, "users/$uid", h.auth)
            _state.update {
                it.copy(
                    status = CloudSyncStatus.ERROR,
                    errorMessage = e.localizedMessage ?: "Cloud sync failed",
                    statusMessage = null,
                )
            }
        }
    }

    private suspend fun pushUserProfileInternal(h: CloudFirebaseHandles, user: FirebaseUser) {
        val uid = user.uid
        val path = "users/$uid"
        try {
            val dsp = dspPrefs.dspSettingsFlow.first()
            val storage = storagePrefs.settingsFlow.first()
            val hiddenMap = trackPrefs.hiddenPlaylistTracksFlow.first()
            val excludedTrackIds = trackPrefs.excludedTasteProfileIdsFlow.first().toList()
            val followedArtists = discoverPrefs.getStringSet(KEY_FOLLOWED_ARTIST_IDS, emptySet())
                ?.toList().orEmpty()
            val romanizeLyrics = lyricsPrefs.getBoolean(KEY_ROMANIZE_EN, false)
            val smartShuffle = PlaybackServiceBridge.playbackState.value.smartShuffleEnabled ||
                YouTubeIFrameFallbackBridge.state.value.smartShuffleEnabled

            val allHiddenTrackIds = hiddenMap.values.flatten().distinct()

            val userDocRef = h.firestore.collection("users").document(uid)
            val includeCreatedAt = if (knownUserProfileExists.get()) {
                false
            } else {
                val exists = runCatching { userDocRef.get().await().exists() }.getOrDefault(false)
                knownUserProfileExists.set(exists)
                !exists
            }

            val payload = CloudSyncSchema.buildUserProfilePayload(
                uid = uid,
                displayName = user.displayName.orEmpty(),
                email = user.email.orEmpty(),
                photoURL = user.photoUrl?.toString().orEmpty(),
                followedArtists = followedArtists,
                hiddenTrackIds = allHiddenTrackIds,
                tasteExcludedTrackIds = excludedTrackIds,
                tasteExcludedPlaylistIds = emptyList(),
                dspSettings = dsp,
                autoplay = storage.autoplayEnabled,
                smartShuffle = smartShuffle,
                romanizeLyrics = romanizeLyrics,
                includeCreatedAt = includeCreatedAt,
            )
            if (includeCreatedAt) {
                userDocRef.set(payload).await()
                knownUserProfileExists.set(true)
            } else {
                // firestore.rules allow update only for exact affectedKeys() groups
                userDocRef.update(
                    mapOf(
                        "displayName" to payload["displayName"],
                        "email" to payload["email"],
                        "photoURL" to payload["photoURL"],
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                userDocRef.update(
                    mapOf(
                        "followedArtists" to payload["followedArtists"],
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                userDocRef.update(
                    mapOf(
                        "hiddenTrackIds" to payload["hiddenTrackIds"],
                        "tasteExcludedTrackIds" to payload["tasteExcludedTrackIds"],
                        "tasteExcludedPlaylistIds" to payload["tasteExcludedPlaylistIds"],
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                userDocRef.update(
                    mapOf(
                        "settings" to payload["settings"],
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            markSyncedNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.WRITE, path, h.auth)
        }
    }

    private suspend fun pushSinglePlaylistInternal(
        h: CloudFirebaseHandles,
        uid: String,
        playlistId: Long,
    ) {
        val playlist = playlistDao.getPlaylistById(playlistId) ?: return
        val cloudId = CloudSyncSchema.playlistCloudId(playlist)
        val cloudBrowseId = "${CloudSyncSchema.CLOUD_BROWSE_ID_PREFIX}$cloudId"
        if (playlist.browseId != cloudBrowseId) {
            runCatching {
                playlistDao.updatePlaylist(playlist.copy(browseId = cloudBrowseId))
            }
        }
            val songs = playlistDao.getSongsInPlaylistSnapshot(playlistId).map(SongEntity::toAudioTrack)
            val chunks = if (songs.isEmpty()) listOf(emptyList()) else songs.chunked(200)
            val hiddenIds = trackPrefs.hiddenPlaylistTracksFlow.first()[playlistId].orEmpty()
            val folderId = trackPrefs.playlistFoldersFlow.first().playlistToFolderId[playlistId]
            val path = "users/$uid/playlists/$cloudId"
            try {
                val docRef = h.firestore.collection("users").document(uid)
                    .collection("playlists").document(cloudId)
                val includeCreatedAt = if (cloudId in knownRemotePlaylistIds) {
                    false
                } else {
                    val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
                    if (exists) knownRemotePlaylistIds.add(cloudId)
                    !exists
                }
                val payload = CloudSyncSchema.buildPlaylistPayload(
                    cloudPlaylistId = cloudId,
                    uid = uid,
                    name = playlist.name,
                    description = playlist.description,
                    coverUrl = playlist.artworkPath,
                    folderId = folderId,
                    excludeFromTaste = false,
                    tracks = chunks[0],
                    hiddenTrackIds = hiddenIds,
                    includeCreatedAt = includeCreatedAt,
                )
                if (includeCreatedAt) {
                    docRef.set(payload).await()
                } else {
                    // firestore.rules allow update only for exact affectedKeys() groups
                    docRef.update(
                        mapOf(
                            "name" to payload["name"],
                            "description" to payload["description"],
                            "coverUrl" to payload["coverUrl"],
                            "coverGradient" to payload["coverGradient"],
                            "folderId" to payload["folderId"],
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                    docRef.update(
                        mapOf(
                            "tracks" to payload["tracks"],
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                    docRef.update(
                        mapOf(
                            "hiddenTrackIds" to payload["hiddenTrackIds"],
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                    docRef.update(
                        mapOf(
                            "excludeFromTaste" to payload["excludeFromTaste"],
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
                knownRemotePlaylistIds.add(cloudId)

                // Sync overflow chunks (>200 tracks) as linked `__shard_of:` docs so Web & Android merge them seamlessly
                val desiredShards = hashSetOf<String>()
                for (k in 1 until chunks.size) {
                    val partNum = k + 1
                    val shardId = CloudSyncSchema.sanitizeDocId("${cloudId.take(115)}__part$partNum", "pl")
                    desiredShards.add(shardId)
                    val shardRef = h.firestore.collection("users").document(uid)
                        .collection("playlists").document(shardId)
                    val shardExists = (shardId in knownRemotePlaylistIds) ||
                        runCatching { shardRef.get().await().exists() }.getOrDefault(false)
                    val shardPayload = CloudSyncSchema.buildPlaylistPayload(
                        cloudPlaylistId = shardId,
                        uid = uid,
                        name = "${playlist.name.take(105)} (Part $partNum)",
                        description = "__shard_of:$cloudId:$partNum",
                        coverUrl = playlist.artworkPath,
                        folderId = null,
                        excludeFromTaste = false,
                        tracks = chunks[k],
                        hiddenTrackIds = emptySet(),
                        includeCreatedAt = !shardExists,
                    )
                    if (!shardExists) {
                        shardRef.set(shardPayload).await()
                    } else {
                        shardRef.update(
                            mapOf(
                                "tracks" to shardPayload["tracks"],
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        ).await()
                    }
                    knownRemotePlaylistIds.add(shardId)
                }

                val shardPrefix = "${cloudId.take(115)}__part"
                knownRemotePlaylistIds.filter { it.startsWith(shardPrefix) && it !in desiredShards }.forEach { staleId ->
                    runCatching {
                        h.firestore.collection("users").document(uid)
                            .collection("playlists").document(staleId).delete().await()
                    }
                    knownRemotePlaylistIds.remove(staleId)
                }
                markSyncedNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.WRITE, path, h.auth)
        }
    }

    private suspend fun pushSingleFolderInternal(
        h: CloudFirebaseHandles,
        uid: String,
        folder: PlaylistFolder,
    ) {
        val safeId = CloudSyncSchema.sanitizeDocId(folder.id, "fld")
        val path = "users/$uid/folders/$safeId"
        try {
            val docRef = h.firestore.collection("users").document(uid)
                .collection("folders").document(safeId)
            val includeCreatedAt = if (safeId in knownRemoteFolderIds) {
                false
            } else {
                val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
                if (exists) knownRemoteFolderIds.add(safeId)
                !exists
            }
            val payload = CloudSyncSchema.buildFolderPayload(
                folder = folder,
                uid = uid,
                includeCreatedAt = includeCreatedAt,
            )
            if (includeCreatedAt) {
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to payload["name"],
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            knownRemoteFolderIds.add(safeId)
            markSyncedNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CloudFirebaseBootstrap.handleFirestoreError(e, FirestoreOperationType.WRITE, path, h.auth)
        }
    }

    /**
     * `users/{uid}/likedSongs/{trackId}` allows CREATE and DELETE ONLY (no UPDATE).
     */
    private suspend fun pushLikeStateInternal(
        h: CloudFirebaseHandles,
        uid: String,
        track: AudioTrack,
        liked: Boolean,
    ) {
        val (trackDocId, payload) = CloudSyncSchema.buildLikedSongPayload(track, uid)
        val path = "users/$uid/likedSongs/$trackDocId"
        val docRef = h.firestore.collection("users").document(uid)
            .collection("likedSongs").document(trackDocId)
        try {
            if (liked) {
                if (trackDocId in knownRemoteLikedDocIds) return
                val exists = runCatching { docRef.get().await().exists() }.getOrDefault(false)
                if (!exists) {
                    docRef.set(payload).await()
                }
                knownRemoteLikedDocIds.add(trackDocId)
                syncedLikedMediaIds.add(track.mediaId)
            } else {
                docRef.delete().await()
                knownRemoteLikedDocIds.remove(trackDocId)
                syncedLikedMediaIds.remove(track.mediaId)
            }
            markSyncedNow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val op = if (liked) FirestoreOperationType.CREATE else FirestoreOperationType.DELETE
            CloudFirebaseBootstrap.handleFirestoreError(e, op, path, h.auth)
        }
    }

    // ---- Remote -> Local Application Helpers ----

    private suspend fun applyRemoteUserProfile(snapshot: DocumentSnapshot) {
        val data = snapshot.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return
        runApplyingRemote {
            val remoteFollowed = (data["followedArtists"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?.toSet()
            if (remoteFollowed != null) {
                discoverPrefs.edit().putStringSet(KEY_FOLLOWED_ARTIST_IDS, remoteFollowed.toHashSet()).apply()
                _remoteFollowedArtists.value = remoteFollowed
            }

            val remoteTasteExcluded = (data["tasteExcludedTrackIds"] as? List<*>)
                ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?.toSet()
            if (remoteTasteExcluded != null) {
                trackPrefs.replaceExcludedTasteProfileIds(remoteTasteExcluded)
            }

            @Suppress("UNCHECKED_CAST")
            val rawSettings = data["settings"] as? Map<String, Any?>
            if (rawSettings != null) {
                val currentDsp = dspPrefs.dspSettingsFlow.first()
                val parsed = CloudSyncSchema.parseRemoteUserSettings(rawSettings, currentDsp)
                if (parsed.dspSettings != currentDsp) {
                    dspPrefs.updateDspSettings(parsed.dspSettings)
                }
                val currentStorage = storagePrefs.settingsFlow.first()
                if (currentStorage.autoplayEnabled != parsed.autoplay) {
                    storagePrefs.updateSettings(currentStorage.copy(autoplayEnabled = parsed.autoplay))
                    YouTubeIFrameFallbackBridge.setAutoplayEnabled(parsed.autoplay)
                }
                lyricsPrefs.edit().putBoolean(KEY_ROMANIZE_EN, parsed.romanizeLyrics).apply()
                _remoteRomanizeLyrics.value = parsed.romanizeLyrics
            }
        }
        markSyncedNow()
    }

    private suspend fun applyRemoteFolders(docs: List<DocumentSnapshot>) {
        val remoteFolders = docs.mapNotNull { doc ->
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return@mapNotNull null
            val id = (data["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: doc.id
            val name = (data["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val createdAtMs = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
            PlaylistFolder(id = id, name = name, createdAtMs = createdAtMs)
        }
        knownRemoteFolderIds.clear()
        remoteFolders.forEach { knownRemoteFolderIds.add(it.id) }

        if (remoteFolders.isNotEmpty()) {
            runApplyingRemote {
                val localFolders = trackPrefs.playlistFoldersFlow.first().folders
                val remoteById = remoteFolders.associateBy { it.id }
                val merged = remoteFolders + localFolders.filter { it.id !in remoteById && it.id.startsWith("fld_") }
                trackPrefs.syncRemoteFolders(merged)
            }
        }
        _state.update { it.copy(syncedFoldersCount = knownRemoteFolderIds.size) }
        markSyncedNow()
    }

    private suspend fun applyRemotePlaylists(docs: List<DocumentSnapshot>) {
        val shardPrefix = "__shard_of:"
        val seenRemoteCloudIds = hashSetOf<String>()
        val primaries = mutableListOf<Pair<DocumentSnapshot, Map<String, Any?>>>()
        val shardsByParent = hashMapOf<String, MutableList<Pair<Int, List<AudioTrack>>>>()

        for (doc in docs) {
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: continue
            val cloudId = (data["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: doc.id
            seenRemoteCloudIds.add(cloudId)
            val desc = (data["description"] as? String)?.trim().orEmpty()
            if (desc.startsWith(shardPrefix)) {
                val parts = desc.removePrefix(shardPrefix).split(":")
                val parentId = parts.getOrNull(0)?.trim().orEmpty()
                val partNum = parts.getOrNull(1)?.toIntOrNull() ?: 2
                if (parentId.isNotEmpty()) {
                    @Suppress("UNCHECKED_CAST")
                    val rawShardTracks = (data["tracks"] as? List<*>)
                        ?.mapNotNull { it as? Map<String, Any?> }
                        .orEmpty()
                    val shardTracks = rawShardTracks.mapNotNull { CloudSyncSchema.parseCompactTrackMap(it) }
                    shardsByParent.getOrPut(parentId) { mutableListOf() }.add(partNum to shardTracks)
                    continue
                }
            }
            primaries.add(doc to data)
        }

        runApplyingRemote {
            for ((doc, data) in primaries) {
                val cloudId = (data["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: doc.id
                val browseId = "${CloudSyncSchema.CLOUD_BROWSE_ID_PREFIX}$cloudId"
                val name = (data["name"] as? String)?.trim()?.ifBlank { "Untitled Playlist" } ?: "Untitled Playlist"
                val description = (data["description"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val coverUrl = (data["coverUrl"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val folderId = (data["folderId"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val createdAtMs = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
                val updatedAtMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()

                @Suppress("UNCHECKED_CAST")
                val rawTracks = (data["tracks"] as? List<*>)
                    ?.mapNotNull { it as? Map<String, Any?> }
                    .orEmpty()
                val baseTracks = rawTracks.mapNotNull { CloudSyncSchema.parseCompactTrackMap(it) }
                val orderedShards = shardsByParent[cloudId]?.sortedBy { it.first }?.flatMap { it.second }.orEmpty()
                val parsedTracks = baseTracks + orderedShards
                if (parsedTracks.isNotEmpty()) {
                    songDao.upsertPreservingUserState(parsedTracks.map(SongEntity::fromAudioTrack))
                }

                val existing = playlistDao.getPlaylistByBrowseId(browseId)
                val localPlaylistId = if (existing != null) {
                    playlistDao.updatePlaylist(
                        existing.copy(
                            name = name,
                            description = description,
                            artworkPath = coverUrl ?: existing.artworkPath,
                            updatedAtMs = updatedAtMs,
                        ),
                    )
                    existing.playlistId
                } else {
                    playlistDao.insertPlaylist(
                        PlaylistEntity(
                            browseId = browseId,
                            name = name,
                            description = description,
                            artworkPath = coverUrl,
                            createdAtMs = createdAtMs,
                            updatedAtMs = updatedAtMs,
                        ),
                    )
                }

                val existingLocalMediaIds = playlistDao.getSongsInPlaylistSnapshot(localPlaylistId).map { it.mediaId }
                val remoteMediaIds = parsedTracks.map { it.mediaId }
                val finalMediaIds = if (remoteMediaIds.size >= 200 && existingLocalMediaIds.size > remoteMediaIds.size) {
                    // Firestore rules cap `tracks` at 200 items per doc; preserve local overflow tracks (201+)
                    val remoteSet = remoteMediaIds.toHashSet()
                    remoteMediaIds + existingLocalMediaIds.filter { it !in remoteSet }
                } else {
                    remoteMediaIds
                }
                playlistDao.replaceSongsInPlaylist(localPlaylistId, finalMediaIds)
                trackPrefs.movePlaylistToFolder(localPlaylistId, folderId)

                val hiddenIds = (data["hiddenTrackIds"] as? List<*>)
                    ?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                    ?.toSet()
                    .orEmpty()
                trackPrefs.replaceHiddenTracksForPlaylist(localPlaylistId, hiddenIds)
            }

            // Delete local cloud-synced playlists that were explicitly deleted on Web
            val existingLocal = playlistDao.getAllPlaylistsSnapshot()
            existingLocal.forEach { pl ->
                val bId = pl.browseId ?: return@forEach
                if (bId.startsWith(CloudSyncSchema.CLOUD_BROWSE_ID_PREFIX)) {
                    val cId = bId.removePrefix(CloudSyncSchema.CLOUD_BROWSE_ID_PREFIX)
                    if (cId in knownRemotePlaylistIds && cId !in seenRemoteCloudIds) {
                        playlistDao.deletePlaylist(pl.playlistId)
                        trackPrefs.removePlaylistFromAllFolders(pl.playlistId)
                    }
                }
            }
        }
        knownRemotePlaylistIds.clear()
        knownRemotePlaylistIds.addAll(seenRemoteCloudIds)
        _state.update { it.copy(syncedPlaylistsCount = knownRemotePlaylistIds.size) }
        markSyncedNow()
    }

    private suspend fun applyRemoteLikedSongs(docs: List<DocumentSnapshot>) {
        val nextRemoteDocIds = hashSetOf<String>()
        val nextLikedTracks = mutableListOf<Pair<AudioTrack, Long>>()

        for (doc in docs) {
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: continue
            nextRemoteDocIds.add(doc.id)
            val track = CloudSyncSchema.parseCompactTrackMap(data) ?: continue
            val likedAtMs = (data["likedAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
            nextLikedTracks += track to likedAtMs
        }

        val nextLikedMediaIds = nextLikedTracks.mapTo(HashSet()) { it.first.mediaId }

        runApplyingRemote {
            if (nextLikedTracks.isNotEmpty()) {
                songDao.upsertPreservingUserState(nextLikedTracks.map { SongEntity.fromAudioTrack(it.first) })
                nextLikedTracks.forEach { (track, likedAtMs) ->
                    songDao.setFavorite(track.mediaId, isFavorite = true, timestampMs = likedAtMs)
                }
            }
            // Unfavorite tracks that were previously synced from cloud and deleted remotely
            val removed = syncedLikedMediaIds.filter { it !in nextLikedMediaIds }
            removed.forEach { mediaId ->
                songDao.setFavorite(mediaId, isFavorite = false)
            }
        }

        knownRemoteLikedDocIds.clear()
        knownRemoteLikedDocIds.addAll(nextRemoteDocIds)
        syncedLikedMediaIds.clear()
        syncedLikedMediaIds.addAll(nextLikedMediaIds)
        _state.update { it.copy(syncedLikedCount = knownRemoteLikedDocIds.size) }
        markSyncedNow()
    }

    private suspend fun applyRemoteHistory(docs: List<DocumentSnapshot>) {
        if (docs.isEmpty()) return
        runApplyingRemote {
            val existingEvents = historyDao.getAllEventsSnapshot()
            val existingBuckets = existingEvents.mapTo(HashSet()) { evt ->
                "${evt.mediaId}|${evt.playedAtMs / 5_000L}"
            }
            val songsToUpsert = mutableListOf<SongEntity>()
            val eventsToInsert = mutableListOf<com.example.data.db.entities.ListeningEventEntity>()

            for (doc in docs) {
                val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: continue
                val (event, songEntity) = CloudSyncSchema.parseRemoteHistoryEvent(data) ?: continue
                val bucket = "${event.mediaId}|${event.playedAtMs / 5_000L}"
                if (bucket !in existingBuckets) {
                    existingBuckets.add(bucket)
                    eventsToInsert += event
                    if (songEntity != null) songsToUpsert += songEntity
                }
            }

            if (songsToUpsert.isNotEmpty()) {
                songDao.upsertPreservingUserState(songsToUpsert)
            }
            if (eventsToInsert.isNotEmpty()) {
                historyDao.insertEventsRaw(eventsToInsert)
            }
        }
        markSyncedNow()
    }

    private suspend fun applyRemoteSearchHistory(docs: List<DocumentSnapshot>) {
        val nextIds = hashSetOf<String>()
        val entries = mutableListOf<SearchHistoryEntity>()
        for (doc in docs) {
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: continue
            nextIds.add(doc.id)
            val query = (data["query"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val searchedAtMs = (data["searchedAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
            entries += SearchHistoryEntity(query = query, searchedAtMs = searchedAtMs)
        }
        knownRemoteSearchIds.clear()
        knownRemoteSearchIds.addAll(nextIds)

        if (entries.isNotEmpty()) {
            runApplyingRemote {
                searchDao.upsertSearchHistoryRaw(entries)
            }
        }
        markSyncedNow()
    }

    private suspend inline fun runApplyingRemote(block: () -> Unit) {
        applyingRemote.set(true)
        try {
            block()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Timber.e(t, "CloudSync: Error applying remote snapshot")
        } finally {
            applyingRemote.set(false)
        }
    }

    private fun markSyncedNow() {
        val current = _state.value
        if (current.uid != null) {
            _state.update {
                it.copy(
                    status = CloudSyncStatus.SYNCED,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    errorMessage = null,
                )
            }
        }
    }

    companion object {
        private const val DISCOVER_PREFS_NAME = "cubic_discover_prefs"
        private const val KEY_FOLLOWED_ARTIST_IDS = "followed_artist_ids"
        private const val LYRICS_PREFS_NAME = "lyrics_preferences"
        private const val KEY_ROMANIZE_EN = "romanize_lyrics_en"
    }
}
