package io.github.namanwtf.valence.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GridTest {
    @Test fun cells() = assertEquals(20, Grid(4, 5).cells)

    @Test fun rejectsTinyGrids() {
        assertFailsWith<IllegalArgumentException> { Grid(1, 5) }
    }
}
