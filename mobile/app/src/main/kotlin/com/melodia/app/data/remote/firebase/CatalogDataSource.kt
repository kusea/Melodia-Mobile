package com.melodia.app.data.remote.firebase

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.melodia.app.data.remote.mock.MockDataProvider
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

interface CatalogDataSource {
    fun observeSongs(): Flow<List<Song>>
    fun observeArtists(): Flow<List<Artist>>
    fun observeAlbums(): Flow<List<Album>>
    fun observeCuratedPlaylists(): Flow<List<Playlist>>
    fun observeGenres(): Flow<List<Genre>> = flowOf(emptyList())
    fun observeFavoriteIds(uid: String): Flow<Set<String>>
    fun observeHistorySongIds(uid: String): Flow<List<String>>
    suspend fun setFavorite(uid: String, songId: String, isFavorite: Boolean)
    suspend fun appendHistory(uid: String, songId: String)
    suspend fun recordQualifiedPlay(uid: String, songId: String, artistId: String) {}
}

class FirestoreCatalogDataSource(
    private val db: FirebaseFirestore = FirebaseProvider.firestore
) : CatalogDataSource {

    override fun observeSongs(): Flow<List<Song>> = callbackFlow {
        val listener = db.collection("songs").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                trySend(MockDataProvider.songs)
                return@addSnapshotListener
            }
            val list = snapshot.documents.mapNotNull { doc ->
                doc.data?.let { FirestoreMappers.songFromMap(doc.id, it) }
            }
            trySend(if (list.isNotEmpty()) list else MockDataProvider.songs)
        }
        awaitClose { listener.remove() }
    }

    override fun observeArtists(): Flow<List<Artist>> = callbackFlow {
        val listener = db.collection("artists").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                trySend(MockDataProvider.artists)
                return@addSnapshotListener
            }
            val list = snapshot.documents.mapNotNull { doc ->
                doc.data?.let { FirestoreMappers.artistFromMap(doc.id, it) }
            }
            trySend(if (list.isNotEmpty()) list else MockDataProvider.artists)
        }
        awaitClose { listener.remove() }
    }

    override fun observeAlbums(): Flow<List<Album>> = callbackFlow {
        val listener = db.collection("albums").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                trySend(MockDataProvider.albums)
                return@addSnapshotListener
            }
            val list = snapshot.documents.mapNotNull { doc ->
                doc.data?.let { FirestoreMappers.albumFromMap(doc.id, it) }
            }
            trySend(if (list.isNotEmpty()) list else MockDataProvider.albums)
        }
        awaitClose { listener.remove() }
    }

    override fun observeCuratedPlaylists(): Flow<List<Playlist>> = callbackFlow {
        val listener = db.collection("curatedPlaylists").addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                trySend(MockDataProvider.playlists)
                return@addSnapshotListener
            }
            if (snapshot.isEmpty) {
                trySend(MockDataProvider.playlists)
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

    override fun observeGenres(): Flow<List<Genre>> = callbackFlow {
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

    override fun observeHistorySongIds(uid: String): Flow<List<String>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("history")
            .orderBy("playedAt", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val songIds = snapshot.documents
                    .mapNotNull { it.getString("songId") }
                    .distinct()
                trySend(songIds)
            }
        awaitClose { listener.remove() }
    }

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
}
