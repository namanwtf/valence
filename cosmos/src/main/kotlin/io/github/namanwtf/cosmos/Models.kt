package io.github.namanwtf.cosmos

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToInt

/**
 * The JSON settings for every Cosmos Link payload: unknown fields are ignored (the contract requires it), a `null` or a value
 * of the wrong kind for a field with a default takes the default, and optional fields may be missing.
 */
internal val CosmosJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** What a [Card] is about. A kind this client does not know (a newer provider) decodes as [OTHER]. */
@Serializable(with = CardKind.Serializer::class)
enum class CardKind(val wire: String) {
    REPLY_OWED("reply_owed"), FOLLOW_UP("follow_up"), TRAVEL("travel"), OTHER("other");

    internal object Serializer : LenientEnumSerializer<CardKind>("CardKind", entries, CardKind::wire, OTHER)
}

/** What an [Item] is. A kind this client does not know decodes as [OTHER]. */
@Serializable(with = ItemKind.Serializer::class)
enum class ItemKind(val wire: String) {
    NOTE("note"), MESSAGE("message"), SCREENSHOT("screenshot"), PHOTO("photo"), VOICE("voice"), WEB("web"), EVENT("event"),
    OTHER("other");

    internal object Serializer : LenientEnumSerializer<ItemKind>("ItemKind", entries, ItemKind::wire, OTHER)
}

/**
 * How private a card or item is. A missing or unknown value decodes as [SENSITIVE], the safe default: the launcher then hides
 * the content until the user taps it.
 */
@Serializable(with = Sensitivity.Serializer::class)
enum class Sensitivity(val wire: String) {
    GENERAL("general"), PERSONAL("personal"), SENSITIVE("sensitive");

    internal object Serializer : LenientEnumSerializer<Sensitivity>("Sensitivity", entries, Sensitivity::wire, SENSITIVE)
}

/** A button on a [Card]. [needsConfirm] means acting on it may only queue the action until the user confirms in the provider. */
@Serializable
data class CardAction(val id: String, val label: String = "", val needsConfirm: Boolean = false)

/**
 * A suggestion from a provider for the launcher's Now screen (`cards.list`). Times are Unix epoch milliseconds.
 * [priority] is clamped to 0..100 (a missing or non-numeric value is 0). [sourceRef] is the item id the card comes from.
 * An action that does not decode or has a blank id is dropped; the card is kept.
 */
@Serializable
data class Card(
    val id: String,
    val kind: CardKind = CardKind.OTHER,
    val title: String = "",
    val subtitle: String = "",
    val reason: String = "",
    val sourceRef: String = "",
    @Serializable(with = PrioritySerializer::class) val priority: Int = 0,
    val sensitivity: Sensitivity = Sensitivity.SENSITIVE,
    val expiresAt: Long? = null,
    @Serializable(with = ActionsSerializer::class) val actions: List<CardAction> = emptyList(),
)

/**
 * A file that belongs to an [Item] (a photo, a screenshot): read with the provider's `open(uri)`. [size] is in bytes, 0 when
 * the provider did not say.
 */
@Serializable
data class Attachment(val uri: String, val mime: String = "", val size: Long = 0)

/**
 * A memory entry (`memory.search`, `memory.get`). Times are Unix epoch milliseconds; [snippet] and [score] are only set in
 * search results. An attachment that does not decode or has a blank uri is dropped; the item is kept.
 */
@Serializable
data class Item(
    val id: String,
    val kind: ItemKind = ItemKind.OTHER,
    val source: String = "",
    val createdAt: Long = 0,
    val title: String = "",
    val text: String = "",
    val people: List<String> = emptyList(),
    val dueAt: Long? = null,
    val sensitivity: Sensitivity = Sensitivity.SENSITIVE,
    val snippet: String? = null,
    val score: Double? = null,
    @Serializable(with = AttachmentsSerializer::class) val attachments: List<Attachment> = emptyList(),
)

