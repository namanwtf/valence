package io.github.namanwtf.valence.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

    @Test fun unknownScreenClassesAreKeptAndWrittenBack() {
        val wide = """{"grid":{"columns":8,"rows":4},"hinge":"none"}"""
        val newer = current
            .replace("\"screens\":{", "\"screens\":{\"WIDE\":$wide,")
            .replace("\"spans\":{", "\"spans\":{\"WIDE\":{\"cols\":6,\"rows\":2},")
        val d = assertNotNull(loadHomeDoc(newer))
        assertEquals(mapOf("WIDE" to HomeJson.parseToJsonElement(wide)), d.unknownScreens)
        assertEquals(expected.screens, d.screens)
        val widget = d.items["w"] as WidgetItem
        assertEquals(mapOf(cover to Span(4, 2)), widget.spans)
        assertEquals(HomeJson.parseToJsonElement(newer), HomeJson.parseToJsonElement(encodeHomeDoc(d)))
        // an edit keeps them
        val resized = HomeEdits(counter()).resizeWidget(d, cover, "w", Span(3, 2))!!
        assertEquals(d.unknownScreens, resized.unknownScreens)
        assertEquals(widget.unknownSpans, (resized.items["w"] as WidgetItem).unknownSpans)
    }

    @Test fun anUnknownItemTakesTheIdOfItsKey() {
        val newer = current
            .replace("\"items\":{", "\"items\":{\"x\":{\"type\":\"stack\"},")
            .replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",\"x\",\"s\",null]")
        val d = assertNotNull(loadHomeDoc(newer))
        assertEquals(UnknownItem("x", JsonObject(mapOf("type" to JsonPrimitive("stack")))), d.items["x"])
        assertEquals("{\"type\":\"stack\"}", HomeJson.parseToJsonElement(encodeHomeDoc(d)).jsonObject["items"]!!.jsonObject["x"].toString())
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

    @Test fun whatIsNotAJsonObjectIsNull() {
        for (text in listOf("not json", "", "[1,2]", "3", "\"home\"", "{\"items\":")) assertNull(decodeHomeDoc(text), text)
        assertEquals(HomeDoc(), decodeHomeDoc("{}"))
        assertEquals(HomeDoc(), decodeHomeDoc("{\"items\":3,\"linked\":\"yes\",\"v\":[]}"))
    }

    @Test fun oneBadEntryCostsOnlyItself() {
        val bad = current
            .replace("\"INNER\":{\"grid\":{\"columns\":4,\"rows\":5},\"dockSlots\":6,\"pages\":2,\"placed\":[],\"dock\":[null,null,null,null,null,null]}", "\"INNER\":5")
            .replace("\"items\":{", "\"items\":{\"junk\":\"app\",\"more\":[1],")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"a\"},{\"itemId\":7,\"cell\":{}},{")
            .replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",{\"id\":1},\"s\",3]")
        val read = assertNotNull(decodeHomeDoc(bad))
        assertEquals(expected.items, read.items)
        assertEquals(Placed("a", Cell(0, -1, -1)), read.screen(cover).placed.first(), "an id without a cell is kept, outside the grid")
        assertEquals(expected, loadHomeDoc(bad), "a's dock slot comes before a place found again")

        val badFields = current.replace("{\"columns\":4,\"rows\":6}", "\"big\"").replace("\"dockSlots\":4,\"pages\":1,", "\"dockSlots\":\"four\",\"pages\":null,")
        assertEquals(expected, decodeHomeDoc(badFields), "the cover's defaults")
    }

    @Test fun hugeSpansAreClampedOnRead() {
        val huge = current.replace("\"span\":{\"cols\":4,\"rows\":2}", "\"span\":{\"cols\":2147483647,\"rows\":2147483647}")
        assertEquals(Span(12, 12), decodeHomeDoc(huge)!!.screen(cover).find("w")!!.span)
        val d = assertNotNull(loadHomeDoc(huge, counter()))
        assertEquals(Placed("w", Cell(0, 0, 0), Span(4, 2)), d.screen(cover).find("w"), "placed again at its size for the cover")
    }

    @Test fun cellsAtTheEdgesOfIntAreRepaired() {
        for (n in listOf(Int.MAX_VALUE, Int.MIN_VALUE, Int.MAX_VALUE - 1)) {
            val far = current.replace("\"itemId\":\"f\",\"cell\":{\"page\":0,\"col\":0,\"row\":2}", "\"itemId\":\"f\",\"cell\":{\"page\":0,\"col\":$n,\"row\":$n}")
            assertTrue(GridEngine.problems(decodeHomeDoc(far)!!).any { "f is outside" in it }, "$n")
            val d = assertNotNull(loadHomeDoc(far, counter()))
            assertEquals(Cell(0, 0, 2), d.screen(cover).find("f")!!.cell, "$n")
        }
    }

    @Test fun itemsOfAnUnknownScreenClassAreKept() {
        val newer = current
            .replace("\"items\":{", "\"items\":{\"z\":{\"type\":\"app\",\"id\":\"z\",\"app\":{\"component\":\"com.example.z/.Main\"}},")
            .replace("\"screens\":{", "\"screens\":{\"WIDE\":{\"placed\":[{\"itemId\":\"z\"}]},")
        val d = assertNotNull(loadHomeDoc(newer))
        assertNotNull(d.items["z"], "only the WIDE layout shows it")
        assertNotNull(HomeEdits(counter()).addApp(d, cover, app(9)).items["z"])
    }

    @Test fun anotherJsonConfigurationReadsTheSameFiles() {
        // the configuration the app's layout store used before HomeJson
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val d = json.decodeFromString(HomeDoc.serializer(), current)
        assertEquals(expected, d)
        assertEquals(d, json.decodeFromString(HomeDoc.serializer(), json.encodeToString(HomeDoc.serializer(), d)))
        assertIs<JsonObject>(json.parseToJsonElement(json.encodeToString(HomeDoc.serializer(), d)))
    }

    /** Loads [text], which must come out repaired: consistent, and as [check] wants it. */
    private fun loadsRepaired(text: String, check: (HomeDoc) -> Unit = {}) {
        assertTrue(GridEngine.problems(assertNotNull(decodeHomeDoc(text))).isNotEmpty(), "the file is broken as written")
        val d = assertNotNull(loadHomeDoc(text, counter()))
        assertEquals(emptyList(), GridEngine.problems(d))
        check(d)
    }

    @Test fun loadingRepairsAFolderOfOne() = loadsRepaired(
        current.replace(",{\"component\":\"com.example.app3/.Main\",\"user\":10}]", "]"),
    ) { d ->
        assertTrue(d.items.values.none { it is FolderItem })
        val app = d.items.values.single { it is AppItem && it.app == AppKey("com.example.app2/.Main") }
        assertEquals(Cell(0, 0, 2), d.screen(cover).find(app.id)!!.cell, "in the folder's place")
    }

    @Test fun loadingRepairsAnEmptyFolder() = loadsRepaired(current.replace("{\"component\":\"com.example.app2/.Main\",\"user\":0},{\"component\":\"com.example.app3/.Main\",\"user\":10}", "")) { d ->
        assertNull(d.items["f"])
        assertNull(d.screen(cover).find("f"))
    }

    @Test fun loadingRepairsAGridTooWide() = loadsRepaired(
        current.replace("{\"columns\":4,\"rows\":6}", "{\"columns\":14,\"rows\":6}")
            .replace("\"itemId\":\"f\",\"cell\":{\"page\":0,\"col\":0,\"row\":2}", "\"itemId\":\"f\",\"cell\":{\"page\":0,\"col\":13,\"row\":2}"),
    ) { d ->
        assertEquals(Grid(12, 6), d.screen(cover).grid)
        assertEquals(Cell(0, 4, 0), d.screen(cover).find("f")!!.cell, "placed again at the first free cell of its page")
        assertEquals(Cell(0, 0, 0), d.screen(cover).find("w")!!.cell)
    }

    @Test fun loadingMovesAWidgetOutOfTheDock() = loadsRepaired(
        current.replace("{\"itemId\":\"w\",\"cell\":{\"page\":0,\"col\":0,\"row\":0},\"span\":{\"cols\":4,\"rows\":2}},", "")
            .replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",null,\"s\",\"w\"]"),
    ) { d ->
        assertEquals(listOf("a", null, "s", null), d.screen(cover).dock)
        assertEquals(Placed("w", Cell(0, 0, 0), Span(4, 2)), d.screen(cover).find("w"))
    }

    @Test fun loadingDropsUnknownIds() = loadsRepaired(
        current.replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",\"ghost\",\"s\",\"a\"]")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"nobody\",\"cell\":{\"page\":0,\"col\":3,\"row\":5}},{"),
    ) { d ->
        assertEquals(listOf("a", null, "s", null), d.screen(cover).dock)
        assertNull(d.screen(cover).find("nobody"))
    }

    @Test fun loadingCapsAHugePageCount() {
        val huge = current.replace("\"pages\":1,", "\"pages\":2000000000,")
            .replace("\"itemId\":\"f\",\"cell\":{\"page\":0,", "\"itemId\":\"f\",\"cell\":{\"page\":1999999999,")
        val started = System.nanoTime()
        assertEquals(emptyList(), GridEngine.problems(decodeHomeDoc(huge)!!), "valid as written, and quick to check")
        val d = assertNotNull(loadHomeDoc(huge, counter()))
        assertTrue(System.nanoTime() - started < 1_000_000_000, "took ${(System.nanoTime() - started) / 1_000_000} ms")
        assertEquals(2, d.screen(cover).pages)
        assertEquals(Cell(1, 0, 2), d.screen(cover).find("f")!!.cell)
        assertEquals(emptyList(), GridEngine.problems(d))
    }

    @Test fun loadingSeparatesOverlappingItems() = loadsRepaired(
        current.replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",null,null,null]")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"s\",\"cell\":{\"page\":0,\"col\":1,\"row\":1}},{"),
    ) { d ->
        assertEquals(Placed("w", Cell(0, 0, 0), Span(4, 2)), d.screen(cover).find("w"), "the first in reading order keeps its place")
        assertEquals(Cell(0, 1, 2), d.screen(cover).find("s")!!.cell)
    }

    @Test fun onlyWhatIsNotAJsonObjectFailsToLoad() {
        assertNull(loadHomeDoc("[]"))
        assertEquals(HomeDoc(), loadHomeDoc("{\"items\":3}"))
        assertEquals(expected, loadHomeDoc(current))
    }

    @Test fun loadingRelinksLayoutsThatDiffer() {
        val linked = current
            .replace("{\"v\":1,\"linked\":false,", "{\"v\":1,\"linked\":true,")
            .replace("\"placed\":[],", "\"placed\":[{\"itemId\":\"z\",\"cell\":{\"page\":0,\"col\":0,\"row\":0}}],")
            .replace("\"items\":{", "\"items\":{\"z\":{\"type\":\"app\",\"id\":\"z\",\"app\":{\"component\":\"com.example.z/.Main\"}},")
        val d = assertNotNull(loadHomeDoc(linked, counter()))
        assertNotNull(d.screen(cover).find("z"), "the inner screen's own app is added to the cover")
        assertEquals(d.screen(cover).itemIds(), d.screen(inner).itemIds())
        assertEquals(emptyList(), GridEngine.problems(d))
        assertNotNull(HomeEdits(counter()).addApp(d, cover, app(9)).items["z"], "the next edit keeps it")
    }

    @Test fun loadingKeepsTheFirstWidgetOfAnAppWidgetId() = loadsRepaired(
        current
            .replace("\"items\":{", "\"items\":{\"w2\":{\"type\":\"widget\",\"id\":\"w2\",\"appWidgetId\":7,\"provider\":\"com.example.app1/.Clock\"},")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"w2\",\"cell\":{\"page\":0,\"col\":0,\"row\":4},\"span\":{\"cols\":2,\"rows\":2}},{"),
    ) { d ->
        assertNull(d.items["w2"])
        assertNotNull(d.screen(cover).find("w"))
    }

    @Test fun anEntryWithoutACellIsPlacedAgainNotLost() {
        val noCell = current.replace(
            "{\"itemId\":\"f\",\"cell\":{\"page\":0,\"col\":0,\"row\":2},\"span\":{\"cols\":1,\"rows\":1}}",
            "{\"itemId\":\"f\",\"cell\":\"here\"}",
        )
        val d = assertNotNull(loadHomeDoc(noCell, counter()))
        assertEquals(expected.items["f"], d.items["f"])
        assertEquals(Cell(0, 0, 2), d.screen(cover).find("f")!!.cell)
        assertEquals(emptyList(), GridEngine.problems(d))
    }

    @Test fun relinkingFillsTheCoversLastPage() {
        val apps = (0 until 10).joinToString("") { "\"z$it\":{\"type\":\"app\",\"id\":\"z$it\",\"app\":{\"component\":\"com.example.z$it/.Main\"}}," }
        val placed = (0 until 10).joinToString(",") { "{\"itemId\":\"z$it\",\"cell\":{\"page\":0,\"col\":${it % 4},\"row\":${it / 4}}}" }
        val linked = current
            .replace("{\"v\":1,\"linked\":false,", "{\"v\":1,\"linked\":true,")
            .replace("\"items\":{", "\"items\":{$apps")
            .replace("\"placed\":[],", "\"placed\":[$placed],")
        val d = assertNotNull(loadHomeDoc(linked, counter()))
        assertEquals(1, d.screen(cover).pages, "ten more apps fit the cover's one page")
        assertEquals(d.screen(cover).itemIds(), d.screen(inner).itemIds())
        assertEquals(emptyList(), GridEngine.problems(d))
    }

    @Test fun numbersOfUnknownPartsKeepTheirExactText() {
        val numbers = "\"ratio\":1.50,\"big\":123456789012345678901234567890,\"tiny\":1e-400,\"flag\":true,\"none\":null"
        val newer = current
            .replace("\"items\":{", "\"items\":{\"x\":{\"type\":\"stack\",\"id\":\"x\",$numbers},")
            .replace("\"screens\":{", "\"screens\":{\"WIDE\":{$numbers},")
            .replace("\"spans\":{", "\"spans\":{\"WIDE\":{$numbers},")
            .replace("\"dock\":[\"a\",null,\"s\",null]", "\"dock\":[\"a\",\"x\",\"s\",null]")
        val written = encodeHomeDoc(assertNotNull(loadHomeDoc(newer)))
        assertEquals(3, Regex(Regex.escape(numbers)).findAll(written).count(), written)
    }

    @Test fun aWidgetIsKeptAtASizeThatSurvivesAWriteAndARead() {
        val edits = HomeEdits(counter())
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.w/.P", 0, Span(Int.MAX_VALUE, 20), null)
        val w = d.items.keys.single()
        assertEquals(Span(12, 12), (d.items[w] as WidgetItem).spans[cover])
        assertEquals(Span(4, 6), d.screen(cover).find(w)!!.span)
        assertEquals(d, decodeHomeDoc(encodeHomeDoc(d)))
        d = edits.resizeWidget(d, cover, w, Span(2, 2))!!
        assertEquals(d, decodeHomeDoc(encodeHomeDoc(d)))
    }

    @Test fun aWidgetStackRoundTrips() {
        val edits = HomeEdits(counter())
        var d = edits.addWidget(HomeDoc(), cover, 7, "com.a/.P", 0, Span(4, 2), null)
        d = edits.addWidget(d, cover, 8, "com.b/.P", 0, Span(2, 2), null)
        val ids = d.screen(cover).placed.map { it.itemId }
        d = edits.stackWidgets(d, cover, ids[0], ids[1])!!
        val stack = d.items.values.filterIsInstance<WidgetStackItem>().single()
        assertEquals(listOf(7, 8), stack.stack.appWidgetIds)
        assertConsistent(d)
        assertTrue("\"type\":\"widgetstack\"" in encodeHomeDoc(d))
        assertEquals(d, decodeHomeDoc(encodeHomeDoc(d)))
    }

    @Test fun aWidgetStackKeepsSpansOfUnknownScreenClasses() {
        val stackJson = """{"type":"widgetstack","id":"x","stack":{"widgets":[{"appWidgetId":71,"provider":"com.a/.P","user":0},{"appWidgetId":81,"provider":"com.b/.P","user":0}],"current":1},"spans":{"COVER":{"cols":4,"rows":2},"WIDE":{"cols":6,"rows":3}}}"""
        val newer = current
            .replace("\"items\":{", "\"items\":{\"x\":$stackJson,")
            .replace("\"placed\":[{", "\"placed\":[{\"itemId\":\"x\",\"cell\":{\"page\":0,\"col\":0,\"row\":4},\"span\":{\"cols\":4,\"rows\":2}},{")
        val d = assertNotNull(loadHomeDoc(newer))
        val stack = d.items["x"] as WidgetStackItem
        assertEquals(listOf(71, 81), stack.stack.appWidgetIds)
        assertEquals(1, stack.stack.current, "which widget is shown is kept")
        assertEquals(mapOf(cover to Span(4, 2)), stack.spans)
        assertEquals(mapOf("WIDE" to HomeJson.parseToJsonElement("{\"cols\":6,\"rows\":3}")), stack.unknownSpans)
        assertEquals(emptyList(), GridEngine.problems(d))
        assertTrue("\"WIDE\":{\"cols\":6,\"rows\":3}" in encodeHomeDoc(d), "the unknown screen's span is written back")
        assertEquals(HomeJson.parseToJsonElement(newer), HomeJson.parseToJsonElement(encodeHomeDoc(d)))
    }
}
