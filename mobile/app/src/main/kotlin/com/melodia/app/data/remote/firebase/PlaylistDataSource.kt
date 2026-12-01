package com.melodia.app.data.remote.firebase

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class StoredPlaylist(
    val id: String,
    val name: String,
    val description: String,
    val coverUrl: String,
    val creatorName: String,
    val isPublic: Boolean,
    val songIds: List<String>
)

interface PlaylistDataSource {
    fun observeUserPlaylists(uid: String): Flow<List<StoredPlaylist>>
    suspend fun createPlaylist(uid: String, playlist: StoredPlaylist): StoredPlaylist
    suspend fun renamePlaylist(uid: String, playlistId: String, newName: String)
    suspend fun updatePlaylist(
        uid: String,
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean
    )
    suspend fun deletePlaylist(uid: String, playlistId: String)
    suspend fun updatePlaylistSongs(uid: String, playlistId: String, songIds: List<String>)
}

class FirestorePlaylistDataSource(
    private val db: FirebaseFirestore = FirebaseProvider.firestore
) : PlaylistDataSource {

    override fun observeUserPlaylists(uid: String): Flow<List<StoredPlaylist>> = callbackFlow {
        val listener = db.collection("users").document(uid)
            .collection("playlists")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) {
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val rawSongIds = (data["songIds"] as? List<*>)
                        ?.filterIsInstance<String>()
                        ?: emptyList()
                    StoredPlaylist(
                        id = doc.id,
                        name = data["name"] as? String ?: "Untitled Playlist",
                        description = data["description"] as? String ?: "",
                        coverUrl = data["coverUrl"] as? String ?: "",
                        creatorName = data["creatorName"] as? String ?: "You",
                        isPublic = data["isPublic"] as? Boolean ?: true,
                        songIds = rawSongIds
                    )
                }
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    override suspend fun createPlaylist(uid: String, playlist: StoredPlaylist): StoredPlaylist {
        val docRef = db.collection("users").document(uid)
            .collection("playlists").document(playlist.id)
        docRef.set(
            mapOf(
                "name" to playlist.name,
                "description" to playlist.description,
                "coverUrl" to playlist.coverUrl,
                "creatorName" to playlist.creatorName,
                "isPublic" to playlist.isPublic,
                "songIds" to playlist.songIds,
                "isCollaborative" to false,
                "isAutoSync" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        return playlist
    }

    override suspend fun renamePlaylist(uid: String, playlistId: String, newName: String) {
        db.collection("users").document(uid)
            .collection("playlists").document(playlistId)
            .update(
                mapOf(
                    "name" to newName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
    }

    override suspend fun updatePlaylist(
        uid: String,
        playlistId: String,
        name: String,
        description: String,
        isPublic: Boolean
    ) {
        db.collection("users").document(uid)
            .collection("playlists").document(playlistId)
            .update(
                mapOf(
                    "name" to name,
                    "description" to description,
                    "isPublic" to isPublic,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
    }

    override suspend fun deletePlaylist(uid: String, playlistId: String) {
        db.collection("users").document(uid)
            .collection("playlists").document(playlistId)
            .delete()
    }

    override suspend fun updatePlaylistSongs(uid: String, playlistId: String, songIds: List<String>) {
        db.collection("users").document(uid)
            .collection("playlists").document(playlistId)
            .update(
                mapOf(
                    "songIds" to songIds,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
    }
}
