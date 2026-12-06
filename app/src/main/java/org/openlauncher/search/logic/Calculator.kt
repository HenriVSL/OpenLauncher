package org.openlauncher.search.logic

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Calculator microresult: a recursive-descent parser (no eval). Grammar, lowest precedence first:
 *
 *   expr    := term (('+' | '-') term)*            "a + b%" means a + a·b/100
 *   term    := unary (('*' | '/' | '%' | implicit) unary)*   '%' between operands is modulo
 *   unary   := ('-' | '+') unary | power            so -2^2 = -4
 *   power   := postfix ('^' unary)?                 right-associative: 2^3^2 = 512
 *   postfix := primary '%'?                         50% = 0.5
 *   primary := number | constant | func '(' expr ')' | '(' expr ')'
 *
 * Accepts ×, ÷, x (between numbers), −, ** and a decimal comma. Functions: sqrt, √.
 * Constants: pi, π, e.
 */
object Calculator {

    class ParseException(msg: String) : Exception(msg)

    /** Evaluates [input], or null when it is not a valid expression. */
    fun evaluate(input: String): Double? = try {
        val v = Parser(tokenize(input)).parseAll()
        if (v.isNaN() || v.isInfinite()) null else v
    } catch (e: ParseException) {
        null
    }

    /**
     * The result to show for a search query, or null when the query isn't a calculation. A
     * calculation needs an operator or function (a bare number like "12" or "-5" is not one).
     */
    fun resultFor(query: String): Double? {
        val q = query.trim()
        if (q.isEmpty() || q.none { it.isDigit() || it == 'π' }) return null
        val tokens = try { tokenize(q) } catch (e: ParseException) { return null }
        val hasOperator = tokens.withIndex().any { (i, t) ->
            when (t) {
                is Token.Op -> !(i == 0 && (t.c == '-' || t.c == '+'))
                is Token.Func -> true
                is Token.LParen -> i > 0
                else -> false
            }
        }
        if (!hasOperator) return null
        return evaluate(q)
    }

    /** Formats like a pocket calculator: up to 12 significant digits, no trailing zeros. */
    fun format(v: Double): String {
        if (v == 0.0) return "0"
        val a = abs(v)
        if (a >= 1e15 || a < 1e-9) {
            val s = String.format(java.util.Locale.ROOT, "%.8e", v)
            val (mant, exp) = s.split('e')
            val m = mant.trimEnd('0').trimEnd('.')
            return "${m}e${exp.toInt()}"
        }
        val bd = BigDecimal(v).round(MathContext(12)).stripTrailingZeros()
        return bd.toPlainString()
    }

    // ---- tokens ----

    sealed class Token {
        data class Num(val v: Double) : Token()
        data class Op(val c: Char) : Token()
        data class Func(val name: String) : Token()
        object LParen : Token()
        object RParen : Token()
    }

