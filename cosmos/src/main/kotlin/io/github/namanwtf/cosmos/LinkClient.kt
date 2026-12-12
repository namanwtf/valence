package io.github.namanwtf.cosmos

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.concurrent.atomic.AtomicLong

/**
 * A Cosmos Link v1 client: JSON-RPC 2.0 over a [LinkTransport], one request per call, blocking.
 *
 * Every request gets the next id (starting at 1) and `"v":1` in its params. Every response is checked before it is used: it
 * must be under [CosmosLink.MAX_MESSAGE_BYTES] in UTF-8, parse as a JSON-RPC 2.0 response with the request's id, and carry
 * `"v":1` in its result and in the tool's payload; otherwise the call ends in [LinkError.Protocol]. A tool's payload is read
 * from `structuredContent`, or else from the JSON text in `content[0].text`. Unknown fields are ignored, and a malformed entry
 * in a list (a card without an id, say) is skipped rather than failing the page. Thread-safe if the transport is.
 */
class LinkClient(private val transport: LinkTransport) {
    private val ids = AtomicLong(1)

    /** Opens the session (`initialize`) and returns what the provider says about itself. */
    fun initialize(clientName: String, version: String): LinkResult<ServerInfo> =
        rpc("initialize", buildJsonObject {
            putJsonObject("clientInfo") {
                put("name", clientName)
                put("version", version)
            }
        }).andThen { result ->
            val server = result["serverInfo"] as? JsonObject
            LinkResult.Ok(
                ServerInfo(
                    name = server?.string("name").orEmpty(),
                    version = server?.string("version").orEmpty(),
                    protocolVersion = result.string("protocolVersion").orEmpty(),
                ),
            )
        }

    /** The provider's tools (`tools/list`). Entries without a name are skipped. */
    fun listTools(): LinkResult<List<ToolInfo>> =
        rpc("tools/list", JsonObject(emptyMap())).andThen { result ->
            list(result, "tools", ToolInfo.serializer()).map { tools -> tools.filter { it.name.isNotBlank() } }
        }

    /**
     * One page of cards (`cards.list`), optionally only of [kinds], at most [limit], continuing from a [cursor] returned as
     * [CardPage.nextCursor]. Cards that do not decode or have a blank id are skipped. Null arguments are not sent.
     */
    fun cardsList(kinds: Collection<CardKind>? = null, limit: Int? = null, cursor: String? = null): LinkResult<CardPage> =
        callTool("cards.list", buildJsonObject {
            if (kinds != null) putJsonArray("kinds") { kinds.forEach { add(JsonPrimitive(it.wire)) } }
            if (limit != null) put("limit", limit)
            if (cursor != null) put("cursor", cursor)
        }).andThen { payload ->
            list(payload, "cards", Card.serializer()).map { cards ->
                CardPage(cards.filter { it.id.isNotBlank() }, payload.cursor())
            }
        }

    /**
     * Runs action [actionId] of card [id] (`cards.act`). An action that sends, pays, books or deletes returns
     * [ActResult.PendingConfirmation]: it takes effect only once the user confirms it in the provider app.
     */
    fun cardsAct(id: String, actionId: String): LinkResult<ActResult> =
        callTool("cards.act", buildJsonObject {
            put("id", id)
            put("actionId", actionId)
        }).andThen { payload ->
            when (val status = payload.string("status")) {
                "done" -> LinkResult.Ok(ActResult.Done)
                "pending_confirmation" -> payload.string("requestId")?.takeIf { it.isNotBlank() }
                    ?.let { LinkResult.Ok(ActResult.PendingConfirmation(it)) }
                    ?: protocol("pending_confirmation without a requestId")
                else -> protocol("unknown cards.act status: $status")
            }
        }

    /**
     * One page of memory search results (`memory.search`) for [query], at most [limit] (the provider allows 50), continuing
     * from a [cursor] returned as [ItemPage.nextCursor]. Items that do not decode or have a blank id are skipped.
     */
    fun memorySearch(query: String, limit: Int? = null, cursor: String? = null): LinkResult<ItemPage> =
        callTool("memory.search", buildJsonObject {
            put("query", query)
            if (limit != null) put("limit", limit)
            if (cursor != null) put("cursor", cursor)
        }).andThen { payload ->
            list(payload, "items", Item.serializer()).map { items ->
                ItemPage(items.filter { it.id.isNotBlank() }, payload.cursor())
            }
        }

