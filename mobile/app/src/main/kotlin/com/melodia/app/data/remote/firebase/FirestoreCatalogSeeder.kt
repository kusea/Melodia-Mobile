package com.melodia.app.data.remote.firebase

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.melodia.app.data.remote.mock.MockDataProvider
import kotlinx.coroutines.tasks.await

object FirestoreCatalogSeeder {

    private const val TAG = "FirestoreCatalogSeeder"

    /**
     * Populates Firestore catalog collections once when `songs` is empty and the signed-in caller
     * has write access (e.g., an admin user). Non-admin callers safely ignore permission errors.
     */
    suspend fun seedIfEmpty(db: FirebaseFirestore) {
        try {
            val existing = db.collection("songs").limit(1).get().await()
            if (!existing.isEmpty) return

            val batch = db.batch()
            MockDataProvider.songs.forEach { song ->
                batch.set(db.collection("songs").document(song.id), FirestoreMappers.songToMap(song))
            }
            MockDataProvider.artists.forEach { artist ->
                batch.set(db.collection("artists").document(artist.id), FirestoreMappers.artistToMap(artist))
            }
            MockDataProvider.albums.forEach { album ->
                batch.set(db.collection("albums").document(album.id), FirestoreMappers.albumToMap(album))
            }
            MockDataProvider.playlists.forEach { playlist ->
                batch.set(
                    db.collection("curatedPlaylists").document(playlist.id),
                    FirestoreMappers.playlistToMap(
                        name = playlist.name,
                        description = playlist.description,
                        coverUrl = playlist.coverUrl,
                        creatorName = playlist.creatorName,
                        isPublic = playlist.isPublic,
                        songIds = playlist.songs.map { it.id }
                    )
                )
            }
            batch.commit().await()
            Log.i(TAG, "Seeded initial catalog to Firestore.")
        } catch (e: Exception) {
            Log.w(TAG, "Skipped catalog seeding: ${e.message}")
        }
    }
}
