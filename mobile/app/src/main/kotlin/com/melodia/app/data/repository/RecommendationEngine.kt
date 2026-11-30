package com.melodia.app.data.repository

import com.melodia.app.domain.model.Song
import com.melodia.app.domain.model.SonicChemistryMatch
import kotlin.math.roundToInt

object RecommendationEngine {

    fun buildQuickPicks(
        songs: List<Song>,
        preferredGenres: List<String>,
        history: List<Song>
    ): List<Song> {
        if (songs.isEmpty()) return emptyList()
        val tasteWeights = buildTasteGenreWeights(preferredGenres, history)
        return songs
            .sortedWith(
                compareByDescending<Song> { song ->
                    song.genres.sumOf { g -> tasteWeights[g.trim().lowercase()] ?: 0 }
                }
                    .thenByDescending { it.playCount }
                    .thenByDescending { it.releaseDateMs ?: 0L }
            )
            .take(10)
    }

    fun buildJumpBackIn(
        songs: List<Song>,
        preferredGenres: List<String>,
        history: List<Song>
    ): List<Song> {
        if (history.isNotEmpty()) {
            return history.take(8)
        }
        if (songs.isEmpty()) return emptyList()
        val tasteSet = preferredGenres.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (tasteSet.isNotEmpty()) {
            val matched = songs.filter { song ->
                song.genres.any { tasteSet.contains(it.trim().lowercase()) }
            }
            if (matched.isNotEmpty()) {
                return matched.sortedByDescending { it.playCount }.take(6)
            }
        }
        return songs.sortedByDescending { it.playCount }.take(6)
    }

    fun buildNewReleases(songs: List<Song>): List<Song> {
        return songs
            .filter { it.releaseDateMs != null && it.releaseDateMs > 0L }
            .sortedByDescending { it.releaseDateMs ?: 0L }
            .take(10)
    }

    fun buildSonicChemistry(
        songs: List<Song>,
        preferredGenres: List<String>,
        history: List<Song>
    ): SonicChemistryMatch? {
        if (songs.isEmpty()) return null
        val tasteWeights = buildTasteGenreWeights(preferredGenres, history)
        if (tasteWeights.isEmpty()) return null

        val topGenreKeys = tasteWeights.entries
            .sortedByDescending { it.value }
            .take(2)
            .map { it.key }

        val displayByKey = mutableMapOf<String, String>()
        preferredGenres.forEach { g ->
            val clean = g.trim()
            if (clean.isNotEmpty()) displayByKey.putIfAbsent(clean.lowercase(), clean)
        }
        history.flatMap { it.genres }.forEach { g ->
            val clean = g.trim()
            if (clean.isNotEmpty()) displayByKey.putIfAbsent(clean.lowercase(), clean)
        }
        songs.flatMap { it.genres }.forEach { g ->
            val clean = g.trim()
            if (clean.isNotEmpty()) displayByKey.putIfAbsent(clean.lowercase(), clean)
        }

        val matchingTracks = songs
            .filter { song -> song.genres.any { topGenreKeys.contains(it.trim().lowercase()) } }
            .sortedByDescending { song ->
                song.genres.sumOf { tasteWeights[it.trim().lowercase()] ?: 0 }
            }
            .take(12)

        if (matchingTracks.isEmpty()) return null

        val coveredKeys = matchingTracks
            .flatMap { it.genres }
            .map { it.trim().lowercase() }
            .toSet()
            .intersect(tasteWeights.keys)
        val coverageRatio = coveredKeys.size.toDouble() / tasteWeights.size.coerceAtLeast(1).toDouble()
        val matchPercent = (65.0 + coverageRatio * 34.0).roundToInt().coerceIn(65, 99)

        val topLabels = topGenreKeys.mapNotNull { displayByKey[it] }.ifEmpty { topGenreKeys }
        val title = if (topLabels.size >= 2) {
            "${topLabels[0]} × ${topLabels[1]}"
        } else {
            "${topLabels.first()} Resonance"
        }
        val reason = "Tuned from your ${topLabels.joinToString(" & ")} listening"

        return SonicChemistryMatch(
            title = title,
            matchPercent = matchPercent,
            reason = reason,
            tracks = matchingTracks
        )
    }

    private fun buildTasteGenreWeights(
        preferredGenres: List<String>,
        history: List<Song>
    ): Map<String, Int> {
        val weights = mutableMapOf<String, Int>()
        preferredGenres.forEach { genre ->
            val key = genre.trim().lowercase()
            if (key.isNotEmpty()) {
                weights[key] = (weights[key] ?: 0) + 3
            }
        }
        history.flatMap { it.genres }.forEach { genre ->
            val key = genre.trim().lowercase()
            if (key.isNotEmpty()) {
                weights[key] = (weights[key] ?: 0) + 2
            }
        }
        return weights
    }
}
