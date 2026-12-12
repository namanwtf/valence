package io.github.namanwtf.cosmos

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LinkClientTest {
    private val specCard =
        """{"id":"c_1","kind":"reply_owed","title":"Reply to Asha","subtitle":"asked 2 days ago",""" +
            """"reason":"Asha asked \"can you send the deck?\" and you have not replied.","sourceRef":"01J1","priority":70,""" +
            """"sensitivity":"personal","expiresAt":1765900000000,"actions":[{"id":"open","label":"Open","needsConfirm":false}]}"""

    private val specItem =
        """{"id":"01J1","kind":"note","source":"share","createdAt":1765500000000,"title":"Flight to Pune","text":"IndiGo 6E-512",""" +
            """"people":["Asha"],"dueAt":1765700000000,"sensitivity":"personal","snippet":"6E-512","score":0.82}"""

    private val engram = "io.github.namanwtf.engram"
    private fun client(answer: (JsonObject) -> String) = FakeProvider(answer).let { it to LinkClient(it, engram) }

    private fun <T> LinkResult<T>.ok(): T = assertIs<LinkResult.Ok<T>>(this, "expected Ok, got $this").value
    private fun LinkResult<*>.err(): LinkError = assertIs<LinkResult.Err>(this, "expected Err, got $this").error

    private fun JsonObject.params() = this["params"]!!.jsonObject
    private fun JsonObject.arguments() = params()["arguments"]!!.jsonObject

    // --- requests ---

    @Test fun initializeSendsTheSpecRequestAndReadsServerInfo() {
        val (provider, link) = client {
            rpcResult(it, """{"v":1,"protocolVersion":"2025-06-18","capabilities":{"tools":{}},"serverInfo":{"name":"engram","version":"0.1.0"}}""")
        }
        assertEquals(ServerInfo("engram", "0.1.0", "2025-06-18"), link.initialize("valence", "1.2.3").ok())
        assertEquals(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"v":1,"clientInfo":{"name":"valence","version":"1.2.3"}}}""",
            provider.rawRequests.single(),
        )
    }

    @Test fun idsIncreaseAndEveryRequestCarriesV1() {
        val (provider, link) = client { req ->
            when (req["method"]!!.jsonPrimitive.content) {
                "tools/list" -> rpcResult(req, """{"v":1,"tools":[]}""")
                else -> toolResult(req, """{"v":1,"cards":[]}""")
            }
        }
        link.listTools().ok()
        link.cardsList().ok()
        link.listTools().ok()
        assertEquals(listOf(1L, 2L, 3L), provider.requests.map(::idOf))
        provider.requests.forEach {
            assertEquals("2.0", it["jsonrpc"]!!.jsonPrimitive.content)
            assertEquals(1, it.params()["v"]!!.jsonPrimitive.int)
        }
        assertEquals("""{"v":1}""", provider.requests[0].params().toString())
    }

    @Test fun toolsCallCarriesNameAndArguments() {
        val (provider, link) = client { toolResult(it, """{"v":1,"items":[]}""") }
        link.memorySearch("flight friday").ok()
        val req = provider.requests.single()
        assertEquals("tools/call", req["method"]!!.jsonPrimitive.content)
        assertEquals("""{"v":1,"name":"memory.search","arguments":{"query":"flight friday"}}""", req.params().toString())
    }

    @Test fun optionalArgumentsAreSentOnlyWhenGiven() {
        val (provider, link) = client { toolResult(it, """{"v":1,"cards":[]}""") }
        link.cardsList().ok()
        link.cardsList(kinds = listOf(CardKind.REPLY_OWED, CardKind.TRAVEL), limit = 10, cursor = "abc").ok()
        assertEquals(JsonObject(emptyMap()), provider.requests[0].arguments())
        assertEquals("""{"kinds":["reply_owed","travel"],"limit":10,"cursor":"abc"}""", provider.requests[1].arguments().toString())
    }

    @Test fun cardsActSendsIdAndActionId() {
        val (provider, link) = client { toolResult(it, """{"v":1,"status":"done"}""") }
        assertSame(ActResult.Done, link.cardsAct("c_1", "open").ok())
        assertEquals("""{"id":"c_1","actionId":"open"}""", provider.requests.single().arguments().toString())
        assertEquals("cards.act", provider.requests.single().params()["name"]!!.jsonPrimitive.content)
    }

    // --- results ---

    @Test fun listToolsReadsToolsAndSkipsNamelessOnes() {
        val (_, link) = client {
            rpcResult(it, """{"v":1,"tools":[{"name":"memory.search","description":"Search","inputSchema":{"type":"object"}},""" +
                """{"description":"no name"},{"name":""},{"name":"cards.list","extra":[1,2]}]}""")
        }
        assertEquals(ToolPage(listOf(ToolInfo("memory.search", "Search"), ToolInfo("cards.list")), null), link.listTools().ok())
    }

    @Test fun cardsListReadsTheSpecCard() {
        val (_, link) = client { toolResult(it, """{"v":1,"cards":[$specCard]}""") }
        val page = link.cardsList().ok()
        assertNull(page.nextCursor)
        assertEquals(
            Card(
                id = "c_1", kind = CardKind.REPLY_OWED, title = "Reply to Asha", subtitle = "asked 2 days ago",
                reason = "Asha asked \"can you send the deck?\" and you have not replied.", sourceRef = "01J1", priority = 70,
                sensitivity = Sensitivity.PERSONAL, expiresAt = 1765900000000,
                actions = listOf(CardAction("open", "Open", needsConfirm = false)),
            ),
            page.cards.single(),
        )
    }

    @Test fun cardsListIsLenient() {
        val (_, link) = client {
            toolResult(it, """{"v":1,"future":{"x":1},"cards":[
                {"id":"a","kind":"birthday","sensitivity":"top_secret","priority":250,"unknown":true},
                {"id":"b","priority":-3,"kind":7,"sensitivity":null,"subtitle":null,"expiresAt":null},
                {"id":"c","priority":"high","actions":[{"id":"x"}]},
                {"kind":"travel","title":"no id"},
                {"id":"","title":"blank id"},
                {"id":"d","title":5},
                "not a card",
                {"id":"e","priority":42.6}
            ]}""")
        }
        val cards = link.cardsList().ok().cards
        assertEquals(listOf("a", "b", "c", "e"), cards.map { it.id })
        val (a, b, c, e) = cards
        assertEquals(CardKind.OTHER, a.kind)
        assertEquals(Sensitivity.SENSITIVE, a.sensitivity)
        assertEquals(100, a.priority)
        assertEquals(0, b.priority)
        assertEquals(CardKind.OTHER, b.kind)
        assertEquals(Sensitivity.SENSITIVE, b.sensitivity)
        assertEquals("", b.subtitle)
        assertNull(b.expiresAt)
        assertEquals(0, c.priority)
        assertEquals(listOf(CardAction("x", "", false)), c.actions)
        assertEquals(43, e.priority)
    }

    @Test fun cardsListFollowsCursors() {
        val pages = mapOf(
            null to """{"v":1,"cards":[{"id":"a"},{"id":"b"}],"nextCursor":"p2"}""",
            "p2" to """{"v":1,"cards":[{"id":"c"}],"nextCursor":"p3"}""",
            "p3" to """{"v":1,"cards":[{"id":"d"}]}""",
        )
        val (provider, link) = client { req -> toolResult(req, pages.getValue(req.arguments()["cursor"]?.jsonPrimitive?.content)) }
        val seen = mutableListOf<String>()
        var cursor: String? = null
        do {
            val page = link.cardsList(limit = 2, cursor = cursor).ok()
            seen += page.cards.map { it.id }
            cursor = page.nextCursor
        } while (cursor != null)
        assertEquals(listOf("a", "b", "c", "d"), seen)
        assertEquals(3, provider.requests.size)
    }

    @Test fun blankOrNonStringCursorEndsPagination() {
        for (cursor in listOf("\"\"", "\"  \"", "null", "12")) {
            val (_, link) = client { toolResult(it, """{"v":1,"cards":[],"nextCursor":$cursor}""") }
            assertNull(link.cardsList().ok().nextCursor, cursor)
        }
    }

    @Test fun memorySearchReadsItemsAndCursor() {
        val (provider, link) = client { toolResult(it, """{"v":1,"items":[$specItem,{"id":"01J2"}],"nextCursor":"n1"}""") }
        val page = link.memorySearch("flight", limit = 20, cursor = "n0").ok()
        assertEquals("""{"query":"flight","limit":20,"cursor":"n0"}""", provider.requests.single().arguments().toString())
        assertEquals("n1", page.nextCursor)
        assertEquals(
            Item(
                id = "01J1", kind = ItemKind.NOTE, source = "share", createdAt = 1765500000000, title = "Flight to Pune",
                text = "IndiGo 6E-512", people = listOf("Asha"), dueAt = 1765700000000, sensitivity = Sensitivity.PERSONAL,
                snippet = "6E-512", score = 0.82,
            ),
            page.items[0],
        )
        assertEquals(Item(id = "01J2"), page.items[1])
        assertEquals(Sensitivity.SENSITIVE, page.items[1].sensitivity)
        assertEquals(ItemKind.OTHER, page.items[1].kind)
    }

    @Test fun cardsActPendingConfirmation() {
        val (_, link) = client { toolResult(it, """{"v":1,"status":"pending_confirmation","requestId":"r_9"}""") }
        assertEquals(ActResult.PendingConfirmation("r_9"), link.cardsAct("c_1", "send").ok())
    }

    @Test fun cardsActRequestIdIsOptional() {
        for (payload in listOf(
            """{"v":1,"status":"pending_confirmation"}""",
            """{"v":1,"status":"pending_confirmation","requestId":""}""",
            """{"v":1,"status":"pending_confirmation","requestId":null}""",
        )) {
            val (_, link) = client { toolResult(it, payload) }
            assertEquals(ActResult.PendingConfirmation(null), link.cardsAct("c", "a").ok(), payload)
        }
    }

    @Test fun cardsActWithUnknownStatusIsAProtocolError() {
        for (payload in listOf(
            """{"v":1,"status":"maybe"}""",
            """{"v":1}""",
        )) {
            val (_, link) = client { toolResult(it, payload) }
            assertIs<LinkError.Protocol>(link.cardsAct("c", "a").err(), payload)
        }
    }

    @Test fun fallsBackToContentTextWithoutStructuredContent() {
        val (_, link) = client {
            rpcResult(it, """{"v":1,"isError":false,"content":[{"type":"text","text":"{\"v\":1,\"cards\":[{\"id\":\"t\"}]}"}]}""")
        }
        assertEquals(listOf("t"), link.cardsList().ok().cards.map { it.id })
    }

    @Test fun structuredContentWinsOverText() {
        val (_, link) = client {
            rpcResult(it, """{"v":1,"structuredContent":{"v":1,"cards":[{"id":"s"}]},"content":[{"type":"text","text":"{\"v\":1,\"cards\":[]}"}]}""")
        }
        assertEquals(listOf("s"), link.cardsList().ok().cards.map { it.id })
    }

    @Test fun toolResultWithoutUsablePayloadIsAProtocolError() {
        for (result in listOf(
            """{"v":1,"isError":false}""",
            """{"v":1,"content":[{"type":"text","text":"not json"}]}""",
            """{"v":1,"content":[{"type":"image","data":"..."}]}""",
            """{"v":1,"structuredContent":"text","content":[]}""",
            """{"v":1,"structuredContent":{"v":1}}""", // no cards array
        )) {
            val (_, link) = client { rpcResult(it, result) }
            assertIs<LinkError.Protocol>(link.cardsList().err(), result)
        }
    }

    @Test fun toolErrorBecomesInternal() {
        val (_, link) = client { rpcResult(it, """{"v":1,"isError":true,"content":[{"type":"text","text":"index rebuilding"}]}""") }
        assertEquals(LinkError.Internal("index rebuilding"), link.memorySearch("x").err())
    }

    // --- the "v":1 rule ---

    @Test fun missingOrWrongVersionIsAProtocolError() {
        val bad = listOf(
            { r: JsonObject -> rpcResult(r, """{"tools":[]}""") },
            { r: JsonObject -> rpcResult(r, """{"v":2,"tools":[]}""") },
            { r: JsonObject -> rpcResult(r, """{"v":"1","tools":[]}""") },
        )
        for (answer in bad) assertIs<LinkError.Protocol>(client(answer).second.listTools().err())
        // the tool payload needs it too, not only the result
        assertIs<LinkError.Protocol>(client { toolResult(it, """{"cards":[]}""") }.second.cardsList().err())
        assertIs<LinkError.Protocol>(client { toolResult(it, """{"v":2,"cards":[]}""") }.second.cardsList().err())
    }

    // --- errors ---

    @Test fun applicationErrorsMapToTheirTypes() {
        val expected = mapOf(
            -32001 to LinkError.Locked,
            -32002 to LinkError.NotAllowed,
            -32004 to LinkError.TooLarge,
            -32005 to LinkError.NotFound,
            -32006 to LinkError.Busy,
            -32601 to LinkError.UnknownMethod,
            -32602 to LinkError.InvalidParams("bad limit"),
            -32603 to LinkError.Internal("bad limit"),
        )
        for ((code, error) in expected) {
            val (_, link) = client { rpcError(it, code, "bad limit", """{"v":1}""") }
            assertEquals(error, link.cardsList().err(), "code $code")
        }
    }

    @Test fun approvalRequiredCarriesDataClassAndAction() {
        val (_, link) = client {
            rpcError(it, -32003, "approval required",
                """{"v":1,"dataClass":"cards","approveAction":"io.github.namanwtf.engram.action.APPROVE","future":1}""")
        }
        assertEquals(LinkError.ApprovalRequired("cards", "io.github.namanwtf.engram.action.APPROVE", engram), link.cardsList().err())
    }

    @Test fun approvalRequiredWithoutActionIsNotAllowed() {
        for (data in listOf(null, """{"v":1,"dataClass":"cards"}""", """{"v":1,"approveAction":""}""", "\"x\"")) {
            val (_, link) = client { rpcError(it, -32003, "approval required", data) }
            assertEquals(LinkError.NotAllowed, link.cardsList().err(), data)
        }
        val (_, link) = client { rpcError(it, -32003, "", """{"v":1,"approveAction":"A"}""") }
        assertEquals(LinkError.ApprovalRequired("", "A", engram), link.cardsList().err())
    }

    @Test fun requestRejectionsAndUnknownCodes() {
        assertIs<LinkError.Protocol>(client { rpcError(it, -32700, "parse") }.second.listTools().err())
        assertIs<LinkError.Protocol>(client { rpcError(it, -32600, "invalid") }.second.listTools().err())
        assertEquals(LinkError.Internal("error -32050: busy"), client { rpcError(it, -32050, "busy") }.second.listTools().err())
        assertIs<LinkError.Protocol>(
            client { """{"jsonrpc":"2.0","id":${idOf(it)},"error":{"code":"x","message":"m"}}""" }.second.listTools().err(),
        )
    }

    @Test fun errorWithNullIdIsAccepted() {
        val (_, link) = client { """{"jsonrpc":"2.0","id":null,"error":{"code":-32700,"message":"parse error"}}""" }
        assertIs<LinkError.Protocol>(link.listTools().err())
        val (_, locked) = client { """{"jsonrpc":"2.0","error":{"code":-32001,"message":"locked"}}""" }
        assertEquals(LinkError.Locked, locked.listTools().err())
    }

    // --- protocol violations ---

    @Test fun wrongIdIsAProtocolError() {
        val answers = listOf(
            { r: JsonObject -> """{"jsonrpc":"2.0","id":${idOf(r) + 1},"result":{"v":1,"tools":[]}}""" },
            { r: JsonObject -> """{"jsonrpc":"2.0","id":"${idOf(r)}","result":{"v":1,"tools":[]}}""" },
            { _: JsonObject -> """{"jsonrpc":"2.0","id":null,"result":{"v":1,"tools":[]}}""" },
            { _: JsonObject -> """{"jsonrpc":"2.0","result":{"v":1,"tools":[]}}""" },
            { r: JsonObject -> """{"jsonrpc":"2.0","id":${idOf(r) + 1},"error":{"code":-32001,"message":"locked"}}""" },
        )
        for (answer in answers) assertIs<LinkError.Protocol>(client(answer).second.listTools().err())
    }

    @Test fun garbageIsAProtocolError() {
        val answers = listOf(
            "", "garbage", "{", "[1,2]", "null", "42", """"text"""",
            """{"id":1,"result":{"v":1,"tools":[]}}""", // no jsonrpc
            """{"jsonrpc":"1.0","id":1,"result":{"v":1,"tools":[]}}""",
            """{"jsonrpc":"2.0","id":1}""", // neither result nor error
            """{"jsonrpc":"2.0","id":1,"result":[]}""",
            """{"jsonrpc":"2.0","id":1,"result":{"v":1,"tools":[]},"error":{"code":-32603,"message":"m"}}""",
            """{"jsonrpc":"2.0","id":1,"result":{"v":1,"tools":{}}}""", // tools is not an array
        )
        for (answer in answers) {
            val (_, link) = client { answer }
            assertIs<LinkError.Protocol>(link.listTools().err(), answer)
        }
    }

    @Test fun unknownFieldsAreIgnoredEverywhere() {
        val (_, link) = client {
            """{"jsonrpc":"2.0","id":${idOf(it)},"meta":{"a":[1]},"result":{"v":1,"isError":false,"_meta":{},""" +
                """"structuredContent":{"v":1,"cards":[{"id":"a","new":{"deep":[1]}}],"stats":{}},"content":[]}}"""
        }
        assertEquals(listOf("a"), link.cardsList().ok().cards.map { it.id })
    }

    @Test fun nullResultBesideErrorIsTreatedAsAbsent() {
        val (_, link) = client { """{"jsonrpc":"2.0","id":${idOf(it)},"result":null,"error":{"code":-32005,"message":"nf"}}""" }
        assertEquals(LinkError.NotFound, link.cardsAct("c", "a").err())
    }

    // --- size limit ---

    @Test fun responseOfLimitBytesIsRefusedAndOneByteLessIsRead() {
        fun padded(req: JsonObject, total: Int): String {
            val head = """{"jsonrpc":"2.0","id":${idOf(req)},"result":{"v":1,"tools":[],"pad":""""
            val tail = "\"}}"
            return head + "x".repeat(total - head.length - tail.length) + tail
        }
        val limit = CosmosLink.MAX_MESSAGE_BYTES
        assertEquals(262144, limit)
        assertEquals(emptyList<ToolInfo>(), client { padded(it, limit - 1) }.second.listTools().ok().tools)
        assertIs<LinkError.Protocol>(client { padded(it, limit) }.second.listTools().err())
        // measured in UTF-8 bytes, not chars: "é" is 2 bytes
        val (_, link) = client { padded(it, limit - 1).replaceFirst("xx", "é") }
        assertIs<LinkResult.Ok<*>>(link.listTools())
        val (_, over) = client { padded(it, limit - 1).replaceFirst("x", "é") }
        assertIs<LinkError.Protocol>(over.listTools().err())
    }

    @Test fun requestOfLimitBytesIsNotSent() {
        val (probe, probeLink) = client { toolResult(it, """{"v":1,"items":[]}""") }
        probeLink.memorySearch("").ok()
        val overhead = probe.rawRequests.single().length // all ASCII, id 1 like the next fresh client
        val limit = CosmosLink.MAX_MESSAGE_BYTES

        val (sent, sentLink) = client { toolResult(it, """{"v":1,"items":[]}""") }
        sentLink.memorySearch("q".repeat(limit - 1 - overhead)).ok()
        assertEquals(limit - 1, sent.rawRequests.single().toByteArray().size)

        val (refused, refusedLink) = client { error("must not be called") }
        assertEquals(LinkError.TooLarge, refusedLink.memorySearch("q".repeat(limit - overhead)).err())
        assertEquals(LinkError.TooLarge, refusedLink.memorySearch("é".repeat((limit - overhead) / 2 + 1)).err())
        assertTrue(refused.requests.isEmpty())
    }

    @Test fun utf8SizeCountsBytes() {
        for (s in listOf("", "abc", "é", "€", "😀", "a😀é€", "\u0000")) assertEquals(s.toByteArray().size.toLong(), utf8Size(s), s)
        assertEquals(3L, utf8Size("\uD800")) // a lone surrogate is never undercounted
    }

    // --- transport ---

    @Test fun transportFailureIsReported() {
        val boom = IllegalStateException("binder died")
        val link = LinkClient({ throw boom }, engram)
        assertEquals(LinkError.Transport(boom), link.listTools().err())
    }

    @Test fun interruptionKeepsTheInterruptFlag() {
        val link = LinkClient({ throw InterruptedException() }, engram)
        assertIs<LinkError.Transport>(link.listTools().err())
        assertTrue(Thread.interrupted()) // also clears it for the other tests
    }

    @Test fun resultHelpers() {
        val ok: LinkResult<Int> = LinkResult.Ok(2)
        val err: LinkResult<Int> = LinkResult.Err(LinkError.Locked)
        assertEquals(2, ok.getOrNull())
        assertNull(ok.errorOrNull())
        assertNull(err.getOrNull())
        assertEquals(LinkError.Locked, err.errorOrNull())
        assertEquals(LinkResult.Ok(4), ok.map { it * 2 })
        assertEquals(err, err.map { it * 2 })
    }

    @Test fun nullTransportResponseIsAProtocolError() {
        val link = LinkClient({ null }, engram)
        assertEquals(LinkError.Protocol("null response"), link.listTools().err())
    }

    @Test fun approvalRequiredNamesTheProviderPackage() {
        val link = LinkClient({ rpcError(Json.parseToJsonElement(it).jsonObject, -32003, "", """{"v":1,"approveAction":"A"}""") }, "org.example.p")
        assertEquals("org.example.p", assertIs<LinkError.ApprovalRequired>(link.cardsList().err()).providerPackage)
    }

    @Test fun cardActionsAreDecodedLeniently() {
        val (_, link) = client {
            toolResult(it, """{"v":1,"cards":[
                {"id":"a","actions":[{"id":"open","label":"Open"},{"label":"no id"},{"id":""},{"id":" "},"junk",{"id":5},{"id":"bad","needsConfirm":"x"},{"id":"snooze","needsConfirm":true}]},
                {"id":"b","actions":"not an array"},
                {"id":"c","actions":null}
            ]}""")
        }
        val cards = link.cardsList().ok().cards
        assertEquals(listOf("a", "b", "c"), cards.map { it.id })
        // a malformed needsConfirm drops the action rather than reading it as "no confirmation needed"
        assertEquals(listOf(CardAction("open", "Open"), CardAction("snooze", needsConfirm = true)), cards[0].actions)
        assertEquals(emptyList(), cards[1].actions)
        assertEquals(emptyList(), cards[2].actions)
    }

    @Test fun memorySearchSendsKindsAndSince() {
        val (provider, link) = client { toolResult(it, """{"v":1,"items":[]}""") }
        link.memorySearch("pune", kinds = listOf(ItemKind.NOTE, ItemKind.EVENT), since = 1765500000000).ok()
        assertEquals(
            """{"query":"pune","kinds":["note","event"],"since":1765500000000}""",
            provider.requests.single().arguments().toString(),
        )
    }

    @Test fun listToolsPaginates() {
        val pages = mapOf(
            null to """{"v":1,"tools":[{"name":"a"}],"nextCursor":"t2"}""",
            "t2" to """{"v":1,"tools":[{"name":"b"}]}""",
        )
        val (provider, link) = client { req -> rpcResult(req, pages.getValue(req.params()["cursor"]?.jsonPrimitive?.content)) }
        val first = link.listTools().ok()
        assertEquals(ToolPage(listOf(ToolInfo("a")), "t2"), first)
        assertEquals(ToolPage(listOf(ToolInfo("b")), null), link.listTools(cursor = first.nextCursor).ok())
        assertEquals(listOf("""{"v":1}""", """{"v":1,"cursor":"t2"}"""), provider.requests.map { it.params().toString() })
    }

    @Test fun cardKindsArrayIsWireNames() {
        val (provider, link) = client { toolResult(it, """{"v":1,"cards":[]}""") }
        link.cardsList(kinds = CardKind.entries).ok()
        assertEquals(
            listOf("reply_owed", "follow_up", "travel", "other"),
            (provider.requests.single().arguments()["kinds"] as JsonArray).map { it.jsonPrimitive.content },
        )
    }
}
