package com.melodia.app.domain.model

data class SonicChemistryMatch(
    val title: String,
    val matchPercent: Int,
    val reason: String,
    val tracks: List<Song>
)
