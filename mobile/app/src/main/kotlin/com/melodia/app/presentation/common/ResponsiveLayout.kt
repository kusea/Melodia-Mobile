package com.melodia.app.presentation.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object ResponsiveLayoutPolicy {
    const val FORM_MAX_WIDTH_DP = 480
    const val CONTENT_MAX_WIDTH_DP = 920

    fun isTwoPanePlayer(widthDp: Int, heightDp: Int): Boolean =
        widthDp >= 600 || (widthDp > heightDp && widthDp >= 520)

    fun quickPickColumns(widthDp: Int): Int = when {
        widthDp >= 900 -> 4
        widthDp >= 600 -> 3
        else -> 2
    }

    fun portraitArtworkMaxDp(widthDp: Int, heightDp: Int): Int =
        minOf(
            widthDp - 48,
            (heightDp * 0.42f).toInt().coerceAtLeast(200),
            380
        ).coerceAtLeast(160)

    fun twoPaneArtworkMaxDp(widthDp: Int, heightDp: Int): Int =
        minOf(
            (heightDp * 0.62f).toInt(),
            (widthDp * 0.38f).toInt(),
            340
        ).coerceAtLeast(140)
}

@Composable
fun ResponsiveCenteredContainer(
    maxWidth: Dp = ResponsiveLayoutPolicy.CONTENT_MAX_WIDTH_DP.dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = maxWidth)
        ) {
            content()
        }
    }
}