/** A tool a provider offers (`tools/list`). Its input schema is not kept: this client knows the tools it calls. */
@Serializable
data class ToolInfo(val name: String, val description: String = "")

/** The provider's answer to `initialize`. Missing fields are empty strings. */
data class ServerInfo(val name: String = "", val version: String = "", val protocolVersion: String = "")

/** One page of `cards.list`. [nextCursor] is null on the last page. */
data class CardPage(val cards: List<Card>, val nextCursor: String?)

/** One page of `tools/list`. [nextCursor] is null on the last page. */
data class ToolPage(val tools: List<ToolInfo>, val nextCursor: String?)

/** One page of `memory.search`. [nextCursor] is null on the last page. */
data class ItemPage(val items: List<Item>, val nextCursor: String?)

/** What `cards.act` did: the action is [Done], or it waits for the user to confirm it in the provider app. */
sealed interface ActResult {
    data object Done : ActResult
    /** [requestId] is optional in the contract; it is null when the provider did not send one (or sent a blank one). */
    data class PendingConfirmation(val requestId: String?) : ActResult
}

/** Encodes an enum by its wire name and decodes any unknown name, or a value that is not a string, as [fallback]. */
internal open class LenientEnumSerializer<E : Enum<E>>(
    name: String,
    private val values: List<E>,
    private val wire: (E) -> String,
    private val fallback: E,
) : KSerializer<E> {
    override val descriptor = PrimitiveSerialDescriptor("io.github.namanwtf.cosmos.$name", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(wire(value))
    override fun deserialize(decoder: Decoder): E {
        val text = if (decoder is JsonDecoder) {
            (decoder.decodeJsonElement() as? JsonPrimitive)?.takeIf { it.isString }?.content
        } else {
            decoder.decodeString()
        }
        return values.firstOrNull { wire(it) == text } ?: fallback
    }
}

/** Reads a list of [CardAction]s entry by entry, dropping entries that do not decode or have a blank id; a non-array is empty. */
internal object ActionsSerializer : KSerializer<List<CardAction>> {
    private val list = ListSerializer(CardAction.serializer())
    override val descriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: List<CardAction>) = list.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<CardAction> {
        if (decoder !is JsonDecoder) return list.deserialize(decoder)
        val array = decoder.decodeJsonElement() as? JsonArray ?: return emptyList()
        return array.mapNotNull { entry ->
            try {
                decoder.json.decodeFromJsonElement(CardAction.serializer(), entry).takeIf { it.id.isNotBlank() }
            } catch (_: IllegalArgumentException) { // includes SerializationException
                null
            }
        }
    }
}

/** Reads a list of [Attachment]s entry by entry, dropping entries that do not decode or have a blank uri; a non-array is empty. */
internal object AttachmentsSerializer : KSerializer<List<Attachment>> {
    private val list = ListSerializer(Attachment.serializer())
    override val descriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: List<Attachment>) = list.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<Attachment> {
        if (decoder !is JsonDecoder) return list.deserialize(decoder)
        val array = decoder.decodeJsonElement() as? JsonArray ?: return emptyList()
        return array.mapNotNull { entry ->
            try {
                decoder.json.decodeFromJsonElement(Attachment.serializer(), entry).takeIf { it.uri.isNotBlank() }
            } catch (_: IllegalArgumentException) { // includes SerializationException
                null
            }
        }
    }
}

/** Reads a priority as a number clamped to 0..100; anything else is 0. */
internal object PrioritySerializer : KSerializer<Int> {
    override val descriptor = PrimitiveSerialDescriptor("io.github.namanwtf.cosmos.Priority", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
    override fun deserialize(decoder: Decoder): Int {
        val number = if (decoder is JsonDecoder) {
            (decoder.decodeJsonElement() as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        } else {
            decoder.decodeInt().toDouble()
        }
        return if (number == null || number.isNaN()) 0 else number.coerceIn(0.0, 100.0).roundToInt()
    }
}
