package com.melodia.app.presentation.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutPolicyTest {

    @Test
    fun isTwoPanePlayer_enablesOnLandscapePhoneOrTablet() {
        assertFalse(ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp = 390, heightDp = 844))
        assertFalse(ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp = 412, heightDp = 915))
        assertTrue(ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp = 740, heightDp = 360))
        assertTrue(ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp = 600, heightDp = 960))
        assertTrue(ResponsiveLayoutPolicy.isTwoPanePlayer(widthDp = 1024, heightDp = 768))
    }

    @Test
    fun quickPickColumns_scalesAcrossPhoneMediumAndLargeWidths() {
        assertEquals(2, ResponsiveLayoutPolicy.quickPickColumns(390))
        assertEquals(3, ResponsiveLayoutPolicy.quickPickColumns(600))
        assertEquals(3, ResponsiveLayoutPolicy.quickPickColumns(840))
        assertEquals(4, ResponsiveLayoutPolicy.quickPickColumns(900))
        assertEquals(4, ResponsiveLayoutPolicy.quickPickColumns(1200))
    }

    @Test
    fun artworkBounds_keepSafeSquareSizeWithoutOverflowingShortScreens() {
        val shortPhone = ResponsiveLayoutPolicy.portraitArtworkMaxDp(widthDp = 360, heightDp = 620)
        assertTrue(shortPhone in 200..312)

        val landscape = ResponsiveLayoutPolicy.twoPaneArtworkMaxDp(widthDp = 740, heightDp = 360)
        assertTrue(landscape in 140..230)

        val tablet = ResponsiveLayoutPolicy.twoPaneArtworkMaxDp(widthDp = 1024, heightDp = 768)
        assertEquals(340, tablet)
    }
}
