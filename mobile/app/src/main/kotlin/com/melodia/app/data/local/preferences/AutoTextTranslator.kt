package com.melodia.app.data.local.preferences

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

object AutoTextTranslator {

    private val cache = ConcurrentHashMap<String, String>()

    private val VIETNAMESE_CHARS = setOf(
        'ă', 'â', 'đ', 'ê', 'ô', 'ơ', 'ư',
        'à', 'á', 'ả', 'ã', 'ạ', 'ằ', 'ắ', 'ẳ', 'ẵ', 'ặ',
        'ầ', 'ấ', 'ẩ', 'ẫ', 'ậ', 'è', 'é', 'ẻ', 'ẽ', 'ẹ',
        'ề', 'ế', 'ể', 'ễ', 'ệ', 'ì', 'í', 'ỉ', 'ĩ', 'ị',
        'ò', 'ó', 'ỏ', 'õ', 'ọ', 'ồ', 'ố', 'ổ', 'ỗ', 'ộ',
        'ờ', 'ớ', 'ở', 'ỡ', 'ợ', 'ù', 'ú', 'ủ', 'ũ', 'ụ',
        'ừ', 'ứ', 'ử', 'ữ', 'ự', 'ỳ', 'ý', 'ỷ', 'ỹ', 'ỵ'
    )

    internal fun hasVietnameseDiacritics(text: String): Boolean =
        text.any { it.lowercaseChar() in VIETNAMESE_CHARS }

    internal fun cacheKey(text: String, targetAppLang: String): String =
        "${targetAppLang.lowercase()}:${text.length}:${text.hashCode()}"

    internal fun resolveLanguagePair(
        detectedLangCode: String?,
        targetAppLang: String,
        sampleText: String
    ): Pair<String, String>? {
        val targetIsVi = targetAppLang.equals(AppLocaleManager.LANGUAGE_VI, ignoreCase = true)
        val normalizedDetected = detectedLangCode?.lowercase()?.takeIf { it.isNotBlank() && it != "und" }
        val sourceIsVi = when {
            normalizedDetected == "vi" -> true
            normalizedDetected == "en" -> false
            else -> hasVietnameseDiacritics(sampleText)
        }

        return when {
            targetIsVi && !sourceIsVi -> TranslateLanguage.ENGLISH to TranslateLanguage.VIETNAMESE
            !targetIsVi && sourceIsVi -> TranslateLanguage.VIETNAMESE to TranslateLanguage.ENGLISH
            else -> null
        }
    }

    fun getCachedOrNull(text: String, targetAppLang: String): String? {
        if (text.isBlank()) return text
        return cache[cacheKey(text, targetAppLang)]
    }

    suspend fun translate(text: String, targetAppLang: String): String {
        if (text.isBlank()) return text
        val key = cacheKey(text, targetAppLang)
        cache[key]?.let { return it }

        val detected = runCatching {
            LanguageIdentification.getClient().identifyLanguage(text.take(500)).await()
        }.getOrNull()

        val pair = resolveLanguagePair(detected, targetAppLang, text)
        if (pair == null) {
            cache[key] = text
            return text
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(pair.first)
            .setTargetLanguage(pair.second)
            .build()
        val translator = Translation.getClient(options)
        return try {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()
            val translated = translator.translate(text).await().ifBlank { text }
            cache[key] = translated
            translated
        } catch (_: Exception) {
            text
        } finally {
            runCatching { translator.close() }
        }
    }

    fun clearCache() {
        cache.clear()
    }
}
