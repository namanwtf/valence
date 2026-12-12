package io.github.namanwtf.cosmos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * A [LinkTransport] that answers like the spec's examples: [answer] gets the parsed request and returns the response text,
 * usually built with [rpcResult], [toolResult] or [rpcError]. Every request is recorded.
 */
class FakeProvider(private val answer: (JsonObject) -> String) : LinkTransport {
    val requests = mutableListOf<JsonObject>()
    val rawRequests = mutableListOf<String>()

    override fun call(request: String): String {
        rawRequests += request
        val parsed = Json.parseToJsonElement(request).jsonObject
        requests += parsed
        return answer(parsed)
    }
}

fun idOf(request: JsonObject): Long = request["id"]!!.jsonPrimitive.long

/** A JSON-RPC success answering [request] with the result object [resultJson]. */
fun rpcResult(request: JsonObject, resultJson: String) = """{"jsonrpc":"2.0","id":${idOf(request)},"result":$resultJson}"""

/** A `tools/call` success carrying [payload] both as structuredContent and as content[0].text, as Engram does. */
fun toolResult(request: JsonObject, payload: String) = rpcResult(
    request,
    """{"v":1,"isError":false,"structuredContent":$payload,"content":[{"type":"text","text":${JsonPrimitive(payload)}}]}""",
)

/** A JSON-RPC error answering [request]. */
fun rpcError(request: JsonObject, code: Int, message: String = "", data: String? = null) =
    """{"jsonrpc":"2.0","id":${idOf(request)},"error":{"code":$code,"message":"$message"${data?.let { ""","data":$it""" } ?: ""}}}"""
