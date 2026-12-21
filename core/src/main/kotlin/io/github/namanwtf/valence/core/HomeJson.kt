package io.github.namanwtf.valence.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * The JSON of a saved [HomeDoc], shared by everything that reads or writes one. Files written by a newer version still load:
 * unknown keys are ignored, items of an unknown type become [UnknownItem]s, layouts and widget sizes of an unknown screen class
 * are kept aside ([HomeDoc.unknownScreens], [SpannedItem.unknownSpans]) and written back, and values out of range are clamped.
 * Defaults are written, so a file never depends on this version's defaults.
 */
val HomeJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeHomeDoc(doc: HomeDoc): String = HomeJson.encodeToString(HomeDoc.serializer(), doc)

/**
 * Reads a home document as it is written; null only when [text] is not a JSON object. A part that cannot be read is skipped
 * or takes its default (see [HomeDocSerializer]); the layouts are not checked or repaired: [loadHomeDoc] does that.
 */
fun decodeHomeDoc(text: String): HomeDoc? = try {
    HomeJson.decodeFromString(HomeDoc.serializer(), text)
} catch (e: IllegalArgumentException) { // SerializationException is one
    null
}

/**
 * Reads a saved home document and repairs what is broken in it ([HomeEdits.repair]), so one bad entry never costs the whole
 * home screen. Null only when [text] is not a JSON object. [newId] makes ids for the few items a repair creates.
 */
fun loadHomeDoc(text: String, newId: () -> String = { UUID.randomUUID().toString() }): HomeDoc? =
    decodeHomeDoc(text)?.let(HomeEdits(newId)::repair)?.takeIf { GridEngine.problems(it).isEmpty() }

/**
 * A document as written: its screen layouts are keyed by screen class name, and those of classes this version does not know go
 * to [HomeDoc.unknownScreens]. Read leniently, part by part, so that one bad entry costs only itself: an item that is not an
 * object is skipped (one of an unknown type is kept, see [ItemSerializer]) and takes the id of its key; a screen layout that
 * cannot be read takes the default one, a field of it that cannot be read its default (see [ScreenLayoutSerializer.read]); any
 * other field that cannot be read takes its default. JSON only.
 */
internal object HomeDocSerializer : KSerializer<HomeDoc> {
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    @SerialName("io.github.namanwtf.valence.core.HomeDoc")
    private class Surrogate(
        @EncodeDefault val v: Int = 1,
        val linked: Boolean = false,
        val items: Map<String, Item> = emptyMap(),
        val screens: JsonObject? = null,
    )

    override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

    override fun serialize(encoder: Encoder, value: HomeDoc) {
        val json = (encoder as? JsonEncoder ?: throw SerializationException("home documents are written as JSON only")).json
        val screens = value.screens.entries.associate { (c, l) -> c.name to json.encodeToJsonElement(ScreenLayout.serializer(), l) }
        encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.v, value.linked, value.items, JsonObject(screens + value.unknownScreens.mapValues { verbatim(it.value) })))
    }

    override fun deserialize(decoder: Decoder): HomeDoc {
        val input = decoder as? JsonDecoder ?: throw SerializationException("home documents are read from JSON only")
        val obj = input.decodeJsonElement() as? JsonObject ?: throw SerializationException("a home document is a JSON object")
        val v = (obj["v"] as? JsonPrimitive)?.intOrNull ?: 1
        val linked = (obj["linked"] as? JsonPrimitive)?.booleanOrNull ?: false
        val items = (obj["items"] as? JsonObject).orEmpty().mapNotNull { (key, e) ->
            val item = readOrNull { input.json.decodeFromJsonElement(ItemSerializer, e) } ?: return@mapNotNull null
            key to if (item is UnknownItem && item.id != key) item.copy(id = key) else item
        }.toMap()
        val screens = obj["screens"] as? JsonObject ?: return HomeDoc(v, linked, items)
        val known = ScreenClass.entries.mapNotNull { c ->
            screens[c.name]?.let { c to (ScreenLayoutSerializer.read(input.json, it, Defaults.screen(c)) ?: Defaults.screen(c)) }
        }
        return HomeDoc(v, linked, items, known.toMap(), screens.filterKeys { screenClassNamed(it) == null })
    }
}

private fun screenClassNamed(name: String): ScreenClass? = ScreenClass.entries.firstOrNull { it.name == name }

/**
 * [e] to be written exactly as it was read: kotlinx writes a number back through Long or Double (1.50 as 1.5, a big integer
 * rounded), so each number (any primitive that is not a string or null) is written as its literal text instead.
 */
