package com.melodia.app.presentation.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.melodia.app.R
import com.melodia.app.domain.model.Album
import com.melodia.app.domain.model.Artist
import com.melodia.app.domain.model.Genre
import com.melodia.app.domain.model.Playlist
import com.melodia.app.domain.model.Song
import com.melodia.app.domain.repository.CatalogSyncStatus
import com.melodia.app.presentation.common.ErrorMessageLocalizer
import com.melodia.app.presentation.common.LanguageTogglePill
import com.melodia.app.presentation.common.ResponsiveCenteredContainer
import com.melodia.app.presentation.common.SongItemRow
import com.melodia.app.presentation.theme.CyanAccent
import com.melodia.app.presentation.theme.DarkBackground
import com.melodia.app.presentation.theme.DarkSurfaceElevated
import com.melodia.app.presentation.theme.HiResGold
import com.melodia.app.presentation.theme.NeonViolet
import kotlinx.coroutines.delay

internal fun filterSongsByGenre(songs: List<Song>, selectedGenre: Genre?): List<Song> {
    if (selectedGenre == null) return songs
    return songs.filter { song ->
        song.genreIds.contains(selectedGenre.id) ||
            selectedGenre.songIds.contains(song.id) ||
            song.genres.any { it.equals(selectedGenre.name, ignoreCase = true) }
    }
}

internal fun normalizeRecentSearchTerm(raw: String): String? {
    val clean = raw.trim().take(100)
    return if (clean.length >= 2) clean else null
}

