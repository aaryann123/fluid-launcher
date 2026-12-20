package app.fluid.launcher

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Search-bar answers: "12*(3+4)" → "84", "18% of 240" → "43.2", "5 mi in km" → "8.04672 km", "70 f to c".
 * Null for anything that isn't a sum, so plain numbers and app names never get an answer row.
 */
fun calc(query: String): String? {
    val q = query.trim().lowercase().replace(",", "").replace('×', '*').replace('÷', '/')
    if (q.none(Char::isDigit)) return null
    percentOf.matchEntire(q)?.let { m ->
        val a = Expr(m.groupValues[1]).value() ?: return null
        val b = Expr(m.groupValues[2]).value() ?: return null
        return format(a / 100 * b)
    }
    conversion.matchEntire(q)?.let { m -> return convert(m.groupValues[1].toDouble(), m.groupValues[2], m.groupValues[3]) }
    val e = Expr(q)
    return e.value()?.takeIf { e.ops > 0 }?.let(::format)
}

private val percentOf = Regex("""(.+?)\s*%\s*of\s+(.+)""")
private val conversion = Regex("""(-?\d*\.?\d+)\s*°?\s*([a-z]+)\s+(?:in|to)\s+°?([a-z]+)""")

// Factor to the dimension's base unit (metre, kilogram, litre).
private val units: Map<String, Pair<String, Double>> = buildMap {
    fun add(dim: String, factor: Double, vararg names: String) = names.forEach { put(it, dim to factor) }
    add("len", 1000.0, "km", "kilometer", "kilometers", "kilometre", "kilometres")
    add("len", 1.0, "m", "meter", "meters", "metre", "metres")
    add("len", 0.01, "cm", "centimeter", "centimeters")
    add("len", 0.001, "mm")
    add("len", 1609.344, "mi", "mile", "miles")
    add("len", 0.9144, "yd", "yard", "yards")
    add("len", 0.3048, "ft", "foot", "feet")
    add("len", 0.0254, "in", "inch", "inches")
    add("mass", 1.0, "kg", "kilo", "kilos", "kilogram", "kilograms")
    add("mass", 0.001, "g", "gram", "grams")
    add("mass", 0.45359237, "lb", "lbs", "pound", "pounds")
    add("mass", 0.028349523125, "oz", "ounce", "ounces")
    add("vol", 1.0, "l", "liter", "liters", "litre", "litres")
    add("vol", 0.001, "ml")
    add("vol", 3.785411784, "gal", "gallon", "gallons")
    add("vol", 0.2365882365, "cup", "cups")
}

private val temps = mapOf("c" to "c", "celsius" to "c", "f" to "f", "fahrenheit" to "f", "k" to "k", "kelvin" to "k")

private fun convert(x: Double, from: String, to: String): String? {
    val tf = temps[from]
    val tt = temps[to]
    if (tf != null && tt != null) {
        val c = when (tf) { "f" -> (x - 32) * 5 / 9; "k" -> x - 273.15; else -> x }
        val r = when (tt) { "f" -> c * 9 / 5 + 32; "k" -> c + 273.15; else -> c }
        return format(r)?.let { "$it °${tt.uppercase()}" }
    }
    val (d1, f1) = units[from] ?: return null
    val (d2, f2) = units[to] ?: return null
    if (d1 != d2) return null
    return format(x * f1 / f2)?.let { "$it $to" }
}

/** At most 10 significant digits and 6 decimals, no trailing zeros, never scientific notation. */
private fun format(x: Double): String? {
    if (x.isNaN() || x.isInfinite()) return null
    val d = BigDecimal(x).round(MathContext(10))
    return d.setScale(minOf(d.scale(), 6), RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }
}

/** Recursive descent over + - * / ^ ( ) and a postfix % (= /100). [ops] counts operators, so "5" isn't a sum. */
private class Expr(src: String) {
    private val s = src.filterNot(Char::isWhitespace)
    private var i = 0
    var ops = 0

    fun value(): Double? = runCatching { expr().takeIf { i == s.length } }.getOrNull()

    private fun peek() = s.getOrNull(i)
    private fun eat(c: Char) = (peek() == c).also { if (it) { i++; ops++ } }

    private fun expr(): Double {
        var v = term()
        while (true) v = when {
            eat('+') -> v + term()
            eat('-') -> v - term()
            else -> return v
        }
    }

    private fun term(): Double {
        var v = power()
        while (true) v = when {
            eat('*') -> v * power()
            eat('/') -> v / power()
            else -> return v
        }
    }

    private fun power(): Double {
        val base = unary()
        return if (eat('^')) Math.pow(base, power()) else base
    }

    private fun unary(): Double = if (peek() == '-') { i++; -unary() } else postfix()

    private fun postfix(): Double {
        var v = primary()
        while (eat('%')) v /= 100
        return v
    }

    private fun primary(): Double {
        if (peek() == '(') {
            i++
            val v = expr()
            check(peek() == ')')
            i++
            return v
        }
        val start = i
        while (peek()?.let { it.isDigit() || it == '.' } == true) i++
        return s.substring(start, i).toDouble() // throws on "" → value() returns null
    }
}
