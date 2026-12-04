package com.melodia.app.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.melodia.app.data.local.preferences.AppLocaleManager
import com.melodia.app.data.local.preferences.AutoTextTranslator

@Composable
fun rememberTranslatedText(rawText: String): String {
    val activeLanguage by AppLocaleManager.languageFlow.collectAsState()
    var translated by remember(rawText, activeLanguage) {
        mutableStateOf(AutoTextTranslator.getCachedOrNull(rawText, activeLanguage) ?: rawText)
    }

    LaunchedEffect(rawText, activeLanguage) {
        if (rawText.isBlank()) {
            translated = rawText
            return@LaunchedEffect
        }
        translated = AutoTextTranslator.translate(rawText, activeLanguage)
    }

    return translated
}
