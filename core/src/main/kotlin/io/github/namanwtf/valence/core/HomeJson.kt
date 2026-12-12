package io.github.namanwtf.valence.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.util.UUID

/**
 * The JSON of a saved [HomeDoc], shared by everything that reads or writes one. Files written by a newer version still load:
 * unknown keys are ignored, items of an unknown type become [UnknownItem]s, layouts and widget sizes of an unknown screen class
 * are kept aside ([HomeDoc.unknownScreens], [WidgetItem.unknownSpans]) and written back, and values out of range are clamped.
 * Defaults are written, so a file never depends on this version's defaults.
 */
val HomeJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun encodeHomeDoc(doc: HomeDoc): String = HomeJson.encodeToString(HomeDoc.serializer(), doc)

/**
 * Reads a home document as it is written; null when [text] is not one (not JSON, or not shaped like a document). The layouts
 * are not checked or repaired: [loadHomeDoc] does that.
 */
fun decodeHomeDoc(text: String): HomeDoc? = try {
    HomeJson.decodeFromString(HomeDoc.serializer(), text)
} catch (e: IllegalArgumentException) { // SerializationException is one
    null
}

/**
 * Reads a saved home document and repairs what is broken in it ([HomeEdits.repair]), so one bad entry never costs the whole
 * home screen. Null only when [text] is not a home document. [newId] makes ids for the few items a repair creates.
 */
fun loadHomeDoc(text: String, newId: () -> String = { UUID.randomUUID().toString() }): HomeDoc? =
    decodeHomeDoc(text)?.let(HomeEdits(newId)::repair)?.takeIf { GridEngine.problems(it).isEmpty() }

/**
 * A document as written: its screen layouts are keyed by screen class name, and those of classes this version does not know go
 * to [HomeDoc.unknownScreens]. An [UnknownItem] takes its id from its key in the items. JSON only.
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
        encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.v, value.linked, value.items, JsonObject(screens + value.unknownScreens)))
    }

    override fun deserialize(decoder: Decoder): HomeDoc {
        val json = (decoder as? JsonDecoder ?: throw SerializationException("home documents are read from JSON only")).json
        val s = decoder.decodeSerializableValue(Surrogate.serializer())
        val items = s.items.mapValues { (key, item) -> if (item is UnknownItem && item.id != key) item.copy(id = key) else item }
        val screens = s.screens ?: return HomeDoc(s.v, s.linked, items)
        val known = screens.mapNotNull { (key, layout) ->
            screenClassNamed(key)?.let { it to json.decodeFromJsonElement(ScreenLayout.serializer(), layout) }
        }
        return HomeDoc(s.v, s.linked, items, known.toMap(), screens.filterKeys { screenClassNamed(it) == null })
    }
}

private fun screenClassNamed(name: String): ScreenClass? = ScreenClass.entries.firstOrNull { it.name == name }

/**
 * Items as JSON objects with a "type" ("app", "shortcut", "folder", "widget"), the same shape as kotlinx's polymorphic default.
 * An object of another type, or one that cannot be read, becomes an [UnknownItem] holding the object, which is written back as
 * it was. JSON only.
 */
internal object ItemSerializer : KSerializer<Item> {
    private const val TYPE = "type"
    private const val SPANS = "spans"
    private val known: Map<String, KSerializer<out Item>> =
        listOf(AppItem.serializer(), ShortcutItem.serializer(), FolderItem.serializer(), WidgetItem.serializer())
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
                if (item !is WidgetItem) return item
                return item.copy(unknownSpans = (obj[SPANS] as? JsonObject)?.filterKeys { screenClassNamed(it) == null }.orEmpty())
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
            is WidgetItem -> tagged(output.json, WidgetItem.serializer(), value).let { o ->
                if (value.unknownSpans.isEmpty()) o
                else JsonObject(o + (SPANS to JsonObject((o[SPANS] as? JsonObject).orEmpty() + value.unknownSpans)))
            }
            is UnknownItem -> value.json
        }
        output.encodeJsonElement(obj)
    }

    private fun <T : Item> tagged(json: Json, serializer: KSerializer<T>, item: T): JsonObject =
        JsonObject(mapOf(TYPE to JsonPrimitive(serializer.descriptor.serialName)) + json.encodeToJsonElement(serializer, item).jsonObject)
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

/** A span as written; read as at least 1x1. */
internal object SpanSerializer : KSerializer<Span> {
    @Serializable
    @SerialName("io.github.namanwtf.valence.core.Span")
    private class Surrogate(val cols: Int = 1, val rows: Int = 1)

    override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

    override fun serialize(encoder: Encoder, value: Span) =
        encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.cols, value.rows))

    override fun deserialize(decoder: Decoder): Span =
        decoder.decodeSerializableValue(Surrogate.serializer()).let { Span(it.cols.coerceAtLeast(1), it.rows.coerceAtLeast(1)) }
}

/**
 * A screen layout as written. Read repaired: the dock slots are clamped to [ScreenLayout.DOCK_SLOTS] and the dock is fitted to
 * them (see [GridEngine.fitDock]; what does not fit goes onto the pages), and there is at least one page. Items on the pages are
 * read as they are: [GridEngine.problems] reports any that overlap or lie outside the grid.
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
        val s = decoder.decodeSerializableValue(Surrogate.serializer())
        val slots = s.dockSlots.coerceIn(ScreenLayout.DOCK_SLOTS)
        val (dock, spill) = GridEngine.fitDock(s.dock, slots)
        val layout = ScreenLayout(s.grid, slots, s.pages.coerceAtLeast(1), s.placed, dock)
        return spill.fold(layout) { l, id -> GridEngine.add(l, id) }
    }
}
