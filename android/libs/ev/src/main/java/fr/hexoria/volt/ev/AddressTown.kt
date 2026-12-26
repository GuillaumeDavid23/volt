package fr.hexoria.volt.ev

/**
 * The town of a charger from its published address: the national file no longer has its own town column (December
 * 2026), and a station known by a reference only (« Freshmile France/DXDFXN ») would then be an operator among others.
 * Two shapes are read, « 12 rue X, 31470 Saiguède » and « 12 rue X, Avion 62210 France »; anything else gives null,
 * never a guess. tools/volt/irve_pack.py does the same: keep both in sync.
 */
object AddressTown {
    private val AFTER_POSTCODE = Regex("(?:^|[^0-9])[0-9]{5}[ ,]+([^ ,(0-9][^,(0-9]*)")
    private val BEFORE_POSTCODE = Regex("(?:^|,)([^,(0-9]+)[ ,]+[0-9]{5}(?:[ ,]+France)?$", RegexOption.IGNORE_CASE)
    private val TAIL = Regex("[ -]+(?:cedex|france)$", RegexOption.IGNORE_CASE)
    private val TOWN = Regex("^\\p{L}[\\p{L} '’./-]{1,44}$")
    private val NOT_A_TOWN = Regex(
        "^(?:france|fr|cedex|(?:rue|route|rte|avenue|av\\.?|boulevard|bd|chemin|chem\\.?|place|pl\\.?|parking|" +
            "all[ée]e|impasse|quai|zone|za|zi|zac)(?: .*)?)$",
        RegexOption.IGNORE_CASE,
    )

    /** [address] with single spaces ([IrveCsv.clean]). */
    fun of(address: String): String? = sequenceOf(AFTER_POSTCODE, BEFORE_POSTCODE)
        .mapNotNull { it.findAll(address).lastOrNull() }
        .map { it.groupValues[1].trim(' ', '-', '.').replace(TAIL, "") }
        .firstOrNull { TOWN.matches(it) && !NOT_A_TOWN.matches(it) }

    /** « SaiguÃ¨de » → « Saiguède »: UTF-8 read as Latin-1, sometimes twice, before it was published. */
    fun repaired(text: String): String {
        if ('Ã' !in text || text.any { it.code > LAST_LATIN1 }) return text
        val bytes = ByteArray(text.length) { text[it].code.toByte() }
        return runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.map(::repaired).getOrDefault(text)
    }

    private const val LAST_LATIN1 = 0xFF
}
