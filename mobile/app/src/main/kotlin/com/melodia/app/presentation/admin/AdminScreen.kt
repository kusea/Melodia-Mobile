package com.melodia.app.presentation.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.melodia.app.data.remote.firebase.FirebaseProvider
import com.melodia.app.data.remote.firebase.FirestoreCatalogSeeder
import com.melodia.app.data.remote.firebase.FirestoreMappers
import com.melodia.app.domain.model.Genre
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.DarkBackground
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

@Composable
fun AdminScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var durationText by remember { mutableStateOf("210") }
    var releaseDateText by remember { mutableStateOf("") }
    var audioUrl by remember { mutableStateOf("") }
    var coverUrl by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }
    var availableGenres by remember { mutableStateOf<List<Genre>>(emptyList()) }
    var selectedGenreIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching {
            val snap = FirebaseProvider.firestore.collection("genres").get().await()
            snap.documents.mapNotNull { doc -> doc.data?.let { FirestoreMappers.genreFromMap(doc.id, it) } }
        }.onSuccess { availableGenres = it }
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
                    text = "Admin Catalog Manager",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        isSaving = true
                        FirestoreCatalogSeeder.seedIfEmpty(FirebaseProvider.firestore)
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

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Song Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = artist,
                onValueChange = { artist = it },
                label = { Text("Artist Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = album,
                onValueChange = { album = it },
                label = { Text("Album Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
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

            Text(
                text = "Genres (optional)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (availableGenres.isEmpty()) {
                Text(
                    text = "No genres found in Firestore yet. Create them in Web Admin -> Genres.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(availableGenres) { genre ->
                        val isSelected = selectedGenreIds.contains(genre.id)
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedGenreIds = if (isSelected) {
                                    selectedGenreIds - genre.id
                                } else {
                                    selectedGenreIds + genre.id
                                }
                            },
                            label = { Text(genre.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonViolet,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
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

                    scope.launch {
                        isSaving = true
                        statusMessage = null
                        val selectedGenres = availableGenres.filter { selectedGenreIds.contains(it.id) }
                        val songId = "s_${UUID.randomUUID().toString().take(8)}"
                        runCatching {
                            val db = FirebaseProvider.firestore
                            val batch = db.batch()
                            batch.set(
                                db.collection("songs").document(songId),
                                mapOf(
                                    "title" to title.trim(),
                                    "artist" to artist.trim(),
                                    "artistId" to "art_${artist.trim().lowercase().replace(" ", "_")}",
                                    "album" to album.trim().ifBlank { "Single" },
                                    "albumId" to "alb_${album.trim().ifBlank { "single" }.lowercase().replace(" ", "_")}",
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
                            )
                            selectedGenres.forEach { genre ->
                                batch.update(
                                    db.collection("genres").document(genre.id),
                                    mapOf(
                                        "songIds" to FieldValue.arrayUnion(songId),
                                        "updatedAt" to FieldValue.serverTimestamp()
                                    )
                                )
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
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
