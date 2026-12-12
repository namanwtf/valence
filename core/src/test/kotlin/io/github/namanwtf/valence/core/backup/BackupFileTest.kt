package io.github.namanwtf.valence.core.backup

import io.github.namanwtf.valence.core.AppItem
import io.github.namanwtf.valence.core.AppKey
import io.github.namanwtf.valence.core.HomeDoc
import io.github.namanwtf.valence.core.HomeEdits
import io.github.namanwtf.valence.core.HomeJson
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.app
import io.github.namanwtf.valence.core.assertConsistent
import io.github.namanwtf.valence.core.counter
import io.github.namanwtf.valence.core.encodeHomeDoc
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupFileTest {
    private val edits = HomeEdits(counter())

    private val home: HomeDoc = run {
        var d = HomeDoc()
        for (n in 1..5) d = edits.addApp(d, ScreenClass.COVER, app(n))
        d = edits.addApp(d, ScreenClass.INNER, app(9))
        d
    }

    private val settings = BackupSettings(
        iconShape = "SQUIRCLE",
        themedIcons = true,
        showLabels = false,
        iconSizePercent = 110,
        iconPack = "com.example.pack",
        hiddenApps = listOf("com.example.app7/.Main#0", "com.example.app8/.Main#10"),
        swipeDownForNotifications = false,
        searchAtBottom = true,
        nowPage = false,
        appNames = mapOf("com.example.app7/.Main#0" to "Mail"),
        iconChoices = mapOf("com.example.app7/.Main#0" to "com.example.pack/mail_alt"),
    )

    private fun ok(read: BackupRead): Backup = assertIs<BackupRead.Ok>(read).backup

    private fun decode(text: String) = BackupFile.decode(text.encodeToByteArray(), counter())

    @Test fun roundTrip() {
        val text = BackupFile.encode(home, settings, created = "2026-12-12")
        val back = ok(decode(text))
        assertEquals(home, back.home)
        assertEquals(settings, back.settings)
        assertEquals("2026-12-12", back.created)
        assertConsistent(back.home)
        // and again, through a stream
        assertEquals(back, ok(BackupFile.read(ByteArrayInputStream(text.encodeToByteArray()), counter())))
    }

    @Test fun theFileIsVersionedAndHoldsTheHomeDocumentAsSaved() {
        val obj = HomeJson.parseToJsonElement(BackupFile.encode(home, settings, null)).jsonObject
        assertEquals(JsonPrimitive(1), obj["v"])
        assertEquals(HomeJson.parseToJsonElement(encodeHomeDoc(home)), obj["home"])
        assertNull(obj["created"])
    }

    @Test fun noneAsAnIconPackSurvives() {
        val back = ok(decode(BackupFile.encode(home, BackupSettings(iconPack = ""), null)))
        assertEquals("", back.settings.iconPack)
        assertNull(back.settings.iconShape, "a setting not in the file stays unset, so restoring keeps the current one")
    }

    @Test fun unknownFieldsAreIgnored() {
        val obj = HomeJson.parseToJsonElement(BackupFile.encode(home, settings, "2026-12-12")).jsonObject
        val settingsObj = obj.getValue("settings").jsonObject
        val extended = JsonObject(
            obj + mapOf(
                "wallpaper" to JsonPrimitive("blue"),
                "settings" to JsonObject(settingsObj + ("gridDensity" to JsonPrimitive(3))),
            ),
        )
        assertEquals(ok(decode(obj.toString())), ok(decode(extended.toString())))
    }

    @Test fun aSettingOfTheWrongTypeCostsOnlyItself() {
        val text = """{"v":1,"home":${encodeHomeDoc(home)},"settings":{"themedIcons":"yes","showLabels":false,"iconSizePercent":"big","hiddenApps":["a#0",3,null]}}"""
        val s = ok(decode(text)).settings
        assertNull(s.themedIcons)
        assertNull(s.iconSizePercent)
        assertEquals(false, s.showLabels)
        assertEquals(listOf("a#0"), s.hiddenApps)
        assertEquals(BackupSettings(), ok(decode("""{"v":1,"home":${encodeHomeDoc(home)},"settings":[1,2]}""")).settings)
        // a map with an entry of the wrong type keeps the rest
        val m = ok(decode("""{"v":1,"home":${encodeHomeDoc(home)},"settings":{"iconChoices":{"a#0":"p.q/x","b#0":3}}}""")).settings
        assertEquals(mapOf("a#0" to "p.q/x"), m.iconChoices)
    }

    @Test fun theLayoutIsRepairedOnTheWayIn() {
        // two apps in the same cell, and a dock entry pointing at nothing
        val broken = """{"v":1,"home":{"v":1,"items":{
            "a":{"type":"app","id":"a","app":{"component":"com.example.app1/.Main"}},
            "b":{"type":"app","id":"b","app":{"component":"com.example.app2/.Main"}}},
          "screens":{"COVER":{"grid":{"columns":4,"rows":6},"dockSlots":4,"pages":1,
            "placed":[{"itemId":"a","cell":{"page":0,"col":0,"row":0}},{"itemId":"b","cell":{"page":0,"col":0,"row":0}}],
            "dock":["gone",null,null,null]}}}}"""
        val restored = ok(decode(broken)).home
        assertConsistent(restored)
        assertEquals(setOf("a", "b"), restored.items.keys)
    }

    @Test fun appsThatAreNotInstalledStayInTheLayout() {
        // the backup does not know or care which apps this phone has: every item comes back
        val withWork = edits.addApp(home, ScreenClass.COVER, AppKey("org.not.installed/.Main", 10))
        val back = ok(decode(BackupFile.encode(withWork, settings, null))).home
        assertTrue(back.items.values.any { it is AppItem && it.app.packageName == "org.not.installed" })
    }

    @Test fun malformedFilesAreRefused() {
        val notBackups = listOf(
            "",
            "not json",
            "[1,2,3]",
            "\"v\"",
            "{}",
            """{"v":1}""",
            """{"v":"1","home":${encodeHomeDoc(home)}}""",
            """{"v":1.5,"home":${encodeHomeDoc(home)}}""",
            """{"v":0,"home":${encodeHomeDoc(home)}}""",
            """{"v":1,"home":[]}""",
            """{"v":1,"home":"${encodeHomeDoc(home).replace("\"", "\\\"")}"}""",
            """{"v":1,"kind":"something-else","home":${encodeHomeDoc(home)}}""",
            BackupFile.encode(home, settings, null).dropLast(5),
        )
        for (text in notBackups) assertEquals(BackupRead.NotABackup, decode(text), text.take(60))
        // not UTF-8
        assertEquals(BackupRead.NotABackup, BackupFile.decode(byteArrayOf(0x7b, 0xff.toByte(), 0xfe.toByte(), 0x7d)))
    }

    @Test fun aByteOrderMarkIsAllowed() {
        ok(decode("﻿" + BackupFile.encode(home, settings, null)))
    }

    @Test fun aFutureVersionIsRefusedNotHalfRead() {
        val future = """{"v":2,"home":{"completely":"different"},"settings":{"iconShape":"HEXAGON"}}"""
        assertEquals(BackupRead.NewerVersion(2), decode(future))
        assertEquals(BackupRead.NewerVersion(40), decode("""{"v":40}"""))
    }

    @Test fun anOversizedFileIsRefusedWithoutReadingItAll() {
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int = if (served++ < Long.MAX_VALUE) ' '.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(' '.code.toByte(), off, off + len)
                served += len
                return len
            }
        }
        assertEquals(BackupRead.TooLarge, BackupFile.read(endless))
        assertTrue(served <= BackupFile.MAX_BYTES + 1, "read $served bytes")

        // padded past the limit with whitespace, still valid JSON
        val padded = BackupFile.encode(home, settings, null) + " ".repeat(BackupFile.MAX_BYTES)
        assertEquals(BackupRead.TooLarge, BackupFile.read(ByteArrayInputStream(padded.encodeToByteArray())))
        assertEquals(BackupRead.TooLarge, BackupFile.decode(padded.encodeToByteArray()))
    }

    @Test fun aFileOfExactlyTheLimitIsRead() {
        val text = BackupFile.encode(home, settings, null)
        val exact = text + " ".repeat(BackupFile.MAX_BYTES - text.encodeToByteArray().size)
        assertEquals(BackupFile.MAX_BYTES, exact.encodeToByteArray().size)
        ok(BackupFile.read(ByteArrayInputStream(exact.encodeToByteArray()), counter()))
    }

    @Test fun readCappedStopsJustPastTheCap() {
        assertEquals(3, BackupFile.readCapped(ByteArrayInputStream(ByteArray(3)), 3)?.size)
        assertNull(BackupFile.readCapped(ByteArrayInputStream(ByteArray(4)), 3))
        assertEquals(0, BackupFile.readCapped(ByteArrayInputStream(ByteArray(0)), 3)?.size)
    }
}
