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
        // a decimal comma, or a comma that is not a thousands separator, is not read wrongly
        assertNull(calc("1,5+1"))
        assertNull(calc("1,5 * 2"))
        assertNull(calc("1,2345+1"))
        // phone numbers and dates
        assertNull(calc("555-1234"))
        assertNull(calc("2024-12-12"))
        // a power too large to work out is not wrapped around to a small one
        assertNull(calc("2^4294967296"))
        assertNull(calc("2^4294967297"))
        assertNull(calc("2^(10^999)"))
        assertNull(calc("2^((10^999)^999)"))
    }

    @Test fun signsPowersAndSizes() {
        assertEquals("-4", calc("-2^2"))
        assertEquals("4", calc("(-2)^2"))
        assertEquals("0.5", calc("2^-1"))
        assertEquals("512", calc("2^3^2"))
        assertEquals("84", calc("12X7"))
        assertEquals("1001", calc("1,000 + 1"))
        assertEquals("1e16", calc("10^16"))
        assertEquals("1.152921505e18", calc("2^60"))
        assertEquals("3.333333333e-11", calc("1/30000000000"))
        assertEquals("7", calc("10-3"))
    }
}
