package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.charge.Networks
import java.text.Normalizer

/**
 * A charger name a driver can read. Many IRVE rows carry an identifier where the name should be ("LFR3108EVCP02",
 * "Tohmo/83989879-…"): those are replaced by the network, or null when there is none so the screen uses its own
 * generic wording. Real names are trimmed and, when written all in capitals, put in ordinary case ([tidy]); a name
 * already in mixed case is kept as its operator wrote it. Display only: station identity is always its id.
 */
object ChargerNames {
    private val UUID_PART = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}")

    /** « IONITY GmbH IONITY Troyes Sud ». */
    private val TWICE = Regex("^(\\w+) GmbH \\1 ")
    private val CODE = Regex("^[A-Z0-9*_\\-]{6,}$")

    /** « Zunder/294918 »: an operator name, a slash and a reference with digits (IRVE row, Royan 17/12). */
    private val OPERATOR_REF = Regex("^[\\p{L}][\\p{L} .&'-]*/[A-Za-z0-9*_\\-]*\\d{3,}[A-Za-z0-9*_\\-]*$")

    /**
     * The other references after an operator and a slash: one word of capitals and digits (« Freshmile
     * France/LMKDW1I5H1PVCJ », « Freshmile France/DXDFXN ») or a long key with a digit (« SDE2A/6a39420a7c69… »).
     * « Chapelle - Nord/INTERMARCHE » is a place: no operator is written with a dash between spaces.
     */
    private val OPERATOR_KEY = Regex("^(?!.* - )[^/]+/(?:[A-Z0-9*_\\-]{6,}|(?=[^/]*\\d)[A-Za-z0-9*_\\-]{10,})$")

    /**
     * The name to show. A real station name first, without a trailing country (« Le Mans, France »: Tesla rows name
     * the town only, so the operator goes before it, « Tesla — Le Mans »). A name that is an identifier becomes
     * « operator — town » when the [town] is known (initials too, « XYZ »), else the operator alone ([operator]:
     * « Lidl France » → « Lidl »).
     * Without a [network], the operator is the one written before the reference.
     */
    @JvmStatic
    @JvmOverloads
    fun readable(name: String?, network: String?, town: String? = null): String? {
        var n = name?.trim().orEmpty().replace(TWICE, "$1 ")
        val country = COUNTRY_SUFFIX.find(n)
        if (country != null) n = n.substring(0, country.range.first).trim()
        val op = operator(network) ?: operatorBefore(n)
        val place = town?.trim()?.ifEmpty { null }?.let(::tidy)
        return when {
            n.isEmpty() || isIdentifier(n, network) || isInitials(n, op, place) ->
                op?.let { o -> place?.let { "$o$DASH$it" } ?: o }

            country != null && op != null && !n.contains(op, ignoreCase = true) -> "$op$DASH${tidy(n)}"

            else -> tidy(n)
        }
    }

    /** « XYZ » in Chagny: two or three capitals say nothing to a driver, unless they are the town (« PAU »). */
    private fun isInitials(name: String, operator: String?, town: String?): Boolean {
        if (operator == null || town == null || name.length !in 2..MAX_INITIALS) return false
        return name.all { it.isUpperCase() } && !name.equals(town, ignoreCase = true)
    }

    /** « Freshmile » of « Freshmile France/DXDFXN »; null when the name is no such reference. */
    private fun operatorBefore(name: String): String? =
        name.substringBefore('/', "").takeIf { isIdentifier(name) }?.let(::operator)

    /**
     * The operator as a driver reads it: none for a reference (« 692 », IZIVIA rows; « FR*Y55 »), without the country
     * or the company form (« Lidl France » → « Lidl », « IONITY GMBH » → « Ionity »).
     */
    @JvmStatic
    fun operator(network: String?): String? {
        var n = network?.trim().orEmpty()
        if (n.none { it.isLetter() } || OPERATOR_CODE.matches(n) || isIdentifier(n)) return null
        while (true) {
            val stripped = OPERATOR_SUFFIX.replace(n, "").trim()
            if (stripped == n || stripped.none { it.isLetter() }) break
            n = stripped
        }
        return tidy(n)
    }

    /**
     * The network of an IRVE row: some publish a numeric reference as the brand (« 692 » for « IZIVIA FAST -
     * McDonald's - Saumur »). Then the first part of a « brand - place » name is the brand, else there is none.
     */
    @JvmStatic
    fun network(raw: String?, name: String?): String? {
        val n = raw?.trim().orEmpty()
        if (n.any { it.isLetter() }) return n
        val head = name?.substringBefore(" - ", "")?.trim().orEmpty()
        return head.takeIf { it.any { c -> c.isLetter() } && !isIdentifier(it) }
    }

    private const val DASH = " — "
    private val COUNTRY_SUFFIX = Regex(",\\s*France$", RegexOption.IGNORE_CASE)
    private val OPERATOR_CODE = Regex("^[A-Z]{2}\\*[A-Z0-9]{3}$")
    private val OPERATOR_SUFFIX = Regex(
        "\\s+(France|GmbH|SAS|SASU|SA|SARL|SNC|S\\.A\\.S\\.?|S\\.A\\.?)$",
        RegexOption.IGNORE_CASE,
    )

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
    fun readable(station: ChargingStation): String? = readable(station.name, station.network, station.town)

    /**
     * For the car, where a line holds about thirty characters: « IZIVIA FAST - McDonald's - VILLE LE MARCLET » without
     * the town, which would push the end of the name out and says nothing more beside the distance.
     */
    @JvmStatic
    fun brief(station: ChargingStation): String? {
        val name = readable(station) ?: return null
        val end = SEPARATORS.maxOf { name.lastIndexOf(it) }
        val town = station.town?.let(::letters)
        if (end <= 0 || town.isNullOrEmpty() || letters(name.substring(end)) != town) return name
        return name.substring(0, end).trim()
    }

    /** « VILLE LE MARCLET » and « Ville-le-Marclet » are the same town. */
    private fun letters(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).filter { it.isLetterOrDigit() }.lowercase()

    private val SEPARATORS = listOf(" - ", DASH)

    /** Also « operator/word » when the row says who the [network] is: the word is its own reference, whatever it is. */
    private fun isIdentifier(name: String, network: String?): Boolean {
        val op = network?.trim()?.ifEmpty { null }
        val ref = op?.takeIf { name.startsWith("$it/", ignoreCase = true) }?.let { name.drop(it.length + 1) }
        return (ref != null && ref.none { it == ' ' }) || isIdentifier(name)
    }

    internal fun isIdentifier(name: String): Boolean {
        // Asked twice for each charger of France at the start of the app: the plain test goes before each pattern.
        if ('-' in name && UUID_PART.containsMatchIn(name)) return true
        if ('/' in name && (OPERATOR_REF.matches(name) || OPERATOR_KEY.matches(name))) return true
        // A single token made of capitals and digits, with at least three digits: an EVSE or station code.
        return name.count { it.isDigit() } >= MIN_DIGITS && CODE.matches(name)
    }

    private const val MIN_DIGITS = 3
    private const val MAX_INITIALS = 3

    /** About 11 m: rows of one site share their coordinates to the fifth decimal or nearly. */
    private const val SITE_GRID = 1e4

    /**
     * The IRVE file often lists one site as several stations (one per operator reference) at the same place, some
     * named and some only identified (« Zunder/294918 » and « Aire de Risle et Charentonne », same coordinates,
     * Royan 17/12): the planner may pick either, so the same charger was named one way at 50 % and the other at
     * 96 %. A station named by an identifier takes the name of a named station of the same site and network, so
     * every screen ([readable]) shows one name for the site. Ids are never changed.
     */
    @JvmStatic
    fun withSiteNames(stations: List<ChargingStation>): List<ChargingStation> {
        fun site(s: ChargingStation) = Math.round(s.lat * SITE_GRID) to Math.round(s.lon * SITE_GRID)
        val keys = HashMap<String?, String>()
        fun network(s: ChargingStation) = keys.getOrPut(s.network) { Networks.key(s.network) }
        val named = HashMap<Pair<Pair<Long, Long>, String>, String>()
        for (s in stations) {
            val n = s.name.trim()
            if (n.isNotEmpty() && !isIdentifier(n, s.network)) named.putIfAbsent(site(s) to network(s), n)
        }
        if (named.isEmpty()) return stations
        return stations.map { s ->
            val n = s.name.trim()
            if (n.isNotEmpty() && !isIdentifier(n, s.network)) return@map s
            named[site(s) to network(s)]?.let { s.copy(name = it) } ?: s
        }
    }
}
