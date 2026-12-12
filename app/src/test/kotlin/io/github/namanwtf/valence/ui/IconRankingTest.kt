package io.github.namanwtf.valence.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class IconRankingTest {
    private val names = listOf("calculator", "camera", "google_maps", "maps_alt", "chrome", "chrome_beta", "clock")

    @Test
    fun theAppsOwnIconsComeFirstThenThePacksOrder() {
        val ranked = IconRanking.rank(names, "Maps", "com.google.android.apps.maps")
        assertEquals(listOf("google_maps", "maps_alt", "calculator", "camera", "chrome", "chrome_beta", "clock"), ranked)
        assertEquals("chrome", IconRanking.rank(names, "Chrome", "com.android.chrome").first())
    }

    @Test
    fun aQueryKeepsOnlyWhatHoldsIt() {
        assertEquals(listOf("chrome", "chrome_beta"), IconRanking.rank(names, "Web", "com.example.web", query = "Chro"))
        assertEquals(listOf("google_maps"), IconRanking.rank(names, "Web", "com.example.web", query = "google maps"))
        assertEquals(emptyList(), IconRanking.rank(names, "Web", "com.example.web", query = "zzz"))
    }

    @Test
    fun commonWordsDoNotCount() {
        assertEquals(listOf("whatsapp"), IconRanking.tokens("App", "com.whatsapp"))
        assertEquals(names, IconRanking.rank(names, "App", "com.android.app"))
    }

    @Test
    fun theIconChosenNowComesFirst() {
        assertEquals("clock", IconRanking.rank(names, "Maps", "com.google.android.apps.maps", first = "clock").first())
        assertEquals(listOf("chrome", "chrome_beta"), IconRanking.rank(names, "Web", "com.example.web", query = "chro", first = "clock"))
    }
}
