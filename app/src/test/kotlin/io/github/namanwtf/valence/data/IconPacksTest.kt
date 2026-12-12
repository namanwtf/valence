package io.github.namanwtf.valence.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IconPacksTest {
    @Test
    fun namesAreThoseAnIconCanBeChosenBy() {
        val raw = sequenceOf("google_maps", "@drawable/chrome", " clock ", "google_maps", "bad name", "../x", "", "a/b")
        assertEquals(listOf("google_maps", "chrome", "clock"), IconPacks.cleanNames(raw))
    }

    @Test
    fun aPlainDrawableListIsRead() {
        val text = """
            <resources>
              <category title="Apps" />
              <item drawable="google_maps" />
              <item   drawable = "@drawable/chrome"/>
              <item name="x" drawable="clock" />
            </resources>
        """.trimIndent()
        assertEquals(listOf("google_maps", "@drawable/chrome", "clock"), IconPacks.namesInText(text).toList())
    }

    @Test
    fun aHostileListEndsQuickly() {
        val text = "<item ".repeat(200_000)
        val start = System.nanoTime()
        assertEquals(0, IconPacks.namesInText(text).count())
        assertTrue(System.nanoTime() - start < 5_000_000_000L)
    }
}
