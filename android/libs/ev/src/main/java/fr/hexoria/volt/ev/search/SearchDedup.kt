package fr.hexoria.volt.ev.search

import java.text.Normalizer
import java.util.Locale

/** A result of the optional online search complement (docs/volt/ONLINE_SEARCH.md). */
data class OnlineResult(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    /** The house number itself was found, not only the street. */
    val exact: Boolean,
    val source: String,
    /** Date of the source batch, null if the provider gives none. */
    val sourceDate: String?,
) {
    /**
     * The commune itself, not an address nor a place in it: « Abbeville, 80100 » or « Abbeville, 80100 Abbeville »
     * as the IGN writes them. The service does not say it otherwise.
     */
    val isTown: Boolean
        get() = !exact && POSTCODE.matchEntire(address.trim())?.let { m ->
            m.groupValues[1].let { it.isEmpty() || it.equals(name.trim(), ignoreCase = true) }
        } == true

    private companion object {
        val POSTCODE = Regex("""\d{5}(?:\s+(.*))?""")
    }
}

/** A result the local engines (map, address and place packs) already show. */
data class LocalPoint(val name: String, val lat: Double, val lon: Double)

/**
 * One search bar for every engine: an online result is dropped when a local engine already shows the same thing,
 * with the rules of the native merge (libs/search/volt/places_merge.cpp, docs/volt/DATA_CONTRACT.md §5): the same
 * address within 30 m, or the same name within 100 m. The local result is kept, as it works offline.
 */
object SearchDedup {
    const val SAME_ADDRESS_M = 30.0
    const val SAME_PLACE_M = 100.0

    fun dropKnown(online: List<OnlineResult>, local: List<LocalPoint>): List<OnlineResult> {
        val kept = mutableListOf<OnlineResult>()
        for (r in online) {
            val shown = local + kept.map { LocalPoint(it.name, it.lat, it.lon) }
            val known = shown.any { same(LocalPoint(r.name, r.lat, r.lon), it) }
            if (!known) kept += r
        }
        return kept
    }

    fun same(a: LocalPoint, b: LocalPoint): Boolean {
        val d = distanceM(a.lat, a.lon, b.lat, b.lon)
        if (d > SAME_PLACE_M) return false
        val numberA = houseNumber(a.name)
        val numberB = houseNumber(b.name)
        return when {
            numberA != null || numberB != null -> numberA == numberB && d <= SAME_ADDRESS_M
            else -> fold(a.name) == fold(b.name)
        }
    }

    /**
     * The native merge's rule for a pack place the map also has (places_merge.cpp, NamesMatch within 250 m): the
     * engine then shows the map's row instead of the pack's, under another name. Same folded name, one inside the
     * other (5 letters or more), two words of 3 letters or more in common, or one when a name is a single word. The
     * words [typed] do not count: every row of « parking lyon » has them. With it typed, « Parking EFFIA Lyon St Leu »
     * and « Parking Saint-Leu » match (saint, leu); « Parking Lyon Jacobins » and « Parking EFFIA Lyon Hôtel de ville »
     * do not.
     */
    fun samePlaceRenamed(a: LocalPoint, b: LocalPoint, typed: Set<String> = emptySet()): Boolean {
        if (distanceM(a.lat, a.lon, b.lat, b.lon) > SAME_PLACE_RENAMED_M) return false
        val fa = fold(a.name)
        val fb = fold(b.name)
        if (fa.isEmpty() || fb.isEmpty()) return false
        if (fa == fb || inside(fa, fb) || inside(fb, fa)) return true
        val ta = words(fa, typed)
        val tb = words(fb, typed)
        val common = ta.count { it.length >= MIN_WORD && it in tb }
        return common >= 2 || (common == 1 && minOf(ta.size, tb.size) == 1)
    }

    /** The words of a folded name, « st » read as « saint », without the words [typed]. */
    private fun words(folded: String, typed: Set<String>) = folded.split(' ')
        .map { ABBREVIATIONS[it] ?: it }
        .filter { it !in typed }

    private val ABBREVIATIONS = mapOf("st" to "saint", "ste" to "sainte")

    private fun inside(short: String, long: String) = short.length >= MIN_INSIDE && long.contains(short)

    const val SAME_PLACE_RENAMED_M = 250.0
    private const val MIN_INSIDE = 5
    private const val MIN_WORD = 3

    /** House number at the start or the end of a comma-separated name ("12 Rue X" or "Rue X, 12"). */
    internal fun houseNumber(name: String): String? {
        val parts = name.split(',').map { it.trim() }
        val candidates = listOf(parts.first().substringBefore(' '), parts.last())
        return candidates.firstOrNull { it.isNotEmpty() && it.first().isDigit() }?.lowercase(Locale.ROOT)
    }

    /** Letters and digits without accents, in lower case, one space between words. Called for every row of a list. */
    fun fold(s: String): String {
        val plain = if (s.all { it < ACCENTED }) s else Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "")
        return buildString(plain.length) {
            var gap = false
            for (c in plain) {
                val low = c.lowercaseChar()
                if (low in 'a'..'z' || low in '0'..'9') {
                    if (gap && isNotEmpty()) append(' ')
                    gap = false
                    append(low)
                } else {
                    gap = true
                }
            }
        }
    }

    private const val ACCENTED = '\u0080'
    private val MARKS = Regex("\\p{M}+")

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val h = kotlin.math.sin(dp / 2).let { it * it } +
            kotlin.math.cos(p1) * kotlin.math.cos(p2) * kotlin.math.sin(dl / 2).let { it * it }
        return 2 * r * kotlin.math.asin(kotlin.math.sqrt(h))
    }
}
