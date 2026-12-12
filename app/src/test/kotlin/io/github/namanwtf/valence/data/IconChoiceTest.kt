package io.github.namanwtf.valence.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IconChoiceTest {
    @Test
    fun readsBackWhatItWrites() {
        val c = IconChoice("com.example.pack", "google_maps")
        assertEquals(c, IconChoice.parse(c.toString()))
    }

    @Test
    fun refusesAnythingElse() {
        for (bad in listOf("", "/", "pack/icon", "com.example/", "/icon", "com.example/a/b", "com.example/ico n", "com.example/../x", "com.example/" + "a".repeat(400))) {
            assertNull(IconChoice.parse(bad), bad)
        }
    }
}
