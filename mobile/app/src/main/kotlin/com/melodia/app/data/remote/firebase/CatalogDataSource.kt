package com.melodia.app.data.remote.firebase

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.WriteBatch
import java.util.Date
import java.util.UUID
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.CatalogSyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

data class RawHistoryRecord(
    val songId: String,
    val playedAtEpochMs: Long
)

interface CatalogDataSource {
    fun observeCatalogStatus(): Flow<CatalogSyncStatus> = flowOf(CatalogSyncStatus(isLoading = false))
    suspend fun refreshCatalog() {}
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

    private val syncStatusFlow = MutableStateFlow(CatalogSyncStatus(isLoading = true))
    private val refreshTrigger = MutableStateFlow(0)

    override fun observeCatalogStatus(): Flow<CatalogSyncStatus> = syncStatusFlow.asStateFlow()

    override suspend fun refreshCatalog() {
        syncStatusFlow.value = CatalogSyncStatus(isLoading = true, errorMessage = null)
        refreshTrigger.value += 1
    }

    override fun observeSongs(): Flow<List<Song>> = refreshTrigger.flatMapLatest {
        callbackFlow {
            syncStatusFlow.value = syncStatusFlow.value.copy(isLoading = true)
            val listener = db.collection("songs").addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    syncStatusFlow.value = CatalogSyncStatus(
                        isLoading = false,
                        errorMessage = error?.localizedMessage ?: "Unable to load songs from Firestore"
                    )
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { FirestoreMappers.songFromMap(doc.id, it) }
                }
                syncStatusFlow.value = CatalogSyncStatus(isLoading = false, errorMessage = null)
                trySend(list)
            }
            awaitClose { listener.remove() }
        }
    }

    override fun observeArtists(): Flow<List<Artist>> = refreshTrigger.flatMapLatest {
        callbackFlow {
            val listener = db.collection("artists").addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { FirestoreMappers.artistFromMap(doc.id, it) }
                }
                trySend(list)
            }
            awaitClose { listener.remove() }
        }
    }

    override fun observeAlbums(): Flow<List<Album>> = refreshTrigger.flatMapLatest {
        callbackFlow {
            val listener = db.collection("albums").addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { FirestoreMappers.albumFromMap(doc.id, it) }
                }
                trySend(list)
            }
            awaitClose { listener.remove() }
        }
    }

    override fun observeCuratedPlaylists(): Flow<List<Playlist>> = refreshTrigger.flatMapLatest {
        callbackFlow {
            val listener = db.collection("curatedPlaylists").addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || snapshot.isEmpty) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val rawIds = (data["songIds"] as? List<*>).orEmpty().filterIsInstance<String>()
                    val placeholders = rawIds.associateWith { sid ->
                        Song(sid, "", "", "", "", "", 0, "", "")
                    }
                    FirestoreMappers.playlistFromMap(doc.id, data, placeholders)
                }
                trySend(list)
            }
            awaitClose { listener.remove() }
        }
    }

    override fun observeGenres(): Flow<List<Genre>> = refreshTrigger.flatMapLatest {
        callbackFlow {
            val listener = db.collection("genres").addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { FirestoreMappers.genreFromMap(doc.id, it) }
                }
                trySend(list)
            }
            awaitClose { listener.remove() }
        }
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
        val payload = FirestoreMappers.songToMap(song.copy(ownerUid = ownerUid)).toMutableMap()
        payload["ownerUid"] = ownerUid
        payload["createdAt"] = FieldValue.serverTimestamp()
        payload["updatedAt"] = FieldValue.serverTimestamp()
        db.collection("songs").document(songId).set(payload).await()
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
        val updates = mapOf<String, Any?>(
            "title" to title.trim(),
            "album" to albumName.trim().ifBlank { "Single" },
            "albumId" to albumId.trim(),
            "durationSec" to durationSec,
            "audioUrl" to audioUrl.trim(),
            "coverUrl" to coverUrl.trim(),
            "lyrics" to lyrics?.trim()?.ifBlank { null },
            "releaseDate" to releaseDateMs?.let { Timestamp(Date(it)) },
            "genreIds" to genreIds,
            "genres" to genres,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("songs").document(songId).update(updates).await()
    }

    override suspend fun deleteArtistSong(songId: String) {
        db.collection("songs").document(songId).delete().await()
    }

    override suspend fun createArtistAlbum(album: Album): String {
        val albumId = album.id.ifBlank { "alb_${UUID.randomUUID().toString().take(8)}" }
        val payload = FirestoreMappers.albumToMap(album).toMutableMap()
        payload["createdAt"] = FieldValue.serverTimestamp()
        payload["updatedAt"] = FieldValue.serverTimestamp()
        db.collection("albums").document(albumId).set(payload).await()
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
        val albumUpdates = mapOf<String, Any?>(
            "title" to cleanTitle,
            "coverUrl" to coverUrl.trim(),
            "releaseYear" to releaseYear,
            "recordLabel" to recordLabel.trim(),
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
    }

    override suspend fun deleteArtistAlbum(albumId: String) {
        db.collection("albums").document(albumId).delete().await()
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
        val profileUpdates = mapOf<String, Any?>(
            "name" to cleanName,
            "bio" to bio.trim(),
            "imageUrl" to imageUrl.trim(),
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
    }
}
