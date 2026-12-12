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

    /** The result of [query] as text ("84", "0.333333333333"), or null if it is not a sum this can work out. */
    fun evaluate(query: String): String? {
        if (query.length > MAX_LENGTH) return null
        val text = query.trim()
            .replace("×", "*").replace("÷", "/").replace("−", "-")
            .replace(Regex("(?i)\\s*%\\s*of\\s*"), "%of")
        // a sum has an operator between two numbers: a lone number, or a word with an x in it, is not one
        if (!Regex("[0-9.)%]\\s*([-+*/^x]|%of)\\s*[-(0-9.]").containsMatchIn(text)) return null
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
                    // digits, a decimal point, and thousands separators written as commas between digits
                    while (i < s.length && (s[i].isDigit() || s[i] == '.' || (s[i] == ',' && i + 1 < s.length && s[i + 1].isDigit()))) i++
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

    /** expression := term (('+'|'-') term)*; term := factor (('*'|'/') factor)*; factor := unary ('^' factor)?. */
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

        private fun factor(): BigDecimal {
            val base = unary()
            if (!op('^')) return base
            val exp = factor()
            val n = exp.toBigIntegerExact().toInt() // whole powers only
            require(kotlin.math.abs(n) <= MAX_POWER) { "power too large" }
            return if (n >= 0) base.pow(n, math) else BigDecimal.ONE.divide(base.pow(-n, math), math)
        }

        private fun unary(): BigDecimal = when {
            op('-') -> unary().negate()
            op('+') -> unary()
            else -> percent(primary())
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
        if (v.abs() > BigDecimal("1e15")) return v.round(MathContext(10)).toString().replace("E+", "e")
        val rounded = v.setScale(10, RoundingMode.HALF_EVEN).stripTrailingZeros()
        return if (rounded.signum() == 0) "0" else rounded.toPlainString()
    }
}
