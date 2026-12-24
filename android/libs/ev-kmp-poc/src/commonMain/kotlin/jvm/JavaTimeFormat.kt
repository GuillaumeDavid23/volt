// The builder of java.time formats, for the native targets: OffsetDateTime.parse knows the formats it accepts.
@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package java.time.format

import java.time.temporal.ChronoField

class DateTimeFormatter internal constructor(internal val pattern: String)

class DateTimeFormatterBuilder {
    private val pattern = StringBuilder()

    fun appendPattern(text: String) = apply { pattern.append(text) }

    fun optionalStart() = apply { pattern.append('[') }

    fun optionalEnd() = apply { pattern.append(']') }

    fun appendFraction(field: ChronoField, min: Int, max: Int, decimalPoint: Boolean) = apply { pattern.append(".S") }

    fun toFormatter() = DateTimeFormatter(pattern.toString())
}
