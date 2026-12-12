package io.github.namanwtf.cosmos

import kotlin.test.Test
import kotlin.test.assertEquals

class ModelsTest {
    @Test fun enumsUseWireNames() {
        assertEquals("\"reply_owed\"", CosmosJson.encodeToString(CardKind.serializer(), CardKind.REPLY_OWED))
        assertEquals("\"sensitive\"", CosmosJson.encodeToString(Sensitivity.serializer(), Sensitivity.SENSITIVE))
        for (kind in CardKind.entries) assertEquals(kind, CosmosJson.decodeFromString(CardKind.serializer(), "\"${kind.wire}\""))
        for (kind in ItemKind.entries) assertEquals(kind, CosmosJson.decodeFromString(ItemKind.serializer(), "\"${kind.wire}\""))
        for (s in Sensitivity.entries) assertEquals(s, CosmosJson.decodeFromString(Sensitivity.serializer(), "\"${s.wire}\""))
    }

    @Test fun unknownEnumValuesTakeTheSafeFallback() {
        assertEquals(CardKind.OTHER, CosmosJson.decodeFromString(CardKind.serializer(), "\"REPLY_OWED\""))
        assertEquals(ItemKind.OTHER, CosmosJson.decodeFromString(ItemKind.serializer(), "\"hologram\""))
        assertEquals(Sensitivity.SENSITIVE, CosmosJson.decodeFromString(Sensitivity.serializer(), "\"public\""))
        assertEquals(Sensitivity.SENSITIVE, CosmosJson.decodeFromString(Sensitivity.serializer(), "3"))
    }

    @Test fun cardRoundTrips() {
        val card = Card(
            id = "c_1", kind = CardKind.TRAVEL, title = "Flight", subtitle = "Friday", reason = "Booked", sourceRef = "01J",
            priority = 55, sensitivity = Sensitivity.GENERAL, expiresAt = 1L, actions = listOf(CardAction("open", "Open", true)),
        )
        assertEquals(card, CosmosJson.decodeFromString(Card.serializer(), CosmosJson.encodeToString(Card.serializer(), card)))
    }

    @Test fun itemWithOnlyAnIdGetsDefaults() {
        assertEquals(
            Item(
                id = "x", kind = ItemKind.OTHER, sensitivity = Sensitivity.SENSITIVE, people = emptyList(),
                attachments = listOf(Attachment("engram://file/1")),
            ),
            CosmosJson.decodeFromString(Item.serializer(), """{"id":"x","attachments":[{"uri":"engram://file/1"}],"people":null}"""),
        )
    }
}
