package com.melodia.app.domain.model

data class SongCredit(
    val name: String,
    val role: String,
    val artistId: String? = null
)

data class GroupedSongCredit(
    val name: String,
    val roles: List<String>,
    val artistId: String? = null
) {
    val rolesFormatted: String
        get() = roles.joinToString(" • ")
}

fun List<SongCredit>.groupedByContributor(): List<GroupedSongCredit> {
    if (isEmpty()) return emptyList()

    data class Accumulator(
        val displayName: String,
        val roles: MutableList<String> = mutableListOf(),
        val seenRolesLower: MutableSet<String> = mutableSetOf(),
        var artistId: String? = null
    )

    val byName = linkedMapOf<String, Accumulator>()
    for (credit in this) {
        val trimmedName = credit.name.trim()
        if (trimmedName.isEmpty()) continue
        val key = trimmedName.lowercase()
        val acc = byName.getOrPut(key) { Accumulator(displayName = trimmedName) }

        val trimmedRole = credit.role.trim().ifBlank { "Contributor" }
        if (acc.seenRolesLower.add(trimmedRole.lowercase())) {
            acc.roles.add(trimmedRole)
        }
        if (acc.artistId.isNullOrBlank()) {
            acc.artistId = credit.artistId?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    return byName.values.map { acc ->
        GroupedSongCredit(
            name = acc.displayName,
            roles = acc.roles.toList(),
            artistId = acc.artistId
        )
    }
}

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val album: String,
    val albumId: String,
    val durationSec: Int,
    val audioUrl: String,
    val coverUrl: String,
    val isLossless: Boolean = true,
    val bitrateKbps: Int = 320,
    val isDownloaded: Boolean = false,
    val isFavorite: Boolean = false,
    val lyrics: String? = null,
    val playCount: Long = 0L,
    val releaseDateMs: Long? = null,
    val genreIds: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artistIds: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val credits: List<SongCredit> = emptyList(),
    val ownerUid: String? = null
) {
    val durationFormatted: String
        get() {
            val minutes = durationSec / 60
            val seconds = durationSec % 60
            return "%d:%02d".format(minutes, seconds)
        }

    val groupedCredits: List<GroupedSongCredit>
        get() = credits.groupedByContributor()
}
