package io.github.namanwtf.valence.core

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class SerializationTest {
    @Test fun roundTrip() {
        val edits = HomeEdits(counter())
        var d = HomeDoc()
        d = edits.addApp(d, ScreenClass.COVER, app(1))
        d = edits.addWidget(d, ScreenClass.COVER, 3, "a/.W", 0, Span(2, 1), null)
        val json = Json { ignoreUnknownKeys = true }
        val text = json.encodeToString(HomeDoc.serializer(), d)
        assertEquals(d, json.decodeFromString(HomeDoc.serializer(), text))
    }
}