@OptIn(ExperimentalSerializationApi::class)
private fun verbatim(e: JsonElement): JsonElement = when (e) {
    is JsonObject -> JsonObject(e.mapValues { verbatim(it.value) })
    is JsonArray -> JsonArray(e.map(::verbatim))
    is JsonNull -> e
    is JsonPrimitive -> if (e.isString) e else JsonUnquotedLiteral(e.content)
}

/** [read]'s value, or null when what it reads cannot be read. */
private inline fun <T> readOrNull(read: () -> T): T? = try {
    read()
} catch (e: IllegalArgumentException) { // SerializationException is one
    null
}

/**
 * Items as JSON objects with a "type" ("app", "shortcut", "folder", "widget", "widgetstack"), the same shape as kotlinx's polymorphic default.
 * An object of another type, or one that cannot be read, becomes an [UnknownItem] holding the object, which is written back as
 * it was. JSON only.
 */
internal object ItemSerializer : KSerializer<Item> {
    private const val TYPE = "type"
    private const val SPANS = "spans"
    private val known: Map<String, KSerializer<out Item>> =
        listOf(AppItem.serializer(), ShortcutItem.serializer(), FolderItem.serializer(), WidgetItem.serializer(), WidgetStackItem.serializer())
            .associateBy { it.descriptor.serialName }

    @OptIn(ExperimentalSerializationApi::class)
    override val descriptor: SerialDescriptor = SerialDescriptor("io.github.namanwtf.valence.core.Item", JsonObject.serializer().descriptor)

    override fun deserialize(decoder: Decoder): Item {
        val input = decoder as? JsonDecoder ?: throw SerializationException("home items are read from JSON only")
        val obj = input.decodeJsonElement() as? JsonObject ?: throw SerializationException("an item is not a JSON object")
        val serializer = known[(obj[TYPE] as? JsonPrimitive)?.contentOrNull]
        if (serializer != null) {
            try {
                val item = input.json.decodeFromJsonElement(serializer, JsonObject(obj - TYPE))
                if (item !is SpannedItem) return item
                val unknown = (obj[SPANS] as? JsonObject)?.filterKeys { screenClassNamed(it) == null }.orEmpty()
                return when (item) {
                    is WidgetItem -> item.copy(unknownSpans = unknown)
                    is WidgetStackItem -> item.copy(unknownSpans = unknown)
                }
            } catch (e: IllegalArgumentException) {
                // a known type with fields this version cannot read: kept as it is, like an unknown type
            }
        }
        return UnknownItem((obj["id"] as? JsonPrimitive)?.contentOrNull.orEmpty(), obj)
    }

    override fun serialize(encoder: Encoder, value: Item) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("home items are written as JSON only")
        val obj = when (value) {
            is AppItem -> tagged(output.json, AppItem.serializer(), value)
            is ShortcutItem -> tagged(output.json, ShortcutItem.serializer(), value)
            is FolderItem -> tagged(output.json, FolderItem.serializer(), value)
            is WidgetItem -> withUnknownSpans(tagged(output.json, WidgetItem.serializer(), value), value.unknownSpans)
            is WidgetStackItem -> withUnknownSpans(tagged(output.json, WidgetStackItem.serializer(), value), value.unknownSpans)
            is UnknownItem -> verbatim(value.json)
        }
        output.encodeJsonElement(obj)
    }

    private fun <T : Item> tagged(json: Json, serializer: KSerializer<T>, item: T): JsonObject =
        JsonObject(mapOf(TYPE to JsonPrimitive(serializer.descriptor.serialName)) + json.encodeToJsonElement(serializer, item).jsonObject)

    /** [o] with the spans of screen classes this version does not know ([unknownSpans]) folded back into its "spans", verbatim. */
    private fun withUnknownSpans(o: JsonObject, unknownSpans: Map<String, JsonElement>): JsonObject =
        if (unknownSpans.isEmpty()) o
        else JsonObject(o + (SPANS to JsonObject((o[SPANS] as? JsonObject).orEmpty() + unknownSpans.mapValues { verbatim(it.value) })))
}

/** A map keyed by screen class that skips the keys of screen classes this version does not know (see [ItemSerializer]). */
internal open class ScreenMapSerializer<V>(private val value: KSerializer<V>) : KSerializer<Map<ScreenClass, V>> {
    private val map = MapSerializer(ScreenClass.serializer(), value)
    override val descriptor: SerialDescriptor = map.descriptor

    override fun serialize(encoder: Encoder, value: Map<ScreenClass, V>) = map.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): Map<ScreenClass, V> {
        val input = decoder as? JsonDecoder ?: return map.deserialize(decoder)
        return input.decodeJsonElement().jsonObject.entries
            .mapNotNull { (key, v) -> screenClassNamed(key)?.let { it to input.json.decodeFromJsonElement(value, v) } }
            .toMap()
    }
}

