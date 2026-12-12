package io.github.namanwtf.cosmos

import kotlin.test.Test
import kotlin.test.assertEquals

class CosmosLinkTest {
    @Test fun contractNames() {
        assertEquals("io.github.namanwtf.cosmos.action.LINK", CosmosLink.ACTION_LINK)
        assertEquals(1, CosmosLink.VERSION)
    }
}
