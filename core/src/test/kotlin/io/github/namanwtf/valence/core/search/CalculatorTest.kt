package io.github.namanwtf.valence.core.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalculatorTest {
    private fun calc(q: String) = Calculator.evaluate(q)

    @Test fun plainSums() {
        assertEquals("84", calc("12*7"))
        assertEquals("84", calc("12 x 7"))
        assertEquals("84", calc("12 × 7"))
        assertEquals("400", calc("1,200 / 3"))
        assertEquals("14", calc("2 + 3 * 4"))
        assertEquals("81", calc("(4+5)^2"))
        assertEquals("0.25", calc("2^-2"))
        assertEquals("-3", calc("2 − 5"))
        assertEquals("0.3333333333", calc("1/3"))
        assertEquals("0.3", calc("0.1 + 0.2"))
    }

    @Test fun percentages() {
        assertEquals("12", calc("15% of 80"))
        assertEquals("10.5", calc("50% + 10"))
    }

    @Test fun whatIsNotASumGivesNothing() {
        assertNull(calc("camera"))
        assertNull(calc("42"))
        assertNull(calc("-5"))
        assertNull(calc("3-"))
        assertNull(calc("Firefox 2"))
        assertNull(calc("1/0"))
        assertNull(calc("2^0.5"))
        assertNull(calc("2^100000"))
        assertNull(calc("(1+2"))
        assertNull(calc("1+2)"))
        assertNull(calc("1" + "+1".repeat(100)))
    }
}