internal object ScreenSpansSerializer : ScreenMapSerializer<Span>(Span.serializer())

/** A grid as written; read clamped to [Grid.SIZES]. */
internal object GridSerializer : KSerializer<Grid> {
    @Serializable
    @SerialName("io.github.namanwtf.valence.core.Grid")
    private class Surrogate(val columns: Int, val rows: Int)

    override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Grid) =
        encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.columns, value.rows))

    override fun deserialize(decoder: Decoder): Grid =
        decoder.decodeSerializableValue(Surrogate.serializer()).let { Grid(it.columns.coerceIn(Grid.SIZES), it.rows.coerceIn(Grid.SIZES)) }
}

/** A span as written; read clamped to what the largest grid can hold ([Grid.SIZES]). */
internal object SpanSerializer : KSerializer<Span> {
    @Serializable
    @SerialName("io.github.namanwtf.valence.core.Span")
    private class Surrogate(val cols: Int = 1, val rows: Int = 1)

    override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Span) =
        encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.cols, value.rows))

    override fun deserialize(decoder: Decoder): Span =
        decoder.decodeSerializableValue(Surrogate.serializer()).let { Span(it.cols.coerceAtLeast(1), it.rows.coerceAtLeast(1)).withinLargestGrid() }
}

/**
 * A screen layout as written. Read leniently and repaired ([read]): the dock slots are clamped to [ScreenLayout.DOCK_SLOTS] and
 * the dock is fitted to them (see [GridEngine.fitDock]; what does not fit goes onto the pages), and there is at least one page.
 * Items on the pages are read as they are: [GridEngine.problems] reports any that overlap or lie outside the grid.
 */
internal object ScreenLayoutSerializer : KSerializer<ScreenLayout> {
    @Serializable
    @SerialName("io.github.namanwtf.valence.core.ScreenLayout")
    private class Surrogate(
        val grid: Grid,
        val dockSlots: Int,
        val pages: Int = 1,
        val placed: List<Placed> = emptyList(),
        val dock: List<String?> = emptyList(),
    )

    override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

    override fun serialize(encoder: Encoder, value: ScreenLayout) = encoder.encodeSerializableValue(
        Surrogate.serializer(),
        Surrogate(value.grid, value.dockSlots, value.pages, value.placed, value.dock),
    )

    override fun deserialize(decoder: Decoder): ScreenLayout {
        val input = decoder as? JsonDecoder ?: throw SerializationException("screen layouts are read from JSON only")
        return read(input.json, input.decodeJsonElement(), default = null) ?: throw SerializationException("no screen layout")
    }

    /**
     * Reads a layout part by part: a placed entry that cannot be read is skipped (one with an id but no cell is kept outside the
     * grid, for [HomeEdits.repair] to place again), a dock entry that is not an id is an empty slot,
     * and a field that cannot be read takes [default]'s value. A value that is not an object, or one with no grid and no
     * [default], gives [default].
     */
    fun read(json: Json, element: JsonElement, default: ScreenLayout?): ScreenLayout? {
        val obj = element as? JsonObject ?: return default
        fun <T> field(name: String, serializer: KSerializer<T>): T? =
            obj[name]?.let { readOrNull { json.decodeFromJsonElement(serializer, it) } }
        val grid = field("grid", Grid.serializer()) ?: default?.grid ?: return null
        val entries = (obj["dock"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        val slots = (field("dockSlots", Int.serializer()) ?: default?.dockSlots ?: entries.size).coerceIn(ScreenLayout.DOCK_SLOTS)
        val pages = (field("pages", Int.serializer()) ?: 1).coerceAtLeast(1)
        val placed = (obj["placed"] as? JsonArray).orEmpty().mapNotNull { readPlaced(json, it) }
        val (dock, spill) = GridEngine.fitDock(entries, slots)
        return spill.fold(ScreenLayout(grid, slots, pages, placed, dock)) { l, id -> GridEngine.add(l, id) }
    }

    /** Where an entry with an id but no readable cell is kept: outside every grid, so that it is placed again. */
    private val UNPLACED = Cell(0, -1, -1)

    private fun readPlaced(json: Json, e: JsonElement): Placed? {
        readOrNull { json.decodeFromJsonElement(Placed.serializer(), e) }?.let { return it }
        val obj = e as? JsonObject ?: return null
        val id = (obj["itemId"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val span = obj["span"]?.let { readOrNull { json.decodeFromJsonElement(Span.serializer(), it) } } ?: Span()
        return Placed(id, UNPLACED, span)
    }
}
