package com.melodia.app.presentation.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.melodia.app.data.remote.firebase.FirebaseProvider
import com.melodia.app.data.remote.firebase.FirestoreCatalogSeeder
import com.melodia.app.data.remote.firebase.FirestoreMappers
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.User
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.UUID

object AdminCatalogValidator {
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun parseReleaseDateMillis(raw: String, zoneId: ZoneId = ZoneId.systemDefault()): Result<Long?> {
        val clean = raw.trim()
        if (clean.isEmpty()) return Result.success(null)

        return runCatching {
            when {
                clean.contains("T") -> LocalDateTime.parse(clean).atZone(zoneId).toInstant().toEpochMilli()
                clean.contains(" ") -> LocalDateTime.parse(clean, dateTimeFormatter).atZone(zoneId).toInstant().toEpochMilli()
                else -> LocalDate.parse(clean).atStartOfDay(zoneId).toInstant().toEpochMilli()
            }
        }.recoverCatching {
            throw IllegalArgumentException("Release date must use YYYY-MM-DD or YYYY-MM-DD HH:mm")
        }
    }

    fun validateSongInput(
        title: String,
        artist: String,
        durationSec: Int,
        audioUrl: String,
        coverUrl: String
    ): String? {
        if (title.isBlank()) return "Title is required"
        if (artist.isBlank()) return "Artist is required"
        if (durationSec <= 0) return "Duration must be greater than 0 seconds"
        val cleanAudio = audioUrl.trim()
        if (!cleanAudio.startsWith("https://") && !cleanAudio.startsWith("http://")) {
            return "Audio URL must start with http:// or https://"
        }
        val cleanCover = coverUrl.trim()
        if (cleanCover.isNotEmpty() && !cleanCover.startsWith("https://") && !cleanCover.startsWith("http://")) {
            return "Cover URL must start with http:// or https://"
        }
        return null
    }
}

private enum class PickerDialogMode {
    ARTIST, ALBUM, GENRES
}

