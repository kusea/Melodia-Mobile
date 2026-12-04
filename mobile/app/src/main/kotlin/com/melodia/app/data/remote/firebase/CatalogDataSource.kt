package com.melodia.app.data.remote.firebase

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import java.util.Date
import java.util.UUID
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.CatalogSyncStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

data class RawHistoryRecord(
    val songId: String,
    val playedAtEpochMs: Long
)

interface CatalogDataSource {
    fun observeCatalogStatus(): Flow<CatalogSyncStatus> = flowOf(CatalogSyncStatus(isLoading = false))
    suspend fun refreshCatalog() {}
    suspend fun loadMoreSongs() {}
    suspend fun submitCopyrightReport(
        song: Song,
        reason: String,
        details: String,
        contactEmail: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Not implemented"))
    fun observeSongs(): Flow<List<Song>>
    fun observeArtists(): Flow<List<Artist>>
    fun observeAlbums(): Flow<List<Album>>
    fun observeCuratedPlaylists(): Flow<List<Playlist>>
    fun observeGenres(): Flow<List<Genre>> = flowOf(emptyList())
    fun observeFavoriteIds(uid: String): Flow<Set<String>>
    fun observeFollowedArtistIds(uid: String): Flow<Set<String>> = flowOf(emptySet())
    fun observeRecentSearches(uid: String): Flow<List<String>> = flowOf(emptyList())
    fun observeHistoryRecords(uid: String): Flow<List<RawHistoryRecord>> = flowOf(emptyList())
    fun observeHistorySongIds(uid: String): Flow<List<String>>
    suspend fun setFavorite(uid: String, songId: String, isFavorite: Boolean)
    suspend fun setFollowArtist(uid: String, artistId: String, isFollowed: Boolean) {}
    suspend fun saveRecentSearch(uid: String, term: String) {}
    suspend fun clearRecentSearches(uid: String) {}
    suspend fun appendHistory(uid: String, songId: String)
    suspend fun clearHistory(uid: String) {}
    suspend fun recordQualifiedPlay(uid: String, songId: String, artistId: String) {}

    // Artist Studio CRUD
    suspend fun createArtistSong(song: Song, ownerUid: String): String {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun updateArtistSong(
        songId: String,
        title: String,
        albumName: String,
        albumId: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String,
        lyrics: String?,
        releaseDateMs: Long?,
        genreIds: List<String>,
        genres: List<String>
    ) {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun deleteArtistSong(songId: String) {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun createArtistAlbum(album: Album): String {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun updateArtistAlbumAndCascadeSongs(
        albumId: String,
        title: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String,
        cascadableSongIds: List<String>
    ) {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun deleteArtistAlbum(albumId: String) {
        throw UnsupportedOperationException("Not implemented")
    }
    suspend fun updateArtistProfileAndCascade(
        artistId: String,
        name: String,
        bio: String,
        imageUrl: String,
        songArtistUpdates: Map<String, Pair<String, List<String>>>,
        albumIdsToCascade: List<String>,
        newArtistNameForCascade: String?
    ) {
        throw UnsupportedOperationException("Not implemented")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreCatalogDataSource(
    private val db: FirebaseFirestore = FirebaseProvider.firestore
) : CatalogDataSource {

    companion object {
        private const val SONGS_PAGE_SIZE = 100L
        private const val ARTISTS_PAGE_SIZE = 50L
        private const val ALBUMS_PAGE_SIZE = 40L
        private const val PLAYLISTS_LIMIT = 50L
        private const val GENRES_LIMIT = 50L
        private const val CACHE_TTL_MS = 5 * 60 * 1000L

        private val ALLOWED_REPORT_REASONS = setOf(
            "copyright_infringement",
            "unauthorized_upload",
            "inappropriate_content",
            "broken_or_wrong_audio",
            "other"
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadMutex = Mutex()

    private val syncStatusFlow = MutableStateFlow(CatalogSyncStatus(isLoading = true))
    private val songsState = MutableStateFlow<List<Song>>(emptyList())
    private val artistsState = MutableStateFlow<List<Artist>>(emptyList())
    private val albumsState = MutableStateFlow<List<Album>>(emptyList())
    private val curatedPlaylistsState = MutableStateFlow<List<Playlist>>(emptyList())
    private val genresState = MutableStateFlow<List<Genre>>(emptyList())

    @Volatile
    private var lastServerRefreshMs: Long = 0L
    @Volatile
    private var lastSongSnapshot: DocumentSnapshot? = null
    @Volatile
    private var hasMoreSongsFlag: Boolean = false
    @Volatile
    private var isLoadingMoreSongsFlag: Boolean = false
    @Volatile
    private var initialLoadTriggered: Boolean = false

    override fun observeCatalogStatus(): Flow<CatalogSyncStatus> = syncStatusFlow.asStateFlow()

    override suspend fun refreshCatalog() {
        loadCatalogInternal(forceServer = true)
    }

    override suspend fun loadMoreSongs() {
        loadMutex.withLock {
            if (!hasMoreSongsFlag || isLoadingMoreSongsFlag) return
            val cursor = lastSongSnapshot ?: return
            isLoadingMoreSongsFlag = true
            publishSyncStatus(isLoading = false, errorMessage = syncStatusFlow.value.errorMessage)
            try {
                val snap = db.collection("songs")
                    .orderBy(FieldPath.documentId())
                    .startAfter(cursor)
                    .limit(SONGS_PAGE_SIZE)
                    .get(Source.DEFAULT)
                    .await()
                val nextPage = snap.documents.mapNotNull { doc ->
                    doc.data?.let { FirestoreMappers.songFromMap(doc.id, it) }
                }
                if (nextPage.isNotEmpty()) {
                    songsState.value = (songsState.value + nextPage).distinctBy { it.id }
                }
                lastSongSnapshot = snap.documents.lastOrNull() ?: cursor
                hasMoreSongsFlag = snap.size().toLong() >= SONGS_PAGE_SIZE
            } catch (e: Exception) {
                publishSyncStatus(isLoading = false, errorMessage = e.localizedMessage)
                return
            } finally {
                isLoadingMoreSongsFlag = false
                publishSyncStatus(isLoading = false, errorMessage = syncStatusFlow.value.errorMessage)
            }
        }
    }

    private fun triggerInitialLoadIfNeeded() {
        if (!initialLoadTriggered) {
            initialLoadTriggered = true
            scope.launch {
                loadCatalogInternal(forceServer = false)
            }
        }
    }

    private suspend fun loadCatalogInternal(forceServer: Boolean) {
        loadMutex.withLock {
            val now = System.currentTimeMillis()
            val cacheFresh = !forceServer &&
                lastServerRefreshMs > 0L &&
                (now - lastServerRefreshMs) < CACHE_TTL_MS &&
                songsState.value.isNotEmpty()
            if (cacheFresh) {
                publishSyncStatus(isLoading = false, errorMessage = null)
                return
            }

            if (songsState.value.isEmpty()) {
                hydrateFromCacheLocked()
            }

            publishSyncStatus(isLoading = forceServer || songsState.value.isEmpty(), errorMessage = null)

            try {
                fetchFirstPagesFromSourceLocked(Source.SERVER)
                lastServerRefreshMs = System.currentTimeMillis()
                publishSyncStatus(isLoading = false, errorMessage = null)
            } catch (e: Exception) {
                val msg = if (songsState.value.isEmpty() || forceServer) {
                    e.localizedMessage ?: "Unable to load songs from Firestore"
                } else {
                    null
                }
                publishSyncStatus(isLoading = false, errorMessage = msg)
            }
        }
    }

    private suspend fun hydrateFromCacheLocked() {
        runCatching {
            fetchFirstPagesFromSourceLocked(Source.CACHE)
        }
    }

    private suspend fun fetchFirstPagesFromSourceLocked(source: Source) = coroutineScope {
        val songsDeferred = async {
            db.collection("songs")
                .orderBy(FieldPath.documentId())
                .limit(SONGS_PAGE_SIZE)
                .get(source)
                .await()
        }
        val artistsDeferred = async {
            db.collection("artists")
                .orderBy(FieldPath.documentId())
                .limit(ARTISTS_PAGE_SIZE)
                .get(source)
                .await()
        }
        val albumsDeferred = async {
            db.collection("albums")
                .orderBy(FieldPath.documentId())
                .limit(ALBUMS_PAGE_SIZE)
                .get(source)
                .await()
        }
        val playlistsDeferred = async {
            db.collection("curatedPlaylists")
                .orderBy(FieldPath.documentId())
                .limit(PLAYLISTS_LIMIT)
                .get(source)
                .await()
        }
        val genresDeferred = async {
            db.collection("genres")
                .orderBy(FieldPath.documentId())
                .limit(GENRES_LIMIT)
                .get(source)
                .await()
        }

        val songsSnap = songsDeferred.await()
        val artistsSnap = artistsDeferred.await()
        val albumsSnap = albumsDeferred.await()
        val playlistsSnap = playlistsDeferred.await()
        val genresSnap = genresDeferred.await()

        val songs = songsSnap.documents.mapNotNull { doc ->
            doc.data?.let { FirestoreMappers.songFromMap(doc.id, it) }
        }
        val artists = artistsSnap.documents.mapNotNull { doc ->
            doc.data?.let { FirestoreMappers.artistFromMap(doc.id, it) }
        }
        val albums = albumsSnap.documents.mapNotNull { doc ->
            doc.data?.let { FirestoreMappers.albumFromMap(doc.id, it) }
        }
        val playlists = playlistsSnap.documents.mapNotNull { doc ->
            val data = doc.data ?: return@mapNotNull null
            val rawIds = (data["songIds"] as? List<*>).orEmpty().filterIsInstance<String>()
            val placeholders = rawIds.associateWith { sid ->
                Song(sid, "", "", "", "", "", 0, "", "")
            }
            FirestoreMappers.playlistFromMap(doc.id, data, placeholders)
        }
        val genres = genresSnap.documents.mapNotNull { doc ->
            doc.data?.let { FirestoreMappers.genreFromMap(doc.id, it) }
        }

        if (source == Source.SERVER || songs.isNotEmpty()) {
            songsState.value = songs
            lastSongSnapshot = songsSnap.documents.lastOrNull()
            hasMoreSongsFlag = songsSnap.size().toLong() >= SONGS_PAGE_SIZE
        }
        if (source == Source.SERVER || artists.isNotEmpty()) {
            artistsState.value = artists
        }
        if (source == Source.SERVER || albums.isNotEmpty()) {
            albumsState.value = albums
        }
        if (source == Source.SERVER || playlists.isNotEmpty()) {
            curatedPlaylistsState.value = playlists
        }
        if (source == Source.SERVER || genres.isNotEmpty()) {
            genresState.value = genres
        }
    }

    private fun publishSyncStatus(isLoading: Boolean, errorMessage: String?) {
        syncStatusFlow.value = CatalogSyncStatus(
            isLoading = isLoading,
            errorMessage = errorMessage,
            hasMoreSongs = hasMoreSongsFlag,
            isLoadingMoreSongs = isLoadingMoreSongsFlag
        )
    }

    override fun observeSongs(): Flow<List<Song>> =
        songsState.onStart { triggerInitialLoadIfNeeded() }

    override fun observeArtists(): Flow<List<Artist>> =
        artistsState.onStart { triggerInitialLoadIfNeeded() }

    override fun observeAlbums(): Flow<List<Album>> =
        albumsState.onStart { triggerInitialLoadIfNeeded() }

    override fun observeCuratedPlaylists(): Flow<List<Playlist>> =
        curatedPlaylistsState.onStart { triggerInitialLoadIfNeeded() }

    override fun observeGenres(): Flow<List<Genre>> =
        genresState.onStart { triggerInitialLoadIfNeeded() }

    override suspend fun submitCopyrightReport(
        song: Song,
        reason: String,
        details: String,
        contactEmail: String
    ): Result<Unit> {
        val cleanReason = reason.trim()
        if (cleanReason !in ALLOWED_REPORT_REASONS) {
            return Result.failure(IllegalArgumentException("Invalid report reason"))
        }
        val cleanDetails = details.trim()
        if (cleanDetails.length !in 5..2000) {
            return Result.failure(IllegalArgumentException("Report details must be between 5 and 2000 characters"))
        }
        val cleanSongId = song.id.trim().take(100)
        if (cleanSongId.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid song reference"))
        }
        val uid = FirebaseProvider.auth.currentUser?.uid
            ?: runCatching { FirebaseProvider.auth.signInAnonymously().await().user?.uid }.getOrNull()
            ?: return Result.failure(IllegalStateException("Sign in or internet connection required to submit report"))

        val payload = mapOf(
            "songId" to cleanSongId,
            "songTitle" to song.title.trim().ifBlank { "Untitled" }.take(200),
            "artistName" to song.artist.trim().take(200),
            "reason" to cleanReason,
            "details" to cleanDetails,
            "reporterUid" to uid,
            "reporterEmail" to contactEmail.trim().take(254),
            "status" to "pending",
            "createdAt" to FieldValue.serverTimestamp()
        )
        return runCatching {
            db.collection("copyrightReports").add(payload).await()
        }.map { }
    }

    override fun observeFavoriteIds(uid: String): Flow<Set<String>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("favorites")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptySet())
                    return@addSnapshotListener
                }
                val ids = snapshot.documents.map { it.id }.toSet()
                trySend(ids)
            }
        awaitClose { listener.remove() }
    }

    override fun observeFollowedArtistIds(uid: String): Flow<Set<String>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("followedArtists")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptySet())
                    return@addSnapshotListener
                }
                val ids = snapshot.documents.map { it.id }.toSet()
                trySend(ids)
            }
        awaitClose { listener.remove() }
    }

    override fun observeRecentSearches(uid: String): Flow<List<String>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("recentSearches")
            .orderBy("searchedAt", Query.Direction.DESCENDING)
            .limit(8)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val terms = snapshot.documents
                    .mapNotNull { it.getString("term")?.trim() }
                    .filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase() }
                trySend(terms)
            }
        awaitClose { listener.remove() }
    }

    override fun observeHistoryRecords(uid: String): Flow<List<RawHistoryRecord>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("history")
            .orderBy("playedAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val records = snapshot.documents.mapNotNull { doc ->
                    val songId = doc.getString("songId")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val playedAtMs = doc.getTimestamp("playedAt")?.toDate()?.time
                        ?: System.currentTimeMillis()
                    RawHistoryRecord(songId = songId, playedAtEpochMs = playedAtMs)
                }
                trySend(records)
            }
        awaitClose { listener.remove() }
    }

    override fun observeHistorySongIds(uid: String): Flow<List<String>> =
        observeHistoryRecords(uid).map { list -> list.map { it.songId }.distinct() }

    override suspend fun setFavorite(uid: String, songId: String, isFavorite: Boolean) {
        val docRef = db.collection("users").document(uid)
            .collection("favorites").document(songId)
        if (isFavorite) {
            docRef.set(
                mapOf(
                    "songId" to songId,
                    "likedAt" to FieldValue.serverTimestamp()
                )
            )
        } else {
            docRef.delete()
        }
    }

    override suspend fun setFollowArtist(uid: String, artistId: String, isFollowed: Boolean) {
        val docRef = db.collection("users").document(uid)
            .collection("followedArtists").document(artistId)
        if (isFollowed) {
            docRef.set(
                mapOf(
                    "artistId" to artistId,
                    "followedAt" to FieldValue.serverTimestamp()
                )
            )
        } else {
            docRef.delete()
        }
    }

    override suspend fun saveRecentSearch(uid: String, term: String) {
        val clean = term.trim().take(100)
        if (clean.isEmpty()) return
        val docId = "q_${clean.lowercase().hashCode().toUInt().toString(16)}"
        db.collection("users").document(uid)
            .collection("recentSearches").document(docId)
            .set(
                mapOf(
                    "term" to clean,
                    "searchedAt" to com.google.firebase.Timestamp.now()
                )
            )
            .await()
    }

    override suspend fun clearRecentSearches(uid: String) {
        val ref = db.collection("users").document(uid).collection("recentSearches")
        val snap = ref.get().await()
        if (snap.isEmpty) return
        val batch = db.batch()
        snap.documents.forEach { batch.delete(it.reference) }
        batch.commit().await()
    }

    override suspend fun appendHistory(uid: String, songId: String) {
        db.collection("users").document(uid)
            .collection("history")
            .add(
                mapOf(
                    "songId" to songId,
                    "playedAt" to FieldValue.serverTimestamp()
                )
            )
    }

    override suspend fun clearHistory(uid: String) {
        val ref = db.collection("users").document(uid).collection("history")
        val snap = ref.get().await()
        if (snap.isEmpty) return
        snap.documents.chunked(500).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
    }

    override suspend fun recordQualifiedPlay(uid: String, songId: String, artistId: String) {
        val currentMonth = MonthlyListenersFormatter.currentUtcYearMonth()
        val songRef = db.collection("songs").document(songId)

        db.runTransaction { tx ->
            val songSnap = tx.get(songRef)
            if (!songSnap.exists()) return@runTransaction null

            val effectiveArtistId = artistId.ifBlank { songSnap.getString("artistId").orEmpty() }
            val artistRef = if (effectiveArtistId.isNotBlank()) {
                db.collection("artists").document(effectiveArtistId)
            } else {
                null
            }
            val listenerRef = artistRef
                ?.collection("listenerMonths")
                ?.document(currentMonth)
                ?.collection("listeners")
                ?.document(uid)

            val artistSnap = artistRef?.let { tx.get(it) }
            val listenerSnap = listenerRef?.let { tx.get(it) }

            val currentPlayCount = (songSnap.getLong("playCount") ?: 0L).coerceAtLeast(0L)
            tx.update(
                songRef,
                mapOf(
                    "playCount" to (currentPlayCount + 1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            if (artistRef != null && artistSnap != null && artistSnap.exists() &&
                listenerRef != null && listenerSnap != null && !listenerSnap.exists()
            ) {
                val nextState = MonthlyListenersFormatter.computeNextState(
                    storedLabel = artistSnap.getString("monthlyListeners"),
                    storedCount = artistSnap.getLong("monthlyListenersCount"),
                    storedMonth = artistSnap.getString("monthlyListenersMonth"),
                    currentMonth = currentMonth
                )
                tx.set(
                    listenerRef,
                    mapOf(
                        "uid" to uid,
                        "songId" to songId,
                        "month" to currentMonth,
                        "listenedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(
                    artistRef,
                    mapOf(
                        "monthlyListeners" to nextState.formattedLabel,
                        "monthlyListenersCount" to nextState.count,
                        "monthlyListenersMonth" to nextState.month,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            null
        }.await()
    }

    private suspend fun commitChunkedBatch(operations: List<(WriteBatch) -> Unit>) {
        if (operations.isEmpty()) return
        operations.chunked(450).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { op -> op(batch) }
            batch.commit().await()
        }
    }

    override suspend fun createArtistSong(song: Song, ownerUid: String): String {
        val songId = song.id.ifBlank { "s_${UUID.randomUUID().toString().take(8)}" }
        val savedSong = song.copy(id = songId, ownerUid = ownerUid)
        val payload = FirestoreMappers.songToMap(savedSong).toMutableMap()
        payload["ownerUid"] = ownerUid
        payload["createdAt"] = FieldValue.serverTimestamp()
        payload["updatedAt"] = FieldValue.serverTimestamp()
        db.collection("songs").document(songId).set(payload).await()
        songsState.value = (listOf(savedSong) + songsState.value).distinctBy { it.id }
        lastServerRefreshMs = 0L
        return songId
    }

    override suspend fun updateArtistSong(
        songId: String,
        title: String,
        albumName: String,
        albumId: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String,
        lyrics: String?,
        releaseDateMs: Long?,
        genreIds: List<String>,
        genres: List<String>
    ) {
        val cleanTitle = title.trim()
        val cleanAlbum = albumName.trim().ifBlank { "Single" }
        val cleanAlbumId = albumId.trim()
        val cleanAudio = audioUrl.trim()
        val cleanCover = coverUrl.trim()
        val cleanLyrics = lyrics?.trim()?.ifBlank { null }
        val updates = mapOf<String, Any?>(
            "title" to cleanTitle,
            "album" to cleanAlbum,
            "albumId" to cleanAlbumId,
            "durationSec" to durationSec,
            "audioUrl" to cleanAudio,
            "coverUrl" to cleanCover,
            "lyrics" to cleanLyrics,
            "releaseDate" to releaseDateMs?.let { Timestamp(Date(it)) },
            "genreIds" to genreIds,
            "genres" to genres,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("songs").document(songId).update(updates).await()
        songsState.value = songsState.value.map { existing ->
            if (existing.id == songId) {
                existing.copy(
                    title = cleanTitle,
                    album = cleanAlbum,
                    albumId = cleanAlbumId,
                    durationSec = durationSec,
                    audioUrl = cleanAudio,
                    coverUrl = cleanCover,
                    lyrics = cleanLyrics,
                    releaseDateMs = releaseDateMs,
                    genreIds = genreIds,
                    genres = genres
                )
            } else {
                existing
            }
        }
        lastServerRefreshMs = 0L
    }

    override suspend fun deleteArtistSong(songId: String) {
        db.collection("songs").document(songId).delete().await()
        songsState.value = songsState.value.filterNot { it.id == songId }
        lastServerRefreshMs = 0L
    }

    override suspend fun createArtistAlbum(album: Album): String {
        val albumId = album.id.ifBlank { "alb_${UUID.randomUUID().toString().take(8)}" }
        val savedAlbum = album.copy(id = albumId)
        val payload = FirestoreMappers.albumToMap(savedAlbum).toMutableMap()
        payload["createdAt"] = FieldValue.serverTimestamp()
        payload["updatedAt"] = FieldValue.serverTimestamp()
        db.collection("albums").document(albumId).set(payload).await()
        albumsState.value = (listOf(savedAlbum) + albumsState.value).distinctBy { it.id }
        lastServerRefreshMs = 0L
        return albumId
    }

    override suspend fun updateArtistAlbumAndCascadeSongs(
        albumId: String,
        title: String,
        coverUrl: String,
        releaseYear: Int,
        recordLabel: String,
        cascadableSongIds: List<String>
    ) {
        val cleanTitle = title.trim()
        val cleanCover = coverUrl.trim()
        val cleanLabel = recordLabel.trim()
        val albumUpdates = mapOf<String, Any?>(
            "title" to cleanTitle,
            "coverUrl" to cleanCover,
            "releaseYear" to releaseYear,
            "recordLabel" to cleanLabel,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val ops = mutableListOf<(WriteBatch) -> Unit>()
        ops.add { batch ->
            batch.update(db.collection("albums").document(albumId), albumUpdates)
        }
        cascadableSongIds.forEach { songId ->
            ops.add { batch ->
                batch.update(
                    db.collection("songs").document(songId),
                    mapOf(
                        "album" to cleanTitle,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
        }
        commitChunkedBatch(ops)
        albumsState.value = albumsState.value.map { existing ->
            if (existing.id == albumId) {
                existing.copy(
                    title = cleanTitle,
                    coverUrl = cleanCover,
                    releaseYear = releaseYear,
                    recordLabel = cleanLabel
                )
            } else {
                existing
            }
        }
        if (cascadableSongIds.isNotEmpty()) {
            val cascadeSet = cascadableSongIds.toSet()
            songsState.value = songsState.value.map { s ->
                if (s.id in cascadeSet) s.copy(album = cleanTitle) else s
            }
        }
        lastServerRefreshMs = 0L
    }

    override suspend fun deleteArtistAlbum(albumId: String) {
        db.collection("albums").document(albumId).delete().await()
        albumsState.value = albumsState.value.filterNot { it.id == albumId }
        lastServerRefreshMs = 0L
    }

    override suspend fun updateArtistProfileAndCascade(
        artistId: String,
        name: String,
        bio: String,
        imageUrl: String,
        songArtistUpdates: Map<String, Pair<String, List<String>>>,
        albumIdsToCascade: List<String>,
        newArtistNameForCascade: String?
    ) {
        val cleanName = name.trim()
        val cleanBio = bio.trim()
        val cleanImage = imageUrl.trim()
        val profileUpdates = mapOf<String, Any?>(
            "name" to cleanName,
            "bio" to cleanBio,
            "imageUrl" to cleanImage,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        val ops = mutableListOf<(WriteBatch) -> Unit>()
        ops.add { batch ->
            batch.update(db.collection("artists").document(artistId), profileUpdates)
        }
        if (newArtistNameForCascade != null) {
            songArtistUpdates.forEach { (songId, artistPair) ->
                ops.add { batch ->
                    batch.update(
                        db.collection("songs").document(songId),
                        mapOf(
                            "artist" to artistPair.first,
                            "artists" to artistPair.second,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            albumIdsToCascade.forEach { albumId ->
                ops.add { batch ->
                    batch.update(
                        db.collection("albums").document(albumId),
                        mapOf(
                            "artist" to newArtistNameForCascade,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
        }
        commitChunkedBatch(ops)
        artistsState.value = artistsState.value.map { existing ->
            if (existing.id == artistId) {
                existing.copy(name = cleanName, bio = cleanBio, imageUrl = cleanImage)
            } else {
                existing
            }
        }
        if (newArtistNameForCascade != null) {
            songsState.value = songsState.value.map { s ->
                songArtistUpdates[s.id]?.let { pair ->
                    s.copy(artist = pair.first, artists = pair.second)
                } ?: s
            }
            val albumSet = albumIdsToCascade.toSet()
            albumsState.value = albumsState.value.map { a ->
                if (a.id in albumSet) a.copy(artist = newArtistNameForCascade) else a
            }
        }
        lastServerRefreshMs = 0L
    }
}
