package io.github.namanwtf.valence.link

import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class ReadAtMostTest {
    private val bytes = ByteArray(200_000) { it.toByte() }

    @Test fun readsTheWholeStream() = assertContentEquals(bytes, LinkConnection.readAtMost(ByteArrayInputStream(bytes), 200_000))

    @Test fun refusesAStreamOverTheLimit() = assertNull(LinkConnection.readAtMost(ByteArrayInputStream(bytes), 199_999))

    @Test fun stopsWhenNoLongerWanted() {
        var chunks = 0
        assertNull(LinkConnection.readAtMost(ByteArrayInputStream(bytes), Long.MAX_VALUE) { chunks++ < 1 })
    }
}
