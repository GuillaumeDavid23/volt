@file:Suppress("PackageDirectoryMismatch", "unused")

package java.text

/** Canonical decomposition of the accented Latin letters of European names; other characters stay as they are. */
object Normalizer {
    enum class Form { NFD }

    // combining mark -> pairs of composed letter and base letter
    private val TABLE = mapOf(
        '\u0300' to "ÀAÈEÌIÒOÙUàaèeìiòoùuǸNǹn",
        '\u0301' to "ÁAÉEÍIÓOÚUÝYáaéeíióoúuýyĆCćcĹLĺlŃNńnŔRŕrŚSśsŹZźz",
        '\u0302' to "ÂAÊEÎIÔOÛUâaêeîiôoûuĈCĉcĜGĝgĤHĥhĴJĵjŜSŝsŴWŵwŶYŷy",
        '\u0303' to "ÃAÑNÕOãañnõoĨIĩiŨUũu",
        '\u0304' to "ĀAāaĒEēeĪIīiŌOōoŪUūu",
        '\u0306' to "ĂAăaĔEĕeĞGğgĬIĭiŎOŏoŬUŭu",
        '\u0307' to "ĊCċcĖEėeĠGġgİIŻZżz",
        '\u0308' to "ÄAËEÏIÖOÜUäaëeïiöoüuÿyŸY",
        '\u030A' to "ÅAåaŮUůu",
        '\u030B' to "ŐOőoŰUűu",
        '\u030C' to "ČCčcĎDďdĚEěeĽLľlŇNňnŘRřrŠSšsŤTťtŽZžz",
        '\u0327' to "ÇCçcĢGģgĶKķkĻLļlŅNņnŖRŗrŞSşsŢTţt",
        '\u0328' to "ĄAąaĘEęeĮIįiŲUųu",
    ).flatMap { (mark, pairs) -> pairs.chunked(2).map { it[0] to "${it[1]}$mark" } }.toMap()

    fun normalize(text: String, @Suppress("UNUSED_PARAMETER") form: Form): String =
        buildString { text.forEach { c -> TABLE[c]?.let(::append) ?: append(c) } }
}

/** The two UTC patterns the shared files use. */
class SimpleDateFormat(private val pattern: String, @Suppress("UNUSED_PARAMETER") locale: java.util.Locale) {
    var timeZone: java.util.TimeZone? = null

    fun format(date: java.util.Date): String {
        checkNotNull(timeZone) { "Set the UTC time zone" }
        val d = java.time.OffsetDateTime(date.time)
        val ms = date.time.mod(60_000L)
        val day = "${d.year.pad(4)}-${d.monthValue.pad(2)}-${d.dayOfMonth.pad(2)}"
        return when (pattern) {
            "yyyy-MM-dd" -> day
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'" ->
                "${day}T${d.hour.pad(2)}:${d.minute.pad(2)}:${(ms / 1000).toInt().pad(2)}.${(ms % 1000).toInt().pad(3)}Z"
            else -> throw IllegalArgumentException("Unsupported pattern $pattern")
        }
    }

    private fun Int.pad(length: Int) = toString().padStart(length, '0')
}