@Composable
fun AdminScreen(
    onBack: () -> Unit,
    currentUser: User? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val isAdminRole = currentUser == null || currentUser.role == "admin"
    val isArtistRole = currentUser?.role == "artist"
    val lockedArtistId = currentUser?.artistId.orEmpty()

    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var artistId by remember { mutableStateOf(lockedArtistId) }
    var album by remember { mutableStateOf("Single") }
    var albumId by remember { mutableStateOf("alb_single") }
    var durationText by remember { mutableStateOf("210") }
    var releaseDateText by remember { mutableStateOf("") }
    var audioUrl by remember { mutableStateOf("") }
    var coverUrl by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }

    var availableArtists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    var availableAlbums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var availableGenres by remember { mutableStateOf<List<Genre>>(emptyList()) }
    var managedSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var selectedGenreIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var activePicker by remember { mutableStateOf<PickerDialogMode?>(null) }
    var pickerSearchQuery by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    suspend fun loadCatalogData() {
        runCatching {
            val db = FirebaseProvider.firestore
            val artistsSnap = db.collection("artists").get().await()
            val albumsSnap = db.collection("albums").get().await()
            val genresSnap = db.collection("genres").get().await()
            val songsSnap = db.collection("songs").get().await()

            val loadedArtists = artistsSnap.documents.mapNotNull { d -> d.data?.let { FirestoreMappers.artistFromMap(d.id, it) } }
            val loadedAlbums = albumsSnap.documents.mapNotNull { d -> d.data?.let { FirestoreMappers.albumFromMap(d.id, it) } }
            val loadedGenres = genresSnap.documents.mapNotNull { d -> d.data?.let { FirestoreMappers.genreFromMap(d.id, it) } }
            val loadedSongs = songsSnap.documents.mapNotNull { d -> d.data?.let { FirestoreMappers.songFromMap(d.id, it) } }

            availableArtists = loadedArtists
            availableAlbums = if (isArtistRole && lockedArtistId.isNotBlank()) {
                loadedAlbums.filter { it.artistId == lockedArtistId }
            } else {
                loadedAlbums
            }
            availableGenres = loadedGenres
            managedSongs = if (isArtistRole && lockedArtistId.isNotBlank()) {
                loadedSongs.filter { it.artistId == lockedArtistId }
            } else {
                loadedSongs
            }

            if (isArtistRole && lockedArtistId.isNotBlank()) {
                val linked = loadedArtists.find { it.id == lockedArtistId }
                artistId = lockedArtistId
                artist = linked?.name ?: currentUser?.requestedArtistName ?: currentUser?.displayName.orEmpty()
            }
        }
    }

    LaunchedEffect(currentUser?.id, currentUser?.artistId) {
        loadCatalogData()
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = if (isArtistRole) "Artist Studio" else "Admin Catalog Manager",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (isAdminRole) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            isSaving = true
                            FirestoreCatalogSeeder.seedIfEmpty(FirebaseProvider.firestore)
                            loadCatalogData()
                            isSaving = false
                            statusMessage = "Starter catalog checked/seeded to Firestore."
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Seed Starter Catalog to Firestore")
                }
            } else if (lockedArtistId.isBlank()) {
                Text(
                    text = "Your Artist account does not have a linked artistId yet. Ask an Admin to link your artist profile.",
                    color = CyanAccent,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Song Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Searchable Artist Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = artist,
                    onValueChange = {
                        if (isAdminRole) {
                            artist = it
                            val matched = availableArtists.find { a -> a.name.equals(it.trim(), ignoreCase = true) }
                            artistId = matched?.id ?: if (it.isBlank()) "" else "art_${it.trim().lowercase().replace(" ", "_")}"
                        }
                    },
                    readOnly = isArtistRole,
                    label = { Text(if (isArtistRole) "Linked Artist (Locked)" else "Artist Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                if (isAdminRole) {
                    OutlinedButton(
                        onClick = {
                            pickerSearchQuery = ""
                            activePicker = PickerDialogMode.ARTIST
                        }
                    ) {
                        Text("Pick Artist")
                    }
                }
            }

            // Searchable Album Picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = album,
                    onValueChange = {
                        album = it
                        val matched = availableAlbums.find { al -> al.title.equals(it.trim(), ignoreCase = true) }
                        albumId = matched?.id ?: "alb_${it.trim().ifBlank { "single" }.lowercase().replace(" ", "_")}"
                    },
                    label = { Text("Album Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        pickerSearchQuery = ""
                        activePicker = PickerDialogMode.ALBUM
                    }
                ) {
                    Text("Pick Album")
                }
            }

            OutlinedTextField(
                value = durationText,
                onValueChange = { durationText = it.filter { ch -> ch.isDigit() } },
                label = { Text("Duration (seconds)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = releaseDateText,
                onValueChange = { releaseDateText = it },
                label = { Text("Release Date (YYYY-MM-DD or YYYY-MM-DD HH:mm, optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = audioUrl,
                onValueChange = { audioUrl = it },
                label = { Text("Cloudinary Audio URL (https://res.cloudinary.com/...)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = coverUrl,
                onValueChange = { coverUrl = it },
                label = { Text("Cloudinary Cover Image URL (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = lyrics,
                onValueChange = { lyrics = it },
                label = { Text("Synced LRC Lyrics (optional)") },
                modifier = Modifier.fillMaxWidth()
            )

            // Searchable Genres Picker Button
            val selectedGenreNames = availableGenres
                .filter { selectedGenreIds.contains(it.id) }
                .joinToString(", ") { it.name }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Genres (optional)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = selectedGenreNames.ifBlank { "No genres selected" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        pickerSearchQuery = ""
                        activePicker = PickerDialogMode.GENRES
                    }
                ) {
                    Text("Choose Genres")
                }
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    color = CyanAccent,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Button(
                onClick = {
                    val durationSec = durationText.toIntOrNull() ?: 0
                    val releaseDateResult = AdminCatalogValidator.parseReleaseDateMillis(releaseDateText)
                    if (releaseDateResult.isFailure) {
                        statusMessage = releaseDateResult.exceptionOrNull()?.message
                        return@Button
                    }
                    val releaseDateMs = releaseDateResult.getOrNull()
                    val validationError = AdminCatalogValidator.validateSongInput(
                        title = title,
                        artist = artist,
                        durationSec = durationSec,
                        audioUrl = audioUrl,
                        coverUrl = coverUrl
                    )
                    if (validationError != null) {
                        statusMessage = validationError
                        return@Button
                    }
                    if (isArtistRole && lockedArtistId.isBlank()) {
                        statusMessage = "Missing linked artistId on your account."
                        return@Button
                    }

                    scope.launch {
                        isSaving = true
                        statusMessage = null
                        val selectedGenres = availableGenres.filter { selectedGenreIds.contains(it.id) }
                        val resolvedArtistId = if (isArtistRole) lockedArtistId else artistId.ifBlank {
                            "art_${artist.trim().lowercase().replace(" ", "_")}"
                        }
                        val resolvedAlbumName = album.trim().ifBlank { "Single" }
                        val resolvedAlbumId = albumId.ifBlank {
                            "alb_${resolvedAlbumName.lowercase().replace(" ", "_")}"
                        }
                        val songId = "s_${UUID.randomUUID().toString().take(8)}"

                        runCatching {
                            val db = FirebaseProvider.firestore
                            val batch = db.batch()
                            val songPayload = mutableMapOf<String, Any?>(
                                "title" to title.trim(),
                                "artist" to artist.trim(),
                                "artistId" to resolvedArtistId,
                                "album" to resolvedAlbumName,
                                "albumId" to resolvedAlbumId,
                                "durationSec" to durationSec,
                                "audioUrl" to audioUrl.trim(),
                                "coverUrl" to coverUrl.trim(),
                                "isLossless" to false,
                                "bitrateKbps" to 320,
                                "lyrics" to lyrics.trim().ifBlank { null },
                                "playCount" to 0L,
                                "genreIds" to selectedGenres.map { it.id },
                                "genres" to selectedGenres.map { it.name },
                                "releaseDate" to releaseDateMs?.let { Timestamp(Date(it)) },
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            currentUser?.id?.let { uid -> songPayload["ownerUid"] = uid }

                            batch.set(db.collection("songs").document(songId), songPayload)
                            if (isAdminRole) {
                                selectedGenres.forEach { genre ->
                                    batch.update(
                                        db.collection("genres").document(genre.id),
                                        mapOf(
                                            "songIds" to FieldValue.arrayUnion(songId),
                                            "updatedAt" to FieldValue.serverTimestamp()
                                        )
                                    )
                                }
                            }
                            batch.commit().await()
                        }.onSuccess {
                            statusMessage = "Published \"$title\" ($songId) to Firestore."
                            title = ""
                            releaseDateText = ""
                            audioUrl = ""
                            coverUrl = ""
                            lyrics = ""
                            selectedGenreIds = emptySet()
                            loadCatalogData()
                        }.onFailure { err ->
                            statusMessage = "Failed: ${err.message}"
                        }
                        isSaving = false
                    }
                },
                enabled = !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = NeonViolet),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("Publish Track to Firestore", fontWeight = FontWeight.Bold)
            }

            if (managedSongs.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (isArtistRole) "My Published Songs (${managedSongs.size})" else "Catalog Songs (${managedSongs.size})",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                managedSongs.take(30).forEach { song ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = song.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${song.artist} • ${song.album}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            FirebaseProvider.firestore.collection("songs").document(song.id).delete().await()
                                        }.onSuccess {
                                            statusMessage = "Deleted \"${song.title}\""
                                            loadCatalogData()
                                        }.onFailure { err ->
                                            statusMessage = "Delete failed: ${err.message}"
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete song",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    activePicker?.let { mode ->
        val q = pickerSearchQuery.trim().lowercase()
        AlertDialog(
            onDismissRequest = { activePicker = null },
            title = {
                Text(
                    when (mode) {
                        PickerDialogMode.ARTIST -> "Choose Artist"
                        PickerDialogMode.ALBUM -> "Choose Album"
                        PickerDialogMode.GENRES -> "Choose Genres"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pickerSearchQuery,
                        onValueChange = { pickerSearchQuery = it },
                        label = { Text("Search by name...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                        when (mode) {
                            PickerDialogMode.ARTIST -> {
                                val filtered = availableArtists.filter {
                                    q.isEmpty() || it.name.lowercase().contains(q) || it.id.lowercase().contains(q)
                                }
                                items(filtered) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                artist = item.name
                                                artistId = item.id
                                                activePicker = null
                                            }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(item.name, fontWeight = FontWeight.SemiBold)
                                            Text(item.id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            PickerDialogMode.ALBUM -> {
                                val filtered = availableAlbums.filter {
                                    q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
                                }
                                items(filtered) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                album = item.title
                                                albumId = item.id
                                                activePicker = null
                                            }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(item.title, fontWeight = FontWeight.SemiBold)
                                            Text("${item.artist} (${item.releaseYear})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                            PickerDialogMode.GENRES -> {
                                val filtered = availableGenres.filter {
                                    q.isEmpty() || it.name.lowercase().contains(q) || it.id.lowercase().contains(q)
                                }
                                items(filtered) { item ->
                                    val checked = selectedGenreIds.contains(item.id)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedGenreIds = if (checked) {
                                                    selectedGenreIds - item.id
                                                } else {
                                                    selectedGenreIds + item.id
                                                }
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChecked ->
                                                selectedGenreIds = if (isChecked) {
                                                    selectedGenreIds + item.id
                                                } else {
                                                    selectedGenreIds - item.id
                                                }
                                            }
                                        )
                                        Text(item.name, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (mode == PickerDialogMode.GENRES) {
                    Button(
                        onClick = { activePicker = null },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet)
                    ) {
                        Text("Done")
                    }
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { activePicker = null }) {
                    Text(if (mode == PickerDialogMode.GENRES) "Close" else "Cancel")
                }
            }
        )
    }
}
