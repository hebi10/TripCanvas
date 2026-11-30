package com.hebi.tripcanvas.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPhrasesTest {
    @Test fun matchesNormalizedCountryAliases() {
        assertEquals(WallpaperLanguage.JAPANESE, WallpaperPhrases.suggest("  ＪＰ  ", ""))
        assertEquals(WallpaperLanguage.CHINESE_SIMPLIFIED, WallpaperPhrases.suggest("중국", "상하이"))
        assertEquals(WallpaperLanguage.ENGLISH, WallpaperPhrases.suggest("UNITED  KINGDOM", "요크"))
    }

    @Test fun usesKnownCityWhenCountryIsBlank() {
        assertEquals(WallpaperLanguage.JAPANESE, WallpaperPhrases.suggest(" ", " 오사카 "))
        assertEquals(WallpaperLanguage.CHINESE_SIMPLIFIED, WallpaperPhrases.suggest("", "北京"))
        assertEquals(WallpaperLanguage.ENGLISH, WallpaperPhrases.suggest("", "Sydney"))
        assertNull(WallpaperPhrases.suggest("", "Springfield"))
    }

    @Test fun skipsAmbiguousAndUnsupportedDestinations() {
        assertNull(WallpaperPhrases.suggest("", ""))
        assertNull(WallpaperPhrases.suggest("Japan / China", "도쿄"))
        assertNull(WallpaperPhrases.suggest("한국", "Tokyo"))
        assertNull(WallpaperPhrases.suggest("Taiwan", "타이베이"))
        assertNull(WallpaperPhrases.suggest("China", "Hong Kong"))
        assertNull(WallpaperPhrases.suggest("", "Osaka Prefecture"))
    }

    @Test fun skipsConflictingRecognizedCountryAndCity() {
        assertNull(WallpaperPhrases.suggest("일본", "베이징"))
        assertNull(WallpaperPhrases.suggest("미국", "런던"))
    }

    @Test fun bundlesSelectablePhrasesWithDistinctStableIdsAndMeanings() {
        val allPhrases = WallpaperLanguage.entries.flatMap { language ->
            WallpaperPhrases.forLanguage(language).also { phrases ->
                assertTrue(phrases.size in 6..8)
                assertTrue(phrases.all { it.id.isNotBlank() && it.text.isNotBlank() && it.meaning.isNotBlank() })
            }
        }
        assertEquals(allPhrases.size, allPhrases.map { it.id }.toSet().size)

        val station = WallpaperPhrases.forLanguage(WallpaperLanguage.JAPANESE).single { it.id == "ja-station" }
        assertEquals("すみません、駅はどこですか？", station.text)
        assertEquals("실례합니다, 역이 어디인가요?", station.meaning)
    }
}
