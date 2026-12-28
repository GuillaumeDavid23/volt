package fr.hexoria.volt.ev.voice.natural

/**
 * Spells out the numbers of a French navigation phrase for VoltNav Natural. Pocket TTS was trained on spoken
 * text and does not read digits ("18 %" came out as "APSE" in the bench), while system voices do it themselves.
 * Covers what guidance and EV messages contain: integers with or without thousands separators, decimals with a
 * comma, ordinals (1er, 2e), road numbers (A1, N 118 said "nationale", D 925 said
 * "départementale": the letters alone are easily misheard). Anything else is left as is.
 */
object FrenchNumbers {
    private const val MAX = 999_999_999L
    private const val THOUSAND = 1000L
    private const val MILLION = 1_000_000L
    private const val HUNDRED = 100

    private val GROUPED = Regex("(?<![\\d,])(\\d{1,3})((?: \\d{3})+)(?![\\d,])")
    private val ROAD = Regex("\\b(?:([DN]) ?|([AMEC]))(\\d{1,4})\\b")
    private val NAMED = Regex("(?i)\\b(nationale|départementale) (?=nationale |départementale )")
    private val ORDINAL = Regex("\\b(\\d+)\\s?(er|re|ère|e|ème)\\b")
    private val DECIMAL = Regex("(?<![\\d,])(\\d+),(\\d+)(?![\\d,])")
    private val INTEGER = Regex("\\d+")

    fun spell(text: String): String {
        var t = GROUPED.replace(text) { it.groupValues[1] + it.groupValues[2].replace(" ", "") }
        t = ROAD.replace(t) {
            val (named, letter, digits) = it.destructured
            val road = when (named) {
                "N" -> "nationale"
                "D" -> "départementale"
                else -> letter
            }
            "$road ${number(digits)}"
        }
        t = NAMED.replace(t, "")
        t = ORDINAL.replace(t) { ordinal(it.groupValues[1], it.groupValues[2]) }
        t = DECIMAL.replace(t) { "${number(it.groupValues[1])} virgule ${decimals(it.groupValues[2])}" }
        return INTEGER.replace(t) { number(it.value) }
    }

    private fun number(digits: String): String {
        val n = digits.toLongOrNull()
        return if (n == null || n > MAX) digits else cardinal(n)
    }

    // "05" is said "zéro cinq"; other decimal parts as a number ("1,25" = "un virgule vingt-cinq").
    private fun decimals(digits: String): String = if (digits.length > 1 &&
        digits.startsWith("0")
    ) {
        digits.map { cardinal(it.digitToInt().toLong()) }.joinToString(" ")
    } else {
        number(digits)
    }

    private fun ordinal(digits: String, suffix: String): String {
        val n = digits.toLongOrNull() ?: return digits + suffix
        if (n == 1L) return if (suffix == "re" || suffix == "ère") "première" else "premier"
        if (n > MAX) return digits + suffix
        val word = cardinal(n)
        return when {
            word.endsWith("cinq") -> word + "uième"
            word.endsWith("neuf") -> word.dropLast(1) + "vième"
            word.endsWith("e") -> word.dropLast(1) + "ième"
            word.endsWith("s") && (word.endsWith("cents") || word.endsWith("vingts")) -> word.dropLast(1) + "ième"
            else -> word + "ième"
        }
    }

    /** French cardinal, traditional spelling (vingt et un, quatre-vingts, deux cents, mille). */
    fun cardinal(n: Long): String = when {
        n < HUNDRED -> belowHundred(n.toInt())

        n < THOUSAND -> hundreds(n.toInt(), final = true)

        n < MILLION -> {
            val k = n / THOUSAND
            val rest = n % THOUSAND
            val head = if (k == 1L) "mille" else "${hundreds(k.toInt(), final = false)} mille"
            if (rest == 0L) head else "$head ${cardinal(rest)}"
        }

        else -> {
            val m = n / MILLION
            val rest = n % MILLION
            val head = if (m == 1L) "un million" else "${cardinal(m)} millions"
            if (rest == 0L) head else "$head ${cardinal(rest)}"
        }
    }

    // "deux cents" takes an s only at the end of the number: "deux cent mille", "deux cent trois".
    private fun hundreds(n: Int, final: Boolean): String {
        if (n < HUNDRED) return belowHundred(n, final)
        val h = n / HUNDRED
        val rest = n % HUNDRED
        val head = if (h == 1) "cent" else "${UNITS[h]} cent"
        return when {
            rest != 0 -> "$head ${belowHundred(rest, final)}"
            h > 1 && final -> head + "s"
            else -> head
        }
    }

    private fun belowHundred(n: Int, final: Boolean = true): String {
        if (n < UNITS.size) return UNITS[n]
        val ten = n / 10
        val unit = n % 10
        return when (ten) {
            7 -> if (unit == 1) "soixante et onze" else "soixante-" + UNITS[10 + unit]

            8 -> if (unit == 0) (if (final) "quatre-vingts" else "quatre-vingt") else "quatre-vingt-" + UNITS[unit]

            9 -> "quatre-vingt-" + UNITS[10 + unit]

            else -> when (unit) {
                0 -> TENS[ten]
                1 -> TENS[ten] + " et un"
                else -> TENS[ten] + "-" + UNITS[unit]
            }
        }
    }

    private val UNITS = listOf(
        "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix",
        "onze", "douze", "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf",
    )
    private val TENS = listOf("", "dix", "vingt", "trente", "quarante", "cinquante", "soixante")
}
