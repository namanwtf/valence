package io.github.namanwtf.valence.core.iconpack

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PackIconsTest {
    private val dressed = AppFilter.parse(
        """
        <resources>
            <iconback img1="back_a" img2="back_b" img3="back_c"/>
            <iconmask img1="mask"/>
            <iconupon img1="upon"/>
            <scale factor="0.75"/>
            <item component="ComponentInfo{com.mail/com.mail.Inbox}" drawable="mail"/>
            <item component="ComponentInfo{com.missing/com.missing.Main}" drawable="not_in_pack"/>
            <item component="ComponentInfo{com.cal/com.cal.Month}" drawable="calendar_plain"/>
            <calendar component="ComponentInfo{com.cal/com.cal.Month}" prefix="cal_"/>
        </resources>
        """,
    )
    private val plain = AppFilter.parse(
        """<resources><item component="ComponentInfo{com.mail/com.mail.Inbox}" drawable="mail"/></resources>""",
    )
    private val inPack = setOf("back_a", "back_b", "back_c", "mask", "upon", "mail", "calendar_plain", "cal_7")

    @Test fun anAppThePackDrawsGetsItsDrawable() {
        assertEquals(PackIcon.Drawn("mail"), PackIcons.resolve(dressed, "com.mail/com.mail.Inbox", 1, inPack::contains))
        assertEquals(PackIcon.Drawn("mail"), PackIcons.resolve(plain, "com.mail/.Inbox", 1, inPack::contains))
    }

    @Test fun calendarIconsFollowTheDayAndFallBackToTheirPlainEntry() {
        assertEquals(PackIcon.Drawn("cal_7"), PackIcons.resolve(dressed, "com.cal/com.cal.Month", 7, inPack::contains))
        // the pack has no drawable for the 8th: the app's own entry
        assertEquals(PackIcon.Drawn("calendar_plain"), PackIcons.resolve(dressed, "com.cal/com.cal.Month", 8, inPack::contains))
        // a day out of range is not a calendar day
        assertEquals(PackIcon.Drawn("calendar_plain"), PackIcons.resolve(dressed, "com.cal/com.cal.Month", 0, inPack::contains))
    }

    @Test fun anAppThePackDoesNotDrawIsDressedWithThePackRules() {
        val icon = PackIcons.resolve(dressed, "org.other/org.other.Main", 1, inPack::contains)
        assertTrue(icon is PackIcon.Dressed, "$icon")
        assertTrue(icon.back in listOf("back_a", "back_b", "back_c"))
        assertEquals("mask", icon.mask)
        assertEquals("upon", icon.upon)
        assertEquals(0.75f, icon.scale)
    }

    @Test fun aDrawableThePackLacksIsPassedOver() {
        val icon = PackIcons.resolve(dressed, "com.missing/com.missing.Main", 1, inPack::contains)
        assertTrue(icon is PackIcon.Dressed, "$icon")
    }

    @Test fun withoutRulesAnAppThePackDoesNotDrawKeepsItsOwnIcon() {
        assertEquals(PackIcon.None, PackIcons.resolve(plain, "org.other/org.other.Main", 1, inPack::contains))
        // rules whose images the pack does not have count as no rules
        assertEquals(PackIcon.None, PackIcons.resolve(dressed, "org.other/org.other.Main", 1) { false })
        assertEquals(PackIcon.None, PackIcons.resolve(AppFilter.parse(""), "org.other/org.other.Main", 1) { true })
    }

    @Test fun onlyTheImagesThePackHasAreUsed() {
        val icon = PackIcons.resolve(dressed, "org.other/org.other.Main", 1, setOf("back_b", "upon")::contains)
        assertEquals(PackIcon.Dressed(back = "back_b", mask = null, upon = "upon", scale = 0.75f), icon)
    }

    @Test fun eachAppAlwaysGetsTheSameBackground() {
        val components = (1..200).map { "com.app$it/com.app$it.Main" }
        val first = components.map { PackIcons.pick(it, 3) }
        assertEquals(first, components.map { PackIcons.pick(it, 3) })
        assertEquals(setOf(0, 1, 2), first.toSet(), "spread over every background")
        assertEquals(PackIcons.pick("com.a/com.a.Main", 3), PackIcons.pick("com.a/.Main", 3))
        assertEquals(0, PackIcons.pick("anything", 1))
    }

    @Test fun theAppIconIsCentredAtTheScale() {
        assertContentEquals(intArrayOf(12, 12, 84, 84), PackIcons.scaledBounds(96, 0.75f))
        assertContentEquals(intArrayOf(0, 0, 96, 96), PackIcons.scaledBounds(96, 1f))
        // larger than the background is drawn at the background's size, never outside it
        assertContentEquals(intArrayOf(0, 0, 96, 96), PackIcons.scaledBounds(96, 2f))
        val tiny = PackIcons.scaledBounds(4, 0.1f)
        assertTrue(tiny[2] > tiny[0], "never empty")
    }

    @Test fun elementsFromAnotherParserGiveTheSameModel() {
        val elements = sequenceOf(
            "resources" to emptyMap(),
            "ITEM" to mapOf("Component" to "ComponentInfo{com.mail/com.mail.Inbox}", "drawable" to "mail"),
            "item" to mapOf("component" to "not a component", "drawable" to "bad"),
            "iconback" to mapOf("img2" to "b2", "img1" to "b1"),
            "scale" to mapOf("factor" to "0.9"),
        )
        val f = AppFilter.fromElements(elements)
        assertEquals(mapOf("com.mail/com.mail.Inbox" to "mail"), f.drawables)
        assertEquals(listOf("b1", "b2"), f.backImages)
        assertEquals(0.9f, f.scale)
    }
}