internal fun filterOfflinePlayableSongs(songs: List<Song>, downloadsOnly: Boolean): List<Song> {
    return if (downloadsOnly) songs.filter { it.isDownloaded } else songs
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onSongClick: (Song) -> Unit,
    onSongMoreClick: (Song) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit = {},
    searchSongs: (String) -> List<Song>,
    searchArtists: (String) -> List<Artist>,
    searchAlbums: (String) -> List<Album>,
    searchPlaylists: (String) -> List<Playlist>,
    genres: List<Genre> = emptyList(),
    allSongs: List<Song> = emptyList(),
    catalogVersion: Int = 0,
    recentSearches: List<String> = emptyList(),
    onRecordRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    isOfflineMode: Boolean = false,
    syncStatus: CatalogSyncStatus = CatalogSyncStatus(),
    onRetrySync: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var rawQuery by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var selectedFilterTab by remember { mutableStateOf("Top") }
    var selectedGenreId by remember { mutableStateOf<String?>(null) }
    var downloadsOnlyFilter by remember { mutableStateOf(isOfflineMode) }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(isOfflineMode) {
        downloadsOnlyFilter = isOfflineMode
    }

    val availableGenreFilters = remember(genres, allSongs, catalogVersion) {
        val fromCollection = genres
        val existingNames = fromCollection.map { it.name.lowercase() }.toSet()
        val extraFromSongs = allSongs
            .flatMap { it.genres }
            .map { it.trim() }
            .filter { it.isNotEmpty() && !existingNames.contains(it.lowercase()) }
            .distinctBy { it.lowercase() }
            .map { name -> Genre(id = "tag_${name.lowercase()}", name = name) }
        fromCollection + extraFromSongs
    }

    val selectedGenre = remember(selectedGenreId, availableGenreFilters) {
        availableGenreFilters.find { it.id == selectedGenreId }
    }

    // 300ms Debounce search as specified in NFR-02 & UC-04
    LaunchedEffect(rawQuery) {
        delay(300)
        debouncedQuery = rawQuery
    }

    val effectiveDownloadsOnly = isOfflineMode && downloadsOnlyFilter
    val matchedSongs = remember(debouncedQuery, selectedGenre, allSongs, catalogVersion, effectiveDownloadsOnly) {
        val baseSongs = if (debouncedQuery.isBlank()) allSongs else searchSongs(debouncedQuery)
        val genreFiltered = filterSongsByGenre(baseSongs, selectedGenre)
        filterOfflinePlayableSongs(genreFiltered, effectiveDownloadsOnly)
    }
    val matchedArtists = remember(debouncedQuery, catalogVersion, effectiveDownloadsOnly) {
        if (effectiveDownloadsOnly || debouncedQuery.isBlank()) emptyList() else searchArtists(debouncedQuery)
    }
    val matchedAlbums = remember(debouncedQuery, catalogVersion, effectiveDownloadsOnly) {
        if (effectiveDownloadsOnly || debouncedQuery.isBlank()) emptyList() else searchAlbums(debouncedQuery)
    }
    val matchedPlaylists = remember(debouncedQuery, catalogVersion, effectiveDownloadsOnly) {
        if (effectiveDownloadsOnly || debouncedQuery.isBlank()) emptyList() else searchPlaylists(debouncedQuery)
    }
    val isFilterActive = rawQuery.isNotBlank() || selectedGenre != null

    fun recordRecentSearch(fallbackTerm: String = "") {
        val candidate = debouncedQuery.ifBlank { fallbackTerm }
        normalizeRecentSearchTerm(candidate)?.let(onRecordRecentSearch)
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        ResponsiveCenteredContainer {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 80.dp)
            ) {
            // Search Input Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.nav_search),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    LanguageTogglePill()
                }
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = rawQuery,
                    onValueChange = { rawQuery = it },
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.search_label),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    trailingIcon = {
                        if (rawQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                rawQuery = ""
                                debouncedQuery = ""
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.clear),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            debouncedQuery = rawQuery
                            normalizeRecentSearchTerm(rawQuery)?.let(onRecordRecentSearch)
                            focusManager.clearFocus()
                        }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedBorderColor = NeonViolet,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    singleLine = true
                )

                if (isOfflineMode) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = downloadsOnlyFilter,
                            onClick = { downloadsOnlyFilter = true },
                            label = { Text(stringResource(R.string.search_downloads_only)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanAccent,
                                selectedLabelColor = DarkBackground,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            shape = RoundedCornerShape(20.dp)
                        )
                        FilterChip(
                            selected = !downloadsOnlyFilter,
                            onClick = { downloadsOnlyFilter = false },
                            label = { Text(stringResource(R.string.search_show_all_cached)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonViolet,
                                selectedLabelColor = Color.White,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            shape = RoundedCornerShape(20.dp)
                        )
                    }
                }

                if (availableGenreFilters.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedGenreId == null,
                                onClick = { selectedGenreId = null },
                                label = { Text(stringResource(R.string.search_all_genres)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CyanAccent,
                                    selectedLabelColor = DarkBackground,
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                shape = RoundedCornerShape(20.dp)
                            )
                        }
                        items(availableGenreFilters) { genre ->
                            val isSelected = selectedGenreId == genre.id
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedGenreId = if (isSelected) null else genre.id
                                },
                                label = { Text(genre.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonViolet,
                                    selectedLabelColor = Color.White,
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                shape = RoundedCornerShape(20.dp)
                            )
                        }
                    }
                }
            }

            if (syncStatus.errorMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val context = LocalContext.current
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_sync_issue),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = ErrorMessageLocalizer.localize(
                                    context,
                                    syncStatus.errorMessage,
                                    R.string.err_no_internet_sync,
                                    isOnline = !isOfflineMode
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        OutlinedButton(
                            onClick = onRetrySync,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }

            // Results vs Discovery Content
            if (!isFilterActive) {
                // Browse & Recent Searches (Figma Page 4)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    if (recentSearches.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.recent_searches),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        letterSpacing = 1.2.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                                TextButton(onClick = onClearRecentSearches) {
                                    Text(
                                        text = stringResource(R.string.clear_all),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NeonViolet
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(recentSearches) { term ->
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable {
                                            rawQuery = term
                                            debouncedQuery = term
                                            onRecordRecentSearch(term)
                                            focusManager.clearFocus()
                                        }
                                    ) {
                                        Text(
                                            text = term,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }

                    item {
                        Text(
                            text = stringResource(R.string.browse_all),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    if (availableGenreFilters.isNotEmpty()) {
                        val palette = listOf(
                            Color(0xFF673AB7), Color(0xFFE91E63), Color(0xFF009688), Color(0xFF3F51B5),
                            Color(0xFF4CAF50), Color(0xFFFF9800), Color(0xFFF44336), Color(0xFF9C27B0)
                        )
                        items(availableGenreFilters.chunked(2)) { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEachIndexed { idx, genre ->
                                    val color = palette[(availableGenreFilters.indexOf(genre) + idx) % palette.size]
                                    Card(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(90.dp)
                                            .clickable { selectedGenreId = genre.id },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.85f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(12.dp),
                                            contentAlignment = Alignment.BottomStart
                                        ) {
                                            Text(
                                                text = genre.name,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = Color.White,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        item {
                            Text(
                                text = stringResource(R.string.search_no_genres),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            } else if (rawQuery == debouncedQuery &&
                matchedSongs.isEmpty() && matchedArtists.isEmpty() && matchedAlbums.isEmpty() && matchedPlaylists.isEmpty()
            ) {
                // Empty Search State (Figma Page 11)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(
                            R.string.no_results_found,
                            rawQuery.ifBlank { selectedGenre?.name ?: "" }
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.no_results_tips),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    OutlinedButton(
                        onClick = {
                            rawQuery = ""
                            selectedGenreId = null
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(stringResource(R.string.search_clear_filters))
                    }
                }
            } else {
                // Search Results Active (Figma Page 7)
                val filterTabs = if (effectiveDownloadsOnly) {
                    listOf("Top", "Songs")
                } else {
                    listOf("Top", "Songs", "Artists", "Albums", "Playlists")
                }
                val activeFilterTab = if (selectedFilterTab in filterTabs) selectedFilterTab else "Top"

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    // Filter tabs
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filterTabs) { tab ->
                                val isSelected = activeFilterTab == tab
                                val tabLabel = when (tab) {
                                    "Songs" -> stringResource(R.string.search_tab_songs)
                                    "Artists" -> stringResource(R.string.search_tab_artists)
                                    "Albums" -> stringResource(R.string.search_tab_albums)
                                    "Playlists" -> stringResource(R.string.search_tab_playlists)
                                    else -> stringResource(R.string.search_tab_top)
                                }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedFilterTab = tab },
                                    label = { Text(tabLabel) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NeonViolet,
                                        selectedLabelColor = Color.White,
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    shape = RoundedCornerShape(20.dp)
                                )
                            }
                        }
                    }

                    // Best Match card
                    if (matchedSongs.isNotEmpty() && activeFilterTab in listOf("Top", "Songs")) {
                        item {
                            val topSong = matchedSongs.first()
                            val isTopUnavailable = isOfflineMode && !topSong.isDownloaded
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                                    .alpha(if (isTopUnavailable) 0.45f else 1f)
                                    .clickable {
                                        recordRecentSearch(debouncedQuery)
                                        onSongClick(topSong)
                                    },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = topSong.coverUrl,
                                        contentDescription = topSong.title,
                                        modifier = Modifier
                                            .size(72.dp)
                                            .clip(RoundedCornerShape(12.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.search_best_match),
                                            color = CyanAccent,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = topSong.title,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val genreSuffix = if (topSong.genres.isNotEmpty()) {
                                            " • ${topSong.genres.joinToString(", ")}"
                                        } else {
                                            stringResource(R.string.search_song_suffix)
                                        }
                                        Text(
                                            text = if (isTopUnavailable) {
                                                stringResource(R.string.search_offline_unavailable)
                                            } else {
                                                "${topSong.artist}$genreSuffix"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }

                    // Songs Results
                    if (activeFilterTab in listOf("Top", "Songs")) {
                        items(matchedSongs) { song ->
                            val isOfflineUnavailable = isOfflineMode && !song.isDownloaded
                            SongItemRow(
                                song = song,
                                onSongClick = {
                                    recordRecentSearch(song.title)
                                    onSongClick(song)
                                },
                                onMoreClick = { onSongMoreClick(song) },
                                modifier = if (isOfflineUnavailable) Modifier.alpha(0.45f) else Modifier,
                                subtitle = if (isOfflineUnavailable) {
                                    stringResource(R.string.search_offline_unavailable)
                                } else {
                                    null
                                }
                            )
                        }
                    }

                    // Artists Results
                    if (!effectiveDownloadsOnly && matchedArtists.isNotEmpty() && activeFilterTab in listOf("Top", "Artists")) {
                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.search_tab_artists),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        items(matchedArtists) { artist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        recordRecentSearch(artist.name)
                                        onArtistClick(artist.id)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = artist.imageUrl,
                                    contentDescription = artist.name,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(26.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = artist.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.monthly_listeners, artist.monthlyListeners),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Albums Results
                    if (!effectiveDownloadsOnly && matchedAlbums.isNotEmpty() && activeFilterTab in listOf("Top", "Albums")) {
                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.search_tab_albums),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        items(matchedAlbums) { album ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        recordRecentSearch(album.title)
                                        onAlbumClick(album.id)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = album.coverUrl,
                                    contentDescription = album.title,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = album.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${album.artist} • ${album.releaseYear}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Playlists Results
                    if (!effectiveDownloadsOnly && matchedPlaylists.isNotEmpty() && activeFilterTab in listOf("Top", "Playlists")) {
                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.search_tab_playlists),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                            )
                        }
                        items(matchedPlaylists) { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        recordRecentSearch(debouncedQuery)
                                        onPlaylistClick(playlist.id)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = playlist.coverUrl,
                                    contentDescription = playlist.name,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.library_playlist_meta, playlist.creatorName, playlist.songCount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
