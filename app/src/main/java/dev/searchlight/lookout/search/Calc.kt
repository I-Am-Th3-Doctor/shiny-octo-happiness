package dev.searchlight.lookout.search

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.pow

/** Tiny recursive-descent calculator: + - * / ^ %, parentheses, sqrt/sin/cos/tan/log/ln, pi, e. */
object Calc {
    private val hasOp = Regex("[+\\-*/^%×÷x]|sqrt|sin|cos|tan|log|ln|\\(")
    private val percentOf = Regex("(\\d+(?:\\.\\d+)?)\\s*%\\s*of\\s*", RegexOption.IGNORE_CASE)

    fun evaluate(raw: String): Double? {
        var s = raw.trim().lowercase()
        if (s.isEmpty() || s.none { it.isDigit() }) return null
        if (s.trimEnd().endsWith("=")) s = s.trimEnd().dropLast(1)
        s = percentOf.replace(s) { "(${it.groupValues[1]}/100)*" }
        if (!hasOp.containsMatchIn(s)) return null
        if (s.matches(Regex("-?\\d+(\\.\\d+)?"))) return null
        s = s.replace('×', '*').replace('÷', '/').replace(',', '.')
            .replace(Regex("(?<=[\\d)])\\s*x\\s*(?=[\\d(])"), "*")
        return runCatching {
            val p = Parser(s)
            val v = p.expr()
            p.ws()
            if (p.i != s.length) null else v.takeIf { !it.isNaN() && !it.isInfinite() }
        }.getOrNull()
    }

    fun format(v: Double): String {
        if (v == Math.rint(v) && abs(v) < 1e15) return String.format("%,d", v.toLong())
        return BigDecimal(v).round(MathContext(10)).stripTrailingZeros().toPlainString()
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun peek(): Char? { ws(); return s.getOrNull(i) }

        fun expr(): Double {
            var v = term()
            while (true) when (peek()) {
                '+' -> { i++; v += term() }
                '-' -> { i++; v -= term() }
                else -> return v
            }
        }

        fun term(): Double {
            var v = power()
            while (true) when (peek()) {
                '*' -> { i++; v *= power() }
                '/' -> { i++; v /= power() }
                '(' -> v *= power() // implicit multiplication: 2(3+4)
                else -> return v
            }
        }

        fun power(): Double {
            val b = unary()
            return if (peek() == '^') { i++; b.pow(power()) } else b
        }

        fun unary(): Double = when (peek()) {
            '-' -> { i++; -unary() }
            '+' -> { i++; unary() }
            else -> postfix()
        }

        fun postfix(): Double {
            var v = atom()
            while (peek() == '%') { i++; v /= 100.0 }
            return v
        }

        fun atom(): Double {
            val c = peek() ?: error("eof")
            if (c == '(') {
                i++
                val v = expr()
                if (peek() == ')') i++
                return v
            }
            if (c.isDigit() || c == '.') {
                val st = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                return s.substring(st, i).toDouble()
            }
            if (c.isLetter()) {
                val st = i
                while (i < s.length && s[i].isLetter()) i++
                return when (val name = s.substring(st, i)) {
                    "pi" -> Math.PI
                    "e" -> Math.E
                    "sqrt" -> kotlin.math.sqrt(atomOrUnary())
                    "sin" -> kotlin.math.sin(Math.toRadians(atomOrUnary()))
                    "cos" -> kotlin.math.cos(Math.toRadians(atomOrUnary()))
                    "tan" -> kotlin.math.tan(Math.toRadians(atomOrUnary()))
                    "log" -> kotlin.math.log10(atomOrUnary())
                    "ln" -> kotlin.math.ln(atomOrUnary())
                    else -> error("unknown $name")
                }
            }
            error("bad char $c")
        }

        private fun atomOrUnary() = unary()
    }
}