    /** `tools/call`: returns the tool's JSON payload, checked for `"v":1`. */
    private fun callTool(name: String, arguments: JsonObject): LinkResult<JsonObject> =
        rpc("tools/call", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        }).andThen { result ->
            if ((result["isError"] as? JsonPrimitive)?.booleanOrNull == true) {
                return@andThen LinkResult.Err(LinkError.Internal(result.firstText() ?: "tool $name failed"))
            }
            val payload = result["structuredContent"] as? JsonObject
                ?: result.firstText()?.let { text -> runCatching { CosmosJson.parseToJsonElement(text) }.getOrNull() as? JsonObject }
                ?: return@andThen protocol("tool $name returned neither structuredContent nor JSON text")
            if (payload.isV1()) LinkResult.Ok(payload) else protocol("tool $name payload does not carry \"v\":1")
        }

    /** Sends one request and returns its `result` object, checked for `"v":1`. */
    private fun rpc(method: String, params: JsonObject): LinkResult<JsonObject> {
        val id = ids.getAndIncrement()
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", JsonObject(mapOf("v" to JsonPrimitive(CosmosLink.VERSION)) + params))
        }.toString()
        if (utf8Size(request) >= CosmosLink.MAX_MESSAGE_BYTES) return LinkResult.Err(LinkError.TooLarge)

        val response = try {
            transport.call(request)
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            return LinkResult.Err(LinkError.Transport(e))
        }
        if (utf8Size(response) >= CosmosLink.MAX_MESSAGE_BYTES) return protocol("response is 256 KB or more")
        val message = runCatching { CosmosJson.parseToJsonElement(response) }.getOrNull() as? JsonObject
            ?: return protocol("response is not a JSON object")
        if (message.string("jsonrpc") != "2.0") return protocol("response is not JSON-RPC 2.0")

        val responseId = message["id"]
        val idMatches = (responseId as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull == id
        val result = message["result"]?.takeIf { it !is JsonNull }
        val error = message["error"]?.takeIf { it !is JsonNull }
        return when {
            result != null && error != null -> protocol("response has both result and error")
            error is JsonObject -> when {
                // JSON-RPC answers an error with a null id when it could not read the request's id.
                idMatches || responseId == null || responseId is JsonNull -> LinkResult.Err(errorOf(error))
                else -> protocol("response id $responseId does not match request id $id")
            }
            !idMatches -> protocol("response id $responseId does not match request id $id")
            result !is JsonObject -> protocol("response has no result object")
            !result.isV1() -> protocol("result does not carry \"v\":1")
            else -> LinkResult.Ok(result)
        }
    }

    private fun errorOf(error: JsonObject): LinkError {
        val code = (error["code"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: return LinkError.Protocol("error without a numeric code")
        val message = error.string("message").orEmpty()
        val data = error["data"] as? JsonObject
        return when (code) {
            -32001 -> LinkError.Locked
            -32002 -> LinkError.NotAllowed
            -32003 -> data?.string("approveAction")?.takeIf { it.isNotBlank() }
                ?.let { LinkError.ApprovalRequired(data.string("dataClass").orEmpty(), it) }
                ?: LinkError.NotAllowed
            -32004 -> LinkError.TooLarge
            -32005 -> LinkError.NotFound
            -32601 -> LinkError.UnknownMethod
            -32602 -> LinkError.InvalidParams(message)
            -32603 -> LinkError.Internal(message)
            -32700, -32600 -> LinkError.Protocol("provider could not read the request ($code): $message")
            else -> LinkError.Internal("error $code: $message")
        }
    }

    /** Decodes the array [key] of [obj] entry by entry, skipping entries that do not decode. A missing array is an error. */
    private fun <T> list(obj: JsonObject, key: String, serializer: DeserializationStrategy<T>): LinkResult<List<T>> {
        val array = obj[key] as? JsonArray ?: return protocol("payload has no \"$key\" array")
        return LinkResult.Ok(array.mapNotNull { entry ->
            try {
                CosmosJson.decodeFromJsonElement(serializer, entry)
            } catch (_: IllegalArgumentException) { // includes SerializationException
                null
            }
        })
    }

    private fun <T> protocol(message: String): LinkResult<T> = LinkResult.Err(LinkError.Protocol(message))
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.isV1(): Boolean = (this["v"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull == CosmosLink.VERSION

/** A cursor is opaque; a missing, blank or non-string one ends the pagination. */
private fun JsonObject.cursor(): String? = string("nextCursor")?.takeIf { it.isNotBlank() }

private fun JsonObject.firstText(): String? =
    ((this["content"] as? JsonArray)?.firstOrNull() as? JsonObject)?.takeIf { it.string("type") == "text" }?.string("text")

/** The UTF-8 size of [s], without encoding it. A lone surrogate counts as 3 bytes, never less than its encoded size. */
internal fun utf8Size(s: String): Long {
    var bytes = 0L
    var i = 0
    while (i < s.length) {
        val c = s[i]
        bytes += when {
            c.code < 0x80 -> 1L
            c.code < 0x800 -> 2L
            c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> { i++; 4L }
            else -> 3L
        }
        i++
    }
    return bytes
}
