package io.github.namanwtf.valence.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SerializationTest {
    private val cover = ScreenClass.COVER
    private val inner = ScreenClass.INNER

    /** A file as this version writes it. */
    private val current = """
        {"v":1,"linked":false,
         "items":{
          "a":{"type":"app","id":"a","app":{"component":"com.example.app1/.Main","user":0}},
          "f":{"type":"folder","id":"f","title":"Work","apps":[{"component":"com.example.app2/.Main","user":0},{"component":"com.example.app3/.Main","user":10}]},
          "s":{"type":"shortcut","id":"s","packageName":"com.example.app1","shortcutId":"compose","user":0,"label":"Compose"},
          "w":{"type":"widget","id":"w","appWidgetId":7,"provider":"com.example.app1/.Clock","user":0,"spans":{"COVER":{"cols":4,"rows":2}}}},
         "screens":{
          "COVER":{"grid":{"columns":4,"rows":6},"dockSlots":4,"pages":1,
           "placed":[{"itemId":"w","cell":{"page":0,"col":0,"row":0},"span":{"cols":4,"rows":2}},{"itemId":"f","cell":{"page":0,"col":0,"row":2},"span":{"cols":1,"rows":1}}],
           "dock":["a",null,"s",null]},
          "INNER":{"grid":{"columns":4,"rows":5},"dockSlots":6,"pages":2,"placed":[],"dock":[null,null,null,null,null,null]}}}
    """

    private val expected = HomeDoc(
        items = mapOf(
            "a" to AppItem("a", AppKey("com.example.app1/.Main")),
            "f" to FolderItem("f", "Work", listOf(AppKey("com.example.app2/.Main"), AppKey("com.example.app3/.Main", 10))),
            "s" to ShortcutItem("s", "com.example.app1", "compose", label = "Compose"),
            "w" to WidgetItem("w", 7, "com.example.app1/.Clock", spans = mapOf(cover to Span(4, 2))),
        ),
        screens = mapOf(
            cover to ScreenLayout(
                Grid(4, 6), dockSlots = 4,
                placed = listOf(Placed("w", Cell(0, 0, 0), Span(4, 2)), Placed("f", Cell(0, 0, 2))),
                dock = listOf("a", null, "s", null),
            ),
            inner to Defaults.screen(inner),
        ),
    )

    @Test fun readsTheCurrentFormat() {
        val d = assertNotNull(decodeHomeDoc(current))
        assertEquals(expected, d)
        assertEquals(emptyList(), GridEngine.problems(d))
        assertEquals(d, decodeHomeDoc(encodeHomeDoc(d)))
    }

    @Test fun writesTheCurrentFormat() {
        assertEquals(HomeJson.parseToJsonElement(current), HomeJson.parseToJsonElement(encodeHomeDoc(expected)))
    }

    @Test fun roundTripOfEdits() {
        val edits = HomeEdits(counter())
        var d = HomeDoc()
        d = edits.addApp(d, cover, app(1))
        d = edits.addWidget(d, cover, 3, "a/.W", 0, Span(2, 1), null)
        d = edits.toDock(d, cover, d.screen(cover).placed.first().itemId, 2)!!
        assertEquals(d, decodeHomeDoc(encodeHomeDoc(d)))
    }

    @Test fun versionIsAlwaysWritten() {
        assertTrue("\"v\":1" in Json.encodeToString(HomeDoc.serializer(), HomeDoc()), "even without encodeDefaults")
        assertTrue("\"v\":1" in encodeHomeDoc(HomeDoc()))
    }

    @Test fun unknownFieldsAreIgnored() {
        val newer = current
            .replace("{\"v\":1,", "{\"v\":1,\"theme\":\"dusk\",")
            .replace("\"id\":\"a\",", "\"id\":\"a\",\"badge\":true,")
            .replace("\"pages\":1,", "\"pages\":1,\"wallpaper\":{\"tint\":3},")
            .replace("{\"cols\":4,\"rows\":2}", "{\"cols\":4,\"rows\":2,\"depth\":1}")
        assertEquals(expected, decodeHomeDoc(newer))
    }

    @Test fun unknownItemTypesAreKeptAndWrittenBack() {
        val stack = """{"type":"stack","id":"x","widgets":[7,8],"style":{"round":true}}"""
        val broken = """{"type":"app","id":"b","app":"not an app key"}"""
        val newer = current
            .replace("\"items\":{", "\"items\":{\"x\":$stack,\"b\":$broken,")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"x\",\"cell\":{\"page\":0,\"col\":3,\"row\":2},\"span\":{\"cols\":1,\"rows\":1}},{")
            .replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",\"b\",\"s\",null]")
        val d = assertNotNull(decodeHomeDoc(newer))
        assertEquals(UnknownItem("x", HomeJson.parseToJsonElement(stack).jsonObject), d.items["x"])
        assertIs<UnknownItem>(d.items["b"])
        assertEquals(expected.items, d.items - "x" - "b")
        assertEquals(emptyList(), GridEngine.problems(d))

        val written = HomeJson.parseToJsonElement(encodeHomeDoc(d)).jsonObject["items"]!!.jsonObject
        assertEquals(HomeJson.parseToJsonElement(stack), written["x"])
        assertEquals(HomeJson.parseToJsonElement(broken), written["b"])
        // an edit elsewhere keeps the unknown item and its place
        val edited = HomeEdits(counter()).addApp(d, cover, app(9))
        assertEquals(d.items["x"], edited.items["x"])
        assertEquals(Cell(0, 3, 2), edited.screen(cover).find("x")!!.cell)
    }

    @Test fun unknownScreenClassesAreIgnored() {
        val newer = current
            .replace("\"screens\":{", "\"screens\":{\"FLIP\":{\"shape\":\"round\"},")
            .replace("\"spans\":{", "\"spans\":{\"FLIP\":{\"cols\":1},")
        assertEquals(expected, decodeHomeDoc(newer))
    }

    @Test fun badSizesAreRepairedNotThrown() {
        val short = current.replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\"]")
        assertEquals(listOf("a", null, null, null), decodeHomeDoc(short)!!.screen(cover).dock)

        val long = current.replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",null,null,null,\"s\"]")
        assertEquals(listOf("a", "s", null, null), decodeHomeDoc(long)!!.screen(cover).dock, "extra entries take the free slots")

        val few = current.replace("\"dockSlots\":4", "\"dockSlots\":1")
        val repaired = decodeHomeDoc(few)!!.screen(cover)
        assertEquals(listOf("a"), repaired.dock)
        assertNotNull(repaired.find("s"), "a dock item with no slot left goes onto the pages")
        assertEquals(emptyList(), GridEngine.problems(repaired))

        val wild = current
            .replace("\"dockSlots\":6", "\"dockSlots\":15")
            .replace("{\"columns\":4,\"rows\":5}", "{\"columns\":40,\"rows\":1}")
            .replace("\"pages\":2", "\"pages\":0")
            .replace("\"span\":{\"cols\":1,\"rows\":1}", "\"span\":{\"cols\":0,\"rows\":-2}")
        val d = assertNotNull(decodeHomeDoc(wild))
        assertEquals(ScreenLayout(Grid(12, 2), dockSlots = 9), d.screen(inner))
        assertEquals(Span(), d.screen(cover).find("f")!!.span)
    }

    @Test fun whatIsNotADocumentIsNull() {
        assertNull(decodeHomeDoc("not json"))
        assertNull(decodeHomeDoc("{\"items\":3}"))
        assertNull(decodeHomeDoc("{\"items\":{\"a\":\"app\"}}"))
    }

    @Test fun anotherJsonConfigurationReadsTheSameFiles() {
        // the configuration the app's layout store used before HomeJson
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val d = json.decodeFromString(HomeDoc.serializer(), current)
        assertEquals(expected, d)
        assertEquals(d, json.decodeFromString(HomeDoc.serializer(), json.encodeToString(HomeDoc.serializer(), d)))
        assertIs<JsonObject>(json.parseToJsonElement(json.encodeToString(HomeDoc.serializer(), d)))
    }
}
