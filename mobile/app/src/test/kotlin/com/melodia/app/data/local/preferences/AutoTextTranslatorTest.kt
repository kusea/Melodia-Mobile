package com.melodia.app.data.local.preferences

import com.google.mlkit.nl.translate.TranslateLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTextTranslatorTest {

    @Test
    fun hasVietnameseDiacritics_detectsVietnameseAccentsAccurately() {
        assertTrue(AutoTextTranslator.hasVietnameseDiacritics("Nghệ sĩ nhạc điện tử hàng đầu Việt Nam"))
        assertTrue(AutoTextTranslator.hasVietnameseDiacritics("Đêm nay"))
        assertFalse(AutoTextTranslator.hasVietnameseDiacritics("Electronic synthwave duo from Berlin."))
    }

    @Test
    fun resolveLanguagePair_translatesEnglishToVietnamese_whenAppIsVi() {
        val pair = AutoTextTranslator.resolveLanguagePair(
            detectedLangCode = "en",
            targetAppLang = AppLocaleManager.LANGUAGE_VI,
            sampleText = "Ambient producer based in Tokyo."
        )
        assertEquals(TranslateLanguage.ENGLISH to TranslateLanguage.VIETNAMESE, pair)
    }

    @Test
    fun resolveLanguagePair_translatesVietnameseToEnglish_whenAppIsEn() {
        val pair = AutoTextTranslator.resolveLanguagePair(
            detectedLangCode = "vi",
            targetAppLang = AppLocaleManager.LANGUAGE_EN,
            sampleText = "Nhạc sĩ trẻ yêu thích thể loại Lo-Fi và Synthwave."
        )
        assertEquals(TranslateLanguage.VIETNAMESE to TranslateLanguage.ENGLISH, pair)
    }

    @Test
    fun resolveLanguagePair_skipsTranslation_whenSourceMatchesTarget() {
        assertNull(
            AutoTextTranslator.resolveLanguagePair(
                detectedLangCode = "vi",
                targetAppLang = AppLocaleManager.LANGUAGE_VI,
                sampleText = "Danh sách nhạc thư giãn cuối tuần."
            )
        )
        assertNull(
            AutoTextTranslator.resolveLanguagePair(
                detectedLangCode = "en",
                targetAppLang = AppLocaleManager.LANGUAGE_EN,
                sampleText = "Weekend chillout electronic mix."
            )
        )
    }

    @Test
    fun resolveLanguagePair_usesDiacriticFallback_whenLanguageIdIsUndetermined() {
        val viToEn = AutoTextTranslator.resolveLanguagePair(
            detectedLangCode = "und",
            targetAppLang = AppLocaleManager.LANGUAGE_EN,
            sampleText = "Âm nhạc chữa lành tâm hồn"
        )
        assertEquals(TranslateLanguage.VIETNAMESE to TranslateLanguage.ENGLISH, viToEn)

        val enToVi = AutoTextTranslator.resolveLanguagePair(
            detectedLangCode = null,
            targetAppLang = AppLocaleManager.LANGUAGE_VI,
            sampleText = "Healing ambient soundscapes"
        )
        assertEquals(TranslateLanguage.ENGLISH to TranslateLanguage.VIETNAMESE, enToVi)
    }
}
