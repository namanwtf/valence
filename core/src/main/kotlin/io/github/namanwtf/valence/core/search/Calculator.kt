package io.github.namanwtf.valence.core.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Sums typed into search ("12*7", "1,200 / 3", "(4+5)^2", "15% of 80"), worked out on the phone. Only plain arithmetic:
 * + − × ÷ (also * / x), ^, parentheses, % (of a number, or as a share in "15% of 80"), and decimal points. A query that is
 * not a sum, or is a lone number, gives null, so typing an app's name never shows a result.
 */
object Calculator {
    private val math = MathContext(20, RoundingMode.HALF_EVEN)
    private const val MAX_LENGTH = 120
    private const val MAX_POWER = 999
    private val PHONE_OR_DATE = listOf(
        Regex("\\d{3}-\\d{4}"),
        Regex("\\d{3}-\\d{3}-\\d{4}"),
        Regex("\\d{4}-\\d{2}-\\d{2}"),
        Regex("\\d{1,2}/\\d{1,2}/\\d{2,4}"),
    )

    /** The result of [query] as text ("84", "0.333333333333"), or null if it is not a sum this can work out. */
    fun evaluate(query: String): String? {
        if (query.length > MAX_LENGTH) return null
        val text = query.trim()
            .replace("×", "*").replace("÷", "/").replace("−", "-")
            .replace(Regex("(?i)\\s*%\\s*of\\s*"), "%of")
        // a sum has an operator between two numbers: a lone number, or a word with an x in it, is not one
        if (!Regex("[0-9.)%]\\s*([-+*/^xX]|%of)\\s*[-(0-9.]").containsMatchIn(text)) return null
        // a phone number or a date written the usual way ("555-1234", "555-123-4567", "2024-12-12", "12/12/2024") is not a
        // sum; any other subtraction or division is ("2000-1500", "12/4")
        if (PHONE_OR_DATE.any { it.matches(text) }) return null
        val tokens = tokenize(text) ?: return null
        val parser = Parser(tokens)
        val value = runCatching { parser.expression() }.getOrNull() ?: return null
        if (!parser.done()) return null
        return format(value)
    }

    private sealed interface Token {
        data class Number(val value: BigDecimal) : Token
        data class Op(val c: Char) : Token
    }

    private fun tokenize(s: String): List<Token>? {
        val out = ArrayList<Token>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    // digits, a decimal point, and thousands separators: a comma followed by exactly three digits ("1,200").
                    // Any other comma ("1,5", a decimal comma) is not read as a sum at all, rather than read wrongly
                    while (i < s.length && (s[i].isDigit() || s[i] == '.' || (s[i] == ',' && thousands(s, i)))) i++
                    val number = s.substring(start, i).replace(",", "")
                    out += Token.Number(number.toBigDecimalOrNull() ?: return null)
                }
                s.startsWith("%of", i) -> { out += Token.Op('o'); i += 3 }
                c == 'x' || c == 'X' -> { out += Token.Op('*'); i++ }
                c in "+-*/^()%" -> { out += Token.Op(c); i++ }
                else -> return null
            }
        }
        return out
    }

    private fun thousands(s: String, comma: Int): Boolean {
        val end = comma + 4
        if (end > s.length) return false
        if ((comma + 1 until end).any { !s[it].isDigit() }) return false
        return end == s.length || !s[end].isDigit()
    }

    /** expression := term (('+'|'-') term)*; term := factor (('*'|'/') factor)*;
     * factor := ('-'|'+') factor | power; power := primary '%'? ('^' factor)?. So "-2^2" is -4 and "2^-1" is 0.5. */
    private class Parser(val tokens: List<Token>) {
        var at = 0

        fun done() = at == tokens.size

        private fun peek(): Token? = tokens.getOrNull(at)

        private fun op(c: Char): Boolean {
            val t = peek()
            if (t is Token.Op && t.c == c) {
                at++
                return true
            }
            return false
        }

        fun expression(): BigDecimal {
            var v = term()
            while (true) {
                v = when {
                    op('+') -> v.add(term(), math)
                    op('-') -> v.subtract(term(), math)
                    else -> return v
                }
            }
        }

        private fun term(): BigDecimal {
            var v = factor()
            while (true) {
                v = when {
                    op('*') -> v.multiply(factor(), math)
                    op('/') -> {
                        val d = factor()
                        require(d.signum() != 0) { "division by zero" }
                        v.divide(d, math)
                    }
                    op('o') -> v.divide(BigDecimal(100), math).multiply(factor(), math) // "15% of 80"
                    else -> return v
                }
            }
        }

        private fun factor(): BigDecimal = when {
            op('-') -> factor().negate()
            op('+') -> factor()
            else -> power()
        }

        private fun power(): BigDecimal {
            val base = percent(primary())
            if (!op('^')) return base
            val exp = factor()
            // whole powers only, and small ones: checked before it is made an Int, so a huge power cannot wrap around
            require(exp.abs() <= BigDecimal(MAX_POWER)) { "power too large" }
            val n = exp.intValueExact()
            return if (n >= 0) base.pow(n, math) else BigDecimal.ONE.divide(base.pow(-n, math), math)
        }

        private fun percent(v: BigDecimal): BigDecimal {
            // a lone "%" after a number is a hundredth of it; "% of" is handled as an operator
            val t = peek()
            if (t is Token.Op && t.c == '%') {
                at++
                return v.divide(BigDecimal(100), math)
            }
            return v
        }

        private fun primary(): BigDecimal {
            val t = peek() ?: error("missing number")
            if (t is Token.Number) {
                at++
                return t.value
            }
            require(op('(')) { "expected a number" }
            val v = expression()
            require(op(')')) { "missing )" }
            return v
        }
    }

    private fun format(v: BigDecimal): String? {
        if (v.signum() == 0) return "0"
        val a = v.abs()
        // very large or very small: ten significant digits and a power of ten ("1.152921505e18", "3.333333333e-11")
        if (a >= BigDecimal("1e15") || a < BigDecimal("1e-6")) {
            return v.round(MathContext(10)).stripTrailingZeros().toString().replace("E+", "e").replace("E-", "e-").replace("E", "e")
        }
        return v.setScale(10, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()
    }
}
