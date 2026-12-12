package io.github.namanwtf.valence.core.iconpack

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppFilterTest {
    private val sample = """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <version>1</version>
            <iconback img1="iconback_1" img2="iconback_2"/>
            <iconmask img1="iconmask"/>
            <iconupon img1="iconupon"/>
            <scale factor="0.8"/>

            <!-- Google -->
            <item component="ComponentInfo{com.google.android.apps.maps/com.google.android.maps.MapsActivity}" drawable="google_maps" />
            <item component="ComponentInfo{com.google.android.gm/com.google.android.gm.ConversationListActivityGmail}" drawable="gmail"/>
            <item component="ComponentInfo{com.google.android.gm/com.google.android.gm.ConversationListActivityGmail}" drawable="gmail_duplicate"/>
            <item component="ComponentInfo{com.whatsapp/.Main}" drawable="whatsapp"/>
            <item component="ComponentInfo{ com.spotify.music / com.spotify.music.MainActivity }" drawable="spotify"/>
            <item
                drawable='telegram'
                component='ComponentInfo{org.telegram.messenger/org.telegram.ui.LaunchActivity}'/>
            <!-- <item component="ComponentInfo{com.commented.out/com.commented.out.Main}" drawable="commented"/> -->

            <!-- broken entries, as found in real packs -->
            <item component="ComponentInfo{com.no.drawable/com.no.drawable.Main}"/>
            <item component="ComponentInfo{com.empty/com.empty.Main}" drawable=""/>
            <item component="com.not.wrapped/com.not.wrapped.Main}" drawable="not_wrapped"/>
            <item component="ComponentInfo{com.no.activity}" drawable="no_activity"/>
            <item component=":BROWSER" drawable="browser"/>
            <item component="ComponentInfo{com.unclosed/com.unclosed.Main}" drawable="unclosed
            <item component="ComponentInfo{com.after.broken/com.after.broken.Main}" drawable="after_broken"/>
            <item component="ComponentInfo{com.amp/com.amp.Main}" drawable="tom & jerry"/>

            <calendar component="ComponentInfo{com.google.android.calendar/com.android.calendar.AllInOneActivity}" prefix="calendar_"/>
        </resources>
    """.trimIndent()

    private val filter = AppFilter.parse(sample)

    @Test fun items() {
        assertEquals("google_maps", filter.drawableFor("com.google.android.apps.maps/com.google.android.maps.MapsActivity"))
        assertEquals("telegram", filter.drawableFor("org.telegram.messenger/org.telegram.ui.LaunchActivity"))
        assertNull(filter.drawableFor("com.google.android.apps.maps/com.google.android.maps.Other"))
    }

    @Test fun duplicateComponentKeepsTheFirst() =
        assertEquals("gmail", filter.drawableFor("com.google.android.gm/com.google.android.gm.ConversationListActivityGmail"))

    @Test fun shortClassNamesAndSpaces() {
        assertEquals("whatsapp", filter.drawableFor("com.whatsapp/com.whatsapp.Main"))
        assertEquals("whatsapp", filter.drawableFor("com.whatsapp/.Main"))
        assertEquals("spotify", filter.drawableFor("com.spotify.music/com.spotify.music.MainActivity"))
        assertEquals("spotify", filter.drawableFor("ComponentInfo{com.spotify.music/com.spotify.music.MainActivity}"))
    }

    @Test fun skipsMalformedAndCommentedItems() {
        assertEquals(
            setOf("google_maps", "gmail", "whatsapp", "spotify", "telegram", "after_broken", "tom & jerry"),
            filter.drawables.values.toSet(),
        )
        assertNull(filter.drawableFor("com.commented.out/com.commented.out.Main"))
        assertNull(filter.drawableFor("com.unclosed/com.unclosed.Main"))
        assertEquals("after_broken", filter.drawableFor("com.after.broken/com.after.broken.Main"))
    }

    @Test fun calendar() {
        val c = "com.google.android.calendar/com.android.calendar.AllInOneActivity"
        assertEquals("calendar_", filter.calendarPrefixFor(c))
        assertEquals("calendar_12", filter.calendarDrawableFor(c, 12))
        assertNull(filter.calendarPrefixFor("com.whatsapp/com.whatsapp.Main"))
    }

    @Test fun themingImages() {
        assertEquals(listOf("iconback_1", "iconback_2"), filter.backImages)
        assertEquals("iconmask", filter.mask)
        assertEquals("iconupon", filter.upon)
        assertEquals(0.8f, filter.scale)
    }

    @Test fun defaultsWhenAbsent() {
        val empty = AppFilter.parse("<resources><scale factor=\"big\"/></resources>")
        assertEquals(emptyList(), empty.backImages)
        assertNull(empty.mask)
        assertNull(empty.upon)
        assertEquals(1f, empty.scale)
        assertTrue(AppFilter.parse("").drawables.isEmpty())
        assertTrue(AppFilter.parse("not xml at all < > & \"").drawables.isEmpty())
    }

    @Test fun entities() {
        val f = AppFilter.parse("""<item component="ComponentInfo{a.b/a.b.C}" drawable="a&amp;b&#46;&#x63;"/>""")
        assertEquals("a&b.c", f.drawableFor("a.b/a.b.C"))
    }

    @Test fun neverResolvesExternalEntities() {
        val secret = File.createTempFile("appfilter-secret", ".txt").apply {
            writeText("TOP-SECRET-MARKER")
            deleteOnExit()
        }
        val xml = """
            <?xml version="1.0"?>
            <!DOCTYPE resources [
              <!ENTITY xxe SYSTEM "${secret.toURI()}">
              <!ENTITY lol "lol">
              <!ENTITY lol2 "&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;">
              <!-- <item component="ComponentInfo{in.dtd/in.dtd.Main}" drawable="dtd"/> -->
            ]>
            <resources>
                <item component="ComponentInfo{com.evil/com.evil.Main}" drawable="&xxe;"/>
                <item component="ComponentInfo{com.lol/com.lol.Main}" drawable="&lol2;"/>
                <iconmask img1="&xxe;"/>
                <item component="ComponentInfo{com.fine/com.fine.Main}" drawable="fine"/>
            </resources>
        """.trimIndent()
        val f = AppFilter.parse(xml)
        assertEquals(mapOf("com.fine/com.fine.Main" to "fine"), f.drawables)
        assertNull(f.mask)
        val everything = f.drawables.values + f.calendars.values + f.backImages + listOfNotNull(f.mask, f.upon)
        assertFalse(everything.any { "TOP-SECRET" in it })
    }

    @Test fun flatten() {
        assertEquals("p.q/p.q.R", AppFilter.flatten("ComponentInfo{p.q/.R}"))
        assertEquals("p.q/x.Y", AppFilter.flatten(" p.q / x.Y "))
        assertNull(AppFilter.flatten("ComponentInfo{p.q/}"))
        assertNull(AppFilter.flatten("ComponentInfo{/x.Y}"))
        assertNull(AppFilter.flatten("ComponentInfo{p/q/r}"))
        assertNull(AppFilter.flatten("ComponentInfo{p.q/x..Y}"))
    }

    @Test fun scaleOutsideRangeOrNotDecimalIsIgnored() {
        for (factor in listOf("1e30", "0x1p3", "5", "0.05", "NaN", "Infinity", "-0.8", "0.8f")) {
            assertEquals(1f, AppFilter.parse("""<scale factor="$factor"/>""").scale, factor)
        }
        assertEquals(0.75f, AppFilter.parse("""<scale factor=" 0,75 "/>""").scale)
        assertEquals(2f, AppFilter.parse("""<scale factor="2"/>""").scale)
    }

    @Test fun bareImgAndStrayQuotes() {
        val f = AppFilter.parse(
            """
            <iconback img="back0" img2="back2" img1="back1"/>
            <iconmask img="mask"/>
            <item component="ComponentInfo{a.b/a.b.C}" drawable="abc"" />
            <item " component="ComponentInfo{d.e/d.e.F}" drawable="def"/>
            """,
        )
        assertEquals(listOf("back0", "back1", "back2"), f.backImages)
        assertEquals("mask", f.mask)
        assertEquals("abc", f.drawableFor("a.b/a.b.C"))
        assertEquals("def", f.drawableFor("d.e/d.e.F"))
    }

    @Test(timeout = 10_000)
    fun hostileInputParsesInLinearTime() {
        val size = 2 shl 20
        val inputs = listOf(
            "<item component=\"ComponentInfo{a.b/a.b.C}\" drawable=\"" + "&".repeat(size) + ";\"/>",
            "<item" + " a=\"\"".repeat(size / 5) + ">",
            "<item a='" + "&#".repeat(size / 2),
            "<i a=\"x\"/".repeat(size / 9),
            "<!--".repeat(size / 4),
            "<".repeat(size),
        )
        AppFilter.parse(inputs.first().take(1000)) // warm up
        for (xml in inputs) {
            val start = System.nanoTime()
            AppFilter.parse(xml)
            val ms = (System.nanoTime() - start) / 1e6
            // linear input stays far under this on a busy CI machine; a quadratic scan of this size takes many seconds
            assertTrue(ms < 1000, "${xml.take(20)}...: $ms ms")
        }
    }
}
