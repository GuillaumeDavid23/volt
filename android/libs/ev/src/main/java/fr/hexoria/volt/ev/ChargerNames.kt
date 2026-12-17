package fr.hexoria.volt.ev

/**
 * A charger name a driver can read. Many IRVE rows carry an identifier where the name should be ("LFR3108EVCP02",
 * "Tohmo/83989879-…"): those are replaced by the network, or null when there is none so the screen uses its own
 * generic wording. Real names are trimmed and, when written all in capitals, put in ordinary case ([tidy]); a name
 * already in mixed case is kept as its operator wrote it. Display only: station identity is always its id.
 */
object ChargerNames {
    private val UUID_PART = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}")
    private val CODE = Regex("^[A-Z0-9*_\\-]{6,}$")

    @JvmStatic
    fun readable(name: String?, network: String?): String? {
        val n = name?.trim().orEmpty()
        val shown = if (n.isEmpty() || isIdentifier(n)) network?.trim()?.ifEmpty { null } else n
        return shown?.let(::tidy)
    }

    /**
     * « IONITY AIRE DE BAPAUME » → « Ionity Aire de Bapaume ». Only for text without any lower-case letter. Likely
     * acronyms stay in capitals: tokens with a digit (« A10 », « SDE80 »), of one or two letters (« TE », « ZI »),
     * without a vowel (« BP », « SDC ») or known (energy syndicates); a three-letter word such as « SUD » does not.
     * French link words go lower case except first; a few brands keep their own casing.
     */
    @JvmStatic
    fun tidy(name: String): String {
        if (name.none { it.isLetter() } || name.any { it.isLowerCase() }) return name
        var first = true
        return TOKEN.replace(name) { m ->
            val word = m.value
            val out = when {
                BRANDS.containsKey(word) -> BRANDS.getValue(word)
                LINKS.contains(word) && !first -> word.lowercase()
                ELIDED.matches(word) && !first -> word.lowercase()
                ELIDED.matches(word) -> word.take(1) + word.drop(1).lowercase()
                isAcronym(word) -> word
                else -> word.take(1) + word.drop(1).lowercase()
            }
            first = false
            out
        }
    }

    private fun isAcronym(word: String): Boolean = word.any { it.isDigit() } || word.length <= MAX_ACRONYM ||
        word.none { it.uppercaseChar() in VOWELS } || word in ACRONYMS

    /** Runs of letters and digits; separators (space, hyphen, slash, apostrophe, dot) stay as they are. */
    private val TOKEN = Regex("[\\p{L}\\p{N}]+'?")
    private val ELIDED = Regex("^[DLJ]'$")
    private val LINKS = setOf("DE", "DU", "DES", "LA", "LE", "LES", "ET", "EN", "SUR", "SOUS", "AU", "AUX", "À")
    private val BRANDS = mapOf(
        "ST" to "St",
        "STE" to "Ste",
        "TOTALENERGIES" to "TotalEnergies",
        "EVBOX" to "EVBox",
    )
    private const val MAX_ACRONYM = 2
    private const val VOWELS = "AEIOUYÀÂÄÉÈÊËÎÏÔÖÙÛÜŸ"
    private val ACRONYMS = setOf("SDE", "EDF", "ZAC", "SNCF", "SIEML", "SYDEV", "SDEY", "SDET", "FDEE", "SIEDA", "SDEC")

    @JvmStatic
    fun readable(station: ChargingStation): String? = readable(station.name, station.network)

    internal fun isIdentifier(name: String): Boolean {
        if (UUID_PART.containsMatchIn(name)) return true
        // A single token made of capitals and digits, with at least three digits: an EVSE or station code.
        return CODE.matches(name) && name.count { it.isDigit() } >= MIN_DIGITS
    }

    private const val MIN_DIGITS = 3
}