    fun tokenize(input: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        val s = input
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || ((c == '.' || c == ',') && i + 1 < s.length && s[i + 1].isDigit()) -> {
                    val start = i
                    var seenSep = false
                    while (i < s.length && (s[i].isDigit() || ((s[i] == '.' || s[i] == ',') && !seenSep))) {
                        if (s[i] == '.' || s[i] == ',') seenSep = true
                        i++
                    }
                    // Scientific notation: 1e5, 2.5E-3 (only when digits follow).
                    if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                        var j = i + 1
                        if (j < s.length && (s[j] == '+' || s[j] == '-')) j++
                        if (j < s.length && s[j].isDigit()) {
                            while (j < s.length && s[j].isDigit()) j++
                            i = j
                        }
                    }
                    val text = s.substring(start, i).replace(',', '.')
                    out += Token.Num(text.toDoubleOrNull() ?: throw ParseException("bad number $text"))
                }
                c == '+' -> { out += Token.Op('+'); i++ }
                c == '-' || c == '−' || c == '–' -> { out += Token.Op('-'); i++ }
                c == '*' && i + 1 < s.length && s[i + 1] == '*' -> { out += Token.Op('^'); i += 2 }
                c == '*' || c == '×' || c == '·' -> { out += Token.Op('*'); i++ }
                (c == 'x' || c == 'X') && out.lastOrNull().let { it is Token.Num || it is Token.RParen } -> { out += Token.Op('*'); i++ }
                c == '/' || c == '÷' -> { out += Token.Op('/'); i++ }
                c == '^' -> { out += Token.Op('^'); i++ }
                c == '%' -> { out += Token.Op('%'); i++ }
                c == '(' || c == '[' -> { out += Token.LParen; i++ }
                c == ')' || c == ']' -> { out += Token.RParen; i++ }
                c == '√' -> { out += Token.Func("sqrt"); i++ }
                c == 'π' -> { out += Token.Num(Math.PI); i++ }
                c.isLetter() -> {
                    val start = i
                    while (i < s.length && s[i].isLetter()) i++
                    when (val word = s.substring(start, i).lowercase()) {
                        "pi" -> out += Token.Num(Math.PI)
                        "e" -> out += Token.Num(Math.E)
                        "sqrt" -> out += Token.Func("sqrt")
                        else -> throw ParseException("unknown word $word")
                    }
                }
                else -> throw ParseException("unexpected '$c'")
            }
        }
        return out
    }

    /** A value plus whether it was written as a percentage, for "a + b%" semantics. */
    private data class V(val v: Double, val percent: Boolean = false)

    private class Parser(val t: List<Token>) {
        var p = 0
        fun peek(): Token? = t.getOrNull(p)

        fun parseAll(): Double {
            if (t.isEmpty()) throw ParseException("empty")
            val v = expr()
            if (p != t.size) throw ParseException("trailing input")
            return v.v
        }

        fun expr(): V {
            var left = term()
            while (true) {
                val tok = peek()
                if (tok is Token.Op && (tok.c == '+' || tok.c == '-')) {
                    p++
                    val right = term()
                    val r = if (right.percent) left.v * right.v else right.v
                    left = V(if (tok.c == '+') left.v + r else left.v - r)
                } else return left
            }
        }

        fun term(): V {
            var left = unary()
            while (true) {
                val tok = peek()
                when {
                    tok is Token.Op && (tok.c == '*' || tok.c == '/') -> {
                        p++
                        val right = unary()
                        left = V(if (tok.c == '*') left.v * right.v else {
                            if (right.v == 0.0) throw ParseException("division by zero")
                            left.v / right.v
                        })
                    }
                    tok is Token.Op && tok.c == '%' -> {
                        // Only reached when '%' is followed by an operand (postfix took the rest).
                        p++
                        val right = unary()
                        if (right.v == 0.0) throw ParseException("modulo by zero")
                        left = V(left.v.rem(right.v))
                    }
                    // Implicit multiplication: 2(3+4), (1+1)(2), 3√4
                    tok is Token.LParen || tok is Token.Func || (tok is Token.Num && t.getOrNull(p - 1) is Token.RParen) -> {
                        val right = unary()
                        left = V(left.v * right.v)
                    }
                    else -> return left
                }
            }
        }

        fun unary(): V {
            val tok = peek()
            if (tok is Token.Op && (tok.c == '-' || tok.c == '+')) {
                p++
                val v = unary()
                return if (tok.c == '-') V(-v.v, v.percent) else v
            }
            return power()
        }

        fun power(): V {
            val base = postfix()
            val tok = peek()
            if (tok is Token.Op && tok.c == '^') {
                p++
                val exp = unary()
                val r = base.v.pow(exp.v)
                if (r.isNaN()) throw ParseException("invalid power")
                return V(r)
            }
            return base
        }

        fun postfix(): V {
            val v = primary()
            val tok = peek()
            if (tok is Token.Op && tok.c == '%') {
                val next = t.getOrNull(p + 1)
                val operandFollows = next is Token.Num || next is Token.LParen || next is Token.Func
                if (!operandFollows) {
                    p++
                    return V(v / 100.0, percent = true)
                }
            }
            return V(v)
        }

        fun primary(): Double {
            return when (val tok = peek() ?: throw ParseException("unexpected end")) {
                is Token.Num -> { p++; tok.v }
                is Token.LParen -> {
                    p++
                    val v = expr().v
                    // Tolerate a missing closing paren at the very end while typing: "2*(3+4".
                    if (peek() is Token.RParen) p++ else if (p != t.size) throw ParseException("expected )")
                    v
                }
                is Token.Func -> {
                    p++
                    val arg = unary().v
                    when (tok.name) {
                        "sqrt" -> { if (arg < 0) throw ParseException("sqrt of negative"); sqrt(arg) }
                        else -> throw ParseException("unknown function")
                    }
                }
                else -> throw ParseException("unexpected token")
            }
        }
    }
}
