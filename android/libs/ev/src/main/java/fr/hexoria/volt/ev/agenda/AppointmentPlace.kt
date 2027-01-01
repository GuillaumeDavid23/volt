package fr.hexoria.volt.ev.agenda

import fr.hexoria.volt.ev.AddressTown
import fr.hexoria.volt.ev.search.SearchDedup

/** Where an appointment takes place, read from the free text of the phone's calendar. */
sealed interface AppointmentPlace {
    /** What to look for when the place is not certain. */
    val query: String

    /** « 50.291, 2.778 », as some calendars write a point picked on a map. */
    data class Point(val lat: Double, val lon: Double, override val query: String) : AppointmentPlace

    /** A numbered address, precise enough to be recognised among the results of the search. */
    data class Address(
        val number: String,
        val street: String,
        val postcode: String?,
        val town: String?,
        override val query: String,
    ) : AppointmentPlace

    /** « Mairie d'Arras »: the driver picks the right one in the search. */
    data class Named(override val query: String) : AppointmentPlace

    companion object {
        private const val STREETS = "rue|grande?[ -]rue|avenue|av|boulevard|bd|blvd|place|pl|chemin|che|route|rte|" +
            "impasse|imp|all[ée]es?|quai|cours|square|faubourg|passage|sentier|rond[ -]point|esplanade|voie|villa|" +
            "cit[ée]|r[ée]sidence|hameau|lotissement|chauss[ée]e|parvis|promenade|mont[ée]e|ruelle|sente|zone|za|zi|zac"
        private val LINK = Regex("""\S+://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
        private val POINT = Regex("""^(-?\d{1,2}\.\d+)\s*[,; ]\s*(-?\d{1,3}\.\d+)$""")
        private val NUMBERED = Regex(
            """(?<![\p{L}\d])(\d{1,4}) ?(bis|ter|quater|[a-z](?!\p{L}))?[ ,]+((?:$STREETS)(?![\p{L}]).*)$""",
            RegexOption.IGNORE_CASE,
        )
        private val POSTCODE = Regex("""(?<!\d)\d{5}(?!\d)""")
        private val CEDEX = Regex("""(?<!\p{L})cedex(?!\p{L})""", RegexOption.IGNORE_CASE)
        private val COUNTRY = Regex("""[ ,]+france\s*$""", RegexOption.IGNORE_CASE)

        /** Meetings with nowhere to drive to. */
        private val REMOTE = Regex(
            """(?<!\p{L})(microsoft teams|teams|zoom|google meet|webex|skype|visio(?:conf[ée]rence)?|en ligne|""" +
                """online|distanciel|[àa] distance|t[ée]l[ée]phone|(?:phone|video) call)(?!\p{L})""",
            RegexOption.IGNORE_CASE,
        )
        private const val MIN_LETTERS = 3

        /** Null when [location] names no place to go to: empty, a video call, a phone number. */
        fun parse(location: String?): AppointmentPlace? {
            val text = location.orEmpty().replace(LINK, " ").replace(Regex("""\s*[\r\n]+\s*"""), ", ")
                .replace(Regex("""\s+"""), " ").trim(' ', ',', ';')
            point(text)?.let { return it }
            if (text.count { it.isLetter() } < MIN_LETTERS) return null
            address(text)?.let { return it }
            return if (REMOTE.containsMatchIn(text)) null else Named(text.replace(COUNTRY, ""))
        }

        private fun point(text: String): Point? {
            val (lat, lon) = POINT.matchEntire(text)?.destructured ?: return null
            val at = lat.toDouble() to lon.toDouble()
            val real = at.first in -90.0..90.0 && at.second in -180.0..180.0 && at != 0.0 to 0.0
            return if (real) Point(at.first, at.second, text) else null
        }

        private fun address(text: String): Address? {
            val m = NUMBERED.find(text) ?: return null
            val rest = m.groupValues[3].replace(COUNTRY, "")
            val found = POSTCODE.findAll(rest).lastOrNull()
            // « 62003 Arras Cedex »: a sorting office, not the postcode of the street.
            val postcode = found?.value?.takeUnless { CEDEX.containsMatchIn(rest) }
            val street = rest.substring(0, found?.range?.first ?: rest.length).substringBefore(',').trim()
            val last = rest.substringAfterLast(',', "").trim().ifEmpty { null }
            val town = if (found != null) AddressTown.of(rest) else last
            val number = listOf(m.groupValues[1], m.groupValues[2]).filter { it.isNotEmpty() }.joinToString(" ")
            val query = listOfNotNull(number, street, postcode, town).joinToString(" ")
            return Address(number, street, postcode, town, query)
        }
    }
}

/** A row of the search, as far as an address is concerned. */
data class FoundPlace(val name: String, val region: String, val lat: Double, val lon: Double)

/**
 * The result that is the address of an appointment, beyond doubt: same number (« 12 » is not « 12 bis »), same street,
 * same town. Anything less is left to the driver: a route is never opened on a guess.
 */
object AppointmentMatch {
    /** Two results this far apart are two places. */
    private const val SAME_PLACE_M = 200.0
    private val NUMBER = Regex("""^(\d{1,4}) ?(bis|ter|quater|[a-z](?= |$))?(?: (.*))?$""")
    private val POSTCODE = Regex("""(?<!\d)\d{5}(?!\d)""")
    private val SMALL = setOf("de", "du", "des", "la", "le", "les", "l", "d", "et", "a", "au", "aux")
    private val SHORT = mapOf(
        "av" to "avenue", "ave" to "avenue", "bd" to "boulevard", "blvd" to "boulevard", "pl" to "place",
        "rte" to "route", "che" to "chemin", "ch" to "chemin", "imp" to "impasse", "all" to "allee",
        "st" to "saint", "ste" to "sainte", "mal" to "marechal", "gal" to "general", "dr" to "docteur",
        "pdt" to "president", "prof" to "professeur",
    )

    fun sure(address: AppointmentPlace.Address, results: List<FoundPlace>): FoundPlace? {
        if (address.town == null && address.postcode == null) return null
        val number = number(address.number)
        val street = words(address.street)
        val same = results.filter { r ->
            val (n, s) = split(r.name) ?: return@filter false
            n == number && s == street && sameTown(address, r.region)
        }
        val first = same.firstOrNull() ?: return null
        return first.takeIf { same.all { SearchDedup.distanceM(it.lat, it.lon, first.lat, first.lon) <= SAME_PLACE_M } }
    }

    /** « 25 Rue du Maréchal Leclerc » or « Rue du Maréchal Leclerc, 25 »: its number and the words of its street. */
    private fun split(name: String): Pair<String, Set<String>>? {
        val parts = name.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size == 2) {
            val at = parts.indexOfFirst { p -> NUMBER.matchEntire(SearchDedup.fold(p))?.groupValues?.get(3) == "" }
            if (at >= 0) return number(parts[at]) to words(parts[1 - at])
        }
        val m = NUMBER.matchEntire(SearchDedup.fold(name)) ?: return null
        return number(m.groupValues[1] + m.groupValues[2]) to words(m.groupValues[3])
    }

    /** « 12 bis », « 12bis » and « 12B » are the same number. */
    private fun number(text: String): String = SearchDedup.fold(text).replace(" ", "")
        .replace("quater", "q").replace("bis", "b").replace("ter", "t")

    private fun words(text: String): Set<String> =
        SearchDedup.fold(text).split(' ').map { SHORT[it] ?: it }.filterTo(mutableSetOf()) { it !in SMALL }

    /** The postcodes when both are known; the town itself otherwise, never a longer name that holds it. */
    private fun sameTown(address: AppointmentPlace.Address, region: String): Boolean {
        val postcode = POSTCODE.find(region)?.value
        if (postcode != null && address.postcode != null) return postcode == address.postcode
        val town = words(address.town ?: return false)
        return region.split(',').any { words(it.replace(POSTCODE, " ")) == town }
    }
}
