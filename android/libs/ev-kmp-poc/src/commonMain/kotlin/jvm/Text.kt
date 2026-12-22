// String.format and the locale overloads of kotlin.text that exist only on the JVM, for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")

package kotlin.text

import java.util.Locale

private val SPEC = Regex("%([-+0 ,]*)(\\d+)?(?:\\.(\\d+))?([a-zA-Z%])")

/** The conversions libs/ev uses: d, f, s, c, x, X and %%. Rounds half up on the shortest decimal, like the JDK. */
fun String.Companion.format(locale: Locale?, format: String, vararg args: Any?): String {
    var next = 0
    return SPEC.replace(format) { m ->
        val (flags, width, precision, conversion) = m.destructured
        if (conversion == "%") return@replace "%"
        val arg = args[next++]
        var body = when (conversion) {
            "d" -> arg.toString()
            "f" -> fixed(arg as Number, precision.toIntOrNull() ?: 6, locale)
            "s" -> arg.toString().let { s -> precision.toIntOrNull()?.let { s.take(it) } ?: s }
            "c" -> arg.toString()
            "x", "X" -> hex(arg).let { if (conversion == "X") it.uppercase() else it }
            else -> throw IllegalArgumentException("Unsupported conversion %$conversion")
        }
        if ('+' in flags && !body.startsWith("-")) body = "+$body"
        val w = width.toIntOrNull() ?: 0
        when {
            '-' in flags -> body.padEnd(w)
            '0' in flags -> body.takeWhile { it == '-' || it == '+' }.let { sign ->
                sign + body.drop(sign.length).padStart(w - sign.length, '0')
            }
            else -> body.padStart(w)
        }
    }
}

fun String.Companion.format(format: String, vararg args: Any?): String = format(Locale.ROOT, format, *args)

fun String.format(vararg args: Any?): String = String.format(Locale.ROOT, this, *args)

fun String.format(locale: Locale?, vararg args: Any?): String = String.format(locale, this, *args)

fun String.lowercase(locale: Locale): String = lowercase()

fun String.uppercase(locale: Locale): String = uppercase()

fun Char.titlecase(locale: Locale): String = titlecase()

fun Char.uppercase(locale: Locale): String = uppercase()

private fun hex(v: Any?): String = when (v) {
    is Byte -> v.toUByte().toString(16)
    is Short -> v.toUShort().toString(16)
    is Int -> v.toUInt().toString(16)
    is Long -> v.toULong().toString(16)
    else -> throw IllegalArgumentException("Not an integer: $v")
}

private fun fixed(n: Number, decimals: Int, locale: Locale?): String {
    val v = n.toDouble()
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
    val text = if (n is Float) n.toString() else v.toString()
    val negative = text.startsWith("-")
    val mantissa = text.removePrefix("-").substringBefore('E')
    val exponent = text.substringAfter('E', "0").toInt()
    val fraction = mantissa.substringAfter('.', "")
    // value = digits * 10^-scale
    var digits = mantissa.substringBefore('.') + fraction
    var scale = fraction.length - exponent
    if (scale < decimals) {
        digits += "0".repeat(decimals - scale)
        scale = decimals
    }
    val drop = scale - decimals
    digits = digits.padStart(drop + decimals + 1, '0')
    val roundUp = drop > 0 && digits[digits.length - drop] >= '5'
    var kept = digits.dropLast(drop)
    if (roundUp) kept = increment(kept)
    val point = if (locale?.language in COMMA_LANGUAGES) "," else "."
    val whole = kept.dropLast(decimals).trimStart('0').ifEmpty { "0" }
    return (if (negative) "-" else "") + whole + if (decimals > 0) point + kept.takeLast(decimals) else ""
}

private val COMMA_LANGUAGES = setOf("fr", "de", "es", "it", "nl", "pt")

private fun increment(digits: String): String {
    val out = digits.toCharArray()
    var i = out.lastIndex
    while (i >= 0 && out[i] == '9') out[i--] = '0'
    if (i < 0) return "1" + out.concatToString()
    out[i]++
    return out.concatToString()
}

object Charsets {
    val UTF_8 = this
}

fun String.toByteArray(charset: Charsets = Charsets.UTF_8): ByteArray = encodeToByteArray()

fun String.reader(): java.io.StringReader = java.io.StringReader(this)

fun String.byteInputStream(): java.io.ByteArrayInputStream = java.io.ByteArrayInputStream(encodeToByteArray())
